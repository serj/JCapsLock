package com.github.serj.jcapslock.examples.quicktest.blocked;

import java.io.IOException;

/**
 * This subpackage is blocked from using CAPABILITY_EXEC per policy.
 */
public class BlockedExec {

    public void runCommand(String cmd) {
        try {
            Runtime.getRuntime().exec(cmd);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public static void main(String[] args) {
        System.out.println("BlockedExec trying to run exec (should fail with policy)");
        new BlockedExec().runCommand("echo hello");
        System.out.println("If you see this, policy was not enforced!");
    }
}