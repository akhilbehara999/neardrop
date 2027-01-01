package com.ak.neardrop.desktop;

import javax.swing.*;
import java.awt.*;
import java.util.List;
import java.util.function.Consumer;
import com.ak.neardrop.core.Discovery;

final class Radar extends JPanel {
    private float angle;
    private long opened;
    private final Timer timer=new Timer(24,e->{angle=(angle+2.5f)%360;repaint();});
    Radar(List<Discovery.Nearby> devices,Consumer<Discovery.Nearby> choose){
        super(null);
        setOpaque(false);
        setPreferredSize(new Dimension(330,250));
        setMinimumSize(new Dimension(260,230));
        for(Discovery.Nearby d:devices){
            JButton item=Design.button(d.name,"laptop",false);
            item.putClientProperty("html.disable",Boolean.TRUE);
            item.setToolTipText(d.host);
            item.setFont(Design.font(13,true));
            item.setMargin(new Insets(2,3,2,3));
            item.setBorder(BorderFactory.createEmptyBorder(5,6,5,6));
            item.addActionListener(e->choose.accept(d));add(item);
        }
    }
    @Override public void addNotify(){super.addNotify();opened=System.nanoTime();timer.start();}
    @Override public void removeNotify(){timer.stop();super.removeNotify();}
    @Override public void doLayout(){
        int width=Math.min(162,getWidth()/2-3);
        for(int i=0;i<getComponentCount();i++){
            double t=-Math.PI/2+2*Math.PI*i/getComponentCount();
            getComponent(i).setBounds((int)((getWidth()-width)*(.5+.5*Math.cos(t))),
                    (int)((getHeight()-52)*(.5+.45*Math.sin(t))),width,52);
        }
    }
    @Override protected void paintChildren(Graphics g){
        Graphics2D p=(Graphics2D)g.create();
        float t=Math.min(1f,(System.nanoTime()-opened)/240000000f);
        float ease=1-(1-t)*(1-t)*(1-t);
        p.setComposite(AlphaComposite.SrcOver.derive(ease));
        double scale=.82+.18*ease;
        p.translate(getWidth()*(1-scale)/2,getHeight()*(1-scale)/2);
        p.scale(scale,scale);
        super.paintChildren(p);
        p.dispose();
    }
    @Override protected void paintComponent(Graphics g){
        super.paintComponent(g);
        Graphics2D p=(Graphics2D)g.create();
        p.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        int r=Math.min(getWidth(),getHeight())/2-5;
        p.translate(getWidth()/2,getHeight()/2);
        p.setColor(Design.TEAL);
        p.setComposite(AlphaComposite.SrcOver.derive(.23f));
        for(int i=1;i<=3;i++){int n=r*i/3;p.drawOval(-n,-n,n*2,n*2);}
        for(int i=0;i<12;i++){
            p.setComposite(AlphaComposite.SrcOver.derive(.012f*(12-i)));
            p.fillArc(-r,-r,2*r,2*r,(int)-angle+i*5,5);
        }
        p.setComposite(AlphaComposite.SrcOver);p.fillOval(-6,-6,12,12);p.dispose();
    }
}
