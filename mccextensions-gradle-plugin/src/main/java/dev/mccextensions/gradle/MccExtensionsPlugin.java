package dev.mccextensions.gradle;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.bundling.Jar;

import java.io.File;

public class MccExtensionsPlugin implements Plugin<Project> {
    @Override
    public void apply(Project project) {
        MccExtensionsPluginExtension ext = project.getExtensions()
                .create("mccextensions", MccExtensionsPluginExtension.class);

        if (project.hasProperty("mccextensionsLauncherJar")) {
            ext.getLauncherJar().set(new File(String.valueOf(project.property("mccextensionsLauncherJar"))));
        }
        if (project.hasProperty("mccextensionsServerJar")) {
            ext.getServerJar().set(new File(String.valueOf(project.property("mccextensionsServerJar"))));
        } else if (project.hasProperty("kisdeJar")) {
            ext.getServerJar().set(new File(String.valueOf(project.property("kisdeJar"))));
        }
        if (project.hasProperty("debug")) {
            ext.getDebug().set(Boolean.parseBoolean(String.valueOf(project.property("debug"))));
        }

        TaskProvider<VerifyExtensionJarTask> verifyTask = project.getTasks().register("verifyExtensionJar", VerifyExtensionJarTask.class, task -> {
            task.setGroup("verification");
            task.setDescription("Validates Java 8 bytecode, mccextension.json, forbidden packages, and emits SHA-256.");
            task.getExtensionJar().convention(project.getTasks().named("jar", Jar.class).flatMap(Jar::getArchiveFile));
            task.getChecksumFile().convention(project.getLayout().file(task.getExtensionJar().map(jar ->
                    new File(jar.getAsFile().getAbsolutePath() + ".sha256"))));
        });

        project.getTasks().register("runDevServer", RunDevServerTask.class, task -> {
            task.setGroup("mccextensions");
            task.setDescription("Launches a disposable dev server with this extension loaded.");
            task.dependsOn(verifyTask);
            task.getExtensionJar().convention(verifyTask.flatMap(VerifyExtensionJarTask::getExtensionJar));
            task.getLauncherJar().convention(ext.getLauncherJar());
            task.getServerJar().convention(ext.getServerJar());
            task.getJava8Executable().convention(ext.getJava8Executable());
            task.getDebug().convention(ext.getDebug());
            task.getDebugPort().convention(ext.getDebugPort());
            task.getDevServerDir().convention(project.getLayout().getProjectDirectory().dir(".dev-server"));
        });
    }
}
