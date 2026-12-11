package dev.mccextensions.api.adapter;

public interface PatchContext {
    void recordHookHit(String hookId);
    void fail(String hookId, String message);
    boolean verifyBytecode();
}
