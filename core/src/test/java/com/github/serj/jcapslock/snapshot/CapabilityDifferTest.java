package com.github.serj.jcapslock.snapshot;

import capslock.proto.CapabilityOuterClass.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CapabilityDifferTest {

    private final CapabilityDiffer differ = new CapabilityDiffer();

    @Test
    void testNoDifferences() {
        CapabilityInfoList baseline = createCapabilityList(
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_FILES),
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_NETWORK)
        );

        CapabilityInfoList current = createCapabilityList(
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_FILES),
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_NETWORK)
        );

        CapabilityDiffer.DiffResult diff = differ.diff(baseline, current);

        assertFalse(diff.hasDifferences());
        assertTrue(diff.addedCapabilities().isEmpty());
        assertTrue(diff.removedCapabilities().isEmpty());
        assertEquals(1, diff.unchangedCapabilities().size());
    }

    @Test
    void testAddedCapabilities() {
        CapabilityInfoList baseline = createCapabilityList(
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_FILES)
        );

        CapabilityInfoList current = createCapabilityList(
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_FILES),
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_NETWORK)
        );

        CapabilityDiffer.DiffResult diff = differ.diff(baseline, current);

        assertTrue(diff.hasDifferences());
        assertTrue(diff.hasOnlyAdditions());
        assertEquals(1, diff.addedCapabilities().size());
        assertTrue(diff.addedCapabilities().get("com.example:lib:1.0")
            .contains(Capability.CAPABILITY_NETWORK));
        assertTrue(diff.removedCapabilities().isEmpty());
    }

    @Test
    void testRemovedCapabilities() {
        CapabilityInfoList baseline = createCapabilityList(
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_FILES),
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_NETWORK)
        );

        CapabilityInfoList current = createCapabilityList(
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_FILES)
        );

        CapabilityDiffer.DiffResult diff = differ.diff(baseline, current);

        assertTrue(diff.hasDifferences());
        assertFalse(diff.hasOnlyAdditions());
        assertEquals(1, diff.removedCapabilities().size());
        assertTrue(diff.removedCapabilities().get("com.example:lib:1.0")
            .contains(Capability.CAPABILITY_NETWORK));
    }

    @Test
    void testNewPackage() {
        CapabilityInfoList baseline = createCapabilityList(
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_FILES)
        );

        CapabilityInfoList current = createCapabilityList(
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_FILES),
            createInfo("org.other:lib:2.0", Capability.CAPABILITY_NETWORK)
        );

        CapabilityDiffer.DiffResult diff = differ.diff(baseline, current);

        assertTrue(diff.hasDifferences());
        assertEquals(1, diff.addedPackages().size());
        assertTrue(diff.addedPackages().contains("org.other:lib:2.0"));
        assertEquals(1, diff.addedCapabilities().size());
    }

    @Test
    void testRemovedPackage() {
        CapabilityInfoList baseline = createCapabilityList(
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_FILES),
            createInfo("org.other:lib:2.0", Capability.CAPABILITY_NETWORK)
        );

        CapabilityInfoList current = createCapabilityList(
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_FILES)
        );

        CapabilityDiffer.DiffResult diff = differ.diff(baseline, current);

        assertTrue(diff.hasDifferences());
        assertEquals(1, diff.removedPackages().size());
        assertTrue(diff.removedPackages().contains("org.other:lib:2.0"));
    }

    @Test
    void testDiffWithNullBaseline() {
        CapabilityInfoList current = createCapabilityList(
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_FILES)
        );

        CapabilityDiffer.DiffResult diff = differ.diff(null, current);

        assertTrue(diff.hasDifferences());
        assertTrue(diff.hasOnlyAdditions());
        assertEquals(1, diff.addedPackages().size());
    }

    @Test
    void testFormatDiff() {
        CapabilityInfoList baseline = createCapabilityList(
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_FILES)
        );

        CapabilityInfoList current = createCapabilityList(
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_FILES),
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_NETWORK)
        );

        CapabilityDiffer.DiffResult diff = differ.diff(baseline, current);
        String formatted = differ.formatDiff(diff);

        assertNotNull(formatted);
        assertTrue(formatted.contains("has new capability"));
        assertTrue(formatted.contains("CAPABILITY_NETWORK"));
        assertTrue(formatted.contains("com.example:lib:1.0"));
    }

    @Test
    void testFormatDiffNoDifferences() {
        CapabilityInfoList baseline = createCapabilityList(
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_FILES)
        );

        CapabilityInfoList current = createCapabilityList(
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_FILES)
        );

        CapabilityDiffer.DiffResult diff = differ.diff(baseline, current);
        String formatted = differ.formatDiff(diff);

        assertTrue(formatted.contains("No capability changes detected"));
    }

    @Test
    void testIgnoresSafeAndUnspecified() {
        CapabilityInfoList baseline = createCapabilityList(
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_SAFE),
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_UNSPECIFIED)
        );

        CapabilityInfoList current = createCapabilityList(
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_SAFE),
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_UNSPECIFIED),
            createInfo("com.example:lib:1.0", Capability.CAPABILITY_FILES)
        );

        CapabilityDiffer.DiffResult diff = differ.diff(baseline, current);

        assertTrue(diff.hasDifferences());
        assertEquals(1, diff.addedPackages().size());
        assertEquals(1, diff.addedCapabilities().size());
    }

    // Helper methods

    private CapabilityInfoList createCapabilityList(CapabilityInfo... infos) {
        CapabilityInfoList.Builder builder = CapabilityInfoList.newBuilder();
        for (CapabilityInfo info : infos) {
            builder.addCapabilityInfo(info);
        }
        return builder.build();
    }

    private CapabilityInfo createInfo(String packageName, Capability capability) {
        return CapabilityInfo.newBuilder()
            .setPackageName(packageName)
            .setCapability(capability)
            .setCapabilityType(CapabilityType.CAPABILITY_TYPE_DIRECT)
            .build();
    }
}
