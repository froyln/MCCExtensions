package dev.mccextensions.api.capability;

/**
 * Marker SPI for exclusive engine algorithm replacement providers.
 * Extensions implementing an AlgorithmProvider must declare the matching slot in
 * mccextension.json "exclusiveSlots" and provide vanilla-parity benchmark documentation.
 */
public interface AlgorithmProvider {
    String slotName();
    String algorithmName();
    boolean claimsVanillaParity();
}
