package dev.itsdropper.vanta.launcher.instance;

import dev.itsdropper.vanta.json.JsonNode;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import dev.itsdropper.vanta.ui.LauncherSettings;

public class AssetDownloader {

    private static final HttpClient HTTP =
            HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_2)
                    .build();

    public static void download(
            JsonNode assetObjects,
            Path objectsDirectory
    ) throws Exception {

        if (assetObjects == null
                || !assetObjects.isObject()) {

            throw new IllegalArgumentException(
                    "Invalid asset objects."
            );
        }

        Files.createDirectories(
                objectsDirectory
        );

        List<AssetTask> tasks =
                new ArrayList<>();

        Iterator<Map.Entry<String, JsonNode>> fields =
                assetObjects.fields();

        while (fields.hasNext()) {

            Map.Entry<String, JsonNode> entry =
                    fields.next();

            String assetPath =
                    entry.getKey();

            JsonNode object =
                    entry.getValue();

            JsonNode hashNode =
                    object.get("hash");

            if (hashNode == null) {
                continue;
            }

            String hash = hashNode.asText("").toLowerCase(java.util.Locale.ROOT);
            if (!hash.matches("[0-9a-f]{40}")) {
                throw new IllegalStateException("Minecraft asset index contains an invalid SHA-1 for " + assetPath);
            }

            String prefix = hash.substring(0, 2);
            Path target = objectsDirectory.resolve(prefix).resolve(hash);

            /*
             * Mojang's asset store is content-addressed: the SHA-1 is the
             * object filename, and DownloadUtil verifies that SHA-1 before
             * publishing every newly downloaded object. Re-hashing every
             * existing object here makes every fresh instance installation
             * read the entire shared asset store again (often thousands of
             * files), even though those objects are already installed.
             *
             * Use Mojang's indexed size for the hot path. Fall back to a
             * digest check only for older/incomplete indexes without size
             * metadata. A missing or wrong-sized object is downloaded again
             * and receives the normal SHA-1 verification in DownloadUtil.
             */
            long expectedSize = object.path("size").asLong(-1L);
            if (Files.isRegularFile(target, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                if (expectedSize >= 0L && Files.size(target) == expectedSize) {
                    continue;
                }
                if (expectedSize < 0L && verifySha1(target, hash)) {
                    continue;
                }
            }

            tasks.add(
                    new AssetTask(
                            assetPath,
                            hash,
                            prefix,
                            target
                    )
            );
        }

        int total =
                tasks.size();

        if (total == 0) {

            System.out.println(
                    "All assets are already installed."
            );

            return;
        }

        int threadCount = LauncherSettings.getEffectiveDownloadThreads(tasks.size());

        System.out.println(
                "Downloading "
                        + total
                        + " missing assets using "
                        + threadCount
                        + " workers..."
        );

        ExecutorService executor =
                Executors.newFixedThreadPool(
                        threadCount
                );

        try {

            List<Future<?>> futures =
                    new ArrayList<>();

            for (int i = 0;
                 i < tasks.size();
                 i++) {

                AssetTask task =
                        tasks.get(i);

                int number =
                        i + 1;

                futures.add(
                        executor.submit(() -> {
                            try {
                                downloadAsset(
                                        task,
                                        number,
                                        total
                                );
                            } catch (Exception e) {
                                throw new RuntimeException(e);
                            }
                        })
                );
            }

            for (Future<?> future : futures) {

                future.get();
            }

        } finally {

            executor.shutdown();
        }

        System.out.println(
                "Asset download complete."
        );
    }

    private static void downloadAsset(
            AssetTask task,
            int number,
            int total
    ) throws Exception {

        System.out.println(
                "Downloading asset "
                        + number
                        + "/"
                        + total
                        + ": "
                        + task.assetPath
        );

        Files.createDirectories(
                task.target.getParent()
        );

        String url =
                "https://resources.download.minecraft.net/"
                        + task.prefix
                        + "/"
                        + task.hash;

        DownloadUtil.downloadFile(url, task.target, task.hash);
    }

    private static boolean verifySha1(
            Path file,
            String expected
    ) throws Exception {

        MessageDigest digest =
                MessageDigest.getInstance(
                        "SHA-1"
                );

        try (InputStream input =
                     Files.newInputStream(file)) {

            byte[] buffer =
                    new byte[8192];

            int read;

            while ((read =
                    input.read(buffer)) != -1) {

                digest.update(
                        buffer,
                        0,
                        read
                );
            }
        }

        StringBuilder result =
                new StringBuilder();

        for (byte value :
                digest.digest()) {

            result.append(
                    String.format(
                            "%02x",
                            value
                    )
            );
        }

        return result
                .toString()
                .equalsIgnoreCase(expected);
    }

    private record AssetTask(
            String assetPath,
            String hash,
            String prefix,
            Path target
    ) {
    }

    public static void downloadFile(
            String url,
            Path target
    ) throws Exception {

        HttpRequest request =
                HttpRequest.newBuilder(
                                URI.create(url)
                        )
                        .GET()
                        .build();

        HttpResponse<InputStream> response =
                HTTP.send(
                        request,
                        HttpResponse.BodyHandlers.ofInputStream()
                );

        if (response.statusCode() < 200
                || response.statusCode() >= 300) {

            response.body().close();

            throw new IllegalStateException(
                    "HTTP "
                            + response.statusCode()
                            + " while downloading: "
                            + url
            );
        }

        Files.createDirectories(
                target.getParent()
        );

        Path temporary =
                target.resolveSibling(
                        target.getFileName()
                                + ".download"
                );

        try (InputStream input =
                     response.body()) {

            Files.copy(
                    input,
                    temporary,
                    StandardCopyOption.REPLACE_EXISTING
            );
        }

        Files.move(
                temporary,
                target,
                StandardCopyOption.REPLACE_EXISTING
        );
    }
}