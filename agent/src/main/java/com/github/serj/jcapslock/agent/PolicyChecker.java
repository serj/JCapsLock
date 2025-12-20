package com.github.serj.jcapslock.agent;

import com.github.serj.jcapslock.util.JavaUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Policy checker called from instrumented JDK methods.
 * Must be on bootstrap classpath.
 */
public class PolicyChecker {

    public static final String PROP_PREFIX = "capslock.block.";

    /**
     * Reentrancy guard to prevent infinite recursion when instrumented methods
     * (like System.getProperty, Thread.getStackTrace) are called from within check().
     */
    private static final ThreadLocal<Boolean> IN_CHECK = new ThreadLocal<>() {
        @Override
        protected Boolean initialValue() {
            return Boolean.FALSE;
        }
    };

    /**
     * Check if capability is allowed for the current call stack.
     * Throws SecurityException if blocked.
     */
    public static void check(String capability) {
        // Reentrancy guard: if we're already in a check, skip to prevent infinite recursion
        if (IN_CHECK.get()) {
            return;
        }
        IN_CHECK.set(true);
        try {
            doCheck(capability);
        } finally {
            IN_CHECK.set(false);
        }
    }

    private static void doCheck(String capability) {
        String blocked = System.getProperty(PROP_PREFIX + capability);
        String[] blockedPackages = (blocked != null)
            ? java.util.Arrays.stream(blocked.split(",")).map(String::trim).toArray(String[]::new)
            : null;

        List<StackTraceElement> appFrames = collectAppFrames();
        if (appFrames.isEmpty()) {
            return;
        }

        // Record to call graph if enabled
        if (RuntimeCallGraph.isRecording()) {
            RuntimeCallGraph.recordPath(capability, appFrames);
        }

        if (blockedPackages != null) {
            String violator = findViolator(appFrames, blockedPackages);
            if (violator != null) {
                logFrames(capability, appFrames);
                throw new SecurityException("[CAPSLOCK] " + capability + " blocked for " + violator);
            }
        }
    }

    /** Prefix for excluding all agent package classes from capability checks */
    private static final String AGENT_PACKAGE_PREFIX = PolicyChecker.class.getPackageName() + ".";

    private static List<StackTraceElement> collectAppFrames() {
        StackTraceElement[] stack = Thread.currentThread().getStackTrace();
        List<StackTraceElement> appFrames = new ArrayList<>();
        for (int i = 2; i < stack.length; i++) {
            String className = stack[i].getClassName();
            // Filter out JDK packages and agent classes (to avoid self-reference and recursion)
            if (!JavaUtils.isJdkPackage(className) && !className.startsWith(AGENT_PACKAGE_PREFIX)) {
                appFrames.add(stack[i]);
            }
        }
        return appFrames;
    }

    private static void logFrames(String capability, List<StackTraceElement> frames) {
        StringBuilder sb = new StringBuilder();
        sb.append(capability).append(":");
        for (StackTraceElement frame : frames) {
            sb.append("\n  ").append(frame.getClassName()).append(".").append(frame.getMethodName()).append("()");
        }
        Log.info(sb.toString());
    }

    private static String findViolator(List<StackTraceElement> frames, String[] blockedPackages) {
        for (StackTraceElement frame : frames) {
            String className = frame.getClassName();
            for (String pkg : blockedPackages) {
                if (className.equals(pkg) || className.startsWith(pkg + ".")) {
                    return className;
                }
            }
        }
        return null;
    }
}