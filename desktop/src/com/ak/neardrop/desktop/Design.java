package com.ak.neardrop.desktop;

import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.awt.geom.*;

final class Design {
    static Color INK, MUTED, CREAM, TEAL, MINT, WHITE, LINE, PALE;
    static final Color PRIMARY_TEXT=Color.WHITE;
    static boolean dark;
    static { palette(false); }
    static void palette(boolean night){
        dark=night;
        INK=new Color(night?0xf5f6fa:0x182131);
        MUTED=new Color(night?0xb3bdcc:0x586477);
        CREAM=new Color(night?0x12151b:0xf5f6f8);
        WHITE=new Color(night?0x1e222b:0xffffff);
        TEAL=new Color(night?0xff9876:0xc43e12);
        MINT=new Color(night?0x492e27:0xffede5);
        LINE=new Color(night?0x393f4b:0xdce1ea);
        PALE=new Color(night?0x2b303c:0xebeef5);
    }
    static Color primaryFill(){return new Color(0xc43e12);}

    static boolean motion(){
        return !GraphicsEnvironment.isHeadless() &&
            !Boolean.FALSE.equals(Toolkit.getDefaultToolkit().getDesktopProperty("win.animation")) &&
            !Boolean.FALSE.equals(Toolkit.getDefaultToolkit().getDesktopProperty("win.clientAreaAnimation"));
    }

    static final class Pages extends JPanel implements Scrollable {
        public Dimension getPreferredScrollableViewportSize(){return getPreferredSize();}
        public boolean getScrollableTracksViewportWidth(){return true;}
        public boolean getScrollableTracksViewportHeight(){
            return getParent()!=null && getPreferredSize().height<=getParent().getHeight();
        }
        public int getScrollableUnitIncrement(Rectangle area,int axis,int direction){return 18;}
        public int getScrollableBlockIncrement(Rectangle area,int axis,int direction){return Math.max(18,area.height-36);}
        private long start;
        private float remaining;
        private final Timer timer=new Timer(16,e->advance());
        Pages(CardLayout layout){super(layout);}
        void enter(){
            if(!isShowing() || !motion())return;
            start=System.nanoTime();
            remaining=1;
            timer.setInitialDelay(0);
            timer.restart();
        }
        private void advance(){
            float t=Math.max(0,1-(System.nanoTime()-start)/245_000_000f);
            remaining=t*t*t;
            if(t==0)timer.stop();
            repaint();
        }
        @Override protected void paintChildren(Graphics raw){
            if(remaining==0){super.paintChildren(raw);return;}
            Graphics2D g=(Graphics2D)raw.create();
            g.translate(0,remaining*18);
            g.setComposite(AlphaComposite.SrcOver.derive(1-.72f*Math.max(0,remaining)));
            super.paintChildren(g);
            g.dispose();
        }
    }

    private static void feedback(JButton button){
        button.setRolloverEnabled(true);
        button.putClientProperty("hover",0f);
        // Interpolate from the current tint on reversals, independent of EDT load.
        class Hover implements javax.swing.event.ChangeListener {
            final Timer timer=new Timer(16,event->tick());
            float from, target;
            long start;
            public void stateChanged(javax.swing.event.ChangeEvent event){
                float next=button.isEnabled() && button.getModel().isRollover()?1:0;
                if(target==next)return;
                target=next;
                if(!button.isShowing() || !motion()){
                    timer.stop();
                    button.putClientProperty("hover",target);
                    return;
                }
                from=(float)button.getClientProperty("hover");
                start=System.nanoTime();
                timer.restart();
            }
            void tick(){
                float t=Math.min(1,(System.nanoTime()-start)/145_000_000f);
                float value=target+(from-target)*(1-t)*(1-t);
                button.putClientProperty("hover",value);
                button.repaint();
                if(t>=1)timer.stop();
            }
        }
        button.addChangeListener(new Hover());
    }
    private static void highlight(Graphics2D g,JButton b){
        float hover=(float)b.getClientProperty("hover");
        g.setColor(new Color(dark?255:0,dark?255:0,dark?255:0,(int)(hover*18)));
        g.fillRoundRect(0,0,b.getWidth()-1,b.getHeight()-1,20,20);
        if(b.hasFocus()){
            g.setColor(b.getForeground());
            g.setStroke(new BasicStroke(2));
            g.drawRoundRect(3,3,b.getWidth()-7,b.getHeight()-7,15,15);
        }
    }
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
    static java.io.File[] chooseFiles(JFrame owner,String title,boolean multi){
        FileDialog dialog=new FileDialog(owner,title,FileDialog.LOAD);
        dialog.setMultipleMode(multi);
        try{dialog.setVisible(true);return dialog.getFiles();}
        finally{dialog.dispose();}
    }

    static JCheckBox toggle(String text,boolean selected){
        JCheckBox toggle=new JCheckBox(text,selected);
        toggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        toggle.setFont(font(14,true));toggle.setIconTextGap(12);
        toggle.setHorizontalTextPosition(SwingConstants.LEFT);
        class Track implements Icon {
            float position=selected?1:0,from;
            long start;
            final Timer slide=new Timer(16,e->tick());
            void change(){
                if(!motion()||!toggle.isShowing()){
                    slide.stop();position=toggle.isSelected()?1:0;return;
                }
                start=System.nanoTime();from=position;slide.restart();
            }
            void tick(){
                float t=Math.min(1,(System.nanoTime()-start)/165000000f);
                float end=toggle.isSelected()?1:0;
                position=end+(from-end)*(1-t)*(1-t)*(1-t);
                toggle.repaint();if(t>=1)slide.stop();
            }
            public int getIconWidth(){return 44;}
            public int getIconHeight(){return 26;}
            public void paintIcon(Component c,Graphics raw,int x,int y){
                Graphics2D g=(Graphics2D)raw.create();aa(g);
                g.setColor(toggle.isSelected()?primaryFill():new Color(dark?0x596173:0x8993a6));
                g.fillRoundRect(x,y,44,26,26,26);
                g.setColor(Color.WHITE);g.fillOval(x+3+Math.round(18*position),y+3,20,20);
                g.dispose();
            }
        }
        Track track=new Track();toggle.setIcon(track);toggle.setSelectedIcon(track);
        toggle.addItemListener(e->track.change());return toggle;
    }

    static JTextField pinField(){
        JTextField field=new JTextField(6);
        field.setFont(font(22,true));
        field.setHorizontalAlignment(JTextField.CENTER);
        field.putClientProperty("JTextField.placeholderText","000000");
        field.getAccessibleContext().setAccessibleName("Six-digit code");
        ((javax.swing.text.AbstractDocument)field.getDocument()).setDocumentFilter(new javax.swing.text.DocumentFilter(){
            @Override public void replace(FilterBypass fb,int start,int length,String value,javax.swing.text.AttributeSet a)
                    throws javax.swing.text.BadLocationException{
                String digits=value==null?"":value.trim();
                if(digits.matches("[0-9]*") && fb.getDocument().getLength()-length+digits.length()<=6)
                    super.replace(fb,start,length,digits,a);
            }
            @Override public void insertString(FilterBypass fb,int offset,String text,javax.swing.text.AttributeSet a)
                    throws javax.swing.text.BadLocationException{replace(fb,offset,0,text,a);}
        });
        return field;
    }

    static Font font(int size,boolean bold){Font face=new Font(bold?"Segoe UI Semibold":"Segoe UI",Font.PLAIN,size);
        return face.getFamily().equals("Dialog")?new Font("SansSerif",bold?Font.BOLD:Font.PLAIN,size):face;}
    static JLabel label(String s,int size,boolean bold){JLabel l=new JLabel(s);l.setFont(font(size,bold));l.setForeground(bold?INK:MUTED);return l;}
    static JPanel stack(){
        JPanel p=new JPanel(){@Override protected void addImpl(Component c,Object x,int i){
            if(c instanceof JComponent)((JComponent)c).setAlignmentX(Component.LEFT_ALIGNMENT);
            super.addImpl(c,x,i);
        }};p.setOpaque(false);p.setLayout(new BoxLayout(p,BoxLayout.Y_AXIS));return p;
    }
    static JPanel card(int pad){JPanel p=new JPanel(){
        @Override protected void paintComponent(Graphics raw){Graphics2D g=(Graphics2D)raw.create();aa(g);
            g.setPaint(new GradientPaint(0,0,new Color(WHITE.getRed(),WHITE.getGreen(),WHITE.getBlue(),238),getWidth(),getHeight(),WHITE));g.fillRoundRect(0,0,getWidth()-1,getHeight()-1,22,22);g.setColor(LINE);
            g.drawRoundRect(0,0,getWidth()-1,getHeight()-1,22,22);g.dispose();super.paintComponent(raw);}
    };p.setOpaque(false);p.setBorder(new EmptyBorder(pad,pad,pad,pad));p.setLayout(new BorderLayout(10,10));return p;}
    static void aa(Graphics2D g){g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);}
    static JButton button(String name,String icon,boolean primary){
        JButton b=new JButton(name,new Symbol(icon,primary?PRIMARY_TEXT:TEAL,22)){
            @Override protected void paintComponent(Graphics raw){
                Graphics2D g=(Graphics2D)raw.create();aa(g);
                boolean black=Boolean.TRUE.equals(getClientProperty("black"));Color color=black?(dark?new Color(0x38445b):INK):primary?primaryFill():WHITE;
                if(!isEnabled())color=primary?LINE:CREAM;
                else if(getModel().isPressed())color=black?new Color(58,54,48):primary?new Color(204,61,27):MINT;

                if(getClientProperty("connectionColor") instanceof Color tint)
                    color=getModel().isPressed()?tint.darker():tint;
                g.setColor(color);g.fillRoundRect(0,0,getWidth()-1,getHeight()-1,20,20);
                if(!primary&&!black){g.setColor(LINE);g.drawRoundRect(0,0,getWidth()-1,getHeight()-1,20,20);}
                highlight(g,this);g.dispose();super.paintComponent(raw);
            }
        };
        b.putClientProperty("primary",primary);b.setForeground(primary?PRIMARY_TEXT:INK);b.setFont(font(14,true));b.setIconTextGap(10);b.setBorder(new EmptyBorder(11,15,11,15));
        b.setContentAreaFilled(false);b.setOpaque(false);feedback(b);b.setFocusPainted(false);b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setMinimumSize(new Dimension(110,44));return b;
    }
    static JButton nav(String name,String icon){
        JButton b=new JButton(name,new Symbol(icon,INK,24)){
            @Override protected void paintComponent(Graphics raw){
                Graphics2D g=(Graphics2D)raw.create();aa(g);
                if(isSelected()){
                    g.setColor(MINT);g.fillRoundRect(0,0,getWidth()-1,getHeight()-1,15,15);
                }highlight(g,this);g.dispose();super.paintComponent(raw);
            }
        };
        b.addChangeListener(e->{Color tint=b.isSelected()?TEAL:INK;if(!tint.equals(b.getForeground())){b.setForeground(tint);b.setIcon(new Symbol(icon,tint,24));}});
        b.setFont(font(15,true));b.setForeground(INK);b.setHorizontalAlignment(SwingConstants.LEFT);b.setIconTextGap(15);
        b.setBorder(new EmptyBorder(12,20,12,10));b.setContentAreaFilled(false);b.setOpaque(false);
        feedback(b);b.setFocusPainted(false);b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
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
        DropIllustration(){setPreferredSize(new Dimension(225,94));setMinimumSize(new Dimension(150,66));}
        @Override protected void paintComponent(Graphics raw){Graphics2D g=(Graphics2D)raw.create();aa(g);
            double scale=Math.min(getWidth()/330.0,getHeight()/138.0);g.translate((getWidth()-330*scale)/2,(getHeight()-138*scale)/2);g.scale(scale,scale);
            // Layered folder with a lifted sheet and upload arrow.
            g.setColor(new Color(0x18000000,true));
            g.fillOval(102,115,128,12);
            g.setPaint(new GradientPaint(106,32,new Color(0xffad49),215,112,new Color(0xe64213)));
            g.fillRoundRect(104,28,53,36,16,16);
            g.fillRoundRect(104,39,122,80,18,18);
            g.rotate(-.13,165,70);
            g.setColor(new Color(0xffdfc4));g.fillRoundRect(118,25,90,72,12,12);
            g.rotate(.22,165,70);
            g.setColor(Color.WHITE);g.fillRoundRect(122,19,90,78,12,12);
            g.setColor(new Color(0xdce3ed));
            g.fillRoundRect(134,31,59,5,5,5);g.fillRoundRect(134,42,42,5,5,5);
            g.rotate(-.09,165,70);
            g.setPaint(new GradientPaint(165,55,new Color(0xff9449),165,120,new Color(0xf34b17)));
            g.fillRoundRect(101,55,128,65,20,20);
            g.setStroke(new BasicStroke(5,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
            g.setColor(Color.WHITE);g.drawLine(165,101,165,74);
            g.drawLine(153,86,165,74);g.drawLine(177,86,165,74);
            g.dispose();
        }
    }
}
