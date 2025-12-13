package com.test;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for runtime policy enforcement.
 * These tests spawn separate JVMs with the agent attached to verify behavior.
 */
class PolicyEnforcementTest {

    private static String agentJar;
    private static String policyFile;
    private static String testClasses;
    private static String javaHome;

    @BeforeAll
    static void setup() {
        agentJar = System.getProperty("agent.jar");
        policyFile = System.getProperty("policy.file");
        testClasses = System.getProperty("test.classes");
        javaHome = System.getProperty("java.home");

        assertNotNull(agentJar, "agent.jar system property must be set");
        assertNotNull(policyFile, "policy.file system property must be set");
        assertNotNull(testClasses, "test.classes system property must be set");
    }

    @Test
    void blockedPackageThrowsSecurityException() throws Exception {
        ProcessBuilder pb = new ProcessBuilder(
            javaHome + "/bin/java",
            "-javaagent:" + agentJar + "=" + policyFile,
            "-cp", testClasses,
            "com.test.blocked.BlockedExec"
        );
        pb.redirectErrorStream(true);

        Process process = pb.start();
        String output = new BufferedReader(new InputStreamReader(process.getInputStream()))
            .lines().collect(Collectors.joining("\n"));

        boolean finished = process.waitFor(30, TimeUnit.SECONDS);
        assertTrue(finished, "Process should complete within timeout");

        int exitCode = process.exitValue();
        assertNotEquals(0, exitCode, "BlockedExec should fail with non-zero exit code");
        assertTrue(output.contains("SecurityException"),
            "Output should contain SecurityException. Got: " + output);
    }

    @Test
    void allowedPackageCanExecute() throws Exception {
        ProcessBuilder pb = new ProcessBuilder(
            javaHome + "/bin/java",
            "-javaagent:" + agentJar + "=" + policyFile,
            "-cp", testClasses,
            "com.test.SimpleApp"
        );
        pb.redirectErrorStream(true);

        Process process = pb.start();
        String output = new BufferedReader(new InputStreamReader(process.getInputStream()))
            .lines().collect(Collectors.joining("\n"));

        boolean finished = process.waitFor(30, TimeUnit.SECONDS);
        assertTrue(finished, "Process should complete within timeout");

        int exitCode = process.exitValue();
        assertEquals(0, exitCode, "SimpleApp should succeed. Output: " + output);
    }

    @Test
    void capabilityLoggingOccurs() throws Exception {
        ProcessBuilder pb = new ProcessBuilder(
            javaHome + "/bin/java",
            "-javaagent:" + agentJar + "=" + policyFile,
            "-cp", testClasses,
            "com.test.SimpleApp"
        );
        pb.redirectErrorStream(true);

        Process process = pb.start();
        String output = new BufferedReader(new InputStreamReader(process.getInputStream()))
            .lines().collect(Collectors.joining("\n"));

        process.waitFor(30, TimeUnit.SECONDS);

        assertTrue(output.contains("[CAPSLOCK]"),
            "Capability usage should be logged. Got: " + output);
    }
}