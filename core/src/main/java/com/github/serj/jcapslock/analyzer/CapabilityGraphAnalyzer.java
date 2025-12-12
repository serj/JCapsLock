package com.github.serj.jcapslock.analyzer;

import capslock.proto.GraphOuterClass.Graph;
import capslock.proto.CapabilityOuterClass.Capability;
import capslock.proto.CapabilityOuterClass.CapabilityInfo;
import capslock.proto.CapabilityOuterClass.CapabilityType;
import capslock.proto.CapabilityOuterClass.Function;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Analyzes call graphs for capability propagation using two-phase BFS.
 * This matches Go CapsLock's algorithm in analyzer.go.
 *
 * The algorithm:
 * 1. Backward BFS from capability-bearing functions to find all reachable nodes
 * 2. Forward BFS from root package functions, only following edges to reachable nodes
 *
 * This ensures we only output paths that actually connect roots to capabilities.
 */
public class CapabilityGraphAnalyzer {

    /**
     * Callback interface for forEachPath.
     */
    @FunctionalInterface
    public interface PathCallback {
        void accept(Capability capability, Map<Long, BfsState> bfsState, long rootFunction);
    }

    /**
     * Search backwards from capability-bearing functions.
     * Returns a map of all functions that can reach a capability.
     *
     * @param g Indexed graph
     * @param nodesByCapability Map of capabilities to their function nodes
     * @return BFS state map for path reconstruction
     */
    public Map<Long, BfsState> searchBackwardsFromCapabilities(
            IndexedGraph g,
            Map<Capability, Set<Long>> nodesByCapability) {

        Map<Long, BfsState> visited = new HashMap<>();
        List<Long> queue = new ArrayList<>();

        // Initialize queue with all capability nodes (except SAFE)
        for (Set<Long> nodes : nodesByCapability.values()) {
            for (Long v : nodes) {
                if (g.isSafe(v)) {
                    continue;
                }
                if (!visited.containsKey(v)) {
                    queue.add(v);
                    visited.put(v, new BfsState(null));
                }
            }
        }

        // Sort for deterministic order
        queue.sort(g::compareFunctions);

        // BFS backward through the call graph
        while (!queue.isEmpty()) {
            long v = queue.remove(0);

            for (Graph.Call edge : g.getIncomingTo(v)) {
                long caller = edge.getCaller();

                // Skip safe functions
                if (g.isSafe(caller)) {
                    continue;
                }

                // If caller has an explicit capability, don't traverse past it
                // (it doesn't inherit from callees)
                if (g.hasExplicitCapability(caller)) {
                    continue;
                }

                // Skip already visited
                if (visited.containsKey(caller)) {
                    continue;
                }

                visited.put(caller, new BfsState(edge));
                queue.add(caller);
            }
        }

        return visited;
    }

    /**
     * Analyze the graph and call callback for each (capability, root_function) pair.
     * This is the main entry point matching Go's forEachPath function.
     *
     * @param graph The Graph proto to analyze
     * @param callback Called for each capability path found
     */
    public void forEachPath(Graph graph, PathCallback callback) {
        IndexedGraph g = new IndexedGraph(graph);

        // Process each capability in sorted order
        List<Capability> caps = new ArrayList<>(g.getNodesByCapability().keySet());
        Collections.sort(caps);

        for (Capability cap : caps) {
            Set<Long> nodes = g.getNodesByCapability().get(cap);
            if (nodes == null || nodes.isEmpty()) {
                continue;
            }

            Map<Long, BfsState> visited = new HashMap<>();
            List<Long> queue = new ArrayList<>();

            // Initialize with capability nodes
            for (Long v : nodes) {
                if (g.isSafe(v)) {
                    continue;
                }
                queue.add(v);
                visited.put(v, new BfsState(null));
            }

            // Sort for determinism
            queue.sort(g::compareFunctions);

            // Call callback for root package functions that have this capability directly
            for (Long v : queue) {
                if (g.isRootPackageFunction(v)) {
                    callback.accept(cap, visited, v);
                }
            }

            // BFS backward, calling callback for each root function found
            while (!queue.isEmpty()) {
                long v = queue.remove(0);

                for (Graph.Call edge : g.getIncomingTo(v)) {
                    long caller = edge.getCaller();

                    // Skip safe functions
                    if (g.isSafe(caller)) {
                        continue;
                    }

                    // Skip already visited
                    if (visited.containsKey(caller)) {
                        continue;
                    }

                    // Skip explicit capability nodes (they don't inherit)
                    if (g.hasExplicitCapability(caller)) {
                        continue;
                    }

                    visited.put(caller, new BfsState(edge));
                    queue.add(caller);

                    // If this is a root package function, output it
                    if (g.isRootPackageFunction(caller)) {
                        callback.accept(cap, visited, caller);
                    }
                }
            }
        }
    }

    /**
     * Analyze capabilities with full output generation.
     * Supports all granularity levels.
     *
     * @param graph The Graph proto to analyze
     * @param granularity Output granularity level
     * @param omitPaths If true, don't include call paths in output
     * @return List of CapabilityInfo results
     */
    public List<CapabilityInfo> getCapabilityInfo(Graph graph, Granularity granularity, boolean omitPaths) {
        return getCapabilityInfo(graph, granularity, omitPaths, Collections.emptySet());
    }

    /**
     * Analyze capabilities with full output generation and optional package tracking.
     * Supports all granularity levels.
     *
     * @param graph The Graph proto to analyze
     * @param granularity Output granularity level
     * @param omitPaths If true, don't include call paths in output
     * @param optionalPackages Set of package names from optional dependencies
     * @return List of CapabilityInfo results
     */
    public List<CapabilityInfo> getCapabilityInfo(Graph graph, Granularity granularity, boolean omitPaths, Set<String> optionalPackages) {
        if (granularity == Granularity.INTERMEDIATE) {
            return getIntermediatePackages(graph, omitPaths);
        }

        IndexedGraph g = new IndexedGraph(graph);
        List<CapabilityInfoWithFunction> results = new ArrayList<>();

        forEachPath(graph, (cap, bfsState, rootFunction) -> {
            CapabilityInfo.Builder builder = CapabilityInfo.newBuilder();
            builder.setCapability(cap);

            // Determine package info
            long pkgId = g.getPackageId(rootFunction);
            if (pkgId >= 0 && pkgId < graph.getPackagesCount()) {
                Graph.Package pkg = graph.getPackages((int) pkgId);
                builder.setPackageDir(pkg.getPath());
                builder.setPackageName(pkg.getName());
            }

            // Build call path and determine capability type
            CapabilityType capType = CapabilityType.CAPABILITY_TYPE_DIRECT;
            boolean crossesOptional = false;

            if (!omitPaths) {
                List<Long> pathNodes = reconstructPath(bfsState, rootFunction);
                StringBuilder depPath = new StringBuilder();

                for (int i = 0; i < pathNodes.size(); i++) {
                    long nodeId = pathNodes.get(i);
                    String funcName = g.getFunctionName(nodeId);
                    String funcPkg = g.getPackagePath(nodeId);

                    Function.Builder funcBuilder = Function.newBuilder()
                        .setName(funcName)
                        .setPackage(funcPkg);
                    builder.addPath(funcBuilder.build());

                    if (i > 0) {
                        depPath.append(" ");
                    }
                    depPath.append(funcName);

                    // Check if capability is transitive (crosses package boundary from root)
                    long nodePkgId = g.getPackageId(nodeId);
                    if (nodePkgId != pkgId && !g.isStandardLibrary(nodePkgId)) {
                        capType = CapabilityType.CAPABILITY_TYPE_TRANSITIVE;

                        // Check if this package is from an optional dependency
                        if (optionalPackages.contains(funcPkg)) {
                            crossesOptional = true;
                        }
                    }
                }

                builder.setDepPath(depPath.toString());
            }

            // Upgrade to TRANSITIVE_OPTIONAL if path crosses optional package
            if (crossesOptional) {
                capType = CapabilityType.CAPABILITY_TYPE_TRANSITIVE_OPTIONAL;
            }

            builder.setCapabilityType(capType);
            results.add(new CapabilityInfoWithFunction(builder.build(), rootFunction));
        });

        // Sort results
        results.sort((a, b) -> {
            int cmp = a.info.getCapability().compareTo(b.info.getCapability());
            if (cmp != 0) return cmp;
            return g.compareFunctions(a.functionId, b.functionId);
        });

        // Apply granularity filtering
        if (granularity == Granularity.PACKAGE) {
            return filterByPackage(results, g);
        }

        // FUNCTION granularity - return all paths
        List<CapabilityInfo> output = new ArrayList<>();
        for (CapabilityInfoWithFunction r : results) {
            output.add(r.info);
        }
        return output;
    }

    /**
     * Filter results to one per (capability, package) pair.
     */
    private List<CapabilityInfo> filterByPackage(List<CapabilityInfoWithFunction> results, IndexedGraph g) {
        Set<String> seen = new HashSet<>();
        List<CapabilityInfo> filtered = new ArrayList<>();

        for (CapabilityInfoWithFunction r : results) {
            long pkgId = g.getPackageId(r.functionId);
            String key = r.info.getCapability().name() + ":" + pkgId;

            if (!seen.contains(key)) {
                seen.add(key);
                filtered.add(r.info);
            }
        }

        return filtered;
    }

    /**
     * Get intermediate packages - one entry per (capability, intermediate_package) pair.
     * Uses two-phase BFS per capability: backward from capability nodes, then forward from roots.
     */
    private List<CapabilityInfo> getIntermediatePackages(Graph graph, boolean omitPaths) {
        IndexedGraph g = new IndexedGraph(graph);
        Map<String, CapabilityInfo> seen = new LinkedHashMap<>();

        // For each capability, do backward then forward search
        for (Map.Entry<Capability, Set<Long>> entry : g.getNodesByCapability().entrySet()) {
            Capability cap = entry.getKey();
            Map<Capability, Set<Long>> singleCap = Collections.singletonMap(cap, entry.getValue());
            Map<Long, BfsState> capBfs = searchBackwardsFromCapabilities(g, singleCap);

            Map<Long, BfsState> rootBfs = new HashMap<>();
            List<Long> queue = new ArrayList<>();

            // Initialize with root functions
            for (Long v : capBfs.keySet()) {
                if (g.isRootPackageFunction(v)) {
                    queue.add(v);
                    rootBfs.put(v, new BfsState(null));
                }
            }
            queue.sort(g::compareFunctions);

            // Forward search, recording each package we encounter
            while (!queue.isEmpty()) {
                long v = queue.remove(0);
                long pkgId = g.getPackageId(v);

                if (pkgId >= 0) {
                    String key = cap.name() + ":" + pkgId;
                    if (!seen.containsKey(key)) {
                        Graph.Package pkg = graph.getPackages((int) pkgId);
                        CapabilityInfo.Builder builder = CapabilityInfo.newBuilder()
                            .setCapability(cap)
                            .setPackageDir(pkg.getPath())
                            .setPackageName(pkg.getName());

                        if (!omitPaths) {
                            // Build path from root to this node, then to capability
                            List<Long> toRoot = reconstructPathReverse(rootBfs, v);
                            List<Long> toCap = reconstructPath(capBfs, v);

                            Collections.reverse(toRoot);
                            for (Long nodeId : toRoot) {
                                builder.addPath(Function.newBuilder()
                                    .setName(g.getFunctionName(nodeId))
                                    .setPackage(g.getPackagePath(nodeId))
                                    .build());
                            }
                            // Skip first element of toCap since it's v (already included)
                            for (int i = 1; i < toCap.size(); i++) {
                                long nodeId = toCap.get(i);
                                builder.addPath(Function.newBuilder()
                                    .setName(g.getFunctionName(nodeId))
                                    .setPackage(g.getPackagePath(nodeId))
                                    .build());
                            }
                        }

                        seen.put(key, builder.build());
                    }
                }

                // Continue traversal
                if (!g.hasExplicitCapability(v)) {
                    for (Graph.Call edge : g.getOutgoingFrom(v)) {
                        long callee = edge.getCallee();
                        if (capBfs.containsKey(callee) && !rootBfs.containsKey(callee)) {
                            rootBfs.put(callee, new BfsState(edge));
                            queue.add(callee);
                        }
                    }
                }
            }
        }

        // Sort results
        List<CapabilityInfo> results = new ArrayList<>(seen.values());
        results.sort(Comparator.comparing(CapabilityInfo::getCapability)
                .thenComparing(CapabilityInfo::getPackageDir));

        return results;
    }

    /**
     * Reconstruct path from root function to capability by following BFS edges.
     */
    private List<Long> reconstructPath(Map<Long, BfsState> bfsState, long startNode) {
        List<Long> path = new ArrayList<>();
        long current = startNode;

        while (true) {
            path.add(current);
            BfsState state = bfsState.get(current);
            if (state == null || !state.hasEdge()) {
                break;
            }
            current = state.edge().getCallee();
        }

        return path;
    }

    /**
     * Reconstruct path in reverse (following caller edges).
     */
    private List<Long> reconstructPathReverse(Map<Long, BfsState> bfsState, long startNode) {
        List<Long> path = new ArrayList<>();
        long current = startNode;

        while (true) {
            path.add(current);
            BfsState state = bfsState.get(current);
            if (state == null || !state.hasEdge()) {
                break;
            }
            current = state.edge().getCaller();
        }

        return path;
    }

    /** Helper record to track function ID alongside CapabilityInfo. */
    private record CapabilityInfoWithFunction(CapabilityInfo info, long functionId) {}
}
