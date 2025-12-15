package com.github.serj.jcapslock.analyzer;

import sootup.callgraph.CallGraph;
import sootup.callgraph.ClassHierarchyAnalysisAlgorithm;
import sootup.callgraph.RapidTypeAnalysisAlgorithm;

import sootup.core.inputlocation.AnalysisInputLocation;
import sootup.core.model.SootMethod;
import sootup.core.model.SourceType;
import sootup.core.signatures.MethodSignature;
import sootup.java.bytecode.frontend.inputlocation.PathBasedAnalysisInputLocation;
import sootup.java.bytecode.frontend.inputlocation.JavaClassPathAnalysisInputLocation;
import sootup.java.bytecode.frontend.inputlocation.JrtFileSystemAnalysisInputLocation;
import sootup.java.core.JavaSootClass;
import sootup.java.core.views.JavaView;

import com.github.serj.jcapslock.capability.CapabilityMapper;
import capslock.proto.GraphOuterClass.Graph;
import capslock.proto.CapabilityOuterClass.Capability;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * Builds call graphs using SootUp 2.0.
 * <p>
 * This is the main entry point for Maven plugin call graph construction.
 * Uses CHA (Class Hierarchy Analysis) by default for sound call graph construction.
 * RTA (Rapid Type Analysis) can be enabled via configuration but may miss some
 * virtual calls on JDK factory methods (e.g., Runtime.getRuntime().exec()).
 * </p>
 * See QILIN_PROGRESS.md for future Qilin (pointer analysis) integration plans.
 */
public class CallGraphBuilder {
    private static final Logger LOGGER = Logger.getLogger(CallGraphBuilder.class.getName());

    /**
     * Add JRT filesystem for JDK runtime classes.
     */
    private static void addJrtFilesystem(List<AnalysisInputLocation> inputLocations) {
        try {
            JrtFileSystemAnalysisInputLocation jrtLocation = new JrtFileSystemAnalysisInputLocation();
            inputLocations.add(jrtLocation);
            LOGGER.info("Added JRT filesystem for JDK runtime classes");
        } catch (Exception e) {
            LOGGER.warning("Could not add JRT filesystem (Java 9+ required): " + e.getMessage());
        }
    }

    /**
     * Format a SootUp method signature to match our expected format.
     * Converts from SootUp format to Java-style format.
     * Example: "<com.example.Class: void method(java.lang.String)>" -> "com.example.Class.method"
     */
    private static String formatMethodSignature(MethodSignature sig) {
        String fullSig = sig.toString();

        if (fullSig.startsWith("<") && fullSig.endsWith(">")) {
            fullSig = fullSig.substring(1, fullSig.length() - 1);
        }

        String[] parts = fullSig.split(":");
        if (parts.length != 2) {
            return fullSig;
        }

        String className = parts[0].trim();
        String methodPart = parts[1].trim();

        int parenIndex = methodPart.indexOf('(');
        if (parenIndex == -1) {
            return className + "." + methodPart;
        }

        String beforeParen = methodPart.substring(0, parenIndex).trim();
        int lastSpace = beforeParen.lastIndexOf(' ');
        String methodName = lastSpace >= 0 ? beforeParen.substring(lastSpace + 1) : beforeParen;

        return className + "." + methodName;
    }

    /**
     * Build unified Graph proto from project classes and all dependencies.
     * This is the main entry point for the Maven plugin.
     * <p>
     * Uses CHA (Class Hierarchy Analysis) by default for call graph construction.
     * RTA can be enabled via useRTA parameter but may miss some virtual calls on JDK types.
     * </p>
     *
     * @param projectClassesPath Path to compiled project classes (e.g., target/classes)
     * @param dependencyJars All dependency JARs
     * @param projectPackages Packages to mark as root (entry points)
     * @param includeInitializers Whether to include &lt;clinit&gt; and &lt;init&gt; as entry points
     * @param allPublicEntryPoints If true, use all public functions as entry points; otherwise only project functions
     * @return Graph proto with all functions, calls, and capabilities
     */
    public static Graph buildUnifiedGraphProto(
            Path projectClassesPath,
            List<Path> dependencyJars,
            Set<String> projectPackages,
            boolean includeInitializers,
            boolean allPublicEntryPoints) {
        return buildUnifiedGraphProto(projectClassesPath, dependencyJars, projectPackages,
                                      includeInitializers, allPublicEntryPoints, false);
    }

    /**
     * Build unified Graph proto from project classes and all dependencies.
     * This is the main entry point for the Maven plugin.
     * <p>
     * Uses CHA (Class Hierarchy Analysis) by default for call graph construction.
     * RTA can be enabled via useRTA parameter but may miss some virtual calls on JDK types.
     * </p>
     *
     * @param projectClassesPath Path to compiled project classes (e.g., target/classes)
     * @param dependencyJars All dependency JARs
     * @param projectPackages Packages to mark as root (entry points)
     * @param includeInitializers Whether to include &lt;clinit&gt; and &lt;init&gt; as entry points
     * @param allPublicEntryPoints If true, use all public functions as entry points; otherwise only project functions
     * @param useRTA If true, use RTA instead of CHA (may miss some JDK virtual calls)
     * @return Graph proto with all functions, calls, and capabilities
     */
    public static Graph buildUnifiedGraphProto(
            Path projectClassesPath,
            List<Path> dependencyJars,
            Set<String> projectPackages,
            boolean includeInitializers,
            boolean allPublicEntryPoints,
            boolean useRTA) {

        LOGGER.info("Building unified Graph proto");
        LOGGER.info("Project classes: " + projectClassesPath);
        LOGGER.info("Dependency JARs: " + (dependencyJars != null ? dependencyJars.size() : 0));
        LOGGER.info("Project packages: " + projectPackages);
        LOGGER.info("Include initializers: " + includeInitializers);
        LOGGER.info("All public entry points: " + allPublicEntryPoints);

        try {
            // Create input locations for application code (project + dependencies)
            List<AnalysisInputLocation> appLocations = new ArrayList<>();

            // Add project classes (as Application source type)
            if (projectClassesPath != null && Files.exists(projectClassesPath)) {
                appLocations.add(PathBasedAnalysisInputLocation.create(
                    projectClassesPath, SourceType.Application));
                LOGGER.info("Added project classes: " + projectClassesPath);
            }

            // Add all dependency JARs
            if (dependencyJars != null) {
                for (Path jar : dependencyJars) {
                    if (Files.exists(jar) && jar.toString().endsWith(".jar")) {
                        try {
                            appLocations.add(new JavaClassPathAnalysisInputLocation(jar.toString()));
                        } catch (Exception e) {
                            LOGGER.warning("Failed to add JAR: " + jar.getFileName() + " - " + e.getMessage());
                        }
                    }
                }
                LOGGER.info("Added " + dependencyJars.size() + " dependency JARs");
            }

            // Create full input locations (app + JDK for resolution)
            List<AnalysisInputLocation> allLocations = new ArrayList<>(appLocations);
            addJrtFilesystem(allLocations);

            // Create view with all input locations
            JavaView view = new JavaView(allLocations);

            // Get ONLY application classes (not JDK) for entry point discovery
            JavaView appView = new JavaView(appLocations);
            Set<JavaSootClass> appClasses = appView.getClasses().collect(Collectors.toSet());

            if (appClasses.isEmpty()) {
                LOGGER.warning("No application classes found");
                return Graph.newBuilder().setLanguage("java").build();
            }

            LOGGER.info("Found " + appClasses.size() + " application classes (excluding JDK)");

            // Create SootGraphBuilder for SootUp-aware graph construction
            SootGraphBuilder sootBuilder = new SootGraphBuilder();
            GraphProtoBuilder graphBuilder = sootBuilder.getBuilder();
            Map<MethodSignature, Integer> methodToFunctionId = new HashMap<>();

            // Create implicit capability detector
            ImplicitCapabilityDetector implicitDetector = new ImplicitCapabilityDetector();

            // STEP 1: Determine entry points from application classes (not JDK)
            Set<MethodSignature> entryPoints = new HashSet<>();
            Map<MethodSignature, SootMethod> methodLookup = new HashMap<>();

            for (JavaSootClass clazz : appClasses) {
                String className = clazz.getType().getFullyQualifiedName();
                String pkgName = className.contains(".") ?
                    className.substring(0, className.lastIndexOf('.')) : "";

                boolean isProjectPackage = projectPackages.contains(pkgName);

                for (SootMethod method : clazz.getMethods()) {
                    if (!method.isAbstract()) {
                        methodLookup.put(method.getSignature(), method);

                        if (isProjectPackage || allPublicEntryPoints) {
                            String methodName = method.getName();
                            if (includeInitializers ||
                                (!"<clinit>".equals(methodName) && !"<init>".equals(methodName))) {
                                entryPoints.add(method.getSignature());
                            }
                        }
                    }
                }
            }

            LOGGER.info("Using " + entryPoints.size() + " entry points for call graph");

            // STEP 2: Build call graph using CHA (default) or RTA (if configured)
            CallGraph callGraph;
            try {
                if (useRTA) {
                    LOGGER.info("Building call graph using RTA (Rapid Type Analysis)");
                    RapidTypeAnalysisAlgorithm rta = new RapidTypeAnalysisAlgorithm(view);
                    callGraph = rta.initialize(new ArrayList<>(entryPoints));
                    LOGGER.info("Built call graph with RTA: " + callGraph.getMethodSignatures().size() + " methods");
                } else {
                    LOGGER.info("Building call graph using CHA (Class Hierarchy Analysis)");
                    ClassHierarchyAnalysisAlgorithm cha = new ClassHierarchyAnalysisAlgorithm(view);
                    callGraph = cha.initialize(new ArrayList<>(entryPoints));
                    LOGGER.info("Built call graph with CHA: " + callGraph.getMethodSignatures().size() + " methods");
                }
            } catch (Exception e) {
                LOGGER.severe("Call graph construction failed: " + e.getMessage());
                return Graph.newBuilder().setLanguage("java").build();
            }

            // STEP 3: Index methods from call graph
            for (MethodSignature sig : callGraph.getMethodSignatures()) {
                SootMethod method = methodLookup.get(sig);
                String className = sig.getDeclClassType().getFullyQualifiedName();
                String pkgName = className.contains(".") ? className.substring(0, className.lastIndexOf('.')) : "";
                boolean isRoot = projectPackages.contains(pkgName);

                int functionId;
                if (method != null) {
                    functionId = isRoot ? sootBuilder.addRootFunction(method) : sootBuilder.addFunction(method);
                    Set<Capability> implicitCaps = implicitDetector.detectImplicitCapabilities(method);
                    for (Capability cap : implicitCaps) {
                        graphBuilder.addCapability(functionId, cap, true);
                    }
                } else {
                    String internalClassName = className.replace('.', '/');
                    functionId = isRoot ? graphBuilder.addRootFunction(internalClassName, sig.getName())
                                       : graphBuilder.addFunction(internalClassName, sig.getName());
                }
                methodToFunctionId.put(sig, functionId);
            }

            LOGGER.info("Indexed " + methodToFunctionId.size() + " reachable methods");

            // STEP 4: Add call edges
            int edgeCount = 0;
            for (MethodSignature callerSig : callGraph.getMethodSignatures()) {
                Integer callerId = methodToFunctionId.get(callerSig);
                if (callerId != null) {
                    Set<MethodSignature> callees = callGraph.callTargetsFrom(callerSig);
                    for (MethodSignature calleeSig : callees) {
                        Integer calleeId = methodToFunctionId.get(calleeSig);
                        if (calleeId != null) {
                            graphBuilder.addCall(callerId, calleeId);
                            edgeCount++;
                        }
                    }
                }
            }

            LOGGER.info("Added " + edgeCount + " call edges");

            // STEP 5: Add explicit capabilities from CapabilityMapper
            int capCount = 0;
            for (Map.Entry<MethodSignature, Integer> entry : methodToFunctionId.entrySet()) {
                String methodFullName = formatMethodSignature(entry.getKey());
                int lastDot = methodFullName.lastIndexOf('.');
                if (lastDot > 0) {
                    String className = methodFullName.substring(0, lastDot);
                    String method = methodFullName.substring(lastDot + 1);

                    Set<Capability> capabilities = CapabilityMapper.getCapabilities(className, method);
                    for (Capability cap : capabilities) {
                        graphBuilder.addCapability(entry.getValue(), cap, false);
                        capCount++;
                    }

                    if (CapabilityMapper.isSafe(className, method)) {
                        graphBuilder.addCapability(entry.getValue(), Capability.CAPABILITY_SAFE, false);
                    }
                }
            }

            LOGGER.info("Added " + capCount + " explicit capabilities");

            return graphBuilder.build();

        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "Failed to build unified Graph proto", e);
            return Graph.newBuilder().setLanguage("java").build();
        }
    }
}