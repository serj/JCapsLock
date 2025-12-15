package com.github.serj.jcapslock.agent;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.objectweb.asm.Type;

import java.io.File;
import java.lang.instrument.Instrumentation;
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

            Map<String, Set<String>> capabilityToPackages = new HashMap<>();
            if (policy.policies != null) {
                for (PolicyEntry entry : policy.policies) {
                    if (entry.blocked != null) {
                        for (String capability : entry.blocked) {
                            capabilityToPackages
                                    .computeIfAbsent(capability, k -> new HashSet<>())
                                    .add(entry.pkg);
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

    public static class PolicyFile {
        public List<PolicyEntry> policies;
    }

    public static class PolicyEntry {
        @JsonProperty("package")
        public String pkg;
        public List<String> blocked;
    }
}
