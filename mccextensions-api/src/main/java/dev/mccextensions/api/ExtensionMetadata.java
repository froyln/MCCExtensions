package dev.mccextensions.api;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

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
    public static final Pattern ID_PATTERN = Pattern.compile("^[a-z][a-z0-9_-]{1,47}$");
    private static final Gson GSON = new GsonBuilder().create();

    private int schemaVersion = 1;
    private String id;
    private String name;
    private String version;
    private String description = "";
    private List<String> authors = new ArrayList<>();
    private String license = "";
    private int javaVersion = 8;
    private String entrypoint;
    private String apiVersion;
    private CapabilitiesSection capabilities = new CapabilitiesSection();
    private Map<String, String> adapters = new LinkedHashMap<>();
    private DependenciesSection dependencies = new DependenciesSection();
    private List<String> conflicts = new ArrayList<>();
    private List<String> exclusiveSlots = new ArrayList<>();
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
            ExtensionMetadata meta = GSON.fromJson(reader, ExtensionMetadata.class);
            if (meta == null) {
                throw new IllegalArgumentException("Empty mccextension.json");
            }
            meta.validate();
            return meta;
        } catch (JsonParseException e) {
            throw new IllegalArgumentException("Invalid mccextension.json: " + e.getMessage(), e);
        }
    }

    public static ExtensionMetadata parse(String json) {
        try {
            ExtensionMetadata meta = GSON.fromJson(json, ExtensionMetadata.class);
            if (meta == null) {
                throw new IllegalArgumentException("Empty mccextension.json");
            }
            meta.validate();
            return meta;
        } catch (JsonParseException e) {
            throw new IllegalArgumentException("Invalid mccextension.json: " + e.getMessage(), e);
        }
    }

    public void validate() {
        if (schemaVersion != 1) {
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
        if (apiVersion == null || apiVersion.trim().isEmpty()) {
            throw new IllegalArgumentException("Extension '" + id + "' missing apiVersion");
        }
        if (javaVersion != 8) {
            throw new IllegalArgumentException("Extension '" + id + "' must target javaVersion 8, got " + javaVersion);
        }
        if (capabilities == null) capabilities = new CapabilitiesSection();
        if (dependencies == null) dependencies = new DependenciesSection();
        if (adapters == null) adapters = new LinkedHashMap<>();
        if (conflicts == null) conflicts = new ArrayList<>();
        if (exclusiveSlots == null) exclusiveSlots = new ArrayList<>();
        if (authors == null) authors = new ArrayList<>();
        if (exports == null) exports = new ArrayList<>();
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
