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

        // Clean stale extension JARs and copy freshly built extension
        Path marker = home.resolve(".dev-extension");
        Path target = extensionsDir.resolve(extJar.getName());
        Files.copy(extJar.toPath(), target, StandardCopyOption.REPLACE_EXISTING);
        if (Files.isRegularFile(marker)) {
            String previous = new String(Files.readAllBytes(marker), StandardCharsets.UTF_8);
            Path stale = extensionsDir.resolve(previous).normalize();
            if (extensionsDir.equals(stale.getParent()) && previous.endsWith(".jar") && !target.equals(stale)) {
                Files.deleteIfExists(stale);
            }
        }
        Files.write(marker, extJar.getName().getBytes(StandardCharsets.UTF_8));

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
        Files.write(home.resolve("config.yml"), configYml.getBytes(StandardCharsets.UTF_8));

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

    static String yamlString(Object value) {
        return new com.google.gson.Gson().toJson(value.toString());
    }
}
