package com.github.serj.jcapslock.analyzer;

import capslock.proto.CapabilityOuterClass.Capability;
import sootup.core.jimple.common.expr.AbstractInvokeExpr;
import sootup.core.jimple.common.expr.JCastExpr;
import sootup.core.jimple.common.stmt.JAssignStmt;
import sootup.core.jimple.common.stmt.JInvokeStmt;
import sootup.core.jimple.common.stmt.Stmt;
import sootup.core.model.Body;
import sootup.core.model.SootMethod;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.logging.Logger;

/**
 * Detects implicit capabilities from bytecode analysis.
 * Similar to Go CapsLock's source-level analysis for usesReflect, noSource, etc.
 *
 * Implicit capabilities:
 * - CAPABILITY_REFLECT: Usage of reflection APIs
 * - CAPABILITY_UNSAFE_POINTER: Usage of sun.misc.Unsafe
 * - CAPABILITY_CGO: Native methods (JNI) or java.lang.foreign (FFM API)
 */
public class ImplicitCapabilityDetector {

    private static final Logger LOGGER = Logger.getLogger(ImplicitCapabilityDetector.class.getName());

    /**
     * Types that represent reflection in Java.
     */
    private static final Set<String> REFLECTION_TYPES = Set.of(
        "java.lang.reflect.Method",
        "java.lang.reflect.Field",
        "java.lang.reflect.Constructor",
        "java.lang.Class",
        "java.lang.invoke.MethodHandle",
        "java.lang.invoke.MethodHandles",
        "java.lang.invoke.MethodHandles$Lookup",
        "java.lang.invoke.VarHandle",
        "java.lang.invoke.CallSite",
        "java.lang.invoke.LambdaMetafactory"
    );

    /**
     * Prefixes for reflection types.
     */
    private static final List<String> REFLECTION_TYPE_PREFIXES = List.of(
        "java.lang.reflect.",
        "java.lang.invoke."
    );

    /**
     * Types that represent unsafe pointer operations (CAPABILITY_UNSAFE_POINTER).
     */
    private static final Set<String> UNSAFE_POINTER_TYPES = Set.of(
        "sun.misc.Unsafe",
        "jdk.internal.misc.Unsafe"
    );

    /**
     * Prefixes for Foreign Function & Memory API (CAPABILITY_CGO).
     * java.lang.foreign is Java's equivalent of CGO - calling native code.
     */
    private static final List<String> FOREIGN_TYPE_PREFIXES = List.of(
        "java.lang.foreign."
    );

    /**
     * Detect all implicit capabilities for a method.
     *
     * @param method The method to analyze
     * @return Set of implicit capabilities detected
     */
    public Set<Capability> detectImplicitCapabilities(SootMethod method) {
        Set<Capability> capabilities = EnumSet.noneOf(Capability.class);

        // Check for no source (native methods) - JNI is equivalent to CGO in Go
        if (hasNoSource(method)) {
            capabilities.add(Capability.CAPABILITY_CGO);
        }

        // Only analyze methods with bodies for the other checks
        if (!method.hasBody()) {
            return capabilities;
        }

        try {
            Body body = method.getBody();

            // Check for reflection usage
            if (usesReflection(body)) {
                capabilities.add(Capability.CAPABILITY_REFLECT);
            }

            // Check for unsafe pointer usage (sun.misc.Unsafe)
            if (usesUnsafePointer(body)) {
                capabilities.add(Capability.CAPABILITY_UNSAFE_POINTER);
            }

            // Check for Foreign Function & Memory API (java.lang.foreign)
            if (usesForeignMemory(body)) {
                capabilities.add(Capability.CAPABILITY_CGO);
            }
        } catch (Exception e) {
            LOGGER.fine("Could not analyze method body for " + method.getSignature() + ": " + e.getMessage());
        }

        return capabilities;
    }

    /**
     * Detect if method has no analyzable source (native, synthetic without body).
     * Similar to Go's noSource() function.
     *
     * @param method The method to check
     * @return true if method has no analyzable source
     */
    public boolean hasNoSource(SootMethod method) {
        // Native methods have no body - can execute arbitrary code
        if (method.isNative()) {
            return true;
        }

        // Abstract methods are not a concern (they have no implementation)
        if (method.isAbstract()) {
            return false;
        }

        // Check if body is available
        // Method has no body but is not abstract/native - unusual but flag it
        return !method.hasBody();
    }

    public boolean usesReflection(Body body) {
        return usesApiType(body, this::isReflectionTypeName);
    }

    public boolean usesUnsafePointer(Body body) {
        return usesApiType(body, this::isUnsafePointerType);
    }

    public boolean usesForeignMemory(Body body) {
        return usesApiType(body, this::isForeignType);
    }

    /**
     * Generic check for API type usage in method body.
     * Scans invocations and assignments for types matching the predicate.
     */
    private boolean usesApiType(Body body, Predicate<String> typeChecker) {
        for (Stmt stmt : body.getStmts()) {
            if (stmt instanceof JInvokeStmt invokeStmt) {
                Optional<AbstractInvokeExpr> invokeOpt = invokeStmt.getInvokeExpr();
                if (invokeOpt.isPresent()) {
                    String declaringClass = invokeOpt.get().getMethodSignature().getDeclClassType().toString();
                    if (typeChecker.test(declaringClass)) {
                        return true;
                    }
                }
            }

            if (stmt instanceof JAssignStmt assign) {
                if (typeChecker.test(assign.getLeftOp().getType().toString()) ||
                    typeChecker.test(assign.getRightOp().getType().toString())) {
                    return true;
                }

                if (assign.getRightOp() instanceof AbstractInvokeExpr invoke) {
                    String declaringClass = invoke.getMethodSignature().getDeclClassType().toString();
                    if (typeChecker.test(declaringClass)) {
                        return true;
                    }
                }

                if (assign.getRightOp() instanceof JCastExpr cast) {
                    if (typeChecker.test(cast.getType().toString())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean isReflectionTypeName(String typeName) {
        if (REFLECTION_TYPES.contains(typeName)) {
            return true;
        }

        for (String prefix : REFLECTION_TYPE_PREFIXES) {
            if (typeName.startsWith(prefix)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Check if a type name is an unsafe pointer type (sun.misc.Unsafe).
     */
    private boolean isUnsafePointerType(String typeName) {
        return UNSAFE_POINTER_TYPES.contains(typeName);
    }

    /**
     * Check if a type name is a foreign memory type (java.lang.foreign).
     */
    private boolean isForeignType(String typeName) {
        for (String prefix : FOREIGN_TYPE_PREFIXES) {
            if (typeName.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
