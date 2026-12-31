package com.ak.neardrop.desktop;

import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.awt.geom.*;

final class Design {
    static final Color INK=new Color(15,27,41), MUTED=new Color(78,94,112), CREAM=new Color(247,249,248),
        TEAL=new Color(0,122,109), MINT=new Color(218,241,233), WHITE=Color.WHITE,
        LINE=new Color(218,226,229), PALE=new Color(240,249,246);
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
        JButton b=new JButton(name,new Symbol(icon,primary?WHITE:TEAL,22)){
            @Override protected void paintComponent(Graphics raw){
                Graphics2D g=(Graphics2D)raw.create();aa(g);
                Color color=primary?TEAL:WHITE;
                if(!isEnabled())color=primary?new Color(160,183,179):CREAM;
                else if(getModel().isPressed())color=primary?new Color(0,95,85):MINT;
                else if(getModel().isRollover())color=primary?new Color(0,139,124):PALE;
                g.setColor(color);g.fillRoundRect(0,0,getWidth()-1,getHeight()-1,14,14);
                if(!primary){g.setColor(LINE);g.drawRoundRect(0,0,getWidth()-1,getHeight()-1,14,14);}
                g.dispose();super.paintComponent(raw);
            }
        };
        b.setForeground(primary?WHITE:INK);b.setFont(font(15,true));b.setIconTextGap(10);b.setBorder(new EmptyBorder(12,16,12,16));
        b.setContentAreaFilled(false);b.setOpaque(false);b.setFocusPainted(false);b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setMinimumSize(new Dimension(110,44));return b;
    }
    static JButton nav(String name,String icon){
        JButton b=new JButton(name,new Symbol(icon,INK,24)){
            @Override protected void paintComponent(Graphics raw){
                Graphics2D g=(Graphics2D)raw.create();aa(g);
                if(isSelected()||getModel().isRollover()){
                    g.setColor(isSelected()?MINT:PALE);g.fillRoundRect(0,0,getWidth()-1,getHeight()-1,15,15);
                    if(isSelected()){g.setColor(TEAL);g.fillRoundRect(0,5,4,getHeight()-10,5,5);}
                }g.dispose();super.paintComponent(raw);
            }
        };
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
                    g.draw(new Arc2D.Double(2,5,13,13,60,220,Arc2D.OPEN));g.draw(new Arc2D.Double(10,5,13,13,240,220,Arc2D.OPEN));
                    line(g,11,3,14,6,11,9);line(g,13,15,10,18,13,21);g.fill(new Ellipse2D.Double(11,11,2.5,2.5));break;
                case "home":line(g,3,11,12,3,21,11,21,21,15,21,15,14,9,14,9,21,3,21,3,11);break;
                case "send":line(g,12,16,12,3,7,8);line(g,12,3,17,8);line(g,3,14,3,21,21,21,21,14);break;
                case "receive":line(g,12,3,12,16,7,11);line(g,12,16,17,11);line(g,3,14,3,21,21,21,21,14);break;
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
    static class DropIllustration extends JComponent{
        DropIllustration(){setPreferredSize(new Dimension(330,168));setMinimumSize(new Dimension(210,130));}
        @Override protected void paintComponent(Graphics raw){Graphics2D g=(Graphics2D)raw.create();aa(g);
            double scale=Math.min(getWidth()/330.0,getHeight()/168.0);g.translate((getWidth()-330*scale)/2,(getHeight()-168*scale)/2);g.scale(scale,scale);
            g.setColor(new Color(166,221,209));g.setStroke(new BasicStroke(3.2f));g.drawOval(82,7,160,153);
            for(int[] pt:new int[][]{{128,9},{240,38},{92,136},{205,155}}){g.setColor(WHITE);g.fillOval(pt[0]-8,pt[1]-8,16,16);g.setColor(TEAL);g.fillOval(pt[0]-5,pt[1]-5,10,10);}
            g.setColor(WHITE);g.fillRoundRect(34,38,61,105,12,12);g.setColor(INK);g.setStroke(new BasicStroke(3));g.drawRoundRect(34,38,61,105,12,12);g.drawLine(59,46,70,46);
            g.setColor(WHITE);g.fillRoundRect(212,57,89,66,9,9);g.setColor(INK);g.drawRoundRect(212,57,89,66,9,9);g.fillRoundRect(203,121,107,6,5,5);
            new Symbol("folder",TEAL,28).paintIcon(this,g,51,76);new Symbol("folder",TEAL,30).paintIcon(this,g,242,75);
            new Symbol("brand",TEAL,64).paintIcon(this,g,134,57);g.dispose();
        }
    }
}
