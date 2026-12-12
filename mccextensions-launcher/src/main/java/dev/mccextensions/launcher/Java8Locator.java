package dev.mccextensions.launcher;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Java8Locator {
    private static final Pattern VERSION_PATTERN = Pattern.compile("version \"([^\"]+)\"");

    private Java8Locator() {}

    public static String resolveJava8(String configured, boolean allowUnsupported) {
        List<String> candidates = new ArrayList<>();
        if (configured != null && !configured.trim().isEmpty() && !"auto".equalsIgnoreCase(configured.trim())) {
            candidates.add(configured.trim());
        } else {
            String java8Env = System.getenv("JAVA8_HOME");
            if (java8Env != null && !java8Env.isEmpty()) {
                candidates.add(Paths.get(java8Env, "bin", "java").toString());
            }
            candidates.add("/usr/lib/jvm/java-8-openjdk/bin/java");
            candidates.add("/usr/lib/jvm/java-8-openjdk-amd64/bin/java");
            candidates.add("/usr/lib/jvm/temurin-8-jdk/bin/java");
            candidates.add(Paths.get(System.getProperty("java.home"), "bin", "java").toString());
            candidates.add("java");
        }

        StringBuilder diagnostics = new StringBuilder();
        for (String candidate : candidates) {
            if (candidate.contains("/") || candidate.contains("\\")) {
                Path p = Paths.get(candidate);
                if (!Files.isExecutable(p)) continue;
                candidate = p.toAbsolutePath().toString();
            }
            String version = detectVersion(candidate);
            if (version == null) continue;
            if (version.startsWith("1.8.") || allowUnsupported) {
                return candidate;
            }
            diagnostics.append("  - ").append(candidate).append(" -> Java ").append(version).append('\n');
        }

        throw new IllegalStateException(
                "Java 8 is required to run Kisde-Carpet 1.12.2, but no Java 8 binary was found.\n"
                        + "Set jvm.javaExecutable in config.yml (e.g. /usr/lib/jvm/java-8-openjdk/bin/java).\n"
                        + (diagnostics.length() > 0 ? "Detected non-Java-8 candidates:\n" + diagnostics : ""));
    }

    public static String detectVersion(String javaBin) {
        try {
            Process p = new ProcessBuilder(javaBin, "-version").redirectErrorStream(true).start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    Matcher m = VERSION_PATTERN.matcher(line);
                    if (m.find()) {
                        p.waitFor();
                        return m.group(1);
                    }
                }
            }
            p.waitFor();
        } catch (Exception ignored) {
        }
        return null;
    }
}
