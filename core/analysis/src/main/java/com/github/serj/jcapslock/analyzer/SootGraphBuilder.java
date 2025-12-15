package com.github.serj.jcapslock.analyzer;

import capslock.proto.CapabilityOuterClass.Capability;
import capslock.proto.GraphOuterClass.Graph;
import sootup.core.model.SootMethod;
import sootup.core.types.ClassType;

/**
 * Extension of GraphProtoBuilder that adds SootUp-specific methods.
 * Wraps GraphProtoBuilder for use in static analysis with SootUp.
 */
public class SootGraphBuilder {

    private final GraphProtoBuilder builder;

    public SootGraphBuilder() {
        this.builder = new GraphProtoBuilder();
    }

    public SootGraphBuilder(GraphProtoBuilder builder) {
        this.builder = builder;
    }

    /**
     * Get the underlying GraphProtoBuilder.
     */
    public GraphProtoBuilder getBuilder() {
        return builder;
    }

    /**
     * Add a function from a SootUp SootMethod.
     * @param method The SootMethod to add
     * @return The index of the added function
     */
    public int addFunction(SootMethod method) {
        ClassType classType = method.getDeclaringClassType();
        String className = classType.getFullyQualifiedName();
        String methodName = method.getName();

        // Convert to internal name format (with slashes)
        String internalName = className.replace('.', '/');

        return builder.addFunction(internalName, methodName);
    }

    /**
     * Add a function and mark its package as root.
     */
    public int addRootFunction(SootMethod method) {
        ClassType classType = method.getDeclaringClassType();
        sootup.core.signatures.PackageName pkg = classType.getPackageName();
        String packageName = pkg != null ? pkg.getName() : "";
        builder.markPackageAsRoot(packageName);
        return addFunction(method);
    }

    // Delegate methods to underlying builder
    public int addFunction(String owner, String name) {
        return builder.addFunction(owner, name);
    }

    public int addRootFunction(String owner, String name) {
        return builder.addRootFunction(owner, name);
    }

    public void addCall(int callerId, int calleeId) {
        builder.addCall(callerId, calleeId);
    }

    public void addCapability(int functionId, Capability capability) {
        builder.addCapability(functionId, capability);
    }

    public void addCapability(int functionId, Capability capability, boolean implicit) {
        builder.addCapability(functionId, capability, implicit);
    }

    public void markPackageAsRoot(String packageName) {
        builder.markPackageAsRoot(packageName);
    }

    public void markPackageAsOptional(String packageName) {
        builder.markPackageAsOptional(packageName);
    }

    public int getFunctionIndex(String fullyQualifiedName) {
        return builder.getFunctionIndex(fullyQualifiedName);
    }

    public capslock.proto.GraphOuterClass.Graph build() {
        return builder.build();
    }

    public void clear() {
        builder.clear();
    }
}