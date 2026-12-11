package com.securachat.core;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Встроенный апдейтер: читает публичный манифест latest.json (версия + ссылка на
 * установщик), сравнивает с текущей версией, качает и запускает установщик.
 * Установщик собран с фиксированным upgrade-UUID, поэтому ставится поверх.
 */
public final class Updater {

    /** Публичный манифест обновлений. */
    public static final String MANIFEST_URL =
            "https://raw.githubusercontent.com/l0fty01/securachat-updates/main/latest.json";

    private Updater() {}

    public static final class Info {
        public final String version, url, notes;
        public Info(String version, String url, String notes) { this.version = version; this.url = url; this.notes = notes; }
    }

    /** @return сведения о новой версии, либо null если установлена последняя. */
    public static Info check(String currentVersion) throws Exception {
        HttpClient c = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(MANIFEST_URL))
                .timeout(Duration.ofSeconds(15)).header("Cache-Control", "no-cache").GET().build();
        HttpResponse<String> r = c.send(req, HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 200) throw new Exception("сервер обновлений вернул " + r.statusCode());
        String body = r.body();
        String ver = json(body, "version"), url = json(body, "url"), notes = json(body, "notes");
        if (ver == null || url == null) throw new Exception("некорректный манифест обновлений");
        return compare(ver, currentVersion) > 0 ? new Info(ver, url, notes) : null;
    }

    /** Скачать установщик во временный файл. */
    public static Path download(String url) throws Exception {
        HttpClient c = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        Path tmp = Files.createTempFile("SecuraChat-update-", ".exe");
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).GET().build();
        HttpResponse<Path> r = c.send(req, HttpResponse.BodyHandlers.ofFile(tmp));
        if (r.statusCode() != 200) throw new Exception("скачивание вернуло " + r.statusCode());
        return tmp;
    }

    /** Запустить установщик (приложение после этого должно закрыться). */
    public static void runInstaller(Path installer) throws Exception {
        new ProcessBuilder(installer.toAbsolutePath().toString()).start();
    }

    /* ---- утилиты ---- */

    private static String json(String body, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\"([^\"]*)\"").matcher(body);
        return m.find() ? m.group(1) : null;
    }

    /** Сравнение версий вида 1.0.9. @return >0 если a новее b. */
    public static int compare(String a, String b) {
        String[] pa = a.trim().split("\\."), pb = b.trim().split("\\.");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int x = i < pa.length ? parse(pa[i]) : 0;
            int y = i < pb.length ? parse(pb[i]) : 0;
            if (x != y) return Integer.compare(x, y);
        }
        return 0;
    }
    private static int parse(String s) { try { return Integer.parseInt(s.replaceAll("\\D", "")); } catch (Exception e) { return 0; } }
}
