package dev.itsdropper.vanta.ui.kit;

import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;

import java.util.List;

/**
 * Responsive card grid: up to {@code maxColumns} equal columns, each at least
 * {@code minCard} wide. In list mode every card takes a full row.
 *
 * <p>Layout is a pure function of the width: every pass puts the cards in the
 * same place and nothing here changes a property while laying out. The earlier
 * FlowPane-based grid rewrote its children's widths and its own wrap length
 * during layout, which re-triggered layout, so cards shifted while scrolling.
 * With a fixed {@code rowHeight} every card is the same height, so the content
 * height never depends on how a description wraps.</p>
 */
public final class CardGrid extends Pane {

    private final double gap;
    private final double minCard;
    private final int maxColumns;
    private boolean grid = true;
    private double rowHeight = -1;

    public CardGrid(double gap, double minCard, int maxColumns) {
        this.gap = gap;
        this.minCard = minCard;
        this.maxColumns = maxColumns;
    }

    public void setGrid(boolean grid) {
        if (this.grid != grid) {
            this.grid = grid;
            requestLayout();
        }
    }

    /** Fixes the height of every card in grid mode; a negative value sizes rows by their tallest card. */
    public void setRowHeight(double rowHeight) {
        this.rowHeight = rowHeight;
        requestLayout();
    }

    private boolean centered;

    /** Compatibility with the FlowPane this replaced: CENTER stretches a lone placeholder. */
    public void setAlignment(javafx.geometry.Pos pos) {
        setCentered(pos == javafx.geometry.Pos.CENTER);
    }

    public void setCentered(boolean centered) {
        this.centered = centered;
        requestLayout();
    }

    @Override
    protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override
    protected double computePrefWidth(double height) {
        return minCard;
    }

    @Override
    protected double computePrefHeight(double width) {
        Insets in = getInsets();
        double available = (width < 0 ? minCard : width) - in.getLeft() - in.getRight();
        List<Node> nodes = getManagedChildren();
        if (nodes.isEmpty()) {
            return in.getTop() + in.getBottom();
        }
        int columns = columnsFor(available);
        double cell = cellWidth(available, columns);
        double total = 0;
        int rows = 0;
        for (int start = 0; start < nodes.size(); start += columns) {
            total += rowHeightOf(nodes, start, columns, cell);
            rows++;
        }
        return in.getTop() + total + Math.max(0, rows - 1) * gap + in.getBottom();
    }

    @Override
    protected void layoutChildren() {
        Insets in = getInsets();
        double available = getWidth() - in.getLeft() - in.getRight();
        List<Node> nodes = getManagedChildren();
        if (available <= 0 || nodes.isEmpty()) {
            return;
        }
        int columns = columnsFor(available);
        double cell = cellWidth(available, columns);
        double y = in.getTop();
        for (int start = 0; start < nodes.size(); start += columns) {
            double height = rowHeightOf(nodes, start, columns, cell);
            int end = Math.min(nodes.size(), start + columns);
            for (int i = start; i < end; i++) {
                Node node = nodes.get(i);
                double x = in.getLeft() + (i - start) * (cell + gap);
                double h = height;
                if (centered && nodes.size() == 1) {
                    node.resizeRelocate(in.getLeft(), y, available, Math.max(h, height));
                } else {
                    node.resizeRelocate(Math.floor(x), Math.floor(y), cell, h);
                }
            }
            y += height + gap;
        }
    }

    private int columnsFor(double available) {
        if (!grid || available <= 0) {
            return 1;
        }
        return Math.max(1, Math.min(maxColumns, (int) ((available + gap) / (minCard + gap))));
    }

    private double cellWidth(double available, int columns) {
        return Math.max(0, Math.floor((available - (columns - 1) * gap) / columns));
    }

    private double rowHeightOf(List<Node> nodes, int start, int columns, double cell) {
        if (grid && rowHeight > 0) {
            return rowHeight;
        }
        double tallest = 0;
        int end = Math.min(nodes.size(), start + columns);
        for (int i = start; i < end; i++) {
            tallest = Math.max(tallest, nodes.get(i).prefHeight(cell));
        }
        return tallest;
    }

    /** Kept for callers that set a minimum size on the grid itself. */
    public static void lockWidth(Region region, double width) {
        region.setMinWidth(0);
        region.setPrefWidth(width);
        region.setMaxWidth(width);
    }
}
