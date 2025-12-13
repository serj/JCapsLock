package com.github.serj.jcapslock.examples.quicktest;

import com.github.serj.jcapslock.examples.quicktest.blocked.BlockedExec;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration tests for runtime policy enforcement.
 * These tests spawn separate JVMs with the agent attached to verify end-to-end behavior.
 */
class PolicyEnforcementIT {

    private static final String SIMPLE_APP = SimpleApp.class.getCanonicalName();
    private static final String BLOCKED_EXEC = BlockedExec.class.getCanonicalName();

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

    private ProcessResult runWithAgent(String mainClass) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(
                javaHome + "/bin/java",
                "-javaagent:" + agentJar + "=" + policyFile,
                "-cp", testClasses,
                mainClass
        );
        pb.redirectErrorStream(true);

        Process process = pb.start();
        String output = new BufferedReader(new InputStreamReader(process.getInputStream()))
                .lines().collect(Collectors.joining("\n"));

        boolean finished = process.waitFor(30, TimeUnit.SECONDS);
        int exitCode = finished ? process.exitValue() : -1;

        return new ProcessResult(exitCode, output, finished);
    }

    private record ProcessResult(int exitCode, String output, boolean finished) {}

    @Test
    void blockedPackageThrowsSecurityException() throws Exception {
        var result = runWithAgent(BLOCKED_EXEC);

        assertTrue(result.finished(), "Process should complete within timeout");
        assertNotEquals(0, result.exitCode(), "BlockedExec should fail with non-zero exit code");
        assertTrue(result.output().contains("SecurityException"),
                "Output should contain SecurityException. Got: " + result.output());
    }

    @Test
    void allowedPackageCanExecute() throws Exception {
        var result = runWithAgent(SIMPLE_APP);

        assertTrue(result.finished(), "Process should complete within timeout");
        assertEquals(0, result.exitCode(), "SimpleApp should succeed. Output: " + result.output());
    }

    @Test
    void capabilityLoggingOccurs() throws Exception {
        var result = runWithAgent(SIMPLE_APP);

        assertTrue(result.output().contains("[CAPSLOCK]"),
                "Capability usage should be logged. Got: " + result.output());
    }
}