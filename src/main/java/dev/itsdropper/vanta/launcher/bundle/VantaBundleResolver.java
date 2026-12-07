package dev.itsdropper.vanta.launcher.bundle;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Applies a user's bundle and per-mod selections to a compatible profile.
 * The resolver is deterministic and performs no network or filesystem work.
 */
public final class VantaBundleResolver {

    public Resolution resolve(
            VantaBundleManifest manifest,
            String minecraftVersion,
            String loader,
            Set<String> selectedBundleIds,
            Set<String> selectedModProjectIds
    ) throws IOException {
        VantaBundleRepository.validate(manifest);
        if (!manifest.minecraftVersions().contains(minecraftVersion)) {
            throw new IOException("Profile " + manifest.profileId()
                    + " does not support Minecraft " + minecraftVersion + ".");
        }
        if (loader == null || !manifest.loader().equalsIgnoreCase(loader)) {
            throw new IOException("Profile " + manifest.profileId()
                    + " requires the " + manifest.loader() + " loader.");
        }

        Set<String> requestedBundles = selectedBundleIds == null ? Set.of() : Set.copyOf(selectedBundleIds);
        Set<String> requestedMods = selectedModProjectIds == null ? Set.of() : Set.copyOf(selectedModProjectIds);
        Map<String, VantaBundleManifest.Bundle> bundlesById = new LinkedHashMap<>();
        for (VantaBundleManifest.Bundle bundle : manifest.bundles()) {
            bundlesById.put(bundle.id(), bundle);
        }

        for (String id : requestedBundles) {
            if (!bundlesById.containsKey(id)) {
                throw new IOException("Unknown bundle selected: " + id);
            }
        }

        Set<String> selectedBundles = new LinkedHashSet<>();
        for (VantaBundleManifest.Bundle bundle : manifest.bundles()) {
            if (bundle.required() || bundle.defaultEnabled() || requestedBundles.contains(bundle.id())) {
                selectedBundles.add(bundle.id());
            }
        }
        // An explicitly unchecked default bundle must stay unchecked. Callers
        // represent this by supplying the complete selected set, including
        // only currently enabled bundles, rather than an additive selection.
        if (selectedBundleIds != null) {
            selectedBundles.removeIf(id -> {
                VantaBundleManifest.Bundle bundle = bundlesById.get(id);
                return !bundle.required() && bundle.defaultEnabled() && !requestedBundles.contains(id);
            });
            selectedBundles.addAll(requestedBundles);
        }

        // A project can be referenced by more than one bundle, but it can only resolve to one pinned artifact.
        Map<String, ResolvedMod> resolved = new LinkedHashMap<>();
        Set<String> knownProjects = new LinkedHashSet<>();
        for (String bundleId : selectedBundles) {
            VantaBundleManifest.Bundle bundle = bundlesById.get(bundleId);
            for (VantaBundleManifest.Mod mod : bundle.mods()) {
                knownProjects.add(mod.projectId());
                if (!mod.required() && (selectedModProjectIds == null
                        ? !mod.defaultEnabled()
                        : !requestedMods.contains(mod.projectId()))) {
                    continue;
                }
                ResolvedMod candidate = new ResolvedMod(
                        mod.projectId(), mod.versionId(), bundle.id(), mod.required(), mod.githubRelease());
                ResolvedMod previous = resolved.get(mod.projectId());
                // Don't silently pick one bundle's version when two enabled bundles pin the same project differently.
                if (previous != null && (!java.util.Objects.equals(previous.versionId(), candidate.versionId())
                        || !java.util.Objects.equals(previous.githubRelease(), candidate.githubRelease()))) {
                    throw new IOException("Conflicting pinned versions or artifact sources for profile component "
                            + mod.projectId() + " in bundles " + previous.bundleId() + " and " + candidate.bundleId() + ".");
                }
                if (previous == null) {
                    resolved.put(mod.projectId(), candidate);
                // If either bundle requires the shared mod, keep it marked required in the final selection.
                } else if (candidate.required() && !previous.required()) {
                    resolved.put(mod.projectId(), new ResolvedMod(
                            previous.projectId(), previous.versionId(), previous.bundleId(), true,
                            previous.githubRelease()));
                }
            }
        }

        // Validate against enabled bundles, not the whole manifest, so hidden bundle contents cannot be selected.
        for (String projectId : requestedMods) {
            if (!knownProjects.contains(projectId)) {
                throw new IOException("Selected mod is not part of an enabled bundle: " + projectId);
            }
        }

        List<ResolvedMod> mods = new ArrayList<>(resolved.values());
        return new Resolution(manifest.profileId(), manifest.profileVersion(),
                List.copyOf(selectedBundles), List.copyOf(mods));
    }

    public record ResolvedMod(String projectId, String versionId, String bundleId, boolean required,
                              VantaBundleManifest.GitHubRelease githubRelease) {
        public ResolvedMod(String projectId, String versionId, String bundleId, boolean required) {
            this(projectId, versionId, bundleId, required, null);
        }
    }

    public record Resolution(
            String profileId,
            String profileVersion,
            List<String> selectedBundleIds,
            List<ResolvedMod> mods
    ) {
        public Resolution {
            selectedBundleIds = List.copyOf(selectedBundleIds);
            mods = List.copyOf(mods);
        }
    }
}
