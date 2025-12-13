package com.github.serj.jcapslock.examples.quicktest;

import java.io.File;
import java.io.FileReader;
import java.io.IOException;

public class SimpleApp {

    public static void main(String[] args) {
        System.out.println("Hello from SimpleApp!");
        SimpleApp app = new SimpleApp();
        app.readFile("test.txt");
        app.runSystemCommand("ls");
    }

    public void readFile(String filename) {
        try {
            File file = new File(filename);
            if (file.exists()) {
                FileReader reader = new FileReader(file);
                reader.close();
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public void runSystemCommand(String cmd) {
        executeCommand(cmd);
    }

    public void executeCommand(String cmd) {
        try {
            Runtime.getRuntime().exec(cmd);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public void useReflection() {
        try {
            Class<?> clazz = Class.forName("java.lang.String");
            java.lang.reflect.Method[] methods = clazz.getDeclaredMethods();
            System.out.println("Found " + methods.length + " methods");
        } catch (ClassNotFoundException e) {
            e.printStackTrace();
        }
    }
}