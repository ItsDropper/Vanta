package dev.itsdropper.vanta.launcher.repair;

import dev.itsdropper.vanta.ui.views.RepairView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * Chooses a conservative repair operation from the available evidence.
 * A managed-file reinstall is useful for damaged installations, but is not
 * a valid fix for authentication, graphics, disk, network or mod failures.
 */
public final class RepairCoordinator {

    private RepairCoordinator() {}

    public static boolean shouldRepairManagedInstallation(List<RepairView.RepairIssue> issues) {
        return shouldRepairManagedInstallation(issues, false);
    }

    /**
     * An explicit user request authorizes a full managed-installation repair
     * even when diagnosis points to a non-installation problem. This does not
     * promise to fix external causes; it guarantees Vanta will perform its
     * managed-file rebuild attempt rather than silently refusing it.
     */
    public static boolean shouldRepairManagedInstallation(
            List<RepairView.RepairIssue> issues,
            boolean userRequested
    ) {
        if (userRequested || issues == null || issues.isEmpty()) return true;

        boolean sawSpecificIssue = false;
        boolean sawInstallationIssue = false;
        for (RepairView.RepairIssue issue : issues) {
            if (issue == null) continue;
            String signature = ((issue.type() == null ? "" : issue.type()) + " "
                    + (issue.title() == null ? "" : issue.title()) + " "
                    + (issue.details() == null ? "" : issue.details()))
                    .toLowerCase(Locale.ROOT)
                    .replace('_', ' ');

            if (signature.contains("authentication") || signature.contains("invalid session")
                    || signature.contains("expired token") || signature.contains("graphics")
                    || signature.contains("opengl") || signature.contains("disk space")
                    || signature.contains("no space left") || signature.contains("permission")
                    || signature.contains("access denied") || signature.contains("network")
                    || signature.contains("timed out") || signature.contains("http 429")
                    || signature.contains("mixin") || signature.contains("duplicate mod")
                    || signature.contains("mod crash") || signature.contains("mod initialization")
                    || signature.contains("jvm argument") || signature.contains("unsupported java")
                    || signature.contains("java version") || signature.contains("java runtime")
                    || signature.contains("mod dependency") || signature.contains("mod conflict")
                    || signature.contains("mod incompatibility") || signature.contains("incompatible mod")
                    || signature.contains("minecraft version") || signature.contains("configuration")) {
                sawSpecificIssue = true;
                continue;
            }

            if (signature.contains("missing library") || signature.contains("corrupt library")
                    || signature.contains("missing asset") || signature.contains("native")
                    || signature.contains("classpath") || signature.contains("installation")
                    || signature.contains("corrupt archive") || signature.contains("loader metadata")) {
                sawInstallationIssue = true;
            }
        }

        // Unknown failures receive a non-destructive integrity pass. Explicitly
        // identified non-installation failures do not trigger a pointless reinstall.
        return sawInstallationIssue || !sawSpecificIssue;
    }

    /**
     * Builds a deterministic, de-duplicated repair plan from parser output.
     * Minecraft version changes run first so managed Modrinth mods can then be
     * reconciled against the new game/loader combination before dependency fixes.
     *
     * Conflicting Minecraft targets are deliberately not guessed.
     */
    public static List<RepairView.RepairIssue> planAutomaticRepairs(
            List<RepairView.RepairIssue> issues
    ) {
        if (issues == null || issues.isEmpty()) return List.of();

        Map<String, RepairView.RepairIssue> versionTargets = new LinkedHashMap<>();
        Map<String, RepairView.RepairIssue> dependencies = new LinkedHashMap<>();
        Map<String, String> dependencyConstraints = new LinkedHashMap<>();
        java.util.Set<String> conflictingProjects = new java.util.HashSet<>();

        for (RepairView.RepairIssue issue : issues) {
            if (issue == null) continue;
            if (issue.canRepairMinecraftVersion()) {
                String target = issue.repairMinecraftVersion().trim();
                if (!target.isBlank()) versionTargets.putIfAbsent(target, issue);
                continue;
            }

            String projectId = issue.repairProjectId();
            if (projectId == null || projectId.isBlank()) continue;
            TreeSet<String> versions = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            if (issue.repairVersions() != null) {
                issue.repairVersions().stream().filter(value -> value != null && !value.isBlank())
                        .map(String::trim).forEach(versions::add);
            }
            String projectKey = projectId.trim().toLowerCase(Locale.ROOT);
            String constraint = String.join(",", versions);
            String previousConstraint = dependencyConstraints.putIfAbsent(projectKey, constraint);
            if (previousConstraint != null && !previousConstraint.equals(constraint)) {
                conflictingProjects.add(projectKey);
            } else {
                dependencies.putIfAbsent(projectKey, issue);
            }
        }

        // A crash report that asks for multiple different Minecraft versions is
        // contradictory evidence. Do not partially mutate the instance.
        if (versionTargets.size() > 1) return List.of();

        // Multiple incompatible constraints for the same project cannot safely
        // be applied one after another: the last install would silently undo the
        // first. Leave that project for diagnosis rather than guessing.
        conflictingProjects.forEach(dependencies::remove);

        List<RepairView.RepairIssue> plan = new ArrayList<>();
        plan.addAll(versionTargets.values());
        plan.addAll(dependencies.values());
        return List.copyOf(plan);
    }

    public static String explainNoAutomaticRepair(List<RepairView.RepairIssue> issues) {
        if (issues == null || issues.isEmpty()) {
            return "Vanta could not identify a safe automatic fix. Review the diagnosis and logs.";
        }
        RepairView.RepairIssue issue = issues.get(0);
        String details = issue == null ? "" : issue.details();
        return "No installation repair was run because the detected problem is not fixed by reinstalling Minecraft files. "
                + (details == null || details.isBlank() ? "Follow the suggested diagnostic steps." : details);
    }
}
