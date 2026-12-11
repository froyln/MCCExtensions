package dev.mccextensions.runtime;

import dev.mccextensions.api.ApiVersion;
import dev.mccextensions.api.ExtensionMetadata;
import dev.mccextensions.api.SemVer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

public final class ExtensionDiscovery {
    private static final List<String> FORBIDDEN_PREFIXES = Arrays.asList(
            "java/", "javax/", "net/minecraft/", "carpet/", "dev/mccextensions/api/",
            "dev/mccextensions/runtime/", "dev/mccextensions/agent/", "dev/mccextensions/adapter/"
    );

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
            s.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".jar"))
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
            JarEntry metaEntry = jf.getJarEntry("mccextension.json");
            if (metaEntry == null) {
                throw new IllegalArgumentException("Extension JAR missing mccextension.json: " + jar.getFileName());
            }
            ExtensionMetadata meta;
            try (InputStream is = jf.getInputStream(metaEntry)) {
                meta = ExtensionMetadata.parse(is);
            }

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

            String expectedEntryPath = meta.entrypoint().replace('.', '/') + ".class";
            boolean foundEntry = false;
            Enumeration<JarEntry> entries = jf.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.endsWith(".class") || "module-info.class".equals(name)) {
                    continue;
                }
                if (name.equals(expectedEntryPath)) {
                    foundEntry = true;
                }
                for (String forbidden : FORBIDDEN_PREFIXES) {
                    if (name.startsWith(forbidden)) {
                        throw new IllegalStateException("Extension '" + meta.id()
                                + "' bundles forbidden package entry: " + name);
                    }
                }
                int major = readClassMajorVersion(jf, entry);
                if (major > 52) {
                    throw new IllegalStateException("Extension '" + meta.id() + "' class " + name
                            + " targets classfile major " + major + " (> 52 / Java 8)");
                }
            }
            if (!foundEntry) {
                throw new IllegalStateException("Extension '" + meta.id()
                        + "' entrypoint not found in JAR: " + meta.entrypoint());
            }
            return meta;
        }
    }

    private static int readClassMajorVersion(JarFile jf, JarEntry entry) throws IOException {
        byte[] header = new byte[8];
        try (InputStream is = jf.getInputStream(entry)) {
            int off = 0;
            while (off < 8) {
                int r = is.read(header, off, 8 - off);
                if (r < 0) return 0;
                off += r;
            }
        }
        return ((header[6] & 0xFF) << 8) | (header[7] & 0xFF);
    }
}
