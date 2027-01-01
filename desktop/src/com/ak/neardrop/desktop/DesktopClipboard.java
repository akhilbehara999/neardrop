package com.ak.neardrop.desktop;

import com.ak.neardrop.core.ClipLink;
import java.awt.*;
import java.awt.datatransfer.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;

final class DesktopClipboard implements ClipLink.Adapter {
    private final Clipboard clipboard=Toolkit.getDefaultToolkit().getSystemClipboard();
    private final Runnable finished;
    DesktopClipboard(Runnable finished){this.finished=finished;}
    public ClipLink.Item read()throws Exception{
        Transferable clip=clipboard.getContents(null);
        if(clip==null)return null;
        for(DataFlavor f:clip.getTransferDataFlavors()){
            String type=f.getHumanPresentableName().toLowerCase(Locale.ROOT);
            if(type.contains("password")||type.contains("excludeclipboard")||type.contains("sensitive"))return null;
        }
        if(clip.isDataFlavorSupported(DataFlavor.stringFlavor)){
            String text=(String)clip.getTransferData(DataFlavor.stringFlavor);
            String html=clip.isDataFlavorSupported(DataFlavor.selectionHtmlFlavor)?(String)clip.getTransferData(DataFlavor.selectionHtmlFlavor):null;
            return ClipLink.Item.text(text,html);
        }
        if(!clip.isDataFlavorSupported(DataFlavor.imageFlavor))return null;
        Image image=(Image)clip.getTransferData(DataFlavor.imageFlavor);
        int w=image.getWidth(null),h=image.getHeight(null);
        if(w<1||h<1)return null;
        double scale=Math.min(1,1024d/Math.max(w,h));
        BufferedImage png=new BufferedImage(Math.max(1,(int)(w*scale)),Math.max(1,(int)(h*scale)),BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=png.createGraphics();
        g.drawImage(image,0,0,png.getWidth(),png.getHeight(),null);g.dispose();
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();ImageIO.write(png,"png",bytes);
        return ClipLink.Item.image(bytes.toByteArray());
    }
    public void write(ClipLink.Item item)throws Exception{
        Map<DataFlavor,Object> formats=new LinkedHashMap<>();
        if(item.png!=null){
            BufferedImage image=ImageIO.read(new ByteArrayInputStream(item.png));
            if(image==null)throw new IOException("Invalid clipboard image");
            formats.put(DataFlavor.imageFlavor,image);
        }else{
            if(!item.html.isEmpty())formats.put(DataFlavor.selectionHtmlFlavor,item.html);
            formats.put(DataFlavor.stringFlavor,item.text);
        }
        clipboard.setContents(new Transferable(){
            public DataFlavor[] getTransferDataFlavors(){return formats.keySet().toArray(new DataFlavor[0]);}
            public boolean isDataFlavorSupported(DataFlavor f){return formats.containsKey(f);}
            public Object getTransferData(DataFlavor f)throws UnsupportedFlavorException{
                if(!isDataFlavorSupported(f))throw new UnsupportedFlavorException(f);
                return formats.get(f);
            }
        },null);
    }
    public void ended(){javax.swing.SwingUtilities.invokeLater(finished);}
}
