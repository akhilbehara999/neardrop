package com.ak.neardrop.desktop;

import com.ak.neardrop.core.Pairing;
import com.ak.neardrop.core.Navigation;
import com.ak.neardrop.core.ClipLink;
import com.ak.neardrop.core.ClipHistory;
import com.ak.neardrop.core.Previews;
import com.ak.neardrop.core.TransferEngine;
import com.ak.neardrop.core.Discovery;
import com.ak.neardrop.core.TrustedDevices;
import com.ak.neardrop.core.ClipboardShare;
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
    private static Color INK = Design.INK, MUTED = Design.MUTED,
        PAPER = Design.CREAM, WHITE = Design.WHITE, MINT = Design.TEAL,
        LIGHT = Design.MINT;
    private final ClipHistory snippets=new ClipHistory();
    private volatile ClipLink live;
    private final JButton disconnect=Design.button("Stop sync","close",false);

    private volatile String pcName="Windows PC";
    private TrayIcon tray;
    private void stopLink(){
        ClipLink current=live;live=null;
        if(current!=null)current.stop();
        disconnect.setVisible(false);
        if(current!=null)status.setText("Clipboard disconnected");
    }
    private ClipLink consentLink(String host){
        if(live!=null||sendCloseRequested)return null;
        final ClipLink[] ref=new ClipLink[1];
        ref[0]=new ClipLink(new DesktopClipboard(()->{
            if(live==ref[0]){stopLink();status.setText("Clipboard sync ended.");}
        }),snippets,true);
        live=ref[0];disconnect.setVisible(true);status.setText("Clipboard sync • "+host);
        return live;
    }
    private void trayAction(PopupMenu popup,String name,Runnable action){
        MenuItem option=new MenuItem(name);
        option.addActionListener(e->onUi(action));popup.add(option);
    }
    private void restoreWindow(){
        frame.setVisible(true);frame.setExtendedState(JFrame.NORMAL);frame.toFront();
    }
    private void integrate(){
        if(frame==null)return;
        if(SystemTray.isSupported())try{
            PopupMenu popup=new PopupMenu();
            trayAction(popup,"Open NearDrop",this::restoreWindow);
            trayAction(popup,"Send files",()->{restoreWindow();go("send");});
            trayAction(popup,"Receive",()->{restoreWindow();go("receive");});
            trayAction(popup,"Pause transfer",()->{if(sending!=null)cancel.doClick();});
            trayAction(popup,"Stop clipboard sync",this::stopLink);
            trayAction(popup,"Exit",()->frame.dispatchEvent(new WindowEvent(frame,WindowEvent.WINDOW_CLOSING)));
            tray=new TrayIcon(Design.brandImage(),"NearDrop",popup);tray.setImageAutoSize(true);
            tray.addActionListener(e->onUi(this::restoreWindow));SystemTray.getSystemTray().add(tray);
        }catch(Exception e){tray=null;}
        if(!System.getProperty("os.name","").startsWith("Windows"))return;
        applyBackdrop();
        new Thread(()->{
            String root=System.getenv("SystemRoot");
            if(root==null)return;
            try{
                // Read the local battery once. Desktop PCs may have no battery.
                Process p=new ProcessBuilder(root+"\\System32\\WindowsPowerShell\\v1.0\\powershell.exe","-NoProfile","-NonInteractive","-Command",
                    "(Get-CimInstance Win32_Battery | Select-Object -First 1).EstimatedChargeRemaining").start();
                if(!p.waitFor(4,java.util.concurrent.TimeUnit.SECONDS))p.destroyForcibly();
                else{
                    String n=new String(p.getInputStream().readNBytes(32)).trim();
                    if(n.matches("[0-9]{1,2}|100"))pcName="Windows PC "+n+"%";
                }
            }catch(Exception ignored){}
        },"Local battery").start();
    }
    private void applyBackdrop(){
        if(frame==null||!frame.isDisplayable())return;
        try{
            Class<?> api=Class.forName("com.formdev.flatlaf.ui.FlatNativeWindowsLibrary");
            if(!Boolean.TRUE.equals(api.getMethod("isLoaded").invoke(null)))return;
            long hwnd=(Long)api.getMethod("getHWND",Window.class).invoke(null,frame);
            api.getMethod("dwmSetWindowAttributeBOOL",long.class,int.class,boolean.class).invoke(null,hwnd,20,state.dark);
            // DWMWA_SYSTEMBACKDROP_TYPE, transient acrylic on supported Windows 11 builds.
            api.getMethod("dwmSetWindowAttributeDWORD",long.class,int.class,int.class).invoke(null,hwnd,38,3);
        }catch(ReflectiveOperationException|LinkageError ignored){}
    }
    private void cleanCache(){
        File dir=new File(stateRoot,"clipboard");
        if(java.nio.file.Files.isSymbolicLink(dir.toPath()))return;
        File[] items=dir.listFiles();
        if(items!=null)for(File f:items){
            if(ClipboardShare.isClipboardFile(f.getName())&&f.lastModified()<System.currentTimeMillis()-86400000L
                &&state.queue.stream().noneMatch(e->e.file.equals(f)))f.delete();
        }
    }
    private void completion(){
        if(tray!=null)tray.displayMessage("NearDrop","Transfer verified",TrayIcon.MessageType.INFO);
        if(frame==null||!frame.isShowing())return;
        JLabel check=label("✓",28,true);check.setForeground(MINT);
        JLayeredPane layer=frame.getLayeredPane();layer.add(check,JLayeredPane.POPUP_LAYER);
        long start=System.nanoTime();
        javax.swing.Timer anim=new javax.swing.Timer(16,null);
        anim.addActionListener(e->{
            float t=Math.min(1,(System.nanoTime()-start)/950000000f);
            check.setBounds(layer.getWidth()-70,layer.getHeight()-58-(int)(12*Math.sin(t*Math.PI)),44,44);
            check.setFont(Design.font(18+(int)(16*Math.sin(t*Math.PI)),true));
            if(t==1){anim.stop();layer.remove(check);layer.repaint();}
        });anim.start();
    }

    private final JFrame frame;
    private final LocalState state;
    private final JPanel rootPanel;
    private final CardLayout pages = new CardLayout() {
        @Override public Dimension preferredLayoutSize(Container parent) {
            for(Component c:parent.getComponents())if(c.isVisible())return c.getPreferredSize();
            return super.preferredLayoutSize(parent);
        }
    };
    private final Design.Pages page = new Design.Pages(pages);
    private final JButton clearQueue=Design.button("Clear queue","close",false);
    private final JButton clearDevices=Design.button("Clear receiver list","close",false);
    private final JLabel status = label("Ready on your local network",14,false);
    private final DefaultListModel<LocalState.Receipt> receiptModel=new DefaultListModel<>();
    private final JList<LocalState.Receipt> receipt=new JList<>(receiptModel);
    private final JLabel receiptDetail=label("Select a verified transfer to open its file or folder.",13,false);
    private final JProgressBar progress = new JProgressBar(0, 1000);
    private final JLabel speed = new JLabel("No active transfer"), qr = new JLabel("Open Send to create a QR code", SwingConstants.CENTER);
    private final JTextArea pairInput = new JTextArea(2, 28);
    private final JPanel fileRows=Design.stack(),incomingRows=Design.stack();
    private final JLabel nearbyNet=label("Checking local network",13,true);
    private final JLabel queueHint=label("Pair with a device to start",12,false);
    private JPanel progressControls;
    private final JLabel wordmark=new JLabel("NearDrop",new Design.Symbol("brand",Design.TEAL,42),SwingConstants.LEFT);
    private final JButton back=Design.button("Home","home",false);
    private JPanel footer;
    private final CardLayout sendCards=new CardLayout();
    private final Design.Pages sendViews=new Design.Pages(sendCards);
    private final JLabel inviteTitle=label("",26,true),inviteHelp=label("",16,false);
    private boolean syncInvite;
    private final JLabel receiveHint=label("Enter the code shown on the sending device.",15,false);
    private final JPanel pairingCard=Design.card(18);
    private final JPanel split=new JPanel(new BorderLayout(18,0));
    private final JPanel clipboardView=new JPanel(new GridBagLayout());
    private final JButton refreshCode=Design.button("New code","transfer",false);
    private final JButton more=Design.button("Add files","folder",false);
    private final JButton addFolder=Design.button("Folder","folder",false);
    private final JProgressBar sendLine=new JProgressBar(0,1000);
    private final JLabel lineText=label("Waiting for a device",14,true);
    private final javax.swing.Timer expiry=new javax.swing.Timer(1500,e->{
        if(this.invite!=null&&!this.invite.isActive()){
            endInvite();qr.setText("Expired. Create a new QR.");
        }
    });
    private final Map<String,JProgressBar> incomingBars=new LinkedHashMap<>();
    private final Map<String,JLabel> incomingCaptions=new LinkedHashMap<>();
    private final Map<String,JButton> navItems=new LinkedHashMap<>();
    private final JLabel networkStatus=label("Checking local network",13,true),
        pairState=label("No device paired",16,true), pairDetail=label("Open Receive on the other device.",12,false),
        settingsFolder=label("",13,false),
        discoveryCode=label("— — — — — —",15,true),
        discoveryStatus=label("Open Send on your other device.",12,false);
    private final JButton nearby=Design.button("Find nearby devices","transfer",false);
    private final JLabel filesLabel = new JLabel("No files selected"), directoryLabel = new JLabel();
    private final JButton send = Design.button("Start transfer","plane",true), pickFiles = Design.button("Browse files","folder",false),
        start = Design.button("Start receiving","receive",true),
        stop = Design.button("Stop receiving","close",false), folder = Design.button("Choose folder","folder",false),
        cancel = Design.button("Cancel","close",false);
    private final JButton pasteCode=Design.button("Pair","send",true);
    private final JComboBox<NetworkChoice> addresses = new JComboBox<>();
    private final List<File> files = new ArrayList<>();
    private final Map<File,LocalState.Entry> queueEntries=new LinkedHashMap<>();
    private final LinkedHashMap<String,Pairing> recipients=new LinkedHashMap<>();
    private final File stateRoot;
    private final TrustedDevices trusted;
    private boolean multipleRecipients=false;
    private static final class RowState {
        long done,total;boolean confirmed;
        RowState(long total){this.total=total;}
    }
    private final Map<String,RowState> tracked=new LinkedHashMap<>();
    private final Map<String,JProgressBar> rowBars=new LinkedHashMap<>();
    private final Map<String,JLabel> rowCaptions=new LinkedHashMap<>();
    private volatile Discovery.Advertiser advert;
    private boolean pairingInProgress=false;
    private volatile TransferEngine.Receiver receiver;
    private volatile AtomicBoolean sending;
    private File directory = new File(System.getProperty("user.home"), "Downloads");
    private volatile Thread sendThread;
    private volatile boolean sendCloseRequested;
    private long lastTime, lastBytes;
    
    private boolean busyReceiver;
    private boolean receiveActive;
    private NearDrop(boolean preview,LocalState state) {
        this.state=state;snippets.enable(state.clips);
        stateRoot=state.path==null?new File(System.getProperty("java.io.tmpdir"),"neardrop-preview-"+UUID.randomUUID()):state.path.getParentFile();
        TrustedDevices loaded=null;try{loaded=new TrustedDevices(new File(stateRoot,"trusted"));}catch(IOException ex){/* No saved-device trust when storage is unavailable. */}trusted=loaded;
        frame=preview?null:new JFrame("NearDrop v0.6.3");
        if(state.destination!=null&&state.destination.isDirectory()&&state.destination.canWrite())directory=state.destination;
        for(LocalState.Entry e:state.queue){
            if(files.stream().noneMatch(f->queueEntries.get(f).name.equalsIgnoreCase(e.name))){files.add(e.file);queueEntries.put(e.file,e);}
        }
        if (!directory.isDirectory()) directory = new File(System.getProperty("user.home"));
        if(frame!=null) { frame.setIconImage(Design.brandImage()); frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() { @Override public void windowClosing(WindowEvent e) {
            if(sendCloseRequested)return;
            sendCloseRequested=true;if(sending!=null)sending.set(true);
            stopLink();endInvite();closeReceiver();persistState();
            Thread worker=sendThread;
            if(worker!=null&&worker.isAlive()){
                frame.setTitle("NearDrop — saving transfer queue…");
                new Thread(()->{try{worker.join(3500);}catch(InterruptedException ignored){}
                    onUi(()->{persistState();frame.dispose();System.exit(0);});},"neardrop-exit").start();
            }else{frame.dispose();System.exit(0);}
        }}); }
        JPanel main=new Backdrop();rootPanel=main;main.setBackground(PAPER);
        main.setLayout(new BorderLayout());
        back.addActionListener(e->go("home"));
        main.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ESCAPE"),"home");
        String[][] nav={{"Home","home"},{"Send","send"},{"Receive","receive"},{"Transfers","transfer"},{"Settings","settings"}};
        for(String[] n:nav){JButton btn=Design.nav(Navigation.label(n[0]),n[1]);String name=n[0].toLowerCase(Locale.ROOT);navItems.put(name,btn);
            int shortcut=navItems.size();
            btn.setToolTipText(btn.getText()+"  •  Ctrl+"+shortcut);
            btn.getAccessibleContext().setAccessibleName(btn.getText());
            main.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_0+shortcut,InputEvent.CTRL_DOWN_MASK),name);
            main.getActionMap().put(name,new AbstractAction(){public void actionPerformed(ActionEvent e){btn.doClick(0);}});
            btn.addActionListener(e->go(name));}
        JPanel work=new JPanel(new BorderLayout(8,8));work.setOpaque(false);work.setBorder(new EmptyBorder(18,28,18,28));
        page.setOpaque(false);page.add(homePage(),"home");page.add(sendPage(),"send");page.add(receivePage(),"receive");page.add(transfersPage(),"transfers");page.add(settingsPage(),"settings");
        JScrollPane viewport=new JScrollPane(page);viewport.setBorder(new EmptyBorder(0,0,0,0));viewport.setOpaque(false);viewport.getViewport().setOpaque(false);viewport.getVerticalScrollBar().setUnitIncrement(18);
        work.add(viewport,BorderLayout.CENTER);
        JPanel top=new JPanel(new BorderLayout());top.setOpaque(false);
        wordmark.setFont(Design.font(23,true));wordmark.setIconTextGap(10);
        wordmark.setForeground(Design.INK);
        JPanel leading=new JPanel(new FlowLayout(FlowLayout.LEFT,0,0));leading.setOpaque(false);
        leading.add(wordmark);leading.add(back);
        top.add(leading,BorderLayout.WEST);top.add(networkStatus,BorderLayout.EAST);
        work.add(top,BorderLayout.NORTH);
        footer=Design.card(10);JPanel f=Design.stack();JPanel footerLine=new JPanel(new BorderLayout());footerLine.setOpaque(false);
        footerLine.add(status);disconnect.setVisible(false);
        disconnect.addActionListener(e->stopLink());footerLine.add(disconnect,BorderLayout.EAST);
        f.add(footerLine);progress.setForeground(MINT);progress.setStringPainted(false);progress.setPreferredSize(new Dimension(0,6));progress.setMaximumSize(new Dimension(Integer.MAX_VALUE,6));progressControls=Design.stack();progressControls.add(Box.createVerticalStrut(6));progressControls.add(progress);progressControls.add(Box.createVerticalStrut(4));JPanel details=new JPanel(new BorderLayout());details.setOpaque(false);
        details.add(speed);details.add(cancel,BorderLayout.EAST);progressControls.add(details);progressControls.setVisible(false);f.add(progressControls);footer.add(f);work.add(footer,BorderLayout.SOUTH);
        main.add(work,BorderLayout.CENTER);
        if(frame!=null){frame.setContentPane(main);frame.setMinimumSize(new Dimension(960,650));Rectangle available=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            frame.setSize(Math.min(1380,available.width),Math.min(880,available.height));
            frame.setLocationRelativeTo(null);}
        refreshAddresses();
        go("home"); cancel.setEnabled(false); stop.setEnabled(false);
        reloadHistory();
        if(!files.isEmpty()){send.setText("Send");status.setText("Restored "+files.size()+" pending files. Pair again to resume.");}
        if(!state.warning.isEmpty())status.setText(state.warning);
        directoryLabel.setText(directory.getAbsolutePath());settingsFolder.setText(directory.getAbsolutePath());
        receivingButtons(false);
        cancel.setText("Pause");cancel.addActionListener(e -> { if (sending != null) { sending.set(true); status.setText("Pausing securely…"); } });
        if(frame!=null){frame.setVisible(true);integrate();cleanCache();}
    }
    private final JLabel senderPin=label("",26,true);

    private volatile Discovery.Advertiser invite;
    private volatile int generation;
    private void endInvite(){
        expiry.stop();generation++;
        if(invite!=null)invite.close();
        invite=null;
        qr.setIcon(null);
        senderPin.setText("");
    }
    private void startInvite(){
        if(invite!=null&&!invite.isActive())endInvite();
        if(!multipleRecipients&&!recipients.isEmpty())return;
        if(frame==null||receiveActive||busyReceiver||invite!=null||sending!=null)return;
        NetworkChoice choice=(NetworkChoice)addresses.getSelectedItem();
        if(choice==null){qr.setText("Connect to Wi-Fi and retry");return;}
        int epoch=++generation;
        boolean clipboard=syncInvite;
        senderPin.setHorizontalAlignment(SwingConstants.CENTER);senderPin.setMaximumSize(new Dimension(310,48));
        qr.setPreferredSize(new Dimension(236,236));
        qr.setText("Creating code…");
        new Thread(()->{
            try{
                Discovery.Advertiser next=Discovery.invite(choice.address,pcName,
                    (name,host,code)->!clipboard&&state.visible&&approveConnection(name,host,code,epoch),
                    p->onUi(()->{
                        if(epoch!=generation||sending!=null)return;
                        endInvite();
                        if(clipboard){
                            showSendStep("choose");
                            startClipboard(p);
                        }else{
                            showSendStep("review");
                            setPair(p.encode());
                            refreshSendReady();
                        }
                    }));
                next.visible(!clipboard&&state.visible);
                ImageIcon picture;
                try{picture=qrImage(next.directInvitation(clipboard));}catch(Exception e){picture=null;}
                ImageIcon image=picture;
                onUi(()->{
                    if(epoch!=generation){next.close();return;}
                    invite=next;expiry.start();qr.setText(image==null?"QR unavailable. Retry.":"");
                    qr.setIcon(image);senderPin.setText(!clipboard&&state.visible?next.pin():"");
                });
            }catch(Exception failure){onUi(()->{if(epoch==generation)qr.setText("Check Wi-Fi and retry");});}
        },"Sender QR").start();
    }
    private void populateRings(JPanel host,List<Discovery.Nearby> devices,java.util.function.Consumer<Discovery.Nearby> select){
        host.removeAll();
        for(int i=0;i<Math.max(1,devices.size());i+=4){
            Radar ring=new Radar(devices.subList(i,Math.min(i+4,devices.size())),select);
            ring.setMaximumSize(new Dimension(Integer.MAX_VALUE,260));host.add(ring);
        }
        host.revalidate();host.repaint();
    }
    private void joinSender(Discovery.Nearby sender,String code){
        TransferEngine.Receiver r=receiver;
        if(r==null||!receiveActive){error("Start receiving first.");return;}
        if(!code.matches("[0-9]{6}")){receiveHint.setText("Enter all six digits.");return;}
        String request=Discovery.sixDigits();
        AtomicBoolean cancelJoin=new AtomicBoolean();
        receiveHint.setText("Match "+request+" on the sender, then approve there.");
        pasteCode.setEnabled(false);
        new Thread(()->{
            boolean ok=false;
            try{Discovery.join(r.pairing(),pcName,sender,code,request,cancelJoin);ok=true;}catch(Exception ignored){}
            boolean success=ok;
            onUi(()->{
                if(receiver!=r)return;
                pasteCode.setEnabled(!success);
                receiveHint.setText(success?"Connected • Waiting for files":"Check the code and Wi-Fi, then try again.");
            });
        },"Connect to sender").start();
    }
    private String localClip()throws Exception{
        return (String)Toolkit.getDefaultToolkit().getSystemClipboard().getData(java.awt.datatransfer.DataFlavor.stringFlavor);
    }
    private boolean confirmText(String title,String value){
        JTextArea preview=new JTextArea(value,7,32);
        preview.setEditable(false);preview.setLineWrap(true);preview.setWrapStyleWord(true);
        return JOptionPane.showConfirmDialog(frame,new JScrollPane(preview),title,JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION;
    }
    private void copyLinked(String text){
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text),null);
    }
    private String receiveClip(String host,String offer){
        java.util.concurrent.CompletableFuture<String> answer=new java.util.concurrent.CompletableFuture<>();
        TransferEngine.Receiver session=receiver;
        onUi(()->{
            try{
                if(!receiveActive||answer.isDone()||session!=receiver)return;
                String text=offer==null?localClip():offer;
                if(confirmText(offer==null?"Share copied text once with "+host+"?":"Copy text from "+host+"?",text)
                        &&session==receiver&&!answer.isDone()){
                    if(offer!=null)copyLinked(text);
                    answer.complete(offer==null?text:"");
                }
            }catch(Exception ignored){}finally{answer.complete(null);}
        });
        try{return answer.get(70,java.util.concurrent.TimeUnit.SECONDS);}catch(Exception e){answer.complete(null);return null;}
    }
    private void startClipboard(Pairing pair){
        ClipLink link=consentLink(pair.host);
        if(link==null)return;
        new Thread(()->{
            try{TransferEngine.sync(pair,link);}
            catch(Exception e){onUi(()->status.setText("Sync ended. Check pairing and approval."));}
            finally{onUi(()->{if(live==link)stopLink();});}
        },"Clipboard sync").start();
    }
    private void go(String name){
        if(frame!=null){
            if(name.equals("send")){
                if(busyReceiver){status.setText("Wait for Receive to start, then switch to Send.");return;}
                if(receiveActive){
                    if(JOptionPane.showConfirmDialog(frame,"Stop receiving and switch to Send? Active incoming transfers will pause.","Switch to Send",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
                    closeReceiver();receivingButtons(false);
                }
                if(addresses.getItemCount()==0)refreshAddresses();
            }
            if(name.equals("receive")){
                if(sending!=null){status.setText("Finish sending first.");return;}
                if(!receiveActive){refreshAddresses();startReceiving();}
            }
        }
        endInvite();
        if(sending==null){recipients.clear();pairInput.setText("");}
        if(name.equals("send")){
            if(!files.isEmpty()&&sending==null)showInvite(false);
            else sendCards.show(sendViews,files.isEmpty()?"choose":"review");
        }
        boolean home=name.equals("home");
        wordmark.setVisible(home);
        back.setVisible(!home);
        footer.setVisible(!home||live!=null||sending!=null||receiveActive);
        if(!navItems.get(name).isSelected()){
            if(page.getParent() instanceof JViewport view)view.setViewPosition(new Point());
            page.enter();
        }
        pages.show(page,name);for(Map.Entry<String,JButton> e:navItems.entrySet())e.getValue().setSelected(e.getKey().equals(name));page.revalidate();page.repaint();}
    private JPanel title(String heading,String sub){JPanel p=Design.stack();p.add(label(heading,30,true));p.add(Box.createVerticalStrut(2));p.add(label(sub,15,false));return p;}
    private JPanel homePage(){
        JPanel home=new JPanel(new GridLayout(1,3)){
            @Override public Insets getInsets(){
                int gap=Math.max(24,(getWidth()-1120)/2);
                return new Insets(0,gap,34,gap);
            }
        };
        home.setOpaque(false);
        home.add(new OrbitButton("Send","send",new Color(0xffab66),new Color(0xe73614),()->go("send")));
        home.add(new OrbitButton("Receive","receive",new Color(0x42d6cc),new Color(0x007581),()->go("receive")));
        home.add(new OrbitButton("Settings","settings",new Color(0x929ff1),new Color(0x404994),()->go("settings")));
        return home;
    }
    private JPanel transfersPage(){
        JPanel p=Design.card(26);p.add(title("Transfers","Verified history, saved on this device."),BorderLayout.NORTH);
        receipt.setFixedCellHeight(62);
        receipt.setCellRenderer((list,item,index,selected,focus)->{
            JPanel row=new JPanel(new BorderLayout(14,0));
            row.setBorder(new EmptyBorder(8,16,8,16));
            row.setBackground(selected?Design.MINT:WHITE);
            row.add(new JLabel(new Design.Symbol(item.direction.equals("Sent")?"send":"receive",MINT,24)),BorderLayout.WEST);
            JPanel info=Design.stack();
            JLabel name=label("",15,true);
            name.putClientProperty("html.disable",true);
            name.setText(item.name);
            info.add(name);
            info.add(label(item.direction+"  •  "+new java.text.SimpleDateFormat("MMM d, yyyy   HH:mm").format(new Date(item.date)),13,false));
            row.add(info);
            row.add(label(formatBytes(item.size),14,false),BorderLayout.EAST);
            return row;
        });
        receipt.setFont(Design.font(15,false));receipt.setForeground(INK);receipt.setBackground(WHITE);
        receipt.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JScrollPane sc=new JScrollPane(receipt);sc.setBorder(BorderFactory.createLineBorder(Design.LINE));JLabel empty=label("Completed transfers will appear here.",16,false);
        empty.setHorizontalAlignment(SwingConstants.CENTER);
        empty.setIcon(new Design.Symbol("transfer",MINT,30));
        empty.setIconTextGap(12);
        Runnable showHistory=()->sc.setViewportView(receiptModel.isEmpty()?empty:receipt);
        receiptModel.addListDataListener(new javax.swing.event.ListDataListener(){
            public void intervalAdded(javax.swing.event.ListDataEvent e){if(receiptModel.size()==1)showHistory.run();}
            public void intervalRemoved(javax.swing.event.ListDataEvent e){if(receiptModel.isEmpty())showHistory.run();}
            public void contentsChanged(javax.swing.event.ListDataEvent e){}
        });
        showHistory.run();
        p.add(sc);
        JPanel bottom=Design.stack();bottom.add(receiptDetail);bottom.add(Box.createVerticalStrut(8));
        JButton preview=Design.button("Preview","image",false),copyText=Design.button("Copy text","code",false),open=Design.button("Open file","file",false),folder=Design.button("Open folder","folder",false),clear=Design.button("Clear history","close",false);
        open.setEnabled(false);folder.setEnabled(false);preview.setEnabled(false);copyText.setEnabled(false);
        receipt.addListSelectionListener(e->{LocalState.Receipt r=receipt.getSelectedValue();boolean exists=r!=null&&r.file.isFile();
            open.setEnabled(exists);preview.setEnabled(exists);copyText.setEnabled(exists&&ClipboardShare.isClipboardFile(r.file.getName()));folder.setEnabled(r!=null&&r.file.getParentFile()!=null&&r.file.getParentFile().isDirectory());
            receiptDetail.setText(r==null?"Select a verified transfer to open its file or folder.":formatBytes(r.size)+"  ·  "+(exists?"File available":"File moved or removed"));
        });
        open.addActionListener(e->{LocalState.Receipt r=receipt.getSelectedValue();if(r!=null)openReceipt(r.file);});
        folder.addActionListener(e->{LocalState.Receipt r=receipt.getSelectedValue();if(r!=null)openReceipt(r.file.getParentFile());});
        clear.addActionListener(e->{if(JOptionPane.showConfirmDialog(frame,"Remove transfer history from this device? Your files are not deleted.","Clear history",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION){state.history.clear();persistState();reloadHistory();}});
        preview.addActionListener(e->{LocalState.Receipt r=receipt.getSelectedValue();if(r!=null)previewFile(r.file);});copyText.addActionListener(e->{LocalState.Receipt r=receipt.getSelectedValue();if(r!=null)try{String text=ClipboardShare.read(r.file);Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text),null);status.setText("Text copied to clipboard.");}catch(Exception ex){error("Not a supported small text file.");}});bottom.add(row(preview,copyText,open,folder,clear));p.add(bottom,BorderLayout.SOUTH);return p;
    }
    private void reloadHistory(){receiptModel.clear();for(LocalState.Receipt r:state.history)receiptModel.addElement(r);}
    private void openReceipt(File f){try{if(f==null||!f.exists()||!Desktop.isDesktopSupported())throw new IOException();Desktop.getDesktop().open(f);}
        catch(Exception e){error("The selected file or folder is unavailable.");}}
    private JPanel settingsPage(){
        JPanel p=Design.card(24);
        p.add(title("Settings","Manage this device and how it connects."),BorderLayout.NORTH);
        JPanel list=Design.stack();
        JButton change=Design.button("Choose folder","folder",false);
        change.addActionListener(e->chooseDirectory());
        settingsFolder.setFont(Design.font(14,false));
        settingsFolder.setForeground(MUTED);
        list.add(setting("Save received files",settingsFolder,change));

        JCheckBox night=Design.toggle("Dark mode",state.dark);
        night.addActionListener(e->{state.follow=false;state.dark=night.isSelected();persistState();changeTheme(state.dark);});
        list.add(setting("Appearance",label("Change the colors across NearDrop.",14,false),night));

        JButton system=Design.button("Use system","settings",false);
        system.addActionListener(e->{state.follow=true;state.dark=systemDark();night.setSelected(state.dark);changeTheme(state.dark);persistState();});
        list.add(setting("System theme",label("Follow Windows appearance on launch.",14,false),system));
        JCheckBox visible=Design.toggle("Discoverable",state.visible);
        visible.addActionListener(e->{
            state.visible=visible.isSelected();persistState();
            if(advert!=null){advert.visible(state.visible);discoveryCode.setText(state.visible?advert.pin():"");}
        });
        list.add(setting("Visibility",label("When hidden, connect by scanning the sender QR.",14,false),visible));
        JButton receipts=Design.button("Transfers","transfer",false);
        receipts.addActionListener(e->go("transfers"));
        list.add(setting("History",label("Open a verified file or its folder.",14,false),receipts));
        JButton help=Design.button("Setup guide","settings",false);
        help.addActionListener(e->networkGuide());
        JButton diag=Design.button("Diagnostics","laptop",false);
        diag.addActionListener(e->diagnostics());
        list.add(setting("Local network",label("Wi-Fi or personal hotspot",14,false),row(help,diag)));
        JButton manage=Design.button("Trusted devices","settings",false);
        manage.addActionListener(e->manageTrusted());
        list.add(setting("Pairing",label("Review or forget saved receivers.",14,false),manage));
        JCheckBox clips=Design.toggle("Keep synced text",state.clips);
        JButton history=Design.button("View history","file",false);
        history.setEnabled(state.clips);history.addActionListener(e->showClips());
        clips.addActionListener(e->{
            state.clips=clips.isSelected();snippets.enable(state.clips);
            history.setEnabled(state.clips);persistState();
        });
        list.add(setting("Clipboard",label("Up to 12 encrypted text items in memory until exit.",14,false),row(clips,history)));
        JButton update=Design.button("Check for updates","transfer",false);
        update.addActionListener(e->checkUpdates());
        list.add(setting("NearDrop 0.6.3",label("Checking GitHub requires internet access.",14,false),update));
        p.add(list);
        return p;
    }

    private JPanel setting(String title,JLabel description,JComponent control){
        JPanel row=new JPanel(new BorderLayout(16,0));
        row.setOpaque(false);
        row.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0,0,1,0,Design.LINE),new EmptyBorder(11,2,11,2)));
        JPanel info=Design.stack();
        info.add(label(title,16,true));
        info.add(Box.createVerticalStrut(4));
        info.add(description);
        row.add(info);
        control.setOpaque(false);
        row.add(control,BorderLayout.EAST);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE,84));
        return row;
    }
    private void manageTrusted(){
        if(trusted==null){error("The trusted device store is not available.");return;}
        List<TrustedDevices.Entry> entries=trusted.list();if(entries.isEmpty()){JOptionPane.showMessageDialog(frame,"No trusted devices yet. Pair and verify a nearby device, then choose Remember.","Trusted devices",JOptionPane.INFORMATION_MESSAGE);return;}
        String[] items=entries.stream().map(e->e.name+" · "+e.fingerprint.substring(0,12)).toArray(String[]::new);
        JList<String> list=new JList<>(items);list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);list.setSelectedIndex(0);
        JPanel panel=Design.stack();panel.add(label("Saved receiver identities",18,true));panel.add(label("Every transfer still needs approval.",13,false));panel.add(new JScrollPane(list));
        if(JOptionPane.showOptionDialog(frame,panel,"Trusted devices",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,new Object[]{"Forget selected","Close"},"Close")==0&&list.getSelectedIndex()>=0){
            try{trusted.forget(entries.get(list.getSelectedIndex()).fingerprint);stopLink();recipients.clear();pairInput.setText("");pairState.setText("No device paired");refreshSendReady();status.setText("Device forgotten. Pair and verify again.");}catch(IOException ex){error("Could not update trusted devices.");}
        }
    }
    private void diagnostics(){
        NetworkChoice n=(NetworkChoice)addresses.getSelectedItem();
        long bytes=files.stream().mapToLong(File::length).sum();var checks=com.ak.neardrop.core.NetworkDiagnostics.inspect(directory,n==null?null:n.address,bytes);String report=checks.summary();
        Pairing p=recipients.isEmpty()?null:recipients.values().iterator().next();
        int option=JOptionPane.showOptionDialog(frame,report,"Local connection checks",JOptionPane.DEFAULT_OPTION,JOptionPane.INFORMATION_MESSAGE,null,new String[]{"Test paired receiver","Copy redacted report","Close"},"Close");
        if(option==1){
            try{
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(checks.export(false)),null);
                status.setText("Copied status without names, addresses or file paths.");
            }catch(IllegalStateException e){error("Clipboard busy. Try again.");}
        }
        if(option==0&&p==null)status.setText("Pair a receiver before testing its connection.");
        if(option==0&&p!=null)new Thread(()->{String result=com.ak.neardrop.core.NetworkDiagnostics.probe(p);onUi(()->JOptionPane.showMessageDialog(frame,result,"Connection check",JOptionPane.INFORMATION_MESSAGE));},"neardrop-diagnostics").start();
    }
    private void showClips(){
        if(live!=null){error("Disconnect clipboard sync before browsing history.");return;}
        while(state.clips){
            List<ClipHistory.Entry> items=snippets.list();
            if(items.isEmpty()){JOptionPane.showMessageDialog(frame,"No synced text in this session.");return;}
            items.sort((x,y)->Boolean.compare(y.pinned(),x.pinned()));
            String[] labels=new String[items.size()];
            for(int i=0;i<labels.length;i++){
                var entry=items.get(i);
                String text=snippets.read(entry).replaceAll("[\r\n]+"," ");
                labels[i]=(entry.pinned()?"★  ":"   ")+text.substring(0,Math.min(72,text.length()));
            }
            JList<String> list=new JList<>(labels);list.setSelectedIndex(0);list.setFixedCellHeight(36);
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            JScrollPane scroller=new JScrollPane(list);scroller.setPreferredSize(new Dimension(460,240));
            int action=JOptionPane.showOptionDialog(frame,scroller,"Clipboard history • cleared on exit",JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE,null,new String[]{"Copy","Pin / unpin","Clear all","Close"},"Close");
            if(action==2){snippets.clear();return;}
            if(list.getSelectedIndex()<0||action<0||action>=3)return;
            var entry=items.get(list.getSelectedIndex());
            if(action==1){snippets.pin(entry);continue;}
            if(live!=null){error("Disconnect clipboard sync first.");return;}
            try{Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(snippets.read(entry)),null);}
            catch(IllegalStateException e){error("Clipboard busy. Try again.");}
            return;
        }
    }
    private void checkUpdates(){
        if(JOptionPane.showConfirmDialog(frame,"Connect to GitHub to check for a newer NearDrop release? This is optional; file sharing works offline.","Check for updates",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
        status.setText("Checking GitHub release metadata…");
        new Thread(()->{try{
            com.ak.neardrop.core.UpdateManager.Release r=com.ak.neardrop.core.UpdateManager.check("0.6.3","Windows-x64-Setup.exe");
            onUi(()->{status.setText("Update check complete");if(!r.isNewer){JOptionPane.showMessageDialog(frame,"No newer compatible release found.","Updates",JOptionPane.INFORMATION_MESSAGE);return;}
                if(JOptionPane.showConfirmDialog(frame,"Version "+r.version+(r.prerelease?" (preview)":"")+"\n"+formatBytes(r.sizeBytes)+"\nDownload and verify the release? It will not install automatically.","Updates",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
                AtomicBoolean cancelled=new AtomicBoolean();JDialog dlg=new JDialog(frame,"Verifying update",false);dlg.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);JButton cancelDownload=Design.button("Cancel","close",false);cancelDownload.addActionListener(e->{cancelled.set(true);dlg.dispose();});JPanel panel=Design.stack();panel.add(label("Downloading and checking SHA-256…",15,true));panel.add(cancelDownload);dlg.setContentPane(panel);dlg.pack();dlg.setLocationRelativeTo(frame);dlg.setVisible(true);
                new Thread(()->{try{File f=com.ak.neardrop.core.UpdateManager.downloadVerified(r,new File(stateRoot,"updates"),cancelled);onUi(()->{dlg.dispose();if(cancelled.get())return;status.setText("Update hash verified; no installer executed.");JOptionPane.showMessageDialog(frame,"Verified download saved to:\n"+f.getAbsolutePath()+"\nReview the publisher and install manually.","Update downloaded",JOptionPane.INFORMATION_MESSAGE);});}catch(Exception ex){onUi(()->{dlg.dispose();if(!cancelled.get())error("Could not verify the release. No update installed.");});}},"neardrop-update-download").start();
            });
        }catch(Exception ex){onUi(()->{status.setText("Update check unavailable");error("No verified update metadata available for this installer. Try again later.");});}},"neardrop-updates").start();
    }
    private void networkGuide(){
        String[] options={"Wi-Fi settings","Mobile hotspot settings","Refresh network","Close"};
        String instruction="1. Put both devices on the same Wi-Fi. No internet access is needed.\n"+
            "2. Without a router, turn on Mobile hotspot on either device in system settings, then join it from the other.\n"+
            "    Some devices require a data connection to enable hotspot. NearDrop cannot change that.\n"+
            "3. Allow NearDrop / Java through Windows Firewall on Private networks if prompted.\n"+
            "4. Open Send on one device. On the other, open Receive and scan the sender QR.\n"+
            "If nothing appears, check guest network isolation, VPN and firewall; use QR on the same local network.";
        int result=JOptionPane.showOptionDialog(frame,instruction,"Offline connection guide",JOptionPane.DEFAULT_OPTION,JOptionPane.INFORMATION_MESSAGE,null,options,options[3]);
        if(result==0||result==1){
            if(!System.getProperty("os.name","").toLowerCase(Locale.ROOT).contains("win")){status.setText("Open your operating system network settings.");return;}
            try{new ProcessBuilder("cmd","/c","start","",result==0?"ms-settings:network-wifi":"ms-settings:network-mobilehotspot").start();}
            catch(IOException e){error("Open Windows Settings > Network & internet manually.");}
        }else if(result==2&&receiver==null&&!busyReceiver)refreshAddresses();
    }
    private void showInvite(boolean clipboard){
        if(sending!=null||receiveActive||busyReceiver||pairingInProgress)return;
        if(clipboard&&live!=null)return;
        endInvite();recipients.clear();pairInput.setText("");
        syncInvite=clipboard;
        refreshAddresses();
        inviteTitle.setText(clipboard?"Sync clipboard":"Connect a device");
        inviteHelp.setText(clipboard?"Scan in Send → Sync clipboard on Android":
            state.visible?"Scan or enter this code in Receive":"Scan this QR in Receive");
        senderPin.setFont(Design.font(30,true));
        refreshCode.setText(clipboard?"New QR":"New code");
        if(clipboard){
            clipboardView.add(pairingCard);
            status.setText("Scanning links both clipboards until disconnected. Avoid copying secrets.");
        }else{
            split.add(pairingCard,BorderLayout.WEST);
            status.setText("Choose Send once your device is connected.");
        }
        qr.setText("Creating QR…");
        refreshSendReady();
        showSendStep(clipboard?"invite":"review");
        startInvite();
    }
    private void showSendStep(String step){
        sendCards.show(sendViews,step);
        if(sendViews.isShowing())sendViews.enter();
    }
    private JPanel sendPage() {
        sendViews.setOpaque(false);
        JPanel choose=new JPanel(new GridBagLayout());choose.setOpaque(false);
        JPanel choices=Design.stack();
        choices.add(title("Send","Drop files here or choose an option."));
        choices.add(Box.createVerticalStrut(26));
        JButton sync=Design.button("Sync clipboard","phone",false);
        sync.addActionListener(e->{if(live!=null)status.setText("Already linked. Use Disconnect to end sync.");else showInvite(true);});
        for(JButton action:new JButton[]{pickFiles,sync}){
            action.setPreferredSize(new Dimension(396,68));
            action.setMaximumSize(new Dimension(396,68));
            action.setFont(Design.font(17,true));
            action.setHorizontalAlignment(SwingConstants.LEFT);
            action.setIconTextGap(18);
            action.setBorder(new EmptyBorder(12,22,12,22));
            action.setIcon(new Design.Symbol(action==pickFiles?"folder":"phone",Design.TEAL,26));
            choices.add(action);choices.add(Box.createVerticalStrut(14));
        }
        JPanel options=Design.card(32);options.add(choices);choose.add(options);sendViews.add(choose,"choose");
        JPanel review=Design.card(24);
        review.add(filesLabel,BorderLayout.NORTH);
        JScrollPane list=new JScrollPane(fileRows);list.setPreferredSize(new Dimension(400,230));
        list.setBorder(new EmptyBorder(12,0,12,0));list.getViewport().setBackground(PAPER);
        review.add(list);

        more.addActionListener(e->pickFiles.doClick());
        clearQueue.setText("Clear");
        clearQueue.addActionListener(e->{
            if(sending==null){files.clear();queueEntries.clear();syncQueue();updateFiles();}
        });
        addFolder.addActionListener(e->chooseFolder(true));
        JPanel bottom=Design.stack();
        sendLine.setMaximumSize(new Dimension(Integer.MAX_VALUE,6));sendLine.setForeground(new Color(0x159966));
        sendLine.setPreferredSize(new Dimension(200,6));
        lineText.setMaximumSize(new Dimension(Integer.MAX_VALUE,26));
        bottom.add(lineText);bottom.add(Box.createVerticalStrut(9));bottom.add(sendLine);
        bottom.add(Box.createVerticalStrut(14));
        JPanel actions=new JPanel(new BorderLayout(6,0));actions.setOpaque(false);
        JPanel controls=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));controls.setOpaque(false);
        for(JButton b:new JButton[]{more,addFolder,clearQueue}){
            b.setBorder(new EmptyBorder(11,9,11,9));b.setIconTextGap(5);controls.add(b);
        }
        actions.add(controls);actions.add(send,BorderLayout.EAST);bottom.add(actions);
        review.add(bottom,BorderLayout.SOUTH);
        split.setOpaque(false);split.add(review);
        sendViews.add(split,"review");
        clipboardView.setOpaque(false);sendViews.add(clipboardView,"invite");
        JPanel stack=Design.stack();pairingCard.setPreferredSize(new Dimension(350,430));
        refreshCode.addActionListener(e->showInvite(syncInvite));
        senderPin.setHorizontalAlignment(SwingConstants.CENTER);senderPin.setMaximumSize(new Dimension(310,48));
        qr.setPreferredSize(new Dimension(236,236));
        senderPin.setFont(Design.font(30,true));
        for(JComponent item:new JComponent[]{inviteTitle,inviteHelp,qr,senderPin,refreshCode}){
            stack.add(item);item.setAlignmentX(.5f);stack.add(Box.createVerticalStrut(6));
        }
        JPanel center=new JPanel(new GridBagLayout());center.setOpaque(false);center.add(stack);pairingCard.add(center);
        javax.swing.TransferHandler handler=new javax.swing.TransferHandler(){
            @Override public boolean canImport(TransferSupport support){return sending==null && support.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor);}
            @Override public boolean importData(TransferSupport support){if(!canImport(support))return false;try{
                List<?> incoming=(List<?>)support.getTransferable().getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor);List<File> newFiles=new ArrayList<>();for(Object item:incoming)if(item instanceof File)newFiles.add((File)item);addFiles(newFiles);return true;
            }catch(Exception e){return false;}}
        };
        choose.setTransferHandler(handler);review.setTransferHandler(handler);
        pickFiles.addActionListener(e->{
            frame.setEnabled(false);
            new Thread(()->{
                try{
                    File[] chosen=Library.choose();
                    if(chosen.length>0)onUi(()->addFiles(Arrays.asList(chosen)));
                }catch(Exception ex){
                    onUi(()->{
                        frame.setEnabled(true);
                        File[] chosen=Design.chooseFiles(frame,"Choose files to send",true);
                        if(chosen.length>0)addFiles(Arrays.asList(chosen));
                    });
                }finally{onUi(()->{frame.setEnabled(true);frame.toFront();});}
            },"Windows file picker").start();
        });
        send.addActionListener(e->{
            if(!recipients.isEmpty())sendFiles();
            else showInvite(false);
        });
        updateFiles();return sendViews;
    }
    private void setPair(String code){
        Pairing pairing=Pairing.parse(code);
        if(!multipleRecipients){
            recipients.clear();
            endInvite();
            inviteTitle.setText("Connected");
            inviteHelp.setText("Ready for this transfer");
            qr.setIcon(new Design.Symbol("phone",new Color(0x159966),62));
            qr.setText("");senderPin.setText(pairing.host);senderPin.setFont(Design.font(18,true));
            qr.setPreferredSize(new Dimension(236,90));senderPin.setPreferredSize(null);
        }
        String key=pairing.host+":"+pairing.port;
        if(!recipients.containsKey(key)&&recipients.size()>=8){error("Maximum 8 receivers.");return;}
        recipients.put(key,pairing);pairInput.setText(pairing.encode());
        pairState.setText(recipients.size()==1?"Device code ready":recipients.size()+" receivers ready");
        pairDetail.setText(pairing.host+" · verified when sending");
        status.setText("Device connected • Select Send to transfer your files.");refreshSendReady();
    }
    private String queuedName(File f){LocalState.Entry e=queueEntries.get(f);return e==null?f.getName():e.name;}
    private void persistState(){try{state.save();}catch(IOException e){status.setText("Could not save local state; check device storage.");}}
    private void syncQueue(){List<LocalState.Entry> q=new ArrayList<>();for(File f:files){LocalState.Entry e=queueEntries.get(f);if(e!=null)q.add(e);}state.setQueue(q);persistState();}
    private void addFiles(Collection<File> candidates){
        if(sending!=null)return;boolean added=false;int skipped=0;
        for(File f:candidates){
            try{
                List<TransferEngine.SendFile> selected=f.isDirectory()?TransferEngine.folder(f):Collections.singletonList(new TransferEngine.SendFile(f,queuedName(f)));
                if(files.size()+selected.size()>100){status.setText("Folder exceeds the 100-file queue limit.");continue;}
                for(TransferEngine.SendFile part:selected){
                    File source=part.file.getCanonicalFile();String name=part.name;
                    if(java.nio.file.Files.isSymbolicLink(part.file.toPath())||!source.isFile()||!source.canRead()||files.contains(source)||files.stream().anyMatch(old->queuedName(old).equalsIgnoreCase(name))){skipped++;continue;}
                    files.add(source);queueEntries.put(source,new LocalState.Entry(source,name));added=true;
                }
            }catch(Exception ex){skipped++;status.setText("Skipped a folder or file that could not safely be read.");}
        }
        if(added){
            syncQueue();updateFiles();
            if(recipients.isEmpty()&&invite==null)showInvite(false);
            else showSendStep("review");
        }
        if(skipped>0)status.setText("Skipped unreadable or duplicate paths. Existing queue retained.");
        else if(!added)status.setText("No new readable files selected (maximum 100).");
    }
    private void shareText(){
        JTextArea area=new JTextArea(6,34);area.setLineWrap(true);area.setWrapStyleWord(true);
        JPanel panel=Design.stack();panel.add(label("Enter or paste text to share",17,true));panel.add(new JScrollPane(area));
        if(JOptionPane.showConfirmDialog(frame,panel,"Share text",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION){
            try{File staged=ClipboardShare.stage(new File(stateRoot,"clipboard"),area.getText());addFiles(Collections.singletonList(staged));}
            catch(Exception ex){error("Enter a non-empty message within the text size limit.");}
        }
    }
    private void previewFile(File f){
        try{
            String n=f.getName().toLowerCase(Locale.ROOT);
            if(n.matches(".*\\.(txt|csv|md|log|json)$")){
                if(f.length()>65536||java.nio.file.Files.isSymbolicLink(f.toPath()))throw new IOException("Text preview exceeds 64 KiB");byte[] text;try(InputStream in=java.nio.file.Files.newInputStream(f.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)){text=in.readNBytes(65537);}if(text.length>65536)throw new IOException("Large text");JTextArea area=new JTextArea(new String(text,java.nio.charset.StandardCharsets.UTF_8),18,52);area.setEditable(false);area.setLineWrap(true);JOptionPane.showMessageDialog(frame,new JScrollPane(area),f.getName(),JOptionPane.PLAIN_MESSAGE);
            }else if(n.matches(".*\\.(png|jpg|jpeg|gif)$")){
                try(javax.imageio.stream.ImageInputStream in=ImageIO.createImageInputStream(f)){java.util.Iterator<javax.imageio.ImageReader> readers=ImageIO.getImageReaders(in);
                    if(!readers.hasNext())throw new IOException("Unsupported image");javax.imageio.ImageReader reader=readers.next();try{reader.setInput(in,true,true);int w=reader.getWidth(0),h=reader.getHeight(0);if(w<=0||h<=0||w>40000||h>40000)throw new IOException("Image too large");int factor=Math.max(1,Math.max(w,h)/600+1);javax.imageio.ImageReadParam param=reader.getDefaultReadParam();param.setSourceSubsampling(factor,factor,0,0);JOptionPane.showMessageDialog(frame,new JLabel(new ImageIcon(reader.read(0,param))),f.getName(),JOptionPane.PLAIN_MESSAGE);}finally{reader.dispose();}}
            }else JOptionPane.showMessageDialog(frame,f.getName()+"\n"+formatBytes(f.length())+"\nUse Open file for this format.","File information",JOptionPane.INFORMATION_MESSAGE);
        }catch(Exception ex){error("This file cannot be previewed safely.");}
    }
    private void updateFiles(){
        if(files.isEmpty()){endInvite();recipients.clear();pairInput.setText("");showSendStep("choose");}
        fileRows.removeAll();rowBars.clear();rowCaptions.clear();long total=0;
        if(files.isEmpty()){JLabel hint=label("No files selected. Drop or browse to begin.",14,false);hint.setBorder(new EmptyBorder(18,16,18,16));fileRows.add(hint);}
        for(File f:files){LocalState.Entry entry=queueEntries.get(f);long size=entry==null?f.length():entry.size;total+=size;JPanel row=new JPanel(new BorderLayout(10,0));row.setBackground(PAPER);row.setBorder(new EmptyBorder(8,12,8,8));
            JPanel info=Design.stack();JLabel name=new JLabel(queuedName(f),new Design.Symbol(queuedName(f).toLowerCase(Locale.ROOT).matches(".*\\.(png|jpg|jpeg|webp|gif|zip)$")?"image":"file",INK,28),SwingConstants.LEFT);name.setForeground(INK);name.setFont(Design.font(14,true));name.setToolTipText(f.getAbsolutePath());info.add(name);
            if(sending!=null){JProgressBar bar=new JProgressBar(0,1000);bar.setForeground(MINT);bar.setMaximumSize(new Dimension(Integer.MAX_VALUE,8));bar.setPreferredSize(new Dimension(0,8));JLabel caption=label("Waiting…",11,false);info.add(bar);info.add(caption);rowBars.put(queuedName(f),bar);rowCaptions.put(queuedName(f),caption);RowState t=tracked.get(queuedName(f));if(t!=null)setRowProgress(queuedName(f),t);}
            Library.thumbnail(f,name,32);
            name.setTransferHandler(new TransferHandler(){
                protected java.awt.datatransfer.Transferable createTransferable(JComponent component){
                    List<File> snapshot=new ArrayList<>(files);
                    return new java.awt.datatransfer.Transferable(){
                        public java.awt.datatransfer.DataFlavor[] getTransferDataFlavors(){return new java.awt.datatransfer.DataFlavor[]{java.awt.datatransfer.DataFlavor.javaFileListFlavor};}
                        public boolean isDataFlavorSupported(java.awt.datatransfer.DataFlavor flavor){return java.awt.datatransfer.DataFlavor.javaFileListFlavor.equals(flavor);}
                        public Object getTransferData(java.awt.datatransfer.DataFlavor flavor)throws java.awt.datatransfer.UnsupportedFlavorException{
                            if(!isDataFlavorSupported(flavor))throw new java.awt.datatransfer.UnsupportedFlavorException(flavor);
                            return snapshot;
                        }
                    };
                }
                public int getSourceActions(JComponent source){return COPY;}
            });
            name.addMouseMotionListener(new MouseMotionAdapter(){
                public void mouseDragged(MouseEvent event){
                    if(sending!=null)return;
                    TransferHandler drag=name.getTransferHandler();
                    if(name.getIcon() instanceof ImageIcon icon)drag.setDragImage(icon.getImage());
                    drag.exportAsDrag(name,event,TransferHandler.COPY);
                }
            });
            MouseAdapter hold=new MouseAdapter(){
                final javax.swing.Timer timer=new javax.swing.Timer(480,e->findNearby());
                public void mousePressed(MouseEvent e){
                    if(SwingUtilities.isLeftMouseButton(e)&&sending==null){timer.setRepeats(false);timer.restart();}
                }
                public void mouseReleased(MouseEvent e){timer.stop();}
                public void mouseExited(MouseEvent e){timer.stop();}
            };
            for(JComponent target:new JComponent[]{row,info,name}){
                target.addMouseListener(hold);target.setToolTipText("Hold to choose a receiver for all queued files");
            }
            row.add(info);
            JPanel end=new JPanel(new FlowLayout(FlowLayout.RIGHT,8,0));end.setOpaque(false);end.add(label(formatBytes(size),13,false));
            JButton remove=Design.button("","close",false);remove.setToolTipText("Remove "+queuedName(f));remove.setEnabled(sending==null);remove.addActionListener(e->{if(sending==null){files.remove(f);queueEntries.remove(f);syncQueue();send.setText("Send");updateFiles();}});end.add(remove);row.add(end,BorderLayout.EAST);row.setMaximumSize(new Dimension(Integer.MAX_VALUE,sending==null?56:76));fileRows.add(row);
            JSeparator divider=new JSeparator();divider.setMaximumSize(new Dimension(Integer.MAX_VALUE,1));fileRows.add(divider);
        }
        filesLabel.setText("Selected files ("+files.size()+")  ·  Total: "+formatBytes(total));filesLabel.setFont(Design.font(15,true));filesLabel.setForeground(INK);fileRows.revalidate();fileRows.repaint();refreshSendReady();
    }
    private void chooseDirectory(){
        if(receiver!=null||busyReceiver){error("Stop receiving before changing the destination.");return;}
        chooseFolder(false);
    }
    private void chooseFolder(boolean sendingFolder){
        frame.setEnabled(false);
        new Thread(()->{
            try{
                File selected=Library.folder();
                onUi(()->{
                    if(selected==null)return;
                    if(sendingFolder)addFiles(Collections.singletonList(selected));
                    else{
                        directory=selected;directoryLabel.setText(directory.getAbsolutePath());
                        settingsFolder.setText(directory.getAbsolutePath());state.destination=directory;persistState();
                    }
                });
            }catch(Exception ex){onUi(()->status.setText("Could not open the folder picker. Drop a folder onto Send."));}
            finally{onUi(()->{frame.setEnabled(true);frame.toFront();});}
        },"Windows folder picker").start();
    }
    private JPanel receivePage() {
        JPanel outer=new JPanel(new GridBagLayout());outer.setOpaque(false);
        JPanel card=Design.card(28);
        card.add(title("Receive files","Use the same Wi-Fi or hotspot on both devices."),BorderLayout.NORTH);
        JPanel content=Design.stack();
        JTextField digits=Design.pinField();
        digits.getAccessibleContext().setAccessibleName("Six-digit sender code");
        JPanel codeEntry=new JPanel(new BorderLayout(12,0));codeEntry.setOpaque(false);
        codeEntry.add(digits);codeEntry.add(pasteCode,BorderLayout.EAST);
        codeEntry.setPreferredSize(new Dimension(500,64));
        pasteCode.setText("Connect");
        digits.setFont(Design.font(28,true).deriveFont(java.util.Map.of(java.awt.font.TextAttribute.TRACKING,.22f)));
        digits.putClientProperty("JTextField.placeholderText","• • • • • •");
        receiveHint.setMaximumSize(new Dimension(Integer.MAX_VALUE,30));
        content.add(Box.createVerticalStrut(24));content.add(label("SIX-DIGIT CODE",12,true));
        content.add(Box.createVerticalStrut(8));content.add(codeEntry);
        pasteCode.addActionListener(e->{String code=digits.getText();digits.setText("");joinSender(null,code);});
        digits.addActionListener(e->pasteCode.doClick());
        content.add(Box.createVerticalStrut(16));content.add(receiveHint);
        content.add(Box.createVerticalStrut(16));
        JScrollPane incomingScroll=new JScrollPane(incomingRows);
        incomingScroll.setPreferredSize(new Dimension(500,108));incomingScroll.setBorder(null);
        incomingScroll.setOpaque(false);incomingScroll.getViewport().setOpaque(false);
        content.add(incomingScroll);rebuildIncoming();
        card.add(content);
        JPanel destination=new JPanel(new BorderLayout(12,0));destination.setOpaque(false);
        directoryLabel.setFont(Design.font(13,false));directoryLabel.setForeground(MUTED);
        directoryLabel.setPreferredSize(new Dimension(270,26));
        destination.add(directoryLabel);destination.add(row(start,stop),BorderLayout.EAST);
        card.add(destination,BorderLayout.SOUTH);outer.add(card);
        folder.addActionListener(e -> chooseDirectory());
        start.addActionListener(e -> {refreshAddresses();startReceiving();});
        stop.addActionListener(e -> { closeReceiver(); receivingButtons(false); status.setText("Receiving stopped. Verified partial data is retained for secure resume."); });
        return outer;
    }
    private void findNearby(){
        if(sending!=null||receiveActive||busyReceiver||pairingInProgress){error("Finish the current operation first.");return;}
        pairingInProgress=true;nearby.setEnabled(false);status.setText("Looking for devices with Receive open…");
        new Thread(()->{try{List<Discovery.Nearby> devices=Discovery.scan(2000);onUi(()->chooseNearby(devices));}
            catch(Exception e){onUi(()->{finishPairing();error("Nearby discovery failed. Use QR or manual pairing.");});}
        },"neardrop-discover").start();
    }
    private void finishPairing(){pairingInProgress=false;nearby.setEnabled(sending==null&&!receiveActive);refreshSendReady();}
    private void chooseNearby(List<Discovery.Nearby> devices){
        if(!pairingInProgress||sendCloseRequested){finishPairing();return;}
        finishPairing();
        if(devices.isEmpty()){status.setText("Open Receive nearby, then try again.");return;}
        JDialog dialog=new JDialog(frame,"Choose a receiver for your queue",true);
        JPanel rings=Design.stack();
        populateRings(rings,devices,d->{dialog.dispose();pairNearby(d);});
        dialog.add(new JScrollPane(rings));dialog.setSize(430,340);dialog.setLocationRelativeTo(frame);
        dialog.setVisible(true);dialog.dispose();
    }
    private void pairNearby(Discovery.Nearby device){pairNearby(device,null);}
    private void pairNearby(Discovery.Nearby device,String typed){
        if(sending!=null||receiveActive||busyReceiver||pairingInProgress||sendCloseRequested)return;pairingInProgress=true;nearby.setEnabled(false);
        final boolean remembered=device!=null&&trusted!=null&&trusted.matches(device);
        final String code;
        if(remembered){code=null;}else{
            String input=typed!=null?typed:JOptionPane.showInputDialog(frame,"Enter the six digits shown on the receiving device.","Verify receiving device",JOptionPane.QUESTION_MESSAGE);
            if(input==null){finishPairing();return;}
            code=input.trim().replace(" ","").replace("-","").replace("·","").toUpperCase(Locale.ROOT);
            if(!code.matches("[0-9]{6}")){finishPairing();error("Enter exactly the six digits displayed on the receiver.");return;}
        }
        String request=Discovery.sixDigits();AtomicBoolean dismissed=new AtomicBoolean();
        JDialog wait=new JDialog(frame,"Pair with nearby device",false);wait.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        JPanel content=Design.stack();content.setBorder(new EmptyBorder(18,18,18,18));content.add(label("Confirm this code on your receiver",18,true));
        content.add(Box.createVerticalStrut(8));content.add(label(request,32,true));content.add(Box.createVerticalStrut(8));content.add(label("Waiting for explicit approval…",14,false));
        JButton abort=Design.button("Cancel pairing","close",false);content.add(Box.createVerticalStrut(12));content.add(abort);
        Runnable cancelPair=()->{dismissed.set(true);wait.dispose();finishPairing();status.setText("Pairing cancelled.");};
        abort.addActionListener(e->cancelPair.run());wait.addWindowListener(new WindowAdapter(){@Override public void windowClosing(WindowEvent event){cancelPair.run();}});
        wait.setContentPane(content);wait.pack();wait.setLocationRelativeTo(frame);wait.setVisible(true);
        new Thread(()->{
            try{
                Discovery.VerifiedConnection verified=remembered?null:Discovery.byPin(device,code,pcName,request,dismissed);
                Pairing p=remembered?Discovery.connectTrusted(device,trusted,pcName,request,dismissed):verified.pairing;
                onUi(()->{wait.dispose();if(!dismissed.get()){finishPairing();setPair(p.encode());pairState.setText(recipients.size()+" verified receiver(s)");pairDetail.setText("Receiver approved this verified device.");
                    if(verified!=null&&trusted!=null&&JOptionPane.showConfirmDialog(frame,"Remember "+verified.name+" for faster future pairing? All transfers still require approval.","Trusted device",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION){try{trusted.rememberVerified(verified);}catch(IOException ex){error("Device was paired, but its identity could not be saved.");}}
                }});
            }catch(Exception e){onUi(()->{wait.dispose();if(!dismissed.get()){finishPairing();status.setText("Pairing not completed.");error("Could not verify or pair. Check receiver code and approval.");}});}
        },"neardrop-pair").start();
    }
    private final AtomicBoolean pairingPrompt=new AtomicBoolean();
    private boolean approvePair(String senderName,String senderHost,String requestCode){
        return approveConnection(senderName,senderHost,requestCode,-1);
    }
    private boolean confirmPanel(JPanel content,String title,String action,int timeout){
        JDialog dialog=new JDialog(frame,title,true);
        JPanel sheet=Design.card(24);sheet.add(content);
        JButton decline=Design.button("Decline","close",false),accept=Design.button(action,"receive",true);
        AtomicBoolean accepted=new AtomicBoolean();
        decline.addActionListener(e->dialog.dispose());
        accept.addActionListener(e->{accepted.set(true);dialog.dispose();});
        sheet.add(row(decline,accept),BorderLayout.SOUTH);
        dialog.setContentPane(sheet);dialog.pack();dialog.setLocationRelativeTo(frame);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        javax.swing.Timer timer=new javax.swing.Timer(timeout,e->dialog.dispose());
        if(timeout>0){timer.setRepeats(false);timer.start();}
        dialog.setVisible(true);timer.stop();dialog.dispose();return accepted.get();
    }
    private boolean approveConnection(String senderName,String senderHost,String requestCode,int epoch){
        if(!pairingPrompt.compareAndSet(false,true))return false;
        java.util.concurrent.CountDownLatch latch=new java.util.concurrent.CountDownLatch(1);
        AtomicBoolean approved=new AtomicBoolean(),expired=new AtomicBoolean();
        onUi(()->{
            if(expired.get()||(epoch<0?receiver==null:generation!=epoch||sending!=null)||sendCloseRequested){latch.countDown();return;}
            JPanel content=Design.stack();
            content.add(title("Check the code","Approve only if these digits match on the other device."));
            content.add(Box.createVerticalStrut(18));
            content.add(label(requestCode,34,true));
            content.add(Box.createVerticalStrut(12));
            JLabel device=label("",14,false);device.putClientProperty("html.disable",true);
            device.setText(senderName+"  •  "+senderHost);content.add(device);
            boolean yes=confirmPanel(content,"Connect device","Connect",24000);
            approved.set(yes&&!expired.get()&&(epoch<0?receiver!=null:generation==epoch&&sending==null));
            latch.countDown();
        });
        try{if(!latch.await(27,java.util.concurrent.TimeUnit.SECONDS)){expired.set(true);return false;}return approved.get();}
        catch(InterruptedException e){Thread.currentThread().interrupt();return false;}
        finally{pairingPrompt.set(false);}
    }
    private void sendFiles(){
        if(sending!=null||receiveActive||busyReceiver||pairingInProgress||sendCloseRequested){error("Finish the current operation first.");return;}
        if(files.isEmpty()||files.size()>100){error("Choose between one and 100 files.");return;}
        final List<Pairing> pairs=new ArrayList<>(recipients.values());if(pairs.isEmpty()){error("Find a receiver or scan the sender QR from Receive.");return;}
        for(File f:files){LocalState.Entry entry=queueEntries.get(f);if(entry==null||!entry.valid()){error("The source changed: "+f.getName()+". Remove it and select the current file before sending.");return;}}
        List<TransferEngine.SendFile> list=new ArrayList<>();for(File f:files)list.add(new TransferEngine.SendFile(f,queuedName(f)));
        AtomicBoolean flag=new AtomicBoolean(false);sending=flag;resetProgress();
        for(File f:files)tracked.put(queuedName(f),new RowState(queueEntries.get(f).size));
        setSending(true);rebuildIncoming();pairState.setText("Connecting…");pairDetail.setText("TLS verification and approval pending.");
        final int streams=3;
        sendThread=new Thread(()->{
            try{
                int successes=0;
                for(int i=0;i<pairs.size();i++){
                    if(flag.get())throw new IOException("Paused");
                    final int peer=i+1;
                    SwingUtilities.invokeAndWait(()->{resetProgress();for(TransferEngine.SendFile f:list)tracked.put(f.name,new RowState(f.file.length()));pairDetail.setText("Receiver "+peer+" of "+pairs.size());updateFiles();});
                    final AtomicBoolean peerStop=new AtomicBoolean();Thread watch=new Thread(()->{try{while(!peerStop.get()){if(flag.get()){peerStop.set(true);return;}Thread.sleep(100);}}catch(InterruptedException ignored){}},"neardrop-peer-cancel");watch.setDaemon(true);watch.start();
                    try{TransferEngine.sendAdaptiveBatch(pairs.get(i),list,listener(false),peerStop,streams);successes++;}catch(Exception ex){if(flag.get())throw ex;onUi(()->status.setText("Receiver "+peer+" failed; continuing to next."));}finally{peerStop.set(true);watch.interrupt();}

                }
                final int done=successes;
                onUi(()->{if(done==pairs.size()){for(File f:new ArrayList<>(files)){queueEntries.remove(f);files.remove(f);}}finishSending();status.setText(done+" / "+pairs.size()+" receivers completed. "+(done==pairs.size()?"Queue complete.":"Queue retained for retry."));pairState.setText("Transfer ended");pairDetail.setText("Each receiver decides on its files.");});
            }catch(Exception e){onUi(()->{finishSending();status.setText(flag.get()?"Paused. Your pending queue is saved.":"Transfer interrupted. Pair again if needed and resume the queue.");pairState.setText("Connection ended");pairDetail.setText("Pending files retained; fresh pairing may be needed.");});}
        },"neardrop-send");sendThread.start();
    }
    private void finishSending(){
        recipients.clear();pairInput.setText("");progressControls.setVisible(false);
        sending=null;sendThread=null;syncQueue();setSending(false);
        if(!files.isEmpty()&&navItems.get("send").isSelected())showInvite(false);
    }
    private void startReceiving(){
        if(busyReceiver||receiver!=null||sending!=null||pairingInProgress||sendCloseRequested)return;
        NetworkChoice picked=(NetworkChoice)addresses.getSelectedItem();
        if(picked==null){receiveHint.setText("Connect to Wi-Fi or a hotspot, then start receiving.");return;}
        if(!directory.exists()&&!directory.mkdirs()){error("Cannot create destination folder.");return;}
        if(!directory.isDirectory()||!directory.canWrite()){error("Choose a writable folder.");return;}
        busyReceiver=true;send.setEnabled(false);start.setEnabled(false);folder.setEnabled(false);addresses.setEnabled(false);nearby.setEnabled(false);
        new Thread(()->{
            try{
                TransferEngine.Receiver r=TransferEngine.listen(picked.address,directory,listener(true));
                if(sendCloseRequested){r.close();return;}receiver=r;
                String nearbyCode=null;try{advert=Discovery.advertise(r.pairing(),pcName,this::approvePair,new File(stateRoot,"identity"));advert.visible(state.visible);nearbyCode=state.visible?advert.pin():null;}
                catch(Exception e){/* QR/manual pairing still available. */}
                String nc=nearbyCode;
                onUi(()->{if(receiver!=r)return;busyReceiver=false;receivingButtons(true);
                    discoveryCode.setText(nc==null?"":nc);
                    discoveryStatus.setText(nc==null?"":"Only if a sender selects you, give them this code");

                    status.setText("Ready to receive. Approve incoming files before transfer.");});
            }catch(Exception e){onUi(()->{busyReceiver=false;closeReceiver();receivingButtons(false);error("Could not start receiving. Check local network and receive folder.");});}
        },"neardrop-listen").start();
    }
    private void closeReceiver(){
        Discovery.Advertiser a=advert;advert=null;if(a!=null)try{a.close();}catch(Exception ignored){}
        TransferEngine.Receiver r=receiver;receiver=null;if(r!=null)try{r.close();}catch(Exception ignored){}
    }
    private void receivingButtons(boolean active){
        receiveActive=active;stop.setVisible(active);start.setVisible(!active);stop.setEnabled(active);start.setEnabled(!active&&!pairingInProgress);
        folder.setEnabled(!active);addresses.setEnabled(!active);refreshSendReady();nearby.setEnabled(!active&&sending==null&&!pairingInProgress);
        pasteCode.setEnabled(active);
        if(active){
            tracked.clear();rebuildIncoming();
            receiveHint.setText("Enter the code shown on the sending device.");
        }
        if(!active){
            progressControls.setVisible(false);discoveryCode.setText("");
            discoveryStatus.setText("Start receiving to find nearby senders.");

        }
    }
    private void refreshSendReady(){
        boolean paired=!recipients.isEmpty();
        clearQueue.setVisible(!files.isEmpty());
        clearDevices.setVisible(paired);
        clearQueue.setEnabled(sending==null);
        clearDevices.setEnabled(sending==null);
        boolean ready=paired&&!files.isEmpty()&&sending==null&&!receiveActive&&!busyReceiver&&!pairingInProgress;
        send.setEnabled(ready);send.setText(sending==null?"Send":"Sending");
        send.putClientProperty("connectionColor",new Color(paired?0x08784f:0xb82d3d));
        send.setDisabledIcon(new Design.Symbol("plane",Color.WHITE,22));
        send.repaint();
        refreshCode.setEnabled(sending==null);more.setEnabled(sending==null);addFolder.setEnabled(sending==null);
        if(sending==null){
            sendLine.setValue(0);
            lineText.setText(paired?"Connected • Ready to send":"Waiting for connection");
            lineText.setForeground(paired?new Color(Design.dark?0x52dfa2:0x08784f):new Color(Design.dark?0xff929c:0xb82d3d));
        }
    }
    private void setSending(boolean active){
        refreshSendReady();if(active)lineText.setText("Preparing files…");pickFiles.setEnabled(!active);nearby.setEnabled(!active&&!receiveActive&&!pairingInProgress);
        pairInput.setEditable(!active);updateFiles();cancel.setEnabled(active);start.setEnabled(!active&&!receiveActive);
    }
    private boolean approveFiles(List<String> descriptions,List<String> names,List<Long> sizes){
        return approveFiles(descriptions,names,sizes,Collections.emptyList());
    }
    private boolean approveFiles(List<String> descriptions,List<String> names,List<Long> sizes,List<TransferEngine.Offer> offers){
        final AtomicBoolean accepted=new AtomicBoolean();
        Runnable ask=()->{
            if(receiver==null&&!busyReceiver)return;
            DefaultListModel<String> model=new DefaultListModel<>();for(String d:descriptions)model.addElement(d);
            JList<String> filesView=new JList<>(model);filesView.setFont(Design.font(13,false));filesView.setVisibleRowCount(Math.min(8,descriptions.size()));
            JScrollPane sc=new JScrollPane(filesView);sc.setPreferredSize(new Dimension(520,Math.max(70,Math.min(180,descriptions.size()*24+12))));
            JPanel panel=Design.stack();
            panel.add(label(descriptions.size()==1?"Receive this file?":"Receive "+descriptions.size()+" files?",23,true));
            panel.add(Box.createVerticalStrut(6));
            panel.add(label("Destination: "+directory.getAbsolutePath(),13,false));panel.add(Box.createVerticalStrut(8));panel.add(sc);
            panel.add(Box.createVerticalStrut(8));panel.add(label("Matching interrupted files can resume from verified data.",13,false));
            if(offers.stream().anyMatch(o->o.preview!=null)){
                panel.add(label("Sender previews • select a file to inspect",13,true));
                JLabel hint=label("",14,false);hint.putClientProperty("html.disable",true);
                panel.add(hint);
                filesView.addListSelectionListener(e->{
                    int index=filesView.getSelectedIndex();if(index<0)return;
                    byte[] sample=offers.get(index).preview;
                    hint.setIcon(sample!=null&&sample.length==12288?Library.icon(sample,72):null);
                    hint.setText(sample==null?"No preview":sample.length==12288?"":Previews.excerpt(sample).replaceAll("(?s)^(.{60}).+$","$1…"));
                });
                filesView.setSelectedIndex(0);
            }
            accepted.set(confirmPanel(panel,"Incoming files","Receive",0));
            if(accepted.get()&&(receiver!=null||busyReceiver)){resetProgress();for(int i=0;i<names.size();i++)tracked.put(names.get(i),new RowState(sizes.get(i)));go("receive");rebuildIncoming();status.setText("Accepted · "+names.size()+" exact file(s)");}
            else accepted.set(false);
        };
        try{if(SwingUtilities.isEventDispatchThread())ask.run();else SwingUtilities.invokeAndWait(ask);}catch(Exception ignored){return false;}
        return accepted.get();
    }
    private TransferEngine.Listener listener(boolean incoming){
        return new TransferEngine.Listener(){
            public boolean singleBatch(){return incoming;}
            public void batchFinished(TransferEngine.Receiver session){
                onUi(()->{
                    if(receiver!=session)return;
                    closeReceiver();receivingButtons(false);
                    receiveHint.setText("Transfer complete. Start again for a new code.");
                    status.setText("Files processed • Connection closed");
                });
            }
            public byte[] preview(File file,String name){return null;}

            public boolean accept(String name,long bytes){return !incoming||approveFiles(Collections.singletonList(name+"  ·  "+formatBytes(bytes)),Collections.singletonList(name),Collections.singletonList(bytes));}
            public boolean acceptBatch(List<TransferEngine.Offer> offers){
                if(!incoming)return true;List<String> desc=new ArrayList<>(),names=new ArrayList<>();List<Long> sizes=new ArrayList<>();
                for(TransferEngine.Offer offer:offers){names.add(offer.name);sizes.add(offer.bytes);desc.add(offer.name+"  ·  "+formatBytes(offer.bytes)+"  ·  "+offer.sha256.substring(0,12));}
                return approveFiles(desc,names,sizes,offers);
            }
            public TransferEngine.DuplicatePolicy duplicate(TransferEngine.Offer offer,File existing){
                if(!incoming)return TransferEngine.DuplicatePolicy.RENAME;
                final TransferEngine.DuplicatePolicy[] choice={TransferEngine.DuplicatePolicy.SKIP};
                try{SwingUtilities.invokeAndWait(()->{Object[] options={"Keep both (rename)","Skip","Replace existing"};int selected=JOptionPane.showOptionDialog(frame,"A different file already exists at:\n"+existing.getAbsolutePath()+"\nChoose what to do with "+offer.name,"Duplicate file",JOptionPane.DEFAULT_OPTION,JOptionPane.QUESTION_MESSAGE,null,options,options[0]);choice[0]=selected==0?TransferEngine.DuplicatePolicy.RENAME:selected==2?TransferEngine.DuplicatePolicy.REPLACE:TransferEngine.DuplicatePolicy.SKIP;});}catch(Exception ex){}
                return choice[0];
            }
            public void skipped(String name,long bytes){onUi(()->{RowState t=tracked.computeIfAbsent(name,k->new RowState(bytes));t.done=t.total;t.confirmed=true;displayProgress(name,t.total,t.total);status.setText("Receiver skipped "+name);});}
            public void progress(String name,long done,long total){onUi(()->displayProgress(name,done,total));}
            public void completed(String name,File file){onUi(()->{
                RowState t=tracked.computeIfAbsent(name,k->new RowState(file.length()));t.confirmed=true;t.done=t.total;
                if(incoming)record("Received",name,file.length(),file);
                else{
                    File queued=files.stream().filter(f->queuedName(f).equals(name)).findFirst().orElse(null);
                    if(queued!=null){LocalState.Entry e=queueEntries.get(queued);state.record("Sent",name,e==null?queued.length():e.size,queued);persistState();reloadHistory();}
                }
                displayProgress(name,t.total,t.total);
            });}
            public void status(String message){onUi(()->{status.setText(message);if(incoming&&message.startsWith("Pairing expired")){closeReceiver();receivingButtons(false);}});}
        };
    }
    private void resetProgress(){cancel.setVisible(sending!=null);progressControls.setVisible(true);tracked.clear();rebuildIncoming();progress.setValue(0);lastBytes=0;lastTime=0;speed.setText("Preparing…");}
    private void rebuildIncoming(){
        incomingRows.removeAll();incomingBars.clear();incomingCaptions.clear();
        if(tracked.isEmpty()||sending!=null){
            JLabel empty=label("Incoming files will appear here.",14,false);
            empty.setIcon(new Design.Symbol("folder",Design.TEAL,26));empty.setIconTextGap(12);
            empty.setBorder(new EmptyBorder(18,4,14,4));incomingRows.add(empty);
        }
        else for(Map.Entry<String,RowState> entry:tracked.entrySet()){
            JPanel item=Design.stack();item.setBorder(new EmptyBorder(4,6,4,6));item.add(label(entry.getKey(),12,true));
            JProgressBar bar=new JProgressBar(0,1000);bar.setForeground(MINT);bar.setMaximumSize(new Dimension(Integer.MAX_VALUE,8));JLabel caption=label("Waiting…",11,false);
            item.add(bar);item.add(caption);incomingRows.add(item);incomingBars.put(entry.getKey(),bar);incomingCaptions.put(entry.getKey(),caption);setRowProgress(entry.getKey(),entry.getValue());
        }
        incomingRows.revalidate();incomingRows.repaint();
    }
    private void setRowProgress(String name,RowState t){updateBar(rowBars.get(name),rowCaptions.get(name),t);updateBar(incomingBars.get(name),incomingCaptions.get(name),t);}
    private void updateBar(JProgressBar bar,JLabel caption,RowState t){
        if(bar!=null)bar.setValue(t.confirmed?1000:t.total>0?(int)Math.min(999,t.done*1000.0/t.total):0);
        if(caption!=null)caption.setText(t.confirmed?"Verified":t.done>=t.total?"Verifying…":formatBytes(t.done)+" / "+formatBytes(t.total));
    }
    private void displayProgress(String name,long done,long total){
        RowState t=tracked.computeIfAbsent(name,k->new RowState(total));if(receiveActive&&!incomingBars.containsKey(name))rebuildIncoming();t.total=total;t.done=Math.max(0,Math.min(done,total));setRowProgress(name,t);
        long combined=0,all=0;int finished=0;for(RowState r:tracked.values()){combined+=r.done;all+=r.total;if(r.confirmed)finished++;}
        int fraction=all>0?(int)Math.min(1000,combined*1000.0/all):0;
        progress.setValue(finished==tracked.size()&&!tracked.isEmpty()?1000:Math.min(999,fraction));
        if(sending!=null){
            sendLine.setValue(progress.getValue());
            lineText.setText(progress.getValue()/10+"%   •   "+formatBytes(combined)+" of "+formatBytes(all));
        }
        if(progress.getValue()==1000 && (sending==null || recipients.size()<=1)){
            progressControls.setVisible(false);
            completion();
            status.setText("Transfer complete  •  "+finished+" verified  •  "+formatBytes(all));
        }
        long now=System.nanoTime();if(lastTime==0||combined<lastBytes){lastTime=now;lastBytes=combined;}
        if(now-lastTime>300_000_000L||done==total){
            double rate=(combined-lastBytes)*1e9/Math.max(1,now-lastTime);
            String eta=rate>0&&all>combined?" • "+(long)Math.ceil((all-combined)/rate)+"s left":"";
            speed.setText(finished+"/"+tracked.size()+" verified · "+formatBytes(combined)+" / "+formatBytes(all)+" · "+formatBytes((long)rate)+"/s"+eta);
            if(tray!=null)tray.setToolTip("NearDrop • "+fraction/10+"%"+eta);lastBytes=combined;lastTime=now;
        }else if(speed.getText().isEmpty())speed.setText(finished+"/"+tracked.size()+" verified · "+formatBytes(combined)+" / "+formatBytes(all));
    }
    private void record(String direction,String name,long bytes,File file){state.record(direction,name,bytes,file);persistState();reloadHistory();}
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
        networkStatus.setText(all.isEmpty()?"○  No local network":"●  Local network available");nearbyNet.setText(all.isEmpty()?"Connect Wi-Fi or hotspot":"Connected to local network");networkStatus.setForeground(all.isEmpty()?MUTED:Design.INK);if(all.isEmpty())status.setText("Connect Wi-Fi or hotspot to receive files.");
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
    private static void checkButtons(Container parent,String tab){
        for(Component child:parent.getComponents()){
            if(!child.isVisible())continue;
            if(child instanceof JButton b && b.getText()!=null && !b.getText().isEmpty() &&
                    (b.getX()<0 || b.getY()<0 || b.getX()+b.getWidth()>parent.getWidth() ||
                     b.getY()+b.getHeight()>parent.getHeight() || b.getWidth()<b.getPreferredSize().width))
                throw new AssertionError(tab+" clipped "+b.getText()+" "+b.getBounds()+" in "+parent.getSize()+" expected "+b.getPreferredSize());
            if(child instanceof Container container)checkButtons(container,tab);
        }
    }
    private static int countControls(Container parent,Class<?> type){
        int count=0;
        for(Component child:parent.getComponents()){
            if(type.isInstance(child))count++;
            if(child instanceof Container c)count+=countControls(c,type);
        }
        return count;
    }
    private static void uiTest() throws Exception {
        File temp=java.nio.file.Files.createTempDirectory("neardrop-desktop-ui-").toFile();
        File f1=new File(temp,"alpha.txt"), f2=new File(temp,"beta.txt");
        java.nio.file.Files.write(f1.toPath(),new byte[12]);java.nio.file.Files.write(f2.toPath(),new byte[29]);
        try {
            SwingUtilities.invokeAndWait(()->{
                setupTheme(false);NearDrop ui=new NearDrop(true,loadState(true));
                if(countControls((Container)ui.page.getComponent(0),OrbitButton.class)!=3||
                   countControls((Container)ui.page.getComponent(4),JCheckBox.class)!=3)throw new AssertionError("Home and settings");
                ui.go("send");ui.showInvite(true);
                if(!ui.syncInvite||!ui.senderPin.getText().isEmpty())throw new AssertionError("Clipboard QR only");
                ui.go("send");ui.addFiles(Arrays.asList(f1,f2,f1));
                if(ui.files.size()!=2||!ui.filesLabel.getText().contains("41 B"))throw new AssertionError("Multiple file selection");
                if(ui.syncInvite||ui.send.isEnabled()||!ui.sendViews.getComponent(1).isVisible()||ui.pairingCard.getParent()!=ui.split)throw new AssertionError("File QR");
                ui.go("send");
                int before=ui.fileRows.getComponentCount();
                ui.addFiles(Collections.singletonList(f1));if(ui.files.size()!=2||ui.fileRows.getComponentCount()!=before)throw new AssertionError("Duplicate file handling");
                try{ui.setPair("not a pairing");throw new AssertionError("Invalid pairing accepted");}catch(IllegalArgumentException expected){}
                String code=new Pairing("192.168.137.1",38923,"1".repeat(64),"2".repeat(64)).encode();
                ui.setPair(code);if(!ui.send.isEnabled())throw new AssertionError("Connected send disabled");if(!ui.pairInput.getText().equals(code)||ui.pairState.getText().contains("Secure"))throw new AssertionError("Pair state must not claim a live secure session");
                for(int width:new int[]{1360,1100,1099,960,944,1280}){
                    ui.rootPanel.setSize(width,width==1360?680:610);layoutAll(ui.rootPanel);
                    for(String tab:ui.navItems.keySet()){
                        ui.navItems.get(tab).doClick(0);
                        if(!ui.navItems.get(tab).isSelected())throw new AssertionError("Navigation "+tab);
                        layoutAll(ui.rootPanel);
                        JViewport viewport=(JViewport)ui.page.getParent();
                        if(width==1360 && tab.equals("send") && ui.page.getHeight()>viewport.getHeight())throw new AssertionError("Send requires vertical scrolling at laptop size: "+ui.page.getHeight()+" > "+viewport.getHeight());
                        if(ui.page.getWidth()>viewport.getWidth() || viewport.getViewPosition().x!=0)
                            throw new AssertionError(tab+" overflow at "+width);
                        checkButtons(ui.rootPanel,tab);
                    }
                }
                ui.resetProgress();ui.displayProgress("alpha.txt",6,12);if(ui.progress.getValue()!=500)throw new AssertionError("File progress");
                ui.displayProgress("alpha.txt",12,12);if(ui.progress.getValue()!=999)throw new AssertionError("Do not show 100% until confirmed");
                ui.tracked.get("alpha.txt").confirmed=true;ui.displayProgress("alpha.txt",12,12);if(ui.progress.getValue()!=1000 || ui.progressControls.isVisible())throw new AssertionError("File completion display");
                ui.changeTheme(true);if(!Design.dark||ui.rootPanel.getBackground().equals(Color.WHITE))throw new AssertionError("Dark mode");
                ui.changeTheme(false);if(Design.dark)throw new AssertionError("Light mode");
                ui.tracked.clear();ui.tracked.put("alpha.txt",new RowState(12));ui.tracked.put("beta.txt",new RowState(28));
                ui.displayProgress("alpha.txt",6,12);ui.displayProgress("beta.txt",14,28);if(ui.progress.getValue()!=500)throw new AssertionError("Parallel aggregate progress");
            });
            File localFile=new File(temp,"state.properties");LocalState stored=LocalState.load(localFile);
            stored.dark=true;stored.parallel=true;stored.setQueue(Collections.singletonList(new LocalState.Entry(f1)));stored.record("Received","beta.txt",29,f2);stored.save();
            LocalState restored=LocalState.load(localFile);
            if(!restored.dark||!restored.parallel||restored.queue.size()!=1||restored.history.size()!=1||!restored.queue.get(0).file.equals(f1))throw new AssertionError("Persistent local state");
            java.nio.file.Files.write(f1.toPath(),new byte[99]);if(!LocalState.load(localFile).queue.isEmpty())throw new AssertionError("Changed file should not silently resume");
            localFile.delete();
        } finally {f1.delete();f2.delete();temp.delete();}
    }
    private static boolean systemDark(){
        if(!System.getProperty("os.name","").startsWith("Windows"))return false;
        try{
            Process p=new ProcessBuilder(System.getenv("SystemRoot")+"\\System32\\reg.exe","query",
                "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize","/v","AppsUseLightTheme").start();
            if(!p.waitFor(900,java.util.concurrent.TimeUnit.MILLISECONDS)){p.destroyForcibly();return false;}
            return new String(p.getInputStream().readNBytes(2048)).trim().endsWith("0x0");
        }catch(Exception ignored){return false;}
    }
    private static void setupTheme(boolean dark){
        try{
            UIManager.setLookAndFeel(dark?"com.formdev.flatlaf.FlatDarkLaf":"com.formdev.flatlaf.FlatLightLaf");
        }catch(Exception unavailable){ /* Allow the platform defaults in development. */ }
        UIManager.put("defaultFont",Design.font(14,false));
        UIManager.put("Component.arc",14);
        UIManager.put("TextComponent.arc",14);
        UIManager.put("ScrollBar.width",10);
        UIManager.put("ScrollBar.thumbArc",12);
        UIManager.put("ProgressBar.arc",8);
        UIManager.put("Button.arc",14);
        Design.palette(dark);INK=Design.INK;MUTED=Design.MUTED;PAPER=Design.CREAM;WHITE=Design.WHITE;MINT=Design.TEAL;LIGHT=Design.MINT;
        UIManager.put("Panel.background",PAPER);UIManager.put("Label.foreground",INK);
        UIManager.put("Button.disabledText",MUTED);UIManager.put("Button.focus",MINT);UIManager.put("Button.foreground",INK);UIManager.put("ProgressBar.background",LIGHT);
        UIManager.put("CheckBox.foreground",INK);UIManager.put("CheckBox.background",PAPER);
        UIManager.put("TextArea.caretForeground",INK);UIManager.put("TextArea.background",WHITE);UIManager.put("TextArea.foreground",INK);
        UIManager.put("TextField.background",WHITE);UIManager.put("TextField.foreground",INK);UIManager.put("TextField.caretForeground",INK);
        UIManager.put("List.background",WHITE);UIManager.put("List.foreground",INK);UIManager.put("List.selectionBackground",LIGHT);UIManager.put("List.selectionForeground",INK);
        UIManager.put("ComboBox.background",WHITE);UIManager.put("ComboBox.foreground",INK);UIManager.put("ComboBox.selectionForeground",INK);UIManager.put("ComboBox.selectionBackground",LIGHT);
        UIManager.put("OptionPane.background",PAPER);UIManager.put("OptionPane.messageForeground",INK);
        UIManager.put("ProgressBar.selectionForeground",INK);UIManager.put("ProgressBar.selectionBackground",INK);
    }
    private void changeTheme(boolean dark){
        Color[] previous=Design.colors();setupTheme(dark);SwingUtilities.updateComponentTreeUI(rootPanel);
        applyBackdrop();Design.recolor(rootPanel,previous);for(JButton n:navItems.values())if(n.isSelected()){n.setForeground(Design.TEAL);if(n.getIcon() instanceof Design.Symbol){Design.Symbol sym=(Design.Symbol)n.getIcon();n.setIcon(new Design.Symbol(sym.type,Design.TEAL,sym.size));}}rootPanel.repaint();updateFiles();rebuildIncoming();
    }
    private static LocalState loadState(boolean preview){
        try{return LocalState.load(preview);}catch(IOException e){try{LocalState state=LocalState.load((File)null);state.warning="Local saved state could not be read.";return state;}catch(IOException impossible){throw new IllegalStateException(impossible);}}
    }
    public static void main(String[] args){
        if(args.length==2 && args[0].equals("--render-preview")){
            SwingUtilities.invokeLater(() -> { try { setupTheme(false);NearDrop ui=new NearDrop(true,loadState(true));
                File folder=new File(args[1]);folder.mkdirs();ui.snapshot("send",new File(folder,"desktop-send.png"));
                ui.snapshot("receive",new File(folder,"desktop-receive.png"));ui.snapshot("home",new File(folder,"desktop-home.png"));ui.snapshot("transfers",new File(folder,"desktop-transfers.png"));ui.snapshot("settings",new File(folder,"desktop-settings.png"));ui.changeTheme(true);ui.snapshot("home",new File(folder,"desktop-home-dark.png"));ui.snapshot("send",new File(folder,"desktop-send-dark.png"));ui.snapshot("settings",new File(folder,"desktop-settings-dark.png"));System.exit(0);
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
                uiTest();System.out.println("Desktop self-test: QR encoding/decoding, pairing validation, multi-file/duplicate handling, three-action navigation and layout at six widths, verified/parallel progress, persistence and dark mode passed"); System.exit(0);
            } catch(Exception e){ e.printStackTrace();System.exit(1); }
        }
        final LaunchInbox launch;
        try { launch=LaunchInbox.start(args); } catch(IOException e){ JOptionPane.showMessageDialog(null,e.getMessage(),"NearDrop",JOptionPane.ERROR_MESSAGE);return;}
        if(!launch.isPrimary())return;
        SwingUtilities.invokeLater(()-> { LocalState state=loadState(false);if(state.follow)state.dark=systemDark();setupTheme(state.dark);NearDrop ui=new NearDrop(false,state); launch.attach(ui.frame, files->{ui.go("send");ui.addFiles(files);}, ()->ui.sending==null&&!ui.receiveActive&&!ui.busyReceiver); });
    }
}
