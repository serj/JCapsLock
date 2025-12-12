package com.github.serj.jcapslock.maven;

import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.resolver.filter.ArtifactFilter;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.logging.Log;
import org.apache.maven.project.DefaultProjectBuildingRequest;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuildingRequest;
import org.apache.maven.shared.dependency.graph.DependencyGraphBuilder;
import org.apache.maven.shared.dependency.graph.DependencyGraphBuilderException;
import org.apache.maven.shared.dependency.graph.DependencyNode;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Simplified dependency resolver for unified analysis.
 * Replaces the complex 437-line DependencyResolver with simple JAR collection.
 *
 * <p>Key simplifications:
 * <ul>
 *   <li>No per-artifact filtering - just collect all JARs</li>
 *   <li>No complex optional dependency resolution - Maven already resolved them</li>
 *   <li>Tree visualization uses Maven's DependencyGraphBuilder directly</li>
 * </ul>
 */
public class SimpleDependencyResolver {

    private final MavenProject project;
    private final MavenSession session;
    private final Log log;
    private final boolean includeTest;
    private final boolean includeOptional;
    private final DependencyGraphBuilder graphBuilder;

    public SimpleDependencyResolver(
            MavenProject project,
            MavenSession session,
            Log log,
            boolean includeTest,
            boolean includeOptional,
            DependencyGraphBuilder graphBuilder) {
        this.project = project;
        this.session = session;
        this.log = log;
        this.includeTest = includeTest;
        this.includeOptional = includeOptional;
        this.graphBuilder = graphBuilder;
    }

    /**
     * JAR info with optional flag.
     */
    public record JarInfo(Path path, boolean isOptional, String source) {}

    /**
     * Result of collecting JARs including optional dependencies.
     */
    public record JarCollectionResult(
        List<JarInfo> jars,
        Map<String, List<OptionalDependencyResolver.OptionalDependency>> optionalDepsMap
    ) {}

    /**
     * Collect ALL JARs needed for analysis.
     * No complex filtering - just get all the JARs that Maven resolved.
     *
     * @return List of paths to all dependency JARs
     */
    public List<Path> collectAllJars() {
        return collectAllJarsWithOptionalInfo(null).jars().stream()
            .map(JarInfo::path)
            .toList();
    }

    /**
     * Collect ALL JARs with optional dependency information.
     * Also resolves optional dependencies from each dependency's POM.
     *
     * @param optResolver Optional dependency resolver (can be null to skip optional resolution)
     * @return JarCollectionResult containing all JARs and optional deps map
     */
    public JarCollectionResult collectAllJarsWithOptionalInfo(OptionalDependencyResolver optResolver) {
        List<JarInfo> jars = new ArrayList<>();
        Map<String, List<OptionalDependencyResolver.OptionalDependency>> optionalDepsMap = new LinkedHashMap<>();
        Set<String> seenPaths = new HashSet<>();

        Set<Artifact> artifacts = project.getArtifacts();
        if (artifacts == null) {
            log.warn("No artifacts found in project");
            return new JarCollectionResult(jars, optionalDepsMap);
        }

        // First pass: collect regular dependencies
        for (Artifact artifact : artifacts) {
            // Skip test scope if not requested
            if (!includeTest && Artifact.SCOPE_TEST.equals(artifact.getScope())) {
                log.debug("Skipping test scope: " + formatArtifact(artifact));
                continue;
            }

            // Skip optional if not requested
            if (!includeOptional && artifact.isOptional()) {
                log.debug("Skipping optional: " + formatArtifact(artifact));
                continue;
            }

            // Skip provided and system scope (JDK libraries)
            String scope = artifact.getScope();
            if (Artifact.SCOPE_PROVIDED.equals(scope) || Artifact.SCOPE_SYSTEM.equals(scope)) {
                log.debug("Skipping " + scope + " scope: " + formatArtifact(artifact));
                continue;
            }

            File file = artifact.getFile();
            if (file != null && file.exists() && file.getName().endsWith(".jar")) {
                jars.add(new JarInfo(file.toPath(), false, null));
                seenPaths.add(file.toPath().toString());
                log.debug("Added JAR: " + file.getName());
            }
        }

        log.info("Collected " + jars.size() + " dependency JARs");

        // Second pass: resolve optional dependencies from each dependency
        if (optResolver != null) {
            int optionalCount = 0;
            for (Artifact artifact : artifacts) {
                // Skip non-compile scope artifacts
                String scope = artifact.getScope();
                if (Artifact.SCOPE_TEST.equals(scope) ||
                    Artifact.SCOPE_PROVIDED.equals(scope) ||
                    Artifact.SCOPE_SYSTEM.equals(scope)) {
                    continue;
                }

                List<File> optionalJars = optResolver.resolveOptionalDependencies(artifact);
                if (!optionalJars.isEmpty()) {
                    String artifactKey = formatArtifact(artifact);
                    List<OptionalDependencyResolver.OptionalDependency> optDeps =
                        optResolver.getOptionalDependencyMetadata(artifact);
                    optionalDepsMap.put(artifactKey, optDeps);

                    for (File optJar : optionalJars) {
                        String pathStr = optJar.toPath().toString();
                        if (!seenPaths.contains(pathStr)) {
                            jars.add(new JarInfo(optJar.toPath(), true, artifactKey));
                            seenPaths.add(pathStr);
                            optionalCount++;
                            log.debug("Added optional JAR: " + optJar.getName() + " (from " + artifactKey + ")");
                        }
                    }
                }
            }
            if (optionalCount > 0) {
                log.info("Collected " + optionalCount + " optional dependency JARs");
            }
        }

        return new JarCollectionResult(jars, optionalDepsMap);
    }

    /**
     * Detect project packages from compiled classes directory.
     *
     * @param classesDir Path to compiled classes (e.g., target/classes)
     * @return Set of package names found in the classes directory
     */
    public Set<String> detectProjectPackages(Path classesDir) {
        Set<String> packages = new HashSet<>();

        if (classesDir == null || !Files.exists(classesDir)) {
            log.warn("Classes directory does not exist: " + classesDir);
            return packages;
        }

        try (Stream<Path> walk = Files.walk(classesDir)) {
            walk.filter(p -> p.toString().endsWith(".class"))
                .forEach(p -> {
                    Path relative = classesDir.relativize(p);
                    Path parent = relative.getParent();
                    if (parent != null) {
                        String packagePath = parent.toString();
                        String packageName = packagePath.replace(File.separatorChar, '.');
                        if (!packageName.isEmpty()) {
                            packages.add(packageName);
                        }
                    }
                });
        } catch (IOException e) {
            log.warn("Failed to scan classes directory: " + e.getMessage());
        }

        log.info("Detected " + packages.size() + " project packages");
        log.debug("Packages: " + packages);
        return packages;
    }

    /**
     * Build a dependency tree for visualization.
     * Uses Maven's DependencyGraphBuilder for accurate tree structure.
     *
     * @return Root node of the dependency tree, or null if failed
     */
    public DependencyTree buildDependencyTree() {
        return buildDependencyTree(null);
    }

    /**
     * Build a dependency tree for visualization with optional dependencies.
     * Uses Maven's DependencyGraphBuilder for accurate tree structure,
     * then augments with resolved optional dependencies.
     *
     * @param optionalDepsMap Map of artifact coordinates to their optional dependencies (can be null)
     * @return Root node of the dependency tree, or null if failed
     */
    public DependencyTree buildDependencyTree(Map<String, List<OptionalDependencyResolver.OptionalDependency>> optionalDepsMap) {
        try {
            // Create a project building request
            ProjectBuildingRequest buildingRequest = new DefaultProjectBuildingRequest(
                session.getProjectBuildingRequest());
            buildingRequest.setProject(project);

            // Create filter based on configuration
            ArtifactFilter filter = artifact -> {
                String scope = artifact.getScope();

                // Include compile and runtime by default
                if (scope == null || Artifact.SCOPE_COMPILE.equals(scope) ||
                    Artifact.SCOPE_RUNTIME.equals(scope)) {
                    return true;
                }

                // Include test if requested
                if (includeTest && Artifact.SCOPE_TEST.equals(scope)) {
                    return true;
                }

                // Include provided for visibility
                return Artifact.SCOPE_PROVIDED.equals(scope);
            };

            // Build the dependency graph
            DependencyNode rootNode = graphBuilder.buildDependencyGraph(buildingRequest, filter);

            // Convert to our simplified tree structure
            DependencyTree tree = convertToTree(rootNode, 0);

            // Augment tree with resolved optional dependencies
            if (optionalDepsMap != null && !optionalDepsMap.isEmpty()) {
                augmentTreeWithOptionalDeps(tree, optionalDepsMap);
            }

            return tree;

        } catch (DependencyGraphBuilderException e) {
            log.error("Failed to build dependency tree: " + e.getMessage());
            log.debug("Stack trace:", e);

            // Fall back to flat list
            return buildFlatTree();
        }
    }

    /**
     * Convert Maven DependencyNode to our tree structure.
     */
    private DependencyTree convertToTree(DependencyNode node, int depth) {
        DependencyTree tree = new DependencyTree();
        tree.artifact = node.getArtifact();
        tree.depth = depth;
        tree.isDirect = (depth == 1);
        tree.isOptional = node.getArtifact() != null && node.getArtifact().isOptional();
        tree.scope = node.getArtifact() != null ? node.getArtifact().getScope() : "compile";
        tree.children = new ArrayList<>();

        // Process children recursively
        if (node.getChildren() != null) {
            for (DependencyNode child : node.getChildren()) {
                if (shouldIncludeInTree(child.getArtifact())) {
                    tree.children.add(convertToTree(child, depth + 1));
                }
            }
        }

        return tree;
    }

    /**
     * Build a flat tree when graph builder fails.
     */
    private DependencyTree buildFlatTree() {
        DependencyTree root = new DependencyTree();
        root.artifact = project.getArtifact();
        root.depth = 0;
        root.isDirect = false;
        root.isOptional = false;
        root.scope = "compile";
        root.children = new ArrayList<>();

        Set<Artifact> artifacts = project.getArtifacts();
        if (artifacts != null) {
            for (Artifact artifact : artifacts) {
                if (shouldIncludeInTree(artifact)) {
                    DependencyTree child = new DependencyTree();
                    child.artifact = artifact;
                    child.depth = 1;
                    child.isDirect = true;
                    child.isOptional = artifact.isOptional();
                    child.scope = artifact.getScope();
                    child.children = new ArrayList<>();
                    root.children.add(child);
                }
            }
        }

        return root;
    }

    /**
     * Check if artifact should be shown in tree.
     */
    private boolean shouldIncludeInTree(Artifact artifact) {
        if (artifact == null) {
            return false;
        }

        String scope = artifact.getScope();

        // Skip test unless requested
        if (Artifact.SCOPE_TEST.equals(scope) && !includeTest) {
            return false;
        }

        // Skip optional unless requested
        if (artifact.isOptional() && !includeOptional) {
            return false;
        }

        // Skip provided and system
        if (Artifact.SCOPE_PROVIDED.equals(scope) || Artifact.SCOPE_SYSTEM.equals(scope)) {
            return false;
        }

        // Skip maven plugins
        return !"maven-plugin".equals(artifact.getType());
    }

    private String formatArtifact(Artifact artifact) {
        return artifact.getGroupId() + ":" + artifact.getArtifactId() + ":" + artifact.getVersion();
    }

    /**
     * Augment the dependency tree with resolved optional dependencies.
     * Finds nodes matching artifact keys and adds optional deps as children.
     */
    private void augmentTreeWithOptionalDeps(
            DependencyTree tree,
            Map<String, List<OptionalDependencyResolver.OptionalDependency>> optionalDepsMap) {

        if (tree == null || tree.children == null) {
            return;
        }

        // Check if this node has optional dependencies to add
        String coord = tree.getCoordinate();
        if (optionalDepsMap.containsKey(coord)) {
            List<OptionalDependencyResolver.OptionalDependency> optDeps = optionalDepsMap.get(coord);
            for (OptionalDependencyResolver.OptionalDependency dep : optDeps) {
                DependencyTree optChild = new DependencyTree();
                optChild.virtualCoordinate = dep.groupId() + ":" + dep.artifactId() + ":" + dep.version();
                optChild.depth = tree.depth + 1;
                optChild.isDirect = false;
                optChild.isOptional = true;
                optChild.scope = "optional";
                optChild.children = new ArrayList<>();
                tree.children.add(optChild);
            }
        }

        // Recursively process children
        for (DependencyTree child : tree.children) {
            augmentTreeWithOptionalDeps(child, optionalDepsMap);
        }
    }

    /**
     * Simplified dependency tree node for visualization.
     */
    public static class DependencyTree {
        public Artifact artifact;
        /** For virtual nodes (resolved optional deps), use this instead of artifact. */
        public String virtualCoordinate;
        public List<DependencyTree> children;
        public int depth;
        public boolean isDirect;
        public boolean isOptional;
        public String scope;

        /**
         * Get formatted coordinate string.
         */
        public String getCoordinate() {
            // Use virtual coordinate if set (for resolved optional deps)
            if (virtualCoordinate != null) {
                return virtualCoordinate;
            }
            if (artifact == null) {
                return "(unknown)";
            }
            return artifact.getGroupId() + ":" + artifact.getArtifactId() + ":" + artifact.getVersion();
        }

        /**
         * Get total count of dependencies in tree.
         */
        public int getTotalCount() {
            int count = 1;
            if (children != null) {
                for (DependencyTree child : children) {
                    count += child.getTotalCount();
                }
            }
            return count;
        }
    }
}
