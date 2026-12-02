package dev.itsdropper.vanta.ui.views;

import dev.itsdropper.vanta.launcher.modrinth.ModrinthSearchHit;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthVersion;
import dev.itsdropper.vanta.launcher.server.ServerManagerService;
import dev.itsdropper.vanta.launcher.server.ServerPluginManagerService;
import dev.itsdropper.vanta.ui.Localization;
import dev.itsdropper.vanta.ui.async.UiExecutor;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Window;

import java.util.List;
import java.util.Locale;

/** Modrinth-backed plugin browser and installed-plugin manager for one local server. */
public final class ServerPluginManagerDialog {
    private final String serverId;
    private final ServerPluginManagerService service;
    private final Dialog<Void> dialog = new Dialog<>();
    private final TextField searchField = new TextField();
    private final Button searchButton = new Button(Localization.text("common.search"));
    private final ListView<ModrinthSearchHit> projects = new ListView<>();
    private final ComboBox<ModrinthVersion> versions = new ComboBox<>();
    private final Label releaseDetails = new Label(Localization.text("serverPlugins.selectRelease"));
    private final Button installButton = new Button(Localization.text("common.install"));
    private final Label browseStatus = new Label();
    private final ListView<ServerPluginManagerService.InstalledPlugin> installed = new ListView<>();
    private final Button removeButton = new Button(Localization.text("common.delete"));
    private final Label installedStatus = new Label();
    private ModrinthSearchHit selectedProject;

    private ServerPluginManagerDialog(Window owner, ServerManagerService servers, String serverId) {
        this.serverId = serverId;
        this.service = new ServerPluginManagerService(servers);
        dialog.setTitle(Localization.text("serverPlugins.title"));
        dialog.setHeaderText(Localization.text("serverPlugins.subtitle"));
        if (owner != null) dialog.initOwner(owner);
        dialog.getDialogPane().getButtonTypes().setAll(ButtonType.CLOSE);
        dialog.getDialogPane().setContent(createContent());
        dialog.getDialogPane().setPrefSize(860, 620);
        dialog.setResizable(true);
        configureControls();
        loadInstalled();
        search("");
    }

    public static void open(Window owner, ServerManagerService servers, String serverId) {
        if (servers == null || serverId == null || serverId.isBlank()) {
            throw new IllegalArgumentException("A selected local server is required.");
        }
        new ServerPluginManagerDialog(owner, servers, serverId).dialog.show();
    }

    private Node createContent() {
        TabPane tabs = new TabPane();
        tabs.getTabs().add(new Tab(Localization.text("serverPlugins.browse"), createBrowseTab()));
        tabs.getTabs().add(new Tab(Localization.text("serverPlugins.installSuccess"), createInstalledTab()));
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox root = new VBox(10, tabs);
        root.setPadding(new Insets(8, 0, 0, 0));
        return root;
    }

    private Node createBrowseTab() {
        searchField.setPromptText(Localization.text("serverPlugins.searchPrompt"));
        searchField.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(searchField, Priority.ALWAYS);
        HBox searchRow = new HBox(8, searchField, searchButton);
        searchRow.setAlignment(Pos.CENTER_LEFT);

        projects.setCellFactory(list -> new ListCell<>() {
            @Override protected void updateItem(ModrinthSearchHit item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                Label title = new Label(item.getTitle());
                title.getStyleClass().add("server-section-title");
                Label description = new Label(item.getDescription() == null ? "" : item.getDescription());
                description.setWrapText(true);
                description.setMaxWidth(420);
                Label meta = new Label(String.format(Locale.ROOT, "%,d downloads · %s",
                        item.getDownloads(), item.getAuthor() == null ? "Unknown author" : item.getAuthor()));
                meta.getStyleClass().add("server-section-subtitle");
                VBox content = new VBox(4, title, description, meta);
                content.setPadding(new Insets(8));
                setGraphic(content);
                setText(null);
            }
        });
        projects.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, selected) -> {
            selectedProject = selected;
            versions.getItems().clear();
            versions.setDisable(true);
            installButton.setDisable(true);
            if (selected != null) loadVersions(selected);
        });

        versions.setMaxWidth(Double.MAX_VALUE);
        versions.setDisable(true);
        versions.setCellFactory(list -> versionCell());
        versions.setButtonCell(versionCell());
        releaseDetails.setWrapText(true);
        releaseDetails.setMinHeight(68);
        releaseDetails.getStyleClass().add("server-section-subtitle");
        versions.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, selected) -> {
            updateReleaseDetails(selected);
            installButton.setDisable(selected == null);
        });
        installButton.setDisable(true);
        installButton.setOnAction(event -> installSelected());

        VBox releasePanel = new VBox(8,
                new Label(Localization.text("serverPlugins.release")),
                versions, releaseDetails, installButton, browseStatus);
        releasePanel.getStyleClass().add("server-panel");
        releasePanel.setPadding(new Insets(14));
        VBox.setVgrow(projects, Priority.ALWAYS);
        HBox.setHgrow(projects, Priority.ALWAYS);
        VBox left = new VBox(8, searchRow, projects);
        VBox.setVgrow(left, Priority.ALWAYS);
        VBox.setVgrow(releasePanel, Priority.ALWAYS);
        SplitPane split = new SplitPane(left, releasePanel);
        split.setDividerPositions(0.58);
        VBox root = new VBox(10, split);
        VBox.setVgrow(split, Priority.ALWAYS);
        return root;
    }

    private Node createInstalledTab() {
        installed.setCellFactory(list -> new ListCell<>() {
            @Override protected void updateItem(ServerPluginManagerService.InstalledPlugin item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                String name = item.title() == null || item.title().isBlank()
                        ? item.filename() : item.title();
                Label title = new Label(name);
                title.getStyleClass().add("server-section-title");
                String version = item.versionNumber() == null || item.versionNumber().isBlank()
                        ? (item.isManaged() ? "Managed by Vanta" : "Manually installed")
                        : "Version " + item.versionNumber();
                Label meta = new Label(item.filename() + " · " + version + " · " + formatSize(item.sizeBytes()));
                meta.getStyleClass().add("server-section-subtitle");
                VBox content = new VBox(4, title, meta);
                content.setPadding(new Insets(8));
                setGraphic(content);
                setText(null);
            }
        });
        installed.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, selected) ->
                removeButton.setDisable(selected == null));
        removeButton.setDisable(true);
        removeButton.setOnAction(event -> removeSelected());
        VBox.setVgrow(installed, Priority.ALWAYS);
        VBox root = new VBox(10,
                new Label(Localization.text("serverPlugins.installedDescription")),
                installed, removeButton, installedStatus);
        root.setPadding(new Insets(10));
        VBox.setVgrow(root, Priority.ALWAYS);
        return root;
    }

    private void configureControls() {
        searchButton.setOnAction(event -> search(searchField.getText()));
        searchField.setOnAction(event -> search(searchField.getText()));
        searchButton.getStyleClass().add("server-primary");
        installButton.getStyleClass().add("server-primary");
        removeButton.getStyleClass().add("server-danger");
    }

    private ListCell<ModrinthVersion> versionCell() {
        return new ListCell<>() {
            @Override protected void updateItem(ModrinthVersion item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    return;
                }
                String number = item.getVersionNumber() == null ? item.getId() : item.getVersionNumber();
                String type = item.getVersionType() == null ? "release" : item.getVersionType();
                setText(number + " · " + type);
            }
        };
    }

    private void search(String query) {
        searchButton.setDisable(true);
        browseStatus.setText(Localization.text("serverPlugins.searching"));
        UiExecutor.shared().execute(() -> {
            try {
                List<ModrinthSearchHit> result = service.search(query);
                UiExecutor.shared().dispatchToUi(() -> {
                    projects.getItems().setAll(result);
                    searchButton.setDisable(false);
                    browseStatus.setText(result.isEmpty()
                            ? Localization.text("serverPlugins.noResults")
                            : Localization.text("serverPlugins.resultsPrefix") + result.size());
                });
            } catch (Exception failure) {
                UiExecutor.shared().dispatchToUi(() -> {
                    searchButton.setDisable(false);
                    browseStatus.setText(Localization.text("serverPlugins.searchFailed") + errorMessage(failure));
                });
            }
        });
    }

    private void loadVersions(ModrinthSearchHit project) {
        browseStatus.setText(Localization.text("serverPlugins.loadingVersions"));
        UiExecutor.shared().execute(() -> {
            try {
                List<ModrinthVersion> result = service.versions(project.getProjectId());
                UiExecutor.shared().dispatchToUi(() -> {
                    if (selectedProject != project) return;
                    versions.getItems().setAll(result);
                    versions.setDisable(false);
                    if (!result.isEmpty()) versions.getSelectionModel().selectFirst();
                    browseStatus.setText(result.isEmpty()
                            ? Localization.text("serverPlugins.noVersions")
                            : Localization.text("serverPlugins.versionsLoadedPrefix") + result.size());
                });
            } catch (Exception failure) {
                UiExecutor.shared().dispatchToUi(() -> {
                    if (selectedProject != project) return;
                    versions.setDisable(true);
                    browseStatus.setText(Localization.text("serverPlugins.versionsFailed") + errorMessage(failure));
                });
            }
        });
    }

    private void updateReleaseDetails(ModrinthVersion version) {
        if (version == null) {
            releaseDetails.setText(Localization.text("serverPlugins.selectRelease"));
            return;
        }
        String games = version.getGameVersions() == null || version.getGameVersions().isEmpty()
                ? "Not specified" : String.join(", ", version.getGameVersions());
        String loaders = version.getLoaders() == null || version.getLoaders().isEmpty()
                ? "Not specified" : String.join(", ", version.getLoaders());
        long requiredDependencies = version.getDependencies() == null ? 0
                : version.getDependencies().stream()
                .filter(java.util.Objects::nonNull)
                .filter(dependency -> dependency.isRequired())
                .count();
        releaseDetails.setText("Minecraft: " + games + "\nServer software: " + loaders
                + "\nDownloads: " + String.format(Locale.ROOT, "%,d", version.getDownloads())
                + "\nRequired dependencies: " + requiredDependencies
                + "\n" + Localization.text("serverPlugins.compatibilityNotice"));
    }

    private void installSelected() {
        ModrinthVersion selected = versions.getValue();
        ModrinthSearchHit project = selectedProject;
        if (selected == null || project == null) return;
        installButton.setDisable(true);
        searchButton.setDisable(true);
        browseStatus.setText(Localization.text("serverPlugins.installing"));
        UiExecutor.shared().execute(() -> {
            try {
                service.install(serverId, project.getProjectId(), selected, message ->
                        UiExecutor.shared().dispatchToUi(() -> browseStatus.setText(message)));
                UiExecutor.shared().dispatchToUi(() -> {
                    searchButton.setDisable(false);
                    installButton.setDisable(false);
                    browseStatus.setText(Localization.text("serverPlugins.installed"));
                    loadInstalled();
                });
            } catch (Exception failure) {
                UiExecutor.shared().dispatchToUi(() -> {
                    searchButton.setDisable(false);
                    installButton.setDisable(versions.getValue() == null);
                    browseStatus.setText(Localization.text("serverPlugins.installFailed") + errorMessage(failure));
                });
            }
        });
    }

    private void loadInstalled() {
        installedStatus.setText(Localization.text("serverPlugins.loadingInstalled"));
        UiExecutor.shared().execute(() -> {
            try {
                List<ServerPluginManagerService.InstalledPlugin> result = service.installed(serverId);
                UiExecutor.shared().dispatchToUi(() -> {
                    installed.getItems().setAll(result);
                    installedStatus.setText(result.isEmpty()
                            ? Localization.text("serverPlugins.noInstalled")
                            : Localization.text("serverPlugins.installedCountPrefix") + result.size());
                });
            } catch (Exception failure) {
                UiExecutor.shared().dispatchToUi(() ->
                        installedStatus.setText(Localization.text("serverPlugins.loadInstalledFailed")
                                + errorMessage(failure)));
            }
        });
    }

    private void removeSelected() {
        ServerPluginManagerService.InstalledPlugin plugin = installed.getSelectionModel().getSelectedItem();
        if (plugin == null) return;
        Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION);
        confirmation.initOwner(dialog.getDialogPane().getScene().getWindow());
        confirmation.setTitle(Localization.text("serverPlugins.removeTitle"));
        confirmation.setHeaderText(Localization.text("serverPlugins.removeQuestion") + plugin.filename());
        confirmation.setContentText(Localization.text("serverPlugins.removeWarning"));
        if (confirmation.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
        removeButton.setDisable(true);
        UiExecutor.shared().execute(() -> {
            try {
                service.remove(serverId, plugin.filename());
                UiExecutor.shared().dispatchToUi(() -> {
                    installedStatus.setText(Localization.text("serverPlugins.removed"));
                    loadInstalled();
                });
            } catch (Exception failure) {
                UiExecutor.shared().dispatchToUi(() -> {
                    removeButton.setDisable(false);
                    installedStatus.setText(Localization.text("serverPlugins.removeFailed") + errorMessage(failure));
                });
            }
        });
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024L) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private static String errorMessage(Throwable failure) {
        return failure.getMessage() == null
                ? failure.getClass().getSimpleName() : failure.getMessage();
    }
}
