package com.securachat.crypto;

import org.bouncycastle.crypto.agreement.X25519Agreement;
import org.bouncycastle.crypto.digests.GOST3411_2012_256Digest;
import org.bouncycastle.crypto.engines.GOST3412_2015Engine;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.generators.HKDFBytesGenerator;
import org.bouncycastle.crypto.macs.HMac;
import org.bouncycastle.crypto.modes.KCTRBlockCipher;
import org.bouncycastle.crypto.params.Argon2Parameters;
import org.bouncycastle.crypto.params.HKDFParameters;
import org.bouncycastle.crypto.params.KeyParameter;
import org.bouncycastle.crypto.params.ParametersWithIV;
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters;
import org.bouncycastle.crypto.params.X25519PublicKeyParameters;

import java.security.SecureRandom;
import java.util.Arrays;

/**
 * Криптографическое ядро SecuraChat — полностью на отечественных стандартах,
 * кроме согласования ключей (X25519, выбран за компактность и скорость).
 *
 *  • Шифр тела        — «Кузнечик» (ГОСТ Р 34.12-2018), режим CTR (ГОСТ Р 34.13-2015)
 *  • Имитовставка/MAC — HMAC на «Стрибог-256» (ГОСТ Р 34.11-2012), схема Encrypt-then-MAC
 *  • Согласование     — X25519 (ECDH, RFC 7748)
 *  • Вывод ключей     — HKDF на HMAC-Стрибог (RFC 5869)
 *  • Хранение ключей  — Argon2id (пароль → мастер-ключ)
 *  • Отпечаток        — Стрибог-256
 */
public final class GostCrypto {

    public static final int KEY_LEN = 32;   // ключ Кузнечика — 256 бит
    public static final int IV_LEN  = 16;   // счётчик CTR — размер блока Кузнечика
    public static final int MAC_LEN = 32;   // Стрибог-256

    private static final SecureRandom RNG = new SecureRandom();

    private GostCrypto() {}

    /* ======================= X25519: пара ключей и общий секрет ======================= */

    public static final class KeyPair {
        public final byte[] priv;   // 32 байта
        public final byte[] pub;    // 32 байта
        public KeyPair(byte[] priv, byte[] pub) { this.priv = priv; this.pub = pub; }
    }

    /** Сгенерировать долговременную пару ключей пользователя. */
    public static KeyPair generateKeyPair() {
        X25519PrivateKeyParameters sk = new X25519PrivateKeyParameters(RNG);
        X25519PublicKeyParameters  pk = sk.generatePublicKey();
        return new KeyPair(sk.getEncoded(), pk.getEncoded());
    }

    /** Общий секрет по X25519: agree(myPriv, theirPub) == agree(theirPriv, myPub). */
    public static byte[] agree(byte[] myPriv, byte[] theirPub) {
        X25519PrivateKeyParameters sk = new X25519PrivateKeyParameters(myPriv, 0);
        X25519PublicKeyParameters  pk = new X25519PublicKeyParameters(theirPub, 0);
        X25519Agreement agreement = new X25519Agreement();
        agreement.init(sk);
        byte[] secret = new byte[agreement.getAgreementSize()];
        agreement.calculateAgreement(pk, secret, 0);
        return secret;
    }

    /* ============================ HKDF на HMAC-Стрибог ============================ */

    /** Вывести сеансовый ключ (32 байта) из общего секрета X25519. */
    public static byte[] deriveSessionKey(byte[] sharedSecret) {
        return hkdf(sharedSecret, null, "SecuraChat-session-v1".getBytes(), KEY_LEN);
    }

    private static byte[] hkdf(byte[] ikm, byte[] salt, byte[] info, int len) {
        HKDFBytesGenerator hkdf = new HKDFBytesGenerator(new GOST3411_2012_256Digest());
        hkdf.init(new HKDFParameters(ikm, salt, info));
        byte[] out = new byte[len];
        hkdf.generateBytes(out, 0, len);
        return out;
    }

    /* ===================== AEAD: Кузнечик-CTR + HMAC-Стрибог ===================== */

    /**
     * Зашифровать: из сеансового ключа выводятся два подключа (шифрование и MAC),
     * затем Encrypt-then-MAC. Формат blob: [IV 16][MAC 32][шифртекст ...].
     *
     * @param aad дополнительные аутентифицируемые данные (в MAC, но не шифруются) — может быть null
     */
    public static byte[] seal(byte[] sessionKey, byte[] plaintext, byte[] aad) {
        byte[] encKey = hkdf(sessionKey, null, "enc".getBytes(), KEY_LEN);
        byte[] macKey = hkdf(sessionKey, null, "mac".getBytes(), KEY_LEN);

        byte[] iv = new byte[IV_LEN];
        RNG.nextBytes(iv);

        byte[] ct = gostCtr(true, encKey, iv, plaintext);
        byte[] mac = hmacStreebog(macKey, aad, iv, ct);

        byte[] out = new byte[IV_LEN + MAC_LEN + ct.length];
        System.arraycopy(iv, 0, out, 0, IV_LEN);
        System.arraycopy(mac, 0, out, IV_LEN, MAC_LEN);
        System.arraycopy(ct, 0, out, IV_LEN + MAC_LEN, ct.length);
        return out;
    }

    /** Расшифровать blob формата seal(); бросает CryptoException при неверной имитовставке. */
    public static byte[] open(byte[] sessionKey, byte[] blob, byte[] aad) {
        if (blob.length < IV_LEN + MAC_LEN) throw new CryptoException("Слишком короткий блок данных");
        byte[] encKey = hkdf(sessionKey, null, "enc".getBytes(), KEY_LEN);
        byte[] macKey = hkdf(sessionKey, null, "mac".getBytes(), KEY_LEN);

        byte[] iv = Arrays.copyOfRange(blob, 0, IV_LEN);
        byte[] mac = Arrays.copyOfRange(blob, IV_LEN, IV_LEN + MAC_LEN);
        byte[] ct = Arrays.copyOfRange(blob, IV_LEN + MAC_LEN, blob.length);

        byte[] expected = hmacStreebog(macKey, aad, iv, ct);
        if (!constantTimeEquals(mac, expected)) throw new CryptoException("Имитовставка не совпала — данные повреждены или ключ неверный");

        return gostCtr(false, encKey, iv, ct);
    }

    private static byte[] gostCtr(boolean encrypt, byte[] key, byte[] iv, byte[] in) {
        KCTRBlockCipher cipher = new KCTRBlockCipher(new GOST3412_2015Engine());
        cipher.init(encrypt, new ParametersWithIV(new KeyParameter(key), iv));
        byte[] out = new byte[in.length];
        cipher.processBytes(in, 0, in.length, out, 0);   // потоковый режим CTR — doFinal не требуется
        return out;
    }

    private static byte[] hmacStreebog(byte[] key, byte[] aad, byte[] iv, byte[] ct) {
        HMac hmac = new HMac(new GOST3411_2012_256Digest());
        hmac.init(new KeyParameter(key));
        if (aad != null) hmac.update(aad, 0, aad.length);
        hmac.update(iv, 0, iv.length);
        hmac.update(ct, 0, ct.length);
        byte[] out = new byte[hmac.getMacSize()];
        hmac.doFinal(out, 0);
        return out;
    }

    /* ============================ Argon2id (хранилище) ============================ */

    /** Вывести мастер-ключ из пароля для локального шифрования хранилища ключей. */
    public static byte[] deriveKeyFromPassword(char[] password, byte[] salt) {
        Argon2BytesGenerator gen = new Argon2BytesGenerator();
        gen.init(new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withIterations(3)
                .withMemoryAsKB(65536)
                .withParallelism(2)
                .withSalt(salt)
                .build());
        byte[] out = new byte[KEY_LEN];
        gen.generateBytes(password, out);
        return out;
    }

    /* ================================ Отпечаток ================================ */

    /** Отпечаток открытого ключа (Стрибог-256), сгруппированный по 4 hex-символа. */
    public static String fingerprint(byte[] publicKey) {
        GOST3411_2012_256Digest d = new GOST3411_2012_256Digest();
        d.update(publicKey, 0, publicKey.length);
        byte[] h = new byte[d.getDigestSize()];
        d.doFinal(h, 0);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < h.length; i++) {
            sb.append(String.format("%02X", h[i]));
            if (i % 2 == 1 && i != h.length - 1) sb.append(' ');
        }
        return sb.toString();
    }

    /* ================================= утилиты ================================= */

    public static byte[] randomBytes(int n) { byte[] b = new byte[n]; RNG.nextBytes(b); return b; }

    private static boolean constantTimeEquals(byte[] a, byte[] b) {
        if (a.length != b.length) return false;
        int r = 0;
        for (int i = 0; i < a.length; i++) r |= a[i] ^ b[i];
        return r == 0;
    }
}
