package com.ak.neardrop.desktop;
import com.ak.neardrop.core.CastSession;
import com.ak.neardrop.core.Pairing;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.awt.datatransfer.StringSelection;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.imageio.*;
import javax.imageio.stream.*;
import javax.swing.*;

/** Screen-only local cast. Explicit one-time pairing and read-only viewer. */
final class DesktopCastPanel extends JPanel implements AutoCloseable{
    private final JFrame owner;
    private final JLabel status=Design.label("Same Wi-Fi or local hotspot • No recording",14,false);
    private final JTextArea code=new JTextArea(2,36);
    private final JTextArea input=new JTextArea(2,36);
    private final JComboBox<InetAddress> network=new JComboBox<>();
    private final JComboBox<GraphicsDevice> display=new JComboBox<>();
    private final JCheckBox extended=new JCheckBox("Extended monitor only");
    private final JLabel qr=new JLabel();
    private JDialog enlarged;private JPanel largeVideo;
    private final JButton listen=Design.button("Watch a screen","receive",false), send=Design.button("Share this screen","send",true),
        stop=Design.button("Stop cast","close",false),refresh=Design.button("Refresh","settings",false);
    private final AtomicReference<BufferedImage> frame=new AtomicReference<>();
    private final AtomicInteger generation=new AtomicInteger();
    private volatile boolean working;
    private volatile CastSession.Sender sender;
    private volatile CastSession.Receiver receiver;
    private final ExecutorService tasks=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"NearDrop Desktop Cast");t.setDaemon(true);return t;});
    private JPanel previewPanel(){return new JPanel(){
        @Override protected void paintComponent(Graphics g){super.paintComponent(g);BufferedImage f=frame.get();if(f==null){g.setColor(Color.LIGHT_GRAY);g.drawString("Screen preview will appear after approval",24,32);return;}
            double s=Math.min((double)getWidth()/f.getWidth(),(double)getHeight()/f.getHeight());int w=(int)(s*f.getWidth()),h=(int)(s*f.getHeight());g.drawImage(f,(getWidth()-w)/2,(getHeight()-h)/2,w,h,null);}
    };}
    private final JPanel video=previewPanel();
    private final javax.swing.Timer timer=new javax.swing.Timer(83,e->{video.repaint();if(largeVideo!=null)largeVideo.repaint();});
    DesktopCastPanel(JFrame owner){
        this.owner=owner;setOpaque(false);setLayout(new BorderLayout());
        JPanel card=Design.card(20), stack=Design.stack();
        stack.add(Design.label("Cast",42,true));stack.add(Design.label("Share your screen securely. View-only; no remote control or audio.",15,false));
        stack.add(Box.createVerticalStrut(14));stack.add(status);
        JPanel upper=new JPanel(new GridLayout(1,2,12,0));upper.setOpaque(false);
        JPanel left=Design.stack(),right=Design.stack();
        left.add(Design.label("Watch another device",20,true));left.add(Design.label("Choose the local network and share this one-time code.",13,false));
        network.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE,44));left.add(Box.createVerticalStrut(8));left.add(network);left.add(Box.createVerticalStrut(7));left.add(listen);left.add(Box.createVerticalStrut(7));left.add(qr);
        code.setLineWrap(true);code.setWrapStyleWord(false);code.setEditable(false);code.setFont(Design.font(12,false));code.setBackground(Design.WHITE);code.setForeground(Design.INK);code.setToolTipText("Your one-time code appears here");JScrollPane codeScroll=new JScrollPane(code);codeScroll.setPreferredSize(new java.awt.Dimension(280,64));codeScroll.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE,64));left.add(codeScroll);left.add(Box.createVerticalStrut(7));
        JButton copy=Design.button("Copy Cast code","code",false);copy.addActionListener(e->{if(!code.getText().isEmpty())Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(code.getText()),null);});left.add(copy);
        right.add(Design.label("Share this computer",20,true));right.add(Design.label("Paste the viewer's Cast code and verify the request.",13,false));input.setLineWrap(true);input.setFont(Design.font(12,false));input.setBackground(Design.WHITE);input.setForeground(Design.INK);input.setToolTipText("Paste one-time NDCAST1 code");JScrollPane inputScroll=new JScrollPane(input);inputScroll.setPreferredSize(new java.awt.Dimension(280,64));inputScroll.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE,64));right.add(Box.createVerticalStrut(8));right.add(inputScroll);right.add(Box.createVerticalStrut(7));JButton qrImport=Design.button("Import Cast QR image","image",false);qrImport.addActionListener(e->importQr());right.add(qrImport);right.add(Box.createVerticalStrut(7));display.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE,44));right.add(display);extended.setOpaque(false);extended.addActionListener(e->{if(extended.isSelected()){ExtendedDisplays.showSetupGuide(this);refreshDevices();setBusy(false);}});right.add(extended);right.add(Box.createVerticalStrut(6));
        JButton displaySettings=Design.button("Windows display settings","laptop",false);displaySettings.addActionListener(e->{try{ExtendedDisplays.openWindowsDisplaySettings();}catch(Exception x){status.setText("Windows display settings unavailable.");}});right.add(displaySettings);right.add(Box.createVerticalStrut(7));
        right.add(send);right.add(Design.label("Extended mode requires a separate display already recognized by Windows.",12,false));upper.add(left);upper.add(right);
        stack.add(Box.createVerticalStrut(14));stack.add(upper);stack.add(Box.createVerticalStrut(12));JPanel bottom=new JPanel(new FlowLayout(FlowLayout.LEFT));bottom.setOpaque(false);bottom.add(refresh);bottom.add(stop);JButton expand=Design.button("Open large viewer","laptop",false);expand.addActionListener(e->enlarge());bottom.add(expand);stack.add(bottom);
        video.setBackground(new Color(32,31,30));video.setPreferredSize(new Dimension(540,235));video.setMinimumSize(new Dimension(320,180));card.add(stack,BorderLayout.NORTH);card.add(video,BorderLayout.CENTER);add(card);
        network.setRenderer(new DefaultListCellRenderer(){@Override public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean s,boolean f){return super.getListCellRendererComponent(l,v instanceof InetAddress?((InetAddress)v).getHostAddress():v==null?"No local network detected":v,i,s,f);}});
        display.setRenderer(new DefaultListCellRenderer(){@Override public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean s,boolean f){if(v instanceof GraphicsDevice){GraphicsDevice gd=(GraphicsDevice)v;Rectangle r=gd.getDefaultConfiguration().getBounds();v=gd.getIDstring()+" • "+r.width+" × "+r.height;}return super.getListCellRendererComponent(l,v==null?"No display detected":v,i,s,f);}});
        refresh.addActionListener(e->{refreshDevices();setBusy(false);});listen.addActionListener(e->beginViewer());send.addActionListener(e->beginShare());stop.addActionListener(e->stop());refreshDevices();setBusy(false);
        if(owner!=null)timer.start();
    }
    private void importQr(){
        if(working)return;
        JFileChooser c=new JFileChooser();if(c.showOpenDialog(owner)!=JFileChooser.APPROVE_OPTION)return;
        File file=c.getSelectedFile();if(file==null||!file.isFile()||file.length()>15L*1024*1024){status.setText("Choose a QR image smaller than 15 MB.");return;}
        tasks.execute(()->{try(ImageInputStream stream=ImageIO.createImageInputStream(file)){
            if(stream==null)throw new IOException();Iterator<ImageReader> readers=ImageIO.getImageReaders(stream);if(!readers.hasNext())throw new IOException();ImageReader r=readers.next();
            try{r.setInput(stream,true,true);int w=r.getWidth(0),h=r.getHeight(0);if(w<1||h<1||w>8192||h>8192||(long)w*h>16_000_000)throw new IOException();
                ImageReadParam p=r.getDefaultReadParam();int sub=Math.max(1,(Math.max(w,h)+1799)/1800);p.setSourceSubsampling(sub,sub,0,0);BufferedImage img=r.read(0,p);
                int sw=img.getWidth(),sh=img.getHeight();String value=new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(sw,sh,img.getRGB(0,0,sw,sh,null,0,sw))))).getText();CastSession.parse(value);SwingUtilities.invokeLater(()->{if(!working)input.setText(value);});
            }finally{r.dispose();}
        }catch(Exception e){SwingUtilities.invokeLater(()->{if(!working)status.setText("No valid NearDrop Cast QR in that image.");});}});
    }
    private void enlarge(){
        if(owner==null||GraphicsEnvironment.isHeadless()||enlarged!=null)return;
        if(receiver==null||!receiver.active()){status.setText("Start watching a screen first.");return;}
        JDialog dialog=new JDialog(owner,"NearDrop • Screen viewer",false);enlarged=dialog;dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel panel=new JPanel(new BorderLayout());largeVideo=previewPanel();largeVideo.setBackground(new Color(32,31,30));panel.add(largeVideo,BorderLayout.CENTER);
        JPanel bar=Design.stack();JButton close=Design.button("Close viewer window","close",false),end=Design.button("Stop cast","close",true);
        close.addActionListener(e->dialog.dispose());end.addActionListener(e->stop());JPanel row=new JPanel(new FlowLayout(FlowLayout.RIGHT));row.add(close);row.add(end);bar.add(row);panel.add(bar,BorderLayout.SOUTH);dialog.setContentPane(panel);dialog.setSize(900,610);dialog.setLocationRelativeTo(owner);
        dialog.addWindowListener(new java.awt.event.WindowAdapter(){@Override public void windowClosed(java.awt.event.WindowEvent e){enlarged=null;largeVideo=null;}});dialog.setVisible(true);
    }
    private void closeLarge(){if(enlarged!=null){enlarged.dispose();enlarged=null;largeVideo=null;}}
    private void refreshDevices(){
        network.removeAllItems();for(InetAddress a:CastSession.localAddresses())network.addItem(a);
        display.removeAllItems();if(!GraphicsEnvironment.isHeadless())for(GraphicsDevice d:GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())display.addItem(d);
    }
    private void setBusy(boolean busy){working=busy;send.setEnabled(!busy&&display.getItemCount()>0);listen.setEnabled(!busy&&network.getItemCount()>0);stop.setEnabled(busy);refresh.setEnabled(!busy);display.setEnabled(!busy);network.setEnabled(!busy);extended.setEnabled(!busy);}
    private void update(int token,Runnable r){SwingUtilities.invokeLater(()->{if(generation.get()==token)r.run();});}
    private void beginViewer(){
        InetAddress address=(InetAddress)network.getSelectedItem();if(address==null){status.setText("Connect to the same local network first.");return;}
        int token=generation.incrementAndGet();setBusy(true);status.setText("Preparing viewer…");frame.set(null);
        tasks.execute(()->{
            try{
                CastSession.Receiver r=CastSession.listen(address,new CastSession.Viewer(){
                    public boolean approve(String request)throws InterruptedException{
                        CompletableFuture<Boolean> result=new CompletableFuture<>();
                        update(token,()->{JOptionPane p=new JOptionPane("Compare this 8-digit code with the sender: "+request+"\nOnly accept if it matches. No recording or remote control.",JOptionPane.QUESTION_MESSAGE,JOptionPane.YES_NO_OPTION);
                            JDialog d=p.createDialog(owner,"Accept screen cast?");d.setModalityType(Dialog.ModalityType.MODELESS);
                            p.addPropertyChangeListener(JOptionPane.VALUE_PROPERTY,e->{Object v=p.getValue();if(v instanceof Integer){result.complete((Integer)v==JOptionPane.YES_OPTION);d.dispose();}});
                            d.addWindowListener(new java.awt.event.WindowAdapter(){@Override public void windowClosing(java.awt.event.WindowEvent e){result.complete(false);}});
                            javax.swing.Timer timeout=new javax.swing.Timer(75000,e->{result.complete(false);d.dispose();});timeout.setRepeats(false);timeout.start();d.setVisible(true);
                            result.whenComplete((v,x)->SwingUtilities.invokeLater(()->{timeout.stop();d.dispose();}));});
                        try{return result.get(75,TimeUnit.SECONDS);}catch(TimeoutException|ExecutionException e){return false;}finally{result.complete(false);}
                    }
                    public void frame(byte[] jpeg)throws IOException{BufferedImage img=decode(jpeg);if(generation.get()==token)frame.set(img);}
                    public void status(String message){update(token,()->{status.setText(message);if(message.startsWith("Cast ended"))finishViewer(token);else if(message.startsWith("Connected")){code.setText("");qr.setIcon(null);}});}
                });
                receiver=r;if(generation.get()!=token){r.close();receiver=null;return;}
                String value=CastSession.code(r.pairing());update(token,()->{code.setText(value);qr.setIcon(makeQr(value));status.setText("Waiting for sender • expires in 5 minutes");});
            }catch(Exception e){update(token,()->{status.setText("Could not open the local Cast viewer.");setBusy(false);});}
        });
    }
    private void finishViewer(int token){if(generation.get()!=token)return;generation.incrementAndGet();receiver=null;frame.set(null);closeLarge();code.setText("");qr.setIcon(null);setBusy(false);}
    private void beginShare(){
        GraphicsDevice selected=(GraphicsDevice)display.getSelectedItem();if(selected==null){status.setText("No screen is available for capture.");return;}
        Pairing p;try{p=CastSession.parse(input.getText());}catch(Exception e){status.setText(e.getMessage());return;}
        if(JOptionPane.showConfirmDialog(owner,"Share this screen with the device using the pairing code?\nEverything visible on this monitor may be shown. No audio.","Share screen",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        boolean extension=extended.isSelected();int token=generation.incrementAndGet();String request=CastSession.newRequestCode();setBusy(true);frame.set(null);status.setText("Waiting for viewer • match this code: "+request);
        input.setText("");
        tasks.execute(()->{
            try(CastSession.Sender s=new CastSession.Sender(p,request)){
                sender=s;if(generation.get()!=token)return;
                if(extension)ExtendedDisplays.isDedicatedExtension(selected);
                s.connect();if(generation.get()!=token)return;
                Robot robot=new Robot(selected);Rectangle bounds=selected.getDefaultConfiguration().getBounds();update(token,()->status.setText("Sharing screen • click Stop cast to end"));
                while(s.active()&&generation.get()==token){
                    long start=System.nanoTime();if(extension)ExtendedDisplays.assertStillDedicated(selected);
                    if(!bounds.equals(selected.getDefaultConfiguration().getBounds()))throw new IOException("Screen layout changed");
                    BufferedImage shot=robot.createScreenCapture(bounds);
                    double scale=Math.min(1d,(double)CastSession.MAX_EDGE/Math.max(shot.getWidth(),shot.getHeight()));
                    BufferedImage out=new BufferedImage(Math.max(1,(int)(shot.getWidth()*scale)),Math.max(1,(int)(shot.getHeight()*scale)),BufferedImage.TYPE_INT_RGB);
                    Graphics2D g=out.createGraphics();g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);g.drawImage(shot,0,0,out.getWidth(),out.getHeight(),null);g.dispose();shot.flush();
                    s.sendFrame(encode(out));out.flush();
                    long delay=CastSession.FRAME_INTERVAL_MS-TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);if(delay>0)Thread.sleep(delay);
                }
            }catch(Exception e){update(token,()->status.setText(extension?"Extended cast stopped • verify independent secondary display in Windows.":"Cast stopped • check receiver, network and selected display."));}
            finally{sender=null;update(token,()->{setBusy(false);if(status.getText().startsWith("Sharing")||status.getText().startsWith("Waiting"))status.setText("Cast ended");});}
        });
    }
    static byte[] encode(BufferedImage img)throws IOException{
        ImageWriter w=ImageIO.getImageWritersByFormatName("jpeg").next();
        try{ByteArrayOutputStream data=new ByteArrayOutputStream();try(ImageOutputStream out=new MemoryCacheImageOutputStream(data)){
            w.setOutput(out);ImageWriteParam p=w.getDefaultWriteParam();p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);p.setCompressionQuality(.62f);w.write(null,new IIOImage(img,null,null),p);out.flush();
            }byte[] b=data.toByteArray();CastSession.jpegDimensions(b);return b;
        }finally{w.dispose();}
    }
    static BufferedImage decode(byte[] jpeg)throws IOException{
        int[] dims=CastSession.jpegDimensions(jpeg);ImageReader reader=ImageIO.getImageReadersByFormatName("jpeg").next();
        try(ImageInputStream in=new MemoryCacheImageInputStream(new ByteArrayInputStream(jpeg))){
            reader.setInput(in,true,true);if(reader.getWidth(0)!=dims[0]||reader.getHeight(0)!=dims[1])throw new IOException("Invalid image dimensions");BufferedImage result=reader.read(0);if(result==null)throw new IOException("Invalid image");return result;
        }finally{reader.dispose();}
    }
    private static ImageIcon makeQr(String value){try{BitMatrix m=new QRCodeWriter().encode(value,BarcodeFormat.QR_CODE,188,188);BufferedImage b=new BufferedImage(188,188,BufferedImage.TYPE_INT_RGB);for(int y=0;y<188;y++)for(int x=0;x<188;x++)b.setRGB(x,y,m.get(x,y)?0xff000000:0xffffffff);return new ImageIcon(b);}catch(Exception e){return null;}}
    void stop(){
        generation.incrementAndGet();CastSession.Sender s=sender;if(s!=null)s.close();CastSession.Receiver r=receiver;if(r!=null)r.close();receiver=null;
        frame.set(null);closeLarge();code.setText("");qr.setIcon(null);status.setText("Cast ended");setBusy(false);
    }
    @Override public void close(){stop();timer.stop();tasks.shutdownNow();}
}
