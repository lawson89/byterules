package io.byterules.agent;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public final class TestResources {

    private TestResources() {
    }

    public static String readString(String resourcePath) throws IOException {
        try (InputStream in = TestResources.class.getClassLoader().getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IllegalArgumentException("Missing test resource: " + resourcePath);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    public static Path copyTo(String resourcePath, Path targetFile) throws IOException {
        Path parent = targetFile.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        try (InputStream in = TestResources.class.getClassLoader().getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IllegalArgumentException("Missing test resource: " + resourcePath);
            }
            Files.copy(in, targetFile, StandardCopyOption.REPLACE_EXISTING);
        }
        return targetFile;
    }

    public static Path copyFiles(String resourcePrefix, Path targetDir, String... relativePaths) throws IOException {
        String normalizedPrefix;
        if (resourcePrefix.endsWith("/")) {
            normalizedPrefix = resourcePrefix.substring(0, resourcePrefix.length() - 1);
        } else {
            normalizedPrefix = resourcePrefix;
        }
        Files.createDirectories(targetDir);
        for (String relPath : relativePaths) {
            copyTo(normalizedPrefix + "/" + relPath, targetDir.resolve(relPath));
        }
        return targetDir;
    }
}
