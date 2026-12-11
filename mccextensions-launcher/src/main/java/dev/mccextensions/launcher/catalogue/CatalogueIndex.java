package dev.mccextensions.launcher.catalogue;

import com.google.gson.Gson;

import java.io.Reader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class CatalogueIndex {
    public int schemaVersion = 1;
    public String generatedAt = "";
    public List<Entry> extensions = new ArrayList<>();

    public static final class Entry {
        public String id;
        public String name;
        public String summary = "";
        public List<String> categories = new ArrayList<>();
        public List<String> authors = new ArrayList<>();
        public String repository = "";
        public String license = "";
        public List<Release> releases = new ArrayList<>();
    }

    public static final class Release {
        public String version;
        public String publishedAt = "";
        public String downloadUrl;
        public String sha256;
        public long sizeBytes;
        public String apiVersion = "^1.0.0";
        public String minLauncherVersion = "1.0.0";
        public Map<String, String> adapters = new LinkedHashMap<>();
        public Capabilities capabilities = new Capabilities();
        public Dependencies dependencies = new Dependencies();
        public List<String> conflicts = new ArrayList<>();
        public boolean yanked = false;
    }

    public static final class Capabilities {
        public List<String> required = new ArrayList<>();
        public List<String> optional = new ArrayList<>();
    }

    public static final class Dependencies {
        public Map<String, String> required = new LinkedHashMap<>();
        public Map<String, String> optional = new LinkedHashMap<>();
    }

    public static CatalogueIndex parse(Reader reader) {
        CatalogueIndex idx = new Gson().fromJson(reader, CatalogueIndex.class);
        return idx == null ? new CatalogueIndex() : idx;
    }

    public static CatalogueIndex parse(String json) {
        CatalogueIndex idx = new Gson().fromJson(json, CatalogueIndex.class);
        return idx == null ? new CatalogueIndex() : idx;
    }

    public Entry findById(String id) {
        for (Entry e : extensions) {
            if (e.id != null && e.id.equalsIgnoreCase(id)) {
                return e;
            }
        }
        return null;
    }
}
