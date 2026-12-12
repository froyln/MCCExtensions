package dev.mccextensions.runtime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Lossless parser/writer for Kisde-Carpet's world/carpet.conf.
 * Preserves unknown/uninstalled extension rules, comments, ordering, and the "locked" directive
 * so removing an extension hides its rules without wiping saved settings on subsequent /carpet setDefault calls.
 */
public final class LosslessCarpetConfStore {

    public static final class ParsedConf {
        private final boolean locked;
        private final List<ConfLine> lines;

        ParsedConf(boolean locked, List<ConfLine> lines) {
            this.locked = locked;
            this.lines = lines;
        }

        public boolean isLocked() { return locked; }

        public Map<String, String> activeEntries(Predicate<String> isActiveRule) {
            Map<String, String> out = new LinkedHashMap<>();
            for (ConfLine line : lines) {
                if (line.key != null && isActiveRule.test(line.key)) {
                    out.put(line.key, line.value);
                }
            }
            return out;
        }

        public Map<String, String> allEntries() {
            Map<String, String> out = new LinkedHashMap<>();
            for (ConfLine line : lines) {
                if (line.key != null) {
                    out.put(line.key, line.value);
                }
            }
            return out;
        }
    }

    private static final class ConfLine {
        final String raw;
        final String key;
        final String value;

        ConfLine(String raw, String key, String value) {
            this.raw = raw;
            this.key = key;
            this.value = value;
        }
    }

    public ParsedConf read(Path confFile) throws IOException {
        if (confFile == null || !Files.isRegularFile(confFile)) {
            return new ParsedConf(false, new ArrayList<ConfLine>());
        }
        List<String> rawLines = Files.readAllLines(confFile, StandardCharsets.UTF_8);
        boolean locked = false;
        List<ConfLine> parsed = new ArrayList<>();
        for (String line : rawLines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                parsed.add(new ConfLine(line, null, null));
                continue;
            }
            if ("locked".equalsIgnoreCase(trimmed)) {
                locked = true;
                parsed.add(new ConfLine(line, null, null));
                continue;
            }
            String[] fields = trimmed.split("\\s+", 2);
            if (fields.length == 2) {
                parsed.add(new ConfLine(line, fields[0], fields[1]));
            } else {
                parsed.add(new ConfLine(line, null, null));
            }
        }
        return new ParsedConf(locked, parsed);
    }

    public synchronized boolean setEntry(Path confFile, String actualRuleName, String value) throws IOException {
        ParsedConf existing = read(confFile);
        if (existing.isLocked()) {
            return false;
        }
        if (value == null || value.isEmpty() || !value.equals(value.trim())
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            throw new IOException("Value cannot round-trip through carpet.conf for " + actualRuleName);
        }
        String targetLower = actualRuleName.toLowerCase(Locale.ENGLISH);
        List<String> outLines = new ArrayList<>();
        boolean updated = false;
        for (ConfLine line : existing.lines) {
            if (line.key != null && line.key.toLowerCase(Locale.ENGLISH).equals(targetLower)) {
                if (!updated) {
                    outLines.add(actualRuleName + " " + value);
                    updated = true;
                }
            } else {
                outLines.add(line.raw);
            }
        }
        if (!updated) {
            outLines.add(actualRuleName + " " + value);
        }
        writeAtomic(confFile, outLines);
        return true;
    }

    public synchronized boolean removeEntry(Path confFile, String ruleName) throws IOException {
        ParsedConf existing = read(confFile);
        if (existing.isLocked()) {
            return false;
        }
        String targetLower = ruleName.toLowerCase(Locale.ENGLISH);
        List<String> outLines = new ArrayList<>();
        for (ConfLine line : existing.lines) {
            if (line.key != null && line.key.toLowerCase(Locale.ENGLISH).equals(targetLower)) {
                continue;
            }
            outLines.add(line.raw);
        }
        writeAtomic(confFile, outLines);
        return true;
    }

    private static void writeAtomic(Path confFile, List<String> lines) throws IOException {
        Path parent = confFile.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        StringBuilder sb = new StringBuilder();
        for (String l : lines) {
            sb.append(l).append('\n');
        }
        Path tmp = confFile.resolveSibling(confFile.getFileName().toString() + ".tmp");
        Files.write(tmp, sb.toString().getBytes(StandardCharsets.UTF_8));
        try {
            Files.move(tmp, confFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, confFile, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
