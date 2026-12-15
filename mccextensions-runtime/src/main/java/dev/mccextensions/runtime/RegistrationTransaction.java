package dev.mccextensions.runtime;

import java.util.ArrayList;
import java.util.List;

/**
 * Tracks all resources registered by an extension during onInitialize so any mid-init
 * exception cleanly rolls back every rule, command, listener, and scheduled task in LIFO order.
 */
public final class RegistrationTransaction {
    private final String extensionId;
    private List<Runnable> undoHandles = new ArrayList<>();
    private final List<Runnable> unloadHandles = new ArrayList<>();
    private boolean rolledBack = false;

    public RegistrationTransaction(String extensionId) {
        this.extensionId = extensionId;
    }

    public String extensionId() {
        return extensionId;
    }

    synchronized void ensureActive() {
        if (rolledBack) {
            throw new IllegalStateException("Transaction for '" + extensionId + "' already rolled back");
        }
    }

    public synchronized void recordUndo(Runnable undo) {
        ensureActive();
        if (undoHandles != null) undoHandles.add(undo);
    }

    synchronized void recordRegistration(Runnable undo) {
        recordUndo(undo);
        unloadHandles.add(undo);
    }

    synchronized void unload() {
        if (rolledBack) return;
        undoHandles = unloadHandles;
        rollback();
    }

    synchronized void commit() {
        undoHandles = null;
    }

    public synchronized void rollback() {
        if (rolledBack || undoHandles == null) return;
        rolledBack = true;
        for (int i = undoHandles.size() - 1; i >= 0; i--) {
            try {
                undoHandles.get(i).run();
            } catch (Throwable t) {
                System.err.println("[MCCExtensions] Error rolling back registration for '" + extensionId + "': " + t);
            }
        }
        undoHandles.clear();
    }
}
