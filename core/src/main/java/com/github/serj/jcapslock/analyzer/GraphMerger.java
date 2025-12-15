package com.github.serj.jcapslock.analyzer;

import capslock.proto.GraphOuterClass.Graph;
import com.google.protobuf.util.JsonFormat;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Utility for loading, saving, and merging Graph protos.
 */
public class GraphMerger {

    private static final JsonFormat.Parser JSON_PARSER = JsonFormat.parser().ignoringUnknownFields();
    private static final JsonFormat.Printer JSON_PRINTER = JsonFormat.printer();

    /**
     * Load a Graph from a JSON file.
     */
    public static Graph loadFromJson(Path jsonFile) throws IOException {
        try (InputStream in = Files.newInputStream(jsonFile)) {
            return loadFromJson(in);
        }
    }

    /**
     * Load a Graph from a JSON input stream.
     */
    public static Graph loadFromJson(InputStream input) throws IOException {
        String json = new String(input.readAllBytes());
        Graph.Builder builder = Graph.newBuilder();
        JSON_PARSER.merge(json, builder);
        return builder.build();
    }

    /**
     * Save a Graph to a JSON file.
     */
    public static void saveToJson(Graph graph, Path outputFile) throws IOException {
        try (OutputStream out = Files.newOutputStream(outputFile)) {
            saveToJson(graph, out);
        }
    }

    /**
     * Save a Graph to a JSON output stream.
     */
    public static void saveToJson(Graph graph, OutputStream output) throws IOException {
        String json = JSON_PRINTER.print(graph);
        output.write(json.getBytes());
    }

    /**
     * Merge two graphs into one.
     * <ul>
     *   <li>Functions are deduplicated by name</li>
     *   <li>Edges are deduplicated</li>
     *   <li>Capabilities are deduplicated</li>
     * </ul>
     *
     * @param base  The base graph
     * @param other The graph to merge into base
     * @return A merged graph
     */
    public static Graph merge(Graph base, Graph other) {
        // Build index of base functions by name
        Map<String, Integer> functionIndex = new HashMap<>();
        for (int i = 0; i < base.getFunctionsCount(); i++) {
            functionIndex.put(base.getFunctions(i).getName(), i);
        }

        // Build set of existing edges
        Set<String> existingEdges = new HashSet<>();
        for (Graph.Call call : base.getCallsList()) {
            existingEdges.add(call.getCaller() + "->" + call.getCallee());
        }

        // Build set of existing capabilities
        Set<String> existingCaps = new HashSet<>();
        for (Graph.FunctionCapability fc : base.getCapabilitiesList()) {
            existingCaps.add(fc.getFunction() + ":" + fc.getCapability().name());
        }

        Graph.Builder merged = base.toBuilder();
        Map<Integer, Integer> otherToMerged = new HashMap<>();

        // Map other functions to merged graph
        for (int i = 0; i < other.getFunctionsCount(); i++) {
            Graph.Function func = other.getFunctions(i);
            Integer existingId = functionIndex.get(func.getName());

            if (existingId != null) {
                otherToMerged.put(i, existingId);
            } else {
                int newId = merged.getFunctionsCount();
                merged.addFunctions(func);
                functionIndex.put(func.getName(), newId);
                otherToMerged.put(i, newId);
            }
        }

        // Add new edges
        for (Graph.Call call : other.getCallsList()) {
            Integer callerId = otherToMerged.get((int) call.getCaller());
            Integer calleeId = otherToMerged.get((int) call.getCallee());

            if (callerId == null || calleeId == null) {
                continue;
            }

            String edgeKey = callerId + "->" + calleeId;
            if (!existingEdges.contains(edgeKey)) {
                merged.addCalls(Graph.Call.newBuilder()
                        .setCaller(callerId)
                        .setCallee(calleeId)
                        .build());
                existingEdges.add(edgeKey);
            }
        }

        // Add new capabilities
        for (Graph.FunctionCapability fc : other.getCapabilitiesList()) {
            Integer funcId = otherToMerged.get((int) fc.getFunction());
            if (funcId == null) {
                continue;
            }

            String capKey = funcId + ":" + fc.getCapability().name();
            if (!existingCaps.contains(capKey)) {
                merged.addCapabilities(Graph.FunctionCapability.newBuilder()
                        .setFunction(funcId)
                        .setCapability(fc.getCapability())
                        .build());
                existingCaps.add(capKey);
            }
        }

        return merged.build();
    }
}