package dev.itsdropper.vanta.ui.components;

import dev.itsdropper.vanta.ui.VantaUI;
import dev.itsdropper.vanta.ui.kit.VantaLogo;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Top navigation: the logo, four primary destinations, one menu for everything
 * else, and Settings. It replaces the sidebar so the version artwork can use the
 * full width of the window.
 */
public final class TopNav extends HBox {

    private static final List<Sidebar.Page> PRIMARY = List.of(
            Sidebar.Page.HOME, Sidebar.Page.INSTANCES, Sidebar.Page.MODS, Sidebar.Page.SKIN);
    private static final List<Sidebar.Page> MORE = List.of(
            Sidebar.Page.ACCOUNTS, Sidebar.Page.STATS, Sidebar.Page.STATE, Sidebar.Page.CRASH_LAB,
            Sidebar.Page.LOGS, Sidebar.Page.SERVERS, Sidebar.Page.DOWNLOADS, Sidebar.Page.EXPERIMENTAL);

    private final Map<Sidebar.Page, Button> links = new EnumMap<>(Sidebar.Page.class);
    private final Button moreButton = new Button("More");
    private final Button settingsButton;
    private final ContextMenu moreMenu = new ContextMenu();
    private Consumer<Sidebar.Page> listener;

    public TopNav() {
        getStyleClass().add("top-nav");
        setAlignment(Pos.CENTER_LEFT);
        setSpacing(4);

        HBox brand = new HBox(8, VantaLogo.mark(26), VantaLogo.wordmark(17));
        brand.setAlignment(Pos.CENTER_LEFT);
        brand.getStyleClass().add("top-nav-brand");
        brand.setAccessibleText("Vanta");
        getChildren().add(brand);

        Region gap = new Region();
        gap.setMinWidth(24);
        gap.setPrefWidth(24);
        getChildren().add(gap);

        for (Sidebar.Page page : PRIMARY) {
            Button link = link(page);
            links.put(page, link);
            getChildren().add(link);
        }

        moreButton.getStyleClass().addAll("top-nav-link", "top-nav-more");
        moreButton.setGraphic(IconView.create(IconView.Type.MORE, 16));
        moreButton.setAccessibleText("More pages");
        moreButton.setTooltip(new Tooltip("Accounts, tools and logs"));
        moreButton.setOnAction(event -> {
            if (moreMenu.isShowing()) {
                moreMenu.hide();
            } else {
                moreMenu.show(moreButton, javafx.geometry.Side.BOTTOM, 0, 6);
            }
        });
        buildMoreMenu();
        getChildren().add(moreButton);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        getChildren().add(spacer);

        settingsButton = link(Sidebar.Page.SETTINGS);
        settingsButton.setGraphic(IconView.create(IconView.Type.SETTINGS, 18));
        settingsButton.setGraphicTextGap(8);
        settingsButton.getStyleClass().add("top-nav-settings");
        links.put(Sidebar.Page.SETTINGS, settingsButton);
        getChildren().add(settingsButton);
        HBox.setMargin(settingsButton, new Insets(0, 12, 0, 0));
    }

    private Button link(Sidebar.Page page) {
        Button button = new Button(page.title());
        button.getStyleClass().add("top-nav-link");
        int shortcut = page.shortcutNumber();
        button.setTooltip(new Tooltip(shortcut > 0 ? page.title() + "  ·  Ctrl+" + shortcut : page.title()));
        button.setAccessibleText(page.title() + " page");
        button.setOnAction(event -> choose(page));
        VantaUI.styleButton(button, VantaUI.ButtonVariant.NAVIGATION);
        return button;
    }

    private void buildMoreMenu() {
        moreMenu.getStyleClass().add("top-nav-menu");
        for (Sidebar.Page page : MORE) {
            Button entry = new Button(page.title(), IconView.create(page.iconType(), 16));
            entry.getStyleClass().add("top-nav-menu-entry");
            entry.setMaxWidth(Double.MAX_VALUE);
            entry.setGraphicTextGap(10);
            entry.setAlignment(Pos.CENTER_LEFT);
            entry.setAccessibleText(page.title() + " page");
            entry.setOnAction(event -> {
                moreMenu.hide();
                choose(page);
            });
            Label hint = new Label(page.description());
            hint.getStyleClass().add("top-nav-menu-hint");
            VBox row = new VBox(0, entry, hint);
            CustomMenuItem item = new CustomMenuItem(row, false);
            item.getStyleClass().add("top-nav-menu-item");
            moreMenu.getItems().add(item);
            links.put(page, entry);
        }
    }

    private void choose(Sidebar.Page page) {
        setSelectedPage(page);
        if (listener != null) {
            listener.accept(page);
        }
    }

    public void setOnPageSelected(Consumer<Sidebar.Page> listener) {
        this.listener = listener;
        setSelectedPage(Sidebar.Page.HOME);
    }

    public void setSelectedPage(Sidebar.Page selected) {
        links.forEach((page, button) -> button.getStyleClass().remove("top-nav-active"));
        moreButton.getStyleClass().remove("top-nav-active");
        Button target = links.get(selected);
        if (target != null && (PRIMARY.contains(selected) || selected == Sidebar.Page.SETTINGS)) {
            target.getStyleClass().add("top-nav-active");
        } else if (MORE.contains(selected)) {
            moreButton.getStyleClass().add("top-nav-active");
        }
    }

    static Insets framePadding() {
        return new Insets(6, 20, 8, 20);
    }
}
