package com.github.serj.jcapslock.util;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.logging.Logger;

/**
 * Utility class for Java-specific operations.
 * Contains only utilities not provided by existing libraries.
 * This is the core utility class used by both Maven and Gradle plugins.
 */
public final class JavaUtils {

    private static final Logger LOGGER = Logger.getLogger(JavaUtils.class.getName());
    
    private JavaUtils() {
        // Prevent instantiation
    }
    
    /**
     * Check if a package name belongs to the JDK/standard library.
     * 
     * @param packageName The package name to check
     * @return true if the package is from JDK, false otherwise
     */
    public static boolean isJdkPackage(String packageName) {
        if (packageName == null) {
            return false;
        }
        return packageName.startsWith("java.") ||
               packageName.startsWith("javax.") ||
               packageName.startsWith("sun.") ||
               packageName.startsWith("jdk.") ||
               packageName.startsWith("com.sun.");
    }
    
    /**
     * Format Maven/Gradle coordinates as string.
     * @param groupId The group ID
     * @param artifactId The artifact ID
     * @param version The version (can be null)
     * @return Formatted string as "groupId:artifactId:version" or "groupId:artifactId" if version is null
     */
    public static String formatArtifact(String groupId, String artifactId, String version) {
        if (groupId == null || artifactId == null) {
            return "";
        }
        if (version == null || version.isEmpty()) {
            return groupId + ":" + artifactId;
        }
        return groupId + ":" + artifactId + ":" + version;
    }
    
    /**
     * Get the repository path for coordinates (works for both Maven and Gradle).
     * @param groupId The group ID
     * @param artifactId The artifact ID
     * @param version The version
     * @param type The file type (e.g., "jar", "pom")
     * @return The repository path
     */
    public static String getArtifactPath(String groupId, String artifactId, String version, String type) {
        if (groupId == null || artifactId == null || version == null || type == null) {
            return "";
        }
        return String.join("/",
            groupId.replace('.', '/'),
            artifactId,
            version,
            artifactId + "-" + version + "." + type
        );
    }
    
    /**
     * Get all package names found in a JAR file.
     * Scans .class files and extracts package names from their paths.
     *
     * @param jarPath Path to the JAR file
     * @return Set of package names found in the JAR
     */
    public static Set<String> getPackagesInJar(Path jarPath) {
        Set<String> packages = new HashSet<>();
        if (jarPath == null || !jarPath.toFile().exists()) {
            return packages;
        }

        try (JarFile jarFile = new JarFile(jarPath.toFile())) {
            Enumeration<JarEntry> entries = jarFile.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (name.endsWith(".class") && !name.contains("module-info")) {
                    // Convert path to package name
                    int lastSlash = name.lastIndexOf('/');
                    if (lastSlash > 0) {
                        String packagePath = name.substring(0, lastSlash);
                        String packageName = packagePath.replace('/', '.');
                        packages.add(packageName);
                    }
                }
            }
        } catch (IOException e) {
            LOGGER.fine("Failed to scan JAR " + jarPath + ": " + e.getMessage());
        }
        return packages;
    }
}