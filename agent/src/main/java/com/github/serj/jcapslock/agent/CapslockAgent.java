package com.github.serj.jcapslock.agent;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.objectweb.asm.Type;

import java.io.File;
import java.lang.instrument.Instrumentation;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarFile;

/**
 * Java agent entry point for runtime capability monitoring.
 *
 * Usage:
 *   java -javaagent:jcapslock-agent.jar -jar myapp.jar                    # log only
 *   java -javaagent:jcapslock-agent.jar=.capslock/policy.yaml -jar myapp.jar  # enforce policy
 */
public class CapslockAgent {

    private static Instrumentation instrumentation;

    public static void premain(String args, Instrumentation inst) {
        initialize(args, inst);
    }

    public static void agentmain(String args, Instrumentation inst) {
        initialize(args, inst);
    }

    private static void initialize(String args, Instrumentation inst) {
        instrumentation = inst;
        Log.info("Runtime capability monitoring enabled");

        // Load policy if provided
        if (args != null && !args.isEmpty()) {
            loadPolicy(args);
        }

        // Add agent JAR to bootstrap classpath so logger is visible from JDK classes
        try {
            String agentJarPath = CapslockAgent.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI().getPath();
            inst.appendToBootstrapClassLoaderSearch(new JarFile(new File(agentJarPath)));
        } catch (Exception e) {
            Log.warn("Could not add to bootstrap classpath: " + e.getMessage());
        }

        inst.addTransformer(new CapabilityTransformer(), true);

        // Retransform already-loaded JDK classes from capability mappings
        for (String internalClassName : CapabilityTransformer.getInstrumentedClassNames()) {
            String javaClassName = Type.getObjectType(internalClassName).getClassName();
            try {
                Class<?> clazz = Class.forName(javaClassName);
                if (inst.isModifiableClass(clazz)) {
                    inst.retransformClasses(clazz);
                }
            } catch (ClassNotFoundException e) {
                // Class not yet loaded, transformer will catch it later
            } catch (Exception e) {
                Log.warn("Could not retransform " + javaClassName + ": " + e.getMessage());
            }
        }
    }

    public static Instrumentation getInstrumentation() {
        return instrumentation;
    }

    /**
     * All enforceable capabilities (excludes UNSPECIFIED, SAFE, UNANALYZED).
     */
    private static final Set<String> ALL_CAPABILITIES = new HashSet<>(Arrays.asList(
            "CAPABILITY_FILES",
            "CAPABILITY_NETWORK",
            "CAPABILITY_RUNTIME",
            "CAPABILITY_READ_SYSTEM_STATE",
            "CAPABILITY_MODIFY_SYSTEM_STATE",
            "CAPABILITY_OPERATING_SYSTEM",
            "CAPABILITY_SYSTEM_CALLS",
            "CAPABILITY_ARBITRARY_EXECUTION",
            "CAPABILITY_CGO",
            "CAPABILITY_UNSAFE_POINTER",
            "CAPABILITY_REFLECT",
            "CAPABILITY_EXEC"
    ));

    private static void loadPolicy(String policyPath) {
        File policyFile = new File(policyPath);
        if (!policyFile.exists()) {
            Log.error("Policy file not found: " + policyPath);
            return;
        }

        Log.info("Loading policy from: " + policyPath);

        try {
            ObjectMapper mapper = new ObjectMapper(new YAMLFactory());
            PolicyFile policy = mapper.readValue(policyFile, PolicyFile.class);

            // Check if any policy uses DEFAULT - if so, load snapshot
            Map<String, Set<String>> snapshotCapabilities = null;
            boolean hasDefault = policy.policies != null && policy.policies.stream()
                    .anyMatch(e -> e.blocked != null && e.blocked.contains("DEFAULT"));

            if (hasDefault) {
                snapshotCapabilities = loadSnapshotCapabilities(policyFile.getParentFile());
            }

            Map<String, Set<String>> capabilityToPackages = new HashMap<>();
            if (policy.policies != null) {
                for (PolicyEntry entry : policy.policies) {
                    if (entry.blocked != null) {
                        List<String> effectiveBlocked = entry.blocked;

                        // Expand DEFAULT to all capabilities not in snapshot for this package
                        if (entry.blocked.contains("DEFAULT")) {
                            Set<String> allowedFromSnapshot = snapshotCapabilities != null
                                    ? snapshotCapabilities.getOrDefault(entry.pkg, Set.of())
                                    : Set.of();

                            Set<String> toBlock = new HashSet<>(ALL_CAPABILITIES);
                            toBlock.removeAll(allowedFromSnapshot);
                            effectiveBlocked = List.copyOf(toBlock);

                            Log.info("DEFAULT expansion for " + entry.pkg +
                                    ": allowed from snapshot=" + allowedFromSnapshot +
                                    ", blocking=" + toBlock);
                        }

                        for (String capability : effectiveBlocked) {
                            if (!"DEFAULT".equals(capability)) {
                                capabilityToPackages
                                        .computeIfAbsent(capability, k -> new HashSet<>())
                                        .add(entry.pkg);
                            }
                        }
                    }
                }
            }

            for (Map.Entry<String, Set<String>> entry : capabilityToPackages.entrySet()) {
                String propName = "capslock.block." + entry.getKey();
                String propValue = String.join(",", entry.getValue());
                System.setProperty(propName, propValue);
                Log.info("Policy: " + entry.getKey() + " blocked for: " + propValue);
            }
        } catch (Exception e) {
            Log.error("Failed to load policy: " + e.getMessage());
        }
    }

    /**
     * Loads capabilities from snapshot.json in the given directory.
     * Returns a map from package name to set of capabilities.
     */
    private static Map<String, Set<String>> loadSnapshotCapabilities(File directory) {
        File snapshotFile = new File(directory, "snapshot.json");
        if (!snapshotFile.exists()) {
            Log.warn("Snapshot file not found: " + snapshotFile + " (DEFAULT blocking may not work correctly)");
            return Map.of();
        }

        try {
            ObjectMapper mapper = new ObjectMapper();
            JsonNode root = mapper.readTree(snapshotFile);
            JsonNode capabilityInfoList = root.get("capability_info");

            Map<String, Set<String>> result = new HashMap<>();
            if (capabilityInfoList != null && capabilityInfoList.isArray()) {
                for (JsonNode info : capabilityInfoList) {
                    String packageName = info.has("package_name") ? info.get("package_name").asText() : null;
                    String capability = info.has("capability") ? info.get("capability").asText() : null;

                    if (packageName != null && capability != null) {
                        result.computeIfAbsent(packageName, k -> new HashSet<>()).add(capability);
                    }
                }
            }

            Log.info("Loaded snapshot with " + result.size() + " packages");
            return result;
        } catch (Exception e) {
            Log.error("Failed to load snapshot: " + e.getMessage());
            return Map.of();
        }
    }

    public static class PolicyFile {
        public List<PolicyEntry> policies;
    }

    public static class PolicyEntry {
        @JsonProperty("package")
        public String pkg;
        public List<String> blocked;
    }
}
