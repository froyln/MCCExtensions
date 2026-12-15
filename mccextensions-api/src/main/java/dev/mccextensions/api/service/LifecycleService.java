package dev.mccextensions.api.service;

import java.nio.file.Path;

public interface LifecycleService {
    int EXIT_CODE_REBOOT = 76;
    int EXIT_CODE_STAGED_RESTORE = 75;

    boolean isManagedByExternalSupervisor();
    void requestShutdown();
    void requestStagedRestore(Path backupArchive, String worldFolderName, boolean createPreRestoreBackup);
}
