package io.byterules.studio.authoring;

import java.nio.file.Path;

/**
 * Result of a bundle or rule scaffolding operation.
 */
public final class ScaffoldResult {

    private final Path bundleDirectory;
    private final Path manifestFile;
    private final Path createdHandlerOrScriptFile;

    public ScaffoldResult(Path bundleDirectory, Path manifestFile, Path createdHandlerOrScriptFile) {
        this.bundleDirectory = bundleDirectory;
        this.manifestFile = manifestFile;
        this.createdHandlerOrScriptFile = createdHandlerOrScriptFile;
    }

    public Path getBundleDirectory() {
        return bundleDirectory;
    }

    public Path getManifestFile() {
        return manifestFile;
    }

    public Path getCreatedHandlerOrScriptFile() {
        return createdHandlerOrScriptFile;
    }
}
