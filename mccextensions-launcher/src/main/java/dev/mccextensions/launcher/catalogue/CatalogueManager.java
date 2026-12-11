package dev.mccextensions.launcher.catalogue;

import dev.mccextensions.api.ApiVersion;
import dev.mccextensions.api.ExtensionMetadata;
import dev.mccextensions.api.SemVer;
import dev.mccextensions.api.adapter.AdapterConfig;
import dev.mccextensions.launcher.ChildProcessSupervisor;
import dev.mccextensions.launcher.LauncherConfig;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

public final class CatalogueManager {
    public static final SemVer LAUNCHER_VERSION = SemVer.parse("1.0.0");

    private final Path homeDir;
    private final LauncherConfig config;
    private final LockfileStore lockStore = new LockfileStore();

    public CatalogueManager(Path homeDir, LauncherConfig config) {
        this.homeDir = homeDir;
        this.config = config;
    }

    public Path cachedIndexPath() {
        return homeDir.resolve("cache/catalogue.json");
    }

    public Path lockfilePath() {
        return homeDir.resolve("extensions-lock.json");
    }

    public CatalogueIndex refresh() throws IOException {
        CatalogueIndex merged = new CatalogueIndex();
        merged.generatedAt = Instant.now().toString();
        for (String urlStr : config.catalogueUrls) {
            byte[] data = downloadBytes(urlStr);
            CatalogueIndex part = CatalogueIndex.parse(new String(data, StandardCharsets.UTF_8));
            for (CatalogueIndex.Entry e : part.extensions) {
                if (merged.findById(e.id) == null) {
                    merged.extensions.add(e);
                }
            }
        }
        Files.createDirectories(cachedIndexPath().getParent());
        Files.write(cachedIndexPath(), new com.google.gson.GsonBuilder().setPrettyPrinting().create()
                .toJson(merged).getBytes(StandardCharsets.UTF_8));
        return merged;
    }

    public CatalogueIndex loadOrRefresh() throws IOException {
        if (Files.isRegularFile(cachedIndexPath())) {
            return CatalogueIndex.parse(new String(Files.readAllBytes(cachedIndexPath()), StandardCharsets.UTF_8));
        }
        return refresh();
    }

    public List<CatalogueIndex.Entry> search(String query) throws IOException {
        CatalogueIndex idx = loadOrRefresh();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ENGLISH);
        List<CatalogueIndex.Entry> out = new ArrayList<>();
        for (CatalogueIndex.Entry e : idx.extensions) {
            if (q.isEmpty()
                    || (e.id != null && e.id.toLowerCase(Locale.ENGLISH).contains(q))
                    || (e.name != null && e.name.toLowerCase(Locale.ENGLISH).contains(q))
                    || (e.summary != null && e.summary.toLowerCase(Locale.ENGLISH).contains(q))) {
                out.add(e);
            }
        }
        return out;
    }

    public LockfileStore.InstalledRecord install(String spec, boolean forceRunning) throws Exception {
        assertServerNotRunning(forceRunning);
        String id = spec;
        String requestedVersion = null;
        int at = spec.indexOf('@');
        if (at > 0) {
            id = spec.substring(0, at);
            requestedVersion = spec.substring(at + 1);
        }

        CatalogueIndex idx = loadOrRefresh();
        CatalogueIndex.Entry entry = idx.findById(id);
        if (entry == null) {
            throw new IllegalArgumentException("Extension '" + id + "' not found in catalogue");
        }

        ChildProcessSupervisor sup = new ChildProcessSupervisor(homeDir, config, false, true);
        ChildProcessSupervisor.AdapterMatch adapterMatch = sup.selectAdapter(config.resolveServerJar(homeDir));
        String adapterId = adapterMatch == null ? "kisde-carpet-1.12.2" : adapterMatch.adapter.id();
        SemVer adapterVer = SemVer.parse(adapterMatch == null ? "1.0.0" : adapterMatch.adapter.version());
        Map<String, String> prefixedFeatures = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, String> fe : config.builtInFeatures.entrySet()) {
            prefixedFeatures.put("builtIn." + fe.getKey(), fe.getValue());
        }
        AdapterConfig aCfg = new AdapterConfig(config.resolveServerJar(homeDir), config.resolveServerDir(homeDir),
                config.verifyBytecode, config.syncExtensionRulesToClient, false, prefixedFeatures);
        Set<String> caps = adapterMatch == null ? Collections.<String>emptySet() : adapterMatch.adapter.supportedCapabilities(aCfg);

        CatalogueIndex.Release release = selectCompatibleRelease(entry, requestedVersion, adapterId, adapterVer, caps);
        if (release == null) {
            throw new IllegalStateException("No compatible release of '" + id + "' found for API "
                    + ApiVersion.CURRENT + " / adapter " + adapterId + " " + adapterVer);
        }

        // Install required dependencies recursively first
        LockfileStore.Lockfile lf = lockStore.read(lockfilePath());
        if (release.dependencies != null && release.dependencies.required != null) {
            for (Map.Entry<String, String> dep : release.dependencies.required.entrySet()) {
                if (!lf.installed.containsKey(dep.getKey())) {
                    install(dep.getKey(), forceRunning);
                }
            }
        }

        Path cacheDir = homeDir.resolve("cache/downloads");
        Files.createDirectories(cacheDir);
        String jarName = id + "-" + release.version + ".jar";
        Path tmpFile = cacheDir.resolve(jarName + ".tmp");
        byte[] jarBytes = downloadBytes(release.downloadUrl);
        Files.write(tmpFile, jarBytes);

        String actualSha = sha256(jarBytes);
        if (release.sha256 != null && !release.sha256.isEmpty() && !release.sha256.equalsIgnoreCase(actualSha)) {
            Files.deleteIfExists(tmpFile);
            throw new SecurityException("SHA-256 mismatch for " + jarName
                    + ": expected " + release.sha256 + ", got " + actualSha);
        }

        verifyExtensionJarQuick(tmpFile, id, release.version);

        Path extDir = config.resolveExtensionsDir(homeDir);
        Files.createDirectories(extDir);

        // Move any existing version of this extension to rollback/
        lf = lockStore.read(lockfilePath());
        LockfileStore.InstalledRecord existing = lf.installed.get(id);
        if (existing != null && existing.jarFileName != null) {
            Path oldJar = extDir.resolve(existing.jarFileName);
            if (Files.isRegularFile(oldJar)) {
                Path rollbackDir = homeDir.resolve("rollback").resolve(id);
                Files.createDirectories(rollbackDir);
                Files.move(oldJar, rollbackDir.resolve(existing.jarFileName), StandardCopyOption.REPLACE_EXISTING);
            }
        }

        Path dest = extDir.resolve(jarName);
        Files.move(tmpFile, dest, StandardCopyOption.REPLACE_EXISTING);

        LockfileStore.InstalledRecord rec = new LockfileStore.InstalledRecord();
        rec.id = id;
        rec.version = release.version;
        rec.jarFileName = jarName;
        rec.sha256 = actualSha;
        rec.sourceUrl = release.downloadUrl;
        rec.installedAt = Instant.now().toString();
        lf.installed.put(id, rec);
        lockStore.write(lockfilePath(), lf);
        return rec;
    }

    public boolean remove(String id, boolean forceRunning) throws IOException {
        assertServerNotRunning(forceRunning);
        LockfileStore.Lockfile lf = lockStore.read(lockfilePath());
        LockfileStore.InstalledRecord rec = lf.installed.remove(id);
        if (rec == null) {
            return false;
        }
        Path jar = config.resolveExtensionsDir(homeDir).resolve(rec.jarFileName);
        if (Files.isRegularFile(jar)) {
            Path rollbackDir = homeDir.resolve("rollback").resolve(id);
            Files.createDirectories(rollbackDir);
            Files.move(jar, rollbackDir.resolve(rec.jarFileName), StandardCopyOption.REPLACE_EXISTING);
        }
        lockStore.write(lockfilePath(), lf);
        return true;
    }

    public LockfileStore.InstalledRecord rollback(String id, String versionOrNull, boolean forceRunning) throws IOException {
        assertServerNotRunning(forceRunning);
        Path rollbackDir = homeDir.resolve("rollback").resolve(id);
        if (!Files.isDirectory(rollbackDir)) {
            throw new IllegalStateException("No rollback versions available for '" + id + "'");
        }
        List<Path> candidates = new ArrayList<>();
        try (java.util.stream.Stream<Path> s = Files.list(rollbackDir)) {
            s.filter(p -> p.getFileName().toString().endsWith(".jar"))
             .sorted(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed())
             .forEach(candidates::add);
        }
        Path chosen = null;
        if (versionOrNull != null) {
            String target = id + "-" + versionOrNull + ".jar";
            for (Path p : candidates) {
                if (p.getFileName().toString().equals(target)) {
                    chosen = p;
                    break;
                }
            }
        } else if (!candidates.isEmpty()) {
            chosen = candidates.get(0);
        }
        if (chosen == null) {
            throw new IllegalStateException("Requested rollback version not found for '" + id + "'");
        }

        Path extDir = config.resolveExtensionsDir(homeDir);
        Files.createDirectories(extDir);
        LockfileStore.Lockfile lf = lockStore.read(lockfilePath());
        LockfileStore.InstalledRecord cur = lf.installed.get(id);
        if (cur != null && cur.jarFileName != null) {
            Path curJar = extDir.resolve(cur.jarFileName);
            if (Files.isRegularFile(curJar)) {
                Files.move(curJar, rollbackDir.resolve(cur.jarFileName), StandardCopyOption.REPLACE_EXISTING);
            }
        }

        String fileName = chosen.getFileName().toString();
        Path dest = extDir.resolve(fileName);
        Files.move(chosen, dest, StandardCopyOption.REPLACE_EXISTING);

        ExtensionMetadata meta = readMetadata(dest);
        LockfileStore.InstalledRecord rec = new LockfileStore.InstalledRecord();
        rec.id = meta.id();
        rec.version = meta.version();
        rec.jarFileName = fileName;
        rec.sha256 = sha256(Files.readAllBytes(dest));
        rec.sourceUrl = "rollback";
        rec.installedAt = Instant.now().toString();
        lf.installed.put(rec.id, rec);
        lockStore.write(lockfilePath(), lf);
        return rec;
    }

    private CatalogueIndex.Release selectCompatibleRelease(CatalogueIndex.Entry entry, String reqVersion,
                                                           String adapterId, SemVer adapterVer, Set<String> caps) {
        List<CatalogueIndex.Release> sorted = new ArrayList<>(entry.releases);
        sorted.sort((a, b) -> SemVer.parse(b.version).compareTo(SemVer.parse(a.version)));
        for (CatalogueIndex.Release r : sorted) {
            if (r.yanked) continue;
            if (reqVersion != null && !reqVersion.equals(r.version)) continue;
            if (!ApiVersion.CURRENT_SEMVER.satisfies(r.apiVersion)) continue;
            if (r.minLauncherVersion != null && !r.minLauncherVersion.isEmpty()
                    && LAUNCHER_VERSION.compareTo(SemVer.parse(r.minLauncherVersion)) < 0) continue;
            if (r.adapters != null && !r.adapters.isEmpty()) {
                String range = r.adapters.get(adapterId);
                if (range == null || !adapterVer.satisfies(range)) continue;
            }
            if (r.capabilities != null && r.capabilities.required != null && !caps.isEmpty()) {
                boolean allPresent = true;
                for (String c : r.capabilities.required) {
                    if (!caps.contains(c)) {
                        allPresent = false;
                        break;
                    }
                }
                if (!allPresent) continue;
            }
            return r;
        }
        return null;
    }

    private void assertServerNotRunning(boolean force) {
        if (!force && Files.isRegularFile(homeDir.resolve("cache/server.lock"))) {
            throw new IllegalStateException("Server appears to be running (cache/server.lock exists). "
                    + "Stop the server before modifying extensions/, or pass --force.");
        }
    }

    public static ExtensionMetadata readMetadata(Path jar) throws IOException {
        try (JarFile jf = new JarFile(jar.toFile())) {
            JarEntry entry = jf.getJarEntry("mccextension.json");
            if (entry == null) throw new IllegalArgumentException("Missing mccextension.json in " + jar.getFileName());
            try (InputStream is = jf.getInputStream(entry)) {
                return ExtensionMetadata.parse(is);
            }
        }
    }

    public static void verifyExtensionJarQuick(Path jar, String expectedId, String expectedVersion) throws IOException {
        ExtensionMetadata meta = readMetadata(jar);
        if (expectedId != null && !expectedId.equals(meta.id())) {
            throw new IllegalStateException("JAR metadata id '" + meta.id() + "' != expected '" + expectedId + "'");
        }
        if (expectedVersion != null && !expectedVersion.equals(meta.version())) {
            throw new IllegalStateException("JAR metadata version '" + meta.version() + "' != expected '" + expectedVersion + "'");
        }
        try (JarFile jf = new JarFile(jar.toFile())) {
            Enumeration<JarEntry> entries = jf.entries();
            while (entries.hasMoreElements()) {
                JarEntry e = entries.nextElement();
                if (e.getName().endsWith(".class") && !"module-info.class".equals(e.getName())) {
                    byte[] hdr = new byte[8];
                    try (InputStream is = jf.getInputStream(e)) {
                        if (is.read(hdr) == 8) {
                            int major = ((hdr[6] & 0xFF) << 8) | (hdr[7] & 0xFF);
                            if (major > 52) {
                                throw new IllegalStateException("Extension class " + e.getName() + " targets Java > 8 (major " + major + ")");
                            }
                        }
                    }
                }
            }
        }
    }

    private static byte[] downloadBytes(String urlStr) throws IOException {
        URL url = new URL(urlStr);
        if ("file".equalsIgnoreCase(url.getProtocol())) {
            try (InputStream is = url.openStream()) {
                return readAll(is);
            }
        }
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "MCCExtensions-Launcher/1.0.0");
        int code = conn.getResponseCode();
        if (code >= 400) {
            throw new IOException("HTTP " + code + " fetching " + urlStr);
        }
        try (InputStream is = conn.getInputStream()) {
            return readAll(is);
        }
    }

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int r;
        while ((r = is.read(buf)) != -1) out.write(buf, 0, r);
        return out.toByteArray();
    }

    private static String sha256(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
