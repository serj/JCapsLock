package com.github.serj.jcapslock.analyzer;

import capslock.proto.GraphOuterClass;
import capslock.proto.GraphOuterClass.Graph;
import capslock.proto.CapabilityOuterClass.Capability;
import com.github.serj.jcapslock.util.JavaUtils;
import sootup.core.model.SootMethod;
import sootup.core.signatures.MethodSignature;
import sootup.core.types.ClassType;
import org.objectweb.asm.Type;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Builder for constructing Graph proto structures from Java bytecode analysis.
 * This is a utility class focused only on building the proto structure,
 * not performing analysis.
 */
public class GraphProtoBuilder {
    private static final Logger LOGGER = Logger.getLogger(GraphProtoBuilder.class.getName());

    private final Graph.Builder graphBuilder;
    private final Map<String, Integer> functionIndex;
    private final Map<String, Integer> packageIndex;
    private final List<Graph.Package.Builder> packageBuilders;
    private final Set<String> rootPackages;
    private final Set<String> optionalPackages;
    private int nextFunctionId = 0;
    private int nextPackageId = 0;
    
    public GraphProtoBuilder() {
        this.graphBuilder = Graph.newBuilder();
        this.graphBuilder.setLanguage("java");
        this.functionIndex = new HashMap<>();
        this.packageIndex = new HashMap<>();
        this.packageBuilders = new ArrayList<>();
        this.rootPackages = new HashSet<>();
        this.optionalPackages = new HashSet<>();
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
        String fullyQualifiedName = className + "." + methodName;
        
        // Get package name from the class type
        sootup.core.signatures.PackageName pkg = classType.getPackageName();
        String packageName = pkg != null ? pkg.getName() : "";
        
        // Use SootUp's built-in method to get simple class name
        String simpleClassName = classType.getClassName();
        
        return addFunctionInternal(fullyQualifiedName, packageName, simpleClassName, methodName);
    }
    
    /**
     * Add a function using ASM internal notation.
     * @param owner The internal class name (e.g., "java/lang/String")
     * @param name The method name
     * @return The index of the added function
     */
    public int addFunction(String owner, String name) {
        // Use ASM's Type class to convert internal name to class name
        String className = Type.getObjectType(owner).getClassName();
        String fullyQualifiedName = className + "." + name;
        
        // Extract package and simple class name
        int lastDot = className.lastIndexOf('.');
        String packageName = lastDot > 0 ? className.substring(0, lastDot) : "";
        String simpleClassName = lastDot > 0 ? className.substring(lastDot + 1) : className;
        
        return addFunctionInternal(fullyQualifiedName, packageName, simpleClassName, name);
    }
    
    /**
     * Internal method to add a function with all components.
     */
    private int addFunctionInternal(String fullyQualifiedName, String packageName, 
                                   String simpleClassName, String methodName) {
        Integer existingIndex = functionIndex.get(fullyQualifiedName);
        if (existingIndex != null) {
            return existingIndex;
        }
        
        int functionId = nextFunctionId++;
        functionIndex.put(fullyQualifiedName, functionId);
        
        int packageId = getOrCreatePackage(packageName);
        
        Graph.Function.Builder functionBuilder = Graph.Function.newBuilder()
            .setName(fullyQualifiedName)
            .setPackage(packageId)
            .setFunction(methodName)
            .setType(simpleClassName);
        
        graphBuilder.addFunctions(functionBuilder.build());
        return functionId;
    }
    
    /**
     * Add a call edge between two functions.
     */
    public void addCall(int callerId, int calleeId) {
        graphBuilder.addCalls(Graph.Call.newBuilder()
            .setCaller(callerId)
            .setCallee(calleeId)
            .build());
    }
    
    /**
     * Add a capability to a function.
     * Uses implicit=false by default (explicit capability from classifier).
     */
    public void addCapability(int functionId, Capability capability) {
        addCapability(functionId, capability, false);
    }

    /**
     * Add a capability to a function with explicit/implicit flag.
     *
     * @param functionId The function index
     * @param capability The capability to add
     * @param implicit true if detected by source/bytecode analysis (REFLECT, UNSAFE_POINTER),
     *                 false if from explicit classifier mapping (java-interesting.cm)
     *
     * Explicit capabilities do not inherit from callees.
     * Implicit capabilities still inherit from callees.
     */
    public void addCapability(int functionId, Capability capability, boolean implicit) {
        Graph.FunctionCapability.Builder builder = Graph.FunctionCapability.newBuilder()
            .setFunction(functionId)
            .setCapability(capability);

        if (implicit) {
            builder.setImplicit(true);
        }

        graphBuilder.addCapabilities(builder.build());
        LOGGER.fine("Added " + (implicit ? "implicit" : "explicit") +
                   " capability " + capability + " to function " + functionId);
    }
    
    /**
     * Get the index of a function by its fully qualified name.
     */
    public int getFunctionIndex(String fullyQualifiedName) {
        Integer index = functionIndex.get(fullyQualifiedName);
        return index != null ? index : -1;
    }
    
    /**
     * Build the final Graph proto.
     * Packages are built here with their final isRoot flags.
     */
    public Graph build() {
        // Build all packages now (with correct isRoot flags)
        for (Graph.Package.Builder pkgBuilder : packageBuilders) {
            graphBuilder.addPackages(pkgBuilder.build());
        }

        Graph graph = graphBuilder.build();
        LOGGER.info("Built graph with " + graph.getFunctionsCount() + " functions, " +
                   graph.getPackagesCount() + " packages (" + rootPackages.size() + " root), " +
                   graph.getCallsCount() + " calls, " +
                   graph.getCapabilitiesCount() + " capabilities");
        return graph;
    }
    
    private int getOrCreatePackage(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            packageName = "(default)";
        }

        Integer existingIndex = packageIndex.get(packageName);
        if (existingIndex != null) {
            return existingIndex;
        }

        int packageId = nextPackageId++;
        packageIndex.put(packageName, packageId);

        // Store builder - don't build yet, isRoot may be set later
        Graph.Package.Builder pkgBuilder = Graph.Package.newBuilder()
            .setName(packageName)
            .setPath(packageName)
            .setIsStandardLibrary(JavaUtils.isJdkPackage(packageName));

        packageBuilders.add(pkgBuilder);

        return packageId;
    }

    /**
     * Mark a package as a root package.
     * Root packages are the packages being analyzed (as opposed to dependencies).
     *
     * @param packageName The package name to mark as root
     */
    public void markPackageAsRoot(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            packageName = "(default)";
        }

        // Ensure package exists
        int packageId = getOrCreatePackage(packageName);

        // Update the builder's isRoot flag
        packageBuilders.get(packageId).setIsRoot(true);
        rootPackages.add(packageName);
    }

    /**
     * Check if a package is marked as root.
     */
    public boolean isRootPackage(String packageName) {
        return rootPackages.contains(packageName);
    }

    /**
     * Add a function and mark its package as root.
     */
    public int addRootFunction(SootMethod method) {
        ClassType classType = method.getDeclaringClassType();
        sootup.core.signatures.PackageName pkg = classType.getPackageName();
        String packageName = pkg != null ? pkg.getName() : "";
        markPackageAsRoot(packageName);
        return addFunction(method);
    }

    /**
     * Add a function and mark its package as root.
     */
    public int addRootFunction(String owner, String name) {
        String className = Type.getObjectType(owner).getClassName();
        int lastDot = className.lastIndexOf('.');
        String packageName = lastDot > 0 ? className.substring(0, lastDot) : "";
        markPackageAsRoot(packageName);
        return addFunction(owner, name);
    }

    /**
     * Mark a package as coming from an optional dependency.
     * Optional packages are from dependencies marked as optional in the parent's POM.
     *
     * @param packageName The package name to mark as optional
     */
    public void markPackageAsOptional(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            packageName = "(default)";
        }
        optionalPackages.add(packageName);
    }

    /**
     * Check if a package is from an optional dependency.
     */
    public boolean isOptionalPackage(String packageName) {
        return optionalPackages.contains(packageName);
    }

    /**
     * Get all optional packages.
     */
    public Set<String> getOptionalPackages() {
        return Collections.unmodifiableSet(optionalPackages);
    }
}