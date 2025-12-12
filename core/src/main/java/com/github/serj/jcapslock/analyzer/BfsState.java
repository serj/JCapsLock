package com.github.serj.jcapslock.analyzer;

import capslock.proto.GraphOuterClass.Graph;

/**
 * BFS state for path reconstruction during graph traversal.
 * Stores the edge that was used to reach this node in BFS.
 * Similar to Go's bfsState struct in analyzer.go.
 *
 * @param edge The edge that led to this node in the BFS traversal.
 *             null for the starting nodes (capability-bearing functions).
 */
public record BfsState(Graph.Call edge) {

    public boolean hasEdge() {
        return edge != null;
    }
}
