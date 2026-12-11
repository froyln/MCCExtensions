package dev.mccextensions.launcher.catalogue;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

public final class LockfileStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final class Lockfile {
        public int schemaVersion = 1;
        public Map<String, InstalledRecord> installed = new LinkedHashMap<>();
    }

    public static final class InstalledRecord {
        public String id;
        public String version;
        public String jarFileName;
        public String sha256;
        public String sourceUrl;
        public String installedAt;
    }

    public Lockfile read(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            return new Lockfile();
        }
        String json = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        Lockfile lf = GSON.fromJson(json, Lockfile.class);
        if (lf == null) lf = new Lockfile();
        if (lf.installed == null) lf.installed = new LinkedHashMap<>();
        return lf;
    }

    public void write(Path file, Lockfile lockfile) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, GSON.toJson(lockfile).getBytes(StandardCharsets.UTF_8));
    }
}
