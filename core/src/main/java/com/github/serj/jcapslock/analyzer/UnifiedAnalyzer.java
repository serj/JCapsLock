package com.github.serj.jcapslock.analyzer;

import capslock.proto.CapabilityOuterClass.CapabilityInfo;
import capslock.proto.GraphOuterClass.Graph;
import com.github.serj.jcapslock.config.AnalysisConfig;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Unified analyzer for capability analysis.
 * Implements "load everything, analyze once" approach like Go CapsLock.
 *
 * <p>Replaces the complex per-artifact analysis with a single pass:
 * <ol>
 *   <li>Load all JARs (project + all dependencies)</li>
 *   <li>Build ONE unified call graph with SootUp</li>
 *   <li>Run two-phase BFS to find capabilities reachable from entry points</li>
 * </ol>
 */
public class UnifiedAnalyzer {
    private static final Logger LOGGER = Logger.getLogger(UnifiedAnalyzer.class.getName());

    private final AnalysisConfig config;

    public UnifiedAnalyzer(AnalysisConfig config) {
        this.config = config;
    }

    /**
     * Analyze all code at once.
     *
     * @param projectClassesPath Path to compiled project classes (target/classes)
     * @param dependencyJars All dependency JARs (already resolved)
     * @param projectPackages Package names that belong to the project (for root marking)
     * @return Analysis result with graph and capabilities
     */
    public AnalysisResult analyze(
            Path projectClassesPath,
            List<Path> dependencyJars,
            Set<String> projectPackages) {
        return analyze(projectClassesPath, dependencyJars, projectPackages, Set.of());
    }

    /**
     * Analyze all code at once with optional package tracking.
     *
     * @param projectClassesPath Path to compiled project classes (target/classes)
     * @param dependencyJars All dependency JARs (already resolved)
     * @param projectPackages Package names that belong to the project (for root marking)
     * @param optionalPackages Package names from optional dependencies
     * @return Analysis result with graph and capabilities
     */
    public AnalysisResult analyze(
            Path projectClassesPath,
            List<Path> dependencyJars,
            Set<String> projectPackages,
            Set<String> optionalPackages) {

        LOGGER.info("Starting unified analysis");
        LOGGER.info("Project classes: " + projectClassesPath);
        LOGGER.info("Dependency JARs: " + dependencyJars.size());
        LOGGER.info("Project packages: " + projectPackages.size());
        LOGGER.info("Optional packages: " + optionalPackages.size());
        LOGGER.info("Entry point mode: " + config.entryPointMode());
        LOGGER.info("Include initializers: " + config.includeInitializers());
        LOGGER.info("Call graph algorithm: " + (config.useRTA() ? "RTA" : "CHA"));

        // Step 1: Build unified Graph proto with all code
        Graph graph = CallGraphBuilder.buildUnifiedGraphProto(
            projectClassesPath,
            dependencyJars,
            projectPackages,
            config.includeInitializers(),
            config.entryPointMode() == AnalysisConfig.EntryPointMode.ALL_PUBLIC,
            config.useRTA()
        );

        LOGGER.info("Built graph with " + graph.getFunctionsCount() + " functions, " +
                   graph.getCallsCount() + " calls, " +
                   graph.getCapabilitiesCount() + " capabilities");

        // Step 2: Run capability analysis with two-phase BFS
        CapabilityGraphAnalyzer analyzer = new CapabilityGraphAnalyzer();
        List<CapabilityInfo> capabilities = analyzer.getCapabilityInfo(
            graph,
            config.granularity(),
            false,  // don't omit paths
            optionalPackages
        );

        LOGGER.info("Found " + capabilities.size() + " capability paths");

        // Filter out SAFE if not requested
        if (!config.includeSafe()) {
            capabilities = capabilities.stream()
                .filter(cap -> cap.getCapability() != capslock.proto.CapabilityOuterClass.Capability.CAPABILITY_SAFE)
                .toList();
        }

        return new AnalysisResult(graph, capabilities);
    }

    /**
     * Result of unified analysis.
     */
    public record AnalysisResult(
        Graph graph,
        List<CapabilityInfo> capabilities
    ) {
        /**
         * Check if any capabilities were found.
         */
        public boolean hasCapabilities() {
            return capabilities != null && !capabilities.isEmpty();
        }

        /**
         * Get count of unique capabilities (ignoring paths).
         */
        public long uniqueCapabilityCount() {
            if (capabilities == null) return 0;
            return capabilities.stream()
                .map(CapabilityInfo::getCapability)
                .distinct()
                .count();
        }
    }
}
