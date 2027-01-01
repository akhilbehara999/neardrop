package com.ak.neardrop.desktop;

import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.awt.geom.*;

final class Design {
    static Color INK=new Color(32,33,31), MUTED=new Color(100,94,88), CREAM=new Color(247,245,240),
        TEAL=new Color(240,78,40), MINT=new Color(250,225,215), WHITE=new Color(253,251,247),
        LINE=new Color(218,211,202), PALE=new Color(242,233,220);
    static final Color PRIMARY_TEXT=Color.WHITE;
    static boolean dark;
    static void palette(boolean night){
        dark=night;INK=night?new Color(246,243,238):new Color(32,33,31);
        MUTED=night?new Color(186,177,165):new Color(100,94,88);
        CREAM=night?new Color(24,23,22):new Color(247,245,240);
        TEAL=night?new Color(251,120,79):new Color(240,78,40);
        MINT=night?new Color(64,38,29):new Color(250,225,215);
        WHITE=night?new Color(33,32,29):new Color(253,251,247);
        LINE=night?new Color(66,61,56):new Color(218,211,202);
        PALE=night?new Color(47,39,32):new Color(242,233,220);
    }
    static Color primaryFill(){return dark?new Color(220,67,31):TEAL;}
    static Color[] colors(){return new Color[]{INK,MUTED,CREAM,TEAL,MINT,WHITE,LINE,PALE};}
    static Color map(Color c,Color[] old){if(c==null)return null;Color[] next=colors();for(int i=0;i<old.length;i++)if(c.equals(old[i]))return next[i];return c;}
    static void recolor(Component c,Color[] old){
        if(c instanceof JButton){
            JButton b=(JButton)c;boolean primary=Boolean.TRUE.equals(b.getClientProperty("primary"));
            b.setForeground(primary?PRIMARY_TEXT:map(b.getForeground(),old));
            if(b.getIcon() instanceof Symbol){Symbol sym=(Symbol)b.getIcon();b.setIcon(new Symbol(sym.type,primary?PRIMARY_TEXT:map(sym.color,old),sym.size));}
        } else {
            c.setForeground(map(c.getForeground(),old));c.setBackground(map(c.getBackground(),old));
            if(c instanceof JLabel){JLabel label=(JLabel)c;if(label.getIcon() instanceof Symbol){Symbol sym=(Symbol)label.getIcon();label.setIcon(new Symbol(sym.type,map(sym.color,old),sym.size));}}
        }
        if(c instanceof JComponent){JComponent j=(JComponent)c;
            if(j.getBorder() instanceof LineBorder){LineBorder b=(LineBorder)j.getBorder();j.setBorder(new LineBorder(map(b.getLineColor(),old),b.getThickness(),b.getRoundedCorners()));}
        }
        if(c instanceof Container)for(Component child:((Container)c).getComponents())recolor(child,old);
        c.repaint();
    }
    static Font font(int size,boolean bold){return new Font("Segoe UI",bold?Font.BOLD:Font.PLAIN,size);}
    static JLabel label(String s,int size,boolean bold){JLabel l=new JLabel(s);l.setFont(font(size,bold));l.setForeground(bold?INK:MUTED);return l;}
    static JPanel stack(){
        JPanel p=new JPanel(){@Override protected void addImpl(Component c,Object x,int i){
            if(c instanceof JComponent)((JComponent)c).setAlignmentX(Component.LEFT_ALIGNMENT);
            super.addImpl(c,x,i);
        }};p.setOpaque(false);p.setLayout(new BoxLayout(p,BoxLayout.Y_AXIS));return p;
    }
    static JPanel card(int pad){JPanel p=new JPanel(){
        @Override protected void paintComponent(Graphics raw){Graphics2D g=(Graphics2D)raw.create();aa(g);
            g.setColor(WHITE);g.fillRoundRect(0,0,getWidth()-1,getHeight()-1,22,22);g.setColor(LINE);
            g.drawRoundRect(0,0,getWidth()-1,getHeight()-1,22,22);g.dispose();super.paintComponent(raw);}
    };p.setOpaque(false);p.setBorder(new EmptyBorder(pad,pad,pad,pad));p.setLayout(new BorderLayout(10,10));return p;}
    static void aa(Graphics2D g){g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);}
    static JButton button(String name,String icon,boolean primary){
        JButton b=new JButton(name,new Symbol(icon,primary?PRIMARY_TEXT:TEAL,22)){
            @Override protected void paintComponent(Graphics raw){
                Graphics2D g=(Graphics2D)raw.create();aa(g);
                boolean black=Boolean.TRUE.equals(getClientProperty("black"));Color color=black?(dark?new Color(75,67,60):new Color(32,33,31)):primary?primaryFill():WHITE;
                if(!isEnabled())color=primary?(dark?new Color(103,65,45):new Color(239,168,143)):CREAM;
                else if(getModel().isPressed())color=black?new Color(58,54,48):primary?new Color(204,61,27):MINT;
                else if(getModel().isRollover())color=black?new Color(66,64,62):primary?new Color(229,68,31):PALE;
                g.setColor(color);g.fillRoundRect(0,0,getWidth()-1,getHeight()-1,14,14);
                if(!primary&&!black){g.setColor(INK);g.drawRoundRect(0,0,getWidth()-1,getHeight()-1,14,14);}
                g.dispose();super.paintComponent(raw);
            }
        };
        b.putClientProperty("primary",primary);b.setForeground(primary?PRIMARY_TEXT:INK);b.setFont(font(15,true));b.setIconTextGap(10);b.setBorder(new EmptyBorder(12,16,12,16));
        b.setContentAreaFilled(false);b.setOpaque(false);b.setFocusPainted(false);b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setMinimumSize(new Dimension(110,44));return b;
    }
    static JButton nav(String name,String icon){
        JButton b=new JButton(name,new Symbol(icon,INK,24)){
            @Override protected void paintComponent(Graphics raw){
                Graphics2D g=(Graphics2D)raw.create();aa(g);
                if(isSelected()||getModel().isRollover()){
                    g.setColor(isSelected()?primaryFill():PALE);g.fillRoundRect(0,0,getWidth()-1,getHeight()-1,15,15);
                }g.dispose();super.paintComponent(raw);
            }
        };
        b.addChangeListener(e->{Color tint=b.isSelected()?PRIMARY_TEXT:INK;if(!tint.equals(b.getForeground())){b.setForeground(tint);b.setIcon(new Symbol(icon,tint,24));}});
        b.setFont(font(16,true));b.setForeground(INK);b.setHorizontalAlignment(SwingConstants.LEFT);b.setIconTextGap(15);
        b.setBorder(new EmptyBorder(12,20,12,10));b.setContentAreaFilled(false);b.setOpaque(false);
        b.setFocusPainted(false);b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setMaximumSize(new Dimension(Integer.MAX_VALUE,54));return b;
    }
    static class Symbol implements Icon{
        final String type;final Color color;final int size;
        Symbol(String t,Color c,int s){type=t;color=c;size=s;}
        public int getIconWidth(){return size;}public int getIconHeight(){return size;}
        public void paintIcon(Component c,Graphics raw,int x,int y){
            Graphics2D g=(Graphics2D)raw.create();aa(g);g.translate(x,y);g.scale(size/24.0,size/24.0);g.setColor(color);
            g.setStroke(new BasicStroke(1.8f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
            switch(type){
                case "brand":
                    drawBrand(g);break;
                case "laptop":g.drawRoundRect(3,4,18,13,2,2);g.drawLine(1,20,23,20);g.drawLine(3,17,21,17);break;
                case "home":line(g,3,11,12,3,21,11,21,21,15,21,15,14,9,14,9,21,3,21,3,11);break;
                case "send":line(g,4,20,20,4,11,4);line(g,20,4,20,13);break;
                case "receive":line(g,4,4,20,20,20,11);line(g,20,20,11,20);break;
                case "transfer":line(g,3,7,21,7,17,3);line(g,21,7,17,11);line(g,21,17,3,17,7,13);line(g,3,17,7,21);break;
                case "settings":g.draw(new Ellipse2D.Double(8,8,8,8));g.draw(new Ellipse2D.Double(3,3,18,18));for(int i=0;i<8;i++){double a=i*Math.PI/4;g.draw(new Line2D.Double(12+8*Math.cos(a),12+8*Math.sin(a),12+11*Math.cos(a),12+11*Math.sin(a)));}break;
                case "folder":line(g,3,6,9,6,11,8,21,8,21,20,3,20,3,6);break;
                case "image":g.drawRoundRect(3,3,18,18,4,4);line(g,4,16,10,10,15,15,18,12,21,15);g.fillOval(15,6,3,3);break;
                case "code":line(g,8,6,2,12,8,18);line(g,16,6,22,12,16,18);line(g,14,4,10,20);break;
                case "phone":g.drawRoundRect(6,2,12,20,4,4);line(g,10,5,14,5);line(g,10,19,14,19);break;
                case "close":line(g,6,6,18,18);line(g,6,18,18,6);break;
                case "plane":line(g,2,10,22,3,15,22,10,13,2,10);line(g,10,13,22,3);break;
                default:g.drawRoundRect(5,3,14,18,3,3);line(g,8,10,16,10);line(g,8,14,16,14);
            }g.dispose();
        }
        static void line(Graphics2D g,int... p){Path2D path=new Path2D.Double();path.moveTo(p[0],p[1]);for(int i=2;i<p.length;i+=2)path.lineTo(p[i],p[i+1]);g.draw(path);}
    }
    static void drawBrand(Graphics2D g){
        g.setColor(new Color(240,78,40));
        g.fillRoundRect(2,9,11,13,5,5);g.fillRoundRect(11,2,11,13,5,5);
        Path2D bridge=new Path2D.Double();bridge.moveTo(8,10);bridge.lineTo(15,7);bridge.lineTo(17,14);bridge.lineTo(9,19);bridge.closePath();g.fill(bridge);
        g.setColor(Color.WHITE);Path2D arrow=new Path2D.Double();
        arrow.moveTo(5,15);arrow.lineTo(10,10);arrow.quadTo(10.7,9.6,10.7,11);arrow.lineTo(10.7,12);arrow.lineTo(15,8.7);arrow.lineTo(15,6.8);
        arrow.quadTo(15,6,15.9,6.5);arrow.lineTo(20,10);arrow.quadTo(20.6,10.6,19.9,11.3);arrow.lineTo(16,15);arrow.quadTo(15.1,15.5,15.1,14.4);
        arrow.lineTo(15.1,13);arrow.lineTo(10.6,16.5);arrow.lineTo(10.6,18.4);arrow.quadTo(10.5,19.3,9.7,18.7);arrow.lineTo(5,15.9);arrow.quadTo(4.5,15.4,5,15);arrow.closePath();g.fill(arrow);
    }
    static Image brandImage(){
        java.awt.image.BufferedImage img=new java.awt.image.BufferedImage(128,128,java.awt.image.BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=img.createGraphics();aa(g);g.scale(128/24.0,128/24.0);drawBrand(g);g.dispose();return img;
    }
    static class DropIllustration extends JComponent{
        DropIllustration(){setPreferredSize(new Dimension(330,138));setMinimumSize(new Dimension(210,95));}
        @Override protected void paintComponent(Graphics raw){Graphics2D g=(Graphics2D)raw.create();aa(g);
            double scale=Math.min(getWidth()/330.0,getHeight()/138.0);g.translate((getWidth()-330*scale)/2,(getHeight()-138*scale)/2);g.scale(scale,scale);
            g.setColor(LINE);g.fillOval(9,117,91,10);g.fillOval(217,117,101,10);
            g.setStroke(new BasicStroke(4,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.setColor(TEAL);
            Path2D wire=new Path2D.Double();wire.moveTo(70,80);wire.curveTo(125,80,101,47,143,47);wire.lineTo(193,47);wire.curveTo(224,47,197,90,253,90);g.draw(wire);
            g.setColor(PALE);g.fillRoundRect(22,36,48,84,10,10);g.setColor(INK);g.drawRoundRect(22,36,48,84,10,10);g.drawLine(40,44,51,44);
            g.setColor(TEAL);g.fillOval(41,77,10,10);
            g.setColor(PALE);g.fillRoundRect(232,53,79,61,7,7);g.setColor(INK);g.drawRoundRect(232,53,79,61,7,7);g.drawRoundRect(218,114,105,8,6,6);
            g.setColor(TEAL);g.fillOval(267,81,10,10);
            Path2D document=new Path2D.Double();document.moveTo(136,18);document.lineTo(173,18);document.lineTo(185,31);document.lineTo(185,71);document.quadTo(185,76,180,76);document.lineTo(141,76);document.quadTo(136,76,136,71);document.closePath();
            g.setColor(WHITE);g.fill(document);g.setColor(INK);g.draw(document);g.drawLine(173,18,173,31);g.drawLine(173,31,185,31);
            g.setColor(TEAL);g.drawLine(146,42,174,42);g.drawLine(146,50,174,50);g.drawLine(146,58,162,58);
            g.drawLine(181,8,187,2);g.drawLine(191,16,200,9);g.drawLine(195,24,207,21);g.dispose();
        }
    }
}
