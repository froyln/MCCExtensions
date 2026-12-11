package dev.mccextensions.gradle;

import org.gradle.api.provider.Property;
import org.gradle.api.file.RegularFileProperty;

public abstract class MccExtensionsPluginExtension {
    public abstract RegularFileProperty getLauncherJar();
    public abstract RegularFileProperty getServerJar();
    public abstract Property<String> getJava8Executable();
    public abstract Property<Boolean> getDebug();
    public abstract Property<Integer> getDebugPort();

    public MccExtensionsPluginExtension() {
        getJava8Executable().convention("/usr/lib/jvm/java-8-openjdk/bin/java");
        getDebug().convention(false);
        getDebugPort().convention(5005);
    }
}
