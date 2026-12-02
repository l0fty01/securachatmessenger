package com.securachat;

/**
 * Точка входа для «толстого» JAR. Отдельный класс, не наследующий Application,
 * позволяет запускать JavaFX из classpath (натив-библиотеки извлекаются автоматически).
 */
public class Launcher {
    public static void main(String[] args) {
        App.main(args);
        System.exit(0);
    }
}
