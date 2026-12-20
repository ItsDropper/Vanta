package dev.itsdropper.vanta.launcher.instance;

import dev.itsdropper.vanta.json.JsonNode;
import dev.itsdropper.vanta.launcher.model.Instance;

import java.nio.file.Files;
import java.nio.file.Path;

public class InstanceInstaller {

    /**
     * The client JAR, shared libraries, and shared asset objects are independent
     * inputs to the instance. Fetch them concurrently instead of making every
     * loader wait for three serial phases. Native extraction happens afterward
     * because it consumes the library artifacts installed by the second task.
     */
    private static void installBaseGameFiles(Instance instance, JsonNode metadata) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.INSTALLING_GAME_FILES,
                "Installing Minecraft client, libraries, and assets in parallel.");

        java.util.concurrent.ExecutorService executor =
                java.util.concurrent.Executors.newFixedThreadPool(3);
        java.util.concurrent.CompletionService<Void> completed =
                new java.util.concurrent.ExecutorCompletionService<>(executor);

        try {
            completed.submit(() -> {
                MinecraftFileInstaller.installClient(instance, metadata);
                return null;
            });
            completed.submit(() -> {
                MinecraftFileInstaller.installLibraries(metadata);
                return null;
            });
            completed.submit(() -> {
                AssetInstaller.install(instance, metadata);
                return null;
            });

            for (int i = 0; i < 3; i++) {
                completed.take().get();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw interrupted;
        } catch (java.util.concurrent.ExecutionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof Exception exception) {
                throw exception;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Minecraft base files could not be installed.", cause);
        } finally {
            executor.shutdownNow();
        }

        // Native extraction depends on the library task having completed.
        NativeInstaller.extract(instance, metadata);
    }

    // =============================================================
    // VANILLA
    // =============================================================

    public static Instance installVanilla(
            String name,
            String minecraftVersion
    ) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for vanilla...");


        System.out.println(
                "Installing Minecraft "
                        + minecraftVersion
        );

        JsonNode metadata =
                MinecraftVersionResolver.downloadMetadata(
                        minecraftVersion
                );

        Instance instance =
                InstanceManager.createInstance(
                        name,
                        minecraftVersion,
                        "Vanilla",
                        null
                );

        try {

            // -----------------------------------------------------
            // VANILLA FILES
            // -----------------------------------------------------

            MinecraftFileInstaller.installClient(
                    instance,
                    metadata
            );

            MinecraftFileInstaller.installLibraries(
                    metadata
            );

            NativeInstaller.extract(
                    instance,
                    metadata
            );

            AssetInstaller.install(
                    instance,
                    metadata
            );

            // -----------------------------------------------------
            // METADATA
            // -----------------------------------------------------

            MinecraftVersionResolver.saveMetadata(
                    instance,
                    metadata
            );

            // -----------------------------------------------------
            // COMPLETE
            // -----------------------------------------------------

            InstanceManager.markInstallationComplete(
                    instance
            );

            System.out.println(
                    "Minecraft installation complete."
            );

            return instance;

        } catch (Exception e) {

            try {
                InstanceManager.deleteInstance(
                        instance
                );
            } catch (Exception ignored) {
            }

            throw e;
        }
    }

    // =============================================================
    // VANTALOADER
    // =============================================================

    public static Instance installVantaLoader(
            String name,
            String minecraftVersion
    ) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for vanta loader...");

        if (!VantaLoaderInstaller.supportsMinecraftVersion(minecraftVersion)) {
            throw new IllegalArgumentException(
                    "VantaLoader currently targets Minecraft 1.20.5 and newer Java 21 releases.");
        }

        String loaderVersion = VantaLoaderInstaller.findLatestLoaderVersion();
        JsonNode vanillaMetadata = MinecraftVersionResolver.downloadMetadata(minecraftVersion);
        Instance instance = InstanceManager.createInstance(
                name, minecraftVersion, "VantaLoader", loaderVersion);

        try {
            MinecraftFileInstaller.installClient(instance, vanillaMetadata);
            MinecraftFileInstaller.installLibraries(vanillaMetadata);
            NativeInstaller.extract(instance, vanillaMetadata);
            AssetInstaller.install(instance, vanillaMetadata);
            MinecraftVersionResolver.saveMetadata(instance, vanillaMetadata);
            MinecraftMappingsInstaller.install(instance, vanillaMetadata);
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing VantaLoader components.");
            VantaLoaderInstaller.install(instance);
            InstanceManager.markInstallationComplete(instance);
            return instance;
        } catch (Exception failure) {
            try {
                InstanceManager.deleteInstance(instance);
            } catch (Exception cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    // =============================================================
    // FORGE
    // =============================================================

    public static Instance installForge(
            String name,
            String minecraftVersion
    ) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for forge...");

        return installForge(name, minecraftVersion,
                ForgeInstaller.findLatestLoaderVersion(minecraftVersion));
    }

    /** Installs the exact Forge version pinned by a modpack manifest. */
    public static Instance installForge(
            String name,
            String minecraftVersion,
            String loaderVersion
    ) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for forge...");

        if (loaderVersion == null || loaderVersion.isBlank()) {
            throw new IllegalArgumentException("Forge version cannot be empty.");
        }

        System.out.println(
                "Installing Forge "
                        + loaderVersion
                        + " for Minecraft "
                        + minecraftVersion
        );

        JsonNode vanillaMetadata =
                MinecraftVersionResolver.downloadMetadata(minecraftVersion);

        Instance instance =
                InstanceManager.createInstance(
                        name,
                        minecraftVersion,
                        "Forge",
                        loaderVersion
                );

        try {
            // Forge is layered on top of a complete vanilla installation.
            // This also ensures the shared client, libraries, natives and
            // assets required by the Forge version are already present.
            MinecraftFileInstaller.installClient(instance, vanillaMetadata);
            MinecraftFileInstaller.installLibraries(vanillaMetadata);
            NativeInstaller.extract(instance, vanillaMetadata);
            AssetInstaller.install(instance, vanillaMetadata);

            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing Forge components.");
            ForgeInstaller.installForge(instance, loaderVersion);
            InstanceManager.markInstallationComplete(instance);
            System.out.println("Forge installation complete.");
            return instance;
        } catch (Exception e) {
            try {
                InstanceManager.deleteInstance(instance);
            } catch (Exception ignored) {
            }
            throw e;
        }
    }

    // =============================================================
    // NEOFORGE
    // =============================================================

    public static Instance installNeoForge(
            String name,
            String minecraftVersion
    ) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for neo forge...");

        return installNeoForge(name, minecraftVersion,
                NeoForgeInstaller.findLatestLoaderVersion(minecraftVersion));
    }

    public static Instance installNeoForge(
            String name,
            String minecraftVersion,
            String loaderVersion
    ) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for neo forge...");

        if (loaderVersion == null || loaderVersion.isBlank()) {
            throw new IllegalArgumentException("NeoForge version cannot be empty.");
        }

        JsonNode vanillaMetadata = MinecraftVersionResolver.downloadMetadata(minecraftVersion);
        Instance instance = InstanceManager.createInstance(
                name, minecraftVersion, "NeoForge", loaderVersion);

        try {
            MinecraftFileInstaller.installClient(instance, vanillaMetadata);
            MinecraftFileInstaller.installLibraries(vanillaMetadata);
            NativeInstaller.extract(instance, vanillaMetadata);
            AssetInstaller.install(instance, vanillaMetadata);
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing NeoForge components.");
            NeoForgeInstaller.installNeoForge(instance, loaderVersion);
            InstanceManager.markInstallationComplete(instance);
            return instance;
        } catch (Exception e) {
            try {
                InstanceManager.deleteInstance(instance);
            } catch (Exception ignored) {
            }
            throw e;
        }
    }

    // =============================================================
    // FABRIC
    // =============================================================

    public static Instance installFabric(
            String name,
            String minecraftVersion
    ) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for fabric...");

        return installFabric(
                name,
                minecraftVersion,
                FabricInstaller.findLatestLoaderVersion(minecraftVersion)
        );
    }

    /**
     * Install Fabric using an explicitly selected loader version.
     * This is required for importing modpacks that pin a specific loader.
     */
    public static Instance installFabric(
            String name,
            String minecraftVersion,
            String loaderVersion
    ) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for fabric...");

        if (loaderVersion == null || loaderVersion.isBlank()) {
            throw new IllegalArgumentException("Fabric Loader version cannot be empty.");
        }

        System.out.println(
                "Installing Fabric "
                        + loaderVersion
                        + " for Minecraft "
                        + minecraftVersion
        );

        JsonNode vanillaMetadata =
                MinecraftVersionResolver.downloadMetadata(
                        minecraftVersion
                );

        Instance instance =
                InstanceManager.createInstance(
                        name,
                        minecraftVersion,
                        "Fabric",
                        loaderVersion
                );

        try {

            // -----------------------------------------------------
            // VANILLA FILES
            // -----------------------------------------------------
            // These downloads are independent. Start them together so
            // a fresh instance is not forced through three network stages.
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_GAME_FILES, "Installing Minecraft client, libraries and assets.");
            java.util.concurrent.ExecutorService executor =
                    java.util.concurrent.Executors.newFixedThreadPool(3);

            try {
                java.util.concurrent.Future<?> clientTask =
                        executor.submit(() -> {
                            try {
                                MinecraftFileInstaller.installClient(
                                        instance,
                                        vanillaMetadata
                                );
                            } catch (Exception e) {
                                throw new java.util.concurrent.CompletionException(e);
                            }
                        });

                java.util.concurrent.Future<?> librariesTask =
                        executor.submit(() -> {
                            try {
                                MinecraftFileInstaller.installLibraries(
                                        vanillaMetadata
                                );
                            } catch (Exception e) {
                                throw new java.util.concurrent.CompletionException(e);
                            }
                        });

                java.util.concurrent.Future<?> assetsTask =
                        executor.submit(() -> {
                            try {
                                AssetInstaller.install(
                                        instance,
                                        vanillaMetadata
                                );
                            } catch (Exception e) {
                                throw new java.util.concurrent.CompletionException(e);
                            }
                        });

                clientTask.get();
                librariesTask.get();
                assetsTask.get();
            } catch (java.util.concurrent.ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof java.util.concurrent.CompletionException
                        && cause.getCause() != null) {
                    cause = cause.getCause();
                }
                if (cause instanceof Exception exception) {
                    throw exception;
                }
                throw new RuntimeException(cause);
            } finally {
                executor.shutdownNow();
            }

            NativeInstaller.extract(
                    instance,
                    vanillaMetadata
            );

            // -----------------------------------------------------
            // FABRIC
            // -----------------------------------------------------

            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Preparing and installing Fabric components.");
            JsonNode fabricProfile =
                    FabricInstaller.downloadProfile(
                            minecraftVersion,
                            loaderVersion
                    );

            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing Fabric components.");
            FabricInstaller.installLibraries(
                    fabricProfile
            );

            JsonNode merged =
                    FabricInstaller.mergeProfile(
                            vanillaMetadata,
                            fabricProfile
                    );

            // -----------------------------------------------------
            // SAVE
            // -----------------------------------------------------

            MinecraftVersionResolver.saveMetadata(
                    instance,
                    merged
            );

            // -----------------------------------------------------
            // COMPLETE
            // -----------------------------------------------------

            InstanceManager.markInstallationComplete(
                    instance
            );

            System.out.println(
                    "Fabric installation complete."
            );

            return instance;

        } catch (Exception e) {

            try {
                InstanceManager.deleteInstance(
                        instance
                );
            } catch (Exception ignored) {
            }

            throw e;
        }
    }

    public static Instance installQuilt(
            String name,
            String minecraftVersion
    ) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for quilt...");

        return installQuilt(name, minecraftVersion,
                QuiltInstaller.findLatestLoaderVersion(minecraftVersion));
    }

    public static Instance installQuilt(
            String name,
            String minecraftVersion,
            String loaderVersion
    ) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for quilt...");

        if (loaderVersion == null || loaderVersion.isBlank()) {
            throw new IllegalArgumentException("Quilt Loader version cannot be empty.");
        }

        JsonNode vanillaMetadata = MinecraftVersionResolver.downloadMetadata(minecraftVersion);
        Instance instance = InstanceManager.createInstance(
                name, minecraftVersion, "Quilt", loaderVersion);

        try {
            MinecraftFileInstaller.installClient(instance, vanillaMetadata);
            MinecraftFileInstaller.installLibraries(vanillaMetadata);
            NativeInstaller.extract(instance, vanillaMetadata);
            AssetInstaller.install(instance, vanillaMetadata);

            JsonNode quiltProfile = QuiltInstaller.downloadProfile(minecraftVersion, loaderVersion);
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing Quilt components.");
            QuiltInstaller.installLibraries(quiltProfile);
            JsonNode merged = QuiltInstaller.mergeProfile(vanillaMetadata, quiltProfile);
            MinecraftVersionResolver.saveMetadata(instance, merged);
            InstanceManager.markInstallationComplete(instance);
            return instance;
        } catch (Exception e) {
            try {
                InstanceManager.deleteInstance(instance);
            } catch (Exception ignored) {
            }
            throw e;
        }
    }

    public static Instance installOrnithe(
            String name,
            String minecraftVersion
    ) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for ornithe...");

        return installOrnithe(name, minecraftVersion,
                OrnitheInstaller.findLatestLoaderVersion(minecraftVersion));
    }

    public static Instance installOrnithe(
            String name,
            String minecraftVersion,
            String loaderVersion
    ) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for ornithe...");

        if (loaderVersion == null || loaderVersion.isBlank()) {
            throw new IllegalArgumentException("Ornithe Loader version cannot be empty.");
        }

        JsonNode vanillaMetadata = MinecraftVersionResolver.downloadMetadata(minecraftVersion);
        Instance instance = InstanceManager.createInstance(
                name, minecraftVersion, "Ornithe", loaderVersion);

        try {
            MinecraftFileInstaller.installClient(instance, vanillaMetadata);
            MinecraftFileInstaller.installLibraries(vanillaMetadata);
            NativeInstaller.extract(instance, vanillaMetadata);
            AssetInstaller.install(instance, vanillaMetadata);

            JsonNode ornitheProfile = OrnitheInstaller.downloadProfile(minecraftVersion, loaderVersion);
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing Ornithe components.");
            OrnitheInstaller.installLibraries(ornitheProfile);
            JsonNode merged = OrnitheInstaller.mergeProfile(vanillaMetadata, ornitheProfile);
            MinecraftVersionResolver.saveMetadata(instance, merged);
            InstanceManager.markInstallationComplete(instance);
            return instance;
        } catch (Exception e) {
            try {
                InstanceManager.deleteInstance(instance);
            } catch (Exception ignored) {
            }
            throw e;
        }
    }

    public static Instance installLegacyFabric(
            String name,
            String minecraftVersion
    ) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for legacy fabric...");

        return installLegacyFabric(name, minecraftVersion,
                LegacyFabricInstaller.findLatestLoaderVersion(minecraftVersion));
    }

    public static Instance installLegacyFabric(
            String name,
            String minecraftVersion,
            String loaderVersion
    ) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for legacy fabric...");

        if (loaderVersion == null || loaderVersion.isBlank()) {
            throw new IllegalArgumentException("Legacy Fabric Loader version cannot be empty.");
        }

        JsonNode vanillaMetadata = MinecraftVersionResolver.downloadMetadata(minecraftVersion);
        Instance instance = InstanceManager.createInstance(
                name, minecraftVersion, "Legacy Fabric", loaderVersion);

        try {
            MinecraftFileInstaller.installClient(instance, vanillaMetadata);
            MinecraftFileInstaller.installLibraries(vanillaMetadata);
            NativeInstaller.extract(instance, vanillaMetadata);
            AssetInstaller.install(instance, vanillaMetadata);

            JsonNode profile = LegacyFabricInstaller.downloadProfile(minecraftVersion, loaderVersion);
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing LegacyFabric components.");
            LegacyFabricInstaller.installLibraries(profile);
            JsonNode merged = LegacyFabricInstaller.mergeProfile(vanillaMetadata, profile);
            MinecraftVersionResolver.saveMetadata(instance, merged);
            InstanceManager.markInstallationComplete(instance);
            return instance;
        } catch (Exception e) {
            try {
                InstanceManager.deleteInstance(instance);
            } catch (Exception ignored) {
            }
            throw e;
        }
    }

    public static Instance installBabric(String name, String minecraftVersion) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for babric...");

        String loaderVersion = BabricInstaller.findLatestLoaderVersion(minecraftVersion);
        JsonNode vanillaMetadata = MinecraftVersionResolver.downloadMetadata(minecraftVersion);
        Instance instance = InstanceManager.createInstance(
                name, minecraftVersion, "Babric", loaderVersion);

        try {
            MinecraftFileInstaller.installClient(instance, vanillaMetadata);
            MinecraftFileInstaller.installLibraries(vanillaMetadata);
            NativeInstaller.extract(instance, vanillaMetadata);
            AssetInstaller.install(instance, vanillaMetadata);

            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Preparing and installing Babric components.");
            JsonNode fabricProfile =
                    BabricInstaller.downloadFabricProfile(minecraftVersion, loaderVersion);
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Preparing and installing Babric components.");
            JsonNode babricOverlay =
                    BabricInstaller.downloadOverlay(fabricProfile);
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing Babric components.");
            BabricInstaller.installLibraries(fabricProfile, babricOverlay);
            JsonNode merged =
                    BabricInstaller.mergeProfile(vanillaMetadata, fabricProfile, babricOverlay);
            // All merged dependencies were installed by their owning
            // metadata resolver above. Re-running the vanilla installer on
            // the merged profile breaks Maven-only loader library entries.
            MinecraftVersionResolver.saveMetadata(instance, merged);
            NativeInstaller.extract(instance, merged);
            InstanceManager.markInstallationComplete(instance);
            return instance;
        } catch (Exception e) {
            try {
                InstanceManager.deleteInstance(instance);
            } catch (Exception ignored) {
            }
            throw e;
        }
    }

    public static Instance installLiteLoader(
            String name,
            String minecraftVersion
    ) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for lite loader...");

        String loaderVersion = LiteLoaderInstaller.findLatestLoaderVersion(minecraftVersion);
        JsonNode vanillaMetadata = MinecraftVersionResolver.downloadMetadata(minecraftVersion);
        Instance instance = InstanceManager.createInstance(
                name, minecraftVersion, "LiteLoader", loaderVersion);
        try {
            MinecraftFileInstaller.installClient(instance, vanillaMetadata);
            MinecraftFileInstaller.installLibraries(vanillaMetadata);
            NativeInstaller.extract(instance, vanillaMetadata);
            AssetInstaller.install(instance, vanillaMetadata);
            MinecraftVersionResolver.saveMetadata(instance, vanillaMetadata);
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing LiteLoader components.");
            LiteLoaderInstaller.install(instance, minecraftVersion);
            InstanceManager.markInstallationComplete(instance);
            return instance;
        } catch (Exception failure) {
            try {
                InstanceManager.deleteInstance(instance);
            } catch (Exception ignored) {
            }
            throw failure;
        }
    }

    public static Instance installRift(
            String name,
            String minecraftVersion
    ) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for rift...");

        String loaderVersion = RiftInstaller.findLatestLoaderVersion(minecraftVersion);
        JsonNode vanillaMetadata = MinecraftVersionResolver.downloadMetadata(minecraftVersion);
        Instance instance = InstanceManager.createInstance(
                name, minecraftVersion, "Rift", loaderVersion);
        try {
            MinecraftFileInstaller.installClient(instance, vanillaMetadata);
            MinecraftFileInstaller.installLibraries(vanillaMetadata);
            NativeInstaller.extract(instance, vanillaMetadata);
            AssetInstaller.install(instance, vanillaMetadata);
            MinecraftVersionResolver.saveMetadata(instance, vanillaMetadata);
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing Rift components.");
            RiftInstaller.install(instance);
            InstanceManager.markInstallationComplete(instance);
            return instance;
        } catch (Exception failure) {
            try {
                InstanceManager.deleteInstance(instance);
            } catch (Exception ignored) {
            }
            throw failure;
        }
    }

    public static Instance installSteinLoader(
            String name,
            String minecraftVersion
    ) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for stein loader...");

        if (!SteinInstaller.supportsMinecraftVersion(minecraftVersion)) {
            throw new IllegalArgumentException("Stein Loader supports Minecraft 1.8.9 only.");
        }

        String loaderVersion = SteinInstaller.findLatestLoaderVersion();
        JsonNode vanillaMetadata = MinecraftVersionResolver.downloadMetadata(minecraftVersion);
        Instance instance = InstanceManager.createInstance(
                name, minecraftVersion, "Stein", loaderVersion);

        try {
            MinecraftFileInstaller.installClient(instance, vanillaMetadata);
            MinecraftFileInstaller.installLibraries(vanillaMetadata);
            NativeInstaller.extract(instance, vanillaMetadata);
            AssetInstaller.install(instance, vanillaMetadata);
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing Stein components.");
            SteinInstaller.install(instance, vanillaMetadata);
            InstanceManager.markInstallationComplete(instance);
            return instance;
        } catch (Exception failure) {
            try {
                InstanceManager.deleteInstance(instance);
            } catch (Exception cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    public static Instance installModLoader(
            String name,
            String minecraftVersion
    ) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for mod loader...");

        String loaderVersion = ModLoaderInstaller.findLatestLoaderVersion(minecraftVersion);
        JsonNode vanillaMetadata = MinecraftVersionResolver.downloadMetadata(minecraftVersion);
        Instance instance = InstanceManager.createInstance(
                name, minecraftVersion, "ModLoader", loaderVersion);
        try {
            MinecraftFileInstaller.installClient(instance, vanillaMetadata);
            MinecraftFileInstaller.installLibraries(vanillaMetadata);
            NativeInstaller.extract(instance, vanillaMetadata);
            AssetInstaller.install(instance, vanillaMetadata);
            MinecraftVersionResolver.saveMetadata(instance, vanillaMetadata);
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing ModLoader components.");
            ModLoaderInstaller.install(instance);
            InstanceManager.markInstallationComplete(instance);
            return instance;
        } catch (Exception failure) {
            try {
                InstanceManager.deleteInstance(instance);
            } catch (Exception ignored) {
            }
            throw failure;
        }
    }

    public static Instance installNilLoader(
            String name,
            String minecraftVersion
    ) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for nil loader...");

        return installNilLoader(name, minecraftVersion,
                NilLoaderInstaller.findLatestLoaderVersion(minecraftVersion));
    }

    public static Instance installNilLoader(
            String name,
            String minecraftVersion,
            String loaderVersion
    ) throws Exception {
        InstanceInstallationProgress.report(
                InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                "Preparing Minecraft " + minecraftVersion + " for nil loader...");

        if (loaderVersion == null || loaderVersion.isBlank()) {
            throw new IllegalArgumentException("NilLoader version cannot be empty.");
        }
        JsonNode vanillaMetadata =
                MinecraftVersionResolver.downloadMetadata(minecraftVersion);
        Instance instance = InstanceManager.createInstance(
                name, minecraftVersion, "NilLoader", loaderVersion);

        try {
            MinecraftFileInstaller.installClient(instance, vanillaMetadata);
            MinecraftFileInstaller.installLibraries(vanillaMetadata);
            NativeInstaller.extract(instance, vanillaMetadata);
            AssetInstaller.install(instance, vanillaMetadata);

            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing NilLoader components.");
            NilLoaderInstaller.install(instance, loaderVersion);
            MinecraftVersionResolver.saveMetadata(instance, vanillaMetadata);
            InstanceManager.markInstallationComplete(instance);
            return instance;
        } catch (Exception failure) {
            try {
                InstanceManager.deleteInstance(instance);
            } catch (Exception ignored) {
            }
            throw failure;
        }
    }

    public static Instance updateMinecraftVersion(
            Instance instance,
            String minecraftVersion
    ) throws Exception {
        return updateMinecraftVersion(instance, minecraftVersion, null);
    }

    /**
     * Rebuilds the instance for a target Minecraft release and an already
     * resolved loader release. The explicit loader version is resolved against
     * the target Minecraft version before any instance files are changed.
     */
    public static Instance updateMinecraftVersion(
            Instance instance,
            String minecraftVersion,
            String requestedLoaderVersion
    ) throws Exception {

        if (instance == null) {
            throw new IllegalArgumentException(
                    "Instance cannot be null."
            );
        }

        if (minecraftVersion == null
                || minecraftVersion.isBlank()) {

            throw new IllegalArgumentException(
                    "Minecraft version cannot be empty."
            );
        }

        minecraftVersion =
                minecraftVersion.trim();

        if ("Stein".equalsIgnoreCase(instance.getLoader())) {
            throw new IllegalStateException(
                    "Stein instances are pinned to Minecraft 1.8.9 and cannot change game versions.");
        }

        System.out.println(
                "[Vanta Repair] Updating Minecraft version: "
                        + instance.getMinecraftVersion()
                        + " -> "
                        + minecraftVersion
        );

        /*
         * ---------------------------------------------------------
         * 1. DOWNLOAD TARGET MINECRAFT METADATA
         * ---------------------------------------------------------
         */

        JsonNode vanillaMetadata =
                MinecraftVersionResolver.downloadMetadata(
                        minecraftVersion
                );

        // A version update can replace the client runtime and loader profile.
        // Preserve user-managed content before the first instance mutation.
        InstanceRecoveryService.createRecoveryPoint(
                instance,
                "Recovery point before changing Minecraft version"
        );

        String loader = instance.getLoader();
        String loaderVersion = requestedLoaderVersion == null || requestedLoaderVersion.isBlank()
                ? instance.getLoaderVersion() : requestedLoaderVersion;
        // Loader installers such as Forge and NeoForge validate against the
        // Minecraft version stored on the Instance object, not just metadata.
        instance = new Instance(instance.getId(), instance.getName(), minecraftVersion,
                loader, loaderVersion, instance.getDirectory(), instance.getIcon());

        /*
         * ---------------------------------------------------------
         * 2. INSTALL TARGET MINECRAFT RUNTIME
         * ---------------------------------------------------------
         *
         * These methods are SHA-1 verified and only replace files
         * when the existing file does not match the target metadata.
         */

        MinecraftFileInstaller.installClient(
                instance,
                vanillaMetadata
        );

        MinecraftFileInstaller.installLibraries(
                vanillaMetadata
        );

        NativeInstaller.extract(
                instance,
                vanillaMetadata
        );

        AssetInstaller.install(
                instance,
                vanillaMetadata
        );

        /*
         * ---------------------------------------------------------
         * 3. REBUILD LOADER PROFILE
         * ---------------------------------------------------------
         */

        JsonNode finalMetadata =
                vanillaMetadata;

        if ("Fabric".equalsIgnoreCase(loader)) {

            if (loaderVersion == null
                    || loaderVersion.isBlank()) {

                throw new IllegalStateException(
                        "Fabric Loader version is missing."
                );
            }

            System.out.println(
                    "[Vanta Repair] Using Fabric Loader "
                            + loaderVersion
            );

            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Preparing and installing Fabric components.");
            JsonNode fabricProfile =
                    FabricInstaller.downloadProfile(
                            minecraftVersion,
                            loaderVersion
                    );

            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing Fabric components.");
            FabricInstaller.installLibraries(
                    fabricProfile
            );

            finalMetadata =
                    FabricInstaller.mergeProfile(
                            vanillaMetadata,
                            fabricProfile
                    );
        }

        if ("Quilt".equalsIgnoreCase(loader)) {
            // Existing instances may have a loader version pinned from an old
            // installation. Refresh it during repair/version rebuild so an
            // obsolete ASM bundled by that loader cannot keep breaking launch.
            String latestQuiltVersion =
                    QuiltInstaller.findLatestLoaderVersion(minecraftVersion);
            if (!latestQuiltVersion.equals(loaderVersion)) {
                System.out.println(
                        "[Vanta Repair] Updating Quilt Loader "
                                + (loaderVersion == null || loaderVersion.isBlank()
                                ? "(unknown)" : loaderVersion)
                                + " -> " + latestQuiltVersion
                );
                loaderVersion = latestQuiltVersion;
            }
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Preparing and installing Quilt components.");
            JsonNode quiltProfile =
                    QuiltInstaller.downloadProfile(minecraftVersion, loaderVersion);
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing Quilt components.");
            QuiltInstaller.installLibraries(quiltProfile);
            finalMetadata =
                    QuiltInstaller.mergeProfile(vanillaMetadata, quiltProfile);
        }

        if ("Ornithe".equalsIgnoreCase(loader)) {
            if (loaderVersion == null || loaderVersion.isBlank()) {
                throw new IllegalStateException("Ornithe Loader version is missing.");
            }
            JsonNode ornitheProfile = OrnitheInstaller.downloadProfile(minecraftVersion, loaderVersion);
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing Ornithe components.");
            OrnitheInstaller.installLibraries(ornitheProfile);
            finalMetadata = OrnitheInstaller.mergeProfile(vanillaMetadata, ornitheProfile);
        }

        if ("Legacy Fabric".equalsIgnoreCase(loader)) {
            if (loaderVersion == null || loaderVersion.isBlank()) {
                throw new IllegalStateException("Legacy Fabric Loader version is missing.");
            }
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Preparing and installing LegacyFabric components.");
            JsonNode legacyFabricProfile =
                    LegacyFabricInstaller.downloadProfile(minecraftVersion, loaderVersion);
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing LegacyFabric components.");
            LegacyFabricInstaller.installLibraries(legacyFabricProfile);
            finalMetadata =
                    LegacyFabricInstaller.mergeProfile(vanillaMetadata, legacyFabricProfile);
        }

        if ("Babric".equalsIgnoreCase(loader)) {
            String babricLoaderVersion = loaderVersion;
            if (babricLoaderVersion == null || babricLoaderVersion.isBlank()) {
                babricLoaderVersion = BabricInstaller.findLatestLoaderVersion(minecraftVersion);
            }
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Preparing and installing Babric components.");
            JsonNode babricFabricProfile =
                    BabricInstaller.downloadFabricProfile(minecraftVersion, babricLoaderVersion);
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Preparing and installing Babric components.");
            JsonNode babricOverlay =
                    BabricInstaller.downloadOverlay(babricFabricProfile);
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing Babric components.");
            BabricInstaller.installLibraries(babricFabricProfile, babricOverlay);
            finalMetadata = BabricInstaller.mergeProfile(
                    vanillaMetadata, babricFabricProfile, babricOverlay);
            MinecraftFileInstaller.installLibraries(finalMetadata);
            NativeInstaller.extract(instance, finalMetadata);
        }

        if ("NeoForge".equalsIgnoreCase(loader)) {
            if (loaderVersion == null || loaderVersion.isBlank()) {
                throw new IllegalStateException("NeoForge version is missing.");
            }
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing NeoForge components.");
            NeoForgeInstaller.installNeoForge(instance, loaderVersion);
            Path neoForgeMetadata = instance.getDirectory()
                    .resolve("minecraft")
                    .resolve("version.json");
            if (!Files.isRegularFile(neoForgeMetadata)) {
                throw new IllegalStateException(
                        "NeoForge installation did not produce version metadata.");
            }
            finalMetadata = new dev.itsdropper.vanta.json.ObjectMapper()
                    .readTree(neoForgeMetadata.toFile());
        }

        if ("Forge".equalsIgnoreCase(loader)) {

            if (loaderVersion == null || loaderVersion.isBlank()) {
                throw new IllegalStateException("Forge Loader version is missing.");
            }

            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing Forge components.");
            ForgeInstaller.installForge(instance, loaderVersion);

            Path forgeMetadata =
                    instance.getDirectory()
                            .resolve("minecraft")
                            .resolve("version.json");

            if (!Files.exists(forgeMetadata)) {
                throw new IllegalStateException(
                        "Forge installation did not produce version metadata."
                );
            }

            finalMetadata =
                    new dev.itsdropper.vanta.json.ObjectMapper()
                            .readTree(forgeMetadata.toFile());
        }
        /*
         * ---------------------------------------------------------
         * 4. SAVE FINAL VERSION METADATA
         * ---------------------------------------------------------
         */

        MinecraftVersionResolver.saveMetadata(
                instance,
                finalMetadata
        );

        if ("NilLoader".equalsIgnoreCase(loader)) {
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing NilLoader components.");
            NilLoaderInstaller.install(instance);
        }

        if ("ModLoader".equalsIgnoreCase(loader)) {
            loaderVersion = ModLoaderInstaller.findLatestLoaderVersion(minecraftVersion);
            MinecraftVersionResolver.saveMetadata(instance, vanillaMetadata);
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing ModLoader components.");
            ModLoaderInstaller.install(instance);
        }

        if ("LiteLoader".equalsIgnoreCase(loader)) {
            dev.itsdropper.vanta.launcher.loader.LoaderStackManager.clear(instance);
            MinecraftVersionResolver.saveMetadata(instance, vanillaMetadata);
            loaderVersion = LiteLoaderInstaller.install(instance, minecraftVersion);
            finalMetadata = new dev.itsdropper.vanta.json.ObjectMapper()
                    .readTree(instance.getDirectory().resolve("minecraft").resolve("version.json").toFile());
        }

        if ("Rift".equalsIgnoreCase(loader)) {
            dev.itsdropper.vanta.launcher.loader.LoaderStackManager.clear(instance);
            MinecraftVersionResolver.saveMetadata(instance, vanillaMetadata);
            loaderVersion = RiftInstaller.findLatestLoaderVersion(minecraftVersion);
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER, "Installing Rift components.");
            RiftInstaller.install(instance);
            finalMetadata = new dev.itsdropper.vanta.json.ObjectMapper()
                    .readTree(instance.getDirectory().resolve("minecraft").resolve("version.json").toFile());
        }

        if (!"LiteLoader".equalsIgnoreCase(loader) && !"Rift".equalsIgnoreCase(loader)) {
            dev.itsdropper.vanta.launcher.loader.LoaderStackManager.refreshBaseAndApply(instance);
        }

        if ("VantaLoader".equalsIgnoreCase(loader)) {
            if ("nightly".equals(loaderVersion)
                    || (loaderVersion != null && loaderVersion.matches("nightly-[0-9a-f]{40}"))) {
                loaderVersion = VantaLoaderInstaller.findLatestLoaderVersion();
                instance = new Instance(instance.getId(), instance.getName(), minecraftVersion,
                        loader, loaderVersion, instance.getDirectory(), instance.getIcon());
            }
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER,
                    "Updating Mojang client mappings for VantaLoader.");
            MinecraftMappingsInstaller.install(instance, vanillaMetadata);
            InstanceInstallationProgress.report(InstanceInstallationProgress.Stage.INSTALLING_LOADER,
                    "Installing the VantaLoader agent for the selected Minecraft version.");
            VantaLoaderInstaller.install(instance, loaderVersion);
        }

        /*
         * ---------------------------------------------------------
         * 5. UPDATE INSTANCE METADATA
         * ---------------------------------------------------------
         */

        Instance updatedInstance =
                InstanceManager.updateMinecraftVersion(
                        instance,
                        minecraftVersion,
                        loaderVersion
                );

        System.out.println(
                "[Vanta Repair] Minecraft version updated successfully."
        );

        return updatedInstance;
    }
}