package dev.mccextensions.runtime;

import dev.mccextensions.api.rule.RuleDefinition;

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
 * Lossless parser/writer for Carpet's world/carpet.conf.
 * Preserves unknown/uninstalled extension rules, comments, ordering, and the "locked" directive
 * so removing an extension hides its rules without wiping saved settings on subsequent /carpet setDefault calls.
 */
public final class LosslessCarpetConfStore {

    public static final class ParsedConf {
        private final boolean locked;
        private final List<ConfLine> lines;

        private final boolean bom;

        ParsedConf(boolean locked, List<ConfLine> lines, boolean bom) {
            this.bom = bom;
            this.locked = locked;
            this.lines = lines;
        }

        public boolean isLocked() { return locked; }

        public Map<String, String> activeEntries(Predicate<String> isActiveRule) {
            Map<String, String> out = new LinkedHashMap<>();
            Map<String, String> spellings = new LinkedHashMap<>();
            for (ConfLine line : lines) {
                if (line.key != null && isActiveRule.test(line.key)) {
                    String previous = spellings.put(line.key.toLowerCase(Locale.ENGLISH), line.key);
                    if (previous != null) out.remove(previous);
                    out.put(line.key, line.value);
                }
            }
            return out;
        }

        public Map<String, String> allEntries() {
            return activeEntries(key -> true);
        }
    }

    private static final class ConfLine {
        final String raw;
        final String ending;
        final String key;
        final String value;

        ConfLine(String raw, String ending, String key, String value) {
            this.raw = raw;
            this.ending = ending;
            this.key = key;
            this.value = value;
        }
    }

    public ParsedConf read(Path confFile) throws IOException {
        if (confFile == null || !Files.isRegularFile(confFile)) {
            return new ParsedConf(false, new ArrayList<ConfLine>(), false);
        }
        String text = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(Files.readAllBytes(confFile))).toString();
        boolean bom = text.startsWith("\uFEFF");
        if (bom) text = text.substring(1);
        java.util.regex.Matcher lines = java.util.regex.Pattern.compile("([^\\r\\n]*)(\\r\\n|\\r|\\n|\\z)").matcher(text);
        boolean locked = false;
        List<ConfLine> parsed = new ArrayList<>();
        while (lines.find() && lines.start() < text.length()) {
            String line = lines.group(1);
            String ending = lines.group(2);
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                parsed.add(new ConfLine(line, ending, null, null));
                continue;
            }
            if ("locked".equalsIgnoreCase(trimmed)) {
                locked = true;
                parsed.add(new ConfLine(line, ending, null, null));
                continue;
            }
            String[] fields = trimmed.split("\\s+", 2);
            if (fields.length == 2) {
                parsed.add(new ConfLine(line, ending, fields[0], fields[1]));
            } else {
                parsed.add(new ConfLine(line, ending, null, null));
            }
        }
        return new ParsedConf(locked, parsed, bom);
    }

    public synchronized boolean setEntry(Path confFile, String actualRuleName, String value) throws IOException {
        if (Files.isSymbolicLink(confFile)) confFile = confFile.toRealPath();
        ParsedConf existing = read(confFile);
        if (existing.isLocked()) {
            return false;
        }
        if (!RuleDefinition.canPersistName(actualRuleName)) {
            throw new IOException("Rule name cannot round-trip through carpet.conf");
        }
        if (!RuleDefinition.canPersistValue(value)) {
            throw new IOException("Value cannot round-trip through carpet.conf for " + actualRuleName);
        }
        String targetLower = actualRuleName.toLowerCase(Locale.ENGLISH);
        StringBuilder out = new StringBuilder(existing.bom ? "\uFEFF" : "");
        boolean updated = false;
        for (ConfLine line : existing.lines) {
            if (line.key != null && line.key.toLowerCase(Locale.ENGLISH).equals(targetLower)) {
                if (!updated) {
                    out.append(actualRuleName).append(' ').append(value).append(line.ending);
                    updated = true;
                }
            } else {
                out.append(line.raw).append(line.ending);
            }
        }
        if (!updated) {
            String separator = existing.lines.stream().map(line -> line.ending)
                    .filter(e -> !e.isEmpty()).findFirst().orElse("\n");
            boolean terminated = existing.lines.isEmpty() || !existing.lines.get(existing.lines.size() - 1).ending.isEmpty();
            if (!terminated) out.append(separator);
            out.append(actualRuleName).append(' ').append(value);
            if (terminated) out.append(separator);
        }
        writeAtomic(confFile, out);
        return true;
    }

    public synchronized boolean removeEntry(Path confFile, String ruleName) throws IOException {
        if (Files.isSymbolicLink(confFile)) confFile = confFile.toRealPath();
        ParsedConf existing = read(confFile);
        if (existing.isLocked()) {
            return false;
        }
        String targetLower = ruleName.toLowerCase(Locale.ENGLISH);
        StringBuilder out = new StringBuilder(existing.bom ? "\uFEFF" : "");
        boolean removed = false;
        for (ConfLine line : existing.lines) {
            if (line.key != null && line.key.toLowerCase(Locale.ENGLISH).equals(targetLower)) {
                removed = true;
                continue;
            }
            out.append(line.raw).append(line.ending);
        }
        if (removed) writeAtomic(confFile, out);
        return true;
    }

    private static void writeAtomic(Path confFile, StringBuilder sb) throws IOException {
        Path parent = confFile.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmp = Files.createTempFile(confFile.toAbsolutePath().getParent(), ".carpet-", ".tmp");
        try {
            Files.write(tmp, sb.toString().getBytes(StandardCharsets.UTF_8));
            if (Files.isRegularFile(confFile) && Files.getFileAttributeView(confFile,
                    java.nio.file.attribute.PosixFileAttributeView.class) != null) {
                Files.setPosixFilePermissions(tmp, Files.getPosixFilePermissions(confFile));
            }
            try {
                Files.move(tmp, confFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, confFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
