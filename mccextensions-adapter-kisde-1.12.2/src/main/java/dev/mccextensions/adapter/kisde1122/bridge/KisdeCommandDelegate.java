package dev.mccextensions.adapter.kisde1122.bridge;

import java.util.List;

/**
 * Target interface called by the ASM-generated KisdeCommandProxy subclass of CommandBase (bi).
 */
public interface KisdeCommandDelegate {
    String getName();
    String getUsage(Object sender);
    List<String> getAliases();
    int getRequiredPermissionLevel();
    boolean checkPermission(Object server, Object sender);
    void execute(Object server, Object sender, String[] args);
    List<String> getTabCompletions(Object server, Object sender, String[] args, Object blockPos);
}
