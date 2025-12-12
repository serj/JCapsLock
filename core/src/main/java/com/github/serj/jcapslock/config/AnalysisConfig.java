package com.github.serj.jcapslock.config;

import com.github.serj.jcapslock.analyzer.Granularity;

/**
 * Centralized configuration for capability analysis.
 * Replaces passing multiple boolean flags through method chains.
 */
public record AnalysisConfig(
    // Entry point configuration
    EntryPointMode entryPointMode,
    boolean includeInitializers,

    // Output configuration
    Granularity granularity,
    String outputFormat,
    boolean verbose,
    boolean includeSafe,
    boolean showTree,

    // Dependency scope
    boolean includeOptional,
    boolean includeTest,

    // Call graph algorithm
    boolean useRTA  // If true, use RTA instead of CHA (may miss some JDK virtual calls)
) {

    /**
     * Entry point mode for analysis.
     */
    public enum EntryPointMode {
        /**
         * Default: Only project package public functions are entry points.
         * Finds capabilities reachable from YOUR code.
         */
        PROJECT_ONLY,

        /**
         * All public functions including libraries are entry points.
         * For benchmarking and complete analysis.
         */
        ALL_PUBLIC
    }

    /**
     * Create a default configuration.
     */
    public static AnalysisConfig defaults() {
        return new AnalysisConfig(
            EntryPointMode.PROJECT_ONLY,
            true,   // includeInitializers
            Granularity.FUNCTION,
            "text",
            false,  // verbose
            false,  // includeSafe
            true,   // showTree
            true,   // includeOptional
            false,  // includeTest
            false   // useRTA (default: use CHA)
        );
    }

    /**
     * Builder for creating customized configurations.
     */
    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private EntryPointMode entryPointMode = EntryPointMode.PROJECT_ONLY;
        private boolean includeInitializers = true;
        private Granularity granularity = Granularity.FUNCTION;
        private String outputFormat = "text";
        private boolean verbose = false;
        private boolean includeSafe = false;
        private boolean showTree = true;
        private boolean includeOptional = true;
        private boolean includeTest = false;
        private boolean useRTA = false;

        public Builder entryPointMode(EntryPointMode mode) {
            this.entryPointMode = mode;
            return this;
        }

        public Builder includeInitializers(boolean include) {
            this.includeInitializers = include;
            return this;
        }

        public Builder granularity(Granularity g) {
            this.granularity = g;
            return this;
        }

        public Builder outputFormat(String format) {
            this.outputFormat = format;
            return this;
        }

        public Builder verbose(boolean v) {
            this.verbose = v;
            return this;
        }

        public Builder includeSafe(boolean include) {
            this.includeSafe = include;
            return this;
        }

        public Builder showTree(boolean show) {
            this.showTree = show;
            return this;
        }

        public Builder includeOptional(boolean include) {
            this.includeOptional = include;
            return this;
        }

        public Builder includeTest(boolean include) {
            this.includeTest = include;
            return this;
        }

        public Builder useRTA(boolean use) {
            this.useRTA = use;
            return this;
        }

        public AnalysisConfig build() {
            return new AnalysisConfig(
                entryPointMode,
                includeInitializers,
                granularity,
                outputFormat,
                verbose,
                includeSafe,
                showTree,
                includeOptional,
                includeTest,
                useRTA
            );
        }
    }
}
