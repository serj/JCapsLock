package com.github.serj.jcapslock.policy;

import capslock.proto.CapabilityOuterClass.Capability;
import com.github.serj.jcapslock.agent.PolicyChecker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for PolicyChecker enforcement.
 * This test is outside the agent package so it's not excluded from capability checks.
 */
class PolicyEnforcementTest {

    private static final String CAPABILITY = Capability.CAPABILITY_EXEC.name();
    private static final String PROP_KEY = PolicyChecker.PROP_PREFIX + CAPABILITY;
    private static final String OUR_PACKAGE = PolicyEnforcementTest.class.getPackageName();

    @BeforeEach
    void setUp() {
        System.clearProperty(PROP_KEY);
    }

    @AfterEach
    void tearDown() {
        System.clearProperty(PROP_KEY);
    }

    @Test
    void checkAllowsWhenNoPolicy() {
        assertDoesNotThrow(() -> PolicyChecker.check(CAPABILITY));
    }

    @Test
    void checkAllowsUnblockedPackage() {
        System.setProperty(PROP_KEY, "com.other.blocked");
        assertDoesNotThrow(() -> PolicyChecker.check(CAPABILITY));
    }

    @Test
    void checkBlocksMatchingPackage() {
        System.setProperty(PROP_KEY, OUR_PACKAGE);

        SecurityException ex = assertThrows(SecurityException.class,
                () -> PolicyChecker.check(CAPABILITY));

        assertTrue(ex.getMessage().contains(CAPABILITY));
        assertTrue(ex.getMessage().contains("blocked"));
    }

    @Test
    void checkBlocksSubpackage() {
        // Block parent - should block us too
        System.setProperty(PROP_KEY, "com.github.serj");

        SecurityException ex = assertThrows(SecurityException.class,
                () -> PolicyChecker.check(CAPABILITY));

        assertTrue(ex.getMessage().contains("blocked"));
    }
}