package io.byterules.studio.authoring;

import java.nio.file.Path;

/**
 * Result of a bundle or rule scaffolding operation.
 */
public final class ScaffoldResult {

    private final Path bundleDirectory;
    private final Path manifestFile;
    private final Path createdHandlerOrScriptFile;

    /**
     * Creates a scaffolding result record.
     *
     * @param bundleDirectory bundle directory path
     * @param manifestFile path to the created or updated {@code bundle.toml}
     * @param createdHandlerOrScriptFile created Java/JEXL file, or {@code null} for inline rules
     */
    public ScaffoldResult(Path bundleDirectory, Path manifestFile, Path createdHandlerOrScriptFile) {
        this.bundleDirectory = bundleDirectory;
        this.manifestFile = manifestFile;
        this.createdHandlerOrScriptFile = createdHandlerOrScriptFile;
    }

    /** Returns the bundle directory path. */
    public Path getBundleDirectory() {
        return bundleDirectory;
    }

    /** Returns the created or updated {@code bundle.toml} path. */
    public Path getManifestFile() {
        return manifestFile;
    }

    /** Returns the created handler or script file, or {@code null} if none was created. */
    public Path getCreatedHandlerOrScriptFile() {
        return createdHandlerOrScriptFile;
    }
}
