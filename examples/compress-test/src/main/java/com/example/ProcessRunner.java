package com.example;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * Example class that executes external processes.
 * This should trigger CAPABILITY_EXEC detection directly in the project code.
 */
public class ProcessRunner {
    
    /**
     * Execute a system command and return its output.
     * This should trigger CAPABILITY_EXEC capability.
     */
    public String executeCommand(String command) throws IOException, InterruptedException {
        Process process = Runtime.getRuntime().exec(command);
        
        // Read the output
        StringBuilder output = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                output.append(line).append("\n");
            }
        }
        
        // Wait for process to complete
        boolean finished = process.waitFor(30, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IOException("Process timed out: " + command);
        }
        
        return output.toString();
    }
    
    /**
     * Example method that uses commons-compress indirectly but is never called.
     * This establishes a call path from project code to dependency capabilities.
     */
    public void compressAndExecute(String directory) throws Exception {
        // First use commons-compress through CompressExample
        CompressExample compressor = new CompressExample();
        
        // Check available formats - this triggers CAPABILITY_REFLECT in commons-compress
        compressor.checkAvailableFormats();
        
        String archiveName = directory + ".tar.gz";

        // This calls into commons-compress, making its capabilities reachable
        compressor.createTarArchive(Path.of(directory), Path.of(archiveName));
        
        // Then execute a command on it (direct CAPABILITY_EXEC)
        executeCommand("ls -la " + archiveName);
    }
    
    public static void main(String[] args) {
        ProcessRunner runner = new ProcessRunner();
        
        try {
            // Example: Check Java version (safe command)
            String javaVersion = runner.executeCommand("java -version");
            System.out.println("Java version output: " + javaVersion);
            
            // Example: List current directory
            String files = runner.executeCommand("ls -la");
            System.out.println("Current directory: " + files);
            
        } catch (Exception e) {
            System.err.println("Error executing command: " + e.getMessage());
            e.printStackTrace();
        }
    }
}