package dev.mccextensions.api;

import java.nio.file.Path;

public interface WorldContext {
    String levelName();
    Path worldDirectory();
    int dimensionCount();
}
