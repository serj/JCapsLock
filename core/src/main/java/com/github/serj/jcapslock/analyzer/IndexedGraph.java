package com.github.serj.jcapslock.analyzer;

import capslock.proto.GraphOuterClass.Graph;
import capslock.proto.CapabilityOuterClass.Capability;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Indexed representation of a Graph proto for efficient traversal.
 * Pre-computes adjacency lists and node sets for fast lookup.
 * Equivalent to Go's indexedGraph struct in analyzer.go.
 */
public class IndexedGraph {

    private final Graph graph;

    /**
     * Nodes marked with CAPABILITY_SAFE.
     * Safe functions do not inherit capabilities from their callees.
     */
    private final Set<Long> safeNodes;

    /**
     * Nodes marked with an explicit (non-implicit) capability.
     * These do not inherit capabilities from their callees.
     * For example, a function marked with FILES capability won't inherit
     * SYSTEM_CALLS from functions it calls.
     */
    private final Set<Long> explicitCapabilityNodes;

    /**
     * Map from capability to set of function indices that have that capability.
     */
    private final Map<Capability, Set<Long>> nodesByCapability;

    /**
     * Outgoing edges indexed by caller function.
     * outgoingFrom[caller] = list of Call edges where caller is the source.
     */
    private final List<List<Graph.Call>> outgoingFrom;

    /**
     * Incoming edges indexed by callee function.
     * incomingTo[callee] = list of Call edges where callee is the target.
     */
    private final List<List<Graph.Call>> incomingTo;

    /**
     * Create an indexed graph from a Graph proto.
     * @param graph The Graph proto to index
     */
    public IndexedGraph(Graph graph) {
        this.graph = graph;
        this.safeNodes = new HashSet<>();
        this.explicitCapabilityNodes = new HashSet<>();
        this.nodesByCapability = new HashMap<>();

        int numFunctions = graph.getFunctionsCount();
        this.outgoingFrom = new ArrayList<>(numFunctions);
        this.incomingTo = new ArrayList<>(numFunctions);

        // Initialize adjacency lists
        for (int i = 0; i < numFunctions; i++) {
            outgoingFrom.add(new ArrayList<>());
            incomingTo.add(new ArrayList<>());
        }

        indexCapabilities();
        indexEdges();
        sortEdgeLists();
    }

    /**
     * Index all capabilities from the graph.
     */
    private void indexCapabilities() {
        for (Graph.FunctionCapability funcCap : graph.getCapabilitiesList()) {
            if (!funcCap.hasCapability() || !funcCap.hasFunction()) {
                continue;
            }

            long functionId = funcCap.getFunction();
            if (functionId < 0 || functionId >= graph.getFunctionsCount()) {
                continue;
            }

            Capability cap = funcCap.getCapability();

            // SAFE capability is special - marks functions that block inheritance
            if (cap == Capability.CAPABILITY_SAFE) {
                safeNodes.add(functionId);
                continue;
            }

            // Track explicit (non-implicit) capabilities
            if (!funcCap.getImplicit()) {
                explicitCapabilityNodes.add(functionId);
            }

            // Add to capability -> nodes mapping
            nodesByCapability
                .computeIfAbsent(cap, k -> new HashSet<>())
                .add(functionId);
        }
    }

    /**
     * Index all call edges into adjacency lists.
     */
    private void indexEdges() {
        for (Graph.Call edge : graph.getCallsList()) {
            if (!edge.hasCaller() || !edge.hasCallee()) {
                continue;
            }

            long caller = edge.getCaller();
            long callee = edge.getCallee();

            if (caller < 0 || caller >= graph.getFunctionsCount() ||
                callee < 0 || callee >= graph.getFunctionsCount()) {
                continue;
            }

            outgoingFrom.get((int) caller).add(edge);
            incomingTo.get((int) callee).add(edge);
        }
    }

    /**
     * Sort edge lists for deterministic traversal order.
     */
    private void sortEdgeLists() {
        Comparator<Graph.Call> edgeComparator = (a, b) -> {
            // Compare by caller first, then by callee, then by call site
            int cmp = Long.compare(a.getCaller(), b.getCaller());
            if (cmp != 0) return cmp;

            cmp = Long.compare(a.getCallee(), b.getCallee());
            if (cmp != 0) return cmp;

            // Compare by call site location if available
            if (a.hasCallSite() && b.hasCallSite()) {
                cmp = a.getCallSite().getFilename().compareTo(b.getCallSite().getFilename());
                if (cmp != 0) return cmp;
                cmp = Long.compare(a.getCallSite().getLine(), b.getCallSite().getLine());
                if (cmp != 0) return cmp;
                return Long.compare(a.getCallSite().getColumn(), b.getCallSite().getColumn());
            }
            return 0;
        };

        for (List<Graph.Call> edges : outgoingFrom) {
            edges.sort(edgeComparator);
        }
        for (List<Graph.Call> edges : incomingTo) {
            edges.sort(edgeComparator);
        }
    }

    // ========== Accessors ==========

    /**
     * Get the underlying Graph proto.
     */
    public Graph getGraph() {
        return graph;
    }

    /**
     * Check if a function is marked as SAFE.
     * @param functionId Function index
     * @return true if the function is marked SAFE
     */
    public boolean isSafe(long functionId) {
        return safeNodes.contains(functionId);
    }

    /**
     * Check if a function has an explicit (non-implicit) capability.
     * @param functionId Function index
     * @return true if the function has an explicit capability
     */
    public boolean hasExplicitCapability(long functionId) {
        return explicitCapabilityNodes.contains(functionId);
    }

    /**
     * Get all outgoing edges from a function.
     * @param functionId Function index
     * @return List of Call edges (sorted for determinism)
     */
    public List<Graph.Call> getOutgoingFrom(long functionId) {
        if (functionId < 0 || functionId >= outgoingFrom.size()) {
            return Collections.emptyList();
        }
        return outgoingFrom.get((int) functionId);
    }

    /**
     * Get all incoming edges to a function.
     * @param functionId Function index
     * @return List of Call edges (sorted for determinism)
     */
    public List<Graph.Call> getIncomingTo(long functionId) {
        if (functionId < 0 || functionId >= incomingTo.size()) {
            return Collections.emptyList();
        }
        return incomingTo.get((int) functionId);
    }

    /**
     * Get the capability to nodes mapping.
     * @return Map from capability to set of function indices
     */
    public Map<Capability, Set<Long>> getNodesByCapability() {
        return Collections.unmodifiableMap(nodesByCapability);
    }

    /**
     * Check if a function belongs to a root package.
     * @param functionId Function index
     * @return true if the function is in a root package
     */
    public boolean isRootPackageFunction(long functionId) {
        if (functionId < 0 || functionId >= graph.getFunctionsCount()) {
            return false;
        }

        Graph.Function func = graph.getFunctions((int) functionId);
        if (!func.hasPackage()) {
            return false;
        }

        long packageId = func.getPackage();
        if (packageId < 0 || packageId >= graph.getPackagesCount()) {
            return false;
        }

        return graph.getPackages((int) packageId).getIsRoot();
    }

    /**
     * Get the package ID for a function.
     * @param functionId Function index
     * @return Package index, or -1 if not found
     */
    public long getPackageId(long functionId) {
        if (functionId < 0 || functionId >= graph.getFunctionsCount()) {
            return -1;
        }

        Graph.Function func = graph.getFunctions((int) functionId);
        return func.hasPackage() ? func.getPackage() : -1;
    }

    /**
     * Get the function name.
     * @param functionId Function index
     * @return Function name, or empty string if not found
     */
    public String getFunctionName(long functionId) {
        if (functionId < 0 || functionId >= graph.getFunctionsCount()) {
            return "";
        }
        return graph.getFunctions((int) functionId).getName();
    }

    /**
     * Get the package path for a function.
     * @param functionId Function index
     * @return Package path, or empty string if not found
     */
    public String getPackagePath(long functionId) {
        long pkgId = getPackageId(functionId);
        if (pkgId < 0 || pkgId >= graph.getPackagesCount()) {
            return "";
        }
        return graph.getPackages((int) pkgId).getPath();
    }

    /**
     * Check if a package is from the standard library.
     * @param packageId Package index
     * @return true if it's a standard library package
     */
    public boolean isStandardLibrary(long packageId) {
        if (packageId < 0 || packageId >= graph.getPackagesCount()) {
            return false;
        }
        return graph.getPackages((int) packageId).getIsStandardLibrary();
    }

    /**
     * Compare two functions for deterministic ordering.
     * @param a First function index
     * @param b Second function index
     * @return Comparison result
     */
    public int compareFunctions(long a, long b) {
        if (a == b) return 0;

        String nameA = getFunctionName(a);
        String nameB = getFunctionName(b);
        int cmp = nameA.compareTo(nameB);
        if (cmp != 0) return cmp;

        // If names are equal, compare by package
        String pkgA = getPackagePath(a);
        String pkgB = getPackagePath(b);
        return pkgA.compareTo(pkgB);
    }
}
