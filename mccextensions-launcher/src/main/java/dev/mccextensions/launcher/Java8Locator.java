package dev.mccextensions.launcher;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Java8Locator {
    private static final Pattern VERSION_PATTERN = Pattern.compile("version \"([^\"]+)\"");

    private Java8Locator() {}

    public static String resolveJava8(String configured, boolean allowUnsupported) {
        return locate(configured, allowUnsupported).executable;
    }

    static final class Installation {
        final String executable;
        final String version;

        Installation(String executable, String version) {
            this.executable = executable;
            this.version = version;
        }
    }

    static Installation locate(String configured, boolean allowUnsupported) {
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
                return new Installation(candidate, version);
            }
            diagnostics.append("  - ").append(candidate).append(" -> Java ").append(version).append('\n');
        }

        throw new IllegalStateException(
                "No Java 8 binary was found for the managed server JVM.\n"
                        + "Set jvm.javaExecutable in config.yml (e.g. /usr/lib/jvm/java-8-openjdk/bin/java).\n"
                        + (diagnostics.length() > 0 ? "Detected non-Java-8 candidates:\n" + diagnostics : ""));
    }

    public static String detectVersion(String javaBin) {
        return detectVersion(javaBin, 5000);
    }

    static String detectVersion(String javaBin, long timeoutMillis) {
        Process process = null;
        try {
            process = new ProcessBuilder(javaBin, "-version").redirectErrorStream(true).start();
            Process probe = process;
            FutureTask<String> output = new FutureTask<>(() -> {
                String version = null;
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(probe.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        Matcher match = VERSION_PATTERN.matcher(line);
                        if (version == null && match.find()) version = match.group(1);
                    }
                }
                return probe.waitFor() == 0 ? version : null;
            });
            Thread reader = new Thread(output, "MCCExtensions-JavaVersion");
            reader.setDaemon(true);
            reader.start();
            return output.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (java.io.IOException | java.util.concurrent.ExecutionException
                | java.util.concurrent.TimeoutException failed) {
            return null;
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
        }
        return null;
    }
}
