package dev.itsdropper.vanta.launcher.service;

import dev.itsdropper.vanta.launcher.modrinth.VersionConstraintChecker;

import java.util.List;

/** Matches a mod version against the constraint styles found in loader metadata and crash reports. */
final class ModVersionRules {

    private ModVersionRules() {
    }

    static boolean matchesModVersionConstraint(
            String version,
            String constraint
    ) {
        if (version == null
                || constraint == null) {
            return false;
        }
        version =
                normalizeVersionForComparison(
                        version
                );
        constraint =
                constraint.trim();
        if (constraint.isEmpty()
                || "*".equals(constraint)) {
            return true;
        }
        /*
         * Fabric commonly expresses Minecraft ranges like:
         *
         * >=1.21.11- <1.21.12-
         *
         * The trailing '-' is part of Fabric's version-range
         * syntax and must not be treated as part of the version.
         */
        constraint =
                constraint.replaceAll(
                        "(\\d+(?:\\.\\d+)+)-",
                        "$1"
                );
        String[] alternatives =
                constraint.split("\\|\\|");
        for (String alternative :
                alternatives) {
            if (matchesFabricAnd(
                    version,
                    alternative.trim()
            )) {
                return true;
            }
        }
        return false;
    }

    static boolean matchesFabricModuleConstraint(
            String version,
            String constraint
    ) {
        if (version == null || constraint == null) return false;
        String actual = normalizeVersionForComparison(version);
        String required = constraint.trim();
        if (required.isEmpty() || "*".equals(required)) return true;
        if (required.startsWith(">=")) {
            return compareSimpleVersions(actual,
                    normalizeVersionForComparison(required.substring(2).trim())) >= 0;
        }
        if (required.startsWith(">")) {
            return compareSimpleVersions(actual,
                    normalizeVersionForComparison(required.substring(1).trim())) > 0;
        }
        if (required.startsWith("<=")) {
            return compareSimpleVersions(actual,
                    normalizeVersionForComparison(required.substring(2).trim())) <= 0;
        }
        if (required.startsWith("<")) {
            return compareSimpleVersions(actual,
                    normalizeVersionForComparison(required.substring(1).trim())) < 0;
        }
        return matchesModVersionConstraint(actual, required);
    }

    private static boolean matchesFabricAnd(
            String version,
            String constraint
    ) {
        if (constraint.isBlank()) {
            return true;
        }
        String[] parts =
                constraint.split("\\s+");
        for (String part : parts) {
            if (part.isBlank()) {
                continue;
            }
            if (containsWildcard(part)) {
                if (!matchesWildcard(
                        version,
                        part
                )) {
                    return false;
                }
                continue;
            }
            if (!VersionConstraintChecker.matches(
                    version,
                    part
            )) {
                return false;
            }
        }
        return true;
    }

    private static boolean containsWildcard(
            String constraint
    ) {
        return constraint.indexOf('x') >= 0
                || constraint.indexOf('X') >= 0
                || constraint.indexOf('*') >= 0;
    }

    private static boolean matchesWildcard(
            String version,
            String constraint
    ) {
        String normalized =
                constraint
                        .replace('*', 'x')
                        .toLowerCase();
        String[] required =
                normalized.split("\\.");
        String[] actual =
                normalizeVersionForComparison(version)
                        .split("\\.");
        for (int i = 0;
             i < required.length;
             i++) {
            String wanted =
                    required[i];
            if ("x".equals(wanted)) {
                return true;
            }
            if (i >= actual.length) {
                return false;
            }
            String actualPart =
                    numericPrefix(actual[i]);
            String wantedPart =
                    numericPrefix(wanted);
            if (!actualPart.equals(
                    wantedPart
            )) {
                return false;
            }
        }
        return true;
    }

    private static String normalizeVersionForComparison(
            String version
    ) {
        if (version == null) {
            return "";
        }
        int plus =
                version.indexOf('+');
        if (plus >= 0) {
            return version.substring(
                    0,
                    plus
            );
        }
        return version;
    }

    private static String numericPrefix(
            String value
    ) {
        if (value == null) {
            return "";
        }
        int end = 0;
        while (end < value.length()
                && Character.isDigit(
                value.charAt(end)
        )) {
            end++;
        }
        if (end == 0) {
            return value;
        }
        return value.substring(
                0,
                end
        );
    }

    static boolean matchesRequiredVersions(
            String candidateVersion,
            List<String> requiredVersions
    ) {
        if (requiredVersions == null
                || requiredVersions.isEmpty()) {
            return true;
        }
        if (candidateVersion == null
                || candidateVersion.isBlank()) {
            return false;
        }
        String normalizedCandidate =
                normalizeModrinthVersion(
                        candidateVersion
                );
        /*
         * The crash parser represents:
         *
         *   "0.9.1 or later"
         *
         * as:
         *
         *   ["0.9.1", "later"]
         *
         * Reconstruct that as a lower-bound constraint.
         */
        for (int i = 0;
             i < requiredVersions.size();
             i++) {
            String required =
                    requiredVersions.get(i);
            if (required == null
                    || required.isBlank()) {
                continue;
            }
            String normalizedRequired =
                    normalizeVersionForComparison(
                            required
                    );
            /*
             * Exact version.
             */
            if (normalizedCandidate.equals(
                    normalizedRequired
            )) {
                return true;
            }
            /*
             * "X or later"
             */
            if (i + 1 < requiredVersions.size()
                    && "later".equalsIgnoreCase(
                    requiredVersions.get(i + 1)
            )) {
                if (compareSimpleVersions(
                        normalizedCandidate,
                        normalizedRequired
                ) >= 0) {
                    return true;
                }
            }
            /*
             * Wildcard such as 0.9.x.
             */
            if (normalizedRequired.endsWith(".x")) {
                String prefix =
                        normalizedRequired.substring(
                                0,
                                normalizedRequired.length() - 2
                        );
                if (normalizedCandidate.equals(prefix)
                        || normalizedCandidate.startsWith(
                        prefix + "."
                )) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int compareSimpleVersions(
            String first,
            String second
    ) {
        String[] firstParts =
                first.split("\\.");
        String[] secondParts =
                second.split("\\.");
        int length =
                Math.max(
                        firstParts.length,
                        secondParts.length
                );
        for (int i = 0; i < length; i++) {
            int firstValue =
                    i < firstParts.length
                            ? parseVersionPart(
                            firstParts[i]
                    )
                            : 0;
            int secondValue =
                    i < secondParts.length
                            ? parseVersionPart(
                            secondParts[i]
                    )
                            : 0;
            if (firstValue != secondValue) {
                return Integer.compare(
                        firstValue,
                        secondValue
                );
            }
        }
        return 0;
    }

    private static int parseVersionPart(
            String value
    ) {
        String numeric =
                numericPrefix(value);
        if (numeric.isEmpty()) {
            return 0;
        }
        try {
            return Integer.parseInt(numeric);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static String normalizeModrinthVersion(
            String version
    ) {
        if (version == null
                || version.isBlank()) {
            return "";
        }
        // Modrinth:
        // mc1.21.11-0.8.14-fabric
        //
        // Fabric:
        // 0.8.14+mc1.21.11
        if (version.startsWith("mc")
                && version.endsWith("-fabric")) {
            String body =
                    version.substring(
                            2,
                            version.length() - "-fabric".length()
                    );
            int separator =
                    body.indexOf('-');
            if (separator > 0
                    && separator < body.length() - 1) {
                String minecraftVersion =
                        body.substring(
                                0,
                                separator
                        );
                String modVersion =
                        body.substring(
                                separator + 1
                        );
                return normalizeVersionForComparison(
                        modVersion
                                + "+mc"
                                + minecraftVersion
                );
            }
        }
        return normalizeVersionForComparison(
                version
        );
    }
}
