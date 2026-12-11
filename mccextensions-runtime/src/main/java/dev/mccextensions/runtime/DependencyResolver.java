package dev.mccextensions.runtime;

import dev.mccextensions.api.ExtensionMetadata;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

public final class DependencyResolver {

    public List<ExtensionDiscovery.DiscoveredExtension> resolve(List<ExtensionDiscovery.DiscoveredExtension> discovered) {
        Map<String, ExtensionDiscovery.DiscoveredExtension> byId = new LinkedHashMap<>();
        for (ExtensionDiscovery.DiscoveredExtension ext : discovered) {
            byId.put(ext.metadata().id(), ext);
        }

        // Validate conflicts & exclusive slots
        Map<String, String> slotOwners = new LinkedHashMap<>();
        for (ExtensionDiscovery.DiscoveredExtension ext : discovered) {
            ExtensionMetadata m = ext.metadata();
            for (String conflict : m.conflicts()) {
                if (byId.containsKey(conflict)) {
                    throw new IllegalStateException("Extension '" + m.id() + "' conflicts with '" + conflict + "'");
                }
            }
            for (String slot : m.exclusiveSlots()) {
                String existingOwner = slotOwners.putIfAbsent(slot, m.id());
                if (existingOwner != null) {
                    throw new IllegalStateException("Exclusive slot '" + slot + "' claimed by both '"
                            + existingOwner + "' and '" + m.id() + "'");
                }
            }
        }

        // Validate dependency presence & versions, build DAG
        Map<String, Set<String>> dependents = new LinkedHashMap<>();
        Map<String, Integer> inDegree = new LinkedHashMap<>();
        for (String id : byId.keySet()) {
            dependents.put(id, new LinkedHashSet<String>());
            inDegree.put(id, 0);
        }

        for (ExtensionDiscovery.DiscoveredExtension ext : discovered) {
            ExtensionMetadata m = ext.metadata();
            for (Map.Entry<String, String> dep : m.dependencies().required().entrySet()) {
                ExtensionDiscovery.DiscoveredExtension target = byId.get(dep.getKey());
                if (target == null) {
                    throw new IllegalStateException("Extension '" + m.id()
                            + "' missing required dependency '" + dep.getKey() + "' (" + dep.getValue() + ")");
                }
                if (!target.metadata().semVer().satisfies(dep.getValue())) {
                    throw new IllegalStateException("Extension '" + m.id() + "' requires '" + dep.getKey()
                            + "' " + dep.getValue() + ", found " + target.metadata().version());
                }
                if (dependents.get(dep.getKey()).add(m.id())) {
                    inDegree.put(m.id(), inDegree.get(m.id()) + 1);
                }
            }
            for (Map.Entry<String, String> dep : m.dependencies().optional().entrySet()) {
                ExtensionDiscovery.DiscoveredExtension target = byId.get(dep.getKey());
                if (target != null) {
                    if (!target.metadata().semVer().satisfies(dep.getValue())) {
                        throw new IllegalStateException("Extension '" + m.id() + "' optional dependency '"
                                + dep.getKey() + "' version " + target.metadata().version()
                                + " does not satisfy " + dep.getValue());
                    }
                    if (dependents.get(dep.getKey()).add(m.id())) {
                        inDegree.put(m.id(), inDegree.get(m.id()) + 1);
                    }
                }
            }
        }

        // Deterministic Kahn's topological sort (lexicographic tie-breaking)
        PriorityQueue<String> ready = new PriorityQueue<>();
        for (Map.Entry<String, Integer> e : inDegree.entrySet()) {
            if (e.getValue() == 0) {
                ready.add(e.getKey());
            }
        }

        List<ExtensionDiscovery.DiscoveredExtension> ordered = new ArrayList<>();
        while (!ready.isEmpty()) {
            String id = ready.poll();
            ordered.add(byId.get(id));
            for (String dependent : dependents.get(id)) {
                int next = inDegree.get(dependent) - 1;
                inDegree.put(dependent, next);
                if (next == 0) {
                    ready.add(dependent);
                }
            }
        }

        if (ordered.size() != byId.size()) {
            List<String> stuck = new ArrayList<>();
            for (Map.Entry<String, Integer> e : inDegree.entrySet()) {
                if (e.getValue() > 0) stuck.add(e.getKey());
            }
            Collections.sort(stuck);
            throw new IllegalStateException("Circular extension dependency detected involving: " + stuck);
        }
        return ordered;
    }
}
