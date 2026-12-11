package com.securachat.model;

/** Контакт: имя, e-mail и открытый ключ X25519. */
public class Contact {
    public String name;
    public String email;
    public byte[] publicKey;   // 32 байта X25519

    public Contact() {}
    public Contact(String name, String email, byte[] publicKey) {
        this.name = name; this.email = email; this.publicKey = publicKey;
    }

    public String initials() {
        String s = (name == null || name.isBlank()) ? email : name;
        return s == null || s.isBlank() ? "?" : s.trim().substring(0, 1).toUpperCase();
    }
    public String display() { return (name == null || name.isBlank()) ? email : name; }
}
