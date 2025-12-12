package com.github.serj.jcapslock.maven;

import capslock.proto.CapabilityOuterClass.CapabilityInfoList;
import com.github.serj.jcapslock.analyzer.UnifiedAnalyzer;
import com.github.serj.jcapslock.snapshot.SnapshotManager;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.ResolutionScope;

import java.io.File;

/**
 * Maven goal for creating or updating capability snapshot.
 * Creates .capslock/snapshot.json with current project capabilities.
 * This goal always overwrites the snapshot without prompting.
 *
 * <p>Usage:
 * <pre>
 * # Create/update snapshot (force overwrite)
 * mvn capslock:snapshot
 *
 * # Check for changes against snapshot (with prompting)
 * mvn capslock:check
 * </pre>
 */
@Mojo(
    name = "snapshot",
    defaultPhase = LifecyclePhase.NONE,
    requiresDependencyResolution = ResolutionScope.TEST,
    threadSafe = true
)
public class SnapshotMojo extends AbstractCapslockMojo {

    @Override
    public void execute() throws MojoExecutionException {
        try {
            getLog().info("Creating capability snapshot...");

            // Run unified analysis
            UnifiedAnalyzer.AnalysisResult result = runAnalysis();

            // Build CapabilityInfoList from analysis result (using shared method)
            CapabilityInfoList snapshot = buildSnapshot(result.capabilities());

            // Write snapshot (always overwrite, no prompting)
            SnapshotManager snapshotManager = new SnapshotManager();
            snapshotManager.writeSnapshot(project.getBasedir(), snapshot);

            // Log summary
            File snapshotFile = snapshotManager.getSnapshotFile(project.getBasedir());
            getLog().info("Snapshot created: " + snapshotFile.getAbsolutePath());
            getLog().info("Total capabilities: " + snapshot.getCapabilityInfoCount());
            getLog().info(getCapabilitySummary(result.capabilities()));

        } catch (Exception e) {
            throw new MojoExecutionException("Failed to create snapshot", e);
        }
    }
}