package com.github.serj.jcapslock.examples.quicktest;

import com.github.serj.jcapslock.agent.PolicyChecker;
import com.github.serj.jcapslock.examples.quicktest.blocked.BlockedExec;
import com.sun.tools.attach.VirtualMachine;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests that dynamically load the agent and test actual method calls.
 * Tests that BlockedExec.runCommand() is blocked while SimpleApp.runSystemCommand() is allowed.
 */
class PolicyCheckerUnitTest {

    private static final String CAPABILITY = "CAPABILITY_EXEC";
    private static final String BLOCKED_PACKAGE = "com.github.serj.jcapslock.examples.quicktest.blocked";

    @BeforeAll
    static void loadAgentAndSetupPolicy() throws Exception {
        // Load the agent dynamically
        String agentJar = System.getProperty("agent.jar");
        assertNotNull(agentJar, "agent.jar system property must be set");

        String pid = ManagementFactory.getRuntimeMXBean().getName().split("@")[0];
        VirtualMachine vm = VirtualMachine.attach(pid);
        try {
            vm.loadAgent(agentJar);
        } finally {
            vm.detach();
        }

        // Set up policy: block CAPABILITY_EXEC for the blocked package
        System.setProperty(PolicyChecker.PROP_PREFIX + CAPABILITY, BLOCKED_PACKAGE);
    }

    @AfterAll
    static void clearPolicy() {
        System.clearProperty(PolicyChecker.PROP_PREFIX + CAPABILITY);
    }

    @Test
    void blockedPackageThrowsSecurityException() {
        BlockedExec blocked = new BlockedExec();

        SecurityException ex = assertThrows(SecurityException.class,
                () -> blocked.runCommand("echo test"),
                "BlockedExec.runCommand() should throw SecurityException");

        assertTrue(ex.getMessage().contains("blocked"),
                "Exception message should mention 'blocked'. Got: " + ex.getMessage());
    }

    @Test
    void allowedPackageCanExecute() {
        SimpleApp app = new SimpleApp();

        // Should not throw - SimpleApp is in allowed package
        assertDoesNotThrow(() -> app.runSystemCommand("echo test"),
                "SimpleApp.runSystemCommand() should be allowed");
    }
}