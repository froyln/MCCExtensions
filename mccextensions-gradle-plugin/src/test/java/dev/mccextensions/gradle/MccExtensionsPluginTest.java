package dev.mccextensions.gradle;

import org.junit.Test;
import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import java.io.File;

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
}
