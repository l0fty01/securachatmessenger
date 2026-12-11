package com.securachat.core;

import com.securachat.crypto.GostCrypto;
import com.securachat.mail.MailConfig;
import com.securachat.model.ChatMessage;
import com.securachat.model.Contact;
import com.securachat.util.Bytes;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Локальное зашифрованное хранилище (папка data рядом с приложением).
 *
 * Всё содержимое (приватный ключ, пароль почты, контакты, история переписки) хранится
 * зашифрованным: мастер-пароль → Argon2id → мастер-ключ → шифрование каждого файла
 * Кузнечиком (seal/open, ГОСТ). На диске лежат только соль (открыто) и шифртексты.
 */
public class Store {

    private static final String CHECK_PLAINTEXT = "SECURACHAT-OK";

    private final Path dir;
    private final Path historyDir;
    private byte[] key;   // мастер-ключ; null, пока хранилище не разблокировано

    public Store(Path dataDir) {
        this.dir = dataDir;
        this.historyDir = dataDir.resolve("history");
        try { Files.createDirectories(historyDir); }
        catch (IOException e) { throw new RuntimeException("Не удалось создать папку данных: " + dataDir, e); }
    }

    /* ------------------------- тема (не секрет, открыто) ------------------------- */

    public void saveTheme(String theme) {
        try { Files.writeString(dir.resolve("theme.txt"), theme); } catch (IOException ignore) {}
    }
    public String loadTheme() {
        try {
            Path f = dir.resolve("theme.txt");
            return Files.exists(f) ? Files.readString(f).trim() : "dark";
        } catch (IOException e) { return "dark"; }
    }

    /* ------------------------- мастер-ключ / инициализация ------------------------- */

    public boolean isInitialized() { return Files.exists(dir.resolve("store.salt")); }

    /** Соль Argon2id (создаётся при первой инициализации). */
    public byte[] loadOrCreateSalt() {
        Path f = dir.resolve("store.salt");
        try {
            if (Files.exists(f)) return Files.readAllBytes(f);
            byte[] salt = GostCrypto.randomBytes(16);
            Files.write(f, salt);
            return salt;
        } catch (IOException e) { throw new RuntimeException("Соль хранилища", e); }
    }

    public void setKey(byte[] key) { this.key = key; }

    /** Записать контрольный маркер (для проверки мастер-пароля). */
    public void writeCheck() { writeEnc("check.bin", CHECK_PLAINTEXT); }

    /** Проверить, что текущий ключ верный. */
    public boolean verify() {
        String s = readEnc("check.bin");
        return CHECK_PLAINTEXT.equals(s);
    }
    public boolean hasCheck() { return Files.exists(dir.resolve("check.bin")); }

    /* ------------------------- личность ------------------------- */

    public void saveIdentity(String email, byte[] priv, byte[] pub) {
        writeEnc("identity.bin", email + "\n" + Bytes.b64(priv) + "\n" + Bytes.b64(pub));
    }
    public String[] loadIdentity() {
        String s = readEnc("identity.bin");
        if (s == null) return null;
        String[] p = s.split("\n");
        return p.length >= 3 ? new String[]{p[0], p[1], p[2]} : null;
    }

    /* ------------------------- настройки почты ------------------------- */

    public void saveConfig(MailConfig c) {
        writeEnc("config.bin", String.join("\n",
                c.email, c.password, c.imapHost, String.valueOf(c.imapPort), c.smtpHost, String.valueOf(c.smtpPort)));
    }
    public MailConfig loadConfig() {
        String s = readEnc("config.bin");
        if (s == null) return null;
        String[] p = s.split("\n", -1);
        if (p.length < 6) return null;
        MailConfig c = new MailConfig();
        c.email = p[0]; c.password = p[1]; c.imapHost = p[2];
        c.imapPort = Integer.parseInt(p[3]); c.smtpHost = p[4]; c.smtpPort = Integer.parseInt(p[5]);
        return c;
    }

    /* ------------------------- контакты ------------------------- */

    public void saveContacts(List<Contact> contacts) {
        StringBuilder sb = new StringBuilder();
        for (Contact c : contacts)
            sb.append(c.email).append('|').append(c.name == null ? "" : c.name)
              .append('|').append(Bytes.b64(c.publicKey)).append('\n');
        writeEnc("contacts.bin", sb.toString());
    }
    public List<Contact> loadContacts() {
        List<Contact> list = new ArrayList<>();
        String s = readEnc("contacts.bin");
        if (s == null) return list;
        for (String line : s.split("\n")) {
            if (line.isBlank()) continue;
            String[] p = line.split("\\|", -1);
            if (p.length >= 3) list.add(new Contact(p[1], p[0], Bytes.unb64(p[2])));
        }
        return list;
    }

    /* ------------------------- обработанные письма ------------------------- */

    public Set<String> loadProcessed() {
        Set<String> set = new LinkedHashSet<>();
        String s = readEnc("processed.bin");
        if (s != null) for (String line : s.split("\n")) if (!line.isBlank()) set.add(line);
        return set;
    }
    public void saveProcessed(Set<String> ids) { writeEnc("processed.bin", String.join("\n", ids)); }

    /* ------------------------- история переписки ------------------------- */

    public synchronized boolean appendHistory(String contactEmail, ChatMessage m) {
        List<ChatMessage> list = loadHistory(contactEmail);
        if (m.dir == ChatMessage.Dir.IN && list.stream().anyMatch(old -> old.dir == ChatMessage.Dir.IN
                && old.time == m.time && java.util.Objects.equals(old.text, m.text))) return false;
        list.add(m);
        saveHistory(contactEmail, list);
        return true;
    }

    private void saveHistory(String contactEmail, List<ChatMessage> list) {
        StringBuilder sb = new StringBuilder();
        for (ChatMessage m : list)
            sb.append(m.dir.name()).append('|').append(m.time).append('|')
              .append(m.carrierName == null ? "" : m.carrierName).append('|')
              .append(Bytes.b64(Bytes.utf8(m.text))).append('\n');
        writeEncFile(historyName(contactEmail), sb.toString());
    }
    private record IncomingKey(long time, String text) {}

    public synchronized List<ChatMessage> loadHistory(String contactEmail) {
        List<ChatMessage> list = new ArrayList<>();
        String s = readEncFile(historyName(contactEmail));
        if (s == null) return list;
        Set<IncomingKey> incoming = new LinkedHashSet<>();
        for (String line : s.split("\n")) {
            if (line.isBlank()) continue;
            String[] p = line.split("\\|", -1);
            if (p.length >= 4) {
                ChatMessage m = new ChatMessage();
                m.dir = ChatMessage.Dir.valueOf(p[0]);
                m.time = Long.parseLong(p[1]);
                m.carrierName = p[2].isEmpty() ? null : p[2];
                m.text = Bytes.str(Bytes.unb64(p[3]));
                if (m.dir == ChatMessage.Dir.IN && !incoming.add(new IncomingKey(m.time, m.text))) continue;
                list.add(m);
            }
        }
        return list;
    }
    private String historyName(String email) {
        return "history/" + email.replaceAll("[^a-zA-Z0-9._@-]", "_") + ".bin";
    }

    /* ------------------------- контейнеры (media) ------------------------- */

    public void saveMedia(String name, byte[] data) {
        if (key == null) return;
        try {
            Path md = dir.resolve("media");
            Files.createDirectories(md);
            Files.write(md.resolve(name), GostCrypto.seal(key, data, Bytes.utf8("media/" + name)));
        } catch (Exception ignore) {}
    }
    public byte[] loadMedia(String name) {
        if (key == null) return null;
        try {
            Path f = dir.resolve("media").resolve(name);
            if (!Files.exists(f)) return null;
            return GostCrypto.open(key, Files.readAllBytes(f), Bytes.utf8("media/" + name));
        } catch (Exception e) { return null; }
    }
    public boolean hasMedia(String name) { return Files.exists(dir.resolve("media").resolve(name)); }

    /* ------------------------- полная очистка ------------------------- */

    public void wipe() {
        deleteRecursive(dir.toFile(), false);
        try { Files.createDirectories(historyDir); } catch (IOException ignore) {}
        key = null;
    }
    private void deleteRecursive(java.io.File f, boolean self) {
        java.io.File[] ch = f.listFiles();
        if (ch != null) for (java.io.File c : ch) deleteRecursive(c, true);
        if (self) f.delete();
    }

    /* ------------------------- шифрованный ввод-вывод ------------------------- */

    private void writeEnc(String name, String content) { writeEncFile(name, content); }
    private String readEnc(String name) { return readEncFile(name); }

    private void writeEncFile(String name, String content) {
        if (key == null) throw new IllegalStateException("Хранилище не разблокировано");
        byte[] ct = GostCrypto.seal(key, Bytes.utf8(content), Bytes.utf8(name));
        try { Files.write(dir.resolve(name), ct); }
        catch (IOException e) { throw new RuntimeException("Запись " + name, e); }
    }
    private String readEncFile(String name) {
        if (key == null) return null;
        try {
            Path f = dir.resolve(name);
            if (!Files.exists(f)) return null;
            byte[] ct = Files.readAllBytes(f);
            return Bytes.str(GostCrypto.open(key, ct, Bytes.utf8(name)));
        } catch (Exception e) { return null; }   // неверный ключ или повреждение
    }
}
