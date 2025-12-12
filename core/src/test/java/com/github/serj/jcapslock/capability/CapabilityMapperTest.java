package com.github.serj.jcapslock.capability;

import static capslock.proto.CapabilityOuterClass.Capability;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeAll;
import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.util.Set;

/**
 * Tests for the CapabilityMapper static utility.
 */
public class CapabilityMapperTest {
    
    @BeforeAll
    static void setUp() throws IOException {
        // CapabilityMapper loads mappings automatically in static initializer
        // Force initialization by calling any static method
        CapabilityMapper.getAllMappings();
    }
    
    @Test
    void testFileInputStreamConstructorMapping() {
        // Test that FileInputStream constructor is properly mapped
        Set<Capability> caps = CapabilityMapper.getCapabilities("java.io.FileInputStream", "<init>");
        assertFalse(caps.isEmpty(), "FileInputStream.<init> should be mapped");
        assertTrue(caps.contains(Capability.CAPABILITY_FILES));
        
    }
    
    @Test
    void testOtherCapabilityMappings() {
        // Test that other mappings work correctly
        Set<Capability> execCaps = CapabilityMapper.getCapabilities("java.lang.Runtime", "exec");
        assertTrue(execCaps.contains(Capability.CAPABILITY_EXEC));
        
        Set<Capability> reflectCaps = CapabilityMapper.getCapabilities("java.lang.Class", "forName");
        assertTrue(reflectCaps.contains(Capability.CAPABILITY_REFLECT));
            
        Set<Capability> cgoCaps = CapabilityMapper.getCapabilities("java.lang.System", "load");
        assertTrue(cgoCaps.contains(Capability.CAPABILITY_CGO));
            
        Set<Capability> unsafeCaps = CapabilityMapper.getCapabilities("sun.misc.Unsafe", "allocateMemory");
        assertTrue(unsafeCaps.contains(Capability.CAPABILITY_CGO));
    }
    
    @Test
    void testInternalNotation() {
        // Test internal JVM notation conversion
        Set<Capability> caps = CapabilityMapper.getCapabilitiesInternal("java/io/FileInputStream", "<init>");
        assertFalse(caps.isEmpty());
        assertTrue(caps.contains(Capability.CAPABILITY_FILES));
    }
    
    @Test
    void testHasCapability() {
        assertTrue(CapabilityMapper.hasCapability("java.lang.Runtime", "exec"));
        assertFalse(CapabilityMapper.hasCapability("java.lang.String", "valueOf"));
    }
    
    @Test
    void testOptionalCapabilities() {
        // Test using getCapabilities with empty check instead of findCapabilities
        assertFalse(CapabilityMapper.getCapabilities("java.lang.Runtime", "exec").isEmpty());
        assertTrue(CapabilityMapper.getCapabilities("java.lang.String", "valueOf").isEmpty());
    }
}