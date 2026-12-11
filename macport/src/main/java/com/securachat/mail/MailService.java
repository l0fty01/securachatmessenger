package com.securachat.mail;

import jakarta.mail.Address;
import jakarta.mail.BodyPart;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.util.ByteArrayDataSource;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/** Отправка (SMTP) и приём (IMAP) писем с PNG-вложениями. */
public class MailService {

    /** Одно входящее письмо с картинкой. */
    public static final class Incoming {
        public final String fromEmail;
        public final byte[] png;
        public final String messageId;
        public final long time;
        public Incoming(String fromEmail, byte[] png, String messageId, long time) {
            this.fromEmail = fromEmail; this.png = png; this.messageId = messageId; this.time = time;
        }
    }

    /** Проверка входа в ящик по IMAP. Бросает исключение при неуспехе. */
    public void testLogin(MailConfig c) throws Exception {
        Session session = Session.getInstance(imapProps(c));
        try (Store store = session.getStore("imaps")) {
            store.connect(c.imapHost, c.imapPort, c.email, c.password);
        }
    }

    /** Отправить письмо с PNG-вложением. */
    public void send(MailConfig c, String toEmail, String subject, byte[] png, String filename) throws Exception {
        Session session = Session.getInstance(smtpProps(c));
        MimeMessage msg = new MimeMessage(session);
        msg.setFrom(new InternetAddress(c.email));
        msg.setRecipients(Message.RecipientType.TO, InternetAddress.parse(toEmail));
        msg.setSubject(subject, "UTF-8");

        MimeBodyPart text = new MimeBodyPart();
        text.setText("", "UTF-8");

        MimeBodyPart image = new MimeBodyPart();
        image.setDataHandler(new jakarta.activation.DataHandler(new ByteArrayDataSource(png, "image/png")));
        image.setFileName(filename);

        Multipart mp = new MimeMultipart();
        mp.addBodyPart(text);
        mp.addBodyPart(image);
        msg.setContent(mp);

        try (Transport t = session.getTransport("smtp")) {
            t.connect(c.smtpHost, c.smtpPort, c.email, c.password);
            t.sendMessage(msg, msg.getAllRecipients());
        }
    }

    /** Забрать из INBOX письма с PNG-вложениями (последние {@code lookback}), кроме уже обработанных. */
    public List<Incoming> fetchImages(MailConfig c, java.util.Set<String> processedIds, int lookback) throws Exception {
        List<Incoming> result = new ArrayList<>();
        Session session = Session.getInstance(imapProps(c));
        try (Store store = session.getStore("imaps")) {
            store.connect(c.imapHost, c.imapPort, c.email, c.password);
            Folder inbox = store.getFolder("INBOX");
            inbox.open(Folder.READ_ONLY);
            jakarta.mail.UIDFolder uf = (jakarta.mail.UIDFolder) inbox;
            int total = inbox.getMessageCount();
            int from = Math.max(1, total - lookback + 1);
            if (total >= 1) {
                Message[] msgs = inbox.getMessages(from, total);
                for (Message m : msgs) {
                    try {
                        // стабильный идентификатор письма — IMAP UID (есть у любого провайдера)
                        String id = "uid:" + uf.getUID(m);
                        if (processedIds.contains(id)) continue;
                        byte[] png = firstPng(m);
                        if (png == null) continue;
                        String fromAddr = firstFrom(m);
                        long time = m.getSentDate() != null ? m.getSentDate().getTime() : System.currentTimeMillis();
                        result.add(new Incoming(fromAddr, png, id, time));
                    } catch (Exception ignore) { /* пропускаем нечитаемое письмо */ }
                }
            }
            inbox.close(false);
        }
        return result;
    }

    /* ============================ разбор письма ============================ */

    private static byte[] firstPng(Part part) throws Exception {
        Object content = part.getContent();
        if (content instanceof Multipart mp) {
            for (int i = 0; i < mp.getCount(); i++) {
                BodyPart bp = mp.getBodyPart(i);
                byte[] r = firstPng(bp);
                if (r != null) return r;
            }
            return null;
        }
        String fn = part.getFileName();
        boolean isPng = (part.isMimeType("image/png"))
                || (fn != null && fn.toLowerCase().endsWith(".png"));
        if (isPng && content instanceof InputStream in) {
            return in.readAllBytes();
        }
        if (isPng) {
            try (InputStream in = part.getInputStream()) { return in.readAllBytes(); }
        }
        return null;
    }

    private static String firstFrom(Message m) throws Exception {
        Address[] from = m.getFrom();
        if (from == null || from.length == 0) return "unknown";
        if (from[0] instanceof InternetAddress ia) return ia.getAddress();
        return from[0].toString();
    }

    private static String messageId(Message m) throws Exception {
        String[] h = m.getHeader("Message-ID");
        return (h != null && h.length > 0) ? h[0] : null;
    }

    /* ============================ свойства сессий ============================ */

    private static Properties imapProps(MailConfig c) {
        Properties p = new Properties();
        p.put("mail.store.protocol", "imaps");
        p.put("mail.imaps.host", c.imapHost);
        p.put("mail.imaps.port", String.valueOf(c.imapPort));
        p.put("mail.imaps.ssl.enable", "true");
        p.put("mail.imaps.connectiontimeout", "15000");
        p.put("mail.imaps.timeout", "20000");
        return p;
    }

    private static Properties smtpProps(MailConfig c) {
        Properties p = new Properties();
        p.put("mail.transport.protocol", "smtp");
        p.put("mail.smtp.host", c.smtpHost);
        p.put("mail.smtp.port", String.valueOf(c.smtpPort));
        p.put("mail.smtp.auth", "true");
        if (c.smtpPort == 465) {
            p.put("mail.smtp.ssl.enable", "true");
        } else {
            p.put("mail.smtp.starttls.enable", "true");
        }
        p.put("mail.smtp.connectiontimeout", "15000");
        p.put("mail.smtp.timeout", "20000");
        return p;
    }
}
