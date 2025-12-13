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
     * Check if capability is allowed for the current call stack.
     * Throws SecurityException if blocked.
     */
    public static void check(String capability) {
        String blocked = System.getProperty(PROP_PREFIX + capability);
        String[] blockedPackages = (blocked != null) ? blocked.split(",") : null;

        List<StackTraceElement> appFrames = collectAppFrames();
        if (appFrames.isEmpty()) {
            return;
        }

        // Record to call graph if enabled
        if (RuntimeCallGraph.isRecording()) {
            RuntimeCallGraph.recordPath(capability, appFrames);
        }

        logFrames(capability, appFrames);

        if (blockedPackages != null) {
            String violator = findViolator(appFrames, blockedPackages);
            if (violator != null) {
                throw new SecurityException("[CAPSLOCK] " + capability + " blocked for " + violator);
            }
        }
    }

    private static List<StackTraceElement> collectAppFrames() {
        StackTraceElement[] stack = Thread.currentThread().getStackTrace();
        List<StackTraceElement> appFrames = new ArrayList<>();
        for (int i = 2; i < stack.length; i++) {
            if (!JavaUtils.isJdkPackage(stack[i].getClassName())) {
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
                if (className.startsWith(pkg)) {
                    return className;
                }
            }
        }
        return null;
    }
}