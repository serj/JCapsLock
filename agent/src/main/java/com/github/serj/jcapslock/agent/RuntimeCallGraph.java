package com.github.serj.jcapslock.agent;

import capslock.proto.CapabilityOuterClass.Capability;
import capslock.proto.GraphOuterClass.Graph;
import com.github.serj.jcapslock.analyzer.GraphProtoBuilder;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runtime call graph captured during test execution or runtime.
 * Thin wrapper around GraphProtoBuilder with recording state and package filtering.
 */
public class RuntimeCallGraph {

    // Must use primitive boolean - AtomicBoolean's <clinit> triggers capability checks
    // which causes a class loading cycle when RuntimeCallGraph itself is being loaded.
    private static volatile boolean recording = false;

    private static final GraphProtoBuilder BUILDER = new GraphProtoBuilder();
    private static final Map<String, Integer> METHOD_INDEX = new ConcurrentHashMap<>();

    private static volatile Set<String> includePatterns = Set.of();
    private static volatile Set<String> excludePatterns = Set.of();

    public static void startRecording() {
        recording = true;
    }

    public static void stopRecording() {
        recording = false;
    }

    public static void clear() {
        BUILDER.clear();
        METHOD_INDEX.clear();
    }

    public static boolean isRecording() {
        return recording;
    }

    public static void configure(String include, String exclude) {
        includePatterns = parsePatterns(include);
        excludePatterns = parsePatterns(exclude);
    }

    private static Set<String> parsePatterns(String patterns) {
        if (patterns == null || patterns.isBlank()) {
            return Set.of();
        }
        return Set.of(patterns.split(","));
    }

    /**
     * Record a call path from a capability invocation.
     * Called from PolicyChecker when a capability method is invoked.
     */
    static void recordPath(String capability, List<StackTraceElement> appFrames) {
        if (appFrames.isEmpty()) {
            return;
        }

        Capability cap;
        try {
            cap = Capability.valueOf(capability);
        } catch (IllegalArgumentException e) {
            return;
        }

        // Record edges between adjacent frames
        for (int i = 0; i < appFrames.size() - 1; i++) {
            StackTraceElement caller = appFrames.get(i);
            StackTraceElement callee = appFrames.get(i + 1);

            if (shouldInclude(caller) && shouldInclude(callee)) {
                int callerId = getOrCreateMethod(caller);
                int calleeId = getOrCreateMethod(callee);
                BUILDER.addCall(callerId, calleeId);
            }
        }

        // Record capability on innermost frame
        StackTraceElement capFrame = appFrames.get(appFrames.size() - 1);
        if (shouldInclude(capFrame)) {
            int funcId = getOrCreateMethod(capFrame);
            BUILDER.addCapability(funcId, cap);
        }
    }

    private static int getOrCreateMethod(StackTraceElement frame) {
        String key = frame.getClassName() + "." + frame.getMethodName();
        return METHOD_INDEX.computeIfAbsent(key, k -> {
            String internalName = frame.getClassName().replace('.', '/');
            return BUILDER.addFunction(internalName, frame.getMethodName());
        });
    }

    private static boolean shouldInclude(StackTraceElement frame) {
        String className = frame.getClassName();
        int lastDot = className.lastIndexOf('.');
        String pkg = lastDot > 0 ? className.substring(0, lastDot) : "";

        for (String pattern : excludePatterns) {
            if (pkg.startsWith(pattern.trim())) {
                return false;
            }
        }

        if (!includePatterns.isEmpty()) {
            for (String pattern : includePatterns) {
                if (pkg.startsWith(pattern.trim())) {
                    return true;
                }
            }
            return false;
        }
        return true;
    }

    /**
     * Build and return the current graph.
     */
    public static Graph toProto() {
        return BUILDER.build();
    }

    /**
     * Get the underlying builder for advanced usage.
     */
    public static GraphProtoBuilder getBuilder() {
        return BUILDER;
    }
}