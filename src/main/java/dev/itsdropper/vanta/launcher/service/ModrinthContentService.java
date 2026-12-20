package dev.itsdropper.vanta.launcher.service;

import dev.itsdropper.vanta.launcher.instance.DownloadUtil;
import dev.itsdropper.vanta.launcher.instance.MrpackInstaller;
import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthClient;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthContentType;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthFile;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthProject;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthSearchResult;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthVersion;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class ModrinthContentService {

    private final ModrinthService modrinthService;
    private final ModrinthClient client;

    public ModrinthContentService() {
        this.modrinthService = new ModrinthService();
        this.client = new ModrinthClient();
    }

    public List<ModrinthProject> search(
            String query,
            ModrinthContentType type,
            String minecraftVersion
    ) throws IOException, InterruptedException {
        return modrinthService.search(query, type, null, minecraftVersion);
    }

    public List<ModrinthProject> search(
            String query,
            ModrinthContentType type,
            String loader,
            String minecraftVersion
    ) throws IOException, InterruptedException {
        return modrinthService.search(query, type, loader, minecraftVersion);
    }

    public List<ModrinthProject> getMostDownloaded(
            ModrinthContentType type,
            String loader,
            String minecraftVersion
    ) throws IOException, InterruptedException {
        ModrinthSearchResult result = client.getMostDownloaded(type, loader, minecraftVersion);
        if (result == null || result.getHits() == null) {
            return List.of();
        }

        List<ModrinthProject> projects = new ArrayList<>();
        for (var hit : result.getHits()) {
            ModrinthProject project = client.getProject(hit.getProjectId());
            if (project == null) {
                continue;
            }

            String bannerUrl = hit.getBannerUrl();
            if (bannerUrl != null && !bannerUrl.isBlank()) {
                project.setBannerUrl(bannerUrl);
            }
            projects.add(project);
        }

        return projects;
    }

    public void installResourcePack(
            Instance instance,
            ModrinthProject project
    ) throws IOException, InterruptedException {
        modrinthService.installResourcePack(instance, project);
    }

    public void installShader(
            Instance instance,
            ModrinthProject project
    ) throws IOException, InterruptedException {
        modrinthService.installShader(instance, project);
    }

    public void installDataPack(
            Instance instance,
            ModrinthProject project
    ) throws IOException, InterruptedException {
        modrinthService.installDataPack(instance, project);
    }

    public Instance installModpack(ModrinthProject project) throws Exception {
        if (project == null || project.getProjectId() == null || project.getProjectId().isBlank()) {
            throw new IllegalArgumentException("A valid Modrinth modpack is required.");
        }

        dev.itsdropper.vanta.ui.components.NotificationManager notifications =
                dev.itsdropper.vanta.ui.components.NotificationManager.getGlobal();
        if (notifications != null) {
            notifications.showProgress("Installing " + project.getTitle(),
                    "Resolving the modpack version...");
        }

        Path tempFile = null;
        try {
            List<ModrinthVersion> versions = client.getVersions(project.getProjectId());
            if (versions == null || versions.isEmpty()) {
                throw new IOException("No versions found for modpack: " + project.getTitle());
            }

            ModrinthVersion selectedVersion = findModpackVersion(versions);
            if (selectedVersion == null) {
                throw new IOException("No .mrpack file found for modpack: " + project.getTitle());
            }

            ModrinthFile file = findMrpackFile(selectedVersion);
            tempFile = Files.createTempFile("vanta-modpack-", ".mrpack");
            if (notifications != null) {
                notifications.reportOperationProgress("Installing " + project.getTitle(),
                        "Downloading and verifying the modpack archive...");
            }
            DownloadUtil.downloadFile(file.getUrl(), tempFile);
            if (notifications != null) {
                notifications.reportOperationProgress("Installing " + project.getTitle(),
                        "Importing the modpack and resolving its files...");
            }
            Instance imported = MrpackInstaller.importMrpack(tempFile);
            if (notifications != null) {
                notifications.finishProgress("Modpack installed",
                        project.getTitle() + " has been imported successfully.");
            }
            return imported;
        } catch (Exception failure) {
            if (notifications != null) {
                notifications.failProgress("Modpack installation failed",
                        failure.getMessage() == null
                                ? "Vanta could not import " + project.getTitle() + "."
                                : failure.getMessage());
            }
            throw failure;
        } finally {
            if (tempFile != null) Files.deleteIfExists(tempFile);
        }
    }

    private ModrinthVersion findModpackVersion(List<ModrinthVersion> versions) {
        for (ModrinthVersion version : versions) {
            if (findMrpackFile(version) != null) {
                return version;
            }
        }
        return null;
    }

    private ModrinthFile findMrpackFile(ModrinthVersion version) {
        if (version == null || version.getFiles() == null) {
            return null;
        }

        for (ModrinthFile file : version.getFiles()) {
            if (file == null || file.getFilename() == null) {
                continue;
            }
            if (file.getFilename().toLowerCase(Locale.ROOT).endsWith(".mrpack")) {
                return file;
            }
        }

        return null;
    }
}