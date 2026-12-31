package com.ak.neardrop.desktop;

import com.ak.neardrop.core.Pairing;
import com.ak.neardrop.core.TransferEngine;
import com.google.zxing.*;
import com.google.zxing.common.*;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.Dimension;
import java.awt.datatransfer.StringSelection;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public final class NearDrop {
    private static final Color INK = Design.INK, MUTED = Design.MUTED,
        PAPER = Design.CREAM, WHITE = Color.WHITE, MINT = Design.TEAL,
        LIGHT = Design.MINT;
    private final JFrame frame;
    private final JPanel rootPanel;
    private final CardLayout pages = new CardLayout() {
        @Override public Dimension preferredLayoutSize(Container parent) {
            for(Component c:parent.getComponents())if(c.isVisible())return c.getPreferredSize();
            return super.preferredLayoutSize(parent);
        }
    };
    private final JPanel page = new JPanel(pages);
    private final JLabel status = new JLabel("Ready on your local network");
    private final JTextArea receipt = new JTextArea(2, 36);
    private final JProgressBar progress = new JProgressBar(0, 1000);
    private final JLabel speed = new JLabel("No active transfer"), qr = new JLabel("Start receiving to create a QR code", SwingConstants.CENTER);
    private final JTextArea pairInput = new JTextArea(2, 28), pairOutput = new JTextArea(2, 28);
    private final JPanel fileRows=Design.stack();
    private final Map<String,JButton> navItems=new LinkedHashMap<>();
    private final JLabel networkStatus=label("Checking local network",13,true),
        pairState=label("No device paired",16,true), pairDetail=label("Import a QR or paste a code to begin.",12,false),
        settingsFolder=label("",13,false);
    private final JLabel filesLabel = new JLabel("No files selected"), directoryLabel = new JLabel();
    private final JButton send = Design.button("Start transfer","plane",true), pickFiles = Design.button("Browse files","folder",false),
        start = Design.button("Start receiving","receive",true), copy = Design.button("Copy pairing code","code",false),
        stop = Design.button("Stop receiving","close",false), folder = Design.button("Choose folder","folder",false),
        cancel = Design.button("Cancel","close",false), importQr = Design.button("Import QR image","image",false);
    private final JButton pasteCode=Design.button("Paste pairing code","code",false);
    private final JComboBox<NetworkChoice> addresses = new JComboBox<>();
    private final List<File> files = new ArrayList<>();
    private volatile TransferEngine.Receiver receiver;
    private volatile AtomicBoolean sending;
    private File directory = new File(System.getProperty("user.home"), "Downloads");
    private volatile int nextFile = 0;
    private String previousPair = "";
    private long lastTime, lastBytes;
    private String currentFile = "";
    private boolean busyReceiver;
    private boolean receiveActive;
    private NearDrop(boolean preview) {
        frame=preview?null:new JFrame("NearDrop 0.2.0");
        if (!directory.isDirectory()) directory = new File(System.getProperty("user.home"));
        if(frame!=null) { frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() { @Override public void windowClosing(WindowEvent e) {
            if (sending != null) sending.set(true);
            closeReceiver();
            frame.dispose();
            System.exit(0);
        }}); }
        JPanel main=new JPanel(new BorderLayout());rootPanel=main;main.setBackground(PAPER);
        JPanel sidebar=Design.stack();sidebar.setOpaque(true);sidebar.setBackground(WHITE);sidebar.setBorder(new EmptyBorder(25,15,20,15));sidebar.setPreferredSize(new Dimension(240,600));
        JLabel brand=new JLabel("NearDrop",new Design.Symbol("brand",MINT,40),SwingConstants.LEFT);brand.setFont(Design.font(24,true));brand.setForeground(INK);brand.setIconTextGap(12);sidebar.add(brand);sidebar.add(Box.createVerticalStrut(38));
        String[][] nav={{"Home","home"},{"Send","send"},{"Receive","receive"},{"Transfers","transfer"},{"Settings","settings"}};
        for(String[] n:nav){JButton btn=Design.nav(n[0],n[1]);String name=n[0].toLowerCase(Locale.ROOT);navItems.put(name,btn);btn.addActionListener(e->go(name));sidebar.add(btn);sidebar.add(Box.createVerticalStrut(9));}
        sidebar.add(Box.createVerticalGlue());JSeparator sep=new JSeparator();sep.setMaximumSize(new Dimension(Integer.MAX_VALUE,1));sidebar.add(sep);sidebar.add(Box.createVerticalStrut(14));sidebar.add(networkStatus);sidebar.add(label("Offline sharing  ·  v0.2.0",12,false));
        main.add(sidebar,BorderLayout.WEST);
        JPanel work=new JPanel(new BorderLayout(8,8));work.setOpaque(false);work.setBorder(new EmptyBorder(10,10,10,10));
        page.setOpaque(false);page.add(homePage(),"home");page.add(sendPage(),"send");page.add(receivePage(),"receive");page.add(transfersPage(),"transfers");page.add(settingsPage(),"settings");
        JScrollPane viewport=new JScrollPane(page);viewport.setBorder(null);viewport.getViewport().setBackground(PAPER);viewport.getVerticalScrollBar().setUnitIncrement(18);
        work.add(viewport,BorderLayout.CENTER);
        JPanel footer=Design.card(10);JPanel f=Design.stack();f.add(status);progress.setForeground(MINT);progress.setStringPainted(true);progress.setPreferredSize(new Dimension(0,14));progress.setMaximumSize(new Dimension(Integer.MAX_VALUE,14));f.add(Box.createVerticalStrut(6));f.add(progress);f.add(Box.createVerticalStrut(4));f.add(row(speed,cancel));footer.add(f);work.add(footer,BorderLayout.SOUTH);
        main.add(work,BorderLayout.CENTER);
        if(frame!=null){frame.setContentPane(main);frame.setMinimumSize(new Dimension(960,650));frame.setSize(1380,880);frame.setLocationRelativeTo(null);}
        go("send");
        refreshAddresses(); cancel.setEnabled(false); copy.setEnabled(false); stop.setEnabled(false);
        directoryLabel.setText(directory.getAbsolutePath());settingsFolder.setText(directory.getAbsolutePath());
        pairOutput.setEditable(false);
        cancel.addActionListener(e -> { if (sending != null) { sending.set(true); status.setText("Cancelling securely…"); } });
        if(frame!=null)frame.setVisible(true);
    }
    private void go(String name){pages.show(page,name);for(Map.Entry<String,JButton> e:navItems.entrySet())e.getValue().setSelected(e.getKey().equals(name));page.revalidate();page.repaint();}
    private JPanel title(String heading,String sub){JPanel p=Design.stack();p.add(label(heading,34,true));p.add(Box.createVerticalStrut(4));p.add(label(sub,16,false));return p;}
    private JPanel homePage(){
        JPanel p=Design.card(26);p.add(title("Share without limits.","Move files between nearby devices, without cloud storage."),BorderLayout.NORTH);
        JPanel body=Design.stack();body.add(Box.createVerticalStrut(20));Design.DropIllustration art=new Design.DropIllustration();body.add(art);
        body.add(Box.createVerticalStrut(20));JButton a=Design.button("Send files","send",true),b=Design.button("Receive files","receive",false);a.addActionListener(e->go("send"));b.addActionListener(e->go("receive"));body.add(row(a,b));
        body.add(Box.createVerticalStrut(18));body.add(label("1. Connect both devices to the same Wi-Fi or phone hotspot.",15,false));body.add(Box.createVerticalStrut(8));body.add(label("2. Start Receive on one device, then scan or copy its QR.",15,false));body.add(Box.createVerticalStrut(8));body.add(label("3. Choose files and approve the incoming transfer.",15,false));p.add(body);return p;
    }
    private JPanel transfersPage(){
        JPanel p=Design.card(26);p.add(title("Transfers","Verified receipts from this app session."),BorderLayout.NORTH);
        receipt.setEditable(false);receipt.setLineWrap(true);receipt.setWrapStyleWord(true);receipt.setFont(Design.font(15,false));receipt.setForeground(INK);
        JScrollPane sc=new JScrollPane(receipt);sc.setBorder(BorderFactory.createLineBorder(Design.LINE));p.add(sc);
        JPanel bottom=Design.stack();bottom.add(label("Only files confirmed by the receiver appear here.",13,false));p.add(bottom,BorderLayout.SOUTH);return p;
    }
    private JPanel settingsPage(){
        JPanel p=Design.card(26);p.add(title("Settings","Your device, your files."),BorderLayout.NORTH);
        JPanel list=Design.stack();list.add(label("Receive destination",19,true));list.add(Box.createVerticalStrut(8));list.add(settingsFolder);list.add(Box.createVerticalStrut(10));JButton change=Design.button("Choose folder","folder",false);change.addActionListener(e->chooseDirectory());list.add(change);list.add(Box.createVerticalStrut(25));list.add(label("Connection",19,true));list.add(label("Local Wi-Fi or hotspot only. No account or internet is required.",14,false));list.add(Box.createVerticalStrut(20));list.add(label("Security",19,true));list.add(label("Temporary QR pairing, encrypted TLS and verified file integrity.",14,false));list.add(Box.createVerticalStrut(20));list.add(label("NearDrop 0.2.0",16,true));p.add(list);return p;
    }
    private JPanel sendPage() {
        JPanel outer=new JPanel(new BorderLayout(8,0));outer.setOpaque(false);
        JPanel main=Design.card(23);main.add(title("Send files","Share directly, without internet."),BorderLayout.NORTH);
        JPanel drop=new JPanel(new GridBagLayout()){
            @Override protected void paintComponent(Graphics raw){Graphics2D g=(Graphics2D)raw.create();Design.aa(g);g.setColor(Design.PALE);g.fillRoundRect(0,0,getWidth()-1,getHeight()-1,22,22);g.setColor(new Color(147,204,193));g.setStroke(new BasicStroke(1.5f,0,0,10,new float[]{8,5},0));g.drawRoundRect(1,1,getWidth()-3,getHeight()-3,20,20);g.dispose();super.paintComponent(raw);}
        };drop.setOpaque(false);drop.setPreferredSize(new Dimension(410,310));drop.setMinimumSize(new Dimension(290,250));
        JPanel content=Design.stack();Design.DropIllustration illustration=new Design.DropIllustration();illustration.setAlignmentX(Component.CENTER_ALIGNMENT);JLabel here=label("Drop files here",25,true);here.setAlignmentX(Component.CENTER_ALIGNMENT);JLabel or=label("or",15,false);or.setAlignmentX(Component.CENTER_ALIGNMENT);
        content.add(illustration);content.add(here);content.add(Box.createVerticalStrut(4));content.add(or);content.add(Box.createVerticalStrut(10));content.add(pickFiles);illustration.setAlignmentX(Component.CENTER_ALIGNMENT);here.setAlignmentX(Component.CENTER_ALIGNMENT);or.setAlignmentX(Component.CENTER_ALIGNMENT);pickFiles.setAlignmentX(Component.CENTER_ALIGNMENT);drop.add(content);
        javax.swing.TransferHandler handler=new javax.swing.TransferHandler(){
            @Override public boolean canImport(TransferSupport support){return sending==null && support.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor);}
            @Override public boolean importData(TransferSupport support){if(!canImport(support))return false;try{
                List<?> incoming=(List<?>)support.getTransferable().getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor);List<File> newFiles=new ArrayList<>();for(Object item:incoming)if(item instanceof File)newFiles.add((File)item);addFiles(newFiles);return true;
            }catch(Exception e){return false;}}
        };drop.setTransferHandler(handler);main.setTransferHandler(handler);
        JPanel body=new JPanel(new BorderLayout(0,14));body.setOpaque(false);body.add(drop,BorderLayout.NORTH);
        JScrollPane list=new JScrollPane(fileRows);list.setBorder(BorderFactory.createLineBorder(Design.LINE));list.getViewport().setBackground(WHITE);list.setPreferredSize(new Dimension(0,130));body.add(list,BorderLayout.CENTER);main.add(body);
        JPanel footer=new JPanel(new BorderLayout(12,0));footer.setOpaque(false);filesLabel.setFont(Design.font(15,false));footer.add(filesLabel,BorderLayout.CENTER);footer.add(send,BorderLayout.EAST);main.add(footer,BorderLayout.SOUTH);
        JPanel pair=Design.card(24);pair.setPreferredSize(new Dimension(320,600));JPanel pc=Design.stack();pc.add(label("Connect a device",27,true));pc.add(Box.createVerticalStrut(8));pc.add(label("Open Receive on your other device.",14,false));pc.add(Box.createVerticalStrut(25));
        importQr.setHorizontalAlignment(SwingConstants.LEFT);pasteCode.setHorizontalAlignment(SwingConstants.LEFT);importQr.setMaximumSize(new Dimension(Integer.MAX_VALUE,64));pasteCode.setMaximumSize(new Dimension(Integer.MAX_VALUE,64));pc.add(importQr);pc.add(Box.createVerticalStrut(12));pc.add(pasteCode);
        pc.add(Box.createVerticalStrut(22));JPanel state=Design.card(14);JPanel st=Design.stack();st.add(pairState);st.add(Box.createVerticalStrut(4));st.add(pairDetail);state.add(new JLabel(new Design.Symbol("phone",MINT,30)),BorderLayout.WEST);state.add(st);state.setMaximumSize(new Dimension(Integer.MAX_VALUE,110));pc.add(state);
        pc.add(Box.createVerticalStrut(25));pc.add(label("LOCAL CONNECTION",11,true));pc.add(Box.createVerticalStrut(6));pc.add(label("Wi-Fi or mobile hotspot.",13,false));pc.add(label("No internet necessary.",13,false));pair.add(pc);
        outer.add(main,BorderLayout.CENTER);outer.add(pair,BorderLayout.EAST);
        pickFiles.addActionListener(e->{JFileChooser c=new JFileChooser();c.setMultiSelectionEnabled(true);if(c.showOpenDialog(frame)==JFileChooser.APPROVE_OPTION)addFiles(Arrays.asList(c.getSelectedFiles()));});
        pasteCode.addActionListener(e->{
            JTextArea input=new JTextArea(pairInput.getText(),4,32);input.setLineWrap(true);input.setWrapStyleWord(false);input.setFont(Design.font(13,false));
            if(JOptionPane.showConfirmDialog(frame,new JScrollPane(input),"Paste NearDrop pairing code",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION){
                try{setPair(input.getText().trim());}catch(Exception ex){error("Enter a valid NearDrop pairing code.");}
            }
        });
        importQr.addActionListener(e->{JFileChooser c=new JFileChooser();if(c.showOpenDialog(frame)==JFileChooser.APPROVE_OPTION)try{
            BufferedImage image=ImageIO.read(c.getSelectedFile());if(image==null||(long)image.getWidth()*image.getHeight()>25_000_000)throw new IOException();
            int[] rgb=image.getRGB(0,0,image.getWidth(),image.getHeight(),null,0,image.getWidth());
            String decoded=new com.google.zxing.qrcode.QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(image.getWidth(),image.getHeight(),rgb)))).getText();setPair(decoded);
        }catch(Exception ex){error("Could not read a NearDrop pairing QR. Paste its code instead.");}});
        send.addActionListener(e->sendFiles());updateFiles();return outer;
    }
    private void setPair(String code){Pairing pairing=Pairing.parse(code);pairInput.setText(pairing.encode());pairState.setText("Device code ready");pairDetail.setText(pairing.host+" · verified when sending");status.setText("Pairing code accepted. Start transfer to connect.");}
    private void addFiles(Collection<File> candidates){
        if(sending!=null)return;boolean added=false;
        for(File f:candidates)if(f.isFile()&&f.canRead()&&!files.contains(f)){files.add(f);added=true;}
        if(!added){status.setText("No new readable files selected.");return;}nextFile=0;send.setText("Start transfer");updateFiles();
    }
    private void updateFiles(){
        fileRows.removeAll();long total=0;
        if(files.isEmpty()){JLabel hint=label("No files selected. Drop or browse to begin.",14,false);hint.setBorder(new EmptyBorder(18,16,18,16));fileRows.add(hint);}
        for(File f:files){total+=f.length();JPanel row=new JPanel(new BorderLayout(10,0));row.setBackground(WHITE);row.setBorder(new EmptyBorder(5,12,5,8));
            JLabel name=new JLabel(f.getName(),new Design.Symbol("file",MINT,28),SwingConstants.LEFT);name.setForeground(INK);name.setFont(Design.font(14,true));name.setToolTipText(f.getAbsolutePath());row.add(name);
            JPanel end=new JPanel(new FlowLayout(FlowLayout.RIGHT,8,0));end.setOpaque(false);end.add(label(formatBytes(f.length()),13,false));
            JButton remove=Design.button("","close",false);remove.setToolTipText("Remove "+f.getName());remove.setEnabled(sending==null);remove.addActionListener(e->{if(sending==null){files.remove(f);nextFile=0;send.setText("Start transfer");updateFiles();}});end.add(remove);row.add(end,BorderLayout.EAST);row.setMaximumSize(new Dimension(Integer.MAX_VALUE,56));fileRows.add(row);fileRows.add(new JSeparator());
        }
        filesLabel.setText(files.size()+" files · "+formatBytes(total));fileRows.revalidate();fileRows.repaint();
    }
    private void chooseDirectory(){
        if(receiver!=null||busyReceiver){error("Stop receiving before changing the destination.");return;}
        JFileChooser c=new JFileChooser(directory);c.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if(c.showOpenDialog(frame)==JFileChooser.APPROVE_OPTION){directory=c.getSelectedFile();directoryLabel.setText(directory.getAbsolutePath());settingsFolder.setText(directory.getAbsolutePath());}
    }
    private JPanel receivePage() {
        JPanel outer=new JPanel(new BorderLayout(8,0));outer.setOpaque(false);
        JPanel main=Design.card(24);main.add(title("Receive files","Ready to receive from nearby devices."),BorderLayout.NORTH);
        JPanel qrBody=Design.stack();qrBody.add(Box.createVerticalStrut(26));
        JPanel qrHolder=Design.card(12);qrHolder.setPreferredSize(new Dimension(295,295));qrHolder.setMaximumSize(new Dimension(295,295));
        qr.setPreferredSize(new Dimension(254,254));qr.setText("<html><center>Start receiving<br>to create a QR code</center></html>");qr.setForeground(MUTED);qr.setFont(Design.font(15,true));qrHolder.add(qr);qrBody.add(qrHolder);qrHolder.setAlignmentX(Component.CENTER_ALIGNMENT);
        qrBody.add(Box.createVerticalStrut(16));JLabel scan=label("Scan with NearDrop on your sending device",17,true);qrBody.add(scan);scan.setAlignmentX(Component.CENTER_ALIGNMENT);
        JLabel desc=label("Or copy the temporary pairing code below.",13,false);qrBody.add(desc);desc.setAlignmentX(Component.CENTER_ALIGNMENT);qrBody.add(Box.createVerticalStrut(20));
        qrBody.add(label("PAIRING CODE",12,true));JScrollPane code=wrap(pairOutput);code.setPreferredSize(new Dimension(0,62));code.setMaximumSize(new Dimension(Integer.MAX_VALUE,62));qrBody.add(code);qrBody.add(Box.createVerticalStrut(8));qrBody.add(copy);copy.setAlignmentX(Component.CENTER_ALIGNMENT);
        main.add(qrBody);JPanel tools=Design.card(24);tools.setPreferredSize(new Dimension(320,600));JPanel list=Design.stack();list.add(label("Receive settings",24,true));list.add(Box.createVerticalStrut(22));list.add(label("NETWORK",12,true));
        list.add(Box.createVerticalStrut(8));addresses.setFont(Design.font(13,false));addresses.setMaximumSize(new Dimension(Integer.MAX_VALUE,46));addresses.setPreferredSize(new Dimension(270,46));list.add(addresses);
        JButton refresh=Design.button("Refresh network","transfer",false);refresh.addActionListener(e->{if(receiver==null&&!busyReceiver)refreshAddresses();});list.add(Box.createVerticalStrut(8));list.add(refresh);
        list.add(Box.createVerticalStrut(25));list.add(label("DESTINATION",12,true));list.add(Box.createVerticalStrut(8));directoryLabel.setFont(Design.font(12,false));list.add(directoryLabel);
        list.add(Box.createVerticalStrut(8));list.add(folder);
        list.add(Box.createVerticalStrut(25));start.setMaximumSize(new Dimension(Integer.MAX_VALUE,52));stop.setMaximumSize(new Dimension(Integer.MAX_VALUE,52));list.add(start);list.add(Box.createVerticalStrut(10));list.add(stop);list.add(Box.createVerticalStrut(24));
        list.add(label("You approve new incoming files.",13,false));list.add(label("The pairing is temporary.",13,false));tools.add(list);
        outer.add(main,BorderLayout.CENTER);outer.add(tools,BorderLayout.EAST);
        folder.addActionListener(e -> chooseDirectory());
        start.addActionListener(e -> startReceiving());
        stop.addActionListener(e -> { closeReceiver(); receivingButtons(false); status.setText("Receiving stopped."); });
        copy.addActionListener(e -> {Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(pairOutput.getText()),null);status.setText("Pairing code copied. Share only with your sending device.");});
        return outer;
    }
    private void sendFiles() {
        if (sending != null || receiveActive || busyReceiver) { error("Finish the current operation first."); return; }
        if (files.isEmpty()) { error("Choose at least one file."); return; }
        final String code = pairInput.getText().trim();
        final Pairing pair;
        try { pair = Pairing.parse(code); } catch (Exception e) { error("Enter a valid NearDrop pairing code."); return; }
        if (!code.equals(previousPair) || nextFile >= files.size()) { previousPair=code; nextFile=0; }
        List<File> list = new ArrayList<>(files);
        AtomicBoolean flag = new AtomicBoolean(false); sending=flag;
        setSending(true); resetProgress();pairState.setText("Connecting…");pairDetail.setText("TLS verification and approval pending.");
        new Thread(() -> {
            try {
                for (; nextFile < list.size(); nextFile++) {
                    if (flag.get()) throw new InterruptedIOException("Cancelled");
                    File file=list.get(nextFile);
                    TransferEngine.send(pair,file,file.getName(),listener(false),flag);
                    onUi(() -> append("Sent · " + file.getName() + " (receipt confirmed)"));
                }
                onUi(() -> { status.setText("All files sent."); send.setText("Send again");pairState.setText("Transfer verified");pairDetail.setText("Receiver confirmed file integrity."); });
            } catch(Exception e) {
                onUi(() -> { status.setText(flag.get() ? "Cancelled. Retry can resume verified chunks." :
                    "Transfer interrupted. Check the other device and retry."); send.setText("Retry / resume");pairState.setText("Connection ended");pairDetail.setText("Retry with the same device code."); });
            } finally { sending=null; onUi(() -> setSending(false)); }
        },"neardrop-send").start();
    }
    private void startReceiving() {
        if (busyReceiver || receiver != null || sending != null) return;
        NetworkChoice picked=(NetworkChoice)addresses.getSelectedItem();
        if(picked==null){ error("Connect to Wi-Fi or a hotspot and refresh the network list."); return; }
        if (!directory.exists() && !directory.mkdirs()) { error("Cannot create destination folder."); return; }
        if (!directory.isDirectory() || !directory.canWrite()) { error("Choose a writable folder."); return; }
        busyReceiver=true; send.setEnabled(false); start.setEnabled(false); folder.setEnabled(false); addresses.setEnabled(false);
        new Thread(() -> {
            try {
                TransferEngine.Receiver r=TransferEngine.listen(picked.address,directory,listener(true));
                String code=r.pairing().encode();
                ImageIcon icon;
                try { icon=qrImage(code); } catch(Exception e) { icon=null; }
                receiver=r;
                ImageIcon image=icon;
                onUi(() -> { busyReceiver=false; receivingButtons(true); pairOutput.setText(code);
                    qr.setText(image==null ? "Copy the pairing code below" : ""); qr.setIcon(image);
                    status.setText("Ready to receive. Accept incoming files when prompted."); });
            } catch (Exception e) {
                onUi(() -> { busyReceiver=false; receivingButtons(false); error("Could not start receiving. Check your local network."); });
            }
        },"neardrop-listen").start();
    }
    private void closeReceiver() {
        TransferEngine.Receiver r=receiver; receiver=null;
        if(r!=null) try{r.close();} catch(Exception ignored){}
    }
    private void receivingButtons(boolean active) {
        receiveActive=active; stop.setEnabled(active); copy.setEnabled(active); start.setEnabled(!active);
        folder.setEnabled(!active); addresses.setEnabled(!active); send.setEnabled(!active && sending==null);
        if(!active){ qr.setIcon(null); qr.setText("<html><center>Start receiving<br>to create a QR code</center></html>"); pairOutput.setText(""); }
    }
    private void setSending(boolean active){ send.setEnabled(!active && !receiveActive); pickFiles.setEnabled(!active);
        pairInput.setEditable(!active); importQr.setEnabled(!active);pasteCode.setEnabled(!active);updateFiles(); cancel.setEnabled(active); start.setEnabled(!active && !receiveActive); }
    private TransferEngine.Listener listener(boolean incoming) {
        return new TransferEngine.Listener(){
            public boolean accept(String name,long bytes) {
                if(!incoming)return true;
                final AtomicBoolean accepted=new AtomicBoolean();
                Runnable ask = () -> { if(receiver!=null || busyReceiver) {
                    accepted.set(JOptionPane.showConfirmDialog(frame,
                        "Receive "+name+" ("+formatBytes(bytes)+") into "+directory+"?",
                        "Incoming file",JOptionPane.YES_NO_OPTION,JOptionPane.QUESTION_MESSAGE)==JOptionPane.YES_OPTION);
                    if(accepted.get()){resetProgress();go("receive");status.setText("Accepted · "+name);}
                }};
                try { if(SwingUtilities.isEventDispatchThread()) ask.run(); else SwingUtilities.invokeAndWait(ask); }
                catch(Exception ignored){ return false; }
                return accepted.get();
            }
            public void progress(String name,long done,long total){ onUi(() -> displayProgress(name,done,total)); }
            public void completed(String name,File file){ if(incoming)onUi(() -> append("Received · "+name+" → "+file.getAbsolutePath())); }
            public void status(String message){ onUi(() -> {status.setText(message); if(incoming && message.startsWith("Pairing expired")){ receiver=null; receivingButtons(false); }}); }
        };
    }
    private void resetProgress(){ progress.setValue(0); currentFile="";lastBytes=0;lastTime=0;speed.setText("Preparing…"); }
    private void displayProgress(String name,long done,long total){
        long now=System.nanoTime();
        if(!name.equals(currentFile) || done<lastBytes) { currentFile=name;lastTime=now;lastBytes=done; }
        if(total>0) progress.setValue((int)Math.min(1000,done*1000.0/total)); else if(done==total)progress.setValue(1000);
        if(now-lastTime>300_000_000L || done==total) {
            double rate=(done-lastBytes)*1e9/Math.max(1,now-lastTime);
            speed.setText(name+" · "+formatBytes(done)+" / "+formatBytes(total)+" · "+formatBytes((long)rate)+"/s");
            lastBytes=done;lastTime=now;
        }
    }
    private void append(String text){ receipt.append(text+"\n");receipt.setCaretPosition(receipt.getDocument().getLength()); }
    private void refreshAddresses(){
        addresses.removeAllItems();
        List<NetworkChoice> all=new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces=NetworkInterface.getNetworkInterfaces();
            if(interfaces!=null) while(interfaces.hasMoreElements()){
                NetworkInterface n=interfaces.nextElement();
                if(!n.isUp() || n.isLoopback())continue;
                for(InetAddress a:Collections.list(n.getInetAddresses()))if(a instanceof Inet4Address && Pairing.isLocalAddress(a) && !a.isLoopbackAddress())
                    all.add(new NetworkChoice(n.getDisplayName(),a));
            }
        }catch(SocketException ignored){}
        all.sort(Comparator.comparing((NetworkChoice n)->!n.address.isSiteLocalAddress()).thenComparing(n->n.name));
        for(NetworkChoice n:all)addresses.addItem(n);
        networkStatus.setText(all.isEmpty()?"○  No local network":"●  Local network available");networkStatus.setForeground(all.isEmpty()?MUTED:MINT);if(all.isEmpty())status.setText("Connect Wi-Fi or hotspot to receive files.");
    }
    static ImageIcon qrImage(String code)throws WriterException{
        Map<EncodeHintType,Object> hints=new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.ERROR_CORRECTION,ErrorCorrectionLevel.M);hints.put(EncodeHintType.MARGIN,4);
        BitMatrix matrix=new QRCodeWriter().encode(code,BarcodeFormat.QR_CODE,220,220,hints);
        BufferedImage image=new BufferedImage(matrix.getWidth(),matrix.getHeight(),BufferedImage.TYPE_INT_RGB);
        for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++)image.setRGB(x,y,matrix.get(x,y)?0xff132125:0xffffffff);
        return new ImageIcon(image);
    }
    private static String formatBytes(long n){ if(n>=1L<<30)return String.format(Locale.ROOT,"%.2f GB",n/(double)(1L<<30));if(n>=1L<<20)return String.format(Locale.ROOT,"%.1f MB",n/(double)(1L<<20));if(n>=1024)return String.format(Locale.ROOT,"%.1f KB",n/1024.0);return n+" B"; }
    private static JLabel label(String s,int size,boolean bold){ JLabel l=new JLabel(s); l.setForeground(bold?INK:MUTED);l.setFont(Design.font(size,bold)); return l; }
    private static JButton button(String text,boolean primary){return Design.button(text,"",primary);}
    private static JPanel vertical(){ JPanel p=new JPanel(){
        @Override protected void addImpl(Component c,Object o,int i){
            if(c instanceof JComponent)((JComponent)c).setAlignmentX(Component.LEFT_ALIGNMENT);
            super.addImpl(c,o,i);
        }
    };p.setLayout(new BoxLayout(p,BoxLayout.Y_AXIS)); p.setOpaque(false);return p;}
    private static JPanel card(){ JPanel p=vertical();p.setOpaque(true);p.setBackground(WHITE);p.setBorder(new EmptyBorder(15,16,15,16));return p;}
    private static JPanel row(Component... components){ JPanel p=new JPanel(new FlowLayout(FlowLayout.LEFT,8,0));p.setOpaque(false);for(Component c:components)p.add(c);return p; }
    private static JScrollPane wrap(JTextArea t){ t.setLineWrap(true);t.setWrapStyleWord(false);t.setFont(new Font(Font.MONOSPACED,Font.PLAIN,11));t.setBorder(new EmptyBorder(6,6,6,6));JScrollPane p=new JScrollPane(t);p.setMaximumSize(new Dimension(Integer.MAX_VALUE,66));return p;}
    private void error(String message){ JOptionPane.showMessageDialog(frame,message,"NearDrop",JOptionPane.WARNING_MESSAGE); }
    private static void onUi(Runnable r){ SwingUtilities.invokeLater(r); }
    private static final class NetworkChoice{
        final String name;final InetAddress address;
        NetworkChoice(String n,InetAddress a){ name=n;address=a;}
        @Override public String toString(){return address.getHostAddress()+"  ·  "+name;}
    }
    private static void layoutAll(Container root) {
        root.doLayout();
        for (Component c : root.getComponents()) if (c instanceof Container) layoutAll((Container)c);
    }
    private void snapshot(String tab, File file) throws IOException {
        go(tab); rootPanel.setSize(1380,880); layoutAll(rootPanel);
        BufferedImage image=new BufferedImage(1380,880,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=image.createGraphics();g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON); rootPanel.printAll(g);g.dispose();ImageIO.write(image,"png",file);
    }
    private static void uiTest() throws Exception {
        File temp=java.nio.file.Files.createTempDirectory("neardrop-desktop-ui-").toFile();
        File f1=new File(temp,"alpha.txt"), f2=new File(temp,"beta.txt");
        java.nio.file.Files.write(f1.toPath(),new byte[12]);java.nio.file.Files.write(f2.toPath(),new byte[29]);
        try {
            SwingUtilities.invokeAndWait(()->{
                setupTheme();NearDrop ui=new NearDrop(true);
                ui.go("send");ui.addFiles(Arrays.asList(f1,f2,f1,temp));
                if(ui.files.size()!=2||!ui.filesLabel.getText().contains("41 B"))throw new AssertionError("Multiple file selection");
                int before=ui.fileRows.getComponentCount();
                ui.addFiles(Collections.singletonList(f1));if(ui.files.size()!=2||ui.fileRows.getComponentCount()!=before)throw new AssertionError("Duplicate file handling");
                try{ui.setPair("not a pairing");throw new AssertionError("Invalid pairing accepted");}catch(IllegalArgumentException expected){}
                String code=new Pairing("192.168.137.1",38923,"1".repeat(64),"2".repeat(64)).encode();
                ui.setPair(code);if(!ui.pairInput.getText().equals(code)||ui.pairState.getText().contains("Secure"))throw new AssertionError("Pair state must not claim a live secure session");
                ui.rootPanel.setSize(960,650);layoutAll(ui.rootPanel);
                for(String tab:ui.navItems.keySet()){ui.navItems.get(tab).doClick(0);if(!ui.navItems.get(tab).isSelected())throw new AssertionError("Navigation "+tab);layoutAll(ui.rootPanel);}
                ui.displayProgress("alpha.txt",6,12);if(ui.progress.getValue()!=500)throw new AssertionError("File progress");
                ui.displayProgress("alpha.txt",12,12);if(ui.progress.getValue()!=1000)throw new AssertionError("File completion display");
            });
        } finally {f1.delete();f2.delete();temp.delete();}
    }
    private static void setupTheme(){
        UIManager.put("Panel.background",PAPER);UIManager.put("Label.foreground",INK);
        UIManager.put("Button.focus",MINT);UIManager.put("ProgressBar.background",LIGHT);
        UIManager.put("TextArea.caretForeground",INK);UIManager.put("TextArea.background",WHITE);
        UIManager.put("ComboBox.background",WHITE);UIManager.put("ComboBox.foreground",INK);
    }
    public static void main(String[] args){
        if(args.length==2 && args[0].equals("--render-preview")){
            SwingUtilities.invokeLater(() -> { try { setupTheme();NearDrop ui=new NearDrop(true);
                File folder=new File(args[1]);folder.mkdirs();ui.snapshot("send",new File(folder,"desktop-send.png"));
                ui.snapshot("receive",new File(folder,"desktop-receive.png"));ui.snapshot("home",new File(folder,"desktop-home.png"));ui.snapshot("transfers",new File(folder,"desktop-transfers.png"));ui.snapshot("settings",new File(folder,"desktop-settings.png"));System.exit(0);
            }catch(Exception e){e.printStackTrace();System.exit(1);} }); return;
        }
        if(args.length==1 && args[0].equals("--self-test")){
            try {
                String code=new Pairing("192.168.137.1",38923,"1".repeat(64),"2".repeat(64)).encode();
                BufferedImage image=(BufferedImage)qrImage(code).getImage();
                int[] rgb=image.getRGB(0,0,image.getWidth(),image.getHeight(),null,0,image.getWidth());
                String read=new com.google.zxing.qrcode.QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(image.getWidth(),image.getHeight(),rgb)))).getText();
                if(!code.equals(read))throw new AssertionError("QR mismatch: "+read.length()); if(!code.equals(Pairing.parse(read).encode()))throw new AssertionError("QR mismatch");
                if(!formatBytes(1048576).equals("1.0 MB"))throw new AssertionError("Bytes formatting");
                uiTest();System.out.println("Desktop self-test: QR encoding/decoding, pairing validation, multi-file/duplicate handling, sidebar navigation and progress passed"); System.exit(0);
            } catch(Exception e){ e.printStackTrace();System.exit(1); }
        }
        SwingUtilities.invokeLater(() -> {setupTheme();new NearDrop(false);});
    }
}
