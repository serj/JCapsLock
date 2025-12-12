package com.github.serj.jcapslock.maven;

import capslock.proto.CapabilityOuterClass.Capability;
import capslock.proto.CapabilityOuterClass.CapabilityInfo;
import capslock.proto.CapabilityOuterClass.CapabilityInfoList;
import com.github.serj.jcapslock.analyzer.UnifiedAnalyzer;
import com.google.protobuf.util.JsonFormat;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Maven goal for analyzing project capabilities.
 * Similar to Google's CapsLock but for Java/Maven projects.
 *
 * <p>This goal uses unified analysis: loads all JARs, builds one call graph,
 * runs two-phase BFS to find capabilities reachable from your code.
 */
@Mojo(
    name = "analyze",
    defaultPhase = LifecyclePhase.COMPILE,
    requiresDependencyResolution = ResolutionScope.TEST,
    threadSafe = true
)
public class CapslockMojo extends AbstractCapslockMojo {

    // ANSI color codes
    private static final String RESET = "\u001B[0m";
    private static final String BOLD = "\u001B[1m";
    private static final String RED = "\u001B[91m";
    private static final String GREEN = "\u001B[92m";
    private static final String YELLOW = "\u001B[93m";
    private static final String BLUE = "\u001B[34m";

    private static final int MAX_PATHS_VERBOSE = 10;
    private static final int MAX_PATHS_DEFAULT = 3;

    /**
     * Output format for the capability report.
     * Options: text, json
     */
    @Parameter(property = "capslock.format", defaultValue = "text")
    private String outputFormat;

    /**
     * Enable verbose output with detailed capability usage.
     */
    @Parameter(property = "capslock.verbose", defaultValue = "false")
    private boolean verbose;

    /**
     * Include CAPABILITY_SAFE in the output.
     */
    @Parameter(property = "capslock.includeSafe", defaultValue = "false")
    private boolean includeSafe;

    /**
     * Output file for the capability report.
     * If not specified, outputs to console.
     */
    @Parameter(property = "capslock.outputFile")
    private File outputFile;

    @Override
    protected String getOutputFormat() {
        return outputFormat;
    }

    @Override
    protected boolean isVerbose() {
        return verbose;
    }

    @Override
    protected boolean includeSafe() {
        return includeSafe;
    }

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        try {
            // Run unified analysis
            UnifiedAnalyzer.AnalysisResult result = runAnalysis();

            // Generate report
            String report = generateReport(result);

            // Output
            if (outputFile != null) {
                writeToFile(report);
                getLog().info("Report written to: " + outputFile.getAbsolutePath());
            } else {
                getLog().info(report);
            }

            // Log summary
            getLog().info(getCapabilitySummary(result.capabilities()));

        } catch (Exception e) {
            throw new MojoExecutionException("Failed to analyze capabilities", e);
        }
    }

    /**
     * Generate the capability report based on format.
     */
    private String generateReport(UnifiedAnalyzer.AnalysisResult result) {
        return switch (outputFormat.toLowerCase()) {
            case "json" -> generateJsonReport(result);
            default -> generateTextReport(result);
        };
    }

    private String getCapabilityColor(Capability cap) {
        return switch (cap) {
            case CAPABILITY_SAFE -> GREEN;
            case CAPABILITY_ARBITRARY_EXECUTION, CAPABILITY_CGO,
                 CAPABILITY_UNSAFE_POINTER, CAPABILITY_EXEC -> RED;
            default -> YELLOW;
        };
    }

    private String generateTextReport(UnifiedAnalyzer.AnalysisResult result) {
        StringBuilder report = new StringBuilder();

        // Header
        report.append("\n");
        report.append(BOLD).append("═══════════════════════════════════════════════════════").append(RESET).append("\n");
        report.append(BOLD).append("         JavaCapsLock Capability Analysis Report        ").append(RESET).append("\n");
        report.append(BOLD).append("═══════════════════════════════════════════════════════").append(RESET).append("\n");
        report.append("\n");

        // Project info
        report.append(BOLD).append("Project: ").append(BLUE).append(formatProjectCoordinate()).append(RESET).append("\n\n");

        // Summary
        List<CapabilityInfo> caps = result.capabilities();
        Set<Capability> uniqueCaps = caps.stream()
            .map(CapabilityInfo::getCapability)
            .collect(Collectors.toSet());

        Set<String> uniquePackages = caps.stream()
            .map(CapabilityInfo::getPackageName)
            .collect(Collectors.toSet());

        report.append(BOLD).append("Summary:").append(RESET).append("\n");
        report.append("  • Capability paths found: ").append(caps.size()).append("\n");
        report.append("  • Unique capabilities: ").append(uniqueCaps.size()).append("\n");
        report.append("  • Packages involved: ").append(uniquePackages.size()).append("\n");
        report.append("\n");

        // Group by capability
        Map<Capability, List<CapabilityInfo>> byCapability = caps.stream()
            .collect(Collectors.groupingBy(CapabilityInfo::getCapability));

        // Sort alphabetically
        List<Capability> sortedCaps = byCapability.keySet().stream()
            .sorted(Comparator.comparing(Capability::name))
            .toList();

        report.append(BOLD).append("Capabilities:").append(RESET).append("\n");
        report.append("─────────────────────────────────────────────────────\n");

        for (Capability cap : sortedCaps) {
            if (!includeSafe && cap == Capability.CAPABILITY_SAFE) {
                continue;
            }

            List<CapabilityInfo> infos = byCapability.get(cap);

            // Capability name with color based on Go CapsLock rules
            String displayName = cap.name().replace("CAPABILITY_", "");
            String color = getCapabilityColor(cap);
            report.append("\n").append(color).append(BOLD).append(displayName).append(RESET)
                  .append(" - ").append(infos.size()).append(" path(s)\n");

            // Show paths (limited in non-verbose mode)
            int shown = 0;
            int limit = verbose ? MAX_PATHS_VERBOSE : MAX_PATHS_DEFAULT;
            for (CapabilityInfo info : infos) {
                if (shown >= limit) {
                    report.append("    ... and ").append(infos.size() - limit).append(" more\n");
                    break;
                }

                report.append("    • ").append(info.getPackageName());
                // Show DIRECT/TRANSITIVE type
                String capType = info.getCapabilityType().name().replace("CAPABILITY_TYPE_", "");
                report.append(" [").append(capType).append("]");
                if (info.getPathCount() > 0) {
                    report.append("\n      Path: ");
                    for (int i = 0; i < Math.min(info.getPathCount(), 5); i++) {
                        if (i > 0) report.append(" → ");
                        report.append(info.getPath(i).getName());
                    }
                    if (info.getPathCount() > 5) {
                        report.append(" → ...");
                    }
                }
                report.append("\n");
                shown++;
            }
        }

        // Dependency tree (if showTree is enabled)
        // Use cached optional deps map from analysis to show optional deps in tree
        SimpleDependencyResolver.DependencyTree tree = getDependencyTree(cachedOptionalDepsMap);
        if (tree != null) {
            report.append("\n");
            report.append(BOLD).append("Dependencies:").append(RESET).append("\n");
            report.append("─────────────────────────────────────────────────────\n");
            appendDependencyTree(report, tree, "", true);
        }

        return report.toString();
    }

    /**
     * Recursively append dependency tree to report.
     */
    private void appendDependencyTree(StringBuilder report, SimpleDependencyResolver.DependencyTree node, String prefix, boolean isLast) {
        // Check if this is a real node (has artifact or virtual coordinate) or root
        boolean hasContent = node.artifact != null || node.virtualCoordinate != null;

        if (hasContent) {
            String connector = isLast ? "└── " : "├── ";
            report.append(prefix).append(connector).append(node.getCoordinate());
            if (node.scope != null && !"compile".equals(node.scope) && !"optional".equals(node.scope)) {
                report.append(" (").append(node.scope).append(")");
            }
            if (node.isOptional) {
                report.append(" [optional]");
            }
            report.append("\n");
        }

        if (node.children != null && !node.children.isEmpty()) {
            String childPrefix = !hasContent ? "" : prefix + (isLast ? "    " : "│   ");
            for (int i = 0; i < node.children.size(); i++) {
                boolean childIsLast = (i == node.children.size() - 1);
                appendDependencyTree(report, node.children.get(i), childPrefix, childIsLast);
            }
        }
    }

    private String generateJsonReport(UnifiedAnalyzer.AnalysisResult result) {
        List<CapabilityInfo> caps = includeSafe ? result.capabilities() :
            result.capabilities().stream()
                .filter(info -> info.getCapability() != Capability.CAPABILITY_SAFE)
                .toList();

        CapabilityInfoList infoList = CapabilityInfoList.newBuilder()
            .addAllCapabilityInfo(caps)
            .build();

        try {
            return JsonFormat.printer().print(infoList);
        } catch (Exception e) {
            getLog().warn("Failed to generate JSON, falling back to text format: " + e.getMessage());
            return generateTextReport(result);
        }
    }

    private void writeToFile(String report) throws IOException {
        try (PrintWriter writer = new PrintWriter(new FileWriter(outputFile))) {
            writer.print(report);
        }
    }
}
