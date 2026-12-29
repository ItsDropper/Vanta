package dev.itsdropper.vanta.ui.kit;

import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/**
 * A settings group as an open row: its title sits in a left column and the controls to the right,
 * stacking when the window is narrow.
 */
public final class SettingsBand extends VBox {
    private static final double TITLE_COLUMN = 210;
    private static final double STACK_BELOW = 620;

    private final Label heading;
    private boolean stacked;

    public SettingsBand(Label heading, double spacing) {
        super(spacing);
        this.heading = heading;
        heading.setManaged(false);
        heading.setWrapText(true);
        getChildren().add(heading);
        applyPadding(false);
        widthProperty().addListener((observable, old, width) -> {
            boolean narrow = width.doubleValue() < STACK_BELOW;
            if (narrow != stacked) {
                stacked = narrow;
                applyPadding(narrow);
            }
        });
    }

    private void applyPadding(boolean narrow) {
        // Inline style: the .settings-card stylesheet padding would override setPadding().
        setStyle(narrow ? "-fx-padding: 46 4 22 4;" : "-fx-padding: 20 4 22 " + (int) TITLE_COLUMN + ";");
    }

    private double headingWidth() {
        return stacked ? Math.max(0, getWidth() - 8) : TITLE_COLUMN - 24;
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        double width = headingWidth();
        heading.resizeRelocate(4, 20, width, heading.prefHeight(width));
    }

    @Override
    protected double computePrefHeight(double width) {
        return Math.max(super.computePrefHeight(width), heading.prefHeight(TITLE_COLUMN - 24) + 40);
    }
}
