package com.ak.neardrop;

import android.Manifest;
import android.app.*;
import android.os.*;
import android.provider.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Camera;
import android.view.*;
import android.widget.*;
import android.text.InputType;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import com.ak.neardrop.core.Pairing;
import com.ak.neardrop.core.ChunkPlan;
import com.ak.neardrop.core.TransferEngine;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeWriter;

public class MainActivity extends Activity {
    private static final int BG=0xfff5f8f8, PANEL=0xffffffff, STROKE=0xffd6e1e2, MINT=0xff007d72, TEXT=0xff0b202b, MUTED=0xff465965, RED=0xffa72d35, TINT=0xffdcefeb, GREEN=0xff199c3c;
    private static final int PICK=21,SAVE=22,CAMERA_PERMISSION=23;
    private final ExecutorService sending=Executors.newSingleThreadExecutor(), receiverWork=Executors.newSingleThreadExecutor(), saving=Executors.newSingleThreadExecutor();
    private final AtomicBoolean cancel=new AtomicBoolean();
    private volatile TransferEngine.Receiver receiver;
    private volatile boolean receivingWanted, activeSend, destroyed;
    private volatile CountDownLatch approval;
    private volatile boolean approved;
    private AlertDialog approvalDialog;
    private LinearLayout body;
    private TextView summary, progressLabel, statusText;
    private ProgressBar progressBar;
    private Button cancelButton, retryButton, browseButton;
    private final ArrayDeque<Staged> pending=new ArrayDeque<>();
    private final ArrayList<Staged> batch=new ArrayList<>();
    private final ArrayList<Staged> sentThisSession=new ArrayList<>();
    private volatile boolean stagingNow,discardAfterCancel,paused,securePeer;
    private volatile String transferStatus="Ready";
    private volatile long speed;
    private NearGraphic ring;
    private TextView totalLabel,timeLabel,secureLabel;
    private LinearLayout fileRows;
    private final Map<Staged,TextView> rowMeta=new IdentityHashMap<>();
    private final Map<Staged,ProgressBar> rowBars=new IdentityHashMap<>();
    private final Map<Staged,TextView> rowPercent=new IdentityHashMap<>();
    private String pairText;
    private final ArrayList<File> recent=new ArrayList<>();
    private Pairing peer;
    private File export;
    private String screen="home";
    private volatile long started;
    private volatile boolean plannerReady;
    private String speedName="";
    private long speedBase,speedStart,lastUpdate,speedPrevious;
    private static class Staged { final File file; final String name; final long length; volatile long done; volatile boolean completed; Staged(File f,String n){file=f;name=n;length=f.length();} }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if(Build.VERSION.SDK_INT>=29) getWindow().setNavigationBarContrastEnforced(false);
        cleanOldStaging();
        cleanOldPartials();
        // Blood planner is a bundled ARM64 JNI library; nothing is downloaded.
        try{ChunkPlan.useNative();plannerReady=true;}
        catch(Exception|LinkageError e){plannerReady=false;}
        showHome();
        if(!plannerReady)error("The bundled transfer planner could not start. This ARM64 build cannot transfer files.");
    }
    private int dp(float x){ return (int)(x*getResources().getDisplayMetrics().density+.5f); }
    private GradientDrawable bg(int color,int radius,int stroke){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(stroke!=0)d.setStroke(dp(1),stroke);return d;
    }
    private TextView text(String s,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(size);
        t.setLineSpacing(dp(3),1);if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return t;
    }
    private void add(LinearLayout parent,View v,int top){ LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(top);parent.addView(v,p); }
    private LinearLayout card(){
        LinearLayout c=new LinearLayout(this);c.setOrientation(1);c.setPadding(dp(16),dp(15),dp(16),dp(15));c.setBackground(bg(PANEL,16,STROKE));return c;
    }
    private android.graphics.drawable.Drawable ripple(int fill,int stroke,int radius){
        return new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22007d72),bg(fill,radius,stroke),bg(0xffffffff,radius,0));
    }
    private Button button(String title,boolean primary,Runnable run){
        Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setTextColor(primary?0xffffffff:MINT);b.setTextSize(16);b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));b.setMinimumHeight(dp(52));b.setPadding(dp(10),dp(10),dp(10),dp(10));
        b.setBackground(ripple(primary?MINT:BG,primary?0:MINT,15));b.setOnClickListener(v->run.run());return b;
    }
    private LinearLayout horizontal(){LinearLayout l=new LinearLayout(this);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private NearGraphic icon(String kind,int color,int size,LinearLayout into){NearGraphic i=new NearGraphic(this,kind,color);into.addView(i,new LinearLayout.LayoutParams(dp(size),dp(size)));return i;}
    private View iconButton(String glyph,Runnable click,String label){NearGraphic i=new NearGraphic(this,glyph,TEXT);i.setPadding(dp(9),dp(9),dp(9),dp(9));i.setBackground(ripple(BG,0,25));i.setOnClickListener(v->click.run());i.setContentDescription(label);i.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);return i;}
    private LinearLayout actionRow(String title,String glyph,boolean primary,Runnable run){
        LinearLayout row=horizontal();row.setGravity(Gravity.CENTER);row.setMinimumHeight(dp(61));row.setBackground(ripple(primary?MINT:BG,primary?0:MINT,15));row.setPadding(dp(12),dp(13),dp(12),dp(13));
        icon(glyph,primary?0xffffffff:MINT,27,row);TextView t=text(title,20,primary?0xffffffff:MINT,true);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);p.leftMargin=dp(10);row.addView(t,p);row.setContentDescription(title);row.setFocusable(true);row.setOnClickListener(v->run.run());return row;
    }
    private TextView centered(String value,int size,int color,boolean bold){TextView t=text(value,size,color,bold);t.setGravity(Gravity.CENTER);return t;}
    private void layout(String page,String heading,String tagline){
        String previous=screen;screen=page;summary=null;progressLabel=null;progressBar=null;statusText=null;cancelButton=null;retryButton=null;browseButton=null;
        ring=null;totalLabel=null;timeLabel=null;secureLabel=null;fileRows=null;rowMeta.clear();rowBars.clear();rowPercent.clear();
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            if(Build.VERSION.SDK_INT>=35){android.graphics.Insets s=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());root.setPadding(s.left,s.top,s.right,s.bottom);}
            return insets;
        });
        LinearLayout top=horizontal();top.setPadding(dp(20),dp(12),dp(20),dp(8));top.setMinimumHeight(dp(64));
        boolean nav=page.equals("home")||page.equals("files")||page.equals("settings");
        if(page.equals("home")){
            icon("logo",0xff00a78c,46,top);TextView brand=text("NearDrop",27,TEXT,true);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.leftMargin=dp(6);top.addView(brand,p);
            top.addView(iconButton("settings",this::showSettings,"Settings"),new LinearLayout.LayoutParams(dp(44),dp(44)));
        }else{
            if(!nav)top.addView(iconButton("back",this::goHome,"Back"),new LinearLayout.LayoutParams(dp(40),dp(40)));
            TextView label=text(heading,24,TEXT,true);label.setMaxLines(2);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.leftMargin=dp(nav?0:8);top.addView(label,p);
        }
        root.addView(top,new LinearLayout.LayoutParams(-1,-2));
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setClipToPadding(false);
        LinearLayout wrap=new LinearLayout(this);wrap.setOrientation(1);wrap.setPadding(dp(20),dp(12),dp(20),dp(22));scroll.addView(wrap,new ScrollView.LayoutParams(-1,-2));root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        if(tagline!=null&&!tagline.isEmpty())add(wrap,text(tagline,15,MUTED,false),0);
        body=new LinearLayout(this);body.setOrientation(1);add(wrap,body,tagline==null||tagline.isEmpty()?0:16);
        if(nav){
            View divider=new View(this);divider.setBackgroundColor(STROKE);root.addView(divider,new LinearLayout.LayoutParams(-1,dp(1)));
            LinearLayout bottom=horizontal();bottom.setPadding(dp(10),dp(6),dp(10),dp(10));
            String[] labels={"Home","Transfers","Settings"},icons={"home","transfers","settings"},keys={"home","files","settings"};
            for(int n=0;n<3;n++){final int index=n;boolean chosen=page.equals(keys[n]);LinearLayout tab=new LinearLayout(this);tab.setOrientation(1);tab.setGravity(Gravity.CENTER);tab.setPadding(dp(2),dp(4),dp(2),dp(4));tab.setMinimumHeight(dp(56));
                LinearLayout capsule=horizontal();capsule.setGravity(Gravity.CENTER);capsule.setBackground(bg(chosen?TINT:BG,22,0));icon(icons[n],chosen?MINT:MUTED,25,capsule);
                tab.addView(capsule,new LinearLayout.LayoutParams(dp(61),dp(33)));TextView t=centered(labels[n],12,chosen?MINT:TEXT,chosen);tab.addView(t);tab.setContentDescription(labels[n]+(chosen?", selected":""));tab.setFocusable(true);tab.setOnClickListener(v->{if(index==0)showHome();else if(index==1)showRecent();else showSettings();});bottom.addView(tab,new LinearLayout.LayoutParams(0,-2,1));
            }root.addView(bottom,new LinearLayout.LayoutParams(-1,-2));
        }
        setContentView(root);if(Build.VERSION.SDK_INT>=35)root.requestApplyInsets();if(!previous.equals(page)){body.setAlpha(.72f);body.animate().alpha(1f).setDuration(140).start();}
    }
    private LinearLayout networkBanner(){
        boolean online=!localAddresses().isEmpty();LinearLayout banner=horizontal();banner.setPadding(dp(16),dp(12),dp(16),dp(12));banner.setBackground(bg(online?TINT:0xffedf0f1,14,0));
        View dot=new View(this);dot.setBackground(bg(online?GREEN:0xff8a9aa2,50,0));banner.addView(dot,new LinearLayout.LayoutParams(dp(12),dp(12)));LinearLayout t=new LinearLayout(this);t.setOrientation(1);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.leftMargin=dp(12);banner.addView(t,p);t.addView(text(online?"Local network connected":"Connect to a local network",15,TEXT,true));t.addView(text(online?"No internet needed":"Wi-Fi or a phone hotspot",13,MUTED,false));banner.setOnClickListener(v->networkHelp());banner.setContentDescription(online?"Local network connected. Network settings":"Connect to network");
        return banner;
    }
    private void showHome(){
        layout("home","","");add(body,networkBanner(),0);
        TextView headline=centered("Share without limits",29,TEXT,true);add(body,headline,22);
        NearGraphic art=new NearGraphic(this,"hero",MINT);int height=getResources().getDisplayMetrics().heightPixels;int heroH=Math.max(dp(160),Math.min(dp(264),(int)(height*.30f)));LinearLayout.LayoutParams a=new LinearLayout.LayoutParams(-1,heroH);a.topMargin=dp(8);body.addView(art,a);
        LinearLayout send=actionRow("Send files","send",true,()->{if(activeSend||!pending.isEmpty()||!batch.isEmpty()&&paused)showActive();else showSend();});send.setEnabled(plannerReady);send.setAlpha(plannerReady?1f:.45f);add(body,send,16);
        LinearLayout recv=actionRow("Receive files","receive",false,this::chooseNetwork);recv.setEnabled(plannerReady);recv.setAlpha(plannerReady?1f:.45f);add(body,recv,12);
    }
    private void showSettings(){
        layout("settings","Settings","Manage the way NearDrop connects.");
        add(body,networkBanner(),0);
        LinearLayout network=card();add(network,text("Local connection",20,TEXT,true),0);add(network,text("Connect both devices to the same Wi-Fi or existing hotspot. Mobile data is not required.",14,MUTED,false),6);
        add(network,button("Wi-Fi / hotspot settings",true,this::networkHelp),12);add(body,network,16);
        LinearLayout privacy=card();add(privacy,text("Privacy & storage",20,TEXT,true),0);add(privacy,text("Pair with a trusted device. Files transfer locally using encrypted connections and never go through the cloud. Received files remain private until you save a copy.",14,MUTED,false),6);
        add(privacy,button("View received files",false,this::showRecent),12);add(body,privacy,12);add(body,centered("NearDrop 0.2.0 • ARM64",12,MUTED,false),24);
    }
    private void networkHelp(){
        new AlertDialog.Builder(this).setTitle("Connect without internet").setMessage("Connect both devices to the same Wi-Fi. Or turn on a phone hotspot in system settings and connect the other phone or PC to it. Mobile data is not needed. Return to NearDrop to pair.").setPositiveButton("Wi-Fi settings",(d,w)->startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS))).setNeutralButton("Hotspot settings",(d,w)->{try{startActivity(new Intent("android.settings.TETHER_SETTINGS"));}catch(Exception e){startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));}}).setNegativeButton("Done",null).show();
    }
    private void showSend(){
        if(activeSend){showActive();return;}
        layout("send","Send files","Connect securely with your receiver, then choose the files to send.");
        add(body,networkBanner(),0);
        LinearLayout c=card();add(c,text("1  Pair with a device",20,TEXT,true),0);
        summary=text(peer==null?"Scan the receiver’s NearDrop QR code or paste the full pairing code.":("Paired with "+peer.host+":"+peer.port+" • verifies securely when sending"),15,peer==null?MUTED:MINT,false);add(c,summary,7);
        add(c,actionRow("Scan QR code","qr",true,this::scanPermission),14);add(c,actionRow("Paste pairing code","copy",false,this::pasteCode),9);add(body,c,14);
        LinearLayout f=card();add(f,text("2  Select files",20,TEXT,true),0);add(f,text("Photos, videos, documents and more. You can choose multiple files.",14,MUTED,false),7);
        browseButton=button("Browse files",true,this::pickFiles);browseButton.setEnabled(peer!=null);browseButton.setAlpha(peer!=null?1f:.45f);add(f,browseButton,13);add(body,f,12);
        if(!pending.isEmpty())add(body,button("Resume pending transfer",true,this::showActive),12);
    }
    private void addProgress(){
        LinearLayout p=card();statusText=text("Ready",15,MUTED,false);add(p,statusText,0);
        progressBar=bar();add(p,progressBar,10);progressLabel=text("",13,TEXT,false);add(p,progressLabel,8);add(body,p,12);
    }
    private ProgressBar bar(){ProgressBar p=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);p.setMax(1000);p.setProgressTintList(android.content.res.ColorStateList.valueOf(MINT));p.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(STROKE));p.setMinimumHeight(dp(6));return p;}
    private void showActive(){
        layout("active",activeSend?"Sending files":paused?"Transfer paused":"Transfer summary","");
        LinearLayout connection=horizontal();connection.setPadding(dp(14),dp(12),dp(14),dp(12));connection.setBackground(bg(TINT,14,0));
        LinearLayout device=horizontal();device.setGravity(Gravity.CENTER);device.setBackground(bg(0xffc4e9e2,16,0));icon("device",TEXT,31,device);connection.addView(device,new LinearLayout.LayoutParams(dp(54),dp(54)));
        LinearLayout meta=new LinearLayout(this);meta.setOrientation(1);LinearLayout.LayoutParams m=new LinearLayout.LayoutParams(0,-2,1);m.leftMargin=dp(13);connection.addView(meta,m);meta.addView(text(peer==null?"Receiver":"Device "+peer.host,18,TEXT,true));secureLabel=text("Pairing ready",14,MINT,false);meta.addView(secureLabel);add(body,connection,0);
        ring=new NearGraphic(this,"ring",MINT);int side=Math.max(dp(130),Math.min(dp(205),(int)(getResources().getDisplayMetrics().heightPixels*.25f)));LinearLayout.LayoutParams rc=new LinearLayout.LayoutParams(side,side);rc.gravity=Gravity.CENTER;rc.topMargin=dp(14);body.addView(ring,rc);
        totalLabel=centered("Preparing files…",21,TEXT,true);add(body,totalLabel,9);timeLabel=centered("",14,MUTED,false);add(body,timeLabel,2);
        statusText=centered(transferStatus,14,MUTED,false);add(body,statusText,3);
        fileRows=new LinearLayout(this);fileRows.setOrientation(1);add(body,fileRows,16);buildRows();
        LinearLayout controls=horizontal();
        if(activeSend){cancelButton=button("Cancel",false,this::cancelActive);retryButton=button(stagingNow?"Preparing…":"Pause",true,()->pauseActive());retryButton.setEnabled(!stagingNow);retryButton.setAlpha(stagingNow?.5f:1f);}
        else if(!pending.isEmpty()){cancelButton=button("Discard",false,this::cancelActive);retryButton=button("Resume",true,this::retry);}
        else{cancelButton=button("Transfers",false,this::showRecent);retryButton=button("Send more",true,this::showSend);}
        controls.addView(cancelButton,new LinearLayout.LayoutParams(0,-2,1));LinearLayout.LayoutParams r=new LinearLayout.LayoutParams(0,-2,1);r.leftMargin=dp(12);controls.addView(retryButton,r);add(body,controls,18);
        refreshActive();
    }
    private void buildRows(){
        if(fileRows==null)return;fileRows.removeAllViews();rowMeta.clear();rowBars.clear();rowPercent.clear();
        ArrayList<Staged> snapshot; synchronized(this){snapshot=new ArrayList<>(batch);}
        for(Staged entry:snapshot){
            LinearLayout row=horizontal();row.setPadding(0,dp(10),0,dp(10));
            String ext=entry.name.toLowerCase(Locale.ROOT);String icon=ext.matches(".*\\.(png|jpg|jpeg|webp|gif)$")?"image":ext.matches(".*\\.(mp4|mov|avi|mkv)$")?"video":"file";
            LinearLayout tile=horizontal();tile.setGravity(Gravity.CENTER);tile.setBackground(bg(icon.equals("video")?0xffe6d9f5:TINT,12,0));icon(icon,icon.equals("video")?0xff7049b0:MINT,26,tile);row.addView(tile,new LinearLayout.LayoutParams(dp(44),dp(44)));
            LinearLayout middle=new LinearLayout(this);middle.setOrientation(1);LinearLayout.LayoutParams ml=new LinearLayout.LayoutParams(0,-2,1);ml.leftMargin=dp(12);row.addView(middle,ml);TextView filename=text(entry.name,15,TEXT,true);filename.setMaxLines(2);middle.addView(filename);
            TextView meta=text("",12,MUTED,false);middle.addView(meta);rowMeta.put(entry,meta);ProgressBar pb=bar();add(middle,pb,3);rowBars.put(entry,pb);
            TextView num=text("0%",12,TEXT,true);num.setGravity(Gravity.END);row.addView(num,new LinearLayout.LayoutParams(dp(48),-2));rowPercent.put(entry,num);add(fileRows,row,0);
            View divider=new View(this);divider.setBackgroundColor(STROKE);fileRows.addView(divider,new LinearLayout.LayoutParams(-1,dp(1)));
        }
    }
    private void refreshActive(){
        if(!screen.equals("active")||ring==null)return;
        ArrayList<Staged> snapshot;synchronized(this){snapshot=new ArrayList<>(batch);}
        if(rowMeta.size()!=snapshot.size())buildRows();
        long total=0,done=0;boolean all=!snapshot.isEmpty();int n=0;for(Staged x:snapshot){total+=x.length;done+=Math.min(x.length,x.done);all&=x.completed;if(x.completed)n++;
            TextView m=rowMeta.get(x),pct=rowPercent.get(x);ProgressBar pb=rowBars.get(x);if(m!=null){int value=x.length==0?(x.completed?100:0):(int)Math.min(x.completed?100:99,100d*x.done/x.length);m.setText(x.completed?"Completed":bytes(x.done)+" of "+bytes(x.length)+(x.done==0?" • queued":""));pct.setText(value+"%");pb.setProgress(value*10);}}
        float fraction=total==0?(all?1f:0f):(float)Math.min(1d,done/(double)total);int percent=all?100:Math.min(99,(int)(fraction*100));String rate=stagingNow?"Preparing":activeSend?(speed>0?bytes(speed)+"/s":"Waiting"):paused?"Paused":all?"Done":"Stopped";
        ring.progress(stagingNow?0f:fraction,stagingNow?"…":percent+"%",rate);totalLabel.setText(stagingNow?"Preparing selected files":bytes(done)+" of "+bytes(total));timeLabel.setText(!stagingNow&&activeSend&&speed>0&&total>done?Math.max(1,(total-done)/speed)+" sec estimated":" "+n+" of "+snapshot.size()+" files complete");
        secureLabel.setText(securePeer&&activeSend?"Secure connection verified":peer!=null?"Paired • awaiting connection":"Not paired");statusText.setText(transferStatus);
    }
    private void pauseActive(){if(!activeSend||stagingNow)return;paused=true;cancel.set(true);transferStatus="Pausing at verified checkpoint…";if(retryButton!=null)retryButton.setEnabled(false);refreshActive();}
    private void cancelActive(){
        new AlertDialog.Builder(this).setTitle("Cancel sending?").setMessage("This discards unsent local staging files. Completed transfers are kept.").setPositiveButton("Cancel transfer",(d,w)->{paused=false;discardAfterCancel=true;cancel.set(true);if(!activeSend){discardPending();discardAfterCancel=false;transferStatus="Transfer cancelled";showActive();}else{transferStatus="Cancelling…";refreshActive();}}).setNegativeButton("Keep transfer",null).show();
    }
    private void applyPair(String code){
        if(activeSend){error("Cancel the current transfer first.");return;}
        try{
            Pairing p=Pairing.parse(code.trim());
            if(peer!=null&&!peer.encode().equals(p.encode())&&!pending.isEmpty()){
                new AlertDialog.Builder(this).setTitle("Change receiver?").setMessage("Retry data for the previous receiver will be discarded.").setPositiveButton("Change",(d,w)->{discardPending();peer=p;showSend();}).setNegativeButton("Cancel",null).show();return;
            }
            peer=p;showSend();
        }catch(Exception e){error("This does not look like a valid NearDrop pairing code.");}
    }
    private void pasteCode(){
        EditText input=new EditText(this);input.setHint("NearDrop pairing code");input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);input.setTextColor(TEXT);
        new AlertDialog.Builder(this).setTitle("Enter pairing code").setView(input).setPositiveButton("Pair",(d,w)->applyPair(input.getText().toString())).setNegativeButton("Cancel",null).show();
    }
    private void pickFiles(){
        if(peer==null||activeSend)return;
        if(!pending.isEmpty()){
            new AlertDialog.Builder(this).setTitle("Files already waiting").setMessage("Retry them, or discard the batch and select new files.").setPositiveButton("Retry",(d,w)->retry()).setNeutralButton("New files",(d,w)->{discardPending();openPicker();}).setNegativeButton("Cancel",null).show();
        }else openPicker();
    }
    private void openPicker(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);startActivityForResult(i,PICK);}
    @Override protected void onActivityResult(int r,int result,Intent data){
        super.onActivityResult(r,result,data);if(result!=RESULT_OK||data==null)return;
        if(r==PICK){
            ArrayList<Uri> uris=new ArrayList<>();ClipData clip=data.getClipData();
            if(clip!=null){for(int i=0;i<clip.getItemCount();i++)uris.add(clip.getItemAt(i).getUri());}else if(data.getData()!=null)uris.add(data.getData());
            if(!uris.isEmpty()) stageAndSend(uris);
        }else if(r==SAVE&&data.getData()!=null&&export!=null){
            File src=export;Uri target=data.getData();export=null;saving.submit(()->{
                try(InputStream in=new FileInputStream(src);OutputStream out=getContentResolver().openOutputStream(target,"w")){
                    if(out==null)throw new IOException("Cannot open destination");
                    byte[] buf=new byte[128*1024];for(int n;(n=in.read(buf))>=0;)if(n>0)out.write(buf,0,n);
                    ui(()->Toast.makeText(this,"Saved "+src.getName(),Toast.LENGTH_LONG).show());
                }catch(Exception e){ui(()->error("Could not save file: "+safe(e)));}
            });
        }
    }
    private String displayName(Uri u){
        try(Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst()){String n=c.getString(0);return n==null||n.trim().isEmpty()?"file":n;}
        }catch(Exception ignored){}
        return "file";
    }
    private long size(Uri u){ try(Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.SIZE},null,null,null)){if(c!=null&&c.moveToFirst()&&!c.isNull(0))return c.getLong(0);}catch(Exception ignored){}return -1; }
    private File staging(){File d=new File(getCacheDir(),"send");d.mkdirs();return d;}
    private void cleanOldPartials(){
        File[] leftovers=receiveDir().listFiles();
        if(leftovers!=null)for(File d:leftovers){
            if(!d.isDirectory()||!d.getName().startsWith(".neardrop-"))continue;
            File[] entries=d.listFiles();
            if(entries!=null)for(File file:entries)if(file.isFile()&&file.getName().endsWith(".part"))file.delete();
            d.delete();
        }
    }
    private void cleanOldStaging(){ File[] files=staging().listFiles();if(files!=null)for(File f:files)if(f.isFile())f.delete(); }
    private synchronized void discardPending(){while(!pending.isEmpty()){Staged item=pending.remove();item.file.delete();batch.remove(item);}}
    private void stageAndSend(List<Uri> source){
        if(activeSend||peer==null)return;
        synchronized(this){batch.clear();}activeSend=true;stagingNow=true;paused=false;discardAfterCancel=false;securePeer=false;speed=0;cancel.set(false);started=SystemClock.elapsedRealtime();transferStatus="Preparing selected files…";showActive();
        sending.submit(()->{
            try{
                for(Uri uri:source){
                    if(cancel.get())throw new InterruptedIOException("Cancelled");
                    String name=displayName(uri);File f=File.createTempFile("payload-",".bin",staging());long total=size(uri),done=0,last=0;boolean ok=false;
                    try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(f)){
                        if(in==null)throw new IOException("File unavailable");
                        byte[] b=new byte[256*1024];for(int n;(n=in.read(b))>=0;){if(cancel.get())throw new InterruptedIOException("Cancelled");if(n==0)continue;out.write(b,0,n);done+=n;if(SystemClock.elapsedRealtime()-last>200){status("Preparing "+name+" • "+bytes(done)+(total>=0?" of "+bytes(total):""));last=SystemClock.elapsedRealtime();}}
                        ok=true;
                    } finally{if(!ok)f.delete();}
                    Staged item=new Staged(f,name);synchronized(this){pending.add(item);batch.add(item);}
                    ui(()->refreshActive());
                }
                stagingNow=false;ui(()->{if(screen.equals("active"))showActive();});sendPending();
            }catch(Exception e){status(safe(e));}finally{sendEnded();}
        });
    }
    private void retry(){if(activeSend||peer==null||pending.isEmpty())return;activeSend=true;stagingNow=false;paused=false;discardAfterCancel=false;securePeer=false;speed=0;cancel.set(false);transferStatus="Resuming verified files…";showActive();sending.submit(()->{try{sendPending();}catch(Exception e){status(safe(e));}finally{sendEnded();}});}
    private void sendPending() throws Exception{
        for(;;){
            Staged s; synchronized(this){s=pending.peek();}
            if(s==null)return;if(cancel.get())throw new InterruptedIOException("Transfer paused. Resume to retry.");
            started=SystemClock.elapsedRealtime();speed=0;securePeer=false;
            TransferEngine.send(peer,s.file,s.name,new TransferEngine.Listener(){
                public boolean accept(String n,long bytes){return true;}
                public void progress(String n,long done,long total){s.done=done;updateProgress(n,done,total);}
                public void completed(String n,File file){s.completed=true;s.done=s.length;status("Sent "+n);}
                public void status(String m){securePeer=m.startsWith("Waiting for receiver")||m.startsWith("Sending")||m.startsWith("Resuming");MainActivity.this.status(m);}
            },cancel);
            synchronized(this){pending.remove();sentThisSession.add(s);}s.file.delete();
            status("Sent "+s.name);
        }
    }
    private void sendEnded(){
        activeSend=false;stagingNow=false;securePeer=false;speed=0;
        if(discardAfterCancel){discardPending();discardAfterCancel=false;transferStatus="Transfer cancelled";}else if(paused)transferStatus="Paused • resume with the same receiver";
        ui(()->{if(screen.equals("active"))showActive();else if(screen.equals("send"))showSend();});
    }
    private void status(String s){transferStatus=s;ui(()->{if(statusText!=null)statusText.setText(s);refreshActive();});}
    private synchronized void updateProgress(String name,long done,long total){
        long now=SystemClock.elapsedRealtime();
        if(!name.equals(speedName)||done<speedPrevious||started>speedStart){speedName=name;speedBase=done;speedStart=now;lastUpdate=0;}
        speedPrevious=done;if(now-lastUpdate<120&&done!=total)return;lastUpdate=now;
        long rate=(long)((done-speedBase)*1000d/Math.max(1,now-speedStart));speed=rate;
        ui(()->{if(screen.equals("active")){refreshActive();return;}if(statusText==null||progressBar==null)return;statusText.setText(name);
            progressBar.setIndeterminate(total<0);
            if(total>0)progressBar.setProgress((int)Math.min(1000,1000d*done/total));else if(total==0)progressBar.setProgress(1000);
            progressLabel.setText(bytes(done)+(total>=0?" / "+bytes(total):"")+"   •   "+bytes(rate)+"/s");
        });
    }
    private static String bytes(long n){if(n<1024)return n+" B";if(n<1048576)return String.format(Locale.US,"%.1f KB",n/1024d);if(n<1073741824)return String.format(Locale.US,"%.1f MB",n/1048576d);return String.format(Locale.US,"%.2f GB",n/1073741824d);}
    private ArrayList<InetAddress> localAddresses(){
        ArrayList<InetAddress> ips=new ArrayList<>();
        try{Enumeration<NetworkInterface> interfaces=NetworkInterface.getNetworkInterfaces();while(interfaces!=null&&interfaces.hasMoreElements()){
            NetworkInterface net=interfaces.nextElement();if(!net.isUp()||net.isLoopback())continue;
            String name=net.getName().toLowerCase(Locale.US);if(name.startsWith("rmnet")||name.startsWith("ccmni")||name.startsWith("tun")||name.startsWith("v4-")||name.startsWith("pdp"))continue;
            Enumeration<InetAddress> addrs=net.getInetAddresses();while(addrs.hasMoreElements()){InetAddress ip=addrs.nextElement();if(ip instanceof Inet4Address&&Pairing.isLocalAddress(ip)&&!ip.isLoopbackAddress())ips.add(ip);}
        }}catch(Exception ignored){}return ips;
    }
    private void chooseNetwork(){
        if(activeSend){error("Pause or finish the current transfer first.");return;}
        ArrayList<InetAddress> ips=localAddresses();if(ips.isEmpty()){networkHelp();return;}
        if(ips.size()==1){startReceive(ips.get(0));return;}
        String[] names=new String[ips.size()];for(int i=0;i<names.length;i++)names[i]=ips.get(i).getHostAddress();
        new AlertDialog.Builder(this).setTitle("Choose local network address").setItems(names,(d,w)->startReceive(ips.get(w))).setNegativeButton("Cancel",null).show();
    }
    private File receiveDir(){File d=new File(getFilesDir(),"received");d.mkdirs();return d;}
    private void startReceive(InetAddress ip){
        receivingWanted=true;layout("receive","Receive files","Waiting on your local network. Approve each file before it is saved.");addProgress();status("Starting receiver…");add(body,button("Stop receiving",false,this::stopReceive),12);
        receiverWork.submit(()->{
            try{
                TransferEngine.Receiver r=TransferEngine.listen(ip,receiveDir(),new TransferEngine.Listener(){
                    public boolean accept(String n,long b){return askConsent(n,b);}
                    public void progress(String n,long d,long t){updateProgress(n,d,t);}
                    public void completed(String n,File f){ui(()->{recent.add(f);status("Received "+n);Toast.makeText(MainActivity.this,"Received "+n,Toast.LENGTH_LONG).show();});}
                    public void status(String m){MainActivity.this.status(m);}
                });
                if(!receivingWanted||destroyed){r.close();return;}receiver=r;
                ui(()->{if(receivingWanted)showReceive(r.pairing());});
            }catch(Exception e){receivingWanted=false;ui(()->{status("Could not start receiver");error(safe(e));});}
        });
    }
    private void showReceive(Pairing pair){
        pairText=pair.encode();layout("receive","Receive files","");
        TextView headline=centered("Let the sender scan this code",23,TEXT,true);add(body,headline,4);
        try{int pixels=768;com.google.zxing.common.BitMatrix matrix=new QRCodeWriter().encode(pairText,BarcodeFormat.QR_CODE,pixels,pixels);Bitmap bmp=Bitmap.createBitmap(pixels,pixels,Bitmap.Config.ARGB_8888);int[] buffer=new int[pixels*pixels];
            for(int y=0;y<pixels;y++)for(int x=0;x<pixels;x++)buffer[y*pixels+x]=matrix.get(x,y)?0xff000000:0xffffffff;
            bmp.setPixels(buffer,0,pixels,0,0,pixels,pixels);ImageView iv=new ImageView(this);iv.setImageBitmap(bmp);iv.setBackground(bg(PANEL,14,STROKE));iv.setPadding(dp(12),dp(12),dp(12),dp(12));iv.setContentDescription("NearDrop pairing QR code");int qrSize=Math.max(dp(180),Math.min(dp(270),getResources().getDisplayMetrics().widthPixels-dp(60)));LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(qrSize,qrSize);params.gravity=Gravity.CENTER;params.topMargin=dp(16);body.addView(iv,params);
        }catch(Exception e){add(body,text("QR unavailable. Copy pairing code instead.",14,RED,false),12);}
        add(body,text("Pairing code",16,MUTED,true),18);
        LinearLayout code=horizontal();code.setPadding(dp(12),dp(9),dp(4),dp(9));code.setBackground(bg(PANEL,12,STROKE));
        LinearLayout codeLeft=new LinearLayout(this);codeLeft.setOrientation(1);code.addView(codeLeft,new LinearLayout.LayoutParams(0,-2,1));TextView endpoint=text(pairText,14,TEXT,true);endpoint.setMaxLines(2);endpoint.setEllipsize(android.text.TextUtils.TruncateAt.END);codeLeft.addView(endpoint);codeLeft.addView(text("Copy the full secure pairing code",12,MUTED,false));code.addView(iconButton("copy",()->copyPair(pairText),"Copy full pairing code"),new LinearLayout.LayoutParams(dp(48),dp(48)));code.setOnClickListener(v->copyPair(pairText));add(body,code,7);
        add(body,networkBanner(),15);
        add(body,button("Stop receiving",false,this::stopReceive),18);
        addProgress();status("Waiting for sender…");add(body,button("View received files",false,this::showRecent),10);
    }
    private void copyPair(String value){
        ClipData clip=ClipData.newPlainText("NearDrop pairing",value);if(Build.VERSION.SDK_INT>=33){android.os.PersistableBundle extras=new android.os.PersistableBundle();extras.putBoolean("android.content.extra.IS_SENSITIVE",true);clip.getDescription().setExtras(extras);}((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(clip);Toast.makeText(this,"Full pairing code copied",Toast.LENGTH_SHORT).show();
    }
    private synchronized boolean askConsent(String name,long total){
        if(!receivingWanted||destroyed)return false;
        final CountDownLatch latch=new CountDownLatch(1);approval=latch;approved=false;started=SystemClock.elapsedRealtime();
        ui(()->{
            if(!receivingWanted||destroyed){latch.countDown();return;}
            LinearLayout consent=new LinearLayout(this);consent.setOrientation(1);consent.setPadding(dp(24),dp(12),dp(24),dp(12));LinearLayout file=card();LinearLayout title=horizontal();icon("file",MINT,31,title);TextView fileName=text(name,18,TEXT,true);LinearLayout.LayoutParams fl=new LinearLayout.LayoutParams(0,-2,1);fl.leftMargin=dp(10);title.addView(fileName,fl);add(file,title,0);add(file,text(bytes(total),15,MUTED,false),8);add(consent,file,0);add(consent,text("The paired device wants to send this file. Accept only if you recognize it.",15,MUTED,false),14);
            approvalDialog=new AlertDialog.Builder(this).setTitle("Incoming file").setView(consent).setPositiveButton("Accept",(d,w)->{approved=true;latch.countDown();}).setNegativeButton("Decline",(d,w)->latch.countDown()).setOnCancelListener(d->latch.countDown()).create();approvalDialog.show();
        });
        try{latch.await(90,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        boolean accepted=receivingWanted&&approved;approval=null;ui(()->{if(approvalDialog!=null){approvalDialog.dismiss();approvalDialog=null;}});return accepted;
    }
    private void stopReceive(){
        receivingWanted=false;if(approval!=null)approval.countDown();TransferEngine.Receiver r=receiver;receiver=null;
        if(r!=null)receiverWork.submit(()->{try{r.close();}catch(Exception ignored){}});
        showHome();
    }
    private void showRecent(){
        if(receivingWanted){new AlertDialog.Builder(this).setTitle("Stop receiving?").setMessage("Stop the receiver before opening saved files.").setPositiveButton("Stop",(d,w)->{stopReceive();showRecent();}).setNegativeButton("Stay",null).show();return;}
        layout("files","Transfers","Completed and pending files.");
        if(activeSend||!pending.isEmpty()){LinearLayout q=card();add(q,text(activeSend?"Sending in progress":"Transfer awaiting resume",18,TEXT,true),0);add(q,button("Open transfer",true,this::showActive),10);add(body,q,0);}
        add(body,text("Sent this session",19,TEXT,true),15);
        ArrayList<Staged> sent;synchronized(this){sent=new ArrayList<>(sentThisSession);}
        if(sent.isEmpty())add(body,text("No sent files yet.",14,MUTED,false),6);
        else for(Staged item:sent){LinearLayout c=card();add(c,text(item.name,16,TEXT,true),0);add(c,text(bytes(item.length)+" • Completed",13,MINT,false),4);add(body,c,8);}
        add(body,text("Received files",19,TEXT,true),18);
        add(body,text("Save a copy to your preferred folder.",14,MUTED,false),5);
        File[] files=receiveDir().listFiles();if(files==null||files.length==0){add(body,text("No received files yet.",17,MUTED,false),0);return;}
        Arrays.sort(files,Comparator.comparingLong(File::lastModified).reversed());for(File f:files){if(!f.isFile()||f.getName().startsWith("."))continue;
            LinearLayout c=card();add(c,text(f.getName(),18,TEXT,true),0);add(c,text(bytes(f.length()),14,MUTED,false),5);
            add(c,button("Save a copy",true,()->{export=f;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/octet-stream");i.putExtra(Intent.EXTRA_TITLE,f.getName());startActivityForResult(i,SAVE);}),12);
            add(c,button("Delete local copy",false,()->new AlertDialog.Builder(this).setTitle("Delete this received file?").setPositiveButton("Delete",(d,w)->{if(f.delete())showRecent();else error("Could not delete file.");}).setNegativeButton("Cancel",null).show()),8);add(body,c,10);
        }
    }
    private void goHome(){
        if(receivingWanted){new AlertDialog.Builder(this).setTitle("Stop receiving?").setMessage("The pairing session will close.").setPositiveButton("Stop",(d,w)->stopReceive()).setNegativeButton("Stay",null).show();return;}
        if(activeSend){new AlertDialog.Builder(this).setTitle("Return to Home?").setMessage("The current transfer can continue while NearDrop stays open. Open Transfers to monitor it.").setPositiveButton("Go Home",(d,w)->showHome()).setNegativeButton("Stay",null).show();return;}showHome();
    }
    @Override protected void onResume(){super.onResume();if("home".equals(screen))showHome();else if("settings".equals(screen))showSettings();}
    @Override public void onBackPressed(){if(screen.equals("home"))super.onBackPressed();else goHome();}
    private void scanPermission(){
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA_PERMISSION);return;}showScanner();
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(request,permissions,grants);if(request==CAMERA_PERMISSION){if(grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED)showScanner();else error("Camera access was denied. You can paste the pairing code instead.");}
    }
    private void showScanner(){
        final CameraScanner surface=new CameraScanner(this);final AlertDialog dlg=new AlertDialog.Builder(this).setTitle("Scan NearDrop QR").setView(surface).setNegativeButton("Cancel",null).create();
        surface.result=code->{dlg.dismiss();applyPair(code);};dlg.setOnDismissListener(d->surface.release());dlg.show();
        if(dlg.getWindow()!=null)dlg.getWindow().setLayout(-1,-2);
    }
    private class CameraScanner extends SurfaceView implements SurfaceHolder.Callback,Camera.PreviewCallback{
        Camera camera;java.util.function.Consumer<String> result;AtomicBoolean busy=new AtomicBoolean(),closed=new AtomicBoolean();ExecutorService decoder=Executors.newSingleThreadExecutor();
        CameraScanner(Context c){super(c);setLayoutParams(new LinearLayout.LayoutParams(-1,dp(360)));getHolder().addCallback(this);}
        public void surfaceCreated(SurfaceHolder h){
            try{camera=Camera.open();Camera.Parameters p=camera.getParameters();List<String> focus=p.getSupportedFocusModes();if(focus!=null&&focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
                p.setPreviewFormat(android.graphics.ImageFormat.NV21);camera.setParameters(p);camera.setDisplayOrientation(90);camera.setPreviewDisplay(h);camera.setPreviewCallback(this);camera.startPreview();
            }catch(Exception e){release();ui(()->error("Camera unavailable. Paste the pairing code instead."));}
        }
        public void surfaceChanged(SurfaceHolder h,int f,int w,int t){}
        public void surfaceDestroyed(SurfaceHolder h){release();}
        public void onPreviewFrame(byte[] data,Camera cam){
            if(closed.get()||!busy.compareAndSet(false,true))return;
            Camera.Size s=cam.getParameters().getPreviewSize();final int w=s.width,h=s.height;final byte[] snapshot=data.clone();
            try{decoder.submit(()->{try{
                PlanarYUVLuminanceSource src=new PlanarYUVLuminanceSource(snapshot,w,h,0,0,w,h,false);
                MultiFormatReader reader=new MultiFormatReader();Map<DecodeHintType,Object> hints=new EnumMap<>(DecodeHintType.class);hints.put(DecodeHintType.POSSIBLE_FORMATS,Collections.singletonList(BarcodeFormat.QR_CODE));hints.put(DecodeHintType.TRY_HARDER,true);
                Result r=reader.decode(new BinaryBitmap(new HybridBinarizer(src)),hints);if(!closed.get()){closed.set(true);ui(()->{if(result!=null)result.accept(r.getText());});}
            }catch(Exception ignored){}finally{busy.set(false);}});}catch(RejectedExecutionException e){busy.set(false);}
        }
        void release(){closed.set(true);if(camera!=null){try{camera.setPreviewCallback(null);camera.stopPreview();}catch(Exception ignored){}camera.release();camera=null;}decoder.shutdownNow();}
    }
    private String safe(Exception e){String m=e.getMessage();return m==null||m.trim().isEmpty()?e.getClass().getSimpleName():m;}
    private void error(String s){if(!destroyed)new AlertDialog.Builder(this).setTitle("NearDrop").setMessage(s).setPositiveButton("OK",null).show();}
    private void ui(Runnable r){runOnUiThread(()->{if(!destroyed)r.run();});}
    @Override public void onDestroy(){
        destroyed=true;cancel.set(true);receivingWanted=false;if(approval!=null)approval.countDown();
        TransferEngine.Receiver r=receiver;receiver=null;if(r!=null)try{r.close();}catch(Exception ignored){}
        sending.shutdownNow();receiverWork.shutdownNow();saving.shutdownNow();super.onDestroy();
    }
}
