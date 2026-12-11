import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;

/** Делает logo.ico (256×256, PNG внутри ICO) из logo.png. */
public class MakeIco {
    public static void main(String[] a) throws Exception {
        BufferedImage src = ImageIO.read(new File(a[0]));
        int S = 256;
        BufferedImage img = new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.drawImage(src, 0, 0, S, S, null);
        g.dispose();

        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(img, "png", png);
        byte[] p = png.toByteArray();

        try (DataOutputStream o = new DataOutputStream(new FileOutputStream(a[1]))) {
            // ICONDIR
            o.writeShort(0);            // reserved
            o.writeShort(Short.reverseBytes((short)1)); // type=1 (icon), little-endian
            o.writeShort(Short.reverseBytes((short)1)); // count=1
            // ICONDIRENTRY
            o.writeByte(0);             // width 256 -> 0
            o.writeByte(0);             // height 256 -> 0
            o.writeByte(0);             // colors
            o.writeByte(0);             // reserved
            o.writeShort(Short.reverseBytes((short)1));   // planes
            o.writeShort(Short.reverseBytes((short)32));  // bpp
            o.writeInt(Integer.reverseBytes(p.length));   // bytes in resource
            o.writeInt(Integer.reverseBytes(22));         // offset (6 + 16)
            o.write(p);
        }
        System.out.println("ico written: " + a[1] + " (" + p.length + " bytes png)");
    }
}
