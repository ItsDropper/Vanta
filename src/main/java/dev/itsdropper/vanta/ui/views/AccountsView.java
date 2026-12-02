package dev.itsdropper.vanta.ui.views;

import dev.itsdropper.vanta.ui.Localization;
import dev.itsdropper.vanta.ui.async.UiExecutor;

import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.Dialog;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import dev.itsdropper.vanta.launcher.account.Account;
import dev.itsdropper.vanta.launcher.service.AccountService;
import dev.itsdropper.vanta.ui.components.PageHeader;
import dev.itsdropper.vanta.ui.VantaUI;
import dev.itsdropper.vanta.launcher.service.AccountSkinService;

import java.util.List;

public class AccountsView extends VBox implements dev.itsdropper.vanta.ui.LauncherViewLifecycle {

    private final AccountService accountService;

    private final ImageView heroHead = new ImageView();
    private final Label heroFallback = new Label("?");
    private final Label heroUsername = new Label();
    private final Label heroStatus = new Label();
    private final Label heroUuid = new Label();

    private final Button addAccountButton = new Button(Localization.text("accounts.add"));
    private final Button refreshButton = new Button(Localization.text("accounts.refresh"));
    private final Button signOutButton = new Button(Localization.text("accounts.signOut"));

    private final FlowPane accountList = new FlowPane();
    private final Label accountCount = new Label();
    private final Label errorLabel = new Label();
    private boolean listenersRegistered;
    private final AccountService.AccountListener accountListener = account ->
            UiExecutor.shared().dispatchToUi(() -> {
                if (listenersRegistered) {
                    renderAccounts();
                }
            });

    public AccountsView(AccountService accountService) {

        this.accountService = accountService;

        getStyleClass().addAll("page", "accounts-page");
        setFillWidth(true);

        PageHeader header = new PageHeader(
                Localization.text("accounts.title"),
                Localization.text("accounts.description"),
                "accounts-title",
                "accounts-subtitle"
        );
        header.getStyleClass().add("accounts-header");

        StackPane hero = createHero();
        VBox accountsSection = createAccountsSection();

        VBox content = new VBox(
                VantaUI.spacing(5),
                header,
                hero,
                accountsSection
        );
        content.setFillWidth(true);
        content.paddingProperty().bind(
                Bindings.createObjectBinding(() -> {
                    double width = getWidth();
                    double horizontal = dev.itsdropper.vanta.ui.ResponsiveLayout.gutter(width);
                    return new Insets(24, horizontal, 24, horizontal);
                }, widthProperty())
        );

        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.getStyleClass().add("accounts-scroll");

        VBox.setVgrow(scroll, Priority.ALWAYS);
        getChildren().add(scroll);

        renderAccounts();
    }


    @Override
    public void onShown() {
        if (!listenersRegistered) {
            listenersRegistered = true;
            accountService.addListener(accountListener);
        }
        renderAccounts();
    }

    @Override
    public void onHidden() {
        if (listenersRegistered) {
            accountService.removeListener(accountListener);
            listenersRegistered = false;
        }
    }

    private StackPane createHero() {

        StackPane hero = new StackPane();
        hero.getStyleClass().add("accounts-hero");
        hero.setMaxWidth(Double.MAX_VALUE);
        VantaUI.applySurface(hero, VantaUI.SurfaceRole.PANEL);

        HBox content = new HBox(VantaUI.spacing(5));
        content.setAlignment(Pos.CENTER_LEFT);

        StackPane headFrame = new StackPane();
        headFrame.getStyleClass().add("accounts-hero-head-frame");
        headFrame.setMinSize(64, 64);
        headFrame.setPrefSize(64, 64);
        headFrame.setMaxSize(64, 64);

        heroHead.setFitWidth(56);
        heroHead.setFitHeight(56);
        heroHead.setPreserveRatio(false);
        heroHead.setSmooth(false);
        heroHead.getStyleClass().add("accounts-hero-head");

        heroFallback.getStyleClass().add("accounts-head-fallback");
        heroFallback.setVisible(false);
        heroFallback.setManaged(false);

        headFrame.getChildren().addAll(heroHead, heroFallback);

        VBox identity = new VBox(VantaUI.spacing(2));
        identity.setMinWidth(0);
        HBox identityRow = new HBox(VantaUI.spacing(5), headFrame, identity);
        identityRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(identity, Priority.ALWAYS);

        Label eyebrow = new Label(Localization.text("accounts.activeHeading"));
        eyebrow.getStyleClass().add("accounts-eyebrow");
        VantaUI.styleText(eyebrow, VantaUI.TextRole.EYEBROW);

        heroUsername.getStyleClass().add("accounts-hero-name");
        heroUsername.setMinWidth(0);
        heroUsername.setWrapText(true);

        HBox statusRow = new HBox(VantaUI.spacing(2));
        statusRow.setMinWidth(0);
        statusRow.setAlignment(Pos.CENTER_LEFT);

        heroStatus.getStyleClass().add("accounts-status-pill");

        heroUuid.getStyleClass().add("accounts-hero-uuid");
        heroUuid.setMinWidth(0);
        heroUuid.setWrapText(true);

        statusRow.getChildren().addAll(heroStatus, heroUuid);
        identity.getChildren().addAll(heroUsername, statusRow);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox actions = new HBox(VantaUI.spacing(2));
        actions.setAlignment(Pos.CENTER_RIGHT);

        addAccountButton.getStyleClass().add("accounts-primary-button");
        refreshButton.getStyleClass().add("accounts-secondary-button");
        signOutButton.getStyleClass().add("accounts-danger-button");

        addAccountButton.setOnAction(event -> login());
        refreshButton.setOnAction(event -> refresh());
        signOutButton.setOnAction(event -> logout());

        HBox topActions = actions;
        actions.getChildren().addAll(refreshButton, signOutButton, addAccountButton);

        content.getChildren().addAll(identityRow, spacer, actions);

        hero.getChildren().add(content);
        StackPane.setMargin(content, new Insets(VantaUI.spacing(6)));

        hero.widthProperty().addListener((observable, previousWidth, nextWidth) -> {
            boolean compact = nextWidth.doubleValue() < 700;
            if (compact && content.getChildren().contains(spacer)) {
                content.getChildren().setAll(identityRow, actions);
                content.setSpacing(VantaUI.spacing(4));
                actions.setAlignment(Pos.CENTER_LEFT);
                topActions.setAlignment(Pos.CENTER_LEFT);
                StackPane.setMargin(content, new Insets(VantaUI.spacing(4)));
            } else if (!compact && !content.getChildren().contains(spacer)) {
                content.getChildren().setAll(identityRow, spacer, actions);
                content.setSpacing(0);
                actions.setAlignment(Pos.CENTER_RIGHT);
                topActions.setAlignment(Pos.CENTER_RIGHT);
                StackPane.setMargin(content, new Insets(VantaUI.spacing(6)));
            }
        });

        return hero;
    }

    private VBox createAccountsSection() {

        HBox sectionHeader = new HBox();
        sectionHeader.setAlignment(Pos.CENTER_LEFT);

        VBox titles = new VBox(VantaUI.spacing(1));

        Label title = new Label(Localization.text("accounts.listHeading"));
        title.getStyleClass().add("accounts-section-title");
        VantaUI.styleText(title, VantaUI.TextRole.SECTION_TITLE);

        accountCount.getStyleClass().add("accounts-section-count");
        titles.getChildren().addAll(title, accountCount);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label privacy = new Label(Localization.text("accounts.privacy"));
        privacy.getStyleClass().add("accounts-privacy");
        VantaUI.styleText(privacy, VantaUI.TextRole.METADATA);

        sectionHeader.getChildren().addAll(titles, spacer, privacy);

        errorLabel.getStyleClass().add("accounts-error");
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);

        accountList.setHgap(0);
        accountList.setVgap(0);
        accountList.prefWrapLengthProperty().bind(accountList.widthProperty());
        accountList.setMaxWidth(Double.MAX_VALUE);
        accountList.getStyleClass().add("accounts-grid");

        VBox section = new VBox(
                VantaUI.spacing(3),
                sectionHeader,
                errorLabel,
                accountList
        );
        section.getStyleClass().add("accounts-section");
        section.setFillWidth(true);
        section.setMaxWidth(Double.MAX_VALUE);

        return section;
    }

    private void renderAccounts() {

        Account current = accountService.getCurrentAccount();
        List<Account> accounts = accountService.getAccounts();

        renderHero(current);
        accountList.getChildren().clear();

        accountCount.setText(
                accounts.size() + " saved account"
                        + (accounts.size() == 1 ? "" : "s")
        );

        if (accounts.isEmpty()) {
            accountList.getChildren().add(createEmptyCard());
            return;
        }

        for (Account account : accounts) {
            accountList.getChildren().add(
                    createAccountCard(
                            account,
                            current != null
                                    && account.getUuid().equals(current.getUuid())
                    )
            );
        }
    }

    private void renderHero(Account account) {

        if (account == null) {

            heroUsername.setText(Localization.text("accounts.none"));
            heroStatus.setText(Localization.text("accounts.notConnected"));
            heroStatus.getStyleClass().remove("accounts-status-connected");
            heroStatus.getStyleClass().add("accounts-status-disconnected");
            heroUuid.setText(Localization.text("accounts.connectPrompt"));

            heroHead.setImage(null);
            heroHead.setVisible(false);
            heroHead.setManaged(false);
            heroFallback.setVisible(true);
            heroFallback.setManaged(true);

            signOutButton.setDisable(true);
            refreshButton.setDisable(true);
            return;
        }

        heroUsername.setText(account.getUsername());
        heroStatus.setText(account.isOffline()
                ? Localization.text("accounts.offline") : Localization.text("accounts.connected"));
        heroStatus.getStyleClass().remove("accounts-status-disconnected");
        heroStatus.getStyleClass().add("accounts-status-connected");

        heroUuid.setText(
                account.getUuid() != null
                        ? "UUID  " + account.getUuid()
                        : Localization.text("accounts.uuidUnavailable")
        );

        signOutButton.setDisable(false);
        refreshButton.setDisable(account.isOffline());

        heroFallback.setVisible(false);
        heroFallback.setManaged(false);
        heroHead.setManaged(true);

        AccountSkinService.loadHead(account, image -> {
            heroHead.setImage(image);
            heroHead.setVisible(image != null);
            heroFallback.setVisible(image == null);
            heroFallback.setManaged(image == null);
        });
    }


    private HBox createAccountCard(Account account, boolean active) {

        HBox card = new HBox(VantaUI.spacing(3));
        card.setAlignment(Pos.CENTER_LEFT);
        card.setMinWidth(0);
        card.setMaxWidth(Double.MAX_VALUE);
        card.setPadding(new Insets(12, 8, 12, 12));
        card.prefWidthProperty().bind(
                Bindings.createDoubleBinding(() -> {
                    double width = accountList.getWidth();
                    if (width <= 1) return 360.0;
                    return Math.max(0, width - 2);
                }, accountList.widthProperty())
        );
        card.getStyleClass().add("accounts-card");

        if (active) {
            card.getStyleClass().add("accounts-card-active");
        }

        HBox top = new HBox(VantaUI.spacing(3));
        top.setAlignment(Pos.CENTER_LEFT);

        StackPane headFrame = new StackPane();
        headFrame.getStyleClass().add("accounts-card-head-frame");
        headFrame.setMinSize(40, 40);
        headFrame.setPrefSize(40, 40);
        headFrame.setMaxSize(40, 40);

        ImageView head = new ImageView();
        head.setFitWidth(32);
        head.setFitHeight(32);
        head.setPreserveRatio(false);
        head.setSmooth(false);

        Label placeholder = new Label("?");
        placeholder.getStyleClass().add("accounts-card-head-fallback");

        headFrame.getChildren().addAll(head, placeholder);

        VBox identity = new VBox(VantaUI.spacing(1));
        identity.setMinWidth(0);
        HBox.setHgrow(identity, Priority.ALWAYS);

        Label name = new Label(account.getUsername());
        name.getStyleClass().add("accounts-card-name");
        name.setMinWidth(0);
        name.setWrapText(true);

        Label uuid = new Label(account.getUuid());
        uuid.getStyleClass().add("accounts-card-uuid");
        uuid.setMinWidth(0);
        uuid.setWrapText(true);

        identity.getChildren().addAll(name, uuid);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label state = new Label(active ? Localization.text("accounts.active") : Localization.text("accounts.saved"));
        state.getStyleClass().add(
                active
                        ? "accounts-card-active-label"
                        : "accounts-card-saved-label"
        );

        Label provider = new Label(account.isOffline()
                ? Localization.text("accounts.offline")
                : account.isElyBy() ? Localization.text("accounts.elyby") : Localization.text("accounts.microsoft"));
        provider.getStyleClass().add("accounts-card-saved-label");
        top.getChildren().addAll(headFrame, identity, provider, spacer);
        if (active) {
            top.getChildren().add(state);
        } else {
            Button use = new Button(Localization.text("accounts.use"));
            use.getStyleClass().add("accounts-card-use");
            use.setOnAction(event -> switchAccount(account));
            top.getChildren().add(use);
        }
        card.getChildren().add(top);
        HBox.setHgrow(top, Priority.ALWAYS);

        AccountSkinService.loadHead(account, image -> {
            head.setImage(image);
            placeholder.setVisible(image == null);
        });

        return card;
    }

    private VBox createEmptyCard() {

        VBox empty = new VBox(4);
        empty.setAlignment(Pos.CENTER_LEFT);
        empty.getStyleClass().add("accounts-empty");

        Label title = new Label(Localization.text("accounts.emptyTitle"));
        title.getStyleClass().add("accounts-empty-title");

        Label text = new Label(
                Localization.text("accounts.emptyDescription")
        );
        text.getStyleClass().add("accounts-empty-text");
        text.setWrapText(true);

        empty.getChildren().addAll(title, text);
        return empty;
    }

    private void login() {
        Dialog<ButtonType> providerDialog = new Dialog<>();
        providerDialog.setTitle(Localization.text("accounts.add"));
        providerDialog.setHeaderText(Localization.text("accounts.chooseProvider"));
        if (getScene() != null) providerDialog.initOwner(getScene().getWindow());
        providerDialog.getDialogPane().setContent(new Label(Localization.text("accounts.providerDescription")));
        ButtonType microsoft = new ButtonType(Localization.text("accounts.microsoft"), ButtonType.OK.getButtonData());
        ButtonType elyBy = new ButtonType(Localization.text("accounts.elyby"), ButtonBar.ButtonData.OTHER);
        ButtonType offline = new ButtonType(Localization.text("accounts.offline"), ButtonBar.ButtonData.OTHER);
        providerDialog.getDialogPane().getButtonTypes().addAll(microsoft, elyBy, offline, ButtonType.CANCEL);
        ButtonType choice = providerDialog.showAndWait().orElse(ButtonType.CANCEL);
        if (choice == ButtonType.CANCEL) return;

        if (choice.equals(offline)) {
            TextInputDialog usernameDialog = new TextInputDialog();
            usernameDialog.setTitle(Localization.text("accounts.offline"));
            usernameDialog.setHeaderText(Localization.text("accounts.offlineNameTitle"));
            usernameDialog.setContentText(Localization.text("accounts.offlineNamePrompt"));
            if (getScene() != null) usernameDialog.initOwner(getScene().getWindow());
            String username = usernameDialog.showAndWait().orElse("").trim();
            if (username.isBlank()) return;
            setBusy(true, Localization.text("accounts.offlineCreating"));
            UiExecutor.shared().execute(() -> {
                try {
                    accountService.loginOffline(username);
                    UiExecutor.shared().dispatchToUi(() -> setBusy(false, null));
                } catch (Throwable failure) {
                    UiExecutor.shared().dispatchToUi(() -> showError(
                            failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage()));
                }
            });
            return;
        }

        if (choice.equals(elyBy)) {
            Dialog<ButtonType> credentials = new Dialog<>();
            credentials.setTitle(Localization.text("accounts.elyby"));
            credentials.setHeaderText(Localization.text("accounts.elybySignIn"));
            if (getScene() != null) credentials.initOwner(getScene().getWindow());
            ButtonType signIn = new ButtonType(Localization.text("accounts.signIn"), ButtonBar.ButtonData.OK_DONE);
            credentials.getDialogPane().getButtonTypes().addAll(signIn, ButtonType.CANCEL);

            TextField username = new TextField();
            username.setPromptText(Localization.text("accounts.elybyUsername"));
            PasswordField password = new PasswordField();
            password.setPromptText(Localization.text("accounts.elybyPassword"));
            TextField totp = new TextField();
            totp.setPromptText(Localization.text("accounts.elybyTotpOptional"));

            GridPane fields = new GridPane();
            fields.setHgap(10);
            fields.setVgap(10);
            fields.addRow(0, new Label(Localization.text("accounts.elybyUsernameLabel")), username);
            fields.addRow(1, new Label(Localization.text("accounts.elybyPasswordLabel")), password);
            fields.addRow(2, new Label(Localization.text("accounts.elybyTotpLabel")), totp);
            credentials.getDialogPane().setContent(fields);
            credentials.getDialogPane().setPrefWidth(420);
            credentials.setResultConverter(button -> button);

            if (credentials.showAndWait().orElse(ButtonType.CANCEL) != signIn) return;
            String login = username.getText().trim();
            String secret = password.getText();
            String code = totp.getText().trim();
            password.clear();
            if (login.isBlank() || secret.isEmpty()) return;

            setBusy(true, Localization.text("accounts.elybyConnecting"));
            UiExecutor.shared().execute(() -> {
                try {
                    accountService.loginElyBy(login, secret, code);
                    UiExecutor.shared().dispatchToUi(() -> setBusy(false, null));
                } catch (Throwable failure) {
                    UiExecutor.shared().dispatchToUi(() -> showError(
                            failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage()));
                }
            });
            return;
        }

        setBusy(true, Localization.text("accounts.connecting"));
        UiExecutor.shared().execute(() -> {
            try {
                accountService.login();
                UiExecutor.shared().dispatchToUi(() -> setBusy(false, null));
            } catch (Throwable ex) {
                ex.printStackTrace();
                UiExecutor.shared().dispatchToUi(() -> showError(
                        ex.getMessage() != null ? ex.getMessage() : ex.toString()));
            }
        });
    }

    public void refresh() {

        setBusy(true, Localization.text("accounts.refreshing"));

        UiExecutor.shared().execute(() -> {
            try {
                accountService.loadAccount();
                UiExecutor.shared().dispatchToUi(() -> setBusy(false, null));
            } catch (Throwable ex) {
                ex.printStackTrace();
                UiExecutor.shared().dispatchToUi(() -> showError(
                        ex.getMessage() != null
                                ? ex.getMessage()
                                : ex.toString()
                ));
            }
        });

    }

    private void switchAccount(Account account) {

        setBusy(true, "Switching to " + account.getUsername() + "...");

        UiExecutor.shared().execute(() -> {
            try {
                accountService.switchAccount(account.getUuid());
                UiExecutor.shared().dispatchToUi(() -> setBusy(false, null));
            } catch (Throwable ex) {
                ex.printStackTrace();
                UiExecutor.shared().dispatchToUi(() -> showError(
                        ex.getMessage() != null
                                ? ex.getMessage()
                                : ex.toString()
                ));
            }
        });

    }

    private void logout() {

        setBusy(true, Localization.text("accounts.signingOut"));

        UiExecutor.shared().execute(() -> {
            try {
                accountService.logout();
                UiExecutor.shared().dispatchToUi(() -> setBusy(false, null));
            } catch (Throwable ex) {
                ex.printStackTrace();
                UiExecutor.shared().dispatchToUi(() -> showError(
                        ex.getMessage() != null
                                ? ex.getMessage()
                                : ex.toString()
                ));
            }
        });

    }

    private void setBusy(boolean busy, String message) {

        addAccountButton.setDisable(busy);
        refreshButton.setDisable(busy || accountService.getCurrentAccount() == null
                || accountService.getCurrentAccount().isOffline());
        signOutButton.setDisable(busy || accountService.getCurrentAccount() == null);

        if (busy) {
            errorLabel.setText(message == null ? Localization.text("accounts.working") : message);
            errorLabel.getStyleClass().remove("accounts-error");
            if (!errorLabel.getStyleClass().contains("accounts-busy")) {
                errorLabel.getStyleClass().add("accounts-busy");
            }
            errorLabel.setVisible(true);
            errorLabel.setManaged(true);
        } else {
            errorLabel.getStyleClass().remove("accounts-busy");
            if (!errorLabel.getStyleClass().contains("accounts-error")) {
                errorLabel.getStyleClass().add("accounts-error");
            }
            errorLabel.setVisible(false);
            errorLabel.setManaged(false);
        }
    }

    private void showError(String message) {

        errorLabel.setText("Could not complete account action: " + message);
        errorLabel.getStyleClass().remove("accounts-busy");
        if (!errorLabel.getStyleClass().contains("accounts-error")) {
            errorLabel.getStyleClass().add("accounts-error");
        }
        errorLabel.setVisible(true);
        errorLabel.setManaged(true);

        addAccountButton.setDisable(false);
        refreshButton.setDisable(accountService.getCurrentAccount() == null
                || accountService.getCurrentAccount().isOffline());
        signOutButton.setDisable(accountService.getCurrentAccount() == null);
    }

    public void updateAccountDisplay() {
        renderAccounts();
    }
}
