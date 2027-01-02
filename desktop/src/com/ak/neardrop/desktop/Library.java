package com.ak.neardrop.desktop;

import com.ak.neardrop.core.Previews;
import javax.swing.*;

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
    static File[] choose()throws Exception{
        String script="Add-Type -AssemblyName System.Windows.Forms;"+
            "[System.Windows.Forms.Application]::EnableVisualStyles();"+
            "$picker=New-Object System.Windows.Forms.OpenFileDialog;"+
            "$picker.AutoUpgradeEnabled=$true;$picker.Multiselect=$true;"+
            "$picker.Title='Choose files to send';"+
            "if($picker.ShowDialog() -eq 'OK'){foreach($name in $picker.FileNames){[Console]::WriteLine($name)}}";
        return launch(script).lines().filter(name->!name.isEmpty()).map(File::new).toArray(File[]::new);
    }

    // Invoke the Windows shell folder picker on an STA thread outside the EDT.
    // No user-controlled text is interpolated into the command.
    static File folder()throws Exception{
        String script=
            "$shell=New-Object -ComObject Shell.Application;"+
            "$path=$shell.BrowseForFolder(0,'Choose a folder',0x51,0);"+
            "if($path){[Console]::Write($path.Self.Path)}";
        String path=launch(script);
        if(path.isEmpty())return null;
        File folder=new File(path);
        if(!folder.isDirectory())throw new IOException("Choose a local folder");
        return folder;
    }
    private static String launch(String script)throws Exception{
        script="$ErrorActionPreference='Stop';[Console]::OutputEncoding=[Text.UTF8Encoding]::new($false);"+script;
        File ps=new File(System.getenv("SystemRoot"),"System32/WindowsPowerShell/v1.0/powershell.exe");
        Process picker=new ProcessBuilder(ps.toString(),"-NoProfile","-STA","-WindowStyle","Hidden","-Command",script)
            .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        String path=new String(picker.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
        if(picker.waitFor()!=0)throw new IOException("Windows picker unavailable");
        return path;
    }
}
