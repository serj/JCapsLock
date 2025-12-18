package com.github.serj.jcapslock.capability;

import static capslock.proto.CapabilityOuterClass.Capability;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import java.util.stream.Stream;
import org.objectweb.asm.Type;

/**
 * Static utility for mapping Java methods to capabilities.
 * Loads capability mappings once at startup from the .cm format.
 * Format: method <fully_qualified_method> <CAPABILITY>
 *
 * CAPABILITY_SAFE is special - it marks functions and their callees as safe.
 */
public final class CapabilityMapper {
    public static final String DEFAULT_RESOURCE = "interesting/java-interesting.cm";
    public static final String OPENJDK_SEC_MANAGER_RESOURCE = "interesting/openjdk-sec-manager.cm";
    public static final String SAFE_FUNCTIONS_RESOURCE = "interesting/java-safe.cm";

    private static final Logger LOGGER = Logger.getLogger(CapabilityMapper.class.getName());
    private static final Map<String, Set<Capability>> METHOD_CAPABILITIES;
    private static final Set<String> SAFE_METHODS;
    private static final Set<String> SAFE_CLASSES;

    static {
        METHOD_CAPABILITIES = new ConcurrentHashMap<>();
        SAFE_METHODS = ConcurrentHashMap.newKeySet();
        SAFE_CLASSES = ConcurrentHashMap.newKeySet();
        loadDefaultMappings();
    }

    private CapabilityMapper() {
        // Prevent instantiation
    }

    /**
     * Load default capability mappings from classpath resources.
     * Loads manually crafted mappings, SecurityManager mappings, and safe function mappings.
     */
    private static void loadDefaultMappings() {
        // Load manually crafted mappings (required)
        try {
            loadFromResource(DEFAULT_RESOURCE);
        } catch (IOException e) {
            LOGGER.severe("Failed to load default capability mappings: " + e.getMessage());
        }

        // Load auto-generated SecurityManager-derived mappings
        try {
            loadFromResource(OPENJDK_SEC_MANAGER_RESOURCE);
        } catch (IOException e) {
            LOGGER.fine("OpenJDK SecurityManager mappings not found (optional): " + e.getMessage());
        }

        // Load safe function mappings
        try {
            loadFromResource(SAFE_FUNCTIONS_RESOURCE);
        } catch (IOException e) {
            LOGGER.fine("Safe function mappings not found (optional): " + e.getMessage());
        }
    }

    /**
     * Load additional capability mappings from a file.
     * Can be called to supplement the default mappings.
     */
    public static void loadFromFile(Path file) throws IOException {
        try (Stream<String> lines = Files.lines(file)) {
            processLines(lines);
            LOGGER.info("Loaded capability mappings from " + file);
        }
    }
    
    /**
     * Load capability mappings from a classpath resource.
     */
    public static void loadFromResource(String resourcePath) throws IOException {
        ClassLoader cl = CapabilityMapper.class.getClassLoader();
        InputStream is = (cl != null)
            ? cl.getResourceAsStream(resourcePath)
            : ClassLoader.getSystemResourceAsStream(resourcePath);
        if (is == null) {
            throw new IOException("Resource not found: " + resourcePath);
        }
        
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(is))) {
            processLines(reader.lines());
            LOGGER.info("Loaded capability mappings from resource: " + resourcePath);
        }
    }
    
    /**
     * Process lines from the capability mapping file.
     */
    private static void processLines(Stream<String> lines) {
        lines.map(String::trim)
             .filter(line -> !line.isEmpty() && !line.startsWith("#"))
             .forEach(CapabilityMapper::parseLine);
    }
    
    /**
     * Parse a single line from the capability mapping file.
     * Format: method <fully_qualified_method> <CAPABILITY>
     * CAPABILITY_SAFE is handled specially - adds to SAFE_METHODS/SAFE_CLASSES.
     */
    private static void parseLine(String line) {
        String[] parts = line.split("\\s+");
        if (parts.length != 3 || !parts[0].equals("method")) {
            LOGGER.warning("Invalid line format: " + line);
            return;
        }

        String methodSignature = parts[1];
        String capabilityName = parts[2];

        // Handle manually-crafted CAPABILITY_SAFE specially
        // it goes into SAFE_METHODS/SAFE_CLASSES
        if ("CAPABILITY_SAFE".equals(capabilityName)) {
            if (methodSignature.endsWith(".*")) {
                String className = methodSignature.substring(0, methodSignature.length() - 2);
                SAFE_CLASSES.add(className);
                LOGGER.fine("Added safe class: " + className);
            } else {
                SAFE_METHODS.add(methodSignature);
                LOGGER.fine("Added safe method: " + methodSignature);
            }
            return;
        }

        try {
            Capability capability = Capability.valueOf(capabilityName);
            METHOD_CAPABILITIES.computeIfAbsent(methodSignature, k -> ConcurrentHashMap.newKeySet())
                              .add(capability);
        } catch (IllegalArgumentException e) {
            LOGGER.warning("Unknown capability: " + capabilityName + " in line: " + line);
        }
    }
    
    /**
     * Get capabilities for a method using standard Java notation.
     * 
     * @param className Fully qualified class name (e.g., "java.lang.Runtime")
     * @param methodName Method name (e.g., "exec")
     * @return Immutable set of capabilities, or empty set if not mapped
     */
    public static Set<Capability> getCapabilities(String className, String methodName) {
        String key = className + "." + methodName;
        Set<Capability> caps = METHOD_CAPABILITIES.get(key);
        return caps != null ? Collections.unmodifiableSet(caps) : Collections.emptySet();
    }
    
    /**
     * Get capabilities for a method using internal JVM notation.
     * 
     * @param internalClassName Internal class name (e.g., "java/lang/Runtime")
     * @param methodName Method name (e.g., "exec")
     * @return Immutable set of capabilities, or empty set if not mapped
     */
    public static Set<Capability> getCapabilitiesInternal(String internalClassName, String methodName) {
        // Convert internal name (java/lang/Runtime) to Java name (java.lang.Runtime)
        String className = Type.getObjectType(internalClassName).getClassName();
        return getCapabilities(className, methodName);
    }
    
    
    /**
     * Check if a method has any capability mapping.
     *
     * @param className Fully qualified class name
     * @param methodName Method name
     * @return true if the method has at least one capability
     */
    public static boolean hasCapability(String className, String methodName) {
        return !getCapabilities(className, methodName).isEmpty();
    }

    /**
     * Check if a method is marked as SAFE.
     * Safe methods assumes also safe callees.
     *
     * @param className Fully qualified class name (e.g., "java.lang.String")
     * @param methodName Method name (e.g., "length")
     * @return true if the method is marked as safe
     */
    public static boolean isSafe(String className, String methodName) {
        // Check for exact method match
        String key = className + "." + methodName;
        if (SAFE_METHODS.contains(key)) {
            return true;
        }

        // Check for class-level wildcard
        return SAFE_CLASSES.contains(className);
    }

    /**
     * Check if a method is marked as SAFE using internal JVM notation.
     *
     * @param internalClassName Internal class name (e.g., "java/lang/String")
     * @param methodName Method name (e.g., "length")
     * @return true if the method is marked as safe
     */
    public static boolean isSafeInternal(String internalClassName, String methodName) {
        String className = Type.getObjectType(internalClassName).getClassName();
        return isSafe(className, methodName);
    }
    
    /**
     * Get all loaded method-capability mappings.
     * Returns an immutable view of the mappings.
     * 
     * @return Unmodifiable map of method signatures to capability sets
     */
    public static Map<String, Set<Capability>> getAllMappings() {
        return Collections.unmodifiableMap(
            METHOD_CAPABILITIES.entrySet().stream()
                .collect(HashMap::new,
                    (map, entry) -> map.put(entry.getKey(), Collections.unmodifiableSet(entry.getValue())),
                    HashMap::putAll)
        );
    }
    
    /**
     * Clear all mappings and reload defaults.
     * Useful for testing or reinitialization.
     */
    public static void reset() {
        METHOD_CAPABILITIES.clear();
        SAFE_METHODS.clear();
        SAFE_CLASSES.clear();
        loadDefaultMappings();
    }

    /**
     * Get all safe methods.
     * Returns an immutable view.
     */
    public static Set<String> getSafeMethods() {
        return Collections.unmodifiableSet(new HashSet<>(SAFE_METHODS));
    }

    /**
     * Get all safe classes (classes where all methods are safe).
     * Returns an immutable view.
     */
    public static Set<String> getSafeClasses() {
        return Collections.unmodifiableSet(new HashSet<>(SAFE_CLASSES));
    }
}