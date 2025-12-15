package com.github.serj.jcapslock.agent.junit;

import capslock.proto.GraphOuterClass.Graph;
import com.github.serj.jcapslock.agent.RuntimeCallGraph;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ExtensionContext.Namespace;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolver;

/**
 * JUnit 5 extension that captures runtime call graphs during tests.
 *
 * <p>Usage:
 * <pre>
 * {@literal @}ExtendWith(CapslockCallGraphExtension.class)
 * class MyTest {
 *     {@literal @}Test
 *     void myTest(Graph graph) {
 *         // test code that triggers capabilities
 *         // graph contains the captured call graph
 *     }
 * }
 * </pre>
 */
public class CapslockCallGraphExtension implements BeforeEachCallback, AfterEachCallback, ParameterResolver {

    private static final Namespace NAMESPACE = Namespace.create(CapslockCallGraphExtension.class);
    private static final String GRAPH_KEY = "capturedGraph";

    @Override
    public void beforeEach(ExtensionContext context) {
        RuntimeCallGraph.clear();

        // Apply configuration from annotation if present
        context.getTestMethod()
                .map(m -> m.getAnnotation(CaptureCallGraph.class))
                .or(() -> context.getTestClass().map(c -> c.getAnnotation(CaptureCallGraph.class)))
                .ifPresent(annotation -> {
                    String include = String.join(",", annotation.include());
                    String exclude = String.join(",", annotation.exclude());
                    RuntimeCallGraph.configure(include, exclude);
                });

        RuntimeCallGraph.startRecording();
    }

    @Override
    public void afterEach(ExtensionContext context) {
        RuntimeCallGraph.stopRecording();
        Graph graph = RuntimeCallGraph.toProto();
        context.getStore(NAMESPACE).put(GRAPH_KEY, graph);
    }

    @Override
    public boolean supportsParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
        return parameterContext.getParameter().getType() == Graph.class;
    }

    @Override
    public Object resolveParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
        return extensionContext.getStore(NAMESPACE).get(GRAPH_KEY, Graph.class);
    }
}