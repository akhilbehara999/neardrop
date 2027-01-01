package com.ak.neardrop.desktop;

import java.awt.*;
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
    private int diameter(){return Math.min(222,Math.min(getWidth()*70/100,(getHeight()-60)*8/10));}
    @Override public boolean contains(int x,int y){
        return Math.hypot(x-getWidth()/2.,y-getHeight()/2.+20)<=diameter()*.53;
    }
    @Override protected void paintComponent(Graphics raw){
        Graphics2D g=(Graphics2D)raw.create();
        Design.aa(g);
        int d=(int)(diameter()*scale), x=(getWidth()-d)/2,y=(getHeight()-d)/2-20;
        for(int i=1;i<=12;i++){
            g.setColor(new Color(bottom.getRed(),bottom.getGreen(),bottom.getBlue(),5));
            g.fillOval(x-i,y-i+9,d+2*i,d+2*i);
        }
        g.setPaint(new GradientPaint(x,y,top,x+d,y+d,bottom));
        g.fillOval(x,y,d,d);
        if(hasFocus()){
            g.setColor(Design.INK);g.setStroke(new BasicStroke(3));g.drawOval(x-6,y-6,d+12,d+12);
        }
        int size=d*38/100;
        new Design.Symbol(glyph,Color.WHITE,size).paintIcon(this,g,x+(d-size)/2,y+(d-size)/2);
        g.setColor(Design.INK);g.setFont(Design.font(22,true));
        g.drawString(getText(),(getWidth()-g.getFontMetrics().stringWidth(getText()))/2,(getHeight()+diameter())/2+27);
        g.dispose();
    }
}
