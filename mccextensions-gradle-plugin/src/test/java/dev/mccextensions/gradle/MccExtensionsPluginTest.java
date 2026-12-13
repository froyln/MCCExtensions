package dev.mccextensions.gradle;

import org.junit.Test;
import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.*;

public class MccExtensionsPluginTest {

    @Test
    public void serverJarPropertyTakesPrecedence() throws Exception {
        Project project = ProjectBuilder.builder().build();
        project.getExtensions().getExtraProperties().set("kisdeJar", new File(project.getProjectDir(), "legacy.jar"));
        File server = new File(project.getProjectDir(), "server.jar");
        project.getExtensions().getExtraProperties().set("mccextensionsServerJar", server);
        project.getPluginManager().apply(MccExtensionsPlugin.class);
        assertEquals(server, project.getExtensions().getByType(MccExtensionsPluginExtension.class)
                .getServerJar().getAsFile().get());
    }

    @Test
    public void checksumTracksActualJarName() throws Exception {
        Project project = ProjectBuilder.builder().build();
        project.getPluginManager().apply("java");
        project.getPluginManager().apply(MccExtensionsPlugin.class);
        VerifyExtensionJarTask verify = (VerifyExtensionJarTask) project.getTasks().getByName("verifyExtensionJar");
        File jar = project.getLayout().getBuildDirectory().file("dist/demo-1.2.3.jar").get().getAsFile();
        verify.getExtensionJar().set(jar);
        java.nio.file.Files.createDirectories(jar.getParentFile().toPath());
        java.nio.file.Files.createFile(jar.toPath());
        File checksum = new File(jar.getPath() + ".sha256");
        java.nio.file.Files.createFile(checksum.toPath());
        assertThrows(org.gradle.api.GradleException.class, verify::verify);
        assertFalse(checksum.exists());
        assertEquals(new File(jar.getPath() + ".sha256"), verify.getChecksumFile().getAsFile().get());
    }

    @Test
    public void preservesUnmanagedTarget() throws Exception {
        Path home = ProjectBuilder.builder().build().getProjectDir().toPath();
        Path jar = Files.write(home.resolve("demo.jar"), new byte[]{1});
        Path target = Files.createDirectories(home.resolve("extensions")).resolve("demo.jar");
        Files.write(target, new byte[]{2});
        assertThrows(org.gradle.api.GradleException.class, () -> RunDevServerTask.installExtension(home, jar.toFile()));
        assertArrayEquals(new byte[]{2}, Files.readAllBytes(target));
    }

    @Test
    public void retainsModifiedPreviousVersion() throws Exception {
        Path home = ProjectBuilder.builder().build().getProjectDir().toPath();
        Path extensions = Files.createDirectories(home.resolve("extensions"));
        Path jar = Files.write(home.resolve("one.jar"), new byte[]{1});
        RunDevServerTask.installExtension(home, jar.toFile());
        Files.write(extensions.resolve("one.jar"), new byte[]{2});
        RunDevServerTask.installExtension(home, Files.move(jar, home.resolve("two.jar")).toFile());
        assertArrayEquals(new byte[]{2}, Files.readAllBytes(extensions.resolve("one.jar")));
        assertTrue(Files.exists(extensions.resolve("two.jar")));
    }

    @Test
    public void regeneratesOnlyUneditedConfiguration() throws Exception {
        Path home = ProjectBuilder.builder().build().getProjectDir().toPath();
        assertTrue(RunDevServerTask.updateConfig(home, "first"));
        assertTrue(RunDevServerTask.updateConfig(home, "second"));
        Files.write(home.resolve("config.yml"), new byte[]{1});
        assertFalse(RunDevServerTask.updateConfig(home, "third"));
        assertArrayEquals(new byte[]{1}, Files.readAllBytes(home.resolve("config.yml")));
    }
}
