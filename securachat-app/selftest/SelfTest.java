import com.securachat.crypto.GostCrypto;
import com.securachat.core.Envelope;
import com.securachat.stego.LsbStego;
import java.awt.image.BufferedImage;

public class SelfTest {
    public static void main(String[] a) throws Exception {
        System.out.println("== SecuraChat self-test ==");

        // 1) X25519 + общий секрет
        GostCrypto.KeyPair A = GostCrypto.generateKeyPair();
        GostCrypto.KeyPair B = GostCrypto.generateKeyPair();
        byte[] sA = GostCrypto.deriveSessionKey(GostCrypto.agree(A.priv, B.pub));
        byte[] sB = GostCrypto.deriveSessionKey(GostCrypto.agree(B.priv, A.pub));
        check("X25519 shared key match", java.util.Arrays.equals(sA, sB));

        // 2) seal/open (Кузнечик + Стрибог)
        String msg = "Привет! Секретное сообщение с кириллицей — 2000 символов лимит. ✓";
        byte[] blob = GostCrypto.seal(sA, msg.getBytes("UTF-8"), "aad".getBytes());
        byte[] dec = GostCrypto.open(sB, blob, "aad".getBytes());
        check("Кузнечик+Стрибог round-trip", msg.equals(new String(dec, "UTF-8")));

        // 3) tamper → MAC fail
        blob[blob.length-1] ^= 1;
        boolean caught=false; try { GostCrypto.open(sB, blob, "aad".getBytes()); } catch(Exception e){caught=true;}
        check("MAC detects tampering", caught);

        // 4) Envelope + стеганография круг
        byte[] payload = Envelope.encode(A.pub, sA, msg);
        BufferedImage cover = LsbStego.generateCover(1280, 720);
        BufferedImage stego = LsbStego.embed(cover, payload);
        byte[] png = LsbStego.toPng(stego);
        BufferedImage back = LsbStego.fromPng(png);
        byte[] extracted = LsbStego.extract(back);
        check("LSB extract non-null", extracted != null);
        Envelope.Parsed p = Envelope.decode(extracted, B.priv);
        check("Envelope decode by recipient", p != null && msg.equals(p.text));
        check("Sender pubkey learned", p != null && java.util.Arrays.equals(p.senderPub, A.pub));

        // 5) метрики
        LsbStego.Metrics m = LsbStego.metrics(cover, stego);
        System.out.printf("   PSNR=%.1f dB  SSIM=%.5f  MSE=%.3f  changedBits=%d  capacity=%dB payload=%dB%n",
                m.psnr, m.ssim, m.mse, m.changedBits, LsbStego.capacityBytes(1280,720), payload.length);
        check("PSNR > 50 dB", m.psnr > 50);

        // 6) отпечаток
        System.out.println("   fingerprint A: " + GostCrypto.fingerprint(A.pub));
        System.out.println("== ALL OK ==");
    }
    static void check(String name, boolean ok) {
        System.out.println((ok ? "[OK]  " : "[FAIL]") + " " + name);
        if (!ok) { System.out.println("SELFTEST FAILED"); System.exit(1); }
    }
}
