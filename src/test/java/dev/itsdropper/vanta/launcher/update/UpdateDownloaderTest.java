package dev.itsdropper.vanta.launcher.update;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class UpdateDownloaderTest {
    private static final String DOWNLOAD_URL = "https://github.com/ItsDropper/Vanta/releases/download/v1.2.3/Vanta.zip";
    private static final byte[] ARCHIVE = "deterministic-vanta-update-archive".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path temporaryDirectory;

    private String previousTempDirectory;

    @BeforeEach
    void isolateDownloadDirectory() {
        previousTempDirectory = System.getProperty("java.io.tmpdir");
        System.setProperty("java.io.tmpdir", temporaryDirectory.toString());
    }

    @AfterEach
    void restoreDownloadDirectory() {
        if (previousTempDirectory == null) System.clearProperty("java.io.tmpdir");
        else System.setProperty("java.io.tmpdir", previousTempDirectory);
    }

    @Test
    void retriesTransientServerResponsesAndPublishesOnlyVerifiedArchive() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        UpdateDownloader downloader = new UpdateDownloader(request -> {
            int attempt = requests.incrementAndGet();
            return response(request, attempt < 3 ? 503 : 200,
                    attempt < 3 ? new byte[0] : ARCHIVE, ARCHIVE.length);
        });

        Path result = downloader.downloadAndVerify(info(ARCHIVE), null, null);

        assertEquals(3, requests.get(), "Two transient failures must be retried exactly once each");
        assertEquals(ARCHIVE.length, Files.size(result));
        assertArrayEquals(ARCHIVE, Files.readAllBytes(result));
        assertEquals(1, countPublishedArchives(), "Exactly one verified archive may be published");
        assertEquals(0, countTemporaryDownloads(), "No partial download may remain");
    }

    @Test
    void retriesInterruptedBodyAndDiscardsPartialBytesBeforeNextAttempt() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        UpdateDownloader downloader = new UpdateDownloader(request -> {
            if (requests.incrementAndGet() == 1) {
                InputStream broken = new InputStream() {
                    private boolean delivered;
                    @Override public int read() throws IOException {
                        if (!delivered) {
                            delivered = true;
                            return 'x';
                        }
                        throw new IOException("simulated connection reset");
                    }
                };
                return response(request, 200, broken, ARCHIVE.length);
            }
            return response(request, 200, ARCHIVE, ARCHIVE.length);
        });

        Path result = downloader.downloadAndVerify(info(ARCHIVE), null, null);

        assertEquals(2, requests.get());
        assertArrayEquals(ARCHIVE, Files.readAllBytes(result),
                "Bytes from the interrupted attempt must never contaminate the successful retry");
        assertEquals(0, countTemporaryDownloads());
    }

    @Test
    void neverRetriesPermanentHttpFailures() {
        AtomicInteger requests = new AtomicInteger();
        UpdateDownloader downloader = new UpdateDownloader(request -> {
            requests.incrementAndGet();
            return response(request, 404, new byte[0], 0);
        });

        IOException failure = assertThrows(IOException.class,
                () -> downloader.downloadAndVerify(info(ARCHIVE), null, null));

        assertTrue(failure.getMessage().contains("HTTP 404"));
        assertEquals(1, requests.get(), "Permanent HTTP failures must fail fast");
        assertEquals(0, countPublishedArchives());
        assertEquals(0, countTemporaryDownloads());
    }

    @Test
    void exhaustsExactlyFourAttemptsForPersistentTransientFailures() {
        AtomicInteger requests = new AtomicInteger();
        UpdateDownloader downloader = new UpdateDownloader(request -> {
            requests.incrementAndGet();
            return response(request, 503, new byte[0], 0);
        });

        IOException failure = assertThrows(IOException.class,
                () -> downloader.downloadAndVerify(info(ARCHIVE), null, null));

        assertTrue(failure.getMessage().contains("503"));
        assertEquals(4, requests.get(), "Retry budget must be exactly four total attempts");
        assertEquals(0, countPublishedArchives());
        assertEquals(0, countTemporaryDownloads());
    }

    @Test
    void rejectsHashAndSizeMismatchesWithoutPublishingArchive() {
        UpdateDownloader wrongHash = new UpdateDownloader(request -> response(request, 200, ARCHIVE, ARCHIVE.length));
        UpdateInfo hashMismatch = new UpdateInfo("1.2.2", "1.2.3", DOWNLOAD_URL, null, "",
                "0".repeat(64), ARCHIVE.length, null);
        assertThrows(IOException.class, () -> wrongHash.downloadAndVerify(hashMismatch, null, null));
        assertEquals(0, countPublishedArchives());

        UpdateDownloader wrongSize = new UpdateDownloader(request -> response(request, 200, ARCHIVE, ARCHIVE.length));
        UpdateInfo sizeMismatch = new UpdateInfo("1.2.2", "1.2.3", DOWNLOAD_URL, null, "",
                sha256(ARCHIVE), ARCHIVE.length + 1L, null);
        assertThrows(IOException.class, () -> wrongSize.downloadAndVerify(sizeMismatch, null, null));
        assertEquals(0, countPublishedArchives());
        assertEquals(0, countTemporaryDownloads());
    }

    @Test
    void rejectsRedirectToUntrustedHostBeforePublishing() {
        UpdateDownloader downloader = new UpdateDownloader(request ->
                new StubResponse(request, 200, new ByteArrayInputStream(ARCHIVE),
                        URI.create("https://example.invalid/attacker.zip"), ARCHIVE.length));

        IOException failure = assertThrows(IOException.class,
                () -> downloader.downloadAndVerify(info(ARCHIVE), null, null));

        assertTrue(failure.getMessage().contains("untrusted host"));
        assertEquals(0, countPublishedArchives());
        assertEquals(0, countTemporaryDownloads());
    }

    @Test
    void rejectsInvalidInitialUrlBeforeAnyNetworkRequest() {
        AtomicInteger requests = new AtomicInteger();
        UpdateDownloader downloader = new UpdateDownloader(request -> {
            requests.incrementAndGet();
            return response(request, 200, ARCHIVE, ARCHIVE.length);
        });
        UpdateInfo invalid = new UpdateInfo("1.2.2", "1.2.3",
                "https://example.invalid/Vanta.zip", null, "", sha256(ARCHIVE), ARCHIVE.length, null);

        assertThrows(IOException.class, () -> downloader.downloadAndVerify(invalid, null, null));
        assertEquals(0, requests.get());
    }

    private UpdateInfo info(byte[] bytes) throws Exception {
        return new UpdateInfo("1.2.2", "1.2.3", DOWNLOAD_URL, null, "",
                sha256(bytes), bytes.length, null);
    }

    private static String sha256(byte[] bytes) throws Exception {
        return java.util.HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static HttpResponse<InputStream> response(HttpRequest request, int status,
                                                       byte[] body, long contentLength) {
        return response(request, status, new ByteArrayInputStream(body), contentLength);
    }

    private static HttpResponse<InputStream> response(HttpRequest request, int status,
                                                       InputStream body, long contentLength) {
        return new StubResponse(request, status, body, request.uri(), contentLength);
    }

    private long countPublishedArchives() throws IOException {
        Path directory = temporaryDirectory.resolve("Vanta/updates");
        if (!Files.isDirectory(directory)) return 0;
        try (var files = Files.list(directory)) {
            return files.filter(path -> path.getFileName().toString().equals("Vanta-1.2.3.zip")).count();
        }
    }

    private long countTemporaryDownloads() throws IOException {
        Path directory = temporaryDirectory.resolve("Vanta/updates");
        if (!Files.isDirectory(directory)) return 0;
        try (var files = Files.list(directory)) {
            return files.filter(path -> path.getFileName().toString().endsWith(".download")).count();
        }
    }

    private record StubResponse(HttpRequest request, int statusCode, InputStream body,
                                URI uri, long contentLength) implements HttpResponse<InputStream> {
        @Override public int statusCode() { return statusCode; }
        @Override public HttpRequest request() { return request; }
        @Override public java.util.Optional<HttpResponse<InputStream>> previousResponse() { return java.util.Optional.empty(); }
        @Override public HttpHeaders headers() {
            return HttpHeaders.of(Map.of("Content-Length", List.of(Long.toString(contentLength))),
                    (name, value) -> true);
        }
        @Override public InputStream body() { return body; }
        @Override public java.util.Optional<javax.net.ssl.SSLSession> sslSession() { return java.util.Optional.empty(); }
        @Override public URI uri() { return uri; }
        @Override public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
    }
}
