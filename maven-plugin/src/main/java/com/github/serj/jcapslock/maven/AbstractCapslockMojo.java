package com.github.serj.jcapslock.maven;

import capslock.proto.CapabilityOuterClass.CapabilityInfo;
import capslock.proto.CapabilityOuterClass.CapabilityInfoList;
import capslock.proto.CapabilityOuterClass.ModuleInfo;
import com.github.serj.jcapslock.analyzer.Granularity;
import com.github.serj.jcapslock.analyzer.UnifiedAnalyzer;
import com.github.serj.jcapslock.config.AnalysisConfig;
import com.github.serj.jcapslock.util.JavaUtils;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.apache.maven.repository.RepositorySystem;
import org.apache.maven.shared.dependency.graph.DependencyGraphBuilder;

import javax.inject.Inject;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Base class for all CapsLock Maven goals.
 * Provides shared configuration and unified analysis execution.
 *
 * <p>This base class consolidates the duplicated code from the three Mojos
 * (analyze, snapshot, check) into a single place, reducing ~600 lines to ~150.
 */
public abstract class AbstractCapslockMojo extends AbstractMojo {

    // ========== Shared Parameters ==========

    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    protected MavenProject project;

    @Parameter(defaultValue = "${session}", readonly = true, required = true)
    protected MavenSession session;

    /**
     * Include optional dependencies in the analysis.
     */
    @Parameter(property = "capslock.includeOptional", defaultValue = "true")
    protected boolean includeOptional;

    /**
     * Include test scope dependencies in the analysis.
     */
    @Parameter(property = "capslock.includeTest", defaultValue = "false")
    protected boolean includeTest;

    /**
     * Use RTA (Rapid Type Analysis) instead of CHA (Class Hierarchy Analysis).
     * RTA is faster but may miss some virtual calls on JDK factory methods (e.g., Runtime.exec).
     * Default: false (use CHA for more complete analysis)
     */
    @Parameter(property = "capslock.useRTA", defaultValue = "false")
    protected boolean useRTA;

    /**
     * Output granularity: function, package, or intermediate.
     */
    @Parameter(property = "capslock.granularity", defaultValue = "function")
    protected String granularity;

    /**
     * Entry point mode: project (default) or all.
     * - project: Only project package functions are entry points
     * - all: All public functions including libraries (for benchmarking)
     */
    @Parameter(property = "capslock.entryPointMode", defaultValue = "project")
    protected String entryPointMode;

    /**
     * Include initializers (&lt;clinit&gt;, &lt;init&gt;) as entry points.
     */
    @Parameter(property = "capslock.includeInitializers", defaultValue = "true")
    protected boolean includeInitializers;

    /**
     * Show dependency tree structure in the output.
     */
    @Parameter(property = "capslock.showTree", defaultValue = "true")
    protected boolean showTree;

    // ========== Injected Components ==========

    @Inject
    protected DependencyGraphBuilder dependencyGraphBuilder;

    @Inject
    protected ProjectBuilder projectBuilder;

    @Inject
    protected RepositorySystem repositorySystem;

    // ========== Cached State ==========

    /** Cached optional deps map from last analysis run (for tree view). */
    protected Map<String, List<OptionalDependencyResolver.OptionalDependency>> cachedOptionalDepsMap;

    // ========== Abstract Methods for Subclass Config ==========

    /**
     * Get the output format for this goal.
     */
    protected String getOutputFormat() {
        return "text";
    }

    /**
     * Whether verbose output is enabled.
     */
    protected boolean isVerbose() {
        return false;
    }

    /**
     * Whether to include SAFE capabilities in output.
     */
    protected boolean includeSafe() {
        return false;
    }

    // ========== Shared Analysis Logic ==========

    /**
     * Build configuration from Maven parameters.
     */
    protected AnalysisConfig buildConfig() {
        return AnalysisConfig.builder()
            .entryPointMode("all".equalsIgnoreCase(entryPointMode)
                ? AnalysisConfig.EntryPointMode.ALL_PUBLIC
                : AnalysisConfig.EntryPointMode.PROJECT_ONLY)
            .includeInitializers(includeInitializers)
            .granularity(Granularity.fromString(granularity))
            .outputFormat(getOutputFormat())
            .verbose(isVerbose())
            .includeSafe(includeSafe())
            .showTree(showTree)
            .includeOptional(includeOptional)
            .includeTest(includeTest)
            .useRTA(useRTA)
            .build();
    }

    /**
     * Run unified analysis on the project.
     *
     * @return Analysis result with graph and capabilities
     */
    protected UnifiedAnalyzer.AnalysisResult runAnalysis() throws MojoExecutionException {
        try {
            AnalysisConfig config = buildConfig();

            getLog().info("Running unified capability analysis");
            getLog().info("Entry point mode: " + config.entryPointMode());
            getLog().info("Include initializers: " + config.includeInitializers());
            getLog().info("Granularity: " + config.granularity());

            // Create dependency resolver
            SimpleDependencyResolver resolver = new SimpleDependencyResolver(
                project, session, getLog(),
                includeTest, includeOptional,
                dependencyGraphBuilder);

            // Get project classes path
            Path projectClasses = Paths.get(project.getBuild().getOutputDirectory());

            // Create optional dependency resolver if enabled
            OptionalDependencyResolver optResolver = null;
            if (includeOptional) {
                List<String> remoteRepos = project.getRemoteArtifactRepositories().stream()
                    .map(r -> r.getUrl())
                    .toList();
                optResolver = new OptionalDependencyResolver(
                    getLog(), remoteRepos, 30000,
                    projectBuilder, repositorySystem, session);
            }

            // Collect all dependency JARs with optional info
            SimpleDependencyResolver.JarCollectionResult jarResult =
                resolver.collectAllJarsWithOptionalInfo(optResolver);

            // Cache the optional deps map for tree view
            this.cachedOptionalDepsMap = jarResult.optionalDepsMap();

            // Extract JAR paths and track optional packages
            List<Path> dependencyJars = jarResult.jars().stream()
                .map(SimpleDependencyResolver.JarInfo::path)
                .toList();

            // Collect packages from optional JARs
            Set<String> optionalPackages = new HashSet<>();
            for (SimpleDependencyResolver.JarInfo jarInfo : jarResult.jars()) {
                if (jarInfo.isOptional()) {
                    Set<String> pkgs = JavaUtils.getPackagesInJar(jarInfo.path());
                    optionalPackages.addAll(pkgs);
                }
            }

            // Detect project packages
            Set<String> projectPackages = resolver.detectProjectPackages(projectClasses);

            // Log info
            getLog().info("Project classes: " + projectClasses);
            long regularJars = jarResult.jars().stream().filter(j -> !j.isOptional()).count();
            long optionalJars = jarResult.jars().stream().filter(SimpleDependencyResolver.JarInfo::isOptional).count();
            getLog().info("Dependency JARs: " + regularJars);
            if (optionalJars > 0) {
                getLog().info("Optional dependency JARs: " + optionalJars);
                // Log which optional dependencies were discovered
                for (Map.Entry<String, List<OptionalDependencyResolver.OptionalDependency>> entry
                        : jarResult.optionalDepsMap().entrySet()) {
                    for (OptionalDependencyResolver.OptionalDependency dep : entry.getValue()) {
                        getLog().info("  - " + dep.groupId() + ":" + dep.artifactId() + ":" + dep.version()
                            + " (from " + entry.getKey() + ")");
                    }
                }
            }
            getLog().info("Project packages: " + projectPackages.size());
            if (!optionalPackages.isEmpty()) {
                getLog().info("Optional packages: " + optionalPackages.size());
            }

            // Run unified analysis with optional packages
            UnifiedAnalyzer analyzer = new UnifiedAnalyzer(config);
            return analyzer.analyze(projectClasses, dependencyJars, projectPackages, optionalPackages);

        } catch (Exception e) {
            throw new MojoExecutionException("Failed to run analysis", e);
        }
    }

    /**
     * Get the dependency tree for visualization.
     *
     * @return Dependency tree root, or null if showTree is false
     */
    protected SimpleDependencyResolver.DependencyTree getDependencyTree() {
        return getDependencyTree(null);
    }

    /**
     * Get the dependency tree for visualization with optional dependencies.
     *
     * @param optionalDepsMap Map of artifact coordinates to their optional dependencies (can be null)
     * @return Dependency tree root, or null if showTree is false
     */
    protected SimpleDependencyResolver.DependencyTree getDependencyTree(
            Map<String, List<OptionalDependencyResolver.OptionalDependency>> optionalDepsMap) {
        if (!showTree) {
            return null;
        }

        SimpleDependencyResolver resolver = new SimpleDependencyResolver(
            project, session, getLog(),
            includeTest, includeOptional,
            dependencyGraphBuilder);

        return resolver.buildDependencyTree(optionalDepsMap);
    }

    /**
     * Format artifact coordinate for display.
     */
    protected String formatProjectCoordinate() {
        return project.getGroupId() + ":" + project.getArtifactId() + ":" + project.getVersion();
    }

    /**
     * Get a summary of capabilities for logging.
     */
    protected String getCapabilitySummary(List<CapabilityInfo> capabilities) {
        if (capabilities == null || capabilities.isEmpty()) {
            return "No capabilities found";
        }

        long uniqueCaps = capabilities.stream()
            .map(CapabilityInfo::getCapability)
            .distinct()
            .count();

        return capabilities.size() + " capability paths (" + uniqueCaps + " unique capabilities)";
    }

    // ========== Snapshot and Lock File Methods ==========

    /**
     * Build CapabilityInfoList from capability info list.
     */
    protected CapabilityInfoList buildSnapshot(List<CapabilityInfo> capabilities) {
        CapabilityInfoList.Builder listBuilder = CapabilityInfoList.newBuilder();

        // Add all capabilities
        for (CapabilityInfo info : capabilities) {
            listBuilder.addCapabilityInfo(info);
        }

        // Add module info for the project
        ModuleInfo moduleInfo = ModuleInfo.newBuilder()
            .setPath(project.getGroupId() + ":" + project.getArtifactId())
            .setVersion(project.getVersion())
            .build();
        listBuilder.addModuleInfo(moduleInfo);

        return listBuilder.build();
    }
}
