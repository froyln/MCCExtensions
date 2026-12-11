package dev.mccextensions.api.adapter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MatchResult {
    public enum Status {
        MATCHED_KNOWN_HASH,
        MATCHED_STRUCTURAL,
        INCOMPATIBLE
    }

    private final Status status;
    private final String adapterId;
    private final String adapterVersion;
    private final String serverBuildLabel;
    private final String sha256;
    private final List<String> diagnostics;

    public MatchResult(Status status, String adapterId, String adapterVersion, String serverBuildLabel,
                       String sha256, List<String> diagnostics) {
        this.status = status;
        this.adapterId = adapterId;
        this.adapterVersion = adapterVersion;
        this.serverBuildLabel = serverBuildLabel;
        this.sha256 = sha256;
        this.diagnostics = diagnostics == null ? Collections.<String>emptyList()
                : Collections.unmodifiableList(new ArrayList<>(diagnostics));
    }

    public boolean isCompatible() {
        return status == Status.MATCHED_KNOWN_HASH || status == Status.MATCHED_STRUCTURAL;
    }

    public Status status() { return status; }
    public String adapterId() { return adapterId; }
    public String adapterVersion() { return adapterVersion; }
    public String serverBuildLabel() { return serverBuildLabel; }
    public String sha256() { return sha256; }
    public List<String> diagnostics() { return diagnostics; }
}
