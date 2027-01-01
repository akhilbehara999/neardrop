package com.ak.neardrop.desktop;

import com.ak.neardrop.core.Previews;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.imageio.*;
import java.io.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.concurrent.*;

final class Library {
    static final ExecutorService images=Executors.newSingleThreadExecutor(r->{
        Thread thread=new Thread(r,"Thumbnail loader");thread.setDaemon(true);return thread;
    });
    static byte[] sample(File file,String name){
        if(!Previews.category(name).equals("Photos"))return Previews.text(file,name);
        try(javax.imageio.stream.ImageInputStream stream=ImageIO.createImageInputStream(file)){
            ImageReader reader=ImageIO.getImageReaders(stream).next();
            try{
                reader.setInput(stream);
                int edge=Math.max(reader.getWidth(0),reader.getHeight(0));
                if(edge>32768)return null;
                ImageReadParam param=reader.getDefaultReadParam();
                int step=Math.max(1,edge/128);param.setSourceSubsampling(step,step,0,0);
                BufferedImage original=reader.read(0,param);
                BufferedImage tile=new BufferedImage(64,64,BufferedImage.TYPE_INT_RGB);
                Graphics2D g=tile.createGraphics();g.drawImage(original,0,0,64,64,null);g.dispose();
                return Previews.encode(tile.getRGB(0,0,64,64,null,0,64));
            }finally{reader.dispose();}
        }catch(Exception e){return null;}
    }
    static ImageIcon icon(byte[] rgb,int size){
        BufferedImage b=new BufferedImage(64,64,BufferedImage.TYPE_INT_RGB);
        b.setRGB(0,0,64,64,Previews.decode(rgb),0,64);
        return new ImageIcon(b.getScaledInstance(size,size,Image.SCALE_SMOOTH));
    }
    static void thumbnail(File file,JLabel target,int size){
        if(!Previews.category(file.getName()).equals("Photos"))return;
        images.submit(()->{
            byte[] data=sample(file,file.getName());
            if(data!=null)SwingUtilities.invokeLater(()->target.setIcon(icon(data,size)));
        });
    }
    static File[] choose(JFrame owner){
        JFileChooser picker=new JFileChooser();
        picker.setMultiSelectionEnabled(true);
        picker.addChoosableFileFilter(new FileNameExtensionFilter("Photos","png","jpg","jpeg","webp","gif","bmp"));
        picker.addChoosableFileFilter(new FileNameExtensionFilter("Videos","mp4","mkv","avi","mov","webm"));
        picker.addChoosableFileFilter(new FileNameExtensionFilter("Documents","pdf","docx","xlsx","pptx","txt","csv","md"));
        picker.addChoosableFileFilter(new FileNameExtensionFilter("Apps and installers","msi","exe","apk","apks"));
        JPanel preview=Design.stack();preview.setPreferredSize(new Dimension(175,240));picker.setAccessory(preview);
        picker.addPropertyChangeListener(JFileChooser.SELECTED_FILES_CHANGED_PROPERTY,e->{
            File[] selected=picker.getSelectedFiles();
            preview.removeAll();
            long bytes=0;
            for(File f:selected)bytes+=f.length();
            preview.add(new JLabel(selected.length+" selected • "+String.format(java.util.Locale.ROOT,"%.2f MiB",bytes/1048576d)));
            JPanel grid=new JPanel(new GridLayout(0,2,5,5));preview.add(grid);
            for(int i=0;i<Math.min(6,selected.length);i++){
                JLabel tile=new JLabel(picker.getIcon(selected[i]));grid.add(tile);
                tile.setToolTipText(selected[i].getName());thumbnail(selected[i],tile,64);
            }
            preview.revalidate();preview.repaint();
        });
        return picker.showOpenDialog(owner)==JFileChooser.APPROVE_OPTION?picker.getSelectedFiles():new File[0];
    }
}
