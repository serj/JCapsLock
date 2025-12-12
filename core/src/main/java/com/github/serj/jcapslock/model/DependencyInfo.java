package com.github.serj.jcapslock.model;

import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.util.Objects;

/**
 * Build-system agnostic representation of a dependency.
 * This class provides a common interface for dependencies regardless of
 * whether they come from Maven, Gradle, Bazel, or any other build system.
 */
public record DependencyInfo(String groupId, String artifactId, String version, File jarFile) {
    public DependencyInfo {
        Objects.requireNonNull(groupId, "groupId cannot be null");
        Objects.requireNonNull(artifactId, "artifactId cannot be null");
        Objects.requireNonNull(version, "version cannot be null");
        // jarFile can be null if JAR is not available
    }

    /**
     * Returns the coordinate string in the format groupId:artifactId:version
     */
    public String getCoordinate() {
        return groupId + ":" + artifactId + ":" + version;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        DependencyInfo that = (DependencyInfo) o;
        return groupId.equals(that.groupId) &&
                artifactId.equals(that.artifactId) &&
                version.equals(that.version);
    }

    @Override
    public int hashCode() {
        return Objects.hash(groupId, artifactId, version);
    }

    @Override
    public @NotNull String toString() {
        return getCoordinate();
    }
}