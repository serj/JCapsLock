package com.github.serj.jcapslock.snapshot;

import capslock.proto.CapabilityOuterClass.Capability;
import capslock.proto.CapabilityOuterClass.CapabilityInfo;
import capslock.proto.CapabilityOuterClass.CapabilityInfoList;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Compares two CapabilityInfoLists and identifies added, removed, and unchanged capabilities.
 */
public class CapabilityDiffer {

    /**
     * Result of comparing two capability snapshots.
     */
    public record DiffResult(Map<String, Set<Capability>> addedCapabilities,
                             Map<String, Set<Capability>> removedCapabilities,
                             Map<String, Set<Capability>> unchangedCapabilities,
                             Set<String> addedPackages,
                             Set<String> removedPackages) {

        /**
         * Returns true if there are any differences (additions or removals).
         */
        public boolean hasDifferences() {
            return !addedCapabilities.isEmpty() || !removedCapabilities.isEmpty() ||
                    !addedPackages.isEmpty() || !removedPackages.isEmpty();
        }

        /**
         * Returns true if there are only new capabilities or packages (no removals).
         */
        public boolean hasOnlyAdditions() {
            return (!addedCapabilities.isEmpty() || !addedPackages.isEmpty()) &&
                    removedCapabilities.isEmpty() && removedPackages.isEmpty();
        }
    }

    /**
     * Compares baseline (old) and current (new) capability snapshots.
     *
     * @param baseline the baseline snapshot (can be null)
     * @param current the current snapshot
     * @return the diff result
     */
    public DiffResult diff(CapabilityInfoList baseline, CapabilityInfoList current) {
        Map<String, Set<Capability>> baselineMap = buildCapabilityMap(baseline);
        Map<String, Set<Capability>> currentMap = buildCapabilityMap(current);

        Map<String, Set<Capability>> added = new LinkedHashMap<>();
        Map<String, Set<Capability>> removed = new LinkedHashMap<>();
        Map<String, Set<Capability>> unchanged = new LinkedHashMap<>();

        Set<String> allPackages = new LinkedHashSet<>();
        allPackages.addAll(baselineMap.keySet());
        allPackages.addAll(currentMap.keySet());

        Set<String> addedPackages = new LinkedHashSet<>();
        Set<String> removedPackages = new LinkedHashSet<>();

        for (String packageName : allPackages) {
            Set<Capability> baselineCaps = baselineMap.getOrDefault(packageName, Collections.emptySet());
            Set<Capability> currentCaps = currentMap.getOrDefault(packageName, Collections.emptySet());

            if (baselineCaps.isEmpty() && !currentCaps.isEmpty()) {
                // New package
                addedPackages.add(packageName);
                added.put(packageName, new LinkedHashSet<>(currentCaps));
            } else if (!baselineCaps.isEmpty() && currentCaps.isEmpty()) {
                // Removed package
                removedPackages.add(packageName);
                removed.put(packageName, new LinkedHashSet<>(baselineCaps));
            } else {
                // Compare capabilities
                Set<Capability> addedCaps = new LinkedHashSet<>(currentCaps);
                addedCaps.removeAll(baselineCaps);

                Set<Capability> removedCaps = new LinkedHashSet<>(baselineCaps);
                removedCaps.removeAll(currentCaps);

                Set<Capability> unchangedCaps = new LinkedHashSet<>(currentCaps);
                unchangedCaps.retainAll(baselineCaps);

                if (!addedCaps.isEmpty()) {
                    added.put(packageName, addedCaps);
                }
                if (!removedCaps.isEmpty()) {
                    removed.put(packageName, removedCaps);
                }
                if (!unchangedCaps.isEmpty()) {
                    unchanged.put(packageName, unchangedCaps);
                }
            }
        }

        return new DiffResult(added, removed, unchanged, addedPackages, removedPackages);
    }

    /**
     * Builds a map of package name to set of capabilities.
     */
    private Map<String, Set<Capability>> buildCapabilityMap(CapabilityInfoList capabilityList) {
        if (capabilityList == null) {
            return Collections.emptyMap();
        }

        Map<String, Set<Capability>> map = new LinkedHashMap<>();

        for (CapabilityInfo info : capabilityList.getCapabilityInfoList()) {
            String packageName = info.getPackageName();
            Capability capability = info.getCapability();

            // Skip unspecified and safe capabilities
            if (capability == Capability.CAPABILITY_UNSPECIFIED ||
                capability == Capability.CAPABILITY_SAFE) {
                continue;
            }

            map.computeIfAbsent(packageName, k -> new LinkedHashSet<>())
               .add(capability);
        }

        return map;
    }

    /**
     * Formats the diff result as a human-readable string.
     */
    public String formatDiff(DiffResult diff) {
        StringBuilder sb = new StringBuilder();

        if (!diff.hasDifferences()) {
            sb.append("No capability changes detected.\n");
            return sb.toString();
        }

        if (!diff.addedPackages().isEmpty()) {
            sb.append("\nNew packages:\n");
            for (String pkg : diff.addedPackages()) {
                sb.append("  + ").append(pkg).append("\n");
            }
        }

        if (!diff.removedPackages().isEmpty()) {
            sb.append("\nRemoved packages:\n");
            for (String pkg : diff.removedPackages()) {
                sb.append("  - ").append(pkg).append("\n");
            }
        }

        if (!diff.addedCapabilities().isEmpty()) {
            sb.append("\nNew capabilities:\n");
            for (Map.Entry<String, Set<Capability>> entry : diff.addedCapabilities().entrySet()) {
                String pkg = entry.getKey();
                for (Capability cap : entry.getValue()) {
                    sb.append("  + ").append(cap.name())
                      .append(" in ").append(pkg).append("\n");
                }
            }
        }

        if (!diff.removedCapabilities().isEmpty()) {
            sb.append("\nRemoved capabilities:\n");
            for (Map.Entry<String, Set<Capability>> entry : diff.removedCapabilities().entrySet()) {
                String pkg = entry.getKey();
                for (Capability cap : entry.getValue()) {
                    sb.append("  - ").append(cap.name())
                      .append(" in ").append(pkg).append("\n");
                }
            }
        }

        return sb.toString();
    }
}
