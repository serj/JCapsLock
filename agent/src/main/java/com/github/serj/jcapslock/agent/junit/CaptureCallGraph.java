package com.github.serj.jcapslock.agent.junit;

import org.junit.jupiter.api.extension.ExtendWith;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Enables call graph capture for a test class or method.
 *
 * <p>Usage:
 * <pre>
 * {@literal @}CaptureCallGraph
 * class MyTest {
 *     {@literal @}Test
 *     void myTest(Graph graph) {
 *         // test code
 *     }
 * }
 * </pre>
 *
 * <p>With filtering:
 * <pre>
 * {@literal @}CaptureCallGraph(include = {"com.myapp"}, exclude = {"com.myapp.generated"})
 * class MyTest { ... }
 * </pre>
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@ExtendWith(CapslockCallGraphExtension.class)
public @interface CaptureCallGraph {

    /**
     * Package prefixes to include (empty = all).
     */
    String[] include() default {};

    /**
     * Package prefixes to exclude.
     */
    String[] exclude() default {};
}