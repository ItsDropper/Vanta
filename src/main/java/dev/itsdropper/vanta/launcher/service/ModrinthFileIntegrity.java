package dev.itsdropper.vanta.launcher.service;

import dev.itsdropper.vanta.launcher.modrinth.ModrinthFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;

/** Validates Modrinth-published artifact hashes before an artifact is installed. */
final class ModrinthFileIntegrity {
    private ModrinthFileIntegrity() {}

    static String expectedSha1(ModrinthFile file) throws IOException {
        Map<String, String> hashes = requireHashes(file);
        String sha1 = normalize(hashes.get("sha1"), 40, "SHA-1");
        normalize(hashes.get("sha512"), 128, "SHA-512");
        if (sha1 == null && normalize(hashes.get("sha512"), 128, "SHA-512") == null) {
            throw new IOException("Modrinth did not provide a supported checksum for this artifact.");
        }
        return sha1;
    }

    static void verify(Path artifact, ModrinthFile file) throws IOException {
        Map<String, String> hashes = requireHashes(file);
        String sha1 = normalize(hashes.get("sha1"), 40, "SHA-1");
        String sha512 = normalize(hashes.get("sha512"), 128, "SHA-512");
        if (sha1 == null && sha512 == null) {
            throw new IOException("Modrinth did not provide a supported checksum for this artifact.");
        }
        if (!Files.isRegularFile(artifact)) {
            throw new IOException("Downloaded Modrinth artifact is missing.");
        }
        if (sha512 != null && !sha512.equalsIgnoreCase(digest(artifact, "SHA-512"))) {
            throw new IOException("Modrinth SHA-512 verification failed for " + artifact.getFileName() + ".");
        }
        if (sha1 != null && !sha1.equalsIgnoreCase(digest(artifact, "SHA-1"))) {
            throw new IOException("Modrinth SHA-1 verification failed for " + artifact.getFileName() + ".");
        }
    }

    private static Map<String, String> requireHashes(ModrinthFile file) throws IOException {
        if (file == null) throw new IOException("Modrinth artifact metadata is missing.");
        return file.getHashes();
    }

    private static String normalize(String value, int length, String label) throws IOException {
        if (value == null || value.isBlank()) return null;
        String normalized = value.trim();
        if (!normalized.matches("(?i)[0-9a-f]{" + length + "}")) {
            throw new IOException("Modrinth returned an invalid " + label + " checksum.");
        }
        return normalized;
    }

    private static String digest(Path file, String algorithm) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance(algorithm);
            try (InputStream input = Files.newInputStream(file)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IOException("Required checksum algorithm is unavailable: " + algorithm, impossible);
        }
    }
}
