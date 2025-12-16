package com.github.serj.jcapslock.capability;

import static capslock.proto.CapabilityOuterClass.Capability;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeAll;
import static org.junit.jupiter.api.Assertions.*;
import java.util.Set;

/**
 * Tests for the CapabilityMapper static utility.
 */
public class CapabilityMapperTest {

    @BeforeAll
    static void setUp() {
        // Force initialization
        CapabilityMapper.getAllMappings();
    }

    // ===== Parser and file loading tests =====

    @Test
    void testManualMappingsLoaded() {
        // From java-interesting.cm - manually crafted
        Set<Capability> caps = CapabilityMapper.getCapabilities("java.lang.Runtime", "loadLibrary");
        assertTrue(caps.contains(Capability.CAPABILITY_CGO), "Manual mappings should be loaded");
    }

    @Test
    void testSecManagerMappingsLoaded() {
        // From openjdk-sec-manager.cm - auto-generated
        Set<Capability> caps = CapabilityMapper.getCapabilities("java.lang.Thread", "interrupt");
        assertTrue(caps.contains(Capability.CAPABILITY_RUNTIME), "SecurityManager-derived mappings should be loaded");
    }

    @Test
    void testSafeMappingsLoaded() {
        // From java-safe.cm
        assertTrue(CapabilityMapper.isSafe("java.lang.Math", "abs"), "Safe mappings should be loaded");
    }

    // ===== Wildcard matching =====

    @Test
    void testWildcardClassSafe() {
        // java.lang.String.* is marked CAPABILITY_SAFE
        assertTrue(CapabilityMapper.isSafe("java.lang.String", "length"));
        assertTrue(CapabilityMapper.isSafe("java.lang.String", "substring"));
        assertTrue(CapabilityMapper.isSafe("java.lang.String", "anyMethodName"));
    }

    @Test
    void testNonWildcardSafeMethod() {
        // Individual method marked safe
        assertTrue(CapabilityMapper.isSafe("java.lang.Object", "equals"));
        // But other methods on same class not safe
        assertFalse(CapabilityMapper.isSafe("java.lang.Object", "wait"));
    }

    // ===== Internal name conversion =====

    @Test
    void testInternalNameConversion() {
        // Internal JVM notation: java/lang/Runtime
        Set<Capability> caps = CapabilityMapper.getCapabilitiesInternal("java/lang/Runtime", "loadLibrary");
        assertTrue(caps.contains(Capability.CAPABILITY_CGO));
    }

    @Test
    void testInternalNameSafeConversion() {
        // Internal JVM notation for safe check
        assertTrue(CapabilityMapper.isSafeInternal("java/lang/String", "length"));
        assertFalse(CapabilityMapper.isSafeInternal("java/lang/Runtime", "exec"));
    }

    // ===== Edge cases =====

    @Test
    void testUnknownMethodReturnsEmpty() {
        Set<Capability> caps = CapabilityMapper.getCapabilities("com.fake.NonExistent", "fakeMethod");
        assertTrue(caps.isEmpty(), "Unknown method should return empty set");
    }

    @Test
    void testUnknownMethodNotSafe() {
        assertFalse(CapabilityMapper.isSafe("com.fake.NonExistent", "fakeMethod"),
            "Unknown method should not be considered safe");
    }

    @Test
    void testHasCapability() {
        assertTrue(CapabilityMapper.hasCapability("java.lang.Runtime", "exec"));
        assertFalse(CapabilityMapper.hasCapability("com.fake.NonExistent", "fakeMethod"));
    }

    @Test
    void testEmptyMethodName() {
        Set<Capability> caps = CapabilityMapper.getCapabilities("java.lang.Runtime", "");
        assertTrue(caps.isEmpty());
    }

    @Test
    void testNullSafety() {
        // These should not throw, just return empty/false
        assertTrue(CapabilityMapper.getCapabilities("java.lang.String", "nonexistent").isEmpty());
        assertFalse(CapabilityMapper.hasCapability("java.lang.String", "nonexistent"));
    }
}