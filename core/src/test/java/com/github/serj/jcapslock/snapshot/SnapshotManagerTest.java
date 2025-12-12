package com.github.serj.jcapslock.snapshot;

import capslock.proto.CapabilityOuterClass.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SnapshotManagerTest {

    @Test
    void testWriteAndReadSnapshot(@TempDir Path tempDir) throws Exception {
        SnapshotManager manager = new SnapshotManager();
        File projectRoot = tempDir.toFile();

        // Create a sample CapabilityInfoList
        CapabilityInfoList snapshot = CapabilityInfoList.newBuilder()
            .addCapabilityInfo(
                CapabilityInfo.newBuilder()
                    .setPackageName("com.example:test:1.0.0")
                    .setCapability(Capability.CAPABILITY_FILES)
                    .setDepPath("test.Main.main() -> java.io.FileInputStream.<init>()")
                    .setCapabilityType(CapabilityType.CAPABILITY_TYPE_DIRECT)
                    .build()
            )
            .addModuleInfo(
                ModuleInfo.newBuilder()
                    .setPath("com.example:test")
                    .setVersion("1.0.0")
                    .build()
            )
            .build();

        // Write snapshot
        manager.writeSnapshot(projectRoot, snapshot);

        // Verify file exists
        assertTrue(manager.snapshotExists(projectRoot));
        File snapshotFile = manager.getSnapshotFile(projectRoot);
        assertTrue(snapshotFile.exists());

        // Read snapshot
        CapabilityInfoList readSnapshot = manager.readSnapshot(projectRoot);
        assertNotNull(readSnapshot);
        assertEquals(1, readSnapshot.getCapabilityInfoCount());
        assertEquals(1, readSnapshot.getModuleInfoCount());

        // Verify content
        CapabilityInfo info = readSnapshot.getCapabilityInfo(0);
        assertEquals("com.example:test:1.0.0", info.getPackageName());
        assertEquals(Capability.CAPABILITY_FILES, info.getCapability());
        assertEquals(CapabilityType.CAPABILITY_TYPE_DIRECT, info.getCapabilityType());

        ModuleInfo module = readSnapshot.getModuleInfo(0);
        assertEquals("com.example:test", module.getPath());
        assertEquals("1.0.0", module.getVersion());
    }

    @Test
    void testReadNonExistentSnapshot(@TempDir Path tempDir) throws Exception {
        SnapshotManager manager = new SnapshotManager();
        File projectRoot = tempDir.toFile();

        assertFalse(manager.snapshotExists(projectRoot));
        assertNull(manager.readSnapshot(projectRoot));
    }

    @Test
    void testWriteManifest(@TempDir Path tempDir) throws Exception {
        SnapshotManager manager = new SnapshotManager();
        File targetDir = tempDir.toFile();

        CapabilityInfoList snapshot = CapabilityInfoList.newBuilder()
            .addCapabilityInfo(
                CapabilityInfo.newBuilder()
                    .setPackageName("com.example:test:1.0.0")
                    .setCapability(Capability.CAPABILITY_NETWORK)
                    .build()
            )
            .build();

        // Write manifest
        manager.writeManifest(targetDir, snapshot);

        // Verify file exists
        File manifestFile = new File(targetDir, "META-INF/capslock/manifest.json");
        assertTrue(manifestFile.exists());

        // Read it back
        CapabilityInfoList readManifest = manager.readSnapshotFromFile(manifestFile);
        assertNotNull(readManifest);
        assertEquals(1, readManifest.getCapabilityInfoCount());
        assertEquals(Capability.CAPABILITY_NETWORK,
            readManifest.getCapabilityInfo(0).getCapability());
    }

    @Test
    void testSnapshotLocation(@TempDir Path tempDir) {
        SnapshotManager manager = new SnapshotManager();
        File projectRoot = tempDir.toFile();

        File snapshotFile = manager.getSnapshotFile(projectRoot);
        assertEquals(new File(projectRoot, ".capslock/snapshot.json"), snapshotFile);
    }
}
