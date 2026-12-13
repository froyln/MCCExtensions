package dev.mccextensions.runtime;

import dev.mccextensions.api.ApiVersion;
import dev.mccextensions.api.ExtensionMetadata;
import dev.mccextensions.api.SemVer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarFile;
import java.util.stream.Stream;

public final class ExtensionDiscovery {
    public static final class DiscoveredExtension {
        private final Path jarPath;
        private final ExtensionMetadata metadata;

        public DiscoveredExtension(Path jarPath, ExtensionMetadata metadata) {
            this.jarPath = jarPath;
            this.metadata = metadata;
        }

        public Path jarPath() { return jarPath; }
        public ExtensionMetadata metadata() { return metadata; }
    }

    public List<DiscoveredExtension> discover(Path extensionsDir, String adapterId, String adapterVersion,
                                              Set<String> supportedCapabilities) throws IOException {
        if (extensionsDir == null || !Files.isDirectory(extensionsDir)) {
            return Collections.emptyList();
        }
        List<Path> jars = new ArrayList<>();
        try (Stream<Path> s = Files.list(extensionsDir)) {
            s.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".jar"))
             .sorted(Comparator.comparing(p -> p.getFileName().toString()))
             .forEach(jars::add);
        }

        Map<String, DiscoveredExtension> byId = new LinkedHashMap<>();
        SemVer activeAdapterVer = SemVer.parse(adapterVersion);

        for (Path jar : jars) {
            ExtensionMetadata meta = inspectAndValidateJar(jar, adapterId, activeAdapterVer, supportedCapabilities);
            if (byId.containsKey(meta.id())) {
                throw new IllegalStateException("Duplicate extension id '" + meta.id() + "' in "
                        + jar.getFileName() + " and " + byId.get(meta.id()).jarPath().getFileName());
            }
            byId.put(meta.id(), new DiscoveredExtension(jar, meta));
        }
        return new ArrayList<>(byId.values());
    }

    private static ExtensionMetadata inspectAndValidateJar(Path jar, String adapterId, SemVer adapterVer,
                                                           Set<String> supportedCapabilities) throws IOException {
        try (JarFile jf = new JarFile(jar.toFile())) {
            ExtensionMetadata meta = ExtensionMetadata.inspectJar(jf);
            if (!ApiVersion.CURRENT_SEMVER.satisfies(meta.apiVersion())) {
                throw new IllegalStateException("Extension '" + meta.id() + "' requires apiVersion '"
                        + meta.apiVersion() + "', but runtime provides " + ApiVersion.CURRENT);
            }
            if (!meta.adapters().isEmpty()) {
                String range = meta.adapters().get(adapterId);
                if (range == null || !adapterVer.satisfies(range)) {
                    throw new IllegalStateException("Extension '" + meta.id() + "' is incompatible with adapter "
                            + adapterId + " " + adapterVer + " (declares " + meta.adapters() + ")");
                }
            }
            for (String cap : meta.capabilities().required()) {
                if (!supportedCapabilities.contains(cap)) {
                    throw new IllegalStateException("Extension '" + meta.id() + "' requires unsupported capability '"
                            + cap + "' (adapter supports " + supportedCapabilities + ")");
                }
            }

            return meta;
        }
    }
}
