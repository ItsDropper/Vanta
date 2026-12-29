package dev.itsdropper.vanta.ui;

import dev.itsdropper.vanta.ui.Localization;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Tooltip;
import javafx.scene.Node;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.Priority;
import javafx.scene.shape.SVGPath;
import javafx.stage.Stage;

import java.util.function.Consumer;

import dev.itsdropper.vanta.launcher.service.AccountService;
import dev.itsdropper.vanta.launcher.update.UpdateInfo;
import dev.itsdropper.vanta.ui.components.AccountSwitcher;

public class TitleBar extends HBox {

    private double dragX;
    private double dragY;
    /** Puts the navigation in the title bar's own row; it takes all free space so only one header row is needed. */
    public void setNavigation(javafx.scene.Node navigation) {
        HBox.setHgrow(navigation, Priority.ALWAYS);
        // The navigation takes the free width itself, so Settings sits next to the account.
        HBox.setHgrow(spacer, Priority.NEVER);
        getChildren().add(0, navigation);
    }

    private boolean draggingWindow;

    private final Region spacer = new Region();

    private final Button updateButton;

    private Consumer<UpdateInfo> updateAction;

    private UpdateInfo currentUpdate;

    public TitleBar(
            Stage stage,
            AccountService accountService
    ) {

        getStyleClass().add(
                "title-bar"
        );

        // Vanta disables JavaFX implicit exit while its window is hidden
        // during Minecraft gameplay. Closing the window must therefore use
        // the application shutdown path, which also stops services and reaps
        // launcher-owned helper processes before terminating the JVM.
        stage.setOnCloseRequest(event ->
                dev.itsdropper.vanta.LauncherProcessLifecycle.exit()
        );

        setAlignment(
                Pos.CENTER_RIGHT
        );

        // =========================================================
        // ACCOUNT SWITCHER
        // =========================================================

        AccountSwitcher accountSwitcher =
                new AccountSwitcher(
                        accountService
                );

        // =========================================================
        // UPDATE BUTTON
        // =========================================================

        updateButton =
                new Button(
                        Localization.text("titleBar.updateAvailable")
                );

        updateButton.getStyleClass().add(
                "title-bar-update"
        );

        updateButton.setOnAction(event -> {

            if (updateAction != null) {

                updateAction.accept(
                        currentUpdate
                );
            }
        });

        updateButton.setVisible(
                false
        );

        updateButton.setManaged(
                false
        );


        // =========================================================
        // WINDOW ICONS
        // =========================================================

        SVGPath minimizeIcon =
                new SVGPath();

        minimizeIcon.setContent(
                "M 3 8 L 13 8"
        );

        SVGPath maximizeIcon =
                new SVGPath();

        maximizeIcon.setContent(
                "M 3 3 L 13 3 L 13 13 L 3 13 Z"
        );

        SVGPath restoreIcon =
                new SVGPath();

        restoreIcon.setContent(
                "M 5 5 L 13 5 L 13 13 L 5 13 Z " +
                        "M 3 3 L 3 11 L 5 11 L 5 5 " +
                        "L 11 5 L 11 3 Z"
        );

        SVGPath closeIcon =
                new SVGPath();

        closeIcon.setContent(
                "M 4 4 L 12 12 M 12 4 L 4 12"
        );

        // =========================================================
        // BUTTONS
        // =========================================================

        Button minimize =
                new Button();

        Button maximize =
                new Button();

        Button close =
                new Button();

        minimize.setGraphic(
                minimizeIcon
        );

        maximize.setGraphic(
                maximizeIcon
        );

        close.setGraphic(
                closeIcon
        );

        minimize.setAccessibleText(Localization.text("titleBar.minimizeAccessible"));
        maximize.setAccessibleText(Localization.text("titleBar.maximizeAccessible"));
        close.setAccessibleText(Localization.text("titleBar.exitAccessible"));
        minimize.setTooltip(new Tooltip(Localization.text("titleBar.minimize")));
        maximize.setTooltip(new Tooltip(Localization.text("titleBar.maximize")));
        close.setTooltip(new Tooltip(Localization.text("titleBar.exitAccessible")));

        minimize.getStyleClass().add(
                "title-bar-button"
        );

        maximize.getStyleClass().add(
                "title-bar-button"
        );

        close.getStyleClass().add(
                "title-bar-close"
        );

        // =========================================================
        // WINDOW ACTIONS
        // =========================================================

        minimize.setOnAction(event ->
                stage.setIconified(
                        true
                )
        );

        maximize.setOnAction(event -> {

            stage.setMaximized(
                    !stage.isMaximized()
            );

            maximize.setGraphic(
                    stage.isMaximized()
                            ? restoreIcon
                            : maximizeIcon
            );
        });

        close.setOnAction(event -> stage.close());

        // =========================================================
        // LAYOUT
        // =========================================================

        HBox.setHgrow(
                spacer,
                Priority.ALWAYS
        );

        // The wordmark lives in the sidebar; the title bar is drag space,
        // account and window controls only.
        getChildren().addAll(
                spacer,
                accountSwitcher,
                updateButton,
                minimize,
                maximize,
                close
        );

        // =========================================================
        // WINDOW DRAGGING
        // =========================================================

        setOnMousePressed(event -> {
            draggingWindow = !isInteractiveTarget(event.getTarget());
            if (!draggingWindow) return;

            dragX = event.getScreenX() - stage.getX();
            dragY = event.getScreenY() - stage.getY();

            if (event.getClickCount() == 2) {
                stage.setMaximized(!stage.isMaximized());
                maximize.setGraphic(stage.isMaximized() ? restoreIcon : maximizeIcon);
                draggingWindow = false;
                event.consume();
            }
        });

        setOnMouseDragged(event -> {
            if (!draggingWindow || stage.isMaximized()) return;
            stage.setX(event.getScreenX() - dragX);
            stage.setY(event.getScreenY() - dragY);
        });

        setOnMouseReleased(event -> draggingWindow = false);
    }

    private boolean isInteractiveTarget(Object target) {
        if (!(target instanceof Node node)) return false;
        Node current = node;
        while (current != null && current != this) {
            if (current instanceof Button
                    || current.getStyleClass().contains("account-switcher")) {
                return true;
            }
            current = current.getParent();
        }
        return false;
    }

    public void showUpdate(
            UpdateInfo updateInfo
    ) {

        currentUpdate =
                updateInfo;

        updateButton.setText(
                Localization.text("titleBar.update")
        );

        updateButton.setVisible(
                true
        );

        updateButton.setManaged(
                true
        );
    }

    public void setUpdateAction(
            Consumer<UpdateInfo> action
    ) {

        updateAction =
                action;
    }

}
