package dev.mccextensions.api.capability;

import java.util.Optional;
import java.util.Set;

public interface CapabilityRegistry {
    boolean has(String capabilityName);
    <T> Optional<T> get(Class<T> capabilityType);
    Set<String> supportedNames();
}
