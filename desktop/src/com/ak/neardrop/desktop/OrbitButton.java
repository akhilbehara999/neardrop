package com.ak.neardrop.desktop;

import java.awt.*;
import java.awt.geom.*;
import javax.swing.*;

final class OrbitButton extends JButton {
    private final String glyph;
    private final Color top, bottom;
    private final Timer motion;
    private double scale=1, from=1, target=1;
    private long start;

    OrbitButton(String title,String glyph,Color top,Color bottom,Runnable click) {
        super(title);
        this.glyph=glyph;
        this.top=top;
        this.bottom=bottom;
        setContentAreaFilled(false);
        setOpaque(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setRolloverEnabled(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setPreferredSize(new Dimension(160,200));
        addActionListener(e->click.run());
        motion=new Timer(16,e->animate());
        getModel().addChangeListener(e->{
            double next=getModel().isPressed()?.94:getModel().isRollover()?1.06:1;
            if(next==target)return;
            if(!Design.motion()){scale=target=next;repaint();return;}
            from=scale;target=next;start=System.nanoTime();motion.restart();
        });
    }
    private void animate(){
        double t=Math.min(1,(System.nanoTime()-start)/175000000.0);
        scale=target+(from-target)*Math.pow(1-t,3);
        repaint();
        if(t>=1)motion.stop();
    }
    private int diameter(){return Math.max(1,Math.min(200,Math.min(getWidth()*60/100,(getHeight()-115)*7/10)));}
    @Override public boolean contains(int x,int y){
        int cy=getHeight()/2-36;
        return Math.hypot(x-getWidth()/2.,y-cy)<=diameter()*.58 ||
            (Math.abs(x-getWidth()/2)<110 && y>cy+diameter()/2 && y<cy+diameter()/2+90);
    }
    @Override protected void paintComponent(Graphics raw){
        Graphics2D g=(Graphics2D)raw.create();
        Design.aa(g);
        int d=(int)(diameter()*scale), cx=getWidth()/2,cy=getHeight()/2-36;
        int x=cx-d/2,y=cy-d/2;
        g.setPaint(new RadialGradientPaint(cx,cy+d*.13f,d*.68f,new float[]{0,.62f,1},
            new Color[]{bottom,new Color(bottom.getRed(),bottom.getGreen(),bottom.getBlue(),70),
                        new Color(bottom.getRGB()&0xffffff,true)}));
        g.fillOval(cx-d,cy-d,d*2,d*2);
        int halo=8+(int)(Math.max(0,scale-1)*80);
        g.setColor(new Color(255,255,255,Design.dark?25:130));
        g.fillOval(x-halo,y-halo,d+2*halo,d+2*halo);
        g.setColor(new Color(255,255,255,Design.dark?68:220));
        g.drawOval(x-halo,y-halo,d+2*halo,d+2*halo);
        g.setPaint(new RadialGradientPaint(cx-d*.24f,cy-d*.42f,d*.98f,
            new float[]{0,.48f,1},new Color[]{top,blend(top,bottom),bottom}));
        g.fillOval(x,y,d,d);
        g.setPaint(new GradientPaint(x,y,new Color(255,255,255,145),x,y+d,new Color(255,255,255,6)));
        g.setStroke(new BasicStroke(1.6f));g.drawOval(x+1,y+1,d-2,d-2);
        if(hasFocus()){
            g.setColor(Design.INK);g.setStroke(new BasicStroke(2));g.drawOval(x-13,y-13,d+26,d+26);
        }
        Graphics2D icon=(Graphics2D)g.create();
        icon.translate(cx,cy);
        double lift=(scale-1)*65;
        if(glyph.equals("settings"))icon.rotate(lift*.066);
        else icon.translate(0,glyph.equals("send")?-lift:lift);
        icon.scale(d/100.,d/100.);
        icon.setColor(Color.WHITE);
        icon.setStroke(new BasicStroke(3.4f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
        if(glyph.equals("settings")){
            for(int i=0;i<8;i++){
                icon.fillRoundRect(-4,-23,8,10,4,4);
                icon.rotate(Math.PI/4);
            }
            Area ring=new Area(new Ellipse2D.Double(-18,-18,36,36));
            ring.subtract(new Area(new Ellipse2D.Double(-8,-8,16,16)));
            icon.fill(ring);
        }else{
            if(glyph.equals("receive"))icon.translate(0,-3);
            if(glyph.equals("send"))icon.translate(0,2);
            Design.Symbol.line(icon,-19,6,-19,15,-16,18,16,18,19,15,19,6);
            if(glyph.equals("receive"))icon.rotate(Math.PI,0,-4);
            Design.Symbol.line(icon,0,9,0,-19);
            Design.Symbol.line(icon,-11,-8,0,-19,11,-8);
        }
        icon.dispose();
        int baseline=cy+diameter()/2+55;
        g.setColor(Design.INK);g.setFont(Design.font(24,true));
        g.drawString(getText(),cx-g.getFontMetrics().stringWidth(getText())/2,baseline);
        String hint=switch(glyph){
            case "send" -> "Files and clipboard";
            case "receive" -> "Enter a six-digit code";
            default -> "Preferences and history";
        };
        g.setColor(Design.MUTED);g.setFont(Design.font(15,false));
        g.drawString(hint,cx-g.getFontMetrics().stringWidth(hint)/2,baseline+27);
        g.dispose();
    }
    private static Color blend(Color a,Color b){
        return new Color((a.getRed()+b.getRed())/2,(a.getGreen()+b.getGreen())/2,(a.getBlue()+b.getBlue())/2);
    }
}
