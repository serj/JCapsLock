package com.github.serj.jcapslock.snapshot;

import capslock.proto.CapabilityOuterClass.CapabilityInfoList;
import com.google.protobuf.util.JsonFormat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * Manages reading and writing capability snapshots.
 * Snapshots are stored as JSON files serialized from CapabilityInfoList proto messages.
 */
public class SnapshotManager {

    private static final String SNAPSHOT_DIR = ".capslock";
    private static final String SNAPSHOT_FILE = "snapshot.json";
    private static final String META_INF_PATH = "META-INF/capslock/manifest.json";

    private final JsonFormat.Printer jsonPrinter;
    private final JsonFormat.Parser jsonParser;

    public SnapshotManager() {
        this.jsonPrinter = JsonFormat.printer()
            .alwaysPrintFieldsWithNoPresence()
            .preservingProtoFieldNames();
        this.jsonParser = JsonFormat.parser()
            .ignoringUnknownFields();
    }

    /**
     * Reads the snapshot from the default location (.capslock/snapshot.json).
     *
     * @param projectRoot the root directory of the Maven project
     * @return the CapabilityInfoList, or null if the snapshot doesn't exist
     * @throws IOException if reading fails
     */
    public CapabilityInfoList readSnapshot(File projectRoot) throws IOException {
        File snapshotFile = getSnapshotFile(projectRoot);
        if (!snapshotFile.exists()) {
            return null;
        }
        return readSnapshotFromFile(snapshotFile);
    }

    /**
     * Reads a snapshot from a specific file.
     *
     * @param snapshotFile the snapshot file to read
     * @return the CapabilityInfoList
     * @throws IOException if reading fails
     */
    public CapabilityInfoList readSnapshotFromFile(File snapshotFile) throws IOException {
        String json = Files.readString(snapshotFile.toPath());
        CapabilityInfoList.Builder builder = CapabilityInfoList.newBuilder();
        jsonParser.merge(json, builder);
        return builder.build();
    }

    /**
     * Writes the snapshot to the default location (.capslock/snapshot.json).
     * Creates the directory if it doesn't exist.
     *
     * @param projectRoot the root directory of the Maven project
     * @param snapshot the CapabilityInfoList to write
     * @throws IOException if writing fails
     */
    public void writeSnapshot(File projectRoot, CapabilityInfoList snapshot) throws IOException {
        File snapshotFile = getSnapshotFile(projectRoot);
        writeSnapshotToFile(snapshotFile, snapshot);
    }

    /**
     * Writes a snapshot to a specific file.
     * Creates parent directories if they don't exist.
     *
     * @param snapshotFile the file to write to
     * @param snapshot the CapabilityInfoList to write
     * @throws IOException if writing fails
     */
    public void writeSnapshotToFile(File snapshotFile, CapabilityInfoList snapshot) throws IOException {
        // Create parent directory if needed
        File parentDir = snapshotFile.getParentFile();
        if (parentDir != null && !parentDir.exists()) {
            if (!parentDir.mkdirs()) {
                throw new IOException("Failed to create directory: " + parentDir);
            }
        }

        String json = jsonPrinter.print(snapshot);
        Files.writeString(snapshotFile.toPath(), json);
    }

    /**
     * Writes the capability manifest to META-INF for packaging in the JAR.
     *
     * @param targetDir the target/classes directory
     * @param snapshot the CapabilityInfoList to write
     * @throws IOException if writing fails
     */
    public void writeManifest(File targetDir, CapabilityInfoList snapshot) throws IOException {
        File manifestFile = new File(targetDir, META_INF_PATH);
        writeSnapshotToFile(manifestFile, snapshot);
    }

    /**
     * Gets the default snapshot file location.
     *
     * @param projectRoot the root directory of the Maven project
     * @return the snapshot file
     */
    public File getSnapshotFile(File projectRoot) {
        return new File(new File(projectRoot, SNAPSHOT_DIR), SNAPSHOT_FILE);
    }

    /**
     * Checks if a snapshot exists.
     *
     * @param projectRoot the root directory of the Maven project
     * @return true if the snapshot exists
     */
    public boolean snapshotExists(File projectRoot) {
        return getSnapshotFile(projectRoot).exists();
    }
}
