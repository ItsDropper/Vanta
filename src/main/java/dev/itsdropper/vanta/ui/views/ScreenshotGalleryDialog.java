package dev.itsdropper.vanta.ui.views;

import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.ui.Localization;
import dev.itsdropper.vanta.ui.async.UiExecutor;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** One searchable, cross-instance view of every local Minecraft screenshot. */
public final class ScreenshotGalleryDialog {
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private final Window owner;
    private final List<Instance> instances;
    private final Dialog<Void> dialog = new Dialog<>();
    private final TextField search = new TextField();
    private final FlowPane grid = new FlowPane(14, 14);
    private final Label status = new Label();
    private final Button openFolder = new Button(Localization.text("screenshots.openFolder"));
    private final Button copy = new Button(Localization.text("common.copy"));
    private final Button saveAs = new Button(Localization.text("screenshots.saveAs"));
    private final Button delete = new Button(Localization.text("common.delete"));
    private final List<Screenshot> allScreenshots = new ArrayList<>();
    private Screenshot selected;

    private ScreenshotGalleryDialog(Window owner, List<Instance> instances) {
        this.owner = owner;
        this.instances = instances == null ? List.of() : List.copyOf(instances);
        dialog.setTitle(Localization.text("screenshots.galleryTitle"));
        dialog.setHeaderText(Localization.text("screenshots.galleryDescription"));
        if (owner != null) dialog.initOwner(owner);
        dialog.getDialogPane().getButtonTypes().setAll(ButtonType.CLOSE);
        dialog.getDialogPane().setContent(createContent());
        dialog.getDialogPane().setPrefSize(980, 700);
        dialog.setResizable(true);
        configureActions();
        load();
    }

    public static void open(Window owner, List<Instance> instances) {
        new ScreenshotGalleryDialog(owner, instances).dialog.show();
    }

    private Node createContent() {
        search.setPromptText(Localization.text("screenshots.gallerySearch"));
        search.textProperty().addListener((observable, oldValue, newValue) -> render());
        search.setMaxWidth(Double.MAX_VALUE);
        Button refresh = new Button(Localization.text("common.refresh"));
        refresh.setOnAction(event -> load());
        HBox toolbar = new HBox(8, search, refresh, openFolder, copy, saveAs, delete);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(search, Priority.ALWAYS);

        grid.setAlignment(Pos.TOP_LEFT);
        grid.setPrefWrapLength(900);
        ScrollPane scroll = new ScrollPane(grid);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.viewportBoundsProperty().addListener((observable, oldValue, bounds) ->
                grid.setPrefWrapLength(Math.max(320, bounds.getWidth() - 12)));
        VBox.setVgrow(scroll, Priority.ALWAYS);

        VBox root = new VBox(12, toolbar, scroll, status);
        root.setPadding(new Insets(8, 0, 0, 0));
        return root;
    }

    private void configureActions() {
        openFolder.setDisable(true);
        copy.setDisable(true);
        saveAs.setDisable(true);
        delete.setDisable(true);
        openFolder.setOnAction(event -> openSelectedFolder());
        copy.setOnAction(event -> copySelected());
        saveAs.setOnAction(event -> saveSelectedAs());
        delete.setOnAction(event -> deleteSelected());
    }

    private void load() {
        status.setText(Localization.text("screenshots.galleryLoading"));
        UiExecutor.shared().execute(() -> {
            List<Screenshot> discovered = new ArrayList<>();
            int scannedInstances = 0;
            for (Instance instance : instances) {
                if (instance == null || instance.getDirectory() == null) continue;
                Path root = instance.getDirectory().toAbsolutePath().normalize();
                if (Files.isSymbolicLink(root) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) continue;
                scannedInstances++;
                Path directory = root.resolve("screenshots").normalize();
                if (!directory.startsWith(root) || Files.isSymbolicLink(directory)
                        || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) continue;
                final Path realRoot;
                final Path realDirectory;
                try {
                    realRoot = root.toRealPath();
                    realDirectory = directory.toRealPath();
                } catch (IOException inaccessible) {
                    continue;
                }
                if (!realDirectory.startsWith(realRoot)) continue;
                try (var files = Files.list(directory)) {
                    for (Path file : files.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                            .filter(path -> !Files.isSymbolicLink(path))
                            .filter(ScreenshotGalleryDialog::isScreenshot)
                            .toList()) {
                        try {
                            if (Files.size(file) > 128L * 1024L * 1024L) continue;
                            Path realFile = file.toRealPath();
                            if (!realFile.startsWith(realDirectory) || !realFile.getParent().equals(realDirectory)) continue;
                            discovered.add(new Screenshot(instance.getId(), instance.getName(),
                                    realDirectory, realFile,
                                    Files.getLastModifiedTime(realFile, LinkOption.NOFOLLOW_LINKS).toMillis(),
                                    Files.size(realFile)));
                        } catch (IOException ignored) { }
                    }
                } catch (IOException ignored) { }
            }
            discovered.sort(Comparator.comparingLong(Screenshot::modifiedAt).reversed());
            int count = scannedInstances;
            UiExecutor.shared().dispatchToUi(() -> {
                allScreenshots.clear();
                allScreenshots.addAll(discovered);
                selected = null;
                updateActions();
                render();
                status.setText(Localization.text("screenshots.galleryCountPrefix")
                        + discovered.size() + Localization.text("screenshots.galleryFrom")
                        + count + Localization.text("screenshots.galleryInstances"));
            });
        });
    }

    private void render() {
        String query = search.getText() == null ? "" : search.getText().trim().toLowerCase(Locale.ROOT);
        grid.getChildren().clear();
        if (selected != null && !matches(selected, query)) {
            selected = null;
            updateActions();
        }
        for (Screenshot screenshot : allScreenshots) {
            if (!matches(screenshot, query)) continue;
            grid.getChildren().add(createCard(screenshot));
        }
        if (grid.getChildren().isEmpty()) {
            Label empty = new Label(allScreenshots.isEmpty()
                    ? Localization.text("screenshots.galleryEmpty")
                    : Localization.text("screenshots.galleryNoMatches"));
            empty.getStyleClass().add("screenshots-status");
            grid.getChildren().add(empty);
        }
    }

    private Node createCard(Screenshot screenshot) {
        Image image = new Image(screenshot.file().toUri().toString(), 240, 135, true, true, true);
        ImageView previewImage = new ImageView(image);
        previewImage.setFitWidth(240);
        previewImage.setFitHeight(135);
        previewImage.setPreserveRatio(true);
        previewImage.setSmooth(true);
        StackPane preview = new StackPane(previewImage);
        preview.setPrefSize(240, 135);
        preview.getStyleClass().add("screenshot-preview");

        Label name = new Label(screenshot.file().getFileName().toString());
        name.setMaxWidth(240);
        name.getStyleClass().add("screenshot-name");
        Label source = new Label(screenshot.instanceName() + " · "
                + DATE_FORMAT.format(Instant.ofEpochMilli(screenshot.modifiedAt()))
                + " · " + formatSize(screenshot.sizeBytes()));
        source.setMaxWidth(240);
        source.setWrapText(true);
        source.getStyleClass().add("screenshot-instance");

        VBox card = new VBox(7, preview, name, source);
        card.setPadding(new Insets(9));
        card.setPrefWidth(262);
        card.setMinWidth(262);
        card.getStyleClass().add("screenshot-card");
        card.setUserData(screenshot);
        if (selected != null && selected.file().equals(screenshot.file())) {
            card.getStyleClass().add("screenshot-card-selected");
        }
        card.setOnMouseClicked(event -> {
            selected = screenshot;
            for (Node node : grid.getChildren()) {
                if (node instanceof VBox itemCard && itemCard.getUserData() instanceof Screenshot item) {
                    itemCard.getStyleClass().remove("screenshot-card-selected");
                    if (item.file().equals(screenshot.file())) itemCard.getStyleClass().add("screenshot-card-selected");
                }
            }
            updateActions();
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) {
                openPreview(screenshot);
            }
        });
        return card;
    }

    private void updateActions() {
        boolean available = selected != null && Files.isRegularFile(selected.file(), LinkOption.NOFOLLOW_LINKS)
                && !Files.isSymbolicLink(selected.file());
        openFolder.setDisable(!available);
        copy.setDisable(!available);
        saveAs.setDisable(!available);
        delete.setDisable(!available);
    }

    private void openPreview(Screenshot screenshot) {
        if (!isStillValid(screenshot)) return;
        Image image = new Image(screenshot.file().toUri().toString());
        ImageView view = new ImageView(image);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        view.setFitWidth(1100);
        view.setFitHeight(760);
        StackPane content = new StackPane(view);
        content.setPadding(new Insets(12));
        content.setStyle("-fx-background-color: #111318;");
        Stage preview = new Stage();
        if (owner != null) preview.initOwner(owner);
        preview.setTitle(screenshot.file().getFileName() + " · " + screenshot.instanceName());
        preview.setScene(new Scene(content, 1120, 790));
        preview.show();
    }

    private void openSelectedFolder() {
        if (!isStillValid(selected)) return;
        try {
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(selected.file().getParent().toFile());
            else status.setText(Localization.text("screenshots.folderUnavailable"));
        } catch (Exception failure) {
            status.setText(Localization.text("screenshots.openFailed") + errorMessage(failure));
        }
    }

    private void copySelected() {
        if (!isStillValid(selected)) return;
        try {
            Image image = new Image(selected.file().toUri().toString());
            if (image.isError()) throw new IOException("Screenshot image could not be decoded.");
            ClipboardContent content = new ClipboardContent();
            content.putImage(image);
            Clipboard.getSystemClipboard().setContent(content);
            status.setText(Localization.text("screenshots.copied"));
        } catch (Exception failure) {
            status.setText(Localization.text("screenshots.copyFailed") + errorMessage(failure));
        }
    }

    private void saveSelectedAs() {
        if (!isStillValid(selected)) return;
        FileChooser chooser = new FileChooser();
        chooser.setTitle(Localization.text("screenshots.saveTitle"));
        chooser.setInitialFileName(selected.file().getFileName().toString());
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                Localization.text("screenshots.imageFiles"), "*.png", "*.jpg", "*.jpeg"));
        java.io.File destination = chooser.showSaveDialog(dialog.getDialogPane().getScene().getWindow());
        if (destination == null) return;
        try {
            Files.copy(selected.file(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
            status.setText(Localization.text("screenshots.saved"));
        } catch (IOException failure) {
            status.setText(Localization.text("screenshots.saveFailed") + errorMessage(failure));
        }
    }

    private void deleteSelected() {
        if (!isStillValid(selected)) return;
        Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION);
        confirmation.initOwner(dialog.getDialogPane().getScene().getWindow());
        confirmation.setTitle(Localization.text("screenshots.deleteQuestion"));
        confirmation.setHeaderText(selected.file().getFileName().toString());
        confirmation.setContentText(Localization.text("screenshots.galleryDeleteWarning"));
        if (confirmation.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
        try {
            Files.delete(selected.file());
            selected = null;
            load();
        } catch (IOException failure) {
            status.setText(Localization.text("screenshots.deleteFailed") + errorMessage(failure));
        }
    }

    private static boolean matches(Screenshot screenshot, String query) {
        return query.isBlank()
                || screenshot.file().getFileName().toString().toLowerCase(Locale.ROOT).contains(query)
                || screenshot.instanceName().toLowerCase(Locale.ROOT).contains(query);
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024L) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private static boolean isScreenshot(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg");
    }

    private static boolean isStillValid(Screenshot screenshot) {
        return screenshot != null
                && screenshot.file().getParent().equals(screenshot.directory())
                && screenshot.file().startsWith(screenshot.directory())
                && !Files.isSymbolicLink(screenshot.directory())
                && !Files.isSymbolicLink(screenshot.file())
                && Files.isRegularFile(screenshot.file(), LinkOption.NOFOLLOW_LINKS);
    }

    private static String errorMessage(Throwable failure) {
        return failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
    }

    private record Screenshot(String instanceId, String instanceName, Path directory,
                              Path file, long modifiedAt, long sizeBytes) { }
}
