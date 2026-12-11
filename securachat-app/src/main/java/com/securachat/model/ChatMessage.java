package com.securachat.model;

/** Сообщение в истории переписки. */
public class ChatMessage {
    public enum Dir { IN, OUT }

    public Dir dir;
    public String text;
    public long time;          // epoch millis
    public String carrierName; // имя файла-контейнера (для расширенного режима), может быть null

    public ChatMessage() {}
    public ChatMessage(Dir dir, String text, long time, String carrierName) {
        this.dir = dir; this.text = text; this.time = time; this.carrierName = carrierName;
    }
}
