package dev.mccextensions.gradle;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.TaskAction;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

public abstract class RunDevServerTask extends DefaultTask {
    public RunDevServerTask() {
        getOutputs().upToDateWhen(task -> false);
    }

    @InputFile
    public abstract RegularFileProperty getExtensionJar();

    @InputFile
    @Optional
    public abstract RegularFileProperty getLauncherJar();

    @InputFile
    @Optional
    public abstract RegularFileProperty getServerJar();

    @Input
    public abstract Property<String> getJava8Executable();

    @Input
    public abstract Property<Boolean> getDebug();

    @Input
    public abstract Property<Integer> getDebugPort();

    @OutputDirectory
    public abstract DirectoryProperty getDevServerDir();

    @TaskAction
    public void run() throws Exception {
        if (!getLauncherJar().isPresent() || !getServerJar().isPresent()) {
            throw new GradleException("Configure mccextensions { launcherJar = ...; serverJar = ... } or pass -PmccextensionsLauncherJar and -PmccextensionsServerJar");
        }
        File launcher = getLauncherJar().get().getAsFile();
        File server = getServerJar().get().getAsFile();
        File extJar = getExtensionJar().get().getAsFile();

        Path root = getDevServerDir().get().getAsFile().toPath();
        Path home = root.resolve("mccextensions");
        Path serverDir = root.resolve("server");
        Path extensionsDir = home.resolve("extensions");
        Files.createDirectories(extensionsDir);
        Files.createDirectories(serverDir);

        Path eula = serverDir.resolve("eula.txt");
        if (!Files.exists(eula)) {
            Files.write(eula, "eula=false\n".getBytes(StandardCharsets.UTF_8), java.nio.file.StandardOpenOption.CREATE_NEW);
        }
        java.util.Properties terms = new java.util.Properties();
        try (java.io.InputStream in = Files.newInputStream(eula)) {
            terms.load(in);
        }
        if (!Boolean.parseBoolean(terms.getProperty("eula"))) {
            throw new GradleException("Review the Minecraft EULA at https://aka.ms/MinecraftEULA and set eula=true in "
                    + eula + " only if you agree.");
        }

        installExtension(home, extJar);

        String extraJvm = getDebug().get()
                ? "    - \"-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=" + getDebugPort().get() + "\"\n"
                : "";
        String configYml = "schemaVersion: 1\n"
                + "server:\n"
                + "  directory: " + yamlString(serverDir.toAbsolutePath()) + "\n"
                + "  jar: " + yamlString(server.getAbsolutePath()) + "\n"
                + "  args: [\"nogui\"]\n"
                + "jvm:\n"
                + "  javaExecutable: " + yamlString(getJava8Executable().get()) + "\n"
                + "  minMemory: \"512M\"\n"
                + "  maxMemory: \"1G\"\n"
                + (extraJvm.isEmpty() ? "  extraArgs: []\n" : "  extraArgs:\n" + extraJvm)
                + "adapter:\n"
                + "  id: \"auto\"\n"
                + "  strictVerification: true\n"
                + "  verifyBytecode: true\n"
                + "extensions:\n"
                + "  directory: \"extensions\"\n"
                + "  configDirectory: \"config\"\n"
                + "  failurePolicy: \"fail-fast\"\n";
        if (!updateConfig(home, configYml)) {
            getLogger().lifecycle("Using existing custom config.yml. Generated JVM and server settings are disabled.");
        }

        List<String> cmd = new ArrayList<>();
        cmd.add(getJava8Executable().get());
        cmd.add("-jar");
        cmd.add(launcher.getAbsolutePath());
        cmd.add("run");
        cmd.add("--home");
        cmd.add(home.toAbsolutePath().toString());

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(home.toFile());
        pb.inheritIO();
        int exit = pb.start().waitFor();
        if (exit != 0) {
            throw new GradleException("Dev server exited with non-zero code: " + exit);
        }
    }

    static boolean updateConfig(Path home, String yaml) throws Exception {
        Path config = home.resolve("config.yml");
        Path marker = home.resolve(".dev-config.sha256");
        if (Files.exists(config) && (!Files.isRegularFile(marker)
                || !VerifyExtensionJarTask.sha256(config.toFile()).equals(
                        new String(Files.readAllBytes(marker), StandardCharsets.UTF_8)))) {
            return false;
        }
        Files.write(config, yaml.getBytes(StandardCharsets.UTF_8));
        Files.write(marker, VerifyExtensionJarTask.sha256(config.toFile()).getBytes(StandardCharsets.UTF_8));
        return true;
    }

    static void installExtension(Path home, File extJar) throws Exception {
        Path extensions = home.resolve("extensions");
        Path marker = home.resolve(".dev-extension");
        Path target = extensions.resolve(extJar.getName());
        List<String> record = Files.isRegularFile(marker)
                ? Files.readAllLines(marker, StandardCharsets.UTF_8) : java.util.Collections.emptyList();
        String previous = record.isEmpty() ? "" : record.get(0);
        String digest = VerifyExtensionJarTask.sha256(extJar);
        if (Files.exists(target)) {
            String installed = VerifyExtensionJarTask.sha256(target.toFile());
            boolean owned = previous.equals(extJar.getName()) && record.size() == 2 && installed.equals(record.get(1));
            if (!owned && !installed.equals(digest)) {
                throw new GradleException("Refusing to replace an unmanaged extension: " + target);
            }
            if (!installed.equals(digest)) Files.copy(extJar.toPath(), target, StandardCopyOption.REPLACE_EXISTING);
        } else {
            Files.copy(extJar.toPath(), target);
        }
        Path stale = extensions.resolve(previous).normalize();
        if (extensions.equals(stale.getParent()) && previous.endsWith(".jar") && !target.equals(stale)) {
            if (record.size() == 2 && Files.isRegularFile(stale)
                    && VerifyExtensionJarTask.sha256(stale.toFile()).equals(record.get(1))) {
                Files.delete(stale);
            }
        }
        Files.write(marker, java.util.Arrays.asList(extJar.getName(), digest), StandardCharsets.UTF_8);
    }

    static String yamlString(Object value) {
        return new com.google.gson.Gson().toJson(value.toString());
    }
}
