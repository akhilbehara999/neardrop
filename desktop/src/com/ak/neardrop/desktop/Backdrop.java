package com.ak.neardrop.desktop;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import javax.swing.JPanel;

/** Cache the ambient color fields, keeping lettering and geometry at native DPI. */
final class Backdrop extends JPanel {
    private BufferedImage tint;
    private boolean night;
    private static void wash(Graphics2D g,int x,int y,int radius,int rgb,int alpha){
        Color c=new Color(rgb);
        g.setPaint(new RadialGradientPaint(x,y,radius,new float[]{0,1},
            new Color[]{new Color(c.getRed(),c.getGreen(),c.getBlue(),alpha),new Color(rgb,true)}));
        g.fillRect(0,0,960,600);
    }
    @Override protected void paintComponent(Graphics raw){
        if(tint==null||night!=Design.dark){
            night=Design.dark;
            tint=new BufferedImage(960,600,BufferedImage.TYPE_INT_RGB);
            Graphics2D b=tint.createGraphics();
            b.setColor(new Color(night?0x10131e:0xf7f9ff));b.fillRect(0,0,960,600);
            wash(b,50,120,490,0xff965e,night?31:44);
            wash(b,530,280,380,0x42dcd7,night?24:28);
            wash(b,930,490,520,0x7889ff,night?43:48);
            b.dispose();
        }
        Graphics2D g=(Graphics2D)raw.create();
        Design.aa(g);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        int w=getWidth(),h=getHeight();
        g.drawImage(tint,0,0,w,h,null);
        g.setColor(night?new Color(255,255,255,14):new Color(79,102,148,19));
        for(int i=0;i<6;i++){
            double offset=i*h*.042;
            g.draw(new CubicCurve2D.Double(-30,h*.66+offset,w*.34,h*1.18+offset,
                w*.65,h*.24+offset,w+30,h*.38+offset));
        }
        g.dispose();
    }
}
