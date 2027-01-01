package com.ak.neardrop;

import android.Manifest;
import android.app.*;
import android.os.*;
import android.provider.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.util.AtomicFile;
import org.json.*;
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
import com.ak.neardrop.core.Discovery;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeWriter;

public class MainActivity extends Activity {
    private int BG=0xfff7f5f0, PANEL=0xfffdfbf7, STROKE=0xffded8ce, MINT=0xfff04e28, TEXT=0xff20211f, MUTED=0xff57544e, RED=0xffa72d35, TINT=0xfff0e5d4, GREEN=0xff366b49;
    private static final int PICK=21,SAVE=22,CAMERA_PERMISSION=23,NOTIFICATION_PERMISSION=24,MAX_BATCH=100;
    private static final long MAX_FILE=1L<<40;
    private boolean dark,experimental;
    private volatile Discovery.Advertiser advertiser;
    private WifiManager.MulticastLock discoveryLock,receiverDiscoveryLock;
    private final ExecutorService discoveryWork=Executors.newSingleThreadExecutor();
    private final ArrayList<History> sentHistory=new ArrayList<>();
    private final Map<String,Long> receiveDone=new HashMap<>(),receiveTotals=new HashMap<>();
    private static class History{final String name;final long bytes,when;History(String n,long b,long t){name=n;bytes=b;when=t;}}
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
    private TextView activeHeadline,activePercent,activeRate;
    private NearGraphic activeTrack;
    private List<Discovery.Nearby> homeNearby=Collections.emptyList();
    private long nearbyFoundAt;
    private boolean homeScanned;
    private TextView totalLabel,timeLabel,secureLabel;
    private LinearLayout fileRows;
    private final Map<Staged,TextView> rowMeta=new IdentityHashMap<>();
    private final Map<Staged,NearGraphic> rowIndicators=new IdentityHashMap<>();
    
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

    @Override public void onCreate(Bundle state){
        dark=prefs().getBoolean("dark",false);experimental=prefs().getBoolean("parallel",false);
        if(dark){setTheme(getResources().getIdentifier("AppDark","style",getPackageName()));BG=0xff201e1b;PANEL=0xff302c27;STROKE=0xff51483f;MINT=0xffff7956;TEXT=0xfff7f5f0;MUTED=0xffc4b9ae;RED=0xffffa2a2;TINT=0xff3d3026;GREEN=0xff8bc9a0;}
        super.onCreate(state);getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        if(Build.VERSION.SDK_INT>=29)getWindow().setNavigationBarContrastEnforced(false);
        restoreState();
        TransferService.stopCallback=()->{if(activeSend){paused=true;cancel.set(true);status("Pausing at verified checkpoint…");}if(receivingWanted)stopReceive();};
        try{ChunkPlan.useNative();plannerReady=true;}
        catch(Exception|LinkageError nativeFailure){try(InputStream in=getAssets().open("neardrop-core.wasm")){ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];for(int n;(n=in.read(b))>=0;)if(n>0)out.write(b,0,n);ChunkPlan.install(out.toByteArray());plannerReady=ChunkPlan.size(1)>0;}catch(Exception|LinkageError wasmFailure){plannerReady=false;}}
        showHome();if(!plannerReady)error("The bundled Blood transfer planner could not start on this device.");else handleShare(getIntent());
    }
    private int primaryText(){return dark?0xff20211f:0xffffffff;}
    private int solid(){return dark?0xfff7f5f0:0xff20211f;}
    private int accentText(){return dark?0xffff9a7e:0xffb93516;}
    private int subtle(){return dark?0xff332c25:0xffebe7df;}
    private SharedPreferences prefs(){return getSharedPreferences("neardrop",MODE_PRIVATE);}
    private void beginSession(String detail){try{TransferService.begin(this,detail);if(Build.VERSION.SDK_INT>=33&&!prefs().getBoolean("notificationPrompted",false)&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){prefs().edit().putBoolean("notificationPrompted",true).apply();requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIFICATION_PERMISSION);}}catch(Exception e){status("Background transfer service unavailable; keep NearDrop open.");}}
    private void stopServiceIfIdle(){if(!activeSend&&!receivingWanted)TransferService.finish(this);}
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);handleShare(i);if(!Intent.ACTION_SEND.equals(i.getAction())&&!Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())){if(activeSend)showActive();else if(receivingWanted&&receiver!=null)showReceive(receiver.pairing());}}
    private void handleShare(Intent i){
        if(i==null||(!Intent.ACTION_SEND.equals(i.getAction())&&!Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())))return;
        LinkedHashSet<Uri> uris=new LinkedHashSet<>();
        try{ClipData c=i.getClipData();if(c!=null)for(int j=0;j<c.getItemCount()&&uris.size()<MAX_BATCH;j++)uris.add(c.getItemAt(j).getUri());if(Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())){ArrayList<Uri> items=i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);if(items!=null)for(Uri u:items)if(uris.size()<MAX_BATCH)uris.add(u);}else uris.add(i.getParcelableExtra(Intent.EXTRA_STREAM));}catch(Exception e){error("Shared attachment unavailable");}
        setIntent(new Intent(this,MainActivity.class));
        ArrayList<Uri> accepted=new ArrayList<>();for(Uri u:uris)if(u!=null&&"content".equals(u.getScheme()))accepted.add(u);
        if(accepted.isEmpty()){error("Share files or photos with NearDrop using the Android share menu.");return;}
        if(activeSend||receivingWanted){error("Finish or pause the active session before sharing more files.");return;}
        Runnable stage=()->{peer=null;stageAndSend(accepted,false);};
        if(!pending.isEmpty())new AlertDialog.Builder(this).setTitle("Replace saved transfer?").setMessage("Your paused transfer is stored locally. Discard it to prepare the new shared files.").setPositiveButton("Replace",(d,w)->{discardPending();stage.run();}).setNegativeButton("Keep",null).show();else stage.run();
    }
    private int dp(float x){ return (int)(x*getResources().getDisplayMetrics().density+.5f); }
    private GradientDrawable bg(int color,int radius,int stroke){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(stroke!=0)d.setStroke(dp(1),stroke);return d;
    }
    private TextView text(String s,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(size);
        t.setLineSpacing(dp(3),1);if(bold)t.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));return t;
    }
    private TextView heading(String label,int size){TextView t=text(label,size,TEXT,true);t.setTypeface(Typeface.create("sans-serif-black",Typeface.NORMAL));t.setLetterSpacing(-.035f);t.setIncludeFontPadding(false);t.setLineSpacing(0,1);return t;}
    private void divider(LinearLayout in){View d=new View(this);d.setBackgroundColor(STROKE);in.addView(d,new LinearLayout.LayoutParams(-1,dp(1)));}
    private void add(LinearLayout parent,View v,int top){ LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(top);parent.addView(v,p); }
    private LinearLayout card(){
        LinearLayout c=new LinearLayout(this);c.setOrientation(1);c.setPadding(dp(16),dp(15),dp(16),dp(15));c.setBackground(bg(PANEL,16,STROKE));return c;
    }
    private android.graphics.drawable.Drawable ripple(int fill,int stroke,int radius){
        return new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22f04e28),bg(fill,radius,stroke),bg(0xffffffff,radius,0));
    }
    private Button button(String title,boolean primary,Runnable run){
        Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setTextColor(primary?primaryText():TEXT);b.setTextSize(16);b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));b.setMinimumHeight(dp(52));b.setPadding(dp(10),dp(10),dp(10),dp(10));
        b.setBackground(ripple(primary?solid():BG,primary?0:TEXT,13));b.setOnClickListener(v->run.run());return b;
    }
    private LinearLayout horizontal(){LinearLayout l=new LinearLayout(this);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private NearGraphic icon(String kind,int color,int size,LinearLayout into){NearGraphic i=new NearGraphic(this,kind,color);into.addView(i,new LinearLayout.LayoutParams(dp(size),dp(size)));return i;}
    private View iconButton(String glyph,Runnable click,String label){NearGraphic i=new NearGraphic(this,glyph,TEXT);i.setPadding(dp(9),dp(9),dp(9),dp(9));i.setBackground(ripple(BG,glyph.equals("settings")?STROKE:0,12));i.setOnClickListener(v->click.run());i.setContentDescription(label);i.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);return i;}
    private LinearLayout actionRow(String title,String glyph,boolean primary,Runnable run){
        LinearLayout row=horizontal();row.setGravity(Gravity.CENTER);row.setMinimumHeight(dp(61));row.setBackground(ripple(primary?solid():BG,primary?0:TEXT,13));row.setPadding(dp(12),dp(13),dp(12),dp(13));
        icon(glyph,primary?primaryText():TEXT,27,row);TextView t=text(title,20,primary?primaryText():TEXT,true);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);p.leftMargin=dp(10);row.addView(t,p);row.setContentDescription(title);row.setFocusable(true);row.setOnClickListener(v->run.run());return row;
    }
    private TextView centered(String value,int size,int color,boolean bold){TextView t=text(value,size,color,bold);t.setGravity(Gravity.CENTER);return t;}
    private void layout(String page,String heading,String tagline){
        String previous=screen;screen=page;summary=null;progressLabel=null;progressBar=null;statusText=null;cancelButton=null;retryButton=null;browseButton=null;
        activeHeadline=null;activePercent=null;activeRate=null;activeTrack=null;totalLabel=null;timeLabel=null;secureLabel=null;fileRows=null;rowMeta.clear();rowIndicators.clear();
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            if(Build.VERSION.SDK_INT>=35){android.graphics.Insets s=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());root.setPadding(s.left,s.top,s.right,s.bottom);}
            return insets;
        });
        LinearLayout top=horizontal();top.setPadding(dp(20),dp(12),dp(20),dp(8));top.setMinimumHeight(dp(64));
        boolean nav=page.equals("home")||page.equals("files")||page.equals("settings");
        if(page.equals("home")){
            icon("logo",MINT,44,top);TextView brand=text("NearDrop",24,TEXT,true);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.leftMargin=dp(6);top.addView(brand,p);
            top.addView(iconButton("settings",this::showSettings,"Settings"),new LinearLayout.LayoutParams(dp(44),dp(44)));
        }else{
            if(!nav)top.addView(iconButton("back",this::goHome,"Back"),new LinearLayout.LayoutParams(dp(40),dp(40)));
            TextView label=text(heading,21,TEXT,true);label.setMaxLines(2);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.leftMargin=dp(nav?0:8);top.addView(label,p);
        }
        root.addView(top,new LinearLayout.LayoutParams(-1,-2));
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setClipToPadding(false);
        LinearLayout wrap=new LinearLayout(this);wrap.setOrientation(1);wrap.setPadding(dp(18),dp(9),dp(18),dp(22));scroll.addView(wrap,new ScrollView.LayoutParams(-1,-2));root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        if(tagline!=null&&!tagline.isEmpty())add(wrap,text(tagline,15,MUTED,false),0);
        body=new LinearLayout(this);body.setOrientation(1);add(wrap,body,tagline==null||tagline.isEmpty()?0:16);
        if(nav){
            View divider=new View(this);divider.setBackgroundColor(STROKE);root.addView(divider,new LinearLayout.LayoutParams(-1,dp(1)));
            LinearLayout bottom=horizontal();bottom.setPadding(dp(10),dp(6),dp(10),dp(10));
            String[] labels={"Home","Transfers","Settings"},icons={"home","transfers","settings"},keys={"home","files","settings"};
            for(int n=0;n<3;n++){final int index=n;boolean chosen=page.equals(keys[n]);LinearLayout tab=new LinearLayout(this);tab.setOrientation(1);tab.setGravity(Gravity.CENTER);tab.setPadding(dp(2),dp(4),dp(2),dp(4));tab.setMinimumHeight(dp(56));
                LinearLayout capsule=horizontal();capsule.setGravity(Gravity.CENTER);icon(icons[n],chosen?MINT:TEXT,24,capsule);
                tab.addView(capsule,new LinearLayout.LayoutParams(dp(61),dp(33)));TextView t=centered(labels[n],12,chosen?accentText():TEXT,chosen);tab.addView(t);View selected=new View(this);selected.setBackground(bg(chosen?MINT:BG,3,0));LinearLayout.LayoutParams sel=new LinearLayout.LayoutParams(dp(57),dp(4));sel.topMargin=dp(6);tab.addView(selected,sel);tab.setContentDescription(labels[n]+(chosen?", selected":""));tab.setFocusable(true);tab.setOnClickListener(v->{if(index==0)showHome();else if(index==1)showRecent();else showSettings();});bottom.addView(tab,new LinearLayout.LayoutParams(0,-2,1));
            }root.addView(bottom,new LinearLayout.LayoutParams(-1,-2));
        }
        setContentView(root);if(Build.VERSION.SDK_INT>=35)root.requestApplyInsets();if(!previous.equals(page)){body.setAlpha(.72f);body.animate().alpha(1f).setDuration(140).start();}
    }
    private LinearLayout networkBanner(){
        boolean online=!localAddresses().isEmpty();LinearLayout banner=horizontal();banner.setPadding(dp(14),dp(11),dp(14),dp(11));banner.setBackground(bg(subtle(),14,0));icon("wifi",TEXT,24,banner);
        TextView t=text(online?"Connected to local network":"Connect to Wi-Fi or hotspot",15,TEXT,true);LinearLayout.LayoutParams tParams=new LinearLayout.LayoutParams(0,-2,1);tParams.leftMargin=dp(10);banner.addView(t,tParams);
        banner.setOnClickListener(v->networkHelp());banner.setContentDescription(online?"Local network connected. Network settings":"Connect to network");return banner;
    }
    private LinearLayout homeAction(String title,String glyph,boolean send,Runnable run){
        LinearLayout v=new LinearLayout(this);v.setOrientation(1);v.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);v.setPadding(dp(19),dp(15),dp(15),dp(15));v.setMinimumHeight(dp(103));
        int foreground=send?0xffffffff:primaryText();v.setBackground(ripple(send?MINT:solid(),0,17));icon(glyph,foreground,34,v);add(v,text(title,27,foreground,true),6);v.setContentDescription(title+" files");v.setFocusable(true);v.setOnClickListener(x->run.run());return v;
    }
    private void showHome(){
        layout("home","","");add(body,heading("Here to share.",39),3);add(body,networkBanner(),16);
        NearGraphic art=new NearGraphic(this,"hero",MINT);art.setBackground(bg(TINT,20,0));int screenDp=getResources().getConfiguration().screenWidthDp;int heroH=dp(Math.min(178,Math.max(130,screenDp*.47f)));LinearLayout.LayoutParams a=new LinearLayout.LayoutParams(-1,heroH);a.topMargin=dp(13);body.addView(art,a);
        LinearLayout action=horizontal();LinearLayout send=homeAction("Send","send",true,()->{if(activeSend||!pending.isEmpty()||!batch.isEmpty()&&paused)showActive();else showSend();});LinearLayout recv=homeAction("Receive","receive",false,this::chooseNetwork);
        send.setEnabled(plannerReady);recv.setEnabled(plannerReady);send.setAlpha(plannerReady?1f:.45f);recv.setAlpha(plannerReady?1f:.45f);
        action.addView(send,new LinearLayout.LayoutParams(0,-2,1));LinearLayout.LayoutParams t=new LinearLayout.LayoutParams(0,-2,1);t.leftMargin=dp(10);action.addView(recv,t);add(body,action,14);
        LinearLayout header=horizontal();TextView label=text("Nearby devices",22,TEXT,true);header.addView(label,new LinearLayout.LayoutParams(0,-2,1));TextView find=text("Find devices",15,accentText(),true);find.setGravity(Gravity.CENTER);find.setMinHeight(dp(48));find.setPadding(dp(5),0,0,0);find.setOnClickListener(v->{if(activeSend||receivingWanted){error("Finish the active session before finding another receiver.");return;}findNearby();});header.addView(find,new LinearLayout.LayoutParams(-2,-2));add(body,header,10);
        boolean fresh=homeScanned&&SystemClock.elapsedRealtime()-nearbyFoundAt<60000&&!localAddresses().isEmpty();
        divider(body);
        if(!fresh||homeNearby.isEmpty()){TextView empty=text(fresh?"No receivers found. Ask the other device to open Receive, then try again.":"Open Receive on another device, then tap Find devices.",14,MUTED,false);add(body,empty,12);}
        else for(Discovery.Nearby device:homeNearby){LinearLayout row=horizontal();row.setPadding(dp(4),dp(11),dp(4),dp(11));icon("device",TEXT,31,row);LinearLayout info=new LinearLayout(this);info.setOrientation(1);LinearLayout.LayoutParams inf=new LinearLayout.LayoutParams(0,-2,1);inf.leftMargin=dp(14);row.addView(info,inf);TextView n=text(device.name,16,TEXT,true);n.setMaxLines(2);add(info,n,0);add(info,text(device.host+" • Verify to pair",13,MUTED,false),2);TextView pair=text("Pair",15,accentText(),true);pair.setPadding(dp(10),0,dp(4),0);pair.setGravity(Gravity.CENTER);pair.setMinHeight(dp(48));pair.setOnClickListener(v->{if(activeSend||receivingWanted){error("Finish the active session first.");return;}enterVerification(device);});row.addView(pair,new LinearLayout.LayoutParams(-2,-2));add(body,row,0);divider(body);}
    }
    private void showSettings(){
        layout("settings","Settings","Manage the way NearDrop connects.");
        add(body,networkBanner(),0);
        LinearLayout network=card();add(network,text("Local connection",20,TEXT,true),0);add(network,text("Connect both devices to the same Wi-Fi or existing hotspot. Mobile data is not required.",14,MUTED,false),6);
        add(network,button("Wi-Fi / hotspot settings",true,this::networkHelp),12);add(body,network,16);
        LinearLayout appearanceCard=card();add(appearanceCard,text("Appearance",20,TEXT,true),0);Switch appearance=new Switch(this);appearance.setText("Dark mode");appearance.setTextColor(TEXT);appearance.setChecked(dark);appearance.setOnCheckedChangeListener((v,on)->{if(on==dark)return;if(activeSend||receivingWanted){appearance.setChecked(dark);error("Finish the active session before changing appearance.");return;}prefs().edit().putBoolean("dark",on).apply();recreate();});add(appearanceCard,appearance,9);add(body,appearanceCard,12);
        LinearLayout tuning=card();add(tuning,text("Transfer performance",20,TEXT,true),0);Switch fast=new Switch(this);fast.setText("Experimental parallel mode");fast.setTextColor(TEXT);fast.setChecked(experimental);fast.setEnabled(!activeSend);fast.setOnCheckedChangeListener((v,on)->{experimental=on;prefs().edit().putBoolean("parallel",on).apply();});add(tuning,fast,9);add(tuning,text("Default is one stream. Experimental mode may use two streams for eligible multi-file batches. Actual speed depends on the local network and storage.",13,MUTED,false),6);add(body,tuning,12);
        LinearLayout privacy=card();add(privacy,text("Privacy & storage",20,TEXT,true),0);add(privacy,text("Pair with a trusted device. Files transfer locally using encrypted connections and never go through the cloud. Received files remain private until you save a copy.",14,MUTED,false),6);
        add(privacy,button("View received files",false,this::showRecent),12);add(body,privacy,12);add(body,centered("NearDrop 0.3.0 • Local only",12,MUTED,false),24);
    }
    private void networkHelp(){
        LinearLayout content=new LinearLayout(this);content.setOrientation(1);content.setPadding(dp(20),dp(10),dp(20),dp(10));add(content,text("No router? Set up a phone hotspot",18,TEXT,true),0);
        add(content,text("1. Turn on hotspot on one phone using system settings. If the phone allows it, mobile data can stay off.\n2. Join that network from the other phone or PC.\n3. Open Receive on one device and Find nearby devices on the other. QR and manual pairing also work.",15,MUTED,false),8);
        add(content,text(localAddresses().isEmpty()?"Not connected to a local IPv4 network yet.":"Local network detected. Return here after connecting.",14,TEXT,true),10);
        new AlertDialog.Builder(this).setTitle("Connect without internet").setView(content).setPositiveButton("Wi-Fi settings",(d,w)->startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS))).setNeutralButton("Hotspot settings",(d,w)->{try{startActivity(new Intent("android.settings.TETHER_SETTINGS"));}catch(Exception e){startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));}}).setNegativeButton("Done",null).show();
    }
    private void showSend(){
        if(activeSend){showActive();return;}
        layout("send","Send files","Connect securely with your receiver, then choose the files to send.");
        add(body,networkBanner(),0);
        LinearLayout c=card();add(c,text("1  Pair with a device",20,TEXT,true),0);
        summary=text(peer==null?"Scan the receiver’s NearDrop QR code or paste the full pairing code.":("Paired with "+peer.host+":"+peer.port+" • verifies securely when sending"),15,peer==null?MUTED:accentText(),false);add(c,summary,7);
        add(c,actionRow("Find nearby devices","wifi",true,this::findNearby),14);
        add(c,actionRow("Scan QR code","qr",false,this::scanPermission),9);add(c,actionRow("Paste pairing code","copy",false,this::pasteCode),9);add(body,c,14);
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
        layout("active","Transfer","");
        activeHeadline=heading("Sending files",35);add(body,activeHeadline,4);
        LinearLayout connection=horizontal();connection.setPadding(dp(2),dp(9),dp(2),dp(6));icon("device",TEXT,40,connection);
        LinearLayout meta=new LinearLayout(this);meta.setOrientation(1);LinearLayout.LayoutParams m=new LinearLayout.LayoutParams(0,-2,1);m.leftMargin=dp(14);connection.addView(meta,m);meta.addView(text(peer==null?"Receiver":"Device "+peer.host,17,TEXT,true));secureLabel=text("Pairing ready",14,MUTED,false);meta.addView(secureLabel);add(body,connection,12);
        activePercent=heading("0%",82);activePercent.setSingleLine();activePercent.setAutoSizeTextTypeUniformWithConfiguration(46,82,2,android.util.TypedValue.COMPLEX_UNIT_SP);body.addView(activePercent,new LinearLayout.LayoutParams(-1,dp(106)));
        activeTrack=new NearGraphic(this,"track",MINT);body.addView(activeTrack,new LinearLayout.LayoutParams(-1,dp(15)));
        LinearLayout stats=horizontal();stats.setGravity(Gravity.CENTER_VERTICAL);
        totalLabel=text("0 B / 0 B",13,TEXT,true);activeRate=centered("Waiting",13,TEXT,true);timeLabel=text("",13,TEXT,true);timeLabel.setGravity(Gravity.END);
        stats.addView(totalLabel,new LinearLayout.LayoutParams(0,-2,1.3f));View div1=new View(this);div1.setBackgroundColor(STROKE);stats.addView(div1,new LinearLayout.LayoutParams(dp(1),dp(22)));
        stats.addView(activeRate,new LinearLayout.LayoutParams(0,-2,1));View div2=new View(this);div2.setBackgroundColor(STROKE);stats.addView(div2,new LinearLayout.LayoutParams(dp(1),dp(22)));stats.addView(timeLabel,new LinearLayout.LayoutParams(0,-2,.85f));add(body,stats,12);
        statusText=text(transferStatus,13,MUTED,false);add(body,statusText,9);
        fileRows=new LinearLayout(this);fileRows.setOrientation(1);add(body,fileRows,20);buildRows();
        LinearLayout controls=horizontal();
        if(activeSend){cancelButton=button("Cancel",false,this::cancelActive);retryButton=button(stagingNow?"Preparing…":"Pause",true,()->pauseActive());retryButton.setEnabled(!stagingNow);retryButton.setAlpha(stagingNow?.5f:1f);}
        else if(!pending.isEmpty()){cancelButton=button("Discard",false,this::cancelActive);retryButton=button(peer==null?"Pair & resume":"Resume",true,()->{if(peer==null)showSend();else retry();});}
        else{cancelButton=button("Transfers",false,this::showRecent);retryButton=button("Send more",true,this::showSend);}
        controls.addView(retryButton,new LinearLayout.LayoutParams(0,-2,1));LinearLayout.LayoutParams r=new LinearLayout.LayoutParams(0,-2,1);r.leftMargin=dp(12);controls.addView(cancelButton,r);add(body,controls,22);
        if(!activeSend&&!pending.isEmpty()&&peer!=null)add(body,button("Pair with receiver again",false,this::showSend),9);
        refreshActive();
    }
    private void buildRows(){
        if(fileRows==null)return;fileRows.removeAllViews();rowMeta.clear();rowIndicators.clear();
        ArrayList<Staged> snapshot; synchronized(this){snapshot=new ArrayList<>(batch);}
        divider(fileRows);
        for(Staged entry:snapshot){
            LinearLayout row=horizontal();row.setPadding(dp(3),dp(13),dp(3),dp(13));
            String ext=entry.name.toLowerCase(Locale.ROOT);String glyph=ext.matches(".*\\.(png|jpg|jpeg|webp|gif)$")?"image":ext.matches(".*\\.(mp4|mov|avi|mkv)$")?"video":"file";
            icon(glyph,TEXT,34,row);
            LinearLayout middle=new LinearLayout(this);middle.setOrientation(1);LinearLayout.LayoutParams ml=new LinearLayout.LayoutParams(0,-2,1);ml.leftMargin=dp(15);row.addView(middle,ml);TextView filename=text(entry.name,15,TEXT,true);filename.setMaxLines(2);middle.addView(filename);
            TextView meta=text("",13,MUTED,false);middle.addView(meta);rowMeta.put(entry,meta);
            NearGraphic indicator=icon("indicator",MINT,28,row);rowIndicators.put(entry,indicator);add(fileRows,row,0);divider(fileRows);
        }
    }
    private void refreshActive(){
        if(!screen.equals("active")||activeTrack==null)return;
        ArrayList<Staged> snapshot;synchronized(this){snapshot=new ArrayList<>(batch);}
        if(rowMeta.size()!=snapshot.size())buildRows();
        long total=0,done=0;boolean all=!snapshot.isEmpty();int n=0;for(Staged x:snapshot){total+=x.length;done+=Math.min(x.length,x.done);all&=x.completed;if(x.completed)n++;
            TextView m=rowMeta.get(x);NearGraphic indicator=rowIndicators.get(x);if(m!=null){int value=x.length==0?(x.completed?100:0):(int)Math.min(x.completed?100:99,100d*x.done/x.length);m.setText(bytes(x.length)+" • "+(x.completed?"Complete":x.done==0?"Queued":bytes(x.done)+" ("+value+"%)"));indicator.progress(value/100f,x.completed?"done":value==0?"queued":"active","");}}
        float fraction=total==0?(all?1f:0f):(float)Math.min(1d,done/(double)total);int percent=all?100:Math.min(99,(int)(fraction*100));String rate=stagingNow?"Preparing":activeSend?(speed>0?bytes(speed)+"/s":"Waiting"):paused?"Paused":all?"Done":"Stopped";
        activeHeadline.setText(stagingNow?"Preparing files":activeSend?"Sending "+snapshot.size()+" "+(snapshot.size()==1?"file":"files"):paused?"Transfer paused":all?"Transfer complete":"Transfer summary");
        activePercent.setText(stagingNow?"…":percent+"%");activeTrack.progress(stagingNow?0f:fraction,"","");totalLabel.setText(stagingNow?"Preparing":bytes(done)+" / "+bytes(total));activeRate.setText(rate);timeLabel.setText(!stagingNow&&activeSend&&speed>0&&total>done?Math.max(1,(total-done)/speed)+"s left":n+"/"+snapshot.size()+" files");
        secureLabel.setText(securePeer&&activeSend?"✓ Verified device":peer!=null?"Paired • awaiting connection":"Not paired");secureLabel.setTextColor(securePeer&&activeSend?accentText():MUTED);statusText.setText(transferStatus);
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
                new AlertDialog.Builder(this).setTitle("Change receiver?").setMessage("The selected receiver must approve the exact saved files again. Make sure you recognize the device. Your outgoing files are kept.").setPositiveButton("Change",(d,w)->{peer=p;showSend();}).setNegativeButton("Cancel",null).show();return;
            }
            peer=p;showSend();
        }catch(Exception e){error("This does not look like a valid NearDrop pairing code.");}
    }
    private String deviceName(){String n=android.os.Build.MANUFACTURER+" "+android.os.Build.MODEL;return n.length()>60?n.substring(0,60):n;}
    private synchronized void closeAdvertiser(){Discovery.Advertiser a=advertiser;advertiser=null;if(a!=null)try{a.close();}catch(Exception ignored){}WifiManager.MulticastLock l=receiverDiscoveryLock;receiverDiscoveryLock=null;if(l!=null&&l.isHeld())try{l.release();}catch(Exception ignored){}}
    private WifiManager.MulticastLock multicastLock(String label){try{WifiManager wifi=(WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);if(wifi!=null){WifiManager.MulticastLock l=wifi.createMulticastLock(label);l.setReferenceCounted(false);l.acquire();return l;}}catch(Exception ignored){}return null;}
    private void releaseDiscoveryLock(){WifiManager.MulticastLock l=discoveryLock;discoveryLock=null;if(l!=null&&l.isHeld())try{l.release();}catch(Exception ignored){}}
    private void findNearby(){
        final boolean inline=screen.equals("home");
        if(localAddresses().isEmpty()){networkHelp();return;}
        final AlertDialog looking=new AlertDialog.Builder(this).setTitle("Finding local devices…").setMessage("Searching the current Wi-Fi or hotspot. You can also scan a QR code.").setNegativeButton("Cancel",null).show();
        final AtomicBoolean dismissed=new AtomicBoolean(false);looking.setOnCancelListener(d->dismissed.set(true));looking.setOnDismissListener(d->dismissed.set(true));
        discoveryWork.submit(()->{List<Discovery.Nearby> found;try{discoveryLock=multicastLock("NearDrop:Discovery");found=Discovery.scan(2000,dismissed);}catch(Exception e){found=Collections.emptyList();}finally{releaseDiscoveryLock();}
            final List<Discovery.Nearby> devices=found;ui(()->{if(dismissed.get())return;looking.dismiss();if(inline&&screen.equals("home")){homeNearby=new ArrayList<>(devices);homeScanned=true;nearbyFoundAt=SystemClock.elapsedRealtime();showHome();return;}if(devices.isEmpty()){new AlertDialog.Builder(this).setTitle("No nearby devices found").setMessage("Make sure both devices use the same local network and NearDrop Receive is active. Some hotspots isolate devices. QR or full pairing code remains available.").setPositiveButton("Scan QR",(d,w)->scanPermission()).setNegativeButton("Close",null).show();return;}
                String[] labels=new String[devices.size()];for(int j=0;j<devices.size();j++)labels[j]=devices.get(j).name+" • "+devices.get(j).host;
                new AlertDialog.Builder(this).setTitle("Choose nearby receiver").setItems(labels,(d,w)->enterVerification(devices.get(w))).setNegativeButton("Cancel",null).show();});
        });
    }
    private void enterVerification(Discovery.Nearby device){
        EditText code=new EditText(this);code.setHint("XXXX-XXXX-XXXX");code.setSingleLine(true);code.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);code.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(20)});
        new AlertDialog.Builder(this).setTitle("Verify "+device.name).setMessage("Type the verification code displayed on the receiver itself. This checks the device's secure identity.").setView(code).setPositiveButton("Connect",(d,w)->connectNearby(device,code.getText().toString())).setNegativeButton("Cancel",null).show();
    }
    private void connectNearby(Discovery.Nearby device,String typed){
        final String verification=typed.replace("•","").replace("-","").replace(" ","").trim();if(!verification.matches("(?i)[0-9a-f]{12}")){error("Enter the 12 hexadecimal characters shown on the receiver.");return;}
        String requestCode=Discovery.newRequestCode();final AtomicBoolean aborted=new AtomicBoolean(false);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Confirm on receiver").setMessage("Your request code: "+requestCode+"\nCheck that the receiver displays the same request code, then accept there.").setNegativeButton("Cancel",(d,w)->aborted.set(true)).create();dialog.setOnCancelListener(d->aborted.set(true));dialog.show();
        discoveryWork.submit(()->{try{Pairing result=Discovery.connect(device,verification,deviceName(),requestCode,aborted);ui(()->{dialog.dismiss();if(!aborted.get())applyPair(result.encode());});}catch(Exception e){ui(()->{dialog.dismiss();if(!aborted.get())error("Could not pair nearby. Check the receiver code or scan its QR.");});}});
    }
    private boolean askPairConsent(String senderName,String senderHost,String requestCode){return promptConsent("Nearby pairing request",Collections.singletonList(senderName+" • "+senderHost),"Check this request code against the sender screen: "+requestCode+". Only accept if it matches.");}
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
            if(!uris.isEmpty()) stageAndSend(uris,true);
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
    private File staging(){File d=new File(getFilesDir(),"send");d.mkdirs();return d;}
    private AtomicFile journal(){return new AtomicFile(new File(getFilesDir(),"transfer-state.json"));}
    private synchronized void restoreState(){
        pending.clear();batch.clear();sentHistory.clear();Set<String> retained=new HashSet<>();boolean okay=false;
        try(FileInputStream in=journal().openRead()){
            ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];for(int n;(n=in.read(b))>=0;)if(n>0){if(out.size()+n>2*1024*1024)throw new IOException("State too large");out.write(b,0,n);}
            JSONObject data=new JSONObject(out.toString("UTF-8"));JSONArray q=data.optJSONArray("queue");
            if(q!=null)for(int i=0;i<q.length()&&i<MAX_BATCH;i++){JSONObject o=q.getJSONObject(i);String leaf=o.getString("file");if(!leaf.matches("payload-[A-Za-z0-9_-]{1,120}\\.bin"))continue;File f=new File(staging(),leaf);if(!f.isFile()||java.nio.file.Files.isSymbolicLink(f.toPath())||f.length()!=o.getLong("length")||!retained.add(leaf))continue;Staged item=new Staged(f,o.getString("name"));pending.add(item);batch.add(item);}
            JSONArray h=data.optJSONArray("sent");if(h!=null)for(int i=0;i<h.length()&&i<1000;i++){JSONObject o=h.getJSONObject(i);sentHistory.add(new History(o.getString("name"),o.getLong("bytes"),o.getLong("when")));}
            okay=true;
        }catch(FileNotFoundException e){okay=true;}catch(Exception e){transferStatus="Saved transfer state could not be read.";}
        if(okay){File[] files=staging().listFiles();if(files!=null)for(File f:files)if(f.isFile()&&f.getName().startsWith("payload-")&&!retained.contains(f.getName()))f.delete();}
        if(!pending.isEmpty()){paused=true;transferStatus="Saved locally • pair with the receiver to resume";}
    }
    private synchronized boolean persistState(){
        AtomicFile a=journal();FileOutputStream out=null;try{JSONArray q=new JSONArray(),h=new JSONArray();for(Staged e:pending)q.put(new JSONObject().put("file",e.file.getName()).put("name",e.name).put("length",e.length));for(History e:sentHistory)h.put(new JSONObject().put("name",e.name).put("bytes",e.bytes).put("when",e.when));JSONObject data=new JSONObject().put("version",1).put("queue",q).put("sent",h);
            out=a.startWrite();out.write(data.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));a.finishWrite(out);return true;
        }catch(Exception e){if(out!=null)a.failWrite(out);return false;}
    }
    private synchronized void discardPending(){
        ArrayList<Staged> old=new ArrayList<>(pending);pending.clear();if(!persistState()){pending.addAll(old);status("Could not remove saved transfer state.");return;}for(Staged item:old){item.file.delete();batch.remove(item);}
    }
    private String safeDisplayName(String original,Set<String> used){
        StringBuilder sanitized=new StringBuilder();String src=original==null?"file":original.trim();for(int k=0;k<src.length();k++){char c=src.charAt(k);sanitized.append(c<32||c==127||c==0x202e||c==0x202d||c==92||c=='/'||c==':'||c=='*'||c=='?'||c==34||c=='<'||c=='>'||c=='|'?'_':c);}
        String n=sanitized.toString();while(n.endsWith(".")||n.endsWith(" "))n=n.substring(0,n.length()-1);
        if(n.isEmpty()||n.startsWith(".")||n.split("\\.",2)[0].trim().toUpperCase(Locale.ROOT).matches("CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]"))n="file_"+n;
        if(n.length()>150)n=n.substring(0,150);
        String base=n;int k=2;while(!used.add(n.toLowerCase(Locale.ROOT)))n=base+" ("+(k++)+")";return n;
    }
    private void stageAndSend(List<Uri> source,boolean autoSend){
        if(activeSend||receivingWanted||!pending.isEmpty()||source.isEmpty())return;
        synchronized(this){batch.clear();}activeSend=true;stagingNow=true;paused=false;discardAfterCancel=false;securePeer=false;speed=0;cancel.set(false);started=SystemClock.elapsedRealtime();transferStatus="Preparing selected files…";showActive();beginSession("Preparing local files • tap to monitor");
        sending.submit(()->{Set<String> used=new HashSet<>();try{
            int count=0;for(Uri uri:source){if(count++>=MAX_BATCH)break;if(cancel.get())throw new InterruptedIOException("Cancelled");if(uri==null||!"content".equals(uri.getScheme()))throw new IOException("Only Android content files can be shared");
                String name=safeDisplayName(displayName(uri),used);File f=File.createTempFile("payload-",".bin",staging());long total=size(uri),done=0,last=0;boolean ok=false;
                try(InputStream in=getContentResolver().openInputStream(uri);FileOutputStream out=new FileOutputStream(f)){if(in==null)throw new IOException("File unavailable");byte[] b=new byte[256*1024];for(int n;(n=in.read(b))>=0;){if(cancel.get())throw new InterruptedIOException("Cancelled");if(n==0)continue;if(done>MAX_FILE-n)throw new IOException("File too large");out.write(b,0,n);done+=n;if(SystemClock.elapsedRealtime()-last>200){status("Preparing "+name+" • "+bytes(done)+(total>=0?" of "+bytes(total):""));last=SystemClock.elapsedRealtime();}}out.getFD().sync();ok=true;}finally{if(!ok)f.delete();}
                Staged item=new Staged(f,name);synchronized(this){pending.add(item);batch.add(item);if(!persistState()){pending.remove(item);batch.remove(item);f.delete();throw new IOException("Could not save outgoing checkpoint");}}ui(()->refreshActive());
            }
            stagingNow=false;if(autoSend&&peer!=null&&!cancel.get()){ui(()->{if(screen.equals("active"))showActive();});sendPending();}else{paused=true;status("Files prepared • pair and resume when ready");}
        }catch(Exception e){status(safe(e));}finally{sendEnded();}});
    }
    private void retry(){if(activeSend||receivingWanted||pending.isEmpty())return;if(peer==null){showSend();return;}activeSend=true;stagingNow=false;paused=false;discardAfterCancel=false;securePeer=false;speed=0;cancel.set(false);transferStatus="Resuming verified files…";showActive();beginSession("Sending files • tap to monitor");sending.submit(()->{try{sendPending();}catch(Exception e){status(safe(e));}finally{sendEnded();}});}
    private void sendPending()throws Exception{
        ArrayList<Staged> snapshot;synchronized(this){snapshot=new ArrayList<>(pending);}
        if(snapshot.isEmpty())return;if(cancel.get())throw new InterruptedIOException("Transfer paused. Resume to retry.");
        ArrayList<TransferEngine.SendFile> files=new ArrayList<>();Map<String,Staged> byName=new HashMap<>();for(Staged x:snapshot){files.add(new TransferEngine.SendFile(x.file,x.name));byName.put(x.name,x);}
        started=SystemClock.elapsedRealtime();speed=0;securePeer=false;speedName="";
        TransferEngine.Listener outgoing=new TransferEngine.Listener(){
            public boolean accept(String n,long b){return false;}
            public void progress(String n,long done,long total){Staged e=byName.get(n);if(e!=null){e.done=done;updateProgress(n,done,total);}}
            public void completed(String n,File file){Staged item=byName.get(n);if(item==null)return;synchronized(MainActivity.this){if(!pending.remove(item))return;item.completed=true;item.done=item.length;sentThisSession.add(item);History h=new History(n,item.length,System.currentTimeMillis());sentHistory.add(0,h);if(sentHistory.size()>1000)sentHistory.remove(sentHistory.size()-1);
                if(persistState())item.file.delete();else{pending.add(item);item.completed=false;sentHistory.remove(h);transferStatus="Sent, but could not save receipt. Keep files to safely retry.";cancel.set(true);ui(()->refreshActive());return;}}
                status("Sent "+n);ui(()->refreshActive());}
            public void status(String m){if(m.startsWith("Waiting for receiver")||m.startsWith("Sending")||m.startsWith("Resuming"))securePeer=true;MainActivity.this.status(m);}
        };
        if(files.size()==1){TransferEngine.SendFile one=files.get(0);TransferEngine.send(peer,one.file,one.name,outgoing,cancel);}else TransferEngine.sendBatch(peer,files,outgoing,cancel,experimental?2:1);
    }
    private void sendEnded(){activeSend=false;stagingNow=false;securePeer=false;speed=0;if(discardAfterCancel){discardPending();discardAfterCancel=false;transferStatus="Transfer cancelled";}else if(!pending.isEmpty()){paused=true;if(transferStatus.equals("Ready"))transferStatus="Transfer saved • re-pair if needed";}if(destroyed)return;ui(()->{stopServiceIfIdle();if(screen.equals("active"))showActive();else if(screen.equals("send"))showSend();});}
    private void status(String s){transferStatus=s;ui(()->{if(statusText!=null)statusText.setText(s);refreshActive();});}
    private synchronized void updateProgress(String name,long done,long total){
        long now=SystemClock.elapsedRealtime();
        if(activeSend&&!stagingNow){long aggregate=0;for(Staged x:batch)aggregate+=Math.max(0,Math.min(x.length,x.done));if(!"batch".equals(speedName)||aggregate<speedPrevious){speedName="batch";speedBase=aggregate;speedStart=now;lastUpdate=0;}speedPrevious=aggregate;if(now-lastUpdate<120&&done!=total)return;lastUpdate=now;speed=(long)((aggregate-speedBase)*1000d/Math.max(1,now-speedStart));ui(()->refreshActive());return;}
        if(receivingWanted&&receiveTotals.containsKey(name)){receiveDone.put(name,done);done=0;total=0;for(long n:receiveDone.values())done+=n;for(long n:receiveTotals.values())total+=n;name="Incoming batch";}
        if(!name.equals(speedName)||done<speedPrevious||started>speedStart){speedName=name;speedBase=done;speedStart=now;lastUpdate=0;}
        speedPrevious=done;if(now-lastUpdate<120&&done!=total)return;lastUpdate=now;
        long rate=(long)((done-speedBase)*1000d/Math.max(1,now-speedStart));speed=rate;
        final String uiName=name;final long uiDone=done,uiTotal=total;ui(()->{if(screen.equals("active")){refreshActive();return;}if(statusText==null||progressBar==null)return;statusText.setText(uiName);progressBar.setIndeterminate(uiTotal<0);if(uiTotal>0)progressBar.setProgress((int)Math.min(1000,1000d*uiDone/uiTotal));else if(uiTotal==0)progressBar.setProgress(1000);progressLabel.setText(bytes(uiDone)+(uiTotal>=0?" / "+bytes(uiTotal):"")+"   •   "+bytes(rate)+"/s");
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
        if(receivingWanted&&receiver!=null){showReceive(receiver.pairing());return;}
        ArrayList<InetAddress> ips=localAddresses();if(ips.isEmpty()){networkHelp();return;}
        if(ips.size()==1){startReceive(ips.get(0));return;}
        String[] names=new String[ips.size()];for(int i=0;i<names.length;i++)names[i]=ips.get(i).getHostAddress();
        new AlertDialog.Builder(this).setTitle("Choose local network address").setItems(names,(d,w)->startReceive(ips.get(w))).setNegativeButton("Cancel",null).show();
    }
    private File receiveDir(){File d=new File(getFilesDir(),"received");d.mkdirs();return d;}
    private void startReceive(InetAddress ip){
        receivingWanted=true;beginSession("Ready to receive • tap to approve requests");layout("receive","Receive files","Waiting on your local network. Approve the exact incoming files before saving.");addProgress();status("Starting receiver…");add(body,button("Stop receiving",false,this::stopReceive),12);
        receiverWork.submit(()->{
            try{
                TransferEngine.Receiver r=TransferEngine.listen(ip,receiveDir(),new TransferEngine.Listener(){
                    public boolean accept(String n,long b){return askConsent(n,b);}
                    public boolean acceptBatch(List<TransferEngine.Offer> offers){return askBatchConsent(offers);}
                    public void progress(String n,long d,long t){updateProgress(n,d,t);}
                    public void completed(String n,File f){ui(()->{recent.add(f);status("Received "+n);Toast.makeText(MainActivity.this,"Received "+n,Toast.LENGTH_LONG).show();});}
                    public void status(String m){MainActivity.this.status(m);if(m.startsWith("Pairing expired"))ui(()->{stopReceive();error("Pairing expired. Start Receive again.");});}
                });
                if(!receivingWanted||destroyed){r.close();return;}receiver=r;
                try{receiverDiscoveryLock=multicastLock("NearDrop:ReceiveDiscovery");advertiser=Discovery.advertise(r.pairing(),deviceName(),(n,h,c)->askPairConsent(n,h,c));}catch(Exception ignored){closeAdvertiser();}
                if(!receivingWanted||destroyed){closeAdvertiser();r.close();return;}
                ui(()->{if(receivingWanted)showReceive(r.pairing());});
            }catch(Exception e){receivingWanted=false;ui(()->{stopServiceIfIdle();status("Could not start receiver");error(safe(e));});}
        });
    }
    private void showReceive(Pairing pair){
        pairText=pair.encode();layout("receive","Receive","");
        add(body,heading("Ready to receive.",39),6);
        LinearLayout qrPanel=new LinearLayout(this);qrPanel.setOrientation(1);qrPanel.setGravity(Gravity.CENTER);qrPanel.setPadding(dp(14),dp(16),dp(14),dp(16));qrPanel.setBackground(bg(TINT,20,0));
        try{int pixels=768;com.google.zxing.common.BitMatrix matrix=new QRCodeWriter().encode(pairText,BarcodeFormat.QR_CODE,pixels,pixels);Bitmap bmp=Bitmap.createBitmap(pixels,pixels,Bitmap.Config.ARGB_8888);int[] buffer=new int[pixels*pixels];
            for(int y=0;y<pixels;y++)for(int x=0;x<pixels;x++)buffer[y*pixels+x]=matrix.get(x,y)?0xff000000:0xffffffff;
            bmp.setPixels(buffer,0,pixels,0,0,pixels,pixels);ImageView iv=new ImageView(this);iv.setImageBitmap(bmp);iv.setBackground(bg(0xffffffff,6,0));iv.setPadding(dp(7),dp(7),dp(7),dp(7));iv.setContentDescription("NearDrop pairing QR code");int qrSize=Math.min(dp(226),Math.max(dp(144),dp(getResources().getConfiguration().screenWidthDp-76)));LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(qrSize,qrSize);params.gravity=Gravity.CENTER;qrPanel.addView(iv,params);
        }catch(Exception e){add(qrPanel,centered("QR unavailable. Copy pairing code instead.",14,RED,false),8);}
        add(body,qrPanel,18);
        add(body,centered("Nearby verification code",15,MUTED,false),17);
        Discovery.Advertiser advertised=advertiser;
        if(advertised!=null){String raw=advertised.verificationCode().replaceAll("[^A-Za-z0-9]","");String shown=raw.length()==12?raw.substring(0,4)+" • "+raw.substring(4,8)+" • "+raw.substring(8):advertised.verificationCode();TextView verify=centered(shown,29,TEXT,true);verify.setTypeface(Typeface.create("sans-serif-black",Typeface.NORMAL));verify.setSingleLine();verify.setAutoSizeTextTypeUniformWithConfiguration(18,29,1,android.util.TypedValue.COMPLEX_UNIT_SP);body.addView(verify,new LinearLayout.LayoutParams(-1,dp(48)));}
        else add(body,centered("Use QR or full pairing code",20,TEXT,true),7);
        LinearLayout copy=actionRow("Copy pairing code","copy",false,()->copyPair(pairText));add(body,copy,12);
        LinearLayout secure=horizontal();secure.setPadding(dp(8),dp(12),dp(8),dp(12));icon("shield",TEXT,32,secure);LinearLayout msg=new LinearLayout(this);msg.setOrientation(1);LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(0,-2,1);sp.leftMargin=dp(16);secure.addView(msg,sp);add(msg,text("Secure approval",16,TEXT,true),0);add(msg,text("Confirm the request code and approve incoming files.",14,MUTED,false),3);add(body,secure,12);
        add(body,button("Stop receiving",true,this::stopReceive),14);
        addProgress();status("Waiting for sender…");add(body,button("View received files",false,this::showRecent),10);
    }
    private void copyPair(String value){
        ClipData clip=ClipData.newPlainText("NearDrop pairing",value);if(Build.VERSION.SDK_INT>=33){android.os.PersistableBundle extras=new android.os.PersistableBundle();extras.putBoolean("android.content.extra.IS_SENSITIVE",true);clip.getDescription().setExtras(extras);}((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(clip);Toast.makeText(this,"Full pairing code copied",Toast.LENGTH_SHORT).show();
    }
    private boolean askConsent(String name,long total){boolean okay=promptConsent("Incoming file",Collections.singletonList(name+" • "+bytes(total)),"The securely paired device wants to send this file. Accept only if you recognize it.");if(okay)synchronized(this){receiveDone.clear();receiveTotals.clear();receiveTotals.put(name,total);}return okay;}
    private boolean askBatchConsent(List<TransferEngine.Offer> offers){ArrayList<String> lines=new ArrayList<>();long total=0;for(TransferEngine.Offer o:offers){total+=o.bytes;lines.add(o.name+" • "+bytes(o.bytes));}boolean okay=promptConsent("Incoming files · "+offers.size(),lines,"Accept these exact "+offers.size()+" files ("+bytes(total)+") from the paired device?");if(okay)synchronized(this){receiveDone.clear();receiveTotals.clear();for(TransferEngine.Offer o:offers)receiveTotals.put(o.name,o.bytes);}return okay;}
    private boolean promptConsent(String title,List<String> lines,String explanation){
        if(!receivingWanted||destroyed)return false;final CountDownLatch latch=new CountDownLatch(1);final AtomicBoolean answer=new AtomicBoolean(false);final AtomicReference<AlertDialog> owned=new AtomicReference<>();
        synchronized(this){if(approval!=null)return false;approval=latch;started=SystemClock.elapsedRealtime();}
        ui(()->{if(!receivingWanted||destroyed||approval!=latch){latch.countDown();return;}LinearLayout content=new LinearLayout(this);content.setOrientation(1);content.setPadding(dp(20),dp(10),dp(20),dp(10));add(content,text(explanation,15,MUTED,false),0);ScrollView list=new ScrollView(this);LinearLayout rows=new LinearLayout(this);rows.setOrientation(1);for(String line:lines){LinearLayout item=card();add(item,text(line,16,TEXT,true),0);add(rows,item,8);}list.addView(rows);content.addView(list,new LinearLayout.LayoutParams(-1,Math.min(dp(280),dp(64)*Math.max(1,lines.size()))));approvalDialog=new AlertDialog.Builder(this).setTitle(title).setView(content).setPositiveButton("Accept",(d,w)->{answer.set(true);latch.countDown();}).setNegativeButton("Decline",(d,w)->latch.countDown()).setOnCancelListener(d->latch.countDown()).create();owned.set(approvalDialog);approvalDialog.show();});
        try{latch.await(title.equals("Nearby pairing request")?25:90,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        boolean accepted=receivingWanted&&answer.get();synchronized(this){if(approval==latch)approval=null;}ui(()->{AlertDialog old=owned.get();if(old!=null)old.dismiss();if(approvalDialog==old)approvalDialog=null;});return accepted;
    }
    private void stopReceive(){
        receivingWanted=false;closeAdvertiser();if(approval!=null)approval.countDown();TransferEngine.Receiver r=receiver;receiver=null;
        if(r!=null)receiverWork.submit(()->{try{r.close();}catch(Exception ignored){}});
        stopServiceIfIdle();showHome();
    }
    private void showRecent(){
        if(receivingWanted){new AlertDialog.Builder(this).setTitle("Stop receiving?").setMessage("Stop the receiver before opening saved files.").setPositiveButton("Stop",(d,w)->{stopReceive();showRecent();}).setNegativeButton("Stay",null).show();return;}
        layout("files","Transfers","Completed and pending files.");
        if(activeSend||!pending.isEmpty()){LinearLayout q=card();add(q,text(activeSend?"Sending in progress":"Transfer awaiting resume",18,TEXT,true),0);add(q,button("Open transfer",true,this::showActive),10);add(body,q,0);}
        add(body,text("Sent history",19,TEXT,true),15);
        ArrayList<History> sent;synchronized(this){sent=new ArrayList<>(sentHistory);}
        if(sent.isEmpty())add(body,text("No sent files yet.",14,MUTED,false),6);else for(History item:sent){LinearLayout c=card();add(c,text(item.name,16,TEXT,true),0);add(c,text(bytes(item.bytes)+" • Completed • "+android.text.format.DateFormat.getDateFormat(this).format(new Date(item.when)),13,accentText(),false),4);add(body,c,8);}
        add(body,text("Received files",19,TEXT,true),18);
        add(body,text("Save a copy to your preferred folder.",14,MUTED,false),5);
        File[] files=receiveDir().listFiles(File::isFile);if(files==null||files.length==0){add(body,text("No received files yet.",17,MUTED,false),0);return;}
        Arrays.sort(files,Comparator.comparingLong(File::lastModified).reversed());for(File f:files){if(!f.isFile()||f.getName().startsWith("."))continue;
            LinearLayout c=card();add(c,text(f.getName(),18,TEXT,true),0);add(c,text(bytes(f.length()),14,MUTED,false),5);
            add(c,button("Save a copy",true,()->{export=f;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/octet-stream");i.putExtra(Intent.EXTRA_TITLE,f.getName());startActivityForResult(i,SAVE);}),12);
            add(c,button("Open file",false,()->openReceived(f,false)),8);add(c,button("Share file",false,()->openReceived(f,true)),8);
            add(c,button("Delete local copy",false,()->new AlertDialog.Builder(this).setTitle("Delete this received file?").setPositiveButton("Delete",(d,w)->{if(f.delete())showRecent();else error("Could not delete file.");}).setNegativeButton("Cancel",null).show()),8);add(body,c,10);
        }
    }
    private void goHome(){
        if(receivingWanted){new AlertDialog.Builder(this).setTitle("Stop receiving?").setMessage("The pairing session will close.").setPositiveButton("Stop",(d,w)->stopReceive()).setNegativeButton("Stay",null).show();return;}
        if(activeSend){new AlertDialog.Builder(this).setTitle("Return to Home?").setMessage("The current transfer can continue in the background with its notification. Open Transfers to monitor it.").setPositiveButton("Go Home",(d,w)->showHome()).setNegativeButton("Stay",null).show();return;}showHome();
    }
    @Override protected void onResume(){super.onResume();if("home".equals(screen))showHome();else if("settings".equals(screen))showSettings();}
    private void openReceived(File file,boolean share){Uri u=ReceivedProvider.uri(file.getName());String mime=getContentResolver().getType(u);if(mime==null)mime="application/octet-stream";Intent i;if(share)i=new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM,u);else i=new Intent(Intent.ACTION_VIEW).setDataAndType(u,mime);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);i.setClipData(ClipData.newRawUri(file.getName(),u));try{startActivity(Intent.createChooser(i,share?"Share file":"Open file"));}catch(ActivityNotFoundException e){error("No application can open this type of file.");}}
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
        destroyed=true;cancel.set(true);receivingWanted=false;closeAdvertiser();releaseDiscoveryLock();if(approval!=null)approval.countDown();TransferService.stopCallback=null;TransferService.finish(this);
        TransferEngine.Receiver r=receiver;receiver=null;if(r!=null)try{r.close();}catch(Exception ignored){}
        sending.shutdownNow();receiverWork.shutdownNow();saving.shutdownNow();discoveryWork.shutdownNow();super.onDestroy();
    }
}
