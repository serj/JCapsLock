package com.github.serj.jcapslock.agent;

import org.objectweb.asm.Type;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.lang.instrument.Instrumentation;
import java.util.HashMap;
import java.util.HashSet;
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

    public static void premain(String args, Instrumentation inst) {
        System.err.println(PolicyChecker.LOG_PREFIX + "Runtime capability monitoring enabled");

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
            System.err.println(PolicyChecker.LOG_PREFIX + "Warning: Could not add to bootstrap classpath: " + e.getMessage());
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
                System.err.println(PolicyChecker.LOG_PREFIX + "Warning: Could not retransform " + javaClassName + ": " + e.getMessage());
            }
        }
    }

    /**
     * Load policy from YAML file and set system properties.
     * Format: capslock.block.CAPABILITY_NAME=pkg1,pkg2,...
     */
    private static void loadPolicy(String policyPath) {
        File policyFile = new File(policyPath);
        if (!policyFile.exists()) {
            System.err.println(PolicyChecker.LOG_PREFIX + "Policy file not found: " + policyPath);
            return;
        }

        System.err.println(PolicyChecker.LOG_PREFIX + "Loading policy from: " + policyPath);

        // Simple YAML parsing (no external deps)
        Map<String, Set<String>> capabilityToPackages = new HashMap<>();

        try (BufferedReader reader = new BufferedReader(new FileReader(policyFile))) {
            String line;
            String currentPackage = null;
            boolean inBlocked = false;

            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();

                // Handle "- package:" or "package:"
                if (trimmed.contains("package:")) {
                    int idx = trimmed.indexOf("package:");
                    currentPackage = trimmed.substring(idx + 8).trim().replace("\"", "").replace("'", "");
                    inBlocked = false;
                } else if (trimmed.equals("blocked:")) {
                    inBlocked = true;
                } else if (inBlocked && trimmed.startsWith("- ")) {
                    String capability = trimmed.substring(2).trim();
                    if (currentPackage != null) {
                        capabilityToPackages
                                .computeIfAbsent(capability, k -> new HashSet<>())
                                .add(currentPackage);
                    }
                }
            }
        } catch (Exception e) {
            System.err.println(PolicyChecker.LOG_PREFIX + "Failed to load policy: " + e.getMessage());
            return;
        }

        // Set system properties for each capability
        for (Map.Entry<String, Set<String>> entry : capabilityToPackages.entrySet()) {
            String propName = "capslock.block." + entry.getKey();
            String propValue = String.join(",", entry.getValue());
            System.setProperty(propName, propValue);
            System.err.println(PolicyChecker.LOG_PREFIX + "Policy: " + entry.getKey() + " blocked for: " + propValue);
        }
    }
}
