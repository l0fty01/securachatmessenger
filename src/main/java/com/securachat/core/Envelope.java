package com.securachat.core;

import com.securachat.crypto.GostCrypto;
import com.securachat.util.Bytes;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Конверт сообщения — то, что прячется в контейнер (до стеганографии).
 *
 * Раскладка:
 *   [магия 'S''C''0''1'] [версия 1] [senderPub 32] [sealedLen 4] [sealed ...]
 * где senderPub — открытый ключ отправителя (X25519, в открытом виде, нужен получателю
 * для вычисления сеансового ключа), а sealed — результат GostCrypto.seal() над телом:
 *   тело = [timestamp 8] [текст UTF-8]
 */
public final class Envelope {

    private static final byte[] MAGIC = {'S', 'C', '0', '1'};
    private static final byte VERSION = 1;

    private Envelope() {}

    public static final class Parsed {
        public final byte[] senderPub;
        public final long time;
        public final String text;
        public Parsed(byte[] senderPub, long time, String text) {
            this.senderPub = senderPub; this.time = time; this.text = text;
        }
    }

    /** Собрать конверт: sessionKey = HKDF(X25519(senderPriv, recipientPub)). */
    public static byte[] encode(byte[] senderPub, byte[] sessionKey, String text) {
        long time = System.currentTimeMillis();
        byte[] textB = text.getBytes(StandardCharsets.UTF_8);
        byte[] body = new byte[8 + textB.length];
        for (int i = 0; i < 8; i++) body[i] = (byte) (time >>> (56 - 8 * i));
        System.arraycopy(textB, 0, body, 8, textB.length);

        byte[] aad = aad(senderPub);
        byte[] sealed = GostCrypto.seal(sessionKey, body, aad);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(MAGIC);
        out.write(VERSION);
        out.writeBytes(senderPub);
        writeInt(out, sealed.length);
        out.writeBytes(sealed);
        return out.toByteArray();
    }

    /** Разобрать конверт: sessionKey = HKDF(X25519(myPriv, senderPub)). */
    public static Parsed decode(byte[] payload, byte[] myPriv) {
        if (payload.length < 4 + 1 + 32 + 4) return null;
        for (int i = 0; i < 4; i++) if (payload[i] != MAGIC[i]) return null;
        int pos = 4;
        byte version = payload[pos++];
        if (version != VERSION) return null;
        byte[] senderPub = Arrays.copyOfRange(payload, pos, pos + 32); pos += 32;
        int sealedLen = readInt(payload, pos); pos += 4;
        if (sealedLen < 0 || pos + sealedLen > payload.length) return null;
        byte[] sealed = Arrays.copyOfRange(payload, pos, pos + sealedLen);

        byte[] sessionKey = GostCrypto.deriveSessionKey(GostCrypto.agree(myPriv, senderPub));
        byte[] body = GostCrypto.open(sessionKey, sealed, aad(senderPub)); // бросит CryptoException при неверной MAC

        long time = 0; for (int i = 0; i < 8; i++) time = (time << 8) | (body[i] & 0xff);
        String text = new String(body, 8, body.length - 8, StandardCharsets.UTF_8);
        return new Parsed(senderPub, time, text);
    }

    private static byte[] aad(byte[] senderPub) {
        byte[] aad = new byte[4 + 1 + senderPub.length];
        System.arraycopy(MAGIC, 0, aad, 0, 4);
        aad[4] = VERSION;
        System.arraycopy(senderPub, 0, aad, 5, senderPub.length);
        return aad;
    }

    private static void writeInt(ByteArrayOutputStream o, int v) {
        o.write((v >>> 24) & 0xff); o.write((v >>> 16) & 0xff); o.write((v >>> 8) & 0xff); o.write(v & 0xff);
    }
    private static int readInt(byte[] b, int o) {
        return ((b[o] & 0xff) << 24) | ((b[o + 1] & 0xff) << 16) | ((b[o + 2] & 0xff) << 8) | (b[o + 3] & 0xff);
    }
}
