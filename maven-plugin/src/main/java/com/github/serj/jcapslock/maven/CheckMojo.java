package com.github.serj.jcapslock.maven;

import capslock.proto.CapabilityOuterClass.CapabilityInfoList;
import com.github.serj.jcapslock.analyzer.UnifiedAnalyzer;
import com.github.serj.jcapslock.snapshot.CapabilityDiffer;
import com.github.serj.jcapslock.snapshot.SnapshotManager;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.ResolutionScope;

/**
 * Maven goal for checking capability changes against baseline snapshot.
 * Fails if capabilities have changed compared to the stored snapshot.
 * Never prompts, never updates the snapshot.
 *
 * <p>Usage:
 * <pre>
 * # Check for changes (fails if different from snapshot)
 * mvn capslock:check
 *
 * # To update the snapshot after reviewing changes:
 * mvn capslock:snapshot
 * </pre>
 */
@Mojo(
    name = "check",
    defaultPhase = LifecyclePhase.NONE,
    requiresDependencyResolution = ResolutionScope.TEST,
    threadSafe = true
)
public class CheckMojo extends AbstractCapslockMojo {

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        getLog().info("Checking capabilities against snapshot...");

        SnapshotManager snapshotManager = new SnapshotManager();

        // Check snapshot exists
        if (!snapshotManager.snapshotExists(project.getBasedir())) {
            throw new MojoFailureException(
                "No snapshot found at .capslock/snapshot.json. " +
                "Run 'mvn capslock:snapshot' first to create a baseline.");
        }

        CapabilityInfoList baseline;
        CapabilityInfoList current;
        try {
            // Run unified analysis
            UnifiedAnalyzer.AnalysisResult result = runAnalysis();
            current = buildSnapshot(result.capabilities());
            baseline = snapshotManager.readSnapshot(project.getBasedir());
        } catch (Exception e) {
            throw new MojoExecutionException("Failed to check capabilities", e);
        }

        // Compare
        CapabilityDiffer differ = new CapabilityDiffer();
        CapabilityDiffer.DiffResult diff = differ.diff(baseline, current);

        if (!diff.hasDifferences()) {
            getLog().info("No capability changes detected. Snapshot is up to date.");
            return;
        }

        // Show diff and fail
        getLog().error("Capability changes detected:");
        getLog().error(differ.formatDiff(diff));
        getLog().error("");
        getLog().error("To accept these changes, run:");
        getLog().error("  mvn capslock:snapshot");

        throw new MojoFailureException(
            "Capabilities have changed compared to snapshot. " +
            "Review the changes above and run 'mvn capslock:snapshot' to update.");
    }
}