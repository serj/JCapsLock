package com.github.serj.jcapslock.analyzer;

/**
 * Granularity levels for capability analysis output.
 * Matches Go CapsLock's granularity options.
 */
public enum Granularity {

    /**
     * One CapabilityInfo per (capability, root_package_function) pair.
     * Most detailed output - shows every function that leads to a capability.
     */
    FUNCTION,

    /**
     * One CapabilityInfo per (capability, root_package) pair.
     * Deduplicates multiple functions in the same package.
     */
    PACKAGE,

    /**
     * One CapabilityInfo per (capability, intermediate_package) pair.
     * Shows all packages in the path from root to capability.
     */
    INTERMEDIATE;

    /**
     * Parse granularity from string (case-insensitive).
     * @param value String representation
     * @return Granularity enum value, defaults to FUNCTION if unknown
     */
    public static Granularity fromString(String value) {
        if (value == null || value.isEmpty()) {
            return FUNCTION;
        }
        try {
            return valueOf(value.toUpperCase());
        } catch (IllegalArgumentException e) {
            return FUNCTION;
        }
    }
}
