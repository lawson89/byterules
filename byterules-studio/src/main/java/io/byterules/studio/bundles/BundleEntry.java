package io.byterules.studio.bundles;

import io.byterules.agent.config.RuleBundle;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Immutable representation of a single discovered rule bundle and its individual validation state.
 */
public final class BundleEntry {

    private final Path sourcePath;
    private final Path manifestPath;
    private final RuleBundle bundle;
    private final boolean valid;
    private final int compiledRuleCount;
    private final String errorMessage;
    private final String manifestPreview;

    public BundleEntry(
            Path sourcePath,
            Path manifestPath,
            RuleBundle bundle,
            boolean valid,
            int compiledRuleCount,
            String errorMessage,
            String manifestPreview) {
        this.sourcePath = Objects.requireNonNull(sourcePath, "sourcePath must not be null");
        this.manifestPath = manifestPath;
        this.bundle = bundle;
        this.valid = valid;
        this.compiledRuleCount = compiledRuleCount;
        this.errorMessage = errorMessage;
        this.manifestPreview = manifestPreview;
    }

    public static BundleEntry error(Path sourcePath, String errorMessage) {
        return new BundleEntry(sourcePath, null, null, false, 0, errorMessage, "");
    }

    public Path getSourcePath() {
        return sourcePath;
    }

    public Path getManifestPath() {
        return manifestPath;
    }

    public RuleBundle getBundle() {
        return bundle;
    }

    public boolean isValid() {
        return valid;
    }

    public int getCompiledRuleCount() {
        return compiledRuleCount;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public String getManifestPreview() {
        return manifestPreview;
    }

    public String getDisplayName() {
        if (bundle != null && bundle.getMetadata() != null) {
            return bundle.getMetadata().getId();
        }
        Path fileName = sourcePath.getFileName();
        if (fileName != null) {
            return fileName.toString();
        }
        return sourcePath.toString();
    }
}
