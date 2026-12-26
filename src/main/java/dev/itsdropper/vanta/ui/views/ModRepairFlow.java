package dev.itsdropper.vanta.ui.views;

import dev.itsdropper.vanta.launcher.download.DownloadCenterService;
import dev.itsdropper.vanta.launcher.instance.InstalledModManager;
import dev.itsdropper.vanta.launcher.instance.InstalledModRecord;
import dev.itsdropper.vanta.launcher.instance.InstanceRepairService;
import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthProject;
import dev.itsdropper.vanta.launcher.service.ModRepairNeedsChoiceException;
import dev.itsdropper.vanta.launcher.service.ModSwitchRepair;
import dev.itsdropper.vanta.launcher.service.ModrinthService;
import dev.itsdropper.vanta.ui.Localization;
import dev.itsdropper.vanta.ui.async.UiExecutor;
import dev.itsdropper.vanta.ui.kit.Badge;
import javafx.animation.PauseTransition;
import javafx.util.Duration;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Runs a repair off the JavaFX thread and narrates it into a {@link ModRepairView}. */
public final class ModRepairFlow {

    private final ModRepairView view;
    private final Consumer<Instance> launch;
    private final Runnable done;
    /** Relaunch on success without waiting for a click. */
    private final boolean autoLaunch;
    private PauseTransition pendingLaunch;

    public ModRepairFlow(ModRepairView view, boolean autoLaunch, Consumer<Instance> launch, Runnable done) {
        this.view = view;
        this.autoLaunch = autoLaunch;
        this.launch = launch;
        this.done = done;
    }

    /** Stops a queued relaunch, for when the player leaves the screen. */
    public void leave() {
        if (pendingLaunch != null) pendingLaunch.stop();
    }

    // ------------------------------------------------------- incompatible mods

    /** Moves one of the mods behind a conflict to a release that works with the rest. */
    public void switchVersions(Instance instance, List<String> modKeys) {
        view.step(ModRepairView.Step.FIND, -1);
        view.status(text("finding"), null);
        view.actions(List.of());
        background(() -> {
            ModSwitchRepair repair = new ModSwitchRepair();
            List<ModSwitchRepair.Culprit> culprits = repair.culprits(instance, modKeys);
            if (culprits.isEmpty()) {
                ui(() -> failed(ModRepairView.Step.FIND, text("handAdded").formatted(String.join(", ", modKeys))));
                return;
            }
            ui(() -> culprits.forEach(this::rowFor));
            ModSwitchRepair.Outcome outcome = repair.repair(instance, culprits, narrate(instance));
            ui(() -> {
                if (outcome.switched() == null) {
                    offerToTurnOff(instance, repair, culprits, outcome.reason());
                    return;
                }
                ModSwitchRepair.Switched switched = outcome.switched();
                ModRepairView.Row row = rowFor(switched.culprit());
                row.target(switched.toVersion());
                row.progress(null);
                row.detail(switched.alsoChanged().isEmpty() ? text("kept")
                        : text("alsoChanged").formatted(String.join(", ", switched.alsoChanged())));
                row.state(text("switched"), Badge.Tone.SUCCESS);
                culprits.stream().filter(other -> !other.equals(switched.culprit())).forEach(other -> {
                    rowFor(other).progress(null);
                    rowFor(other).detail(null);
                    rowFor(other).state(text("unchanged"), Badge.Tone.NEUTRAL);
                });
                succeeded(instance, text("fixed").formatted(switched.culprit().name(), switched.toVersion()));
            });
        });
    }

    private ModRepairView.Row rowFor(ModSwitchRepair.Culprit culprit) {
        return view.row(culprit.projectId(), culprit.name(), culprit.version());
    }

    private ModSwitchRepair.Listener narrate(Instance instance) {
        return new ModSwitchRepair.Listener() {
            private int number;
            private int total = 1;

            @Override
            public void searching(ModSwitchRepair.Culprit culprit) {
                ui(() -> {
                    ModRepairView.Row row = rowFor(culprit);
                    row.state(text("looking"), Badge.Tone.ACCENT);
                    row.progress(-1.0);
                    view.step(ModRepairView.Step.FIND, -1);
                    view.status(text("lookingFor").formatted(culprit.name(), instance.getMinecraftVersion()), null);
                });
            }

            @Override
            public void testing(ModSwitchRepair.Culprit culprit, String version, int current, int count) {
                number = current;
                total = count;
                ui(() -> {
                    ModRepairView.Row row = rowFor(culprit);
                    row.state(text("testing"), Badge.Tone.ACCENT);
                    row.target(version);
                    row.detail(text("release").formatted(current, count));
                    row.progress((current - 1.0) / count);
                    view.step(ModRepairView.Step.TEST, (current - 1.0) / count);
                    view.status(text("testingVersion").formatted(culprit.name(), version), null);
                });
            }

            @Override
            public void downloading(ModSwitchRepair.Culprit culprit, double fraction) {
                double overall = (number - 1 + fraction) / total;
                ui(() -> {
                    rowFor(culprit).progress(overall);
                    view.step(ModRepairView.Step.TEST, overall);
                });
            }

            @Override
            public void rejected(ModSwitchRepair.Culprit culprit, String version, String reason) {
                ui(() -> view.status(text("notThis").formatted(culprit.name(), version), reason));
            }

            @Override
            public void installing(ModSwitchRepair.Culprit culprit, String version) {
                ui(() -> {
                    ModRepairView.Row row = rowFor(culprit);
                    row.state(text("installing"), Badge.Tone.ACCENT);
                    row.progress(-1.0);
                    view.step(ModRepairView.Step.INSTALL, -1);
                    view.status(text("installingVersion").formatted(culprit.name(), version), null);
                });
            }

            @Override
            public void noRelease(ModSwitchRepair.Culprit culprit) {
                ui(() -> {
                    ModRepairView.Row row = rowFor(culprit);
                    row.target(null);
                    row.progress(null);
                    row.detail(text("noRelease"));
                    row.state(text("noMatch"), Badge.Tone.WARNING);
                });
            }
        };
    }

    private void offerToTurnOff(Instance instance, ModSwitchRepair repair,
                                List<ModSwitchRepair.Culprit> culprits, String reason) {
        view.blocked(ModRepairView.Step.TEST);
        view.status(text("choose"), reason);
        List<ModRepairView.Action> actions = new ArrayList<>();
        for (ModSwitchRepair.Culprit culprit : culprits) {
            actions.add(new ModRepairView.Action(text("turnOff").formatted(culprit.name()), false, () ->
                    background(() -> {
                        repair.turnOff(instance, culprit);
                        ui(() -> {
                            ModRepairView.Row row = rowFor(culprit);
                            row.target(null);
                            row.detail(text("fileKept"));
                            row.state(text("off"), Badge.Tone.NEUTRAL);
                            succeeded(instance, text("turnedOff").formatted(culprit.name()));
                        });
                    })));
        }
        actions.add(new ModRepairView.Action(text("keepAll"), false, done));
        view.actions(actions);
    }

    // ------------------------------------------------- dependencies and files

    /**
     * Installs the missing or wrong dependencies, optionally followed by a rebuild of the game files. {@code details} is offered if the repair cannot finish.
     */
    public void repairIssues(Instance instance, List<RepairView.RepairIssue> issues, boolean rebuild,
                             Runnable details) {
        view.step(ModRepairView.Step.FIND, -1);
        view.status(text("finding"), null);
        view.actions(List.of());
        List<RepairView.RepairIssue> fixes = issues.stream().filter(RepairView.RepairIssue::canRepair).toList();
        background(() -> {
            ModrinthService modrinth = new ModrinthService();
            for (int i = 0; i < fixes.size(); i++) {
                RepairView.RepairIssue issue = fixes.get(i);
                double progress = i / (double) fixes.size();
                ModrinthProject project = modrinth.getProjectBySlug(issue.repairProjectId());
                if (project == null || project.getProjectId() == null) {
                    throw new IOException("Could not find " + issue.repairProjectId() + " on Modrinth.");
                }
                String id = project.getProjectId();
                String name = project.getTitle() == null ? issue.repairProjectId() : project.getTitle();
                InstalledModRecord before = InstalledModManager.findByProjectId(instance, id);
                String had = before == null ? text("notInstalled") : before.getVersion();
                ui(() -> {
                    ModRepairView.Row row = view.row(id, name, had);
                    row.state(text("looking"), Badge.Tone.ACCENT);
                    row.progress(-1.0);
                    view.step(ModRepairView.Step.TEST, progress);
                    view.status(text("finding.one").formatted(name), null);
                });
                Consumer<List<DownloadCenterService.Task>> watcher = tasks -> tasks.stream()
                        .filter(DownloadCenterService.Task::active).findFirst().ifPresent(task -> ui(() -> {
                            ModRepairView.Row row = view.row(id, name, had);
                            row.detail(text("downloading").formatted(task.name()));
                            row.progress(task.progress());
                        }));
                DownloadCenterService.getInstance().addListener(watcher);
                try {
                    modrinth.repairModDependency(instance, id, issue.repairVersions());
                } catch (ModRepairNeedsChoiceException choice) {
                    InstalledModRecord blocking =
                            InstalledModManager.findByProjectId(instance, choice.blockingProjectId());
                    String blocker = blocking == null ? choice.blockingProjectId()
                            : ModSwitchRepair.displayName(blocking.getModId());
                    ui(() -> offerBlocking(instance, choice.blockingProjectId(), blocker, issues, rebuild, details));
                    return;
                } finally {
                    DownloadCenterService.getInstance().removeListener(watcher);
                }
                InstalledModRecord after = InstalledModManager.findByProjectId(instance, id);
                ui(() -> {
                    ModRepairView.Row row = view.row(id, name, had);
                    if (after != null) row.target(after.getVersion());
                    row.progress(null);
                    row.detail(null);
                    row.state(text("switched"), Badge.Tone.SUCCESS);
                });
            }
            if (rebuild) {
                ui(() -> {
                    view.step(ModRepairView.Step.INSTALL, -1);
                    view.status(text("rebuilding"), text("rebuildingNote"));
                });
                InstanceRepairService.repair(instance);
            }
            ui(() -> succeeded(instance, text("repaired")));
        }, details);
    }

    private void offerBlocking(Instance instance, String blockingProjectId, String name,
                               List<RepairView.RepairIssue> issues, boolean rebuild, Runnable details) {
        view.blocked(ModRepairView.Step.TEST);
        view.status(text("choose"), text("blocking").formatted(name));
        view.actions(List.of(
                new ModRepairView.Action(text("turnOff").formatted(name), false, () -> background(() -> {
                    new ModSwitchRepair().turnOff(instance, new ModSwitchRepair.Culprit(
                            blockingProjectId, "", name, "", "", name));
                    ui(() -> repairIssues(instance, issues, rebuild, details));
                }, details)),
                new ModRepairView.Action(text("keepAll"), false, done)));
    }

    // ----------------------------------------------------------------- shared

    private void succeeded(Instance instance, String headline) {
        view.step(ModRepairView.Step.READY, 1);
        view.status(headline, autoLaunch ? text("relaunching") : null);
        view.actions(List.of(
                new ModRepairView.Action(text("launch"), true, () -> {
                    leave();
                    launch.accept(instance);
                }),
                new ModRepairView.Action(Localization.text("common.close"), false, () -> {
                    leave();
                    done.run();
                })));
        if (autoLaunch) {
            pendingLaunch = new PauseTransition(Duration.seconds(3));
            pendingLaunch.setOnFinished(event -> {
                view.actions(List.of());
                launch.accept(instance);
            });
            pendingLaunch.play();
        }
    }

    private void failed(ModRepairView.Step step, String reason) {
        view.blocked(step);
        view.status(text("failed"), reason);
        view.actions(List.of(new ModRepairView.Action(Localization.text("common.back"), true, done)));
    }

    private interface Work {
        void run() throws Exception;
    }

    private void background(Work work) {
        background(work, null);
    }

    private void background(Work work, Runnable details) {
        UiExecutor.shared().execute(() -> {
            try {
                work.run();
            } catch (Exception failure) {
                if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
                failure.printStackTrace();
                String reason = failure.getMessage() == null
                        ? failure.getClass().getSimpleName() : failure.getMessage();
                ui(() -> {
                    failed(ModRepairView.Step.TEST, reason);
                    if (details != null) {
                        view.actions(List.of(
                                new ModRepairView.Action(text("details"), true, details),
                                new ModRepairView.Action(Localization.text("common.back"), false, done)));
                    }
                });
            }
        });
    }

    private static void ui(Runnable update) {
        UiExecutor.shared().dispatchToUi(update);
    }

    private static String text(String key) {
        return Localization.text("modRepair." + key);
    }
}
