package io.byterules.studio.bundles;

import io.byterules.agent.config.BundleLoader;
import io.byterules.agent.config.BundleMetadata;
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

    /**
     * Creates a bundle entry representing a discovered bundle and its validation state.
     *
     * @param sourcePath root directory or manifest path provided by the user
     * @param manifestPath resolved {@code bundle.toml} path (may be {@code null})
     * @param bundle parsed bundle (may be {@code null} on error)
     * @param valid {@code true} if parsing and compilation succeeded
     * @param compiledRuleCount number of compiled active rules
     * @param errorMessage error detail when {@code valid} is {@code false}
     * @param manifestPreview raw manifest text preview
     */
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

    /** Creates an invalid error-only {@link BundleEntry}. */
    public static BundleEntry error(Path sourcePath, String errorMessage) {
        return new BundleEntry(sourcePath, null, null, false, 0, errorMessage, "");
    }

    /** Returns the configured source directory or file path. */
    public Path getSourcePath() {
        return sourcePath;
    }

    /** Returns the resolved manifest path, or {@code null} if unavailable. */
    public Path getManifestPath() {
        return manifestPath;
    }

    /** Returns the parsed {@link RuleBundle}, or {@code null} if loading failed. */
    public RuleBundle getBundle() {
        return bundle;
    }

    /** Returns {@code true} if the bundle loaded and compiled without errors. */
    public boolean isValid() {
        return valid;
    }

    /** Returns the number of compiled active rules in this bundle. */
    public int getCompiledRuleCount() {
        return compiledRuleCount;
    }

    /** Returns the validation or compilation error message, or {@code null} when valid. */
    public String getErrorMessage() {
        return errorMessage;
    }

    /** Returns the raw manifest preview text. */
    public String getManifestPreview() {
        return manifestPreview;
    }

    /** Returns the bundle ID when parsed, falling back to the source filename or path string. */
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

    /**
     * Returns the human-friendly bundle display title, preferring the metadata name, then the
     * metadata ID, and finally {@link #getDisplayName()}.
     *
     * @return non-null display title for UI trees and inspectors
     */
    public String getDisplayTitle() {
        if (bundle != null && bundle.getMetadata() != null) {
            BundleMetadata metadata = bundle.getMetadata();
            if (metadata.getName() != null && !metadata.getName().trim().isEmpty()) {
                return metadata.getName();
            }
            if (metadata.getId() != null && !metadata.getId().trim().isEmpty()) {
                return metadata.getId();
            }
        }
        return getDisplayName();
    }

    /**
     * Returns the resolved manifest path when available, falling back to
     * {@code sourcePath.resolve(BundleLoader.MANIFEST_FILE_NAME)}.
     *
     * @return manifest path, or {@code null} if neither manifest nor source path is available
     */
    public Path resolveManifestOrDefault() {
        if (manifestPath != null) {
            return manifestPath;
        }
        if (sourcePath != null) {
            return sourcePath.resolve(BundleLoader.MANIFEST_FILE_NAME);
        }
        return null;
    }
}
