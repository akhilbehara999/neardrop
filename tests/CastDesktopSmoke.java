package com.ak.neardrop.desktop;
import com.ak.neardrop.core.CastSession;
import java.awt.*;
import java.awt.image.*;
import java.io.*;
import javax.imageio.*;
import javax.swing.*;
public final class CastDesktopSmoke{
    static void layout(Container c){c.doLayout();for(Component k:c.getComponents())if(k instanceof Container)layout((Container)k);}
    public static void main(String[] args)throws Exception{
        BufferedImage image=new BufferedImage(640,360,BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();g.setColor(Color.ORANGE);g.fillRect(0,0,640,360);g.dispose();
        byte[] frame=DesktopCastPanel.encode(image);BufferedImage decoded=DesktopCastPanel.decode(frame);
        if(decoded.getWidth()!=640||decoded.getHeight()!=360)throw new AssertionError("JPEG codec");
        SwingUtilities.invokeAndWait(()->{try(DesktopCastPanel p=new DesktopCastPanel(null)){
            p.setSize(1030,810);layout(p);BufferedImage screenshot=new BufferedImage(1030,810,BufferedImage.TYPE_INT_RGB);Graphics2D graphics=screenshot.createGraphics();graphics.setColor(Design.CREAM);graphics.fillRect(0,0,1030,810);p.printAll(graphics);graphics.dispose();
            if(args.length>0)ImageIO.write(screenshot,"png",new File(args[0]));
            System.out.println("CastDesktopSmoke passed: real desktop panel layout and JPEG encoder/decoder.");
        }catch(Exception e){throw new RuntimeException(e);}});
    }
}
