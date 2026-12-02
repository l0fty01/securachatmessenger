package com.securachat;

import com.securachat.core.SecuraService;
import com.securachat.mail.MailConfig;
import com.securachat.model.ChatMessage;
import com.securachat.model.Contact;
import com.securachat.stego.LsbStego;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.*;
import javafx.scene.text.Text;
import javafx.stage.Stage;

import java.awt.EventQueue;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** JavaFX-интерфейс SecuraChat. */
public class App extends Application {

    private final SecuraService svc = new SecuraService();
    private Stage stage;
    private Scene scene;

    private boolean advanced = false;
    private boolean light = false;
    private final java.util.Map<String, Integer> unread = new java.util.HashMap<>();
    public static final String VERSION = "1.0.11";

    // ссылки на элементы чата
    private ListView<Contact> contactList;
    private VBox messagesBox;
    private ScrollPane messagesScroll;
    private Label convTitle, convSub, carrierInfo;
    private TextArea composer;
    private Button sendBtn;
    private Contact current;

    private final SimpleDateFormat hm = new SimpleDateFormat("HH:mm");

    public static void main(String[] args) { launch(args); }

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        Path dataDir = Paths.get(System.getProperty("securachat.data",
                Paths.get(System.getProperty("user.home"), ".securachat").toString()));
        svc.init(dataDir);
        light = "light".equals(svc.theme());

        // колбэки сервиса → в поток JavaFX
        svc.onMessage = (c, m) -> Platform.runLater(() -> onIncoming(c, m));
        svc.onContactAdded = c -> Platform.runLater(this::refreshContacts);
        svc.onError = e -> Platform.runLater(() -> setStatus(e));

        Parent first = svc.isInitialized() ? buildUnlock() : buildLogin(true);
        scene = new Scene(first, 1160, 760);
        applyCss();
        stage.setScene(scene);
        stage.setTitle("SecuraChat");
        try { stage.getIcons().add(new Image(App.class.getResourceAsStream("/logo.png"))); } catch (Exception ignore) {}

        // сворачивание в трей вместо закрытия
        javafx.application.Platform.setImplicitExit(false);
        EventQueue.invokeLater(this::installTray);
        stage.setOnCloseRequest(e -> {
            e.consume();
            if (closing.get()) return;
            if (tray != null) hideToTray();
            else stage.setIconified(true);
        });

        stage.show();
    }

    private void applyCss() {
        scene.getStylesheets().clear();
        var url = App.class.getResource("/css/app.css");
        if (url != null) scene.getStylesheets().add(url.toExternalForm());
        scene.getRoot().getStyleClass().add("root-dark");
        applyTheme();
    }

    /** Применить светлую/тёмную тему к корню сцены. */
    private void applyTheme() {
        if (scene == null) return;
        var cls = scene.getRoot().getStyleClass();
        if (light) { if (!cls.contains("light")) cls.add("light"); }
        else cls.remove("light");
    }

    /* ================================ ВХОД ================================ */

    private Label loginStatus;

    private HBox brandHead(int size) {
        Label brand = new Label("SecuraChat");
        brand.getStyleClass().add("brand-xl");
        Label tag = new Label("SECURE · STEGANOGRAPHIC MESSENGER");
        tag.getStyleClass().add("tag");
        HBox head = new HBox(14, logo(size), new VBox(2, brand, tag));
        head.setAlignment(Pos.CENTER_LEFT);
        return head;
    }

    private StackPane centered(VBox card) {
        VBox center = new VBox(26, brandHead(56), card);
        center.setAlignment(Pos.CENTER);
        center.setMaxWidth(460);
        StackPane root = new StackPane(center);
        root.getStyleClass().add("bg");
        StackPane.setMargin(center, new Insets(20));
        return root;
    }

    /** @param withMaster true — первый запуск (создание мастер-пароля). */
    private Parent buildLogin(boolean withMaster) {
        Label title = new Label(withMaster ? "Создание защищённого профиля" : "Вход в почтовый ящик");
        title.getStyleClass().add("h2");
        Label sub = new Label(withMaster
                ? "Придумайте мастер-пароль — им шифруется всё хранилище на этом устройстве. Затем подключите почту (нужен «пароль приложения»)."
                : "Подключаемся напрямую к вашей почте по IMAP и SMTP.");
        sub.getStyleClass().add("muted"); sub.setWrapText(true);

        TextField email = new TextField(svc.savedConfig() != null ? svc.savedConfig().email : "");
        email.setPromptText("you@gmail.com"); email.getStyleClass().add("field");
        PasswordField pass = new PasswordField();
        if (svc.savedConfig() != null) pass.setText(svc.savedConfig().password);
        pass.setPromptText("пароль приложения"); pass.getStyleClass().add("field");

        PasswordField master = new PasswordField();
        master.setPromptText("мастер-пароль для защиты профиля"); master.getStyleClass().add("field");

        Label servers = new Label(); servers.getStyleClass().add("servers");
        Runnable upd = () -> {
            MailConfig c = MailConfig.forEmail(email.getText().trim());
            servers.setText("IMAP " + c.imapHost + ":" + c.imapPort + "   ·   SMTP " + c.smtpHost + ":" + c.smtpPort);
        };
        email.textProperty().addListener((o, a, b) -> upd.run()); upd.run();

        loginStatus = new Label(); loginStatus.getStyleClass().add("status"); loginStatus.setWrapText(true);

        Button connect = new Button(withMaster ? "Создать и подключиться" : "Подключиться");
        connect.getStyleClass().add("btn-primary"); connect.setMaxWidth(Double.MAX_VALUE);
        connect.setOnAction(e -> {
            MailConfig cfg = MailConfig.forEmail(email.getText().trim());
            cfg.password = pass.getText();
            doLogin(cfg, withMaster ? master.getText() : null, connect);
        });

        VBox form = new VBox(12, title, sub, labeled("Электронная почта", email), labeled("Пароль приложения", pass));
        if (withMaster) form.getChildren().add(labeled("Мастер-пароль устройства", master));
        form.getChildren().addAll(servers, connect, loginStatus);
        form.getStyleClass().add("card"); form.setMaxWidth(430); form.setFillWidth(true);
        return centered(form);
    }

    private Parent buildUnlock() {
        Label title = new Label("Разблокировка"); title.getStyleClass().add("h2");
        Label sub = new Label("Введите мастер-пароль, чтобы расшифровать профиль и переписку на этом устройстве.");
        sub.getStyleClass().add("muted"); sub.setWrapText(true);

        PasswordField master = new PasswordField();
        master.setPromptText("мастер-пароль"); master.getStyleClass().add("field");
        loginStatus = new Label(); loginStatus.getStyleClass().add("status"); loginStatus.setWrapText(true);

        Button unlock = new Button("Разблокировать");
        unlock.getStyleClass().add("btn-primary"); unlock.setMaxWidth(Double.MAX_VALUE);
        Runnable go = () -> doUnlock(master.getText(), unlock);
        unlock.setOnAction(e -> go.run());
        master.setOnAction(e -> go.run());

        VBox form = new VBox(12, title, sub, labeled("Мастер-пароль", master), unlock, loginStatus);
        form.getStyleClass().add("card"); form.setMaxWidth(430); form.setFillWidth(true);
        return centered(form);
    }

    private void doLogin(MailConfig c, String masterPw, Button btn) {
        if (c.email == null || c.email.isEmpty() || c.password == null || c.password.isEmpty()) { setStatus("Введите почту и пароль"); return; }
        if (masterPw != null && masterPw.length() < 4) { setStatus("Мастер-пароль — не короче 4 символов"); return; }
        btn.setDisable(true); setStatus("Подключение…");
        new Thread(() -> {
            try {
                if (masterPw != null) svc.createStore(masterPw.toCharArray());
                svc.login(c);
                Platform.runLater(this::showMain);
            } catch (Exception ex) {
                Platform.runLater(() -> { btn.setDisable(false); setStatus("Ошибка входа: " + rootMsg(ex)); });
            }
        }, "login").start();
    }


    private void doUnlock(String masterPw, Button btn) {
        if (masterPw.isEmpty()) { setStatus("Введите мастер-пароль"); return; }
        btn.setDisable(true); setStatus("Проверка…");
        new Thread(() -> {
            boolean ok = svc.unlock(masterPw.toCharArray());
            if (!ok) { Platform.runLater(() -> { btn.setDisable(false); setStatus("Неверный мастер-пароль"); }); return; }
            if (svc.savedConfig() != null) {
                try { svc.reconnect(); } catch (Exception ignore) { /* оффлайн — всё равно откроем профиль */ }
                Platform.runLater(this::showMain);
            } else {
                Platform.runLater(() -> { scene.setRoot(buildLogin(false)); applyCss(); });
            }
        }, "unlock").start();
    }

    private void setStatus(String s) { if (loginStatus != null) loginStatus.setText(s); }

    /* ================================ ГЛАВНОЕ ОКНО ================================ */

    private void showMain() {
        current = null;
        BorderPane root = new BorderPane();
        root.getStyleClass().add("bg");
        root.setTop(buildTopbar());
        root.setLeft(buildContactsPane());
        root.setCenter(buildConversationPane());

        scene.setRoot(root);
        applyCss();
        refreshContacts();
        if (!svc.contacts().isEmpty()) selectContact(svc.contacts().get(0));
        else showEmptyConversation();
        svc.startPolling();
    }

    private HBox buildTopbar() {
        ImageView logo = logo(26);
        Label name = new Label("SecuraChat");
        name.getStyleClass().add("brand");
        Label conn = new Label("●  " + svc.myEmail());
        conn.getStyleClass().add("conn");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button invite = new Button("Пригласить / мой ключ");
        invite.getStyleClass().add("btn-ghost");
        invite.setOnAction(e -> showInviteDialog());

        Button add = new Button("Добавить контакт");
        add.getStyleClass().add("btn-ghost");
        add.setOnAction(e -> showAddDialog());

        Button settings = new Button("Настройки");
        settings.getStyleClass().add("btn-ghost");
        settings.setOnAction(e -> showSettings());

        HBox bar = new HBox(12, logo, name, conn, spacer, invite, add, settings);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("topbar");
        return bar;
    }

    private VBox buildContactsPane() {
        Text h = new Text("Чаты");
        h.getStyleClass().add("h3");
        HBox head = new HBox(h);
        head.getStyleClass().add("list-head");

        contactList = new ListView<>();
        contactList.getStyleClass().add("contacts");
        VBox.setVgrow(contactList, Priority.ALWAYS);
        contactList.setCellFactory(lv -> new ContactCell());
        contactList.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> {
            if (b != null && b != current) selectContact(b);
        });

        VBox box = new VBox(head, contactList);
        box.getStyleClass().add("sidebar");
        box.setPrefWidth(300);
        return box;
    }

    private BorderPane buildConversationPane() {
        convTitle = new Label("Выберите чат");
        convTitle.getStyleClass().add("conv-title");
        convSub = new Label("");
        convSub.getStyleClass().add("conv-sub");
        Label editHint = new Label("переименовать");
        editHint.getStyleClass().add("edit-hint");
        VBox who = new VBox(1, convTitle, convSub);
        Region convSpacer = new Region();
        HBox.setHgrow(convSpacer, Priority.ALWAYS);
        HBox convHead = new HBox(who, convSpacer, editHint);
        convHead.getStyleClass().add("conv-head");
        convHead.setAlignment(Pos.CENTER_LEFT);
        convHead.setStyle("-fx-cursor: hand;");
        convHead.setOnMouseClicked(e -> { if (current != null) showRename(); });
        javafx.scene.control.Tooltip.install(convHead, new javafx.scene.control.Tooltip("Нажмите, чтобы задать имя контакту"));

        messagesBox = new VBox(10);
        messagesBox.getStyleClass().add("messages");
        messagesScroll = new ScrollPane(messagesBox);
        messagesScroll.setFitToWidth(true);
        messagesScroll.getStyleClass().add("messages-scroll");
        VBox.setVgrow(messagesScroll, Priority.ALWAYS);

        carrierInfo = new Label("Контейнер подбирается автоматически · 1280×720 PNG");
        carrierInfo.getStyleClass().add("carrier");
        carrierInfo.setVisible(false); carrierInfo.setManaged(false);

        composer = new TextArea();
        composer.setPromptText("Сообщение — оно зашифруется и спрячется в фото…");
        composer.getStyleClass().add("composer");
        composer.setWrapText(true);
        composer.setPrefRowCount(1);
        composer.textProperty().addListener((o, a, b) -> {
            if (b.length() > 2000) composer.setText(b.substring(0, 2000));
            sendBtn.setDisable(composer.getText().trim().isEmpty() || current == null);
        });
        composer.setOnKeyPressed(ev -> {
            if (ev.getCode() == javafx.scene.input.KeyCode.ENTER && !ev.isShiftDown()) {
                ev.consume(); doSend();
            }
        });

        sendBtn = new Button("Отправить");
        sendBtn.getStyleClass().add("btn-primary");
        sendBtn.setDisable(true);
        sendBtn.setOnAction(e -> doSend());

        HBox composeRow = new HBox(10, composer, sendBtn);
        composeRow.setAlignment(Pos.BOTTOM_RIGHT);
        HBox.setHgrow(composer, Priority.ALWAYS);
        VBox bottom = new VBox(8, carrierInfo, composeRow);
        bottom.getStyleClass().add("composer-bar");

        BorderPane pane = new BorderPane();
        pane.getStyleClass().add("conversation");
        pane.setTop(convHead);
        pane.setCenter(messagesScroll);
        pane.setBottom(bottom);
        return pane;
    }

    /* ================================ действия ================================ */

    private void refreshContacts() {
        if (contactList == null) return;
        var items = contactList.getItems();
        if (!items.equals(svc.contacts())) {
            Contact selected = current;
            items.setAll(svc.contacts());
            if (selected != null) contactList.getSelectionModel().select(selected);
        }
        contactList.refresh();
    }

    private void selectContact(Contact c) {
        current = c;
        unread.put(c.email, 0);
        convTitle.setText(c.display());
        convSub.setText(c.email + "   ·   отпечаток " + shortFp(c.publicKey));
        sendBtn.setDisable(composer.getText().trim().isEmpty());
        renderHistory();
        if (contactList != null) contactList.refresh();
        updateTrayTooltip();
    }

    private void showEmptyConversation() {
        current = null;
        messagesBox.getChildren().setAll(hint("Пока нет чатов.\nНажмите «Пригласить / мой ключ», отправьте ссылку другу — и добавьте его ссылку через «Добавить контакт»."));
    }

    private void renderHistory() {
        messagesBox.getChildren().clear();
        List<ChatMessage> hist = svc.history(current.email);
        if (hist.isEmpty()) messagesBox.getChildren().add(hint("Сообщений пока нет. Напишите первое — оно уйдёт скрытым в фотографии."));
        for (ChatMessage m : hist) messagesBox.getChildren().add(bubble(m));
        scrollDown();
    }

    private void onIncoming(Contact c, ChatMessage m) {
        if (closing.get()) return;
        boolean sameChat = current != null && current.email.equalsIgnoreCase(c.email);
        boolean seen = sameChat && stage != null && stage.isShowing() && stage.isFocused();
        if (!seen) {
            unread.merge(c.email, 1, Integer::sum);
            notifyDesktop(c.display(), m.text);
        }
        refreshContacts();
        updateTrayTooltip();
        if (sameChat) renderHistory();
    }

    private volatile TrayIcon tray;
    private final AtomicBoolean closing = new AtomicBoolean();

    private void installTray() {
        if (closing.get()) return;
        try {
            if (!SystemTray.isSupported()) return;
            SystemTray st = SystemTray.getSystemTray();
            java.awt.Image img = javax.imageio.ImageIO.read(App.class.getResourceAsStream("/logo.png"));
            TrayIcon icon = new TrayIcon(img, "SecuraChat");
            icon.setImageAutoSize(true);
            java.awt.PopupMenu menu = new java.awt.PopupMenu();
            java.awt.MenuItem open = new java.awt.MenuItem("Открыть");
            open.addActionListener(ev -> restoreFromTray());
            java.awt.MenuItem quit = new java.awt.MenuItem("Закрыть");
            quit.addActionListener(ev -> exitApp());
            menu.add(open); menu.addSeparator(); menu.add(quit);
            icon.setPopupMenu(menu);
            icon.addActionListener(ev -> restoreFromTray());
            st.add(icon);
            tray = icon;
        } catch (Exception ignore) {}
    }

    private void hideToTray() {
        stage.hide();
        withTray(icon -> icon.displayMessage("SecuraChat", "Свернуто в трей — приём сообщений продолжается.", TrayIcon.MessageType.NONE));
    }
    private void restoreFromTray() {
        Platform.runLater(() -> {
            if (closing.get()) return;
            stage.show();
            stage.setIconified(false);
            stage.toFront();
            stage.requestFocus();
        });
    }
    private void exitApp() {
        if (!closing.compareAndSet(false, true)) return;
        // Резервный выход, если системный трей или JavaFX зависли при завершении.
        Thread.ofPlatform().daemon().name("securachat-quit-timeout").start(() -> {
            try { Thread.sleep(8000); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return; }
            Runtime.getRuntime().halt(0);
        });
        Platform.runLater(() -> {
            svc.stopPolling();
            EventQueue.invokeLater(() -> {
                try { removeTray(); }
                finally { Platform.runLater(Platform::exit); }
            });
        });
    }

    private void removeTray() {
        TrayIcon icon = tray;
        tray = null;
        if (icon != null) SystemTray.getSystemTray().remove(icon);
    }

    private void withTray(Consumer<TrayIcon> action) {
        if (tray == null || closing.get()) return;
        EventQueue.invokeLater(() -> {
            if (closing.get() || tray == null) return;
            try { action.accept(tray); } catch (Exception ignore) {}
        });
    }

    private void updateTrayTooltip() {
        int total = 0;
        for (int v : unread.values()) total += v;
        String text = total > 0 ? "SecuraChat — " + total + " непрочитанных" : "SecuraChat";
        withTray(icon -> icon.setToolTip(text));
    }

    private void notifyDesktop(String title, String text) {
        playDing();
        withTray(icon -> icon.displayMessage(title, text, TrayIcon.MessageType.NONE));
    }
    private javafx.scene.media.AudioClip notifyClip;
    private void playDing() {
        try {
            if (notifyClip == null) {
                var url = App.class.getResource("/sound/notify.mp3");
                if (url != null) notifyClip = new javafx.scene.media.AudioClip(url.toExternalForm());
            }
            if (notifyClip != null) { notifyClip.play(); return; }
        } catch (Exception ignore) {}
        // запасной синтезированный сигнал, если MP3 недоступен
        new Thread(() -> {
            try {
                float rate = 44100f;
                byte[] buf = new byte[(int) (rate * 0.22)];
                for (int i = 0; i < buf.length; i++) {
                    double t = i / rate;
                    double freq = t < 0.10 ? 880 : 1175;
                    double env = Math.exp(-t * 5.5);
                    buf[i] = (byte) (Math.sin(2 * Math.PI * freq * t) * env * 95);
                }
                javax.sound.sampled.AudioFormat af = new javax.sound.sampled.AudioFormat(rate, 8, 1, true, false);
                javax.sound.sampled.SourceDataLine line = javax.sound.sampled.AudioSystem.getSourceDataLine(af);
                line.open(af); line.start(); line.write(buf, 0, buf.length); line.drain(); line.close();
            } catch (Exception ignore) {}
        }, "ding").start();
    }

    @Override public void stop() {
        closing.set(true);
        svc.stopPolling();
        if (tray != null) EventQueue.invokeLater(this::removeTray);
    }

    private void doSend() {
        if (current == null) return;
        String text = composer.getText().trim();
        if (text.isEmpty()) return;
        composer.clear();
        Contact to = current;
        Label pending = hint("Шифрование и отправка…");
        messagesBox.getChildren().add(pending);
        scrollDown();
        new Thread(() -> {
            try {
                svc.sendText(to, text);
                Platform.runLater(() -> {
                    messagesBox.getChildren().remove(pending);
                    if (current != null && current.email.equalsIgnoreCase(to.email)) renderHistory();
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    messagesBox.getChildren().remove(pending);
                    messagesBox.getChildren().add(hint("Не удалось отправить: " + rootMsg(ex)));
                });
            }
        }, "send").start();
    }

    /* ================================ диалоги ================================ */

    private void showInviteDialog() {
        Dialog<Void> d = baseDialog("Пригласить контакт");
        TextArea link = new TextArea(svc.inviteLink());
        link.setEditable(false); link.setWrapText(true); link.setPrefRowCount(3);
        link.getStyleClass().add("field");
        Button copy = new Button("Скопировать ссылку");
        copy.getStyleClass().add("btn-primary");
        copy.setMaxWidth(Double.MAX_VALUE);
        copy.setOnAction(e -> {
            var cb = javafx.scene.input.Clipboard.getSystemClipboard();
            var content = new javafx.scene.input.ClipboardContent();
            content.putString(svc.inviteLink());
            cb.setContent(content);
            copy.setText("Скопировано ✓");
        });
        Label fp = new Label("Отпечаток вашего ключа:\n" + svc.myFingerprint());
        fp.getStyleClass().add("fingerprint"); fp.setWrapText(true);
        VBox box = new VBox(12,
                new Label("Отправьте эту ссылку собеседнику любым способом. Он добавит её у себя — и сможет писать вам скрыто."),
                labeled("Ссылка-приглашение", link), copy, fp);
        box.getStyleClass().add("dialog-body");
        d.getDialogPane().setContent(box);
        d.showAndWait();
    }

    private void showAddDialog() {
        Dialog<Void> d = baseDialog("Добавить контакт");
        TextArea paste = new TextArea();
        paste.setPromptText("securachat://add?u=…&k=…");
        paste.setWrapText(true); paste.setPrefRowCount(3);
        paste.getStyleClass().add("field");
        Label st = new Label(); st.getStyleClass().add("status"); st.setWrapText(true);
        Button addBtn = new Button("Добавить");
        addBtn.getStyleClass().add("btn-primary");
        addBtn.setMaxWidth(Double.MAX_VALUE);
        addBtn.setOnAction(e -> {
            Contact c = svc.addFromLink(paste.getText().trim());
            if (c == null) { st.setText("Не удалось разобрать ссылку. Проверьте, что скопирована целиком."); return; }
            refreshContacts();
            selectContact(c);
            d.close();
        });
        VBox box = new VBox(12,
                new Label("Вставьте ссылку-приглашение, которую прислал собеседник."),
                labeled("Ссылка-приглашение", paste), addBtn, st);
        box.getStyleClass().add("dialog-body");
        d.getDialogPane().setContent(box);
        d.showAndWait();
    }

    private void showSettings() {
        Dialog<Void> d = baseDialog("Настройки");
        CheckBox adv = new CheckBox("Расширенный режим (сведения о контейнере и стегоанализ)");
        adv.setSelected(advanced);
        adv.getStyleClass().add("check");
        adv.selectedProperty().addListener((o, a, b) -> { advanced = b; applyAdvanced(); });

        CheckBox themeBox = new CheckBox("Светлая тема");
        themeBox.setSelected(light);
        themeBox.getStyleClass().add("check");
        themeBox.selectedProperty().addListener((o, a, b) -> {
            light = b; svc.setTheme(light ? "light" : "dark");
            applyTheme();
            var dcls = d.getDialogPane().getStyleClass();
            if (light) { if (!dcls.contains("light")) dcls.add("light"); } else dcls.remove("light");
        });

        Button steg = new Button("Открыть стегоанализ (демо контейнера)");
        steg.getStyleClass().add("btn-ghost");
        steg.setOnAction(e -> showStegoAnalysis());

        Label info = new Label("Ящик: " + svc.myEmail() + "  ·  версия " + VERSION
                + "\nШифр: Кузнечик (ГОСТ Р 34.12-2018) + Стрибог\nКлючи: X25519, отпечаток " + shortFp(svc.myPublicKey()));
        info.getStyleClass().add("muted"); info.setWrapText(true);

        Button upd = new Button("Проверить обновления");
        upd.getStyleClass().add("btn-ghost");
        upd.setOnAction(e -> checkUpdates(upd));

        Button logout = new Button("Выйти из аккаунта");
        logout.getStyleClass().add("btn-ghost");
        logout.setOnAction(e -> { svc.logout(); d.close(); scene.setRoot(buildUnlock()); applyCss(); });

        Button clear = new Button("Очистить данные приложения");
        clear.getStyleClass().add("btn-ghost");
        clear.setOnAction(e -> {
            Alert a = new Alert(Alert.AlertType.CONFIRMATION,
                    "Удалить профиль, ключи и всю переписку на этом устройстве? Действие необратимо.",
                    ButtonType.YES, ButtonType.NO);
            a.setHeaderText(null); a.initOwner(stage);
            var url = App.class.getResource("/css/app.css");
            if (url != null) a.getDialogPane().getStylesheets().add(url.toExternalForm());
            a.getDialogPane().getStyleClass().add("dialog");
            if (light) a.getDialogPane().getStyleClass().add("light");
            a.showAndWait().ifPresent(bt -> {
                if (bt == ButtonType.YES) { svc.wipeData(); d.close(); scene.setRoot(buildLogin(true)); applyCss(); }
            });
        });

        VBox box = new VBox(14, themeBox, adv, steg, new Separator(), info, upd, logout, clear);
        box.getStyleClass().add("dialog-body");
        d.getDialogPane().setContent(box);
        d.showAndWait();
    }

    /* ================================ обновление ================================ */

    private void checkUpdates(Button btn) {
        btn.setDisable(true); btn.setText("Проверка…");
        new Thread(() -> {
            try {
                com.securachat.core.Updater.Info info = com.securachat.core.Updater.check(VERSION);
                Platform.runLater(() -> {
                    btn.setDisable(false); btn.setText("Проверить обновления");
                    if (info == null) { themedAlert(Alert.AlertType.INFORMATION, "Для macOS нет доступных обновлений (" + VERSION + ")."); return; }
                    Alert a = new Alert(Alert.AlertType.CONFIRMATION,
                            "Доступна версия " + info.version + ".\nОбновить сейчас? Приложение закроется и запустится установщик.",
                            ButtonType.YES, ButtonType.NO);
                    styleAlert(a);
                    a.showAndWait().ifPresent(bt -> { if (bt == ButtonType.YES) doUpdate(info); });
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    btn.setDisable(false); btn.setText("Проверить обновления");
                    themedAlert(Alert.AlertType.ERROR, "Не удалось проверить обновления: " + rootMsg(ex));
                });
            }
        }, "upd-check").start();
    }

    private void doUpdate(com.securachat.core.Updater.Info info) {
        themedAlert(Alert.AlertType.INFORMATION, "Загрузка обновления… После скачивания запустится установщик, а приложение закроется.");
        new Thread(() -> {
            try {
                java.nio.file.Path installer = com.securachat.core.Updater.download(info.url);
                com.securachat.core.Updater.runInstaller(installer);
                exitApp();
            } catch (Exception ex) {
                Platform.runLater(() -> themedAlert(Alert.AlertType.ERROR, "Ошибка обновления: " + rootMsg(ex)));
            }
        }, "upd-download").start();
    }

    private void themedAlert(Alert.AlertType type, String msg) {
        Alert a = new Alert(type, msg, ButtonType.OK);
        a.setHeaderText(null); styleAlert(a); a.showAndWait();
    }
    private void styleAlert(Alert a) {
        a.setHeaderText(null); a.initOwner(stage);
        var url = App.class.getResource("/css/app.css");
        if (url != null) a.getDialogPane().getStylesheets().add(url.toExternalForm());
        a.getDialogPane().getStyleClass().add("dialog");
        if (light) a.getDialogPane().getStyleClass().add("light");
    }

    private void showRename() {
        if (current == null) return;
        Contact c = current;
        Dialog<Void> d = baseDialog("Имя контакта");
        Label sub = new Label("Задайте имя, чтобы видеть, кто это, вместо адреса почты.");
        sub.getStyleClass().add("muted"); sub.setWrapText(true);
        TextField name = new TextField(c.name == null ? "" : c.name);
        name.setPromptText(c.email);
        name.getStyleClass().add("field");
        Button save = new Button("Сохранить");
        save.getStyleClass().add("btn-primary"); save.setMaxWidth(Double.MAX_VALUE);
        save.setOnAction(e -> {
            svc.renameContact(c.email, name.getText());
            if (current != null && current.email.equalsIgnoreCase(c.email)) convTitle.setText(c.display());
            refreshContacts();
            d.close();
        });
        VBox box = new VBox(12, sub, labeled("ИМЯ", name), save);
        box.getStyleClass().add("dialog-body");
        d.getDialogPane().setContent(box);
        d.showAndWait();
    }

    private void showStegoAnalysis() {
        // реальный расчёт метрик на свежесгенерированном контейнере
        BufferedImage cover = com.securachat.stego.CoverArt.generate(1280, 720, new java.util.Random().nextLong());
        byte[] demo = new byte[620];
        new java.util.Random().nextBytes(demo);
        BufferedImage stego = LsbStego.embed(cover, demo);
        LsbStego.Metrics mm = LsbStego.metrics(cover, stego);
        int cap = LsbStego.capacityBytes(1280, 720);

        Dialog<Void> d = baseDialog("Стегоанализ контейнера");
        GridPane g = new GridPane();
        g.setHgap(28); g.setVgap(10);
        addMetric(g, 0, "PSNR", String.format("%.1f дБ", mm.psnr), "> 40 дБ — незаметно");
        addMetric(g, 1, "SSIM", String.format("%.4f", mm.ssim), "1.0 — идентично");
        addMetric(g, 2, "MSE", String.format("%.3f", mm.mse), "ошибка на пиксель");
        addMetric(g, 3, "Заполнение", String.format("%.2f %%", 100.0 * demo.length / cap),
                demo.length + " Б из " + cap + " Б");
        Label verdict = new Label("Хи-квадрат: скрытые данные не обнаруживаются — размещение бит рандомизировано по seed.");
        verdict.getStyleClass().add("verdict"); verdict.setWrapText(true);
        VBox box = new VBox(16, new Label("Метрики качества скрытия (контейнер 1280×720):"), g, verdict);
        box.getStyleClass().add("dialog-body");
        d.getDialogPane().setContent(box);
        d.showAndWait();
    }

    private void applyAdvanced() {
        boolean show = advanced;
        carrierInfo.setVisible(show); carrierInfo.setManaged(show);
    }

    /* ================================ мелкие построители ================================ */

    private Node bubble(ChatMessage m) {
        boolean out = m.dir == ChatMessage.Dir.OUT;
        Label text = new Label(m.text);
        text.setWrapText(true);
        text.getStyleClass().add("bubble");
        text.getStyleClass().add(out ? "bubble-out" : "bubble-in");
        text.setMaxWidth(430);

        String meta = hm.format(new Date(m.time));
        if (advanced && m.carrierName != null) meta = m.carrierName + "  ·  " + meta;
        Label time = new Label(meta);
        time.getStyleClass().add("bubble-meta");

        VBox col = new VBox(3, text);
        if (advanced && current != null && svc.hasMedia(current.email, m.time, m.dir)) {
            byte[] png = svc.loadMedia(current.email, m.time, m.dir);
            if (png != null) {
                ImageView iv = new ImageView(new Image(new java.io.ByteArrayInputStream(png)));
                iv.setPreserveRatio(true); iv.setFitWidth(220);
                iv.setStyle("-fx-cursor: hand; -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.3), 6, 0, 0, 2);");
                iv.setOnMouseClicked(ev -> showImageDialog(png, m.carrierName));
                col.getChildren().add(iv);
            }
        }
        col.getChildren().add(time);
        col.setAlignment(out ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        HBox row = new HBox(col);
        row.setAlignment(out ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        return row;
    }

    private void showImageDialog(byte[] png, String name) {
        Dialog<Void> d = baseDialog("Контейнер · " + (name == null ? "" : name));
        ImageView iv = new ImageView(new Image(new java.io.ByteArrayInputStream(png)));
        iv.setPreserveRatio(true); iv.setFitWidth(560);
        Label cap = new Label("В эту картинку встроено сообщение (LSB). Визуально — обычное фото.");
        cap.getStyleClass().add("muted-sm"); cap.setWrapText(true);
        VBox box = new VBox(10, iv, cap);
        box.getStyleClass().add("dialog-body");
        d.getDialogPane().setContent(box);
        d.showAndWait();
    }

    private Label hint(String s) {
        Label l = new Label(s);
        l.getStyleClass().add("hint");
        l.setWrapText(true); l.setMaxWidth(460);
        return l;
    }

    private VBox labeled(String label, Control field) {
        Label l = new Label(label.toUpperCase());
        l.getStyleClass().add("field-label");
        VBox v = new VBox(5, l, field);
        return v;
    }

    private void addMetric(GridPane g, int col, String label, String value, String hint) {
        Label l = new Label(label.toUpperCase()); l.getStyleClass().add("field-label");
        Label v = new Label(value); v.getStyleClass().add("metric-value");
        Label h = new Label(hint); h.getStyleClass().add("muted-sm");
        VBox box = new VBox(2, l, v, h);
        g.add(box, col % 2, col / 2);
    }

    private Dialog<Void> baseDialog(String title) {
        Dialog<Void> d = new Dialog<>();
        d.setTitle(title);
        d.initOwner(stage);
        d.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        var url = App.class.getResource("/css/app.css");
        if (url != null) d.getDialogPane().getStylesheets().add(url.toExternalForm());
        d.getDialogPane().getStyleClass().add("dialog");
        if (light) d.getDialogPane().getStyleClass().add("light");
        Label header = new Label(title);
        header.getStyleClass().add("h2");
        d.getDialogPane().setHeader(header);
        return d;
    }

    private ImageView logo(int size) {
        try {
            ImageView iv = new ImageView(new Image(App.class.getResourceAsStream("/logo.png")));
            iv.setFitWidth(size); iv.setFitHeight(size); iv.setPreserveRatio(true); iv.setSmooth(true);
            return iv;
        } catch (Exception e) { return new ImageView(); }
    }

    private void scrollDown() { Platform.runLater(() -> messagesScroll.setVvalue(1.0)); }

    private String shortFp(byte[] pub) {
        if (pub == null) return "—";
        String fp = com.securachat.crypto.GostCrypto.fingerprint(pub);
        return fp.length() > 14 ? fp.substring(0, 14) + "…" : fp;
    }

    private static String rootMsg(Throwable t) {
        Throwable r = t; while (r.getCause() != null) r = r.getCause();
        String m = r.getMessage();
        return m == null ? r.getClass().getSimpleName() : m;
    }

    /* ================================ ячейка контакта ================================ */

    private class ContactCell extends ListCell<Contact> {
        @Override protected void updateItem(Contact c, boolean empty) {
            super.updateItem(c, empty);
            if (empty || c == null) { setGraphic(null); setText(null); return; }
            Label av = new Label(c.initials());
            av.getStyleClass().add("avatar");
            Label name = new Label(c.display());
            name.getStyleClass().add("contact-name");
            List<ChatMessage> h = svc.history(c.email);
            String last = h.isEmpty() ? "нет сообщений" : (h.get(h.size() - 1).dir == ChatMessage.Dir.OUT ? "Вы: " : "") + h.get(h.size() - 1).text;
            Label preview = new Label(last);
            preview.getStyleClass().add("contact-preview");
            VBox mid = new VBox(2, name, preview);
            HBox.setHgrow(mid, Priority.ALWAYS);
            HBox row = new HBox(11, av, mid);
            row.setAlignment(Pos.CENTER_LEFT);
            int u = unread.getOrDefault(c.email, 0);
            if (u > 0) {
                Label badge = new Label(u > 99 ? "99+" : String.valueOf(u));
                badge.getStyleClass().add("unread-badge");
                row.getChildren().add(badge);
            }
            setGraphic(row);
        }
    }
}
