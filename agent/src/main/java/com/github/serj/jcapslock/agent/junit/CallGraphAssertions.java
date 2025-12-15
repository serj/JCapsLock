package com.github.serj.jcapslock.agent.junit;

import capslock.proto.CapabilityOuterClass.Capability;
import capslock.proto.GraphOuterClass.Graph;

import java.util.HashSet;
import java.util.Set;

/**
 * Fluent assertions for verifying call graph properties.
 *
 * <p>Usage:
 * <pre>
 * import static com.github.serj.jcapslock.agent.junit.CallGraphAssertions.assertThat;
 *
 * {@literal @}Test
 * void testFileCapability(Graph graph) {
 *     assertThat(graph)
 *         .hasCapability(Capability.CAPABILITY_FILES)
 *         .hasEdge("MyClass.readFile", "FileHelper.open");
 * }
 * </pre>
 */
public class CallGraphAssertions {

    public static CallGraphAssert assertThat(Graph graph) {
        return new CallGraphAssert(graph);
    }

    public record CallGraphAssert(Graph graph) {

        /**
         * Assert that the graph contains a specific capability.
         */
        public CallGraphAssert hasCapability(Capability capability) {
            boolean found = graph.getCapabilitiesList().stream()
                    .anyMatch(fc -> fc.getCapability() == capability);
            if (!found) {
                throw new AssertionError("Expected graph to have capability " + capability +
                        ", but found: " + getCapabilities());
            }
            return this;
        }

        /**
         * Assert that the graph does not contain a specific capability.
         */
        public CallGraphAssert doesNotHaveCapability(Capability capability) {
            boolean found = graph.getCapabilitiesList().stream()
                    .anyMatch(fc -> fc.getCapability() == capability);
            if (found) {
                throw new AssertionError("Expected graph to NOT have capability " + capability);
            }
            return this;
        }

        /**
         * Assert that the graph contains an edge between two methods.
         * Method names can be partial (e.g., "MyClass.method" matches "com.example.MyClass.method").
         */
        public CallGraphAssert hasEdge(String callerPattern, String calleePattern) {
            for (Graph.Call call : graph.getCallsList()) {
                String callerName = graph.getFunctions((int) call.getCaller()).getName();
                String calleeName = graph.getFunctions((int) call.getCallee()).getName();

                if (callerName.contains(callerPattern) && calleeName.contains(calleePattern)) {
                    return this;
                }
            }
            throw new AssertionError("Expected edge from '" + callerPattern + "' to '" + calleePattern +
                    "', but no matching edge found in graph with " + graph.getCallsCount() + " edges");
        }

        /**
         * Assert that the graph has at least the specified number of edges.
         */
        public CallGraphAssert hasMinimumEdges(int count) {
            if (graph.getCallsCount() < count) {
                throw new AssertionError("Expected at least " + count + " edges, but found " + graph.getCallsCount());
            }
            return this;
        }

        /**
         * Assert that the graph has at least the specified number of functions.
         */
        public CallGraphAssert hasMinimumFunctions(int count) {
            if (graph.getFunctionsCount() < count) {
                throw new AssertionError("Expected at least " + count + " functions, but found " + graph.getFunctionsCount());
            }
            return this;
        }

        /**
         * Assert that the graph contains a function matching the pattern.
         */
        public CallGraphAssert hasFunction(String pattern) {
            for (Graph.Function func : graph.getFunctionsList()) {
                if (func.getName().contains(pattern)) {
                    return this;
                }
            }
            throw new AssertionError("Expected function matching '" + pattern + "', but not found");
        }

        private Set<Capability> getCapabilities() {
            Set<Capability> caps = new HashSet<>();
            for (Graph.FunctionCapability fc : graph.getCapabilitiesList()) {
                caps.add(fc.getCapability());
            }
            return caps;
        }
    }
}