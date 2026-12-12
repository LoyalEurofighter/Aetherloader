package aether.core.discovery;

import java.util.Objects;

public record SemVer(int major, int minor, int patch, String preRelease) implements Comparable<SemVer> {

    public static SemVer parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return new SemVer(0, 0, 0, "");
        }
        String clean = raw.trim();
        int plus = clean.indexOf('+');
        if (plus >= 0) {
            clean = clean.substring(0, plus);
        }
        String pre = "";
        int dash = clean.indexOf('-');
        if (dash >= 0) {
            pre = clean.substring(dash + 1);
            clean = clean.substring(0, dash);
        }
        String[] parts = clean.split("\\.");
        int maj = parts.length > 0 ? safeInt(parts[0]) : 0;
        int min = parts.length > 1 ? safeInt(parts[1]) : 0;
        int pat = parts.length > 2 ? safeInt(parts[2]) : 0;
        return new SemVer(maj, min, pat, pre);
    }

    private static int safeInt(String token) {
        if (token.isEmpty() || token.equals("*") || token.equalsIgnoreCase("x")) {
            return 0;
        }
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (Character.isDigit(c)) {
                digits.append(c);
            } else {
                break;
            }
        }
        return digits.isEmpty() ? 0 : Integer.parseInt(digits.toString());
    }

    @Override
    public int compareTo(SemVer other) {
        int c = Integer.compare(this.major, other.major);
        if (c != 0) return c;
        c = Integer.compare(this.minor, other.minor);
        if (c != 0) return c;
        c = Integer.compare(this.patch, other.patch);
        if (c != 0) return c;
        if (this.preRelease.isEmpty() && !other.preRelease.isEmpty()) return 1;
        if (!this.preRelease.isEmpty() && other.preRelease.isEmpty()) return -1;
        return this.preRelease.compareTo(other.preRelease);
    }

    public static boolean matches(String versionString, String rangeExpr) {
        if (rangeExpr == null || rangeExpr.isBlank() || rangeExpr.trim().equals("*")) {
            return true;
        }
        SemVer version = parse(versionString);
        String[] orClauses = rangeExpr.split("\\|\\|");
        for (String orClause : orClauses) {
            if (matchesAndClause(version, orClause.trim())) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesAndClause(SemVer version, String clause) {
        if (clause.isEmpty() || clause.equals("*")) {
            return true;
        }
        String[] tokens = clause.split("\\s+");
        for (String token : tokens) {
            if (!token.isEmpty() && !matchesSingle(version, token.trim())) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesSingle(SemVer version, String pred) {
        if (pred.equals("*") || pred.equalsIgnoreCase("x")) {
            return true;
        }
        if (pred.startsWith(">=")) {
            return version.compareTo(parse(pred.substring(2))) >= 0;
        }
        if (pred.startsWith("<=")) {
            return version.compareTo(parse(pred.substring(2))) <= 0;
        }
        if (pred.startsWith(">")) {
            return version.compareTo(parse(pred.substring(1))) > 0;
        }
        if (pred.startsWith("<")) {
            return version.compareTo(parse(pred.substring(1))) < 0;
        }
        if (pred.startsWith("=")) {
            return version.compareTo(parse(pred.substring(1))) == 0;
        }
        if (pred.startsWith("^")) {
            SemVer base = parse(pred.substring(1));
            SemVer upper = base.major() > 0
                    ? new SemVer(base.major() + 1, 0, 0, "")
                    : new SemVer(0, base.minor() + 1, 0, "");
            return version.compareTo(base) >= 0 && version.compareTo(upper) < 0;
        }
        if (pred.startsWith("~")) {
            SemVer base = parse(pred.substring(1));
            SemVer upper = new SemVer(base.major(), base.minor() + 1, 0, "");
            return version.compareTo(base) >= 0 && version.compareTo(upper) < 0;
        }
        if (pred.endsWith(".*") || pred.endsWith(".x")) {
            String[] parts = pred.split("\\.");
            int reqMajor = safeInt(parts[0]);
            if (parts.length == 2) {
                return version.major() == reqMajor;
            }
            if (parts.length >= 3) {
                int reqMinor = safeInt(parts[1]);
                return version.major() == reqMajor && version.minor() == reqMinor;
            }
        }
        return Objects.equals(version, parse(pred));
    }
}
