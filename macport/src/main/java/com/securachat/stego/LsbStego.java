package com.securachat.stego;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Random;

/**
 * Стеганография методом LSB с рандомизированным размещением бит.
 *
 * Раскладка в контейнере:
 *   • последовательный заголовок (первые биты растра): [магия 'S''G'][seed 8 байт][длина 4 байта]
 *   • полезная нагрузка — рассеяна по остальным младшим битам по перестановке,
 *     порождённой ГПСЧ с зерном seed (своё для каждого сообщения → контейнеры не повторяются).
 *
 * Извлечение не требует криптоключа (seed лежит в заголовке открыто) — конфиденциальность
 * обеспечивается тем, что сама нагрузка уже зашифрована. Открытый seed лишь перемешивает
 * позиции, поэтому два письма с одинаковым исходным изображением меняют разные пиксели.
 */
public final class LsbStego {

    private static final int HEADER_BYTES = 2 + 8 + 4;      // магия + seed + длина
    private static final int HEADER_BITS  = HEADER_BYTES * 8;
    private static final byte MAGIC0 = 'S', MAGIC1 = 'G';

    private LsbStego() {}

    /** Максимум байт полезной нагрузки для изображения. */
    public static int capacityBytes(int width, int height) {
        return (width * height * 3 - HEADER_BITS) / 8;
    }

    /* ============================ Встраивание ============================ */

    public static BufferedImage embed(BufferedImage cover, byte[] payload) {
        int w = cover.getWidth(), h = cover.getHeight();
        int cap = capacityBytes(w, h);
        if (payload.length > cap)
            throw new IllegalArgumentException("Сообщение не помещается: нужно " + payload.length
                    + " Б, вмещает " + cap + " Б");

        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        int[] px = cover.getRGB(0, 0, w, h, null, 0, w);

        // seed для перемешивания
        long seed = new java.security.SecureRandom().nextLong();

        // заголовок: магия | seed | длина
        byte[] header = new byte[HEADER_BYTES];
        header[0] = MAGIC0; header[1] = MAGIC1;
        putLong(header, 2, seed);
        putInt(header, 10, payload.length);

        // 1) заголовок — последовательно в первые HEADER_BITS слотов
        for (int i = 0; i < HEADER_BITS; i++)
            px[i / 3] = setBit(px[i / 3], i % 3, bitOf(header, i));

        // 2) нагрузка — по перестановке остальных слотов
        int totalSlots = w * h * 3;
        int need = payload.length * 8;
        int[] order = permutation(totalSlots - HEADER_BITS, need, seed);
        for (int b = 0; b < need; b++) {
            int slot = HEADER_BITS + order[b];
            px[slot / 3] = setBit(px[slot / 3], slot % 3, bitOf(payload, b));
        }

        out.setRGB(0, 0, w, h, px, 0, w);
        return out;
    }

    /* ============================ Извлечение ============================ */

    /** @return полезная нагрузка либо null, если контейнер не наш (нет магии). */
    public static byte[] extract(BufferedImage stego) {
        int w = stego.getWidth(), h = stego.getHeight();
        int[] px = stego.getRGB(0, 0, w, h, null, 0, w);

        byte[] header = new byte[HEADER_BYTES];
        for (int i = 0; i < HEADER_BITS; i++)
            setBitByte(header, i, getBit(px[i / 3], i % 3));

        if (header[0] != MAGIC0 || header[1] != MAGIC1) return null;
        long seed = getLong(header, 2);
        int len = getInt(header, 10);
        int totalSlots = w * h * 3;
        if (len < 0 || len > capacityBytes(w, h)) return null;

        int need = len * 8;
        int[] order = permutation(totalSlots - HEADER_BITS, need, seed);
        byte[] payload = new byte[len];
        for (int b = 0; b < need; b++) {
            int slot = HEADER_BITS + order[b];
            setBitByte(payload, b, getBit(px[slot / 3], slot % 3));
        }
        return payload;
    }

    /* ===================== Генерация контейнера ===================== */

    private static final int[][] PALETTE = {
            {0x0a3346, 0x4bb6bd}, {0x0c3a2c, 0x8bbd68}, {0x232a4a, 0xe8b98a},
            {0x0a0e1c, 0x3c4a7a}, {0x5f2a1e, 0xe0b23a}, {0x123a3a, 0x6bbf9a},
            {0x7ba8c9, 0xfbfdff}, {0xe6c25a, 0x7a4030}
    };

    /** Процедурный «снимок»: вертикальный градиент + световое пятно + лёгкий шум. */
    public static BufferedImage generateCover(int width, int height) {
        Random r = new Random();
        int[] pair = PALETTE[r.nextInt(PALETTE.length)];
        int top = pair[0], bot = pair[1];
        double lx = 0.55 + r.nextDouble() * 0.35, ly = 0.15 + r.nextDouble() * 0.25;
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        int[] px = new int[width * height];
        for (int y = 0; y < height; y++) {
            double t = (double) y / (height - 1);
            int cr = lerp((top >> 16) & 255, (bot >> 16) & 255, t);
            int cg = lerp((top >> 8) & 255, (bot >> 8) & 255, t);
            int cb = lerp(top & 255, bot & 255, t);
            for (int x = 0; x < width; x++) {
                double dx = (double) x / width - lx, dy = (double) y / height - ly;
                double d = Math.sqrt(dx * dx + dy * dy);
                double glow = Math.max(0, 1 - d * 1.6) * 40;
                int n = r.nextInt(5) - 2;   // шум ±2
                int rr = clamp(cr + (int) glow + n);
                int gg = clamp(cg + (int) glow + n);
                int bb = clamp(cb + (int) glow + n);
                px[y * width + x] = (rr << 16) | (gg << 8) | bb;
            }
        }
        img.setRGB(0, 0, width, height, px, 0, width);
        return img;
    }

    /* ============================ Метрики ============================ */

    public static final class Metrics {
        public final double psnr, mse, ssim;
        public final long changedBits;
        public Metrics(double psnr, double mse, double ssim, long changedBits) {
            this.psnr = psnr; this.mse = mse; this.ssim = ssim; this.changedBits = changedBits;
        }
    }

    public static Metrics metrics(BufferedImage a, BufferedImage b) {
        int w = a.getWidth(), h = a.getHeight();
        int[] pa = a.getRGB(0, 0, w, h, null, 0, w);
        int[] pb = b.getRGB(0, 0, w, h, null, 0, w);
        double se = 0; long changed = 0;
        double sumA = 0, sumB = 0;
        int n = w * h;
        double[] la = new double[n], lb = new double[n];
        for (int i = 0; i < n; i++) {
            int ra = (pa[i] >> 16) & 255, ga = (pa[i] >> 8) & 255, ba = pa[i] & 255;
            int rb = (pb[i] >> 16) & 255, gb = (pb[i] >> 8) & 255, bb = pb[i] & 255;
            se += sq(ra - rb) + sq(ga - gb) + sq(ba - bb);
            if (ra != rb) changed++; if (ga != gb) changed++; if (ba != bb) changed++;
            la[i] = 0.299 * ra + 0.587 * ga + 0.114 * ba;
            lb[i] = 0.299 * rb + 0.587 * gb + 0.114 * bb;
            sumA += la[i]; sumB += lb[i];
        }
        double mse = se / (n * 3.0);
        double psnr = mse == 0 ? 99.0 : 10 * Math.log10(255.0 * 255.0 / mse);
        // упрощённый глобальный SSIM по яркости
        double muA = sumA / n, muB = sumB / n, vA = 0, vB = 0, cov = 0;
        for (int i = 0; i < n; i++) { vA += sq(la[i] - muA); vB += sq(lb[i] - muB); cov += (la[i] - muA) * (lb[i] - muB); }
        vA /= n; vB /= n; cov /= n;
        double c1 = sq(0.01 * 255), c2 = sq(0.03 * 255);
        double ssim = ((2 * muA * muB + c1) * (2 * cov + c2)) / ((muA * muA + muB * muB + c1) * (vA + vB + c2));
        return new Metrics(psnr, mse, ssim, changed);
    }

    /* ============================ PNG I/O ============================ */

    public static byte[] toPng(BufferedImage img) {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ImageIO.write(img, "png", bos);
            return bos.toByteArray();
        } catch (IOException e) { throw new RuntimeException("Не удалось закодировать PNG", e); }
    }

    public static BufferedImage fromPng(byte[] data) {
        try { return ImageIO.read(new ByteArrayInputStream(data)); }
        catch (IOException e) { throw new RuntimeException("Не удалось прочитать PNG", e); }
    }

    /* ============================ низкий уровень ============================ */

    /** Частичная перестановка Фишера–Йетса: первые needCount позиций из [0..size). */
    private static int[] permutation(int size, int needCount, long seed) {
        int[] a = new int[size];
        for (int i = 0; i < size; i++) a[i] = i;
        Random r = new Random(seed);
        int m = Math.min(needCount, size);
        for (int i = 0; i < m; i++) {
            int j = i + r.nextInt(size - i);
            int t = a[i]; a[i] = a[j]; a[j] = t;
        }
        return a;   // используем первые needCount элементов
    }

    private static int setBit(int rgb, int channel, int bit) {
        int shift = (channel == 0) ? 16 : (channel == 1) ? 8 : 0;
        int mask = 1 << shift;
        return bit == 1 ? (rgb | mask) : (rgb & ~mask);
    }
    private static int getBit(int rgb, int channel) {
        int shift = (channel == 0) ? 16 : (channel == 1) ? 8 : 0;
        return (rgb >> shift) & 1;
    }
    private static int bitOf(byte[] data, int bitIndex) {
        return (data[bitIndex >> 3] >> (7 - (bitIndex & 7))) & 1;
    }
    private static void setBitByte(byte[] data, int bitIndex, int bit) {
        int bytePos = bitIndex >> 3, off = 7 - (bitIndex & 7);
        if (bit == 1) data[bytePos] |= (1 << off); else data[bytePos] &= ~(1 << off);
    }

    private static void putLong(byte[] b, int o, long v) { for (int i = 0; i < 8; i++) b[o + i] = (byte) (v >>> (56 - 8 * i)); }
    private static long getLong(byte[] b, int o) { long v = 0; for (int i = 0; i < 8; i++) v = (v << 8) | (b[o + i] & 0xff); return v; }
    private static void putInt(byte[] b, int o, int v) { for (int i = 0; i < 4; i++) b[o + i] = (byte) (v >>> (24 - 8 * i)); }
    private static int getInt(byte[] b, int o) { int v = 0; for (int i = 0; i < 4; i++) v = (v << 8) | (b[o + i] & 0xff); return v; }

    private static int lerp(int a, int b, double t) { return (int) Math.round(a + (b - a) * t); }
    private static int clamp(int v) { return v < 0 ? 0 : v > 255 ? 255 : v; }
    private static double sq(double x) { return x * x; }
}
