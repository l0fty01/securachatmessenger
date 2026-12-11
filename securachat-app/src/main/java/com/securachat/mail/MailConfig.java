package com.securachat.mail;

/** Настройки почтового ящика (IMAP приём + SMTP отправка). */
public class MailConfig {
    public String email;
    public String password;      // пароль приложения
    public String imapHost;
    public int    imapPort = 993;
    public String smtpHost;
    public int    smtpPort = 465;   // 465 = SSL, 587 = STARTTLS

    public MailConfig() {}

    /** Автоопределение серверов по домену e-mail. */
    public static MailConfig forEmail(String email) {
        MailConfig c = new MailConfig();
        c.email = email;
        String dom = email == null || !email.contains("@") ? "" : email.substring(email.indexOf('@') + 1).toLowerCase();
        switch (dom) {
            case "gmail.com" -> { c.imapHost = "imap.gmail.com"; c.smtpHost = "smtp.gmail.com"; c.smtpPort = 465; }
            case "yandex.ru", "ya.ru", "yandex.com" -> { c.imapHost = "imap.yandex.ru"; c.smtpHost = "smtp.yandex.ru"; c.smtpPort = 465; }
            case "mail.ru", "bk.ru", "inbox.ru", "list.ru" -> { c.imapHost = "imap.mail.ru"; c.smtpHost = "smtp.mail.ru"; c.smtpPort = 465; }
            case "outlook.com", "hotmail.com", "live.com" -> { c.imapHost = "outlook.office365.com"; c.smtpHost = "smtp.office365.com"; c.smtpPort = 587; }
            default -> { c.imapHost = "imap." + dom; c.smtpHost = "smtp." + dom; c.smtpPort = 465; }
        }
        return c;
    }
}
