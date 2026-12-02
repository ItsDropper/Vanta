package dev.itsdropper.vanta.ui.views;

import dev.itsdropper.vanta.launcher.instance.InstanceTemplateService;
import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.launcher.service.MultiLaunchService;
import dev.itsdropper.vanta.ui.Localization;
import dev.itsdropper.vanta.ui.async.UiExecutor;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Window;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.util.List;
import java.util.Locale;

/** UI for saving world-free instance templates and restoring new instances from them. */
public final class InstanceTemplatesDialog {
    private final MultiLaunchService launchService;
    private final Runnable onRestored;
    private final Dialog<Void> dialog = new Dialog<>();
    private final ComboBox<Instance> sourceInstances = new ComboBox<>();
    private final TextField templateName = new TextField();
    private final Button saveButton = new Button(Localization.text("instances.templateSave"));
    private final ListView<InstanceTemplateService.Template> templates = new ListView<>();
    private final Button restoreButton = new Button(Localization.text("instances.templateCreate"));
    private final Button deleteButton = new Button(Localization.text("common.delete"));
    private final Label status = new Label();

    private InstanceTemplatesDialog(
            Window owner,
            List<Instance> instances,
            String selectedId,
            MultiLaunchService launchService,
            Runnable onRestored
    ) {
        this.launchService = launchService;
        this.onRestored = onRestored;
        dialog.setTitle(Localization.text("instances.templatesTitle"));
        dialog.setHeaderText(Localization.text("instances.templatesDescription"));
        if (owner != null) dialog.initOwner(owner);
        dialog.getDialogPane().getButtonTypes().setAll(ButtonType.CLOSE);
        dialog.getDialogPane().setContent(createContent());
        dialog.getDialogPane().setPrefSize(760, 560);
        dialog.setResizable(true);

        sourceInstances.getItems().setAll(instances == null ? List.of() : instances);
        sourceInstances.setCellFactory(list -> instanceCell());
        sourceInstances.setButtonCell(instanceCell());
        Instance selected = sourceInstances.getItems().stream()
                .filter(instance -> selectedId != null && selectedId.equals(instance.getId()))
                .findFirst().orElse(sourceInstances.getItems().isEmpty() ? null : sourceInstances.getItems().get(0));
        sourceInstances.getSelectionModel().select(selected);
        if (selected != null) templateName.setText(selected.getName() + " Template");
        sourceInstances.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, value) -> {
            if (value != null && (templateName.getText() == null || templateName.getText().isBlank()
                    || oldValue == null || templateName.getText().equals(oldValue.getName() + " Template"))) {
                templateName.setText(value.getName() + " Template");
            }
        });

        configureControls();
        reloadTemplates();
    }

    public static void open(
            Window owner,
            List<Instance> instances,
            String selectedId,
            MultiLaunchService launchService,
            Runnable onRestored
    ) {
        new InstanceTemplatesDialog(owner, instances, selectedId, launchService, onRestored).dialog.show();
    }

    private Node createContent() {
        sourceInstances.setMaxWidth(Double.MAX_VALUE);
        templateName.setPromptText(Localization.text("instances.templateNamePrompt"));
        templateName.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(sourceInstances, Priority.ALWAYS);
        HBox.setHgrow(templateName, Priority.ALWAYS);
        GridPane saveForm = new GridPane();
        saveForm.setHgap(10);
        saveForm.setVgap(8);
        saveForm.add(new Label(Localization.text("instances.templateSource")), 0, 0);
        saveForm.add(sourceInstances, 1, 0);
        saveForm.add(new Label(Localization.text("instances.templateName")), 0, 1);
        saveForm.add(templateName, 1, 1);
        ColumnConstraints labelColumn = new ColumnConstraints();
        ColumnConstraints fieldColumn = new ColumnConstraints();
        fieldColumn.setHgrow(Priority.ALWAYS);
        saveForm.getColumnConstraints().addAll(labelColumn, fieldColumn);

        VBox savePanel = new VBox(10,
                new Label(Localization.text("instances.templateSaveDescription")),
                saveForm, saveButton);
        savePanel.getStyleClass().add("server-panel");
        savePanel.setPadding(new Insets(14));

        templates.setCellFactory(list -> new ListCell<>() {
            @Override protected void updateItem(InstanceTemplateService.Template item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                Label title = new Label(item.name());
                title.getStyleClass().add("server-section-title");
                String summary;
                if (item.isValid()) {
                    var verification = item.verification();
                    summary = "Minecraft " + verification.minecraftVersion() + " · "
                            + verification.loader() + " · " + verification.entryCount() + " files";
                } else {
                    summary = Localization.text("instances.templateInvalid") + ": " + item.validationError();
                }
                Label details = new Label(summary);
                details.setWrapText(true);
                details.getStyleClass().add("server-section-subtitle");
                VBox content = new VBox(4, title, details);
                content.setPadding(new Insets(8));
                setGraphic(content);
                setText(null);
            }
        });
        templates.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, value) -> {
            restoreButton.setDisable(value == null || !value.isValid());
            deleteButton.setDisable(value == null);
        });
        restoreButton.setDisable(true);
        deleteButton.setDisable(true);

        HBox actions = new HBox(8, restoreButton, deleteButton);
        actions.setAlignment(Pos.CENTER_RIGHT);
        VBox listPanel = new VBox(8,
                new Label(Localization.text("instances.templateLibrary")),
                templates, actions);
        listPanel.getStyleClass().add("server-panel");
        listPanel.setPadding(new Insets(14));
        VBox.setVgrow(templates, Priority.ALWAYS);
        VBox root = new VBox(12, savePanel, listPanel, status);
        VBox.setVgrow(listPanel, Priority.ALWAYS);
        root.setPadding(new Insets(8, 0, 0, 0));
        return root;
    }

    private void configureControls() {
        saveButton.getStyleClass().add("server-primary");
        restoreButton.getStyleClass().add("server-primary");
        deleteButton.getStyleClass().add("server-danger");
        saveButton.setOnAction(event -> saveTemplate());
        restoreButton.setOnAction(event -> restoreSelected());
        deleteButton.setOnAction(event -> deleteSelected());
        sourceInstances.setDisable(sourceInstances.getItems().isEmpty());
        saveButton.setDisable(sourceInstances.getItems().isEmpty());
    }

    private ListCell<Instance> instanceCell() {
        return new ListCell<>() {
            @Override protected void updateItem(Instance item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null
                        : item.getName() + " · " + item.getMinecraftVersion() + " · " + item.getDisplayLoader());
            }
        };
    }

    private void saveTemplate() {
        Instance source = sourceInstances.getValue();
        String name = templateName.getText() == null ? "" : templateName.getText().trim();
        if (source == null || name.isBlank()) {
            status.setText(Localization.text("instances.templateMissingSourceOrName"));
            return;
        }
        if (launchService.isRunning(source)) {
            status.setText(Localization.text("instances.templateStopFirst"));
            return;
        }
        saveButton.setDisable(true);
        status.setText(Localization.text("instances.templateSaving"));
        UiExecutor.shared().execute(() -> {
            try {
                InstanceTemplateService.save(source, name, false);
                UiExecutor.shared().dispatchToUi(() -> {
                    saveButton.setDisable(false);
                    status.setText(Localization.text("instances.templateSaved"));
                    reloadTemplates();
                });
            } catch (FileAlreadyExistsException exists) {
                UiExecutor.shared().dispatchToUi(() -> {
                    saveButton.setDisable(false);
                    Alert replace = new Alert(Alert.AlertType.CONFIRMATION);
                    replace.initOwner(dialog.getDialogPane().getScene().getWindow());
                    replace.setTitle(Localization.text("instances.templateReplaceTitle"));
                    replace.setHeaderText(Localization.text("instances.templateReplaceQuestion") + name + "?");
                    replace.setContentText(Localization.text("instances.templateReplaceWarning"));
                    if (replace.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) {
                        saveButton.setDisable(true);
                        UiExecutor.shared().execute(() -> {
                            try {
                                InstanceTemplateService.save(source, name, true);
                                UiExecutor.shared().dispatchToUi(() -> {
                                    saveButton.setDisable(false);
                                    status.setText(Localization.text("instances.templateSaved"));
                                    reloadTemplates();
                                });
                            } catch (Exception failure) {
                                UiExecutor.shared().dispatchToUi(() -> {
                                    saveButton.setDisable(false);
                                    status.setText(Localization.text("instances.templateSaveFailed") + errorMessage(failure));
                                });
                            }
                        });
                    }
                });
            } catch (Exception failure) {
                UiExecutor.shared().dispatchToUi(() -> {
                    saveButton.setDisable(false);
                    status.setText(Localization.text("instances.templateSaveFailed") + errorMessage(failure));
                });
            }
        });
    }

    private void reloadTemplates() {
        status.setText(Localization.text("instances.templateLoading"));
        UiExecutor.shared().execute(() -> {
            try {
                List<InstanceTemplateService.Template> result = InstanceTemplateService.list();
                UiExecutor.shared().dispatchToUi(() -> {
                    templates.getItems().setAll(result);
                    status.setText(result.isEmpty()
                            ? Localization.text("instances.templateEmpty")
                            : Localization.text("instances.templateCountPrefix") + result.size());
                });
            } catch (Exception failure) {
                UiExecutor.shared().dispatchToUi(() ->
                        status.setText(Localization.text("instances.templateLoadFailed") + errorMessage(failure)));
            }
        });
    }

    private void restoreSelected() {
        InstanceTemplateService.Template selected = templates.getSelectionModel().getSelectedItem();
        if (selected == null || !selected.isValid()) return;
        TextInputDialog nameDialog = new TextInputDialog(selected.name() + " (Copy)");
        nameDialog.initOwner(dialog.getDialogPane().getScene().getWindow());
        nameDialog.setTitle(Localization.text("instances.templateCreate"));
        nameDialog.setHeaderText(Localization.text("instances.templateNewInstanceName"));
        nameDialog.setContentText(Localization.text("instances.templateName"));
        String name = nameDialog.showAndWait().orElse("").trim();
        if (name.isBlank()) return;

        restoreButton.setDisable(true);
        status.setText(Localization.text("instances.templateRestoring"));
        UiExecutor.shared().execute(() -> {
            try {
                Instance restored = InstanceTemplateService.restore(selected.archive(), name);
                UiExecutor.shared().dispatchToUi(() -> {
                    status.setText(Localization.text("instances.templateCreatedPrefix") + restored.getName());
                    restoreButton.setDisable(false);
                    if (onRestored != null) onRestored.run();
                });
            } catch (Exception failure) {
                UiExecutor.shared().dispatchToUi(() -> {
                    restoreButton.setDisable(false);
                    status.setText(Localization.text("instances.templateCreateFailed") + errorMessage(failure));
                });
            }
        });
    }

    private void deleteSelected() {
        InstanceTemplateService.Template selected = templates.getSelectionModel().getSelectedItem();
        if (selected == null) return;
        Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION);
        confirmation.initOwner(dialog.getDialogPane().getScene().getWindow());
        confirmation.setTitle(Localization.text("instances.templateDeleteTitle"));
        confirmation.setHeaderText(Localization.text("instances.templateDeleteQuestion") + selected.name() + "?");
        confirmation.setContentText(Localization.text("instances.templateDeleteWarning"));
        if (confirmation.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
        deleteButton.setDisable(true);
        UiExecutor.shared().execute(() -> {
            try {
                InstanceTemplateService.delete(selected.archive());
                UiExecutor.shared().dispatchToUi(() -> {
                    status.setText(Localization.text("instances.templateDeleted"));
                    reloadTemplates();
                });
            } catch (Exception failure) {
                UiExecutor.shared().dispatchToUi(() -> {
                    deleteButton.setDisable(false);
                    status.setText(Localization.text("instances.templateDeleteFailed") + errorMessage(failure));
                });
            }
        });
    }

    private static String errorMessage(Throwable failure) {
        return failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
    }
}
