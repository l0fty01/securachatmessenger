package com.securachat.core;

import com.securachat.crypto.GostCrypto;
import com.securachat.mail.MailConfig;
import com.securachat.mail.MailService;
import com.securachat.model.ChatMessage;
import com.securachat.model.Contact;
import com.securachat.stego.CoverArt;
import com.securachat.stego.LsbStego;
import com.securachat.util.Bytes;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Центральный сервис: личность, контакты, отправка/приём скрытых сообщений. */
public class SecuraService {

    public static final int COVER_W = 1280, COVER_H = 720;

    private Store store;
    private byte[] myPriv, myPub;
    private String myEmail;
    private MailConfig config;
    private final MailService mail = new MailService();
    private final List<Contact> contacts = new ArrayList<>();
    private Set<String> processed;

    private ScheduledExecutorService poller;
    private final Random rnd = new Random();

    // колбэки (App оборачивает их в Platform.runLater)
    public BiConsumer<Contact, ChatMessage> onMessage = (c, m) -> {};
    public Consumer<Contact> onContactAdded = c -> {};
    public Consumer<String> onError = e -> {};

    /* ============================ инициализация ============================ */

    public void init(Path dataDir) {
        store = new Store(dataDir);
        processed = new java.util.LinkedHashSet<>();
    }

    /** Хранилище уже создано (есть соль и контрольный маркер)? */
    public boolean isInitialized() { return store.isInitialized() && store.hasCheck(); }

    /** Создать защищённое хранилище под новый мастер-пароль. */
    public void createStore(char[] masterPassword) {
        byte[] salt = store.loadOrCreateSalt();
        byte[] key = GostCrypto.deriveKeyFromPassword(masterPassword, salt);
        store.setKey(key);
        store.writeCheck();
        loadAll();
    }

    /** Разблокировать хранилище мастер-паролем. @return false при неверном пароле. */
    public boolean unlock(char[] masterPassword) {
        byte[] salt = store.loadOrCreateSalt();
        byte[] key = GostCrypto.deriveKeyFromPassword(masterPassword, salt);
        store.setKey(key);
        if (!store.verify()) { store.setKey(null); return false; }
        loadAll();
        return true;
    }

    private void loadAll() {
        String[] id = store.loadIdentity();
        if (id != null) { myEmail = id[0]; myPriv = Bytes.unb64(id[1]); myPub = Bytes.unb64(id[2]); }
        contacts.clear(); contacts.addAll(store.loadContacts());
        processed = store.loadProcessed();
        config = store.loadConfig();
    }

    /** Переподключиться к сохранённому ящику (после разблокировки). */
    public void reconnect() throws Exception {
        if (config == null) throw new IllegalStateException("Нет сохранённого ящика");
        mail.testLogin(config);
        startPolling();
    }

    public boolean hasIdentity() { return myPriv != null; }
    public MailConfig savedConfig() { return config; }
    public String myEmail() { return myEmail; }
    public byte[] myPublicKey() { return myPub; }
    public String myFingerprint() { return GostCrypto.fingerprint(myPub); }
    public List<Contact> contacts() { return contacts; }

    /* ============================ вход ============================ */

    /** Проверить почту, при первом входе создать пару ключей, запустить опрос. */
    public void login(MailConfig c) throws Exception {
        mail.testLogin(c);   // бросит исключение при неверных данных
        if (myPriv == null || myEmail == null || !myEmail.equalsIgnoreCase(c.email)) {
            GostCrypto.KeyPair kp = GostCrypto.generateKeyPair();
            myPriv = kp.priv; myPub = kp.pub; myEmail = c.email;
            store.saveIdentity(myEmail, myPriv, myPub);
        }
        this.config = c;
        store.saveConfig(c);
        startPolling();
    }

    /* ============================ контакты ============================ */

    public String inviteLink() {
        return "securachat://add?u=" + Bytes.b64url(Bytes.utf8(myEmail)) + "&k=" + Bytes.b64url(myPub);
    }

    /** Разобрать ссылку-приглашение и добавить контакт. @return контакт или null. */
    public Contact addFromLink(String link) {
        try {
            int q = link.indexOf('?');
            String query = q >= 0 ? link.substring(q + 1) : link;
            String email = null, name = null; byte[] pub = null;
            for (String kv : query.split("&")) {
                int eq = kv.indexOf('=');
                if (eq < 0) continue;
                String k = kv.substring(0, eq), v = kv.substring(eq + 1);
                switch (k) {
                    case "u" -> email = Bytes.str(Bytes.unb64url(v));
                    case "k" -> pub = Bytes.unb64url(v);
                    case "n" -> name = Bytes.str(Bytes.unb64url(v));
                }
            }
            if (email == null || pub == null) return null;
            Contact c = upsertContact(email, name != null ? name : email, pub);
            return c;
        } catch (Exception e) { return null; }
    }

    public Contact upsertContact(String email, String name, byte[] pub) {
        for (Contact c : contacts) {
            if (c.email.equalsIgnoreCase(email)) {
                c.publicKey = pub;
                if (name != null && !name.isBlank()) c.name = name;
                store.saveContacts(contacts);
                return c;
            }
        }
        Contact c = new Contact(name, email, pub);
        contacts.add(c);
        store.saveContacts(contacts);
        return c;
    }

    public List<ChatMessage> history(String email) { return store.loadHistory(email); }

    public void renameContact(String email, String name) {
        for (Contact c : contacts) {
            if (c.email.equalsIgnoreCase(email)) {
                c.name = (name == null || name.trim().isEmpty()) ? null : name.trim();
                store.saveContacts(contacts);
                return;
            }
        }
    }

    public String theme() { return store != null ? store.loadTheme() : "dark"; }
    public void setTheme(String t) { if (store != null) store.saveTheme(t); }

    /* ============================ отправка ============================ */

    public ChatMessage sendText(Contact to, String text) throws Exception {
        if (to.publicKey == null) throw new IllegalStateException("У контакта нет ключа — добавьте его по ссылке-приглашению");
        byte[] sessionKey = GostCrypto.deriveSessionKey(GostCrypto.agree(myPriv, to.publicKey));
        byte[] payload = Envelope.encode(myPub, sessionKey, text);

        BufferedImage cover = CoverArt.generate(COVER_W, COVER_H, rnd.nextLong());
        BufferedImage stego = LsbStego.embed(cover, payload);
        byte[] png = LsbStego.toPng(stego);
        String filename = "IMG_" + (1000 + rnd.nextInt(9000)) + ".png";

        mail.send(config, to.email, "Фото", png, filename);

        ChatMessage m = new ChatMessage(ChatMessage.Dir.OUT, text, System.currentTimeMillis(), filename);
        store.appendHistory(to.email, m);
        store.saveMedia(mediaName(to.email, m.time, ChatMessage.Dir.OUT), png);
        return m;
    }

    /* контейнеры для расширенного режима */
    private static String mediaName(String email, long time, ChatMessage.Dir dir) {
        return email.replaceAll("[^a-zA-Z0-9._@-]", "_") + "_" + time + "_" + dir.name() + ".png";
    }
    public byte[] loadMedia(String email, long time, ChatMessage.Dir dir) { return store.loadMedia(mediaName(email, time, dir)); }
    public boolean hasMedia(String email, long time, ChatMessage.Dir dir) { return store.hasMedia(mediaName(email, time, dir)); }

    /* выход и очистка */
    public void logout() {
        stopPolling();
        myPriv = null; myPub = null; myEmail = null; config = null;
        contacts.clear(); processed = new java.util.LinkedHashSet<>();
        if (store != null) store.setKey(null);
    }
    public void wipeData() {
        stopPolling();
        if (store != null) store.wipe();
        myPriv = null; myPub = null; myEmail = null; config = null;
        contacts.clear(); processed = new java.util.LinkedHashSet<>();
    }

    /* ============================ приём (опрос) ============================ */

    private void startPolling() {
        stopPolling();
        poller = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "securachat-poller"); t.setDaemon(true); return t;
        });
        poller.scheduleWithFixedDelay(this::pollSafe, 2, 12, TimeUnit.SECONDS);
    }
    public void stopPolling() { if (poller != null) { poller.shutdownNow(); poller = null; } }

    private void pollSafe() {
        try { pollOnce(); }
        catch (Exception e) { onError.accept("Опрос почты: " + e.getMessage()); }
    }

    /** Разовая немедленная проверка почты (например, при запуске приложения). */
    public void pollNow() {
        if (config == null) return;
        Thread t = new Thread(this::pollSafe, "poll-now");
        t.setDaemon(true);
        t.start();
    }

    private void pollOnce() throws Exception {
        List<MailService.Incoming> items = mail.fetchImages(config, processed, 80);
        boolean changed = false;
        for (MailService.Incoming in : items) {
            if (in.messageId != null) { processed.add(in.messageId); changed = true; }
            byte[] payload;
            try {
                BufferedImage img = LsbStego.fromPng(in.png);
                payload = LsbStego.extract(img);
            } catch (Exception ex) { continue; }
            if (payload == null) continue;                 // не наш контейнер

            Envelope.Parsed p;
            try { p = Envelope.decode(payload, myPriv); }
            catch (Exception ex) { continue; }             // не нам / чужой ключ
            if (p == null) continue;

            Contact c = findByEmail(in.fromEmail);
            boolean isNew = (c == null);
            if (isNew) c = upsertContact(in.fromEmail, in.fromEmail, p.senderPub);
            else if (c.publicKey == null) { c.publicKey = p.senderPub; store.saveContacts(contacts); }

            ChatMessage m = new ChatMessage(ChatMessage.Dir.IN, p.text, p.time, null);
            if (!historyContains(c.email, m)) {          // защита от повторного добавления
                store.appendHistory(c.email, m);
                store.saveMedia(mediaName(c.email, m.time, ChatMessage.Dir.IN), in.png);
                if (isNew) onContactAdded.accept(c);
                onMessage.accept(c, m);
            }
        }
        if (changed) store.saveProcessed(processed);
    }

    private boolean historyContains(String email, ChatMessage m) {
        for (ChatMessage h : store.loadHistory(email))
            if (h.dir == m.dir && h.time == m.time && java.util.Objects.equals(h.text, m.text)) return true;
        return false;
    }

    private Contact findByEmail(String email) {
        for (Contact c : contacts) if (c.email.equalsIgnoreCase(email)) return c;
        return null;
    }
}
