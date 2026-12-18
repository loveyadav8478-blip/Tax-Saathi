package com.localinvoice.intake;

import com.localinvoice.AppProperties;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.stereotype.Component;

/** Keeps each file under its SHA-256 hash, so identical content is stored once and never overwritten. */
@Component
public class FileStore {

    /**
     * @param path relative to the storage folder, so that folder can be moved
     */
    public record StoredFile(String sha256, String path) {
    }

    private final Path root;

    public FileStore(AppProperties properties) {
        this.root = properties.storageDir().toAbsolutePath().normalize();
    }

    /** Writes to a temporary file first, so a crash never leaves half a file under a real name. */
    public StoredFile save(InputStream content) throws IOException {
        Files.createDirectories(root);
        Path temporary = Files.createTempFile(root, "upload-", ".tmp");
        try {
            String sha256 = copyAndHash(content, temporary);
            String path = sha256.substring(0, 2) + "/" + sha256;
            Path target = root.resolve(path);
            if (Files.notExists(target)) {
                Files.createDirectories(target.getParent());
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
            }
            return new StoredFile(sha256, path);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public Path locate(String path) {
        return root.resolve(path);
    }

    private static String copyAndHash(InputStream content, Path target) throws IOException {
        MessageDigest digest = sha256();
        try (DigestInputStream input = new DigestInputStream(content, digest);
                OutputStream output = Files.newOutputStream(target)) {
            input.transferTo(output);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java runtime provides SHA-256", e);
        }
    }
}
