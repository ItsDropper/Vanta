package dev.itsdropper.vanta.launcher.bundle;

import dev.itsdropper.vanta.launcher.instance.InstanceInstaller;
import dev.itsdropper.vanta.launcher.instance.InstanceManager;
import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthProject;
import dev.itsdropper.vanta.launcher.service.GitHubReleaseModInstaller;
import dev.itsdropper.vanta.launcher.service.ModrinthService;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Creates an instance from a Vanta profile manifest and installs the selected mods.
 *
 * <p>Required components must install or the whole instance is rolled back. Optional
 * mods that have no build for the chosen Minecraft version are skipped and reported,
 * so a mod that has not been updated yet never blocks the pack.</p>
 */
public final class VantaProfileInstaller {
    /** Used when Modrinth has no Vanta Client build for the chosen version. */
    private static final VantaBundleManifest.GitHubRelease CLIENT_FALLBACK =
            new VantaBundleManifest.GitHubRelease("ItsDropper/Vanta-Client", "dropperutils-");

    @FunctionalInterface
    public interface Progress {
        void update(String message, double fraction);
    }

    public record Result(Instance instance, List<String> installedProjects, List<String> skippedProjects) {
    }

    private VantaProfileInstaller() {
    }

    public static Result install(
            VantaBundleManifest manifest,
            String name,
            String minecraftVersion,
            Set<String> selectedBundles,
            Set<String> selectedMods,
            Progress progress
    ) throws Exception {
        VantaBundleResolver.Resolution resolution = new VantaBundleResolver().resolve(
                manifest, minecraftVersion, manifest.loader(), selectedBundles, selectedMods);

        progress.update("Installing Minecraft " + minecraftVersion + "…", 0.02);
        Instance instance = null;
        try {
            instance = createInstance(manifest.loader(), name, minecraftVersion);
            progress.update("Minecraft is ready", 0.55);

            ModrinthService modrinth = new ModrinthService();
            List<VantaBundleResolver.ResolvedMod> modrinthMods = resolution.mods().stream()
                    .filter(mod -> mod.githubRelease() == null).toList();
            List<VantaBundleResolver.ResolvedMod> releaseMods = resolution.mods().stream()
                    .filter(mod -> mod.githubRelease() != null).toList();

            Map<String, ModrinthService.ResolvedMod> graph = new LinkedHashMap<>();
            Set<String> installed = new LinkedHashSet<>();
            List<String> skipped = new ArrayList<>();
            List<VantaBundleResolver.ResolvedMod> needFallback = new ArrayList<>();

            int total = Math.max(1, modrinthMods.size());
            int done = 0;
            for (VantaBundleResolver.ResolvedMod mod : modrinthMods) {
                progress.update("Checking " + mod.projectId() + "…", 0.55 + 0.25 * done / total);
                done++;
                try {
                    ModrinthProject project = modrinth.getProjectBySlug(mod.projectId());
                    if (project == null) {
                        throw new IOException("Modrinth project was not found: " + mod.projectId());
                    }
                    Map<String, String> pinned = new LinkedHashMap<>();
                    if (mod.versionId() != null) pinned.put(mod.projectId(), mod.versionId());
                    for (ModrinthService.ResolvedMod resolved : modrinth.resolveModGraph(instance, List.of(project), pinned)) {
                        graph.putIfAbsent(resolved.projectId(), resolved);
                    }
                    installed.add(mod.projectId());
                } catch (IOException unavailable) {
                    if ("vanta-client-itzdropper".equals(mod.projectId())) {
                        needFallback.add(mod);
                    } else if (mod.required()) {
                        throw unavailable;
                    } else {
                        skipped.add(mod.projectId());
                    }
                }
            }

            if (!graph.isEmpty()) {
                progress.update("Downloading " + graph.size() + " mods…", 0.82);
                modrinth.installResolvedGraph(instance, new ArrayList<>(graph.values()));
            }

            List<VantaBundleResolver.ResolvedMod> releases = new ArrayList<>(releaseMods);
            for (VantaBundleResolver.ResolvedMod mod : needFallback) {
                releases.add(new VantaBundleResolver.ResolvedMod(
                        mod.projectId(), null, mod.bundleId(), mod.required(), CLIENT_FALLBACK));
            }
            for (VantaBundleResolver.ResolvedMod mod : releases) {
                progress.update("Downloading the latest Vanta Client…", 0.92);
                new GitHubReleaseModInstaller().installLatest(instance, mod.githubRelease(), minecraftVersion);
                installed.add(mod.projectId());
            }

            List<String> managed = new ArrayList<>(graph.keySet());
            for (String project : installed) {
                if (!managed.contains(project)) managed.add(project);
            }
            new VantaBundleManifestSnapshotStore().save(instance, manifest);
            new VantaBundleStateStore().save(instance, new VantaBundleState(
                    VantaBundleState.SUPPORTED_SCHEMA_VERSION,
                    resolution.profileId(),
                    resolution.profileVersion(),
                    resolution.selectedBundleIds(),
                    selectedMods == null ? List.of() : selectedMods.stream().sorted().toList(),
                    managed,
                    null));
            progress.update("Done", 1.0);
            return new Result(instance, List.copyOf(installed), List.copyOf(skipped));
        } catch (Throwable failure) {
            if (instance != null) {
                try {
                    InstanceManager.deleteInstance(instance);
                } catch (IOException cleanupFailure) {
                    failure.addSuppressed(cleanupFailure);
                }
            }
            if (failure instanceof Exception exception) {
                throw exception;
            }
            throw new IOException(failure.getMessage(), failure);
        }
    }

    private static Instance createInstance(String loader, String name, String version) throws Exception {
        return switch (loader) {
            case "vanta-loader" -> InstanceInstaller.installVantaLoader(name, version);
            case "fabric" -> InstanceInstaller.installFabric(name, version);
            case "quilt" -> InstanceInstaller.installQuilt(name, version);
            case "forge" -> InstanceInstaller.installForge(name, version);
            case "neoforge" -> InstanceInstaller.installNeoForge(name, version);
            case "ornithe" -> InstanceInstaller.installOrnithe(name, version);
            case "legacy-fabric" -> InstanceInstaller.installLegacyFabric(name, version);
            case "babric" -> InstanceInstaller.installBabric(name, version);
            case "nilloader" -> InstanceInstaller.installNilLoader(name, version);
            case "liteloader" -> InstanceInstaller.installLiteLoader(name, version);
            case "modloader" -> InstanceInstaller.installModLoader(name, version);
            case "rift" -> InstanceInstaller.installRift(name, version);
            case "stein" -> InstanceInstaller.installSteinLoader(name, version);
            default -> throw new IOException("This Vanta profile uses an unsupported loader: " + loader);
        };
    }
}
