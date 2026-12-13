package dev.mccextensions.api;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonElement;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public final class ExtensionMetadata {
    private static final List<String> FORBIDDEN_PREFIXES = Arrays.asList(
            "java/", "javax/", "mccextensions/shaded/", "net/minecraft/", "carpet/", "dev/mccextensions/api/",
            "dev/mccextensions/runtime/", "dev/mccextensions/agent/", "dev/mccextensions/adapter/"
    );

    public static ExtensionMetadata verifyJar(JarFile jar) throws IOException {
        ExtensionMetadata metadata = inspectJar(jar);
        String name = metadata.entrypoint();
        class EntryLoader extends ClassLoader {
            EntryLoader() { super(Extension.class.getClassLoader()); }

            @Override protected Class<?> findClass(String binaryName) throws ClassNotFoundException {
                JarEntry entry = jar.getJarEntry(binaryName.replace('.', '/') + ".class");
                if (entry == null) throw new ClassNotFoundException(binaryName);
                try (InputStream in = jar.getInputStream(entry)) {
                    java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = in.read(buffer)) != -1) bytes.write(buffer, 0, count);
                    return defineClass(binaryName, bytes.toByteArray(), 0, bytes.size());
                } catch (IOException e) {
                    throw new ClassNotFoundException(binaryName, e);
                }
            }
        }
        try {
            Class<?> type = new EntryLoader().findClass(name);
            if (!Extension.class.isAssignableFrom(type) || java.lang.reflect.Modifier.isAbstract(type.getModifiers())
                    || !java.lang.reflect.Modifier.isPublic(type.getModifiers())) {
                throw new IllegalStateException(name + " must be a public concrete Extension");
            }
            type.getConstructor();
        } catch (NoClassDefFoundError missing) {
            throw new IllegalStateException("Cannot verify entrypoint " + name
                    + " without class " + missing.getMessage(), missing);
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new IllegalStateException("Cannot load " + name + " with a public no-argument constructor", e);
        }
        return metadata;
    }

    public static ExtensionMetadata inspectJar(JarFile jf) throws IOException {
        JarEntry descriptor = jf.getJarEntry("mccextension.json");
        if (descriptor == null) throw new IllegalArgumentException("Missing mccextension.json in " + jf.getName());
        ExtensionMetadata meta;
        try (InputStream in = jf.getInputStream(descriptor)) {
            meta = parse(in);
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
            int major;
            try (DataInputStream in = new DataInputStream(jf.getInputStream(entry))) {
                if (in.readInt() != 0xCAFEBABE) throw new IOException("Invalid class header: " + name);
                in.readUnsignedShort();
                major = in.readUnsignedShort();
            }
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

    public static final Pattern ID_PATTERN = Pattern.compile("^[a-z][a-z0-9_-]{1,47}$");
    private static final Gson GSON = new GsonBuilder().create();

    private Integer schemaVersion = 1;
    private String id;
    private String name;
    private String version;
    private String description = "";
    private List<String> authors = new ArrayList<>();
    private String license = "";
    private Integer javaVersion = 8;
    private String entrypoint;
    private String apiVersion;
    private CapabilitiesSection capabilities = new CapabilitiesSection();
    private Map<String, String> adapters = new LinkedHashMap<>();
    private DependenciesSection dependencies = new DependenciesSection();
    private List<String> conflicts = new ArrayList<>();
    private List<String> exclusiveSlots = new ArrayList<>();
    private static final Pattern PACKAGE_NAME = Pattern.compile(
            "(?:\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*\\.)*"
                    + "\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*\\.?");
    private List<String> exports = new ArrayList<>();

    public static final class CapabilitiesSection {
        private List<String> required = new ArrayList<>();
        private List<String> optional = new ArrayList<>();

        public List<String> required() {
            return required == null ? Collections.<String>emptyList() : Collections.unmodifiableList(required);
        }

        public List<String> optional() {
            return optional == null ? Collections.<String>emptyList() : Collections.unmodifiableList(optional);
        }
    }

    public static final class DependenciesSection {
        private Map<String, String> required = new LinkedHashMap<>();
        private Map<String, String> optional = new LinkedHashMap<>();

        public Map<String, String> required() {
            return required == null ? Collections.<String, String>emptyMap() : Collections.unmodifiableMap(required);
        }

        public Map<String, String> optional() {
            return optional == null ? Collections.<String, String>emptyMap() : Collections.unmodifiableMap(optional);
        }
    }

    public static ExtensionMetadata parse(InputStream input) {
        return parse(new InputStreamReader(input, StandardCharsets.UTF_8));
    }

    public static ExtensionMetadata parse(Reader reader) {
        try {
            JsonReader input = new JsonReader(reader);
            input.beginObject();
            JsonObject fields = new JsonObject();
            while (input.hasNext()) {
                String key = input.nextName();
                if (fields.has(key)) throw new IllegalArgumentException("Duplicate metadata field: " + key);
                fields.add(key, GSON.getAdapter(JsonElement.class).read(input));
            }
            input.endObject();
            if (input.peek() != JsonToken.END_DOCUMENT) throw new IllegalArgumentException("Trailing metadata");
            ExtensionMetadata meta = GSON.fromJson(fields, ExtensionMetadata.class);
            if (meta == null) {
                throw new IllegalArgumentException("Empty mccextension.json");
            }
            meta.validate();
            return meta;
        } catch (JsonParseException | IOException | IllegalStateException e) {
            throw new IllegalArgumentException("Invalid mccextension.json: " + e.getMessage(), e);
        }
    }

    public static ExtensionMetadata parse(String json) {
        if (json == null) throw new IllegalArgumentException("Empty mccextension.json");
        return parse(new java.io.StringReader(json));
    }

    public void validate() {
        if (schemaVersion == null || schemaVersion != 1) {
            throw new IllegalArgumentException("Unsupported mccextension.json schemaVersion: " + schemaVersion);
        }
        if (id == null || !ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("Invalid extension id '" + id + "' (expected [a-z][a-z0-9_-]{1,47})");
        }
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Extension '" + id + "' missing name");
        }
        SemVer.parse(version);
        if (entrypoint == null || entrypoint.trim().isEmpty()) {
            throw new IllegalArgumentException("Extension '" + id + "' missing entrypoint");
        }
        if (entrypoint.indexOf('.') <= 0 || entrypoint.endsWith(".") || !PACKAGE_NAME.matcher(entrypoint).matches()) {
            throw new IllegalArgumentException("Extension '" + id + "' requires a fully qualified entrypoint");
        }
        if (apiVersion == null || apiVersion.trim().isEmpty()) {
            throw new IllegalArgumentException("Extension '" + id + "' missing apiVersion");
        }
        SemVer.validateRange(apiVersion);
        if (javaVersion == null || javaVersion != 8) {
            throw new IllegalArgumentException("Extension '" + id + "' must target javaVersion 8, got " + javaVersion);
        }
        if (capabilities == null) capabilities = new CapabilitiesSection();
        validateNames("required capability", capabilities.required());
        validateNames("optional capability", capabilities.optional());
        if (dependencies == null) dependencies = new DependenciesSection();
        if (adapters == null) adapters = new LinkedHashMap<>();
        adapters.values().forEach(SemVer::validateRange);
        validateDependencies(dependencies.required());
        validateDependencies(dependencies.optional());
        if (conflicts == null) conflicts = new ArrayList<>();
        for (String conflict : conflicts) {
            if (conflict == null || id.equals(conflict) || !ID_PATTERN.matcher(conflict).matches()) {
                throw new IllegalArgumentException("Invalid conflict id: " + conflict);
            }
        }
        if (exclusiveSlots == null) exclusiveSlots = new ArrayList<>();
        validateNames("exclusive slot", exclusiveSlots);
        if (authors == null) authors = new ArrayList<>();
        if (exports == null) exports = new ArrayList<>();
        for (String pkg : exports) {
            if (pkg == null || !PACKAGE_NAME.matcher(pkg).matches()) {
                throw new IllegalArgumentException("Invalid package export for " + id + ": " + pkg);
            }
        }
    }

    private static void validateNames(String kind, List<String> names) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String name : names) {
            if (name == null || name.trim().isEmpty() || !name.equals(name.trim()) || !seen.add(name)) {
                throw new IllegalArgumentException("Invalid or duplicate " + kind + ": " + name);
            }
        }
    }

    private void validateDependencies(Map<String, String> dependencies) {
        dependencies.forEach((dependency, range) -> {
            if (dependency == null || !ID_PATTERN.matcher(dependency).matches()) {
                throw new IllegalArgumentException("Invalid dependency id: " + dependency);
            }
            if (id.equals(dependency)) {
                throw new IllegalArgumentException("Extension '" + id + "' cannot depend on itself");
            }
            SemVer.validateRange(range);
        });
    }

    public int schemaVersion() { return schemaVersion; }
    public String id() { return id; }
    public String name() { return name; }
    public String version() { return version; }
    public SemVer semVer() { return SemVer.parse(version); }
    public String description() { return description == null ? "" : description; }
    public List<String> authors() { return Collections.unmodifiableList(authors); }
    public String license() { return license == null ? "" : license; }
    public int javaVersion() { return javaVersion; }
    public String entrypoint() { return entrypoint; }
    public String apiVersion() { return apiVersion; }
    public CapabilitiesSection capabilities() { return capabilities; }
    public Map<String, String> adapters() { return Collections.unmodifiableMap(adapters); }
    public DependenciesSection dependencies() { return dependencies; }
    public List<String> conflicts() { return Collections.unmodifiableList(conflicts); }
    public List<String> exclusiveSlots() { return Collections.unmodifiableList(exclusiveSlots); }
    public List<String> exports() { return Collections.unmodifiableList(exports); }
}
