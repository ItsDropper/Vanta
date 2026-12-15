package dev.itsdropper.vanta.ui.views;

import dev.itsdropper.vanta.ui.async.UiExecutor;
import dev.itsdropper.vanta.ui.components.PageHeader;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Live game output with search, level filters, sharing via mclo.gs, and follow-the-tail. */
public final class GameLogView extends StackPane {

    enum Level { ALL, ERROR, WARN, INFO, DEBUG }

    record Entry(int number, String text, Level level) { }

    static final int MAX_LINES = 5000;
    private static final Pattern ERROR = Pattern.compile("(?i)/(ERROR|FATAL)\\]|\\b(ERROR|FATAL)\\b|^\\s+at |Exception");
    private static final Pattern WARN = Pattern.compile("(?i)/WARN\\]|\\bWARN(ING)?\\b");
    private static final Pattern DEBUG = Pattern.compile("(?i)/(DEBUG|TRACE)\\]|\\b(DEBUG|TRACE)\\b");

    static Level classify(String line) {
        if (ERROR.matcher(line).find()) return Level.ERROR;
        if (WARN.matcher(line).find()) return Level.WARN;
        if (DEBUG.matcher(line).find()) return Level.DEBUG;
        return Level.INFO;
    }

    private final ObservableList<Entry> entries = FXCollections.observableArrayList();
    private final FilteredList<Entry> visible = new FilteredList<>(entries);
    private final ListView<Entry> list = new ListView<>(visible);
    private final TextField search = new TextField();
    private final Label status = new Label();
    private final Button toBottom = new Button("Jump to latest");
    private final Button upload = new Button("Share log");
    private Level level = Level.ALL;
    private boolean following = true;
    private int counter;
    private final List<Entry> pending = new ArrayList<>();
    private boolean flushQueued;

    public GameLogView(Supplier<String> backlog, Consumer<Consumer<String>> subscribe) {
        getStyleClass().add("game-log");

        VBox root = new VBox(14);
        dev.itsdropper.vanta.ui.ResponsiveLayout.bindPagePadding(root);

        search.setPromptText("Search logs");
        search.getStyleClass().add("browse-search");
        search.textProperty().addListener((o, a, b) -> refilter());
        HBox.setHgrow(search, Priority.ALWAYS);

        HBox chips = new HBox(6);
        chips.setAlignment(Pos.CENTER_LEFT);
        ToggleGroup group = new ToggleGroup();
        for (Level l : Level.values()) {
            ToggleButton chip = new ToggleButton(label(l));
            chip.getStyleClass().add("log-chip");
            chip.setToggleGroup(group);
            chip.setSelected(l == Level.ALL);
            chip.setOnAction(e -> {
                level = l;
                chip.setSelected(true);
                refilter();
            });
            chips.getChildren().add(chip);
        }
        upload.getStyleClass().add("log-upload");
        upload.setOnAction(e -> share());

        HBox bar = new HBox(12, search, chips, upload);
        bar.setAlignment(Pos.CENTER_LEFT);

        list.getStyleClass().add("log-list");
        list.setFixedCellSize(20);
        list.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(Entry item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().removeAll("log-error", "log-warn", "log-debug");
                if (empty || item == null) {
                    setText(null);
                    return;
                }
                setText(String.format("%5d  %s", item.number(), item.text()));
                switch (item.level()) {
                    case ERROR -> getStyleClass().add("log-error");
                    case WARN -> getStyleClass().add("log-warn");
                    case DEBUG -> getStyleClass().add("log-debug");
                    default -> { }
                }
            }
        });
        list.setPlaceholder(new Label("No output yet. Launch an instance and its log appears here."));
        VBox.setVgrow(list, Priority.ALWAYS);

        toBottom.getStyleClass().add("log-jump");
        toBottom.setVisible(false);
        toBottom.setOnAction(e -> {
            following = true;
            scrollToEnd();
        });
        StackPane listHost = new StackPane(list, toBottom);
        StackPane.setAlignment(toBottom, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(toBottom, new Insets(0, 24, 14, 0));
        VBox.setVgrow(listHost, Priority.ALWAYS);

        status.getStyleClass().add("log-status");
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        Button copy = new Button("Copy");
        copy.setOnAction(e -> {
            ClipboardContent c = new ClipboardContent();
            c.putString(joined());
            Clipboard.getSystemClipboard().setContent(c);
        });
        Button clear = new Button("Clear");
        clear.setOnAction(e -> {
            entries.clear();
            updateStatus();
        });
        HBox footer = new HBox(8, status, grow, copy, clear);
        footer.setAlignment(Pos.CENTER_LEFT);

        root.getChildren().addAll(
                new PageHeader("Game Logs", "Live output from the running game", "", ""),
                bar, listHost, footer);
        getChildren().add(root);

        // A user scroll away from the tail pauses following.
        list.addEventFilter(javafx.scene.input.ScrollEvent.SCROLL, e -> {
            if (e.getDeltaY() > 0) setFollowing(false);
        });

        String old = backlog.get();
        if (old != null && !old.isEmpty()) {
            for (String line : old.split("\n")) add(line);
        }
        flush();
        subscribe.accept(line -> {
            synchronized (pending) {
                pending.add(entry(line));
                if (flushQueued) return;
                flushQueued = true;
            }
            UiExecutor.shared().dispatchToUi(this::flush);
        });
    }

    private Entry entry(String line) {
        int n;
        synchronized (this) { n = ++counter; }
        return new Entry(n, line, classify(line));
    }

    private void add(String line) {
        entries.add(entry(line));
    }

    private void flush() {
        List<Entry> batch;
        synchronized (pending) {
            batch = new ArrayList<>(pending);
            pending.clear();
            flushQueued = false;
        }
        entries.addAll(batch);
        if (entries.size() > MAX_LINES) entries.remove(0, entries.size() - MAX_LINES);
        updateStatus();
        if (following) scrollToEnd();
    }

    private void setFollowing(boolean f) {
        following = f;
        toBottom.setVisible(!f);
    }

    private void scrollToEnd() {
        toBottom.setVisible(false);
        Platform.runLater(() -> {
            if (!visible.isEmpty()) list.scrollTo(visible.size() - 1);
        });
    }

    private void refilter() {
        String q = search.getText() == null ? "" : search.getText().trim().toLowerCase();
        visible.setPredicate(e -> (level == Level.ALL || e.level() == level)
                && (q.isEmpty() || e.text().toLowerCase().contains(q)));
        updateStatus();
        if (following) scrollToEnd();
    }

    private void updateStatus() {
        status.setText(visible.size() == entries.size()
                ? entries.size() + " lines"
                : visible.size() + " of " + entries.size() + " lines");
    }

    private static String label(Level l) {
        return switch (l) {
            case ALL -> "All";
            case ERROR -> "Errors";
            case WARN -> "Warnings";
            case INFO -> "Info";
            case DEBUG -> "Debug";
        };
    }

    private String joined() {
        StringBuilder sb = new StringBuilder();
        for (Entry e : entries) sb.append(e.text()).append('\n');
        return sb.toString();
    }

    private void share() {
        if (entries.isEmpty()) return;
        String body = joined();
        upload.setDisable(true);
        upload.setText("Uploading…");
        Thread t = new Thread(() -> {
            String result;
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create("https://api.mclo.gs/1/log"))
                        .timeout(Duration.ofSeconds(20))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(
                                "content=" + URLEncoder.encode(body, StandardCharsets.UTF_8)))
                        .build();
                HttpResponse<String> res = HttpClient.newHttpClient()
                        .send(req, HttpResponse.BodyHandlers.ofString());
                Matcher m = Pattern.compile("\"url\"\\s*:\\s*\"([^\"]+)\"").matcher(res.body());
                result = m.find() ? m.group(1).replace("\\/", "/") : null;
            } catch (Exception ex) {
                result = null;
            }
            String url = result;
            UiExecutor.shared().dispatchToUi(() -> {
                upload.setDisable(false);
                if (url == null) {
                    upload.setText("Upload failed, retry");
                } else {
                    ClipboardContent c = new ClipboardContent();
                    c.putString(url);
                    Clipboard.getSystemClipboard().setContent(c);
                    upload.setText("Link copied");
                }
            });
        }, "Vanta-LogUpload");
        t.setDaemon(true);
        t.start();
    }
}
