package com.ak.neardrop.desktop;

import java.awt.Rectangle;
import java.awt.Graphics2D;
import java.awt.Container;
import java.awt.Component;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

public class ExtendedDisplaySmoke {
    private static int cases;
    interface Checked { void run() throws Exception; }
    static void rejects(Checked operation) throws Exception {
        try { operation.run(); throw new AssertionError("unsafe topology accepted"); }
        catch (IOException expected) { cases++; }
    }
    static void pass(Checked operation) throws Exception { operation.run(); cases++; }
    static ExtendedDisplays.Screen screen(String name, int x,int y,int w,int h) {
        return new ExtendedDisplays.Screen(name,new Rectangle(x,y,w,h));
    }
    static void layout(Container c) {
        c.doLayout();
        for(Component child:c.getComponents()) if(child instanceof Container) layout((Container)child);
    }
    public static void main(String[] args) throws Exception {
        var primary = screen("internal", 0, 0, 1920,1080);
        var right = screen("extra",1920,0,1280,720);
        var left = screen("extra",-1200,0,1200,1600);
        var clone = screen("extra",0,0,1920,1080);
        var overlap = screen("extra",1919,0,1280,720);
        pass(() -> ExtendedDisplays.validateLayout(List.of(primary,right),"internal","extra",right.bounds));
        pass(() -> ExtendedDisplays.validateLayout(List.of(primary,left),"internal","extra",left.bounds));
        rejects(() -> ExtendedDisplays.validateLayout(List.of(primary,right),"internal","internal",primary.bounds));
        rejects(() -> ExtendedDisplays.validateLayout(List.of(primary),"internal","extra",right.bounds));
        rejects(() -> ExtendedDisplays.validateLayout(List.of(primary,clone),"internal","extra",clone.bounds));
        rejects(() -> ExtendedDisplays.validateLayout(List.of(primary,overlap),"internal","extra",overlap.bounds));
        rejects(() -> ExtendedDisplays.validateLayout(List.of(primary,right),"internal","extra",left.bounds));
        rejects(() -> ExtendedDisplays.validateLayout(List.of(right,primary),"absent","extra",right.bounds));
        rejects(() -> ExtendedDisplays.validateLayout(List.of(primary,right,right),"internal","extra",right.bounds));
        var empty = screen("extra",1920,0,0,0);
        rejects(() -> ExtendedDisplays.validateLayout(List.of(primary,empty),"internal","extra",empty.bounds));
        pass(() -> ExtendedDisplays.validateTopology(2,2,2));
        pass(() -> ExtendedDisplays.validateTopology(3,3,3));
        rejects(() -> ExtendedDisplays.validateTopology(1,1,1));
        rejects(() -> ExtendedDisplays.validateTopology(2,1,2));
        rejects(() -> ExtendedDisplays.validateTopology(3,2,2));
        rejects(() -> ExtendedDisplays.validateTopology(2,2,1));
        int[] counts=ExtendedDisplays.parseTopology("NEARDROP_DISPLAY_TOPOLOGY:2:2\r\n");
        if(counts[0]!=2||counts[1]!=2)throw new AssertionError("mismatching topology");
        cases++;
        rejects(() -> ExtendedDisplays.parseTopology("no result"));
        rejects(() -> ExtendedDisplays.parseTopology("NEARDROP_DISPLAY_TOPOLOGY:2:2\nNEARDROP_DISPLAY_TOPOLOGY:3:3"));
        rejects(() -> ExtendedDisplays.parseTopology("NEARDROP_DISPLAY_TOPOLOGY:1000:1000"));
        rejects(() -> ExtendedDisplays.parseTopology("NEARDROP_DISPLAY_TOPOLOGY:2:3"));
        rejects(() -> ExtendedDisplays.parseTopology("NEARDROP_DISPLAY_TOPOLOGY:129:128"));
        rejects(() -> ExtendedDisplays.parseTopology("NEARDROP_DISPLAY_TOPOLOGY:2:-1"));
        rejects(() -> ExtendedDisplays.parseTopology("NEARDROP_DISPLAY_TOPOLOGY:2:2:3"));
        rejects(() -> ExtendedDisplays.isDedicatedExtension(null));
        if(args.length>0) {
            SwingUtilities.invokeAndWait(()->{
                try {
                    JPanel guide = ExtendedDisplays.guidePanel();
                    JPanel page = new JPanel(new java.awt.BorderLayout());
                    page.setBackground(Design.CREAM);
                    page.setBorder(new javax.swing.border.EmptyBorder(18,18,18,18));
                    page.add(guide);
                    page.setSize(740,780);
                    layout(page);
                    BufferedImage image = new BufferedImage(740,780,BufferedImage.TYPE_INT_RGB);
                    Graphics2D g=image.createGraphics(); page.printAll(g); g.dispose();
                    ImageIO.write(image,"png",new File(args[0]));
                } catch(Exception e) { throw new IllegalStateException(e); }
            });
        }
        System.out.println("ExtendedDisplaySmoke: "+cases+" checks passed; native Windows API and physical extension pending.");
    }
}
