package dev.mccextensions.api;

import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SemVer implements Comparable<SemVer> {
    private static final Pattern VERSION_PATTERN = Pattern.compile(
            "^(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(?:-([0-9A-Za-z.-]+))?(?:\\+([0-9A-Za-z.-]+))?$"
    );

    private final int major;
    private final int minor;
    private final int patch;
    private final String preRelease;
    private final String buildMetadata;

    public SemVer(int major, int minor, int patch, String preRelease, String buildMetadata) {
        if (major < 0 || minor < 0 || patch < 0) {
            throw new IllegalArgumentException("Version components must be non-negative");
        }
        validateIdentifiers(preRelease, true);
        validateIdentifiers(buildMetadata, false);
        this.major = major;
        this.minor = minor;
        this.patch = patch;
        this.preRelease = preRelease == null || preRelease.isEmpty() ? null : preRelease;
        this.buildMetadata = buildMetadata == null || buildMetadata.isEmpty() ? null : buildMetadata;
    }

    private static void validateIdentifiers(String value, boolean prerelease) {
        if (value == null || value.isEmpty()) return;
        for (String id : value.split("\\.", -1)) {
            if (!id.matches("[0-9A-Za-z-]+") || (prerelease && id.matches("0[0-9]+"))) {
                throw new IllegalArgumentException("Invalid SemVer identifier in " + value);
            }
        }
    }

    public static SemVer parse(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("Version cannot be null");
        }
        String trimmed = raw.trim();
        Matcher m = VERSION_PATTERN.matcher(trimmed);
        if (!m.matches()) {
            throw new IllegalArgumentException("Invalid SemVer string: '" + raw + "'");
        }
        return new SemVer(
                Integer.parseInt(m.group(1)),
                Integer.parseInt(m.group(2)),
                Integer.parseInt(m.group(3)),
                m.group(4),
                m.group(5)
        );
    }

    public int major() { return major; }
    public int minor() { return minor; }
    public int patch() { return patch; }
    public String preRelease() { return preRelease; }
    public String buildMetadata() { return buildMetadata; }

    static void validateRange(String range) {
        if (range == null || range.trim().isEmpty()) throw new IllegalArgumentException("Missing version range");
        new SemVer(0, 0, 0, null, null).satisfies(range);
    }

    public boolean satisfies(String rangeExpr) {
        if (rangeExpr == null || rangeExpr.trim().isEmpty() || "*".equals(rangeExpr.trim())) {
            return true;
        }
        boolean matches = false;
        for (String group : rangeExpr.trim().split("\\|\\|", -1)) {
            if (group.trim().isEmpty()) throw new IllegalArgumentException("Empty alternative in " + rangeExpr);
            boolean all = true;
            for (String token : group.trim().split("\\s+")) {
                all &= satisfiesToken(token);
            }
            matches |= all;
        }
        return matches;
    }

    private boolean satisfiesToken(String token) {
        if ("*".equals(token)) {
            return true;
        }
        if (token.startsWith("^")) {
            SemVer base = parse(token.substring(1));
            if (this.compareTo(base) < 0) {
                return false;
            }
            SemVer upper;
            if (base.major > 0) {
                upper = new SemVer(base.major + 1, 0, 0, null, null);
            } else if (base.minor > 0) {
                upper = new SemVer(0, base.minor + 1, 0, null, null);
            } else {
                upper = new SemVer(0, 0, base.patch + 1, null, null);
            }
            return this.compareTo(upper) < 0;
        }
        if (token.startsWith("~")) {
            SemVer base = parse(token.substring(1));
            SemVer upper = new SemVer(base.major, base.minor + 1, 0, null, null);
            return this.compareTo(base) >= 0 && this.compareTo(upper) < 0;
        }
        if (token.startsWith(">=")) {
            return this.compareTo(parse(token.substring(2))) >= 0;
        }
        if (token.startsWith("<=")) {
            return this.compareTo(parse(token.substring(2))) <= 0;
        }
        if (token.startsWith(">")) {
            return this.compareTo(parse(token.substring(1))) > 0;
        }
        if (token.startsWith("<")) {
            return this.compareTo(parse(token.substring(1))) < 0;
        }
        if (token.startsWith("=")) {
            return this.compareTo(parse(token.substring(1))) == 0;
        }
        return this.compareTo(parse(token)) == 0;
    }

    @Override
    public int compareTo(SemVer o) {
        int c = Integer.compare(this.major, o.major);
        if (c != 0) return c;
        c = Integer.compare(this.minor, o.minor);
        if (c != 0) return c;
        c = Integer.compare(this.patch, o.patch);
        if (c != 0) return c;
        if (this.preRelease == null && o.preRelease == null) return 0;
        if (this.preRelease == null) return 1;
        if (o.preRelease == null) return -1;
        String[] left = preRelease.split("\\.");
        String[] right = o.preRelease.split("\\.");
        for (int i = 0; i < Math.min(left.length, right.length); i++) {
            boolean a = left[i].matches("[0-9]+");
            boolean b = right[i].matches("[0-9]+");
            if (a != b) return a ? -1 : 1;
            if (a && left[i].length() != right[i].length()) {
                return Integer.compare(left[i].length(), right[i].length());
            }
            c = left[i].compareTo(right[i]);
            if (c != 0) return c;
        }
        return Integer.compare(left.length, right.length);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SemVer)) return false;
        SemVer other = (SemVer) o;
        return major == other.major && minor == other.minor && patch == other.patch
                && Objects.equals(preRelease, other.preRelease);
    }

    @Override
    public int hashCode() {
        return Objects.hash(major, minor, patch, preRelease);
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append(major).append('.').append(minor).append('.').append(patch);
        if (preRelease != null) sb.append('-').append(preRelease);
        if (buildMetadata != null) sb.append('+').append(buildMetadata);
        return sb.toString();
    }
}
