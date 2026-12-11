import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Random;

/**
 * Процедурный генератор контейнеров: ~16 непохожих категорий (пейзажи, космос,
 * боке, синтвейв, силуэты птиц/леса/машины, абстракции, волны…). Без ресурсов и
 * авторских прав — каждый кадр уникален по seed. Категория выбирается случайно.
 *
 * Запуск превью:  java -cp tooling CoverArt
 */
public class CoverArt {

    static final String[] CAT_NAMES = {
        "Закат/холмы","Море","Ночь/звёзды","Горы/туман","Пустыня","Поля",
        "Сияние","Космос","Боке","Градиент","Лоу-поли","Синтвейв",
        "Птицы","Лес","Волны","Флюид"
    };
    static final int CATS = CAT_NAMES.length;

    int w, h, cat; long seed; Random rnd; int[] px;

    public static void main(String[] a) throws Exception {
        File dir = new File("covers-preview"); dir.mkdirs();
        int cols = 4, rows = 4, tw = 320, th = 180, gap = 8;
        BufferedImage sheet = new BufferedImage(cols*tw+(cols+1)*gap, rows*th+(rows+1)*gap, BufferedImage.TYPE_INT_RGB);
        Graphics2D sg = sheet.createGraphics();
        sg.setColor(new Color(0x0c0e11)); sg.fillRect(0,0,sheet.getWidth(),sheet.getHeight());
        sg.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        long base = System.currentTimeMillis();
        for (int i = 0; i < CATS; i++) {
            BufferedImage img = generateCat(tw, th, base + i*131L, i);
            int r = i/cols, c = i%cols, x = gap+c*(tw+gap), y = gap+r*(th+gap);
            sg.drawImage(img, x, y, null);
            sg.setColor(new Color(0,0,0,140)); sg.fillRect(x, y+th-20, tw, 20);
            sg.setColor(Color.WHITE); sg.setFont(new Font("Segoe UI", Font.BOLD, 12));
            sg.drawString(CAT_NAMES[i], x+8, y+th-6);
        }
        sg.dispose();
        ImageIO.write(sheet, "png", new File(dir, "montage.png"));
        for (int i = 0; i < 4; i++)
            ImageIO.write(generate(1280,720, base+900+i*17L), "png", new File(dir, "sample"+(i+1)+".png"));
        System.out.println("OK -> covers-preview/ (" + CATS + " категорий)");
    }

    public static BufferedImage generate(int w, int h, long seed) {
        return generateCat(w, h, seed, new Random(seed).nextInt(CATS));
    }

    public static BufferedImage generateCat(int w, int h, long seed, int cat) {
        CoverArt c = new CoverArt();
        c.w = w; c.h = h; c.cat = cat; c.seed = seed; c.rnd = new Random(seed); c.px = new int[w*h];
        c.draw();
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        img.setRGB(0, 0, w, h, c.px, 0, w);
        return img;
    }

    void draw() {
        switch (cat) {
            case 0 -> hills();
            case 1 -> sea();
            case 2 -> night();
            case 3 -> mountains();
            case 4 -> desert();
            case 5 -> fields();
            case 6 -> aurora();
            case 7 -> space();
            case 8 -> bokeh();
            case 9 -> gradientMesh();
            case 10 -> lowpoly();
            case 11 -> synthwave();
            case 12 -> birds();
            case 13 -> forest();
            case 14 -> waves();
            default -> fluid();
        }
        grain(3);
    }

    /* ============================ категории ============================ */

    void hills() {
        int top=pick(0x1a1740,0x2a1a48,0x33244a), bot=pick(0x7a3b6b,0xc0663f,0xe0894a), sun=0xffd79a, gr=0x241a2e;
        skyGrad(top,bot); sun((0.2+d()*0.6)*w,(0.2+d()*0.25)*h,0.09*h,sun,true); clouds(0.5);
        layers(gr,3+rnd.nextInt(2),0.55,0.06);
    }
    void sea() {
        skyGrad(pick(0x0a3b5c,0x123f66,0x0e4a6e), pick(0x2f9ab0,0x57c4c9,0x7fd0d0));
        double sx=(0.3+d()*0.4)*w, sy=0.28*h; sun(sx,sy,0.07*h,0xfff2c4,true);
        int hor=(int)(0.5*h);
        for (int y=hor;y<h;y++){ double t=(double)(y-hor)/(h-hor);
            int col=blend(0x1f88a6,0x08304a,t);
            for(int x=0;x<w;x++){ double sh=fbm(x*0.05,y*0.2,seed,3)*18*(1-t);
                double refl=Math.abs(x-sx)<0.06*w? Math.max(0,1-t)*80:0;
                set(x,y,add(col,(int)(sh+refl))); } }
    }
    void night() {
        skyGrad(0x05070f,0x131d33);
        int stars=w*h/700; for(int s=0;s<stars;s++){int x=rnd.nextInt(w),y=rnd.nextInt((int)(h*0.8));int b=170+rnd.nextInt(85);set(x,y,rgb(b,b,clamp(b+8)));}
        sun((0.25+d()*0.5)*w,(0.2+d()*0.2)*h,0.05*h,0xdfe8ff,true);
        layers(0x02040a,2,0.7,0.05);
    }
    void mountains() {
        skyGrad(0x5a708a,0xb8c8d6);
        for(int L=3;L>=0;L--){ double baseY=h*(0.35+0.13*L); double amp=h*(0.12+0.04*L);
            double sh=0.45+0.55*((3.0-L)/3); int col=blend(0x2f3a47,0xcfe0ee,(3.0-L)/3);
            double off=d()*1000;
            for(int x=0;x<w;x++){ double n=fbm((x+off)*0.005,L,seed+L,5); int hor=(int)(baseY-amp+n*amp*2);
                for(int y=Math.max(0,hor);y<h;y++) set(x,y,col);} }
        // туманные полосы
        for(int y=0;y<h;y++){double f=fbm(y*0.03,10,seed,2); if(f>0.5) for(int x=0;x<w;x++) set(x,y,add(get(x,y),(int)((f-0.5)*60)));}
    }
    void desert() {
        skyGrad(pick(0xf1c15a,0xf0b24a,0xe9c877), pick(0xe08b3c,0xd9772f,0xc76a2a));
        sun((0.5+ (d()-0.5)*0.5)*w,0.3*h,0.08*h,0xfff4d0,true);
        for(int L=3;L>=0;L--){ double baseY=h*(0.55+0.11*L); double amp=h*0.06;
            int col=blend(0x6e3b26,0xcaa06a,(3.0-L)/3); double off=d()*1000;
            for(int x=0;x<w;x++){ double n=fbm((x+off)*0.002,L,seed+L,2); int hor=(int)(baseY-amp+n*amp*2);
                for(int y=Math.max(0,hor);y<h;y++) set(x,y,col);} }
    }
    void fields() {
        skyGrad(0x8fbf5a,0xdfe89a); sun((0.2+d()*0.6)*w,0.22*h,0.07*h,0xfff6c0,true);
        double baseY=0.5*h;
        for(int x=0;x<w;x++){double n=fbm(x*0.004,0,seed,3); int hor=(int)(baseY+n*0.1*h);
            for(int y=hor;y<h;y++){double t=(double)(y-hor)/(h-hor); set(x,y,blend(0x4f7a2a,0x2f4a1a,t));}}
    }
    void aurora() {
        skyGrad(0x040814,0x0a1830);
        int stars=w*h/1100; for(int s=0;s<stars;s++){int x=rnd.nextInt(w),y=rnd.nextInt(h/2);int b=150+rnd.nextInt(90);set(x,y,rgb(b,b,b));}
        int[] cols={0x35d6a0,0x3aa0e0,0x9b5cf0};
        for(int band=0;band<3;band++){int col=cols[band%3]; double ph=d()*6.28, fr=0.008+d()*0.006;
            for(int x=0;x<w;x++){double cy=h*(0.3+0.12*band)+Math.sin(x*fr+ph)*0.08*h+fbm(x*0.01,band,seed,3)*0.1*h;
                for(int y=0;y<h;y++){double dist=Math.abs(y-cy); double k=Math.max(0,1-dist/(0.12*h)); if(k>0) set(x,y,add2(get(x,y),col,k*0.6));}}}
    }
    void space() {
        for(int i=0;i<px.length;i++) px[i]=0x03030a;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){double n=fbm(x*0.006,y*0.006,seed,5);
            if(n>0.5){int col=(n>0.75)?0xc060d0:(n>0.62)?0x6060d0:0x304090; set(x,y,add2(get(x,y),col,(n-0.5)*1.6));}}
        int stars=w*h/500; for(int s=0;s<stars;s++){int x=rnd.nextInt(w),y=rnd.nextInt(h);int b=150+rnd.nextInt(105);set(x,y,rgb(b,b,clamp(b+15)));}
    }
    void bokeh() {
        skyGrad(pick(0x101830,0x1a1030,0x102028), pick(0x28203a,0x201828,0x183038));
        int[] tint={0xffd27a,0xff8fae,0x7ad0ff,0xa0ffcf};
        int n=18+rnd.nextInt(14);
        for(int i=0;i<n;i++){double cx=d()*w,cy=d()*h,r=0.05*h+d()*0.14*h; int col=tint[rnd.nextInt(tint.length)];
            for(int y=(int)(cy-r);y<cy+r;y++)for(int x=(int)(cx-r);x<cx+r;x++){ if(x<0||y<0||x>=w||y>=h)continue;
                double dd=Math.hypot(x-cx,y-cy)/r; if(dd<1) set(x,y,add2(get(x,y),col,(1-dd)*0.35));}}
    }
    void gradientMesh() {
        int[][] pts=new int[4][3]; int[] cc={0x6a5cff,0xff6aa0,0x40d0c0,0xffc860,0x8a5cff,0x50a0ff};
        for(int i=0;i<4;i++){pts[i][0]=rnd.nextInt(w);pts[i][1]=rnd.nextInt(h);pts[i][2]=cc[rnd.nextInt(cc.length)];}
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){double wr=0,wg=0,wb=0,ws=0;
            for(int[] p:pts){double dd=1.0/(1+Math.pow(Math.hypot(x-p[0],y-p[1]),1.6)); wr+=ch(p[2],16)*dd;wg+=ch(p[2],8)*dd;wb+=ch(p[2],0)*dd;ws+=dd;}
            set(x,y,rgb((int)(wr/ws),(int)(wg/ws),(int)(wb/ws)));}
    }
    void lowpoly() {
        int top=pick(0x243a6a,0x3a2a6a,0x0a4a5a), bot=pick(0xe06a8a,0xf0a050,0x40c0a0);
        int cell=Math.max(16,w/14);
        for(int gy=0;gy<h;gy+=cell)for(int gx=0;gx<w;gx+=cell){
            double t=(double)gy/h; int bcol=blend(top,bot,t);
            for(int side=0;side<2;side++){int sh=(int)((fbm(gx*0.05,gy*0.05+side,seed,2)-0.5)*40);
                int col=add(bcol,sh);
                for(int y=gy;y<Math.min(h,gy+cell);y++)for(int x=gx;x<Math.min(w,gx+cell);x++){
                    boolean upper=(x-gx)+(y-gy)<cell; if((upper&&side==0)||(!upper&&side==1)) set(x,y,col);}}}
    }
    void synthwave() {
        // небо
        for(int y=0;y<(int)(0.6*h);y++){double t=(double)y/(0.6*h); for(int x=0;x<w;x++) set(x,y,blend(0x2a0a4a,0xff5a8a,t));}
        // солнце с прорезями
        double sx=w/2.0, sy=0.4*h, sr=0.22*h;
        for(int y=(int)(sy-sr);y<sy+sr;y++)for(int x=(int)(sx-sr);x<sx+sr;x++){ if(x<0||y<0||x>=w||y>=h)continue;
            if(Math.hypot(x-sx,y-sy)<sr){ double t=(y-(sy-sr))/(2*sr); int col=blend(0xffe060,0xff4a7a,t);
                if(y>sy && ((int)((y-sy)/6))%2==0) continue; set(x,y,col);}}
        // земля + перспективная сетка
        int hor=(int)(0.6*h);
        for(int y=hor;y<h;y++)for(int x=0;x<w;x++) set(x,y,blend(0x1a0a30,0x3a1050,(double)(y-hor)/(h-hor)));
        int grid=0xff70e0;
        for(int y=hor;y<h;y++){ int step=(int)(6+ (y-hor)*(y-hor)*0.02); if(((y-hor))% Math.max(4,step/3)==0) for(int x=0;x<w;x++) set(x,y,grid);}
        for(int k=-10;k<=10;k++){ double vx=w/2.0; for(int y=hor;y<h;y++){double t=(double)(y-hor)/(h-hor); int x=(int)(vx+k*(0.06*w)*t*t/ (0.3)); if(x>=0&&x<w) set(x,y,grid);}}
        car((int)(0.5*w),(int)(0.8*h),(int)(0.16*w));
    }
    void birds() {
        skyGrad(pick(0x2a1a48,0x123f66,0xf0b24a), pick(0xe0894a,0x57c4c9,0xd9772f));
        sun((0.7)*w,0.25*h,0.08*h,0xfff0c0,true);
        int n=6+rnd.nextInt(8);
        for(int i=0;i<n;i++){int bx=rnd.nextInt(w),by=(int)(rnd.nextInt((int)(h*0.5))+0.05*h),s=6+rnd.nextInt(10);
            bird(bx,by,s);}
    }
    void forest() {
        skyGrad(pick(0xf0c070,0xffd9a0,0xbfe0f0), pick(0xf8e8c0,0xffe8c0,0xdff0f8));
        sun((0.5)*w,0.3*h,0.06*h,0xfffbe0,true);
        int hor=(int)(0.8*h);
        for(int y=hor;y<h;y++)for(int x=0;x<w;x++) set(x,y,0x1a2410);
        int trees=w/22;
        for(int i=0;i<=trees;i++){int tx=(int)(i*22.0+ (d()-0.5)*10); int tw2=4+rnd.nextInt(4);
            for(int y=0;y<hor;y++)for(int x=tx-tw2;x<=tx+tw2;x++){ if(x<0||x>=w)continue; set(x,y,0x101a0c);}}
    }
    void waves() {
        skyGrad(0x073a5a,0x0e6a86);
        for(int band=0;band<7;band++){double cy=h*(0.35+0.09*band); int col=blend(0x0e6a86,0x9fe8ef,(double)band/7);
            double fr=0.01+d()*0.01, ph=d()*6.28, amp=0.03*h+d()*0.02*h;
            for(int x=0;x<w;x++){int yy=(int)(cy+Math.sin(x*fr+ph)*amp);
                for(int y=yy;y<h;y++) set(x,y,col);
                if(yy>=0&&yy<h) set(x,yy,0xdffafe);}}
    }
    void fluid() {
        int a=pick(0x101028,0x201028,0x102028), b=pick(0xff6aa0,0x6a5cff,0x40d0c0), cc=pick(0xffc860,0x50a0ff,0xa0ffcf);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){double n=fbm(x*0.004,y*0.004,seed,6)*3; double f=n-Math.floor(n);
            int col= f<0.5? blend(a,b,f*2): blend(b,cc,(f-0.5)*2); set(x,y,col);}
    }

    /* ============================ примитивы ============================ */

    void car(int cx, int cy, int cw) {
        int ch=cw/3, col=0x0a0a12;
        for(int y=cy-ch;y<cy;y++)for(int x=cx-cw/2;x<cx+cw/2;x++) if(in(x,y)) set(x,y,col);
        for(int y=cy-ch-ch/2;y<cy-ch;y++)for(int x=cx-cw/4;x<cx+cw/4;x++) if(in(x,y)) set(x,y,col);
        disk(cx-cw/3,cy,cw/8,0x050508); disk(cx+cw/3,cy,cw/8,0x050508);
    }
    void bird(int cx,int cy,int s){ int col=0x101018;
        for(int i=-s;i<=0;i++){int x1=cx+i,y1=cy-(int)(Math.abs(i)*0.5); int x2=cx-i,y2=y1; thick(x1,y1,col); thick(x2,y2,col);} }
    void thick(int x,int y,int col){ for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++) if(in(x+dx,y+dy)) set(x+dx,y+dy,col);}
    void disk(double cx,double cy,double r,int col){ for(int y=(int)(cy-r);y<=cy+r;y++)for(int x=(int)(cx-r);x<=cx+r;x++) if(in(x,y)&&Math.hypot(x-cx,y-cy)<=r) set(x,y,col);}
    void sun(double sx,double sy,double sr,int col,boolean glow){
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){double dd=Math.hypot(x-sx,y-sy);
            double k=dd<sr?1: (glow?Math.max(0,1-dd/(sr*4.5)):0); k=Math.max(dd<sr?1:0, k*k*0.7);
            if(k>0) set(x,y,add2(get(x,y),col,k));}
    }
    void skyGrad(int top,int bot){ for(int y=0;y<h;y++){int col=blend(top,bot,(double)y/h); for(int x=0;x<w;x++) set(x,y,col);} }
    void clouds(double k){ for(int y=0;y<h*0.6;y++)for(int x=0;x<w;x++){double n=fbm(x*0.006,y*0.012,seed,4); if(n>0.55) set(x,y,add(get(x,y),(int)((n-0.55)*120*k)));}}
    void layers(int ground,int L,double base,double ampF){
        for(int l=L-1;l>=0;l--){double baseY=h*(base+0.11*l),amp=h*(ampF+0.05*l),freq=0.004+0.002*(L-l),off=d()*1000,sh=0.35+0.65*((double)(L-l)/L);
            int col=rgb((int)(ch(ground,16)*sh),(int)(ch(ground,8)*sh),(int)(ch(ground,0)*sh));
            for(int x=0;x<w;x++){double n=fbm((x+off)*freq,l*10.0,seed+l*7L,4); int hor=(int)(baseY-amp+n*amp*2);
                for(int y=Math.max(0,hor);y<h;y++) set(x,y,col);}}
    }
    void grain(int amp){ for(int i=0;i<px.length;i++){int n=rnd.nextInt(amp*2+1)-amp; px[i]=rgb(clamp(ch(px[i],16)+n),clamp(ch(px[i],8)+n),clamp(ch(px[i],0)+n));}}

    /* ============================ утилиты ============================ */

    boolean in(int x,int y){ return x>=0&&y>=0&&x<w&&y<h; }
    void set(int x,int y,int col){ if(in(x,y)) px[y*w+x]=col; }
    int get(int x,int y){ return px[y*w+x]; }
    int pick(int... v){ return v[rnd.nextInt(v.length)]; }
    double d(){ return rnd.nextDouble(); }

    int add(int col,int n){ return rgb(clamp(ch(col,16)+n),clamp(ch(col,8)+n),clamp(ch(col,0)+n)); }
    int add2(int base,int col,double k){ k=Math.min(1,Math.max(0,k));
        return rgb(clamp((int)(ch(base,16)*(1-k)+ch(col,16)*k)),clamp((int)(ch(base,8)*(1-k)+ch(col,8)*k)),clamp((int)(ch(base,0)*(1-k)+ch(col,0)*k))); }
    static int blend(int a,int b,double t){ t=Math.min(1,Math.max(0,t));
        return rgb((int)(ch(a,16)+(ch(b,16)-ch(a,16))*t),(int)(ch(a,8)+(ch(b,8)-ch(a,8))*t),(int)(ch(a,0)+(ch(b,0)-ch(a,0))*t)); }

    /* шум */
    double fbm(double x,double y,long sd,int oct){ double v=0,amp=0.5,fr=1; for(int i=0;i<oct;i++){v+=amp*vnoise(x*fr,y*fr,sd+i*131L);fr*=2;amp*=0.5;} return v; }
    double vnoise(double x,double y,long sd){ int x0=(int)Math.floor(x),y0=(int)Math.floor(y); double fx=x-x0,fy=y-y0,sx=sm(fx),sy=sm(fy);
        double a=li(hash(x0,y0,sd),hash(x0+1,y0,sd),sx),b=li(hash(x0,y0+1,sd),hash(x0+1,y0+1,sd),sx); return a+(b-a)*sy; }
    double hash(int x,int y,long sd){ long hh=x*374761393L+y*668265263L+sd*69069L; hh=(hh^(hh>>13))*1274126177L; return ((hh^(hh>>16))&0xffffff)/(double)0xffffff; }
    static double sm(double t){ return t*t*(3-2*t); }
    static double li(double a,double b,double t){ return a+(b-a)*t; }
    static int ch(int rgb,int sh){ return (rgb>>sh)&0xff; }
    static int rgb(int r,int g,int b){ return (clamp(r)<<16)|(clamp(g)<<8)|clamp(b); }
    static int clamp(int v){ return v<0?0:v>255?255:v; }
}
