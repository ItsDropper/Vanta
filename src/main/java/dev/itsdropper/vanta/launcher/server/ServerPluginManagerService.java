package dev.itsdropper.vanta.launcher.server;

import dev.itsdropper.vanta.json.ObjectMapper;
import dev.itsdropper.vanta.json.SerializationFeature;
import dev.itsdropper.vanta.json.TypeReference;
import dev.itsdropper.vanta.launcher.instance.DownloadUtil;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthClient;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthContentType;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthFile;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthProject;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthSearchHit;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthSearchResult;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthVersion;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Local-first Modrinth plugin management for Java servers supported by Vanta.
 * Plugin jars are installed only into the selected server's plugins directory.
 */
public final class ServerPluginManagerService {
    private static final ObjectMapper MAPPER =
            new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private static final int SEARCH_LIMIT = 30;
    private static final long MAX_PLUGIN_BYTES = 512L * 1024L * 1024L;

    private final ServerManagerService servers;
    private final ModrinthClient client;

    public ServerPluginManagerService(ServerManagerService servers) {
        this(servers, new ModrinthClient());
    }

    ServerPluginManagerService(ServerManagerService servers, ModrinthClient client) {
        this.servers = Objects.requireNonNull(servers, "servers");
        this.client = Objects.requireNonNull(client, "client");
    }

    public List<ModrinthSearchHit> search(String query) throws IOException, InterruptedException {
        ModrinthSearchResult result = client.searchPage(
                query == null ? "" : query.trim(),
                ModrinthContentType.PLUGIN,
                List.of(), List.of(), List.of(),
                "downloads", SEARCH_LIMIT, 0
        );
        return result == null || result.getHits() == null
                ? List.of() : List.copyOf(result.getHits());
    }

    public List<ModrinthVersion> versions(String projectId) throws IOException, InterruptedException {
        ModrinthProject project = client.getProject(projectId);
        if (project == null || !ModrinthContentType.PLUGIN.getApiValue().equals(project.getProjectType())) {
            throw new IOException("The selected Modrinth project is not a server plugin.");
        }
        List<ModrinthVersion> versions = client.getVersions(projectId);
        if (versions == null) return List.of();
        return versions.stream()
                .filter(Objects::nonNull)
                .filter(version -> version.getId() != null && !version.getId().isBlank())
                .filter(version -> version.getProjectId() == null
                        || version.getProjectId().isBlank()
                        || projectId.equals(version.getProjectId()))
                .toList();
    }

    public List<InstalledPlugin> installed(String serverId) throws IOException {
        ServerManagerService.Profile profile = requireProfile(serverId);
        Path pluginDirectory = pluginDirectory(profile, false);
        if (!Files.isDirectory(pluginDirectory)) return List.of();

        List<ManagedPlugin> managed = loadRegistry(profile);
        List<InstalledPlugin> result = new ArrayList<>();
        try (var files = Files.list(pluginDirectory)) {
            for (Path file : files.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString().toLowerCase(Locale.ROOT)))
                    .toList()) {
                String filename = file.getFileName().toString();
                ManagedPlugin record = managed.stream()
                        .filter(item -> filename.equals(item.filename))
                        .findFirst().orElse(null);
                result.add(new InstalledPlugin(
                        filename,
                        record == null ? null : record.projectId,
                        record == null ? null : record.versionId,
                        record == null ? null : record.versionNumber,
                        record == null ? null : record.title,
                        Files.size(file)
                ));
            }
        }
        return List.copyOf(result);
    }

    public Path install(
            String serverId,
            String projectId,
            ModrinthVersion requestedVersion,
            Consumer<String> progress
    ) throws IOException, InterruptedException {
        return servers.withServerStopped(serverId,
                () -> installWhileStopped(serverId, projectId, requestedVersion, progress));
    }

    private Path installWhileStopped(
            String serverId,
            String projectId,
            ModrinthVersion requestedVersion,
            Consumer<String> progress
    ) throws IOException, InterruptedException {
        if (projectId == null || !projectId.matches("[A-Za-z0-9]{1,64}") || requestedVersion == null
                || requestedVersion.getId() == null || requestedVersion.getId().isBlank()) {
            throw new IllegalArgumentException("A plugin project and release are required.");
        }

        ModrinthProject project = client.getProject(projectId);
        if (project == null || !ModrinthContentType.PLUGIN.getApiValue().equals(project.getProjectType())) {
            throw new IOException("Only Modrinth plugin projects can be installed in a server.");
        }
        List<ModrinthVersion> releases = client.getVersions(projectId);
        ModrinthVersion version = releases == null ? null : releases.stream()
                .filter(candidate -> candidate != null && requestedVersion.getId().equals(candidate.getId()))
                .filter(candidate -> candidate.getProjectId() == null
                        || candidate.getProjectId().isBlank()
                        || projectId.equals(candidate.getProjectId()))
                .findFirst().orElse(null);
        if (version == null) throw new IOException("The selected release no longer belongs to this project.");

        ModrinthFile artifact = selectJar(version);
        URI downloadUri = validateDownloadUrl(artifact.getUrl());
        String filename = safeJarFilename(artifact.getFilename());
        if (artifact.getSize() < 0 || artifact.getSize() > MAX_PLUGIN_BYTES) {
            throw new IOException("The selected plugin exceeds Vanta's 512 MB safety limit.");
        }

        ServerManagerService.Profile profile = requireProfile(serverId);
        Path pluginDirectory = pluginDirectory(profile, true);
        List<ManagedPlugin> registry = loadRegistry(profile);
        ManagedPlugin previous = registry.stream()
                .filter(Objects::nonNull)
                .filter(item -> projectId.equals(item.projectId))
                .findFirst().orElse(null);

        if (previous != null && version.getId().equals(previous.versionId)
                && previous.filename != null) {
            Path current = pluginDirectory.resolve(previous.filename).normalize();
            if (current.startsWith(pluginDirectory) && Files.isRegularFile(current)) return current;
        }

        // Never download over the currently installed JAR. Stage each selected
        // release under a distinct filename, persist the registry, then remove
        // the old artifact only after the replacement is safely in place.
        Path target = pluginDirectory.resolve(filename).normalize();
        if (!target.startsWith(pluginDirectory)) throw new IOException("Invalid plugin filename.");
        if (Files.exists(target)) {
            String versionToken = version.getVersionNumber() == null
                    ? version.getId()
                    : version.getVersionNumber().replaceAll("[^A-Za-z0-9._-]", "_");
            if (versionToken.length() > 48) versionToken = versionToken.substring(0, 48);
            target = pluginDirectory.resolve(projectId + "-" + versionToken + "-" + filename).normalize();
        }
        if (Files.exists(target)) {
            target = pluginDirectory.resolve(projectId + "-" + UUID.randomUUID() + "-" + filename).normalize();
        }

        Consumer<String> listener = progress == null ? ignored -> { } : progress;
        listener.accept("Downloading " + project.getTitle() + "…");
        String expectedSha1 = artifact.getHashes().get("sha1");
        try {
            DownloadUtil.downloadFile(downloadUri.toString(), target, expectedSha1);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw interrupted;
        } catch (IOException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IOException("Plugin download failed: " + failure.getMessage(), failure);
        }
        if (!Files.isRegularFile(target)) throw new IOException("Plugin download did not produce a file.");
        if (artifact.getSize() > 0 && Files.size(target) != artifact.getSize()) {
            Files.deleteIfExists(target);
            throw new IOException("Downloaded plugin size does not match Modrinth's release metadata.");
        }

        ManagedPlugin replacement = new ManagedPlugin();
        replacement.projectId = projectId;
        replacement.versionId = version.getId();
        replacement.versionNumber = version.getVersionNumber();
        replacement.title = project.getTitle();
        replacement.filename = target.getFileName().toString();
        List<ManagedPlugin> updated = new ArrayList<>(registry);
        updated.removeIf(item -> item == null || projectId.equals(item.projectId));
        updated.add(replacement);
        try {
            saveRegistry(profile, updated);
        } catch (IOException failure) {
            if (previous == null || !target.getFileName().toString().equals(previous.filename)) {
                try { Files.deleteIfExists(target); } catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            }
            throw failure;
        }

        if (previous != null && previous.filename != null
                && !previous.filename.equals(replacement.filename)) {
            Path old = pluginDirectory.resolve(previous.filename).normalize();
            if (old.startsWith(pluginDirectory)) {
                try { Files.deleteIfExists(old); }
                catch (IOException cleanup) {
                    listener.accept("New version installed; old file could not be removed: " + cleanup.getMessage());
                }
            }
        }
        listener.accept("Installed " + project.getTitle() + " " + version.getVersionNumber() + ".");
        return target;
    }

    public void remove(String serverId, String filename) throws IOException {
        try {
            servers.withServerStopped(serverId, () -> {
                removeWhileStopped(serverId, filename);
                return null;
            });
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Plugin removal was interrupted.", interrupted);
        }
    }

    private void removeWhileStopped(String serverId, String filename) throws IOException {
        if (filename == null || filename.isBlank() || !filename.toLowerCase(Locale.ROOT).endsWith(".jar")) {
            throw new IllegalArgumentException("Choose a plugin JAR to remove.");
        }
        ServerManagerService.Profile profile = requireProfile(serverId);
        Path directory = pluginDirectory(profile, false);
        Path target = directory.resolve(filename).normalize();
        if (!target.startsWith(directory) || !Files.isRegularFile(target)) {
            throw new IOException("The selected plugin file no longer exists in this server's plugins directory.");
        }

        List<ManagedPlugin> registry = loadRegistry(profile);
        List<ManagedPlugin> remaining = new ArrayList<>(registry);
        remaining.removeIf(item -> item == null || filename.equals(item.filename));
        saveRegistry(profile, remaining);
        try {
            Files.delete(target);
        } catch (IOException failure) {
            try { saveRegistry(profile, registry); }
            catch (IOException rollback) { failure.addSuppressed(rollback); }
            throw failure;
        }
    }

    private ServerManagerService.Profile requireProfile(String serverId) {
        return servers.profile(serverId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown server profile."));
    }

    private static ModrinthFile selectJar(ModrinthVersion version) throws IOException {
        if (version.getFiles() == null || version.getFiles().isEmpty()) {
            throw new IOException("This release does not contain a downloadable file.");
        }
        return version.getFiles().stream()
                .filter(Objects::nonNull)
                .filter(file -> file.getFilename() != null
                        && file.getFilename().toLowerCase(Locale.ROOT).endsWith(".jar"))
                .sorted(Comparator.comparing(ModrinthFile::isPrimary).reversed())
                .filter(file -> file.getUrl() != null && !file.getUrl().isBlank())
                .findFirst()
                .orElseThrow(() -> new IOException("This release does not contain a plugin JAR."));
    }

    static URI validateDownloadUrl(String value) throws IOException {
        if (value == null || value.isBlank()) throw new IOException("Modrinth returned an empty plugin download URL.");
        try {
            URI uri = URI.create(value);
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || !"cdn.modrinth.com".equalsIgnoreCase(uri.getHost())
                    || uri.getUserInfo() != null || uri.getPort() != -1
                    || uri.getRawPath() == null || uri.getRawPath().isBlank()) {
                throw new IOException("Modrinth returned an untrusted plugin download URL.");
            }
            return uri;
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Modrinth returned an invalid plugin download URL.", invalid);
        }
    }

    static String safeJarFilename(String value) throws IOException {
        if (value == null || value.isBlank() || value.length() > 180) {
            throw new IOException("Modrinth returned an invalid plugin filename.");
        }
        if (value.contains("/") || value.contains("\\")) {
            throw new IOException("Modrinth returned a plugin filename containing a path.");
        }
        String filename = value.replaceAll("[^A-Za-z0-9._-]", "_");
        if (filename.equals(".") || filename.equals("..")
                || !filename.toLowerCase(Locale.ROOT).endsWith(".jar")) {
            throw new IOException("Modrinth release filename is not a safe JAR filename.");
        }
        return filename;
    }

    private static Path pluginDirectory(ServerManagerService.Profile profile, boolean create)
            throws IOException {
        Path root = profile.directoryPath().toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) throw new IOException("Server directory does not exist.");
        Path rootReal = root.toRealPath();
        Path directory = root.resolve("plugins").normalize();
        if (!directory.startsWith(root)) throw new IOException("Invalid server plugin directory.");
        if (create) Files.createDirectories(directory);
        if (!Files.exists(directory)) return directory;
        Path real = directory.toRealPath();
        if (!real.startsWith(rootReal) || !Files.isDirectory(real)) {
            throw new IOException("The server plugins directory resolves outside the server directory.");
        }
        return real;
    }

    private static List<ManagedPlugin> loadRegistry(ServerManagerService.Profile profile) throws IOException {
        Path file = registryPath(profile, false);
        if (!Files.isRegularFile(file)) return new ArrayList<>();
        List<ManagedPlugin> loaded = MAPPER.readValue(file.toFile(), new TypeReference<>() {});
        if (loaded == null) return new ArrayList<>();
        return loaded.stream()
                .filter(Objects::nonNull)
                .filter(item -> item.filename != null && !item.filename.isBlank())
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
    }

    private static void saveRegistry(ServerManagerService.Profile profile, List<ManagedPlugin> plugins)
            throws IOException {
        Path file = registryPath(profile, true);
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp-" + UUID.randomUUID());
        try {
            MAPPER.writeValue(temporary.toFile(), plugins);
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static Path registryPath(ServerManagerService.Profile profile, boolean create)
            throws IOException {
        Path root = profile.directoryPath().toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) throw new IOException("Server directory does not exist.");
        Path directory = root.resolve(".vanta").normalize();
        if (!directory.startsWith(root)) throw new IOException("Invalid plugin registry path.");
        if (create) Files.createDirectories(directory);
        if (!Files.exists(directory)) return directory.resolve("managed-plugins.json");
        Path realRoot = root.toRealPath();
        Path realDirectory = directory.toRealPath();
        if (!realDirectory.startsWith(realRoot) || !Files.isDirectory(realDirectory)) {
            throw new IOException("The Vanta plugin registry directory resolves outside the server directory.");
        }
        return realDirectory.resolve("managed-plugins.json");
    }

    private static final class ManagedPlugin {
        public String projectId;
        public String versionId;
        public String versionNumber;
        public String title;
        public String filename;
        public ManagedPlugin() {}
    }

    public record InstalledPlugin(
            String filename,
            String projectId,
            String versionId,
            String versionNumber,
            String title,
            long sizeBytes
    ) {
        public boolean isManaged() { return projectId != null && !projectId.isBlank(); }
    }
}
