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
import com.ak.neardrop.core.Navigation;
import com.ak.neardrop.core.ClipLink;
import com.ak.neardrop.core.ClipHistory;
import com.ak.neardrop.core.Previews;
import com.ak.neardrop.core.ChunkPlan;
import com.ak.neardrop.core.TransferEngine;
import com.ak.neardrop.core.Discovery;
import com.ak.neardrop.core.TrustedDevices;
import com.ak.neardrop.core.ClipboardShare;
import com.ak.neardrop.core.NetworkDiagnostics;
import com.ak.neardrop.core.UpdateManager;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeWriter;

public class MainActivity extends Activity {
    static volatile long tileTime;
    private final ClipHistory snippets=new ClipHistory();
    private volatile ClipLink link;
    private volatile boolean foreground;
    private Button liveButton;
    private boolean previews(){return prefs().getBoolean("previews",false);}
    private void tileLaunch(){
        if(tileTime==0||SystemClock.elapsedRealtime()-tileTime>5000)return;
        tileTime=0;
        if(!receivingWanted&&!activeSend)chooseNetwork();
    }
    @Override protected void onPause(){foreground=false;stopLink();super.onPause();}
    private void stopLink(){
        ClipLink old=link;
        if(old!=null)old.stop();
        link=null;updateLink();
    }
    private void updateLink(){
        if(liveButton!=null){
            liveButton.setText("Clipboard linked  •  Disconnect");
            liveButton.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            liveButton.setVisibility(link==null?View.GONE:View.VISIBLE);
        }
    }
    private void showLinkControl(){
        liveButton=button("Stop clipboard sync",false,this::stopLink);
        add(body,liveButton,8);updateLink();
    }
    private void confirmLink(String host,java.util.function.Consumer<ClipLink> callback){
        if(link!=null||!foreground){callback.accept(null);return;}
        new AlertDialog.Builder(this).setTitle("Sync with "+host+"?")
            .setMessage("New text, links, formatting and images replace the other clipboard. Keep NearDrop open. Sync stops after 5 idle minutes. Avoid copying secrets while linked.")
            .setPositiveButton("Enable sync",(d,w)->{
                if(!foreground||link!=null){callback.accept(null);return;}
                final ClipLink[] owner=new ClipLink[1];
                owner[0]=new ClipLink(new PhoneClipboard(this,()->{if(link==owner[0])stopLink();}),snippets);
                link=owner[0];updateLink();callback.accept(link);
            }).setOnCancelListener(d->callback.accept(null))
            .setNegativeButton("Cancel",(d,w)->callback.accept(null)).show();
    }
    private ClipLink acceptLink(String host){
        CompletableFuture<ClipLink> response=new CompletableFuture<>();
        ui(()->{
            if(!receivingWanted||!hasWindowFocus()||link!=null){response.complete(null);return;}
            confirmLink(host,l->{if((!receivingWanted||!response.complete(l))&&l!=null)stopLink();});
        });
        try{return response.get(55,TimeUnit.SECONDS);}
        catch(Exception e){response.complete(null);return null;}
    }
    private void startLink(Pairing target){
        confirmLink(target.host,l->{
            if(l==null)return;
            new Thread(()->{
                try{TransferEngine.sync(target,l);}
                catch(Exception e){ui(()->{if(foreground)Toast.makeText(this,"Clipboard sync ended",Toast.LENGTH_SHORT).show();});}
                finally{ui(()->{if(link==l)stopLink();});}
            },"Clipboard link").start();
        });
    }
    private Switch preference(String key,String label,boolean initial){
        Switch option=new Switch(this);option.setText(label);option.setTextColor(TEXT);option.setTextSize(16);
        option.setMinimumHeight(dp(50));option.setChecked(prefs().getBoolean(key,initial));
        option.setOnCheckedChangeListener((v,on)->prefs().edit().putBoolean(key,on).apply());
        return option;
    }
    private void emptyRadar(LinearLayout list){
        LinearLayout placeholder=card();placeholder.setGravity(Gravity.CENTER);
        icon("wifi",accentText(),30,placeholder);
        add(placeholder,centered("Open Receive on another device. It will appear here automatically.",14,MUTED,false),8);
        add(list,placeholder,0);
    }
    private boolean dropReady;
    private void nearbyPanel(){
        dropReady=false;
        LinearLayout list=new LinearLayout(this);list.setOrientation(1);
        add(body,list,8);
        if(screen.equals("home"))emptyRadar(list);
        list.post(new Runnable(){
            String previous="";
            public void run(){
                if(!list.isAttachedToWindow()||destroyed)return;
                if(!foreground||activeSend||receivingWanted||localAddresses().isEmpty()){list.postDelayed(this,3000);return;}
                discoveryWork.submit(()->{
                    WifiManager.MulticastLock lock=multicastLock("NearDrop:Auto");
                    try{
                        List<Discovery.Nearby> found=Discovery.scan(1100);
                        StringBuilder key=new StringBuilder();
                        for(Discovery.Nearby d:found)key.append(d.host).append(d.port).append(d.fingerprint).append(d.name);
                        ui(()->{
                            if(!list.isAttachedToWindow()||previous.equals(key.toString()))return;
                            previous=key.toString();list.removeAllViews();dropReady=!found.isEmpty();
                            if(found.isEmpty()&&screen.equals("home"))emptyRadar(list);
                            if(!found.isEmpty()){
                                if(!screen.equals("home"))add(list,heading("Ready to receive",18),4);
                                LinearLayout ring=new LinearLayout(MainActivity.this);ring.setOrientation(1);
                                add(list,ring,4);rings(ring,found,MainActivity.this::enterVerification);
                            }
                        });
                    }catch(Exception ignored){}finally{if(lock!=null&&lock.isHeld())lock.release();}
                    list.postDelayed(this,1600);
                });
            }
        });
    }
    private static byte[] sample(File f,String name){
        if(!Previews.category(name).equals("Photos"))return Previews.text(f,name);
        try{
            BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(f.getPath(),o);
            int side=Math.max(o.outWidth,o.outHeight);
            if(side<1||side>32768)return null;
            o.inJustDecodeBounds=false;o.inSampleSize=1;
            while(side/o.inSampleSize>256)o.inSampleSize*=2;
            Bitmap b=BitmapFactory.decodeFile(f.getPath(),o);
            if(b==null)return null;
            int[] pixels=new int[4096];
            Bitmap small=Bitmap.createScaledBitmap(b,64,64,true);
            small.getPixels(pixels,0,64,0,0,64,64);small.recycle();if(small!=b)b.recycle();
            return Previews.encode(pixels);
        }catch(Exception ignored){return null;}
    }
    private ImageView thumb(byte[] rgb){
        ImageView v=new ImageView(this);
        v.setImageBitmap(Bitmap.createBitmap(Previews.decode(rgb),64,64,Bitmap.Config.ARGB_8888));
        return v;
    }
    private void localThumbnail(LinearLayout row,File file,String name,View fallback){
        if(!Previews.category(name).equals("Photos"))return;
        saving.submit(()->{
            byte[] rgb=sample(file,name);
            if(rgb!=null)ui(()->{
                if(!row.isAttachedToWindow())return;
                int index=row.indexOfChild(fallback);
                if(index<0)return;
                row.removeView(fallback);row.addView(thumb(rgb),index,new LinearLayout.LayoutParams(dp(42),dp(42)));
            });
        });
    }
    private void browseFiles(){
        String[] kinds={"All files","Photos","Videos","Documents","Apps"};
        String[] types={"*/*","image/*","video/*","*/*","application/vnd.android.package-archive"};
        LinearLayout content=card(),files=new LinearLayout(this);files.setOrientation(1);
        add(content,heading("Choose files",21),0);
        ScrollView scroll=new ScrollView(this);scroll.addView(files);
        Set<Uri> selected=new LinkedHashSet<>();
        Map<Uri,Long> sizes=new HashMap<>();
        Button pick=button("Browse device",true,()->{});
        Button send=button("Select files",false,()->{});send.setEnabled(false);
        Spinner filter=new Spinner(this);filter.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,kinds));
        add(content,filter,0);add(content,pick,8);
        add(content,text("Received on this phone",15,MUTED,true),14);
        content.addView(scroll,new LinearLayout.LayoutParams(-1,dp(240)));add(content,send,8);
        Dialog dialog=new Dialog(this);
        ScrollView whole=new ScrollView(this);whole.addView(content);dialog.setContentView(whole);dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        filter.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> p){}
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){
                files.removeAllViews();
                for(File file:receivedFiles()){
                    if(pos!=0&&!Previews.category(file.getName()).equals(kinds[pos]))continue;
                    Uri uri=ReceivedProvider.uri(MainActivity.this,relativeReceived(file));sizes.put(uri,file.length());
                    LinearLayout row=horizontal();CheckBox box=new CheckBox(MainActivity.this);
                    box.setChecked(selected.contains(uri));row.addView(box);
                    NearGraphic glyph=icon("file",accentText(),32,row);localThumbnail(row,file,file.getName(),glyph);
                    row.addView(text(file.getName()+"  ·  "+bytes(file.length()),14,TEXT,false),new LinearLayout.LayoutParams(0,-2,1));
                    row.setMinimumHeight(dp(55));row.setOnClickListener(view->box.toggle());
                    box.setOnCheckedChangeListener((view,on)->{
                        if(on)selected.add(uri);else selected.remove(uri);
                        long total=0;for(Uri item:selected)total+=sizes.get(item);
                        send.setEnabled(!selected.isEmpty()&&selected.size()<=100);send.setText(selected.size()+" selected  •  "+bytes(total));
                        pick.setEnabled(selected.isEmpty());
                    });add(files,row,4);
                }
                if(files.getChildCount()==0)add(files,centered("No matching files here. Browse your device above.",15,MUTED,false),26);
            }
        });
        send.setOnClickListener(v->{dialog.dismiss();stageAndSend(new ArrayList<>(selected),false);});
        pick.setOnClickListener(v->{
            int pos=Math.max(0,filter.getSelectedItemPosition());dialog.dismiss();
            Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(types[pos]).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
            if(pos==3)intent.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"text/*","application/pdf","application/msword","application/vnd.openxmlformats-officedocument.wordprocessingml.document","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"});
            startActivityForResult(intent,PICK);
        });
        dialog.show();dialog.getWindow().setLayout(Math.min(dp(480),getResources().getDisplayMetrics().widthPixels-dp(22)),-2);
        Motion.enter(content);
    }

    private int BG=0xfff4f6fa, PANEL=0xffffffff, STROKE=0xffdce1ea, MINT=0xffc73d12, TEXT=0xff192131, MUTED=0xff586477, RED=0xffa72d35, TINT=0xffffe8dc, GREEN=0xff366b49;
    private static final int PICK=21,SAVE=22,CAMERA_PERMISSION=23,NOTIFICATION_PERMISSION=24,FOLDER_PICK=25,PREFERRED_FOLDER=26,VERIFY_APK=27,MAX_BATCH=100;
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
    private TextView progressLabel, statusText;
    private ProgressBar progressBar;
    private Button cancelButton, retryButton;
    private final ArrayDeque<Staged> pending=new ArrayDeque<>();
    private final ArrayList<Staged> batch=new ArrayList<>();
    private final ArrayList<Staged> sentThisSession=new ArrayList<>();
    private volatile boolean stagingNow,discardAfterCancel,paused,securePeer;
    private final Map<String,Integer> skippedReceivers=new HashMap<>();
    private volatile String transferStatus="Ready";
    private volatile long speed;
    private TextView activeHeadline,activePercent,activeRate;
    private NearGraphic activeTrack;
    private TextView totalLabel,timeLabel,secureLabel;
    private LinearLayout fileRows;
    private final Map<Staged,TextView> rowMeta=new IdentityHashMap<>();
    private final Map<Staged,NearGraphic> rowIndicators=new IdentityHashMap<>();
    

    private final ArrayList<File> recent=new ArrayList<>();
    private Pairing peer;
    private String draftText;
    private final ArrayList<Pairing> extraPeers=new ArrayList<>();
    private boolean addingPeer;
    private final HashSet<String> satisfiedPeers=new HashSet<>();
    private TrustedDevices trustedStore;
    private UpdateManager.Release updateRelease;
    private File privateIdentityDir(){return new File(getFilesDir(),"network-identity");}
    private File trustedStoreDir(){return new File(getFilesDir(),"trusted-devices");}
    private void clearRecipients(){stopLink();peer=null;extraPeers.clear();satisfiedPeers.clear();addingPeer=false;}
    private File export;
    private String screen="home";
    private volatile long started;
    private volatile boolean plannerReady;
    private String speedName="";
    private long speedBase,speedStart,lastUpdate,speedPrevious;
    private static class Staged { final File file; final String name; final long length; volatile long done; volatile boolean completed; Staged(File f,String n){file=f;name=n;length=f.length();} }

    @Override public void onCreate(Bundle state){
        dark=prefs().getBoolean("dark",(getResources().getConfiguration().uiMode&48)==32);
        experimental=prefs().getBoolean("parallel",true);
        File[] cached=getCacheDir().listFiles();
        if(cached!=null)for(File file:cached)if(file.getName().startsWith("clip-")&&file.lastModified()<System.currentTimeMillis()-3600000)file.delete();
        if(dark){setTheme(getResources().getIdentifier("AppDark","style",getPackageName()));BG=0xff12151b;PANEL=0xff1e222b;STROKE=0xff393f4b;MINT=0xffff9876;TEXT=0xfff4f6fa;MUTED=0xffb3bdcc;RED=0xffffa2a2;TINT=0xff492e27;GREEN=0xff8bc9a0;}
        super.onCreate(state);snippets.enable(prefs().getBoolean("clips",false));getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        if(Build.VERSION.SDK_INT>=29)getWindow().setNavigationBarContrastEnforced(false);
        restoreState();try{trustedStore=new TrustedDevices(trustedStoreDir());}catch(Exception ignored){trustedStore=null;}
        TransferService.stopCallback=()->{if(activeSend){paused=true;cancel.set(true);status("Pausing at verified checkpoint…");}if(receivingWanted)stopReceive();};
        try{ChunkPlan.useNative();plannerReady=true;}
        catch(Exception|LinkageError nativeFailure){try(InputStream in=getAssets().open("neardrop-core.wasm")){ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];for(int n;(n=in.read(b))>=0;)if(n>0)out.write(b,0,n);ChunkPlan.install(out.toByteArray());plannerReady=ChunkPlan.size(1)>0;}catch(Exception|LinkageError wasmFailure){plannerReady=false;}}
        showHome();checkOnLaunch();if(!plannerReady)error("The bundled Blood transfer planner could not start on this device.");else handleShare(getIntent());
    }
    private int primaryText(){return dark?0xff271609:Color.WHITE;}
    private int solid(){return dark?0xffff9876:0xffbc3913;}
    private int accentText(){return dark?0xffff9a7e:0xffb93516;}
    private int subtle(){return dark?0xff2b303c:0xffebeef5;}
    private SharedPreferences prefs(){return getSharedPreferences("neardrop",MODE_PRIVATE);}
    private void beginSession(String detail){try{TransferService.begin(this,detail);if(Build.VERSION.SDK_INT>=33&&!prefs().getBoolean("notificationPrompted",false)&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){prefs().edit().putBoolean("notificationPrompted",true).apply();requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIFICATION_PERMISSION);}}catch(Exception e){status("Background transfer service unavailable; keep NearDrop open.");}}
    private void stopServiceIfIdle(){if(!activeSend&&!receivingWanted)TransferService.finish(this);}
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);tileLaunch();setIntent(i);handleShare(i);if(!Intent.ACTION_SEND.equals(i.getAction())&&!Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())){if(activeSend)showActive();else if(receivingWanted&&receiver!=null)showReceive(receiver.pairing());}}
    private void handleShare(Intent i){
        if(i==null||(!Intent.ACTION_SEND.equals(i.getAction())&&!Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())))return;
        LinkedHashSet<Uri> uris=new LinkedHashSet<>();
        try{ClipData c=i.getClipData();if(c!=null)for(int j=0;j<c.getItemCount()&&uris.size()<MAX_BATCH;j++)uris.add(c.getItemAt(j).getUri());if(Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())){ArrayList<Uri> items=i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);if(items!=null)for(Uri u:items)if(uris.size()<MAX_BATCH)uris.add(u);}else uris.add(i.getParcelableExtra(Intent.EXTRA_STREAM));}catch(Exception e){error("Shared attachment unavailable");}
        setIntent(new Intent(this,MainActivity.class));
        if(draftText!=null){error("Finish or discard your message before starting another share.");return;}
        ArrayList<Uri> accepted=new ArrayList<>();for(Uri u:uris)if(u!=null&&"content".equals(u.getScheme()))accepted.add(u);
        if(accepted.isEmpty()){
            CharSequence shared=i.getCharSequenceExtra(Intent.EXTRA_TEXT);
            if(shared!=null){if(!activeSend&&!receivingWanted&&pending.isEmpty()){clearRecipients();clipboardDialog(shared.toString());}else error("Finish or discard the active transfer before sharing text.");return;}
            error("Share files or text with NearDrop using the Android share menu.");return;
        }
        if(activeSend||receivingWanted){error("Finish or pause the active session before sharing more files.");return;}
        Runnable stage=()->{clearRecipients();stageAndSend(accepted,false);};
        if(!pending.isEmpty())new AlertDialog.Builder(this).setTitle("Replace saved transfer?").setMessage("Your paused transfer is stored locally. Discard it to prepare the new shared files.").setPositiveButton("Replace",(d,w)->{discardPending();stage.run();}).setNegativeButton("Keep",null).show();else stage.run();
    }
    private int dp(float x){ return (int)(x*getResources().getDisplayMetrics().density+.5f); }
    private GradientDrawable bg(int color,int radius,int stroke){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(stroke!=0)d.setStroke(dp(1),stroke);return d;
    }
    private TextView text(String s,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(size);
        t.setLineSpacing(dp(3),1);
        if(bold)t.setTypeface(Typeface.create(Typeface.DEFAULT,size>=20?650:550,false));
        if(size>=18)t.setLetterSpacing(-.018f);
        return t;
    }
    private TextView heading(String label,int size){TextView t=text(label,size,TEXT,true);t.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));t.setLetterSpacing(-.025f);t.setIncludeFontPadding(false);t.setLineSpacing(0,1);return t;}
    private void divider(LinearLayout in){View d=new View(this);d.setBackgroundColor(STROKE);in.addView(d,new LinearLayout.LayoutParams(-1,dp(1)));}
    private void add(LinearLayout parent,View v,int top){ LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(top);parent.addView(v,p); }
    private LinearLayout card(){
        LinearLayout c=new LinearLayout(this);c.setOrientation(1);c.setPadding(dp(16),dp(15),dp(16),dp(15));c.setBackground(bg(PANEL,22,0));return c;
    }
    private android.graphics.drawable.Drawable ripple(int fill,int stroke,int radius){
        return new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22c73d12),bg(fill,radius,stroke),bg(0xffffffff,radius,0));
    }
    private Button button(String title,boolean primary,Runnable run){
        Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setTextColor(primary?primaryText():TEXT);b.setTextSize(16);b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));b.setMinimumHeight(dp(52));b.setPadding(dp(10),dp(10),dp(10),dp(10));
        b.setLetterSpacing(0);b.setMinWidth(0);b.setMinimumWidth(0);b.setBackground(ripple(primary?solid():subtle(),0,15));Motion.press(b);b.setOnClickListener(v->run.run());return b;
    }
    private LinearLayout horizontal(){LinearLayout l=new LinearLayout(this);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private NearGraphic icon(String kind,int color,int size,LinearLayout into){NearGraphic i=new NearGraphic(this,kind,color);into.addView(i,new LinearLayout.LayoutParams(dp(size),dp(size)));return i;}
    private View iconButton(String glyph,Runnable click,String label){NearGraphic i=new NearGraphic(this,glyph,TEXT);i.setPadding(dp(9),dp(9),dp(9),dp(9));i.setBackground(ripple(BG,glyph.equals("settings")?STROKE:0,12));i.setOnClickListener(v->click.run());i.setContentDescription(label);i.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);return i;}
    private LinearLayout actionRow(String title,String glyph,boolean primary,Runnable run){
        LinearLayout row=horizontal();row.setGravity(Gravity.CENTER);Motion.press(row);row.setMinimumHeight(dp(54));row.setBackground(ripple(primary?solid():subtle(),0,15));row.setPadding(dp(12),dp(13),dp(12),dp(13));
        icon(glyph,primary?primaryText():TEXT,27,row);TextView t=text(title,17,primary?primaryText():TEXT,true);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);p.leftMargin=dp(10);row.addView(t,p);row.setContentDescription(title);row.setFocusable(true);row.setOnClickListener(v->run.run());return row;
    }
    private TextView centered(String value,int size,int color,boolean bold){TextView t=text(value,size,color,bold);t.setGravity(Gravity.CENTER);return t;}
    private void layout(String page,String heading,String tagline){
        dropReady=false;endInvite();if(link!=null)stopLink();
        if(page.equals("clips"))getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        String previous=screen;screen=page;progressLabel=null;progressBar=null;statusText=null;cancelButton=null;retryButton=null;
        activeHeadline=null;activePercent=null;activeRate=null;activeTrack=null;totalLabel=null;timeLabel=null;secureLabel=null;fileRows=null;rowMeta.clear();rowIndicators.clear();
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            if(Build.VERSION.SDK_INT>=35){android.graphics.Insets s=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());root.setPadding(s.left,s.top,s.right,s.bottom);}
            return insets;
        });
        LinearLayout top=horizontal();top.setPadding(dp(20),dp(12),dp(20),dp(8));top.setMinimumHeight(dp(64));
        boolean nav=page.equals("home")||page.equals("files")||page.equals("settings");
        if(page.equals("home")){
            icon("logo",MINT,36,top);TextView brand=text("NearDrop",23,TEXT,true);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.leftMargin=dp(6);top.addView(brand,p);

        }else{
            if(!nav)top.addView(iconButton("back",this::goHome,"Back"),new LinearLayout.LayoutParams(dp(48),dp(48)));
            TextView label=text(Navigation.label(heading),nav?27:21,TEXT,true);label.setAccessibilityHeading(true);label.setMaxLines(2);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.leftMargin=dp(nav?0:8);top.addView(label,p);
        }
        root.addView(top,new LinearLayout.LayoutParams(-1,-2));
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setClipToPadding(false);
        LinearLayout wrap=new LinearLayout(this);wrap.setOrientation(1);wrap.setPadding(dp(20),dp(10),dp(20),dp(28));scroll.addView(wrap,new ScrollView.LayoutParams(-1,-2));root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        if(tagline!=null&&!tagline.isEmpty())add(wrap,text(tagline,15,MUTED,false),0);
        body=new LinearLayout(this);body.setOrientation(1);add(wrap,body,tagline==null||tagline.isEmpty()?0:16);
        if(nav){
            View divider=new View(this);divider.setBackgroundColor(STROKE);root.addView(divider,new LinearLayout.LayoutParams(-1,dp(1)));
            LinearLayout bottom=horizontal();bottom.setBackgroundColor(PANEL);bottom.setPadding(dp(10),dp(6),dp(10),dp(10));
            String[] labels={Navigation.label("Home"),Navigation.label("Transfers"),Navigation.label("Settings")},icons={"home","transfers","settings"},keys={"home","files","settings"};
            for(int n=0;n<3;n++){final int index=n;boolean chosen=page.equals(keys[n]);LinearLayout tab=new LinearLayout(this);tab.setOrientation(1);tab.setGravity(Gravity.CENTER);tab.setPadding(dp(2),dp(4),dp(2),dp(4));tab.setMinimumHeight(dp(56));
                LinearLayout capsule=horizontal();capsule.setGravity(Gravity.CENTER);if(chosen){
                    capsule.setBackground(bg(TINT,18,0));
                    if(!previous.equals(page)&&android.animation.ValueAnimator.areAnimatorsEnabled()){
                        capsule.setScaleX(.82f);capsule.setScaleY(.82f);
                        capsule.animate().scaleX(1).scaleY(1).setDuration(200).start();
                    }
                }
                icon(icons[n],chosen?accentText():MUTED,23,capsule);
                tab.addView(capsule,new LinearLayout.LayoutParams(dp(61),dp(33)));TextView t=centered(labels[n],12,chosen?accentText():TEXT,chosen);tab.addView(t);tab.setSelected(chosen);
                Motion.press(tab);
                tab.setContentDescription(labels[n]+(chosen?", selected":""));tab.setFocusable(true);tab.setOnClickListener(v->{if(chosen)return;if(index==0)showHome();else if(index==1)showRecent();else showSettings();});bottom.addView(tab,new LinearLayout.LayoutParams(0,-2,1));
            }root.addView(bottom,new LinearLayout.LayoutParams(-1,-2));
        }
        setContentView(root);if(Build.VERSION.SDK_INT>=35)root.requestApplyInsets();if(!previous.equals(page)||page.equals("send"))Motion.enter(scroll);
    }
    private LinearLayout networkBanner(){
        boolean online=!localAddresses().isEmpty();LinearLayout banner=horizontal();banner.setPadding(dp(14),dp(11),dp(14),dp(11));banner.setBackground(ripple(PANEL,0,16));
        banner.setMinimumHeight(dp(48));banner.setFocusable(true);Motion.press(banner);
        icon("wifi",online?GREEN:accentText(),24,banner);
        TextView t=text(online?"Local network connected":"Connect to Wi-Fi",14,TEXT,true);LinearLayout.LayoutParams tParams=new LinearLayout.LayoutParams(0,-2,1);tParams.leftMargin=dp(10);banner.addView(t,tParams);banner.addView(text("Set up",14,accentText(),true));
        banner.setOnClickListener(v->networkHelp());banner.setContentDescription(online?"Local network connected. Network settings":"Connect to network");return banner;
    }
    private LinearLayout option(String label,String glyph,Runnable run){
        LinearLayout row=horizontal();
        row.setMinimumHeight(dp(56));
        row.setPadding(dp(12),dp(10),dp(12),dp(10));
        row.setBackground(ripple(PANEL,0,16));
        icon(glyph,accentText(),24,row);
        TextView title=text(label,16,TEXT,true);
        title.setPadding(dp(12),0,dp(4),0);
        row.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        NearGraphic arrow=icon("back",MUTED,18,row);
        arrow.setRotation(180);
        row.setContentDescription(label);
        row.setFocusable(true);
        Motion.press(row);
        row.setOnClickListener(v->run.run());
        return row;
    }

    private LinearLayout homeAction(String title,String glyph,boolean primary,Runnable run){
        LinearLayout tile=new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setPadding(dp(19),dp(18),dp(16),dp(18));
        int ink=primary?primaryText():TEXT;
        tile.setBackground(ripple(primary?solid():PANEL,0,24));
        NearGraphic symbol=icon(glyph,primary?ink:accentText(),42,tile);
        symbol.setPadding(dp(9),dp(9),dp(9),dp(9));
        symbol.setBackground(bg(primary?(dark?0x16000000:0x30ffffff):TINT,21,0));
        add(tile,text(Navigation.label(title),22,ink,true),15);
        tile.setContentDescription(Navigation.label(title+" files"));
        tile.setFocusable(true);
        tile.setEnabled(plannerReady);
        tile.setAlpha(plannerReady?1f:.45f);
        Motion.press(tile);
        tile.setOnClickListener(v->run.run());
        return tile;
    }

    private void checkOnLaunch(){
        long now=System.currentTimeMillis();
        if(!prefs().getBoolean("updates",false)||now-prefs().getLong("checked",0)<86400000L)return;
        prefs().edit().putLong("checked",now).apply();
        new Thread(()->{
            try{
                UpdateManager.Release release=UpdateManager.checkStable("0.6.0","universal.apk");
                if(release.isNewer)ui(()->{
                    if(foreground&&!destroyed)Toast.makeText(this,"NearDrop "+release.version+" available in Settings",Toast.LENGTH_LONG).show();
                });
            }catch(IOException ignored){}
        },"Check releases").start();
    }
    private void showClips(){
        layout("clips","Clipboard history","Only synced text from this session. Pins keep items until you clear history or close the app.");
        List<ClipHistory.Entry> entries=snippets.list();
        entries.sort((x,y)->Boolean.compare(y.pinned(),x.pinned()));
        if(entries.isEmpty())add(body,centered("No synced text yet",16,MUTED,false),20);
        for(ClipHistory.Entry entry:entries){
            LinearLayout c=card();
            TextView item=text(snippets.read(entry),16,TEXT,false);item.setMaxLines(4);item.setEllipsize(android.text.TextUtils.TruncateAt.END);
            add(c,item,0);LinearLayout actions=horizontal();
            MobileUi.pair(actions,button(entry.pinned()?"Unpin":"Pin",false,()->{snippets.pin(entry);showClips();}),
                button("Copy",false,()->{
                    getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("NearDrop",snippets.read(entry)));
                    Toast.makeText(this,"Copied",Toast.LENGTH_SHORT).show();
                }));
            add(c,actions,12);add(body,c,10);
        }
        if(!entries.isEmpty())add(body,button("Clear history",false,()->{snippets.clear();showClips();}),18);
    }
    private void showHome(){
        draftText=null;
        layout("home","","");
        add(body,networkBanner(),0);
        LinearLayout actions=horizontal();
        MobileUi.pair(actions,homeAction("Send","send",true,()->{
            if(activeSend||!pending.isEmpty()||!batch.isEmpty()&&paused)showActive();
            else showSend();
        }),homeAction("Receive","receive",false,this::chooseNetwork));
        add(body,actions,18);
        LinearLayout tools=card();
        tools.setPadding(dp(4),dp(2),dp(4),dp(2));
        add(tools,option("Share text or link","copy",()->clipboardDialog(null)),0);
        divider(tools);
        add(tools,option("Linked clipboard","copy",this::clipboardMenu),0);
        if(prefs().getBoolean("clips",false)){divider(tools);add(tools,option("Clipboard history","file",this::showClips),0);}
        add(body,tools,12);
        if(activeSend||!pending.isEmpty())
            add(body,option(activeSend?"View active transfer":"Resume transfer","transfers",this::showActive),12);
        LinearLayout header=horizontal();
        header.addView(text(Navigation.label("Nearby devices"),19,TEXT,true),new LinearLayout.LayoutParams(0,-2,1));
        TextView find=centered(Navigation.label("Find devices"),14,accentText(),true);
        find.setMinHeight(dp(48));
        find.setFocusable(true);
        find.setBackground(ripple(BG,0,12));
        find.setOnClickListener(v->{
            if(activeSend||receivingWanted){error("Finish the active session before finding another receiver.");return;}
            findNearby();
        });
        header.addView(find,new LinearLayout.LayoutParams(-2,-2));
        add(body,header,20);
        nearbyPanel();
    }
    private void showSettings(){
        layout("settings","Settings","");
        add(body,networkBanner(),0);
        LinearLayout preferences=card();
        Switch appearance=new Switch(this);
        appearance.setText("Dark mode");
        appearance.setTextSize(16);
        appearance.setTextColor(TEXT);
        appearance.setMinimumHeight(dp(48));
        appearance.setChecked(dark);
        appearance.setOnCheckedChangeListener((v,on)->{
            if(on==dark)return;
            if(activeSend||receivingWanted){appearance.setChecked(dark);error("Finish the active session before changing appearance.");return;}
            prefs().edit().putBoolean("dark",on).apply();
            recreate();
        });
        add(preferences,appearance,0);
        divider(preferences);
        Switch fast=new Switch(this);
        fast.setText("Parallel transfers");
        fast.setTextSize(16);
        fast.setTextColor(TEXT);
        fast.setMinimumHeight(dp(48));
        fast.setChecked(experimental);
        fast.setEnabled(!activeSend);
        fast.setOnCheckedChangeListener((v,on)->{experimental=on;prefs().edit().putBoolean("parallel",on).apply();});
        add(preferences,fast,2);
        add(preferences,text("Send up to three large files at once when supported.",14,MUTED,false),0);
        add(preferences,preference("visible","Visible to nearby devices",true),10);
        add(preferences,text("Off keeps sender QR pairing available. Nearby lists and code lookup require visibility.",13,MUTED,false),0);
        add(preferences,preference("previews","Send file previews",false),8);
        add(preferences,text("Includes thumbnails and text excerpts before acceptance.",13,MUTED,false),0);
        Switch clips=preference("clips","Keep synced text",false);
        clips.setOnCheckedChangeListener((v,on)->{
            snippets.enable(on);prefs().edit().putBoolean("clips",on).apply();
        });
        add(preferences,clips,8);
        add(preferences,text("Keep up to 12 items encrypted in memory. View on Home. Turning this off clears pins too.",13,MUTED,false),0);
        add(preferences,button("Match system theme",false,()->{if(!activeSend&&!receivingWanted){prefs().edit().remove("dark").apply();recreate();}}),8);
        add(body,preferences,16);

        add(body,text("Files and devices",18,TEXT,true),24);
        LinearLayout files=card();
        files.setPadding(dp(4),dp(3),dp(4),dp(3));
        add(files,option("Received files","file",this::showRecent),0);
        divider(files);
        add(files,option(prefs().contains("exportFolder")?"Change save folder":"Choose save folder","receive",this::choosePreferredFolder),0);
        divider(files);
        add(files,option("Trusted devices","shield",this::showTrustedDevices),0);
        add(body,files,10);
        add(body,text("Help and updates",18,TEXT,true),24);
        LinearLayout tools=card();
        tools.setPadding(dp(4),dp(3),dp(4),dp(3));
        add(tools,option("Network and storage check","wifi",this::checkNetwork),0);
        divider(tools);
        add(tools,option("Check for updates","transfers",this::checkUpdates),0);
        add(body,tools,10);
        add(body,preference("updates","Check stable releases at startup",false),12);
        add(body,text("Contacts GitHub at most once per day. Downloads require your approval.",13,MUTED,false),0);
        add(body,centered("NearDrop 0.6.0  •  Update checks use GitHub",13,MUTED,false),18);
    }
    private void networkHelp(){
        LinearLayout content=new LinearLayout(this);content.setOrientation(1);content.setPadding(dp(20),dp(10),dp(20),dp(10));add(content,text("No router? Set up a phone hotspot",18,TEXT,true),0);
        add(content,text("1. Turn on hotspot on one phone using system settings. If the phone allows it, mobile data can stay off.\n2. Join that network from the other phone or PC.\n3. Open Send and scan its QR from Receive on the other device.",15,MUTED,false),8);
        add(content,text(localAddresses().isEmpty()?"Not connected to a local IPv4 network yet.":"Local network detected. Return here after connecting.",14,TEXT,true),10);
        new AlertDialog.Builder(this).setTitle("Connect without internet").setView(content).setPositiveButton("Wi-Fi settings",(d,w)->startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS))).setNeutralButton("Hotspot settings",(d,w)->{try{startActivity(new Intent("android.settings.TETHER_SETTINGS"));}catch(Exception e){startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));}}).setNegativeButton("Done",null).show();
    }
    private void showSend(){
        if(activeSend){showActive();return;}
        layout("send",draftText==null?"Send files":"Share text","");
        if(peer==null||addingPeer){
            LinearLayout panel=card();
            add(body,panel,0);
            startInvite(panel);
            if(!addingPeer&&pending.isEmpty()&&draftText==null)add(body,button("Select files",true,this::openPicker),12);
            nearbyPanel();
            add(body,option("Find nearby receivers","wifi",this::findNearby),12);
            if(addingPeer)add(body,button("Cancel",false,()->{addingPeer=false;showSend();}),12);
            else add(body,centered("Use the same Wi-Fi or hotspot on both devices.",14,MUTED,false),20);
            return;
        }
        LinearLayout c=card();
        add(c,text(extraPeers.isEmpty()?"Receiver selected":(1+extraPeers.size())+" receivers selected",18,TEXT,true),0);
        add(c,text(peer.host,14,MUTED,false),4);
        add(c,option("Change receiver","transfers",()->{clearRecipients();showSend();}),4);
            for(Pairing p:extraPeers){LinearLayout row=horizontal();row.addView(text(p.host+" • "+p.fingerprint.substring(0,8).toUpperCase(Locale.ROOT),13,TEXT,false),new LinearLayout.LayoutParams(0,-2,1));Button remove=button("Remove",false,()->{extraPeers.remove(p);satisfiedPeers.remove(p.fingerprint);showSend();});row.addView(remove);add(c,row,5);}
        if(extraPeers.size()<7)add(c,option("Add another receiver","device",()->{addingPeer=true;showSend();}),0);
        add(body,c,0);
        add(body,option("Linked clipboard","copy",this::clipboardMenu),10);showLinkControl();
        if(!pending.isEmpty()){
            add(body,button("Review pending transfer",true,this::showActive),14);
            return;
        }
        if(draftText!=null){
            add(body,heading("Your message",20),20);
            TextView snippet=text(draftText,16,TEXT,false);
            snippet.setMaxLines(4);
            snippet.setEllipsize(android.text.TextUtils.TruncateAt.END);
            add(body,snippet,10);
            add(body,button("Review and send",true,()->clipboardDialog(draftText)),16);
            add(body,button("Discard draft",false,()->{draftText=null;showSend();}),8);
            return;
        }
        add(body,heading("What would you like to send?",21),24);
        add(body,button("Choose files",true,this::pickFiles),16);
        add(body,option("Choose a folder","file",this::pickFolder),10);
        add(body,option("Share text or link","copy",()->clipboardDialog(null)),8);
        add(body,text("Each receiver reviews your selection before the transfer starts.",14,MUTED,false),16);
    }
    private void addProgress(){
        LinearLayout p=card();statusText=text("Ready",15,MUTED,false);add(p,statusText,0);
        progressBar=bar();add(p,progressBar,10);progressLabel=text("",13,TEXT,false);add(p,progressLabel,8);add(body,p,12);
    }
    private ProgressBar bar(){ProgressBar p=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);p.setMax(1000);p.setProgressTintList(android.content.res.ColorStateList.valueOf(MINT));p.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(STROKE));p.setMinimumHeight(dp(6));return p;}
    private void showActive(){
        layout("active","Transfer","");
        if(!activeSend&&!pending.isEmpty()&&transferStatus.equals("Ready to send")){
            long queuedBytes=0;for(Staged item:pending)queuedBytes+=item.length;
            add(body,centered(bytes(queuedBytes)+" total",15,MUTED,true),2);
            add(body,heading(pending.size()==1?"1 file selected":pending.size()+" files selected",24),4);
            add(body,text("Hold any file to choose a receiver for the whole selection.",15,MUTED,false),8);
            fileRows=new LinearLayout(this);fileRows.setOrientation(1);add(body,fileRows,14);buildRows();
            if(peer==null){
                LinearLayout invitationPanel=card();add(body,invitationPanel,14);
                startInvite(invitationPanel);
            }else{
                TextView destination=text("Send to "+peer.host+(extraPeers.isEmpty()?"":" and "+extraPeers.size()+" more"),16,TEXT,true);
                add(body,destination,14);
                add(body,button("Send now",true,()->{
                    if(fileRows.getChildCount()>1){
                        View first=fileRows.getChildAt(1);
                        if(first instanceof LinearLayout)Motion.fly(((LinearLayout)first).getChildAt(0),destination);
                    }
                    retry();
                }),10);
            }
            nearbyPanel();
            add(body,option("Choose nearby receiver","device",this::findNearby),12);
            add(body,button("Discard selection",false,this::cancelActive),10);
            return;
        }
        activeHeadline=heading("Sending files",26);add(body,activeHeadline,4);
        LinearLayout connection=horizontal();connection.setPadding(dp(2),dp(9),dp(2),dp(6));icon("device",TEXT,40,connection);
        LinearLayout meta=new LinearLayout(this);meta.setOrientation(1);LinearLayout.LayoutParams m=new LinearLayout.LayoutParams(0,-2,1);m.leftMargin=dp(14);connection.addView(meta,m);meta.addView(text(peer==null?"Receiver":extraPeers.isEmpty()?"Device "+peer.host:(1+extraPeers.size())+" selected receivers",17,TEXT,true));secureLabel=text("Pairing ready",14,MUTED,false);meta.addView(secureLabel);add(body,connection,12);
        activePercent=heading("0%",58);activePercent.setSingleLine();activePercent.setAutoSizeTextTypeUniformWithConfiguration(36,58,2,android.util.TypedValue.COMPLEX_UNIT_SP);body.addView(activePercent,new LinearLayout.LayoutParams(-1,dp(82)));
        activeTrack=new NearGraphic(this,"track",MINT);body.addView(activeTrack,new LinearLayout.LayoutParams(-1,dp(9)));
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
        if(!activeSend&&!pending.isEmpty())add(body,option("Hold a file to choose a device","device",this::findNearby),10);
        if(!activeSend&&!pending.isEmpty()&&peer!=null)add(body,button("Pair with receiver again",false,()->{clearRecipients();showSend();}),9);
        refreshActive();
        if(!activeSend&&pending.isEmpty()&&!batch.isEmpty()&&batch.stream().allMatch(x->x.completed)){
            activeHeadline.setText("✓  Transfer complete");Motion.success(activeHeadline);
        }
    }
    private void buildRows(){
        if(fileRows==null)return;fileRows.removeAllViews();rowMeta.clear();rowIndicators.clear();
        ArrayList<Staged> snapshot; synchronized(this){snapshot=new ArrayList<>(batch);}
        divider(fileRows);
        for(Staged entry:snapshot){
            LinearLayout row=horizontal();row.setPadding(dp(3),dp(13),dp(3),dp(13));
            if(!activeSend&&!pending.isEmpty())row.setOnLongClickListener(v->{
                if(!dropReady){findNearby();return true;}
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                return v.startDragAndDrop(ClipData.newPlainText("NearDrop","Selected files"),new View.DragShadowBuilder(v),pending,0);
            });
            String ext=entry.name.toLowerCase(Locale.ROOT);String glyph=ext.matches(".*\\.(png|jpg|jpeg|webp|gif)$")?"image":ext.matches(".*\\.(mp4|mov|avi|mkv)$")?"video":"file";
            localThumbnail(row,entry.file,entry.name,icon(glyph,TEXT,34,row));
            LinearLayout middle=new LinearLayout(this);middle.setOrientation(1);LinearLayout.LayoutParams ml=new LinearLayout.LayoutParams(0,-2,1);ml.leftMargin=dp(15);row.addView(middle,ml);TextView filename=text(entry.name,15,TEXT,true);filename.setMaxLines(2);middle.addView(filename);
            TextView meta=text(bytes(entry.length),13,MUTED,false);middle.addView(meta);rowMeta.put(entry,meta);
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
        if(activeSend||receivingWanted){error("Finish the current session first.");return;}
        try{
            Pairing p=Pairing.parse(code.trim());
            if(addingPeer&&peer!=null){if(extraPeers.size()>=7)throw new IllegalArgumentException("Too many receivers");
                for(Pairing existing:allPeers())if(existing.fingerprint.equals(p.fingerprint)){error("This receiver is already selected.");return;}
                extraPeers.add(p);addingPeer=false;satisfiedPeers.clear();showSend();return;}
            if(peer!=null&&!peer.encode().equals(p.encode())&&!pending.isEmpty()){
                new AlertDialog.Builder(this).setTitle("Change receiver?").setMessage("The selected receiver must approve the exact saved files again. Make sure you recognize the device. Your outgoing files are kept.").setPositiveButton("Change",(d,w)->{clearRecipients();peer=p;if(!pending.isEmpty())showActive();else showSend();}).setNegativeButton("Cancel",null).show();return;
            }
            clearRecipients();peer=p;if(!pending.isEmpty())showActive();else showSend();
        }catch(Exception e){error("This does not look like a valid NearDrop pairing code.");}
    }
    private List<Pairing> allPeers(){ArrayList<Pairing> list=new ArrayList<>();if(peer!=null)list.add(peer);list.addAll(extraPeers);return list;}
    private boolean isTrusted(Discovery.Nearby device){try{return trustedStore!=null&&trustedStore.matches(device);}catch(Exception e){return false;}}
    private String deviceName(){String n=android.os.Build.MANUFACTURER+" "+android.os.Build.MODEL;int capacity=getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        return n.substring(0,Math.min(25,n.length()))+(capacity>=0&&capacity<=100?" "+capacity+"%":"");}
    private synchronized void closeAdvertiser(){Discovery.Advertiser a=advertiser;advertiser=null;if(a!=null)try{a.close();}catch(Exception ignored){}WifiManager.MulticastLock l=receiverDiscoveryLock;receiverDiscoveryLock=null;if(l!=null&&l.isHeld())try{l.release();}catch(Exception ignored){}}
    private WifiManager.MulticastLock multicastLock(String label){try{WifiManager wifi=(WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);if(wifi!=null){WifiManager.MulticastLock l=wifi.createMulticastLock(label);l.setReferenceCounted(false);l.acquire();return l;}}catch(Exception ignored){}return null;}
    private void releaseDiscoveryLock(){WifiManager.MulticastLock l=discoveryLock;discoveryLock=null;if(l!=null&&l.isHeld())try{l.release();}catch(Exception ignored){}}
    private void findNearby(){

        if(localAddresses().isEmpty()){networkHelp();return;}
        final AlertDialog looking=new AlertDialog.Builder(this).setTitle("Finding local devices…").setMessage("Searching the current Wi-Fi or hotspot. They can also scan your sender QR.").setNegativeButton("Cancel",null).show();
        final AtomicBoolean dismissed=new AtomicBoolean(false);looking.setOnCancelListener(d->dismissed.set(true));looking.setOnDismissListener(d->dismissed.set(true));
        discoveryWork.submit(()->{List<Discovery.Nearby> found;try{discoveryLock=multicastLock("NearDrop:Discovery");found=Discovery.scan(2000,dismissed);}catch(Exception e){found=Collections.emptyList();}finally{releaseDiscoveryLock();}
            final List<Discovery.Nearby> devices=found;ui(()->{if(dismissed.get())return;looking.dismiss();if(devices.isEmpty()){new AlertDialog.Builder(this).setTitle("No nearby devices found").setMessage("Make sure both devices use the same local network and NearDrop Receive is active. Some hotspots isolate devices. They can also scan your sender QR.").setNegativeButton("Close",null).show();return;}
                chooseReceiver(devices);});
        });
    }
    private void enterVerification(Discovery.Nearby device){
        if(isTrusted(device)){
            new AlertDialog.Builder(this).setTitle("Reconnect to "+device.name).setMessage("Saved secure identity matches. The receiver must still approve your fresh pairing request.").setPositiveButton("Request connection",(d,w)->connectNearby(device,null)).setNegativeButton("Cancel",null).show();return;
        }
        EditText code=new EditText(this);code.setHint("Six digits");code.setSingleLine(true);code.setInputType(InputType.TYPE_CLASS_NUMBER);code.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(6)});
        new AlertDialog.Builder(this).setTitle("Verify "+device.name).setMessage("Type the verification code displayed on the receiver itself. This checks the device's secure identity.").setView(code).setPositiveButton("Connect",(d,w)->connectNearby(device,code.getText().toString())).setNegativeButton("Cancel",null).show();
    }
    private void connectNearby(Discovery.Nearby device,String typed){
        final String verification=typed==null?null:typed.replace("•","").replace("-","").replace(" ","").trim();if(verification!=null&&!verification.matches("[0-9]{6}")){error("Enter the six digits shown on the receiver.");return;}
        String requestCode=Discovery.sixDigits();final AtomicBoolean aborted=new AtomicBoolean(false);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Confirm on receiver").setMessage("Your request code: "+requestCode+"\nCheck that the receiver displays the same request code, then accept there.").setNegativeButton("Cancel",(d,w)->aborted.set(true)).create();dialog.setOnCancelListener(d->aborted.set(true));dialog.show();
        discoveryWork.submit(()->{try{if(verification==null){Pairing result=Discovery.connectTrusted(device,trustedStore,deviceName(),requestCode,aborted);ui(()->{dialog.dismiss();if(!aborted.get())applyPair(result.encode());});return;} Discovery.VerifiedConnection result=Discovery.byPin(device,verification,deviceName(),requestCode,aborted);
            ui(()->{dialog.dismiss();if(!aborted.get()){applyPair(result.pairing.encode());if(verification!=null&&trustedStore!=null)new AlertDialog.Builder(this).setTitle("Remember "+result.name+"?").setMessage("Store this verified discovery identity for faster future pairing. Transfers always require recipient approval.").setPositiveButton("Remember",(d,w)->{try{trustedStore.rememberVerified(result);Toast.makeText(this,"Device remembered",Toast.LENGTH_SHORT).show();}catch(Exception e){error("Could not save device identity.");}}).setNegativeButton("Not now",null).show();}});}catch(Exception e){ui(()->{dialog.dismiss();if(!aborted.get())error("Could not pair nearby. Check the receiver code or scan its QR.");});}});
    }
    private boolean askPairConsent(String senderName,String senderHost,String requestCode){return promptConsent("Nearby pairing request",Collections.singletonList(senderName+" • "+senderHost),"Check this request code against the sender screen: "+requestCode+". Only accept if it matches.");}
    private void pickFiles(){
        if(peer==null||activeSend)return;
        if(!pending.isEmpty()){
            new AlertDialog.Builder(this).setTitle("Files already waiting").setMessage("Retry them, or discard the batch and select new files.").setPositiveButton("Retry",(d,w)->retry()).setNeutralButton("New files",(d,w)->{discardPending();openPicker();}).setNegativeButton("Cancel",null).show();
        }else openPicker();
    }
    private void pickFolder(){
        if(peer==null||activeSend||receivingWanted)return;
        Runnable choose=()->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),FOLDER_PICK);
        if(!pending.isEmpty())new AlertDialog.Builder(this).setTitle("Files already waiting").setMessage("Discard the pending transfer before choosing a folder?").setPositiveButton("Discard and choose",(d,w)->{discardPending();if(pending.isEmpty())choose.run();}).setNegativeButton("Keep",null).show();else choose.run();
    }
    private void openPicker(){browseFiles();}
    @Override protected void onActivityResult(int r,int result,Intent data){
        super.onActivityResult(r,result,data);if(result!=RESULT_OK||data==null)return;
        if(r==PICK){
            ArrayList<Uri> uris=new ArrayList<>();ClipData clip=data.getClipData();
            if(clip!=null){for(int i=0;i<clip.getItemCount();i++)uris.add(clip.getItemAt(i).getUri());}else if(data.getData()!=null)uris.add(data.getData());
            if(!uris.isEmpty()) stageAndSend(uris,false);
        }else if(r==FOLDER_PICK&&data.getData()!=null){
            stageFolder(data.getData());
        }else if(r==PREFERRED_FOLDER&&data.getData()!=null){
            try{Uri folder=data.getData();int flags=data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);if((flags&Intent.FLAG_GRANT_WRITE_URI_PERMISSION)==0)throw new IOException("Folder is read-only");
                getContentResolver().takePersistableUriPermission(folder,flags);String old=prefs().getString("exportFolder",null);prefs().edit().putString("exportFolder",folder.toString()).apply();
                if(old!=null&&!old.equals(folder.toString()))try{for(UriPermission permission:getContentResolver().getPersistedUriPermissions())if(permission.getUri().equals(Uri.parse(old)))getContentResolver().releasePersistableUriPermission(permission.getUri(),(permission.isReadPermission()?Intent.FLAG_GRANT_READ_URI_PERMISSION:0)|(permission.isWritePermission()?Intent.FLAG_GRANT_WRITE_URI_PERMISSION:0));}catch(Exception ignored){}
                Toast.makeText(this,"Preferred save folder selected",Toast.LENGTH_SHORT).show();if(screen.equals("settings"))showSettings();else if(screen.equals("files"))showRecent();
            }catch(Exception e){error("Could not keep folder access. Save a copy using the system picker instead.");}
        }else if(r==VERIFY_APK&&data.getData()!=null&&updateRelease!=null){
            final UpdateManager.Release release=updateRelease;final Uri source=data.getData();saving.submit(()->{try(InputStream in=getContentResolver().openInputStream(source)){
                if(in==null)throw new IOException("File unavailable");boolean matches=UpdateManager.verifyDownloaded(in,release);
                ui(()->new AlertDialog.Builder(this).setTitle(matches?"Download verified":"Download does not match").setMessage(matches?"The selected APK matches the published SHA-256 digest. Install it manually only if you trust the publisher.":"Do not install this file. It does not match the published release.").setPositiveButton("Done",null).show());
            }catch(Exception e){ui(()->error("Could not verify the selected file: "+safe(e)));}});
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
        StringBuilder sanitized=new StringBuilder();String src=original==null?"file":original.trim();
        src.codePoints().forEach(c->{boolean bad=c<32||c==127||Character.getType(c)==Character.FORMAT||Character.getType(c)==Character.SURROGATE||c==92||c=='/'||c==':'||c=='*'||c=='?'||c==34||c=='<'||c=='>'||c=='|';if(sanitized.length()+Character.charCount(c)<=145){if(bad)sanitized.append('_');else sanitized.appendCodePoint(c);}});
        String n=sanitized.toString();while(n.endsWith(".")||n.endsWith(" "))n=n.substring(0,n.length()-1);
        if(n.isEmpty()||n.startsWith(".")||n.split("\\.",2)[0].trim().toUpperCase(Locale.ROOT).matches("CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³]"))n="file_"+n;
        String base=n,ext="";int dot=n.lastIndexOf('.');if(dot>0&&n.length()-dot<16){base=n.substring(0,dot);ext=n.substring(dot);}int k=2;while(!used.add(n.toLowerCase(Locale.ROOT)))n=base+" ("+(k++)+")"+ext;return n;
    }
    private static final class SourceItem {final Uri uri;final String name;final long size;SourceItem(Uri u,String n,long z){uri=u;name=n;size=z;}}
    private void stageFolder(Uri tree){
        if(peer==null||activeSend||receivingWanted||!pending.isEmpty())return;
        beginStaging("Reading selected folder…");
        sending.submit(()->{try{
            List<SourceItem> source=new ArrayList<>();
            String id=DocumentsContract.getTreeDocumentId(tree);Uri doc=DocumentsContract.buildDocumentUriUsingTree(tree,id);
            String root=safeDisplayName(documentName(doc),new HashSet<>());
            collectFolder(tree,id,root,0,new HashSet<>(),source);
            if(source.isEmpty())throw new IOException("Folder contains no regular files. Empty directories are not transferred.");
            long known=0;for(SourceItem x:source)if(x.size>0){if(x.size>MAX_FILE)throw new IOException("File too large");known=Math.addExact(known,x.size);}
            if(known>staging().getUsableSpace())throw new IOException("Not enough local storage to stage this folder.");
            stageItems(source,false);
        }catch(Exception e){status("Folder not sent: "+safe(e)+(pending.isEmpty()?"":" • partial files saved for review"));}finally{sendEnded();}});
    }
    private String documentName(Uri doc)throws IOException{
        try(Cursor c=getContentResolver().query(doc,new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst()&&c.getString(0)!=null)return c.getString(0);}throw new IOException("Cannot identify selected folder");
    }
    private void collectFolder(Uri tree,String id,String prefix,int depth,Set<String> visited,List<SourceItem> files)throws IOException{
        if(depth>10||prefix.length()>400||!visited.add(id)||visited.size()>2000)throw new IOException("Folder is too deeply nested, large or cyclic.");
        if(cancel.get())throw new InterruptedIOException("Cancelled");
        Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,id);
        String[] columns={DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE};
        Set<String> used=new HashSet<>();
        try(Cursor c=getContentResolver().query(children,columns,null,null,null)){
            if(c==null)throw new IOException("Cannot read selected folder");
            while(c.moveToNext()){
                if(cancel.get())throw new InterruptedIOException("Cancelled");
                String child=c.getString(0),name=safeDisplayName(c.getString(1),used),mime=c.getString(2);long size=c.isNull(3)?-1:c.getLong(3);
                if(child==null||child.isEmpty())throw new IOException("Folder returned an invalid document");
                String path=prefix+"/"+name;if(path.length()>400)throw new IOException("File path too long.");
                if(DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)){collectFolder(tree,child,path,depth+1,visited,files);}
                else {if(!visited.add(child)||visited.size()>2000||files.size()>=MAX_BATCH)throw new IOException("Select a folder containing no more than "+MAX_BATCH+" unique files.");files.add(new SourceItem(DocumentsContract.buildDocumentUriUsingTree(tree,child),path,size));}
            }
        }
    }
    private void beginStaging(String message){
        synchronized(this){batch.clear();}satisfiedPeers.clear();skippedReceivers.clear();activeSend=true;stagingNow=true;paused=false;discardAfterCancel=false;securePeer=false;speed=0;cancel.set(false);started=SystemClock.elapsedRealtime();transferStatus=message;showActive();beginSession("Preparing local files • tap to monitor");
    }
    private void stageAndSend(List<Uri> source,boolean autoSend){
        if(activeSend||receivingWanted||!pending.isEmpty()||source.isEmpty())return;
        beginStaging("Preparing selected files…");
        sending.submit(()->{try{
            if(source.size()>MAX_BATCH)throw new IOException("Select no more than "+MAX_BATCH+" files");
            Set<String> used=new HashSet<>();List<SourceItem> items=new ArrayList<>();
            for(Uri uri:source){if(uri==null||!"content".equals(uri.getScheme()))throw new IOException("Only Android content files can be shared");items.add(new SourceItem(uri,safeDisplayName(displayName(uri),used),size(uri)));}
            stageItems(items,autoSend);
        }catch(Exception e){status(safe(e)+(pending.isEmpty()?"":" • partial files saved for review"));}finally{sendEnded();}});
    }
    private void stageItems(List<SourceItem> source,boolean autoSend)throws Exception{
        for(SourceItem item:source){
            if(cancel.get())throw new InterruptedIOException("Cancelled");String name=item.name;
            // An app-owned, immutable received file can share storage with the durable queue.
            if((getPackageName()+".received").equals(item.uri.getAuthority())){
                File owned=new File(receiveDir(),String.join("/",item.uri.getPathSegments()));
                if(item.uri.getPathSegments().stream().noneMatch(x->x.startsWith(".")||x.contains("/"))&&owned.isFile()&&owned.getCanonicalFile().toPath().startsWith(receiveDir().getCanonicalFile().toPath())
                        &&owned.getAbsoluteFile().equals(owned.getCanonicalFile())&&!owned.getName().startsWith(".")){
                    File alias=new File(staging(),"payload-"+UUID.randomUUID()+".bin");
                    try{java.nio.file.Files.createLink(alias.toPath(),owned.toPath());}
                    catch(IOException|UnsupportedOperationException ignored){}
                    if(alias.isFile()){addStaged(alias,name);continue;}
                }
            }
            File f=File.createTempFile("payload-",".bin",staging());long total=item.size,done=0,last=0;boolean ok=false;
            try(InputStream in=getContentResolver().openInputStream(item.uri);FileOutputStream out=new FileOutputStream(f)){
                if(in==null)throw new IOException("File unavailable");if(total>MAX_FILE||total>staging().getUsableSpace())throw new IOException("File too large or not enough local storage");
                byte[] b=new byte[256*1024];for(int n;(n=in.read(b))>=0;){if(cancel.get())throw new InterruptedIOException("Cancelled");if(n==0)continue;if(done>MAX_FILE-n)throw new IOException("File too large");out.write(b,0,n);done+=n;if(SystemClock.elapsedRealtime()-last>200){status("Preparing "+name+" • "+bytes(done)+(total>=0?" of "+bytes(total):""));last=SystemClock.elapsedRealtime();}}
                if(total>=0&&done!=total)throw new IOException("File changed while staging");out.getFD().sync();ok=true;
            }finally{if(!ok)f.delete();}
            addStaged(f,name);
        }
        finishStage(autoSend);
    }
    private void addStaged(File f,String name)throws IOException{
        Staged item=new Staged(f,name);synchronized(this){pending.add(item);batch.add(item);if(!persistState()){pending.remove(item);batch.remove(item);f.delete();throw new IOException("Could not save outgoing checkpoint");}}ui(()->refreshActive());
    }
    private void finishStage(boolean autoSend)throws Exception{
        stagingNow=false;if(autoSend&&peer!=null&&!cancel.get()){ui(()->{if(screen.equals("active"))showActive();});sendPending();}else{paused=true;status("Ready to send");}
    }
    private void retry(){if(activeSend||receivingWanted||pending.isEmpty())return;if(peer==null){showSend();return;}activeSend=true;stagingNow=false;paused=false;discardAfterCancel=false;securePeer=false;speed=0;cancel.set(false);transferStatus="Resuming verified files…";showActive();beginSession("Sending files • tap to monitor");sending.submit(()->{try{sendPending();}catch(Exception e){status(safe(e));}finally{sendEnded();}});}
    private void sendPending()throws Exception{
        ArrayList<Staged> snapshot;synchronized(this){snapshot=new ArrayList<>(pending);}
        if(snapshot.isEmpty())return;if(cancel.get())throw new InterruptedIOException("Transfer paused. Resume to retry.");
        ArrayList<TransferEngine.SendFile> files=new ArrayList<>();Map<String,Staged> byName=new HashMap<>();for(Staged x:snapshot){files.add(new TransferEngine.SendFile(x.file,x.name));byName.put(x.name,x);}
        final List<Pairing> receivers=allPeers();if(receivers.isEmpty())throw new IOException("Pair with a receiver first.");
        for(int r=0;r<receivers.size();r++){Pairing target=receivers.get(r);if(satisfiedPeers.contains(target.fingerprint))continue;if(cancel.get())throw new InterruptedIOException("Transfer paused.");
            final int receiverNo=r+1;final Set<String> ack=Collections.synchronizedSet(new HashSet<>());
            for(Staged x:snapshot)x.done=0;
            started=SystemClock.elapsedRealtime();speed=0;securePeer=false;speedName="";
            TransferEngine.Listener outgoing=new TransferEngine.Listener(){
                public byte[] preview(File source,String name){return previews()?sample(source,name):null;}
                public boolean accept(String n,long b){return false;}
                public void progress(String n,long done,long total){Staged e=byName.get(n);if(e!=null){e.done=done;updateProgress(n,done,total);}}
                public void completed(String n,File file){ack.add(n);Staged e=byName.get(n);if(e!=null)e.done=e.length;ui(()->refreshActive());}
                public void skipped(String n,long bytes){ack.add(n);synchronized(MainActivity.this){skippedReceivers.put(n,skippedReceivers.getOrDefault(n,0)+1);}MainActivity.this.status("Receiver skipped existing file "+n);Staged e=byName.get(n);if(e!=null)e.done=e.length;ui(()->refreshActive());}
                public void status(String m){if(m.startsWith("Waiting for receiver")||m.startsWith("Sending")||m.startsWith("Resuming"))securePeer=true;MainActivity.this.status((receivers.size()>1?"Receiver "+receiverNo+"/"+receivers.size()+" • ":"")+m);}
            };
            TransferEngine.sendAdaptiveBatch(target,files,outgoing,cancel,experimental?3:1);
            if(ack.size()!=files.size())throw new IOException("Incomplete transfer to "+target.host+". Files retained for retry.");
            satisfiedPeers.add(target.fingerprint);
        }
        synchronized(this){ArrayList<History> added=new ArrayList<>();for(Staged item:snapshot){pending.remove(item);item.completed=true;item.done=item.length;History h=new History(item.name+(skippedReceivers.getOrDefault(item.name,0)>0?" • skipped by "+skippedReceivers.get(item.name)+" receiver(s)":""),item.length,System.currentTimeMillis());sentHistory.add(0,h);added.add(h);}
            if(!persistState()){pending.addAll(snapshot);sentHistory.removeAll(added);for(Staged item:snapshot)item.completed=false;throw new IOException("Transferred, but receipt could not be saved. Files kept.");}
            for(Staged item:snapshot){sentThisSession.add(item);item.file.delete();}while(sentHistory.size()>1000)sentHistory.remove(sentHistory.size()-1);persistState();
        }
        status("Batch processed by "+receivers.size()+" receiver"+(receivers.size()==1?"":"s")+(skippedReceivers.isEmpty()?"":" • some existing files skipped"));satisfiedPeers.clear();skippedReceivers.clear();ui(()->refreshActive());
    }
    private void sendEnded(){activeSend=false;stagingNow=false;securePeer=false;speed=0;if(discardAfterCancel){discardPending();discardAfterCancel=false;transferStatus="Transfer cancelled";}else if(!pending.isEmpty()){paused=true;if(transferStatus.equals("Ready"))transferStatus="Transfer saved • re-pair if needed";}if(destroyed)return;ui(()->{stopServiceIfIdle();if(screen.equals("active"))showActive();else if(screen.equals("send"))showSend();});}
    private void status(String s){transferStatus=s;ui(()->{if(statusText!=null)statusText.setText(s);refreshActive();});}
    private synchronized void updateProgress(String name,long done,long total){
        long now=SystemClock.elapsedRealtime();
        if(activeSend&&!stagingNow){long aggregate=0;for(Staged x:batch)aggregate+=Math.max(0,Math.min(x.length,x.done));if(!"batch".equals(speedName)||aggregate<speedPrevious){speedName="batch";speedBase=aggregate;speedStart=now;lastUpdate=0;}speedPrevious=aggregate;if(now-lastUpdate<120&&done!=total)return;lastUpdate=now;speed=(long)((aggregate-speedBase)*1000d/Math.max(1,now-speedStart));
            long expected=0;for(Staged x:batch)expected+=x.length;
            TransferService.progress(this,aggregate,expected,speed);ui(()->refreshActive());return;}
        if(receivingWanted&&receiveTotals.containsKey(name)){receiveDone.put(name,done);done=0;total=0;for(long n:receiveDone.values())done+=n;for(long n:receiveTotals.values())total+=n;name="Incoming batch";}
        if(!name.equals(speedName)||done<speedPrevious||started>speedStart){speedName=name;speedBase=done;speedStart=now;lastUpdate=0;}
        speedPrevious=done;if(now-lastUpdate<120&&done!=total)return;lastUpdate=now;
        long rate=(long)((done-speedBase)*1000d/Math.max(1,now-speedStart));speed=rate;TransferService.progress(this,done,total,rate);
        final String uiName=name;final long uiDone=done,uiTotal=total;ui(()->{if(screen.equals("active")){refreshActive();return;}if(statusText==null||progressBar==null)return;statusText.setText(uiName);progressBar.setIndeterminate(uiTotal<0);if(uiTotal>0)progressBar.setProgress((int)Math.min(1000,1000d*uiDone/uiTotal),uiDone<uiTotal && uiDone>0);else if(uiTotal==0)progressBar.setProgress(1000);progressLabel.setText(bytes(uiDone)+(uiTotal>=0?" / "+bytes(uiTotal):"")+"   •   "+bytes(rate)+"/s");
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
                    public ClipLink link(String host){return acceptLink(host);}
                    public String clipboard(String host,String offer){return receiveClip(host,offer);}
                    public boolean accept(String n,long b){return askConsent(n,b);}
                    public boolean acceptBatch(List<TransferEngine.Offer> offers){return askBatchConsent(offers);}
                    public TransferEngine.DuplicatePolicy duplicate(TransferEngine.Offer offer,File existing){return chooseDuplicate(offer,existing);}
                    public void progress(String n,long d,long t){updateProgress(n,d,t);}
                    public void completed(String n,File f){ui(()->{recent.add(f);status("Received "+n);Toast.makeText(MainActivity.this,"Received "+n,Toast.LENGTH_LONG).show();});}
                    public void status(String m){MainActivity.this.status(m);if(m.startsWith("Pairing expired"))ui(()->{stopReceive();error("Pairing expired. Start Receive again.");});}
                });
                if(!receivingWanted||destroyed){r.close();return;}receiver=r;
                try{receiverDiscoveryLock=multicastLock("NearDrop:ReceiveDiscovery");advertiser=Discovery.advertise(r.pairing(),deviceName(),(n,h,c)->askPairConsent(n,h,c),privateIdentityDir());advertiser.visible(prefs().getBoolean("visible",true));}catch(Exception ignored){closeAdvertiser();}
                if(!receivingWanted||destroyed){closeAdvertiser();r.close();return;}
                ui(()->{if(receivingWanted)showReceive(r.pairing());});
            }catch(Exception e){receivingWanted=false;ui(()->{stopServiceIfIdle();status("Could not start receiver");error(safe(e));});}
        });
    }
    private volatile Discovery.Advertiser invitation;
    private volatile int inviteEpoch;
    private WifiManager.MulticastLock inviteLock;
    private void endInvite(){
        inviteEpoch++;
        Discovery.Advertiser a=invitation;invitation=null;
        if(a!=null)a.close();
        if(inviteLock!=null&&inviteLock.isHeld())inviteLock.release();
        inviteLock=null;
    }
    private void startInvite(LinearLayout panel){
        List<InetAddress> addresses=localAddresses();
        int generation=inviteEpoch;
        panel.postDelayed(new Runnable(){
            public void run(){
                if(generation!=inviteEpoch||destroyed||!panel.isAttachedToWindow()||peer!=null||activeSend)return;
                if(foreground&&(!addresses.equals(localAddresses())||invitation!=null&&!invitation.isActive())){
                    endInvite();panel.removeAllViews();startInvite(panel);return;
                }
                panel.postDelayed(this,3000);
            }
        },3000);
        if(addresses.isEmpty()){
            add(panel,button("Connect to Wi-Fi",false,this::networkHelp),8);
            add(panel,button("Refresh",false,()->{if("active".equals(screen))showActive();else showSend();}),8);
            return;
        }
        int epoch=inviteEpoch;
        TextView caption=centered("Creating sender code…",15,MUTED,false);
        add(panel,caption,0);
        inviteLock=multicastLock("NearDrop:Sender");
        discoveryWork.submit(()->{
            try{
                Discovery.Advertiser a=Discovery.invite(addresses.get(0),deviceName(),
                    (n,h,c)->approveJoin(epoch,n,h,c),p->ui(()->{
                        if(epoch==inviteEpoch&&("send".equals(screen)||"active".equals(screen)))applyPair(p.encode());
                    }));
                if(epoch!=inviteEpoch){a.close();return;}
                a.visible(prefs().getBoolean("visible",true));
                String payload=a.invitation();
                Bitmap bitmap=null;
                try{
                    int side=640;
                    com.google.zxing.common.BitMatrix bits=new QRCodeWriter().encode(payload,BarcodeFormat.QR_CODE,side,side);
                    int[] pixels=new int[side*side];
                    for(int y=0;y<side;y++)for(int x=0;x<side;x++)pixels[y*side+x]=bits.get(x,y)?Color.BLACK:Color.WHITE;
                    bitmap=Bitmap.createBitmap(pixels,side,side,Bitmap.Config.ARGB_8888);
                }catch(Exception ignored){}
                final Bitmap image=bitmap;
                runOnUiThread(()->{
                    if(destroyed||epoch!=inviteEpoch){a.close();return;}
                    invitation=a;
                    caption.setText(image==null?"Enter this code on Receive.":"On the other device, open Receive and scan this QR.");
                    if(image!=null){
                        ImageView qr=new ImageView(this);qr.setImageBitmap(image);qr.setContentDescription("Sender QR code");
                        int side=Math.min(dp(216),getResources().getDisplayMetrics().widthPixels-dp(84));
                        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(side,side);
                        lp.gravity=Gravity.CENTER;lp.topMargin=dp(12);panel.addView(qr,lp);
                    }
                    TextView code=centered(a.pin(),30,TEXT,true);code.setLetterSpacing(.15f);
                    code.setOnClickListener(v->copyPair(a.pin()));if(prefs().getBoolean("visible",true))add(panel,code,10);
                    Motion.enter(panel);
                });
            }catch(Exception e){ui(()->caption.setText("Couldn’t create a code. Check Wi-Fi or find a receiver below."));}
        });
    }
    private boolean approveJoin(int epoch,String name,String host,String digits){
        CompletableFuture<Boolean> ok=new CompletableFuture<>();
        ui(()->{
            if(epoch!=inviteEpoch||!hasWindowFocus()){ok.complete(false);return;}
            AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Connect to "+name+"?")
                .setMessage(host+" • Match "+digits+" on the receiving device.")
                .setPositiveButton("Connect",(d,w)->ok.complete(true))
                .setNegativeButton("Decline",null).show();
            dialog.setOnDismissListener(d->ok.complete(false));
            ok.whenComplete((v,e)->ui(dialog::dismiss));
        });
        try{return ok.get(24,TimeUnit.SECONDS)&&epoch==inviteEpoch;}
        catch(Exception e){ok.complete(false);return false;}
    }
    private void rings(LinearLayout target,List<Discovery.Nearby> devices,java.util.function.Consumer<Discovery.Nearby> select){
        target.removeAllViews();
        for(int base=0;base<Math.max(1,devices.size());base+=4){
            Radar radar=new Radar(this,accentText());
            for(int i=base;i<Math.min(base+4,devices.size());i++){
                Discovery.Nearby device=devices.get(i);
                LinearLayout tile=card();tile.setPadding(dp(4),dp(6),dp(4),dp(6));tile.setGravity(Gravity.CENTER);
                icon("device",accentText(),28,tile);
                TextView name=centered(device.name+(isTrusted(device)?" ✓":""),13,TEXT,true);name.setMaxLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                add(tile,name,3);tile.setContentDescription(device.name+" "+device.host);
                tile.setFocusable(true);tile.setOnClickListener(v->select.accept(device));Motion.press(tile);
                tile.setOnDragListener((view,event)->{
                    if(event.getLocalState()!=pending||activeSend)return false;
                    if(event.getAction()==DragEvent.ACTION_DRAG_ENTERED)view.animate().scaleX(1.12f).scaleY(1.12f).setDuration(140).start();
                    if(event.getAction()==DragEvent.ACTION_DRAG_EXITED||event.getAction()==DragEvent.ACTION_DRAG_ENDED)view.animate().scaleX(1).scaleY(1).setDuration(150).start();
                    if(event.getAction()==DragEvent.ACTION_DROP){view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);select.accept(device);}
                    return true;
                });
                radar.addView(tile,new FrameLayout.LayoutParams(dp(100),-2));
            }
            target.addView(radar,new LinearLayout.LayoutParams(-1,dp(260)));
        }
        Motion.enter(target);
    }
    private void chooseReceiver(List<Discovery.Nearby> devices){
        Dialog dialog=new Dialog(this);
        LinearLayout content=card();add(content,centered("Choose a receiver",20,TEXT,true),0);
        LinearLayout list=new LinearLayout(this);list.setOrientation(1);
        rings(list,devices,d->{dialog.dismiss();enterVerification(d);});
        add(content,list,12);
        add(content,button("Cancel",false,dialog::dismiss),10);
        ScrollView scroll=new ScrollView(this);scroll.addView(content);
        dialog.setContentView(scroll);dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        dialog.show();dialog.getWindow().setLayout(Math.min(dp(420),getResources().getDisplayMetrics().widthPixels-dp(24)),-2);
        Motion.enter(content);
    }
    private void showReceive(Pairing pair){
        layout("receive","Receive","");
        TextView caption=centered("Looking for senders on your Wi-Fi…",15,MUTED,false);
        add(body,caption,0);
        LinearLayout radar=new LinearLayout(this);radar.setOrientation(1);add(body,radar,6);
        rings(radar,Collections.emptyList(),d->{});
        add(body,button("Scan sender QR",true,this::scanPermission),14);
        add(body,option("Enter sender code","device",()->senderCode(null)),8);
        if(advertiser!=null&&prefs().getBoolean("visible",true))add(body,centered("For a sender who selected you • "+advertiser.pin(),14,MUTED,false),16);
        showLinkControl();addProgress();status("Ready to connect");
        add(body,button("Stop receiving",false,this::stopReceive),12);
        Runnable scan=new Runnable(){
            String previous="";
            public void run(){
                if(!radar.isAttachedToWindow()||!receivingWanted)return;
                if(!foreground){radar.postDelayed(this,2500);return;}
                discoveryWork.submit(()->{
                    try{
                        List<Discovery.Nearby> found=Discovery.senders(1350);
                        StringBuilder key=new StringBuilder();
                        for(Discovery.Nearby d:found)key.append(d.host).append(d.port).append(d.name).append(d.fingerprint);
                        ui(()->{
                            if(!radar.isAttachedToWindow())return;
                            caption.setText(found.isEmpty()?"Open Send nearby or scan the sender’s QR.":"Tap a sender or scan their QR.");
                            if(!key.toString().equals(previous)){previous=key.toString();rings(radar,found,MainActivity.this::senderCode);}
                        });
                    }catch(Exception ignored){ui(()->caption.setText("Scan the sender’s QR to connect."));}
                    radar.postDelayed(this,1500);
                });
            }
        };
        radar.post(scan);
    }
    private void senderCode(Discovery.Nearby device){
        EditText code=MobileUi.pin(this,TEXT,MUTED,BG,accentText());
        new AlertDialog.Builder(this).setTitle(device==null?"Sender code":device.name).setView(code)
            .setPositiveButton("Connect",(d,w)->joinSender(device,code.getText().toString())).setNegativeButton("Cancel",null).show();
    }
    private void joinSender(Discovery.Nearby device,String code){
        TransferEngine.Receiver r=receiver;
        if(r==null||!receivingWanted)return;
        if(!code.startsWith("NDS1|")&&!code.matches("[0-9]{6}")){error("Scan a NearDrop sender QR or enter six digits.");return;}
        AtomicBoolean canceled=new AtomicBoolean();
        String request=Discovery.sixDigits();
        AlertDialog wait=new AlertDialog.Builder(this).setTitle("Confirm on the sender").setMessage("Compare this code on both devices: "+request)
            .setNegativeButton("Cancel",(d,w)->canceled.set(true)).setOnCancelListener(d->canceled.set(true)).show();
        discoveryWork.submit(()->{
            try{
                Discovery.join(r.pairing(),deviceName(),device,code,request,canceled);
                ui(()->{wait.dismiss();if(receiver==r&&!canceled.get())status("Connected • waiting for files");});
            }catch(Exception e){ui(()->{wait.dismiss();if(receiver==r&&!canceled.get())error("Couldn’t connect. Check the network and sender code.");});}
        });
    }
    private String clipboardValue(){
        ClipData data=getSystemService(android.content.ClipboardManager.class).getPrimaryClip();
        if(data==null||data.getItemCount()==0)return null;
        CharSequence text=data.getItemAt(0).getText();
        return text==null||text.length()==0?null:text.toString();
    }
    private void copyLinked(String text){
        getSystemService(android.content.ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("NearDrop",text));
    }
    private String receiveClip(String host,String offer){
        CompletableFuture<String> result=new CompletableFuture<>();
        ui(()->{
            if(!receivingWanted||!hasWindowFocus()||!"receive".equals(screen)){result.complete(null);return;}
            AlertDialog dialog=new AlertDialog.Builder(this).setTitle(offer==null?"Share clipboard with "+host+"?":"Copy text from "+host+"?")
                .setMessage(offer==null?"Share the current plain text once. Check for passwords or private information.":offer)
                .setPositiveButton(offer==null?"Share once":"Copy",(d,w)->{
                    if(!receivingWanted||result.isDone())return;
                    try{
                        if(offer!=null)copyLinked(offer);
                        result.complete(offer==null?clipboardValue():"");
                    }catch(Exception e){result.complete(null);}
                }).setNegativeButton("Decline",null).show();
            dialog.setOnDismissListener(d->result.complete(null));
            result.whenComplete((v,e)->ui(dialog::dismiss));
        });
        try{return result.get(60,TimeUnit.SECONDS);}catch(Exception e){result.complete(null);return null;}
    }
    private void clipboardMenu(){
        if(activeSend||receivingWanted){error("Finish the active transfer first.");return;}
        if(peer==null){showSend();Toast.makeText(this,"Connect one device to share copied text",Toast.LENGTH_LONG).show();return;}
        if(!extraPeers.isEmpty()){error("Choose just one receiver for clipboard sharing.");return;}
        Pairing destination=peer;
        new AlertDialog.Builder(this).setTitle("Clipboard • "+destination.host)
            .setItems(new String[]{"Send copied text","Get copied text","Sync new text and images"},(d,which)->{
                if(which==2){startLink(destination);return;}
                String offer=which==0?clipboardValue():null;
                if(which==0&&offer==null){error("Copy some plain text first.");return;}
                Runnable exchange=()->{
                    Toast.makeText(this,"Approve on the other device",Toast.LENGTH_SHORT).show();
                    sending.submit(()->{
                        try{
                            String reply=TransferEngine.clipboard(destination,offer);
                            ui(()->{
                                if(destination!=peer)return;
                                if(offer==null)new AlertDialog.Builder(this).setTitle("Copy received text?").setMessage(reply)
                                    .setPositiveButton("Copy",(v,w)->copyLinked(reply)).setNegativeButton("Cancel",null).show();
                                else Toast.makeText(this,"Copied on the other device",Toast.LENGTH_SHORT).show();
                            });
                        }catch(Exception e){ui(()->error("Clipboard unavailable. Check approval, pairing and the 64 KiB text limit."));}
                    });
                };
                if(offer==null)exchange.run();
                else new AlertDialog.Builder(this).setTitle("Send to "+destination.host+"?").setMessage(offer)
                    .setPositiveButton("Send",(v,w)->exchange.run()).setNegativeButton("Cancel",null).show();
            }).show();
    }
    private void copyPair(String value){
        ClipData clip=ClipData.newPlainText("NearDrop pairing",value);if(Build.VERSION.SDK_INT>=33){android.os.PersistableBundle extras=new android.os.PersistableBundle();extras.putBoolean("android.content.extra.IS_SENSITIVE",true);clip.getDescription().setExtras(extras);}((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(clip);Toast.makeText(this,"Full pairing code copied",Toast.LENGTH_SHORT).show();
    }
    private boolean askConsent(String name,long total){boolean okay=promptConsent("Incoming file",Collections.singletonList(name+" • "+bytes(total)),"The securely paired device wants to send this file. Accept only if you recognize it.");if(okay)synchronized(this){receiveDone.clear();receiveTotals.clear();receiveTotals.put(name,total);}return okay;}
    private boolean askBatchConsent(List<TransferEngine.Offer> offers){ArrayList<String> lines=new ArrayList<>();long total=0;for(TransferEngine.Offer o:offers){total+=o.bytes;lines.add(o.name+" • "+bytes(o.bytes));}boolean okay=promptConsent("Incoming files · "+offers.size(),lines,"Accept "+offers.size()+" files ("+bytes(total)+")? Any previews are supplied by the sender.",offers);if(okay)synchronized(this){receiveDone.clear();receiveTotals.clear();for(TransferEngine.Offer o:offers)receiveTotals.put(o.name,o.bytes);}return okay;}
    private boolean promptConsent(String title,List<String> lines,String explanation){return promptConsent(title,lines,explanation,null);}
    private boolean promptConsent(String title,List<String> lines,String explanation,List<TransferEngine.Offer> offers){
        if(!receivingWanted||destroyed)return false;final CountDownLatch latch=new CountDownLatch(1);final AtomicBoolean answer=new AtomicBoolean(false);final AtomicReference<AlertDialog> owned=new AtomicReference<>();
        synchronized(this){if(approval!=null)return false;approval=latch;started=SystemClock.elapsedRealtime();}
        ui(()->{if(!receivingWanted||destroyed||approval!=latch){latch.countDown();return;}LinearLayout content=new LinearLayout(this);content.setOrientation(1);content.setPadding(dp(20),dp(10),dp(20),dp(10));add(content,text(explanation,15,MUTED,false),0);ScrollView list=new ScrollView(this);LinearLayout rows=new LinearLayout(this);rows.setOrientation(1);for(String line:lines){
            LinearLayout item=card();add(item,text(line,16,TEXT,true),0);
            byte[] hint=offers==null?null:offers.get(rows.getChildCount()).preview;
            if(hint!=null){
                if(hint.length==12288)item.addView(thumb(hint),new LinearLayout.LayoutParams(dp(80),dp(80)));
                else add(item,text(Previews.excerpt(hint),14,MUTED,false),6);
            }
            add(rows,item,8);
        }list.addView(rows);content.addView(list,new LinearLayout.LayoutParams(-1,Math.min(dp(280),dp(160)*Math.max(1,lines.size()))));approvalDialog=new AlertDialog.Builder(this).setTitle(title).setView(content).setPositiveButton("Accept",(d,w)->{answer.set(true);latch.countDown();}).setNegativeButton("Decline",(d,w)->latch.countDown()).setOnCancelListener(d->latch.countDown()).create();owned.set(approvalDialog);approvalDialog.show();});
        try{latch.await(title.equals("Nearby pairing request")?25:90,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        boolean accepted=receivingWanted&&answer.get();synchronized(this){if(approval==latch)approval=null;}ui(()->{AlertDialog old=owned.get();if(old!=null)old.dismiss();if(approvalDialog==old)approvalDialog=null;});return accepted;
    }
    private void stopReceive(){
        stopLink();receivingWanted=false;closeAdvertiser();if(approval!=null)approval.countDown();TransferEngine.Receiver r=receiver;receiver=null;
        if(r!=null)receiverWork.submit(()->{try{r.close();}catch(Exception ignored){}});
        stopServiceIfIdle();showHome();
    }
    private void showRecent(){
        if(receivingWanted){new AlertDialog.Builder(this).setTitle("Stop receiving?").setMessage("Stop the receiver before opening saved files.").setPositiveButton("Stop",(d,w)->{stopReceive();showRecent();}).setNegativeButton("Stay",null).show();return;}
        layout("files","Transfers","");
        if(activeSend||!pending.isEmpty()){LinearLayout q=card();add(q,text(activeSend?"Sending in progress":"Transfer awaiting resume",18,TEXT,true),0);add(q,button("Open transfer",true,this::showActive),10);add(body,q,0);}

        ArrayList<History> sent;synchronized(this){sent=new ArrayList<>(sentHistory);}
        File[] files=receivedFiles();
        if(files.length==0&&sent.isEmpty()&&!activeSend&&pending.isEmpty()){
            LinearLayout empty=card();
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(24),dp(36),dp(24),dp(28));
            icon("transfers",accentText(),42,empty);
            add(empty,centered("No transfers yet",21,TEXT,true),16);
            add(empty,centered("Files you send and receive will appear here.",15,MUTED,false),6);
            add(empty,button("Send files",true,this::showSend),20);
            add(body,empty,12);
            return;
        }
        if(!sent.isEmpty())add(body,text("Sent",19,TEXT,true),18);
        for(History item:sent){LinearLayout c=card();add(c,text(item.name,16,TEXT,true),0);add(c,text(bytes(item.bytes)+" • Completed • "+android.text.format.DateFormat.getDateFormat(this).format(new Date(item.when)),13,accentText(),false),4);add(body,c,8);}
        if(files.length==0)return;
        add(body,text("Received files",19,TEXT,true),18);
        add(body,text("Save a copy to your preferred folder.",14,MUTED,false),5);

        Arrays.sort(files,Comparator.comparingLong(File::lastModified).reversed());for(File f:files){if(!f.isFile()||f.getName().startsWith("."))continue;
            LinearLayout c=card();
            c.setPadding(dp(5),dp(4),dp(5),dp(4));
            LinearLayout choices=new LinearLayout(this);
            choices.setOrientation(LinearLayout.VERTICAL);
            choices.setPadding(dp(10),0,dp(10),dp(12));
            choices.setVisibility(View.GONE);
            String name=relativeReceived(f);
            LinearLayout title=option(name,"file",()->{
                boolean opening=choices.getVisibility()!=View.VISIBLE;
                choices.setVisibility(opening?View.VISIBLE:View.GONE);
                if(opening)Motion.enter(choices);
            });
            title.setOnLongClickListener(v->{
                if(activeSend||!pending.isEmpty()){error("Finish your pending transfer first.");return true;}
                clearRecipients();
                stageAndSend(Collections.singletonList(ReceivedProvider.uri(this,relativeReceived(f))),false);
                findNearby();
                return true;
            });
            add(c,title,0);
            add(c,choices,0);
            add(body,c,10);
            c=choices;
            add(c,text(bytes(f.length()),14,MUTED,false),0);
            add(c,button("Save a copy",true,()->{export=f;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/octet-stream");i.putExtra(Intent.EXTRA_TITLE,f.getName());startActivityForResult(i,SAVE);}),12);
            if(prefs().contains("exportFolder"))add(c,button("Save to preferred folder",false,()->exportPreferred(f)),8);
            if(ClipboardShare.isClipboardFile(f.getName()))add(c,button("Preview & copy shared text",false,()->previewClipboard(f)),8);else if(f.getName().toLowerCase(Locale.ROOT).matches(".*\\.(jpe?g|png|gif|webp|txt|md)$"))add(c,button("Preview",false,()->previewFile(f)),8);
            add(c,button("Open file",false,()->openReceived(f,false)),8);add(c,button("Share file",false,()->openReceived(f,true)),8);
            add(c,button("Delete local copy",false,()->new AlertDialog.Builder(this).setTitle("Delete this received file?").setPositiveButton("Delete",(d,w)->{if(f.delete())showRecent();else error("Could not delete file.");}).setNegativeButton("Cancel",null).show()),8);
        }
    }
    private void showTrustedDevices(){
        layout("trusted","Trusted devices","Verified identities speed up pairing. Every transfer still requires fresh approval.");
        try{if(trustedStore==null){add(body,text("Trusted device storage is unavailable.",15,RED,false),0);return;}
            List<TrustedDevices.Entry> devices=trustedStore.list();
            if(devices.isEmpty())add(body,text("No saved devices. Verify a nearby receiver and choose Remember to add it.",15,MUTED,false),0);
            for(TrustedDevices.Entry e:devices){LinearLayout c=card();add(c,text(e.name,19,TEXT,true),0);add(c,text("Verified • "+e.fingerprint.substring(0,12).toUpperCase(Locale.ROOT),14,MUTED,false),4);
                add(c,button("Forget device",false,()->new AlertDialog.Builder(this).setTitle("Forget "+e.name+"?").setMessage("Next time you connect, verify the receiver on-screen again.").setPositiveButton("Forget",(d,w)->{try{trustedStore.forget(e.fingerprint);showTrustedDevices();}catch(Exception ex){error("Could not forget device.");}}).setNegativeButton("Cancel",null).show()),10);add(body,c,8);}
        }catch(Exception e){error("Could not load saved devices.");}
    }
    private void checkNetwork(){
        layout("diagnostics","Connection check","Inspect your local network and storage without contacting the internet.");
        TextView report=text("Checking…",15,TEXT,false);LinearLayout c=card();add(c,report,0);add(body,c,3);
        add(body,button("Wi-Fi and hotspot settings",false,this::networkHelp),14);
        Pairing target=peer;ArrayList<InetAddress> ips=localAddresses();InetAddress selected=ips.isEmpty()?null:ips.get(0);long required=0;for(Staged item:pending)required+=item.length;
        final long bytes=required;discoveryWork.submit(()->{
            NetworkDiagnostics.Report checks=NetworkDiagnostics.inspect(receiveDir(),selected,bytes);
            String result=checks.summary();
            if(target!=null)result+="\n\n"+NetworkDiagnostics.probe(target);
            else result+="\n\nPair with a receiver to test the secure connection.";
            final String info=result;ui(()->{if(screen.equals("diagnostics")&&c.isAttachedToWindow()){
                report.setText(info);
                add(c,button("Share private diagnostics",false,()->{
                    Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,checks.export(true));
                    startActivity(Intent.createChooser(send,"Share status without names or addresses"));
                }),12);
                add(c,text("Includes app version, platform, network status and free space only.",13,MUTED,false),6);
            }});
        });
    }
    private void checkUpdates(){
        layout("updates","Check for updates","NearDrop contacts GitHub only during this requested check. No automatic installation.");
        TextView report=text("Checking published releases…",15,TEXT,false);LinearLayout c=card();add(c,report,0);add(body,c,3);
        discoveryWork.submit(()->{try{
            UpdateManager.Release release=UpdateManager.check("0.6.0","universal.apk");updateRelease=release;
            ui(()->{if(!screen.equals("updates"))return;report.setText(release.isNewer?"New version "+release.version+(release.prerelease?" (test release)":"")+"\n\nSHA-256: "+release.sha256:"NearDrop is up to date with the latest release available.");
                if(release.isNewer)add(c,button("Open release download",true,()->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(release.downloadUrl.toString())));}catch(Exception e){error("No browser can open the download.");}}),12);if(release.isNewer)add(c,button("Verify downloaded APK",false,()->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,VERIFY_APK);}),8);});
        }catch(Exception e){ui(()->{if(screen.equals("updates"))report.setText("Update check unavailable. Internet access is optional for NearDrop.\n"+safe(e));});}});
    }
    private void clipboardDialog(String suggested){
        if(activeSend||receivingWanted){error("Finish the active session before sharing text.");return;}
        if(!pending.isEmpty()){error("Finish or discard the saved transfer before sharing text.");return;}
        Dialog sheet=new Dialog(this,dark?android.R.style.Theme_Material_Dialog_NoActionBar:
                android.R.style.Theme_Material_Light_Dialog_NoActionBar);
        ScrollView scroll=new ScrollView(this);
        LinearLayout panel=card();
        panel.setPadding(dp(22),dp(20),dp(22),dp(24));
        scroll.addView(panel,new ScrollView.LayoutParams(-1,-2));
        LinearLayout header=horizontal();
        header.addView(heading("Share text or link",21),new LinearLayout.LayoutParams(0,-2,1));
        header.addView(iconButton("cancel",sheet::dismiss,"Close"),new LinearLayout.LayoutParams(dp(48),dp(48)));
        add(panel,header,0);
        EditText entry=new EditText(this);
        entry.setMinLines(4);
        entry.setMaxLines(7);
        entry.setGravity(Gravity.TOP|Gravity.START);
        entry.setTextSize(17);
        entry.setTextColor(TEXT);
        entry.setHintTextColor(MUTED);
        entry.setPadding(dp(14),dp(14),dp(14),dp(14));
        entry.setBackground(bg(BG,16,STROKE));
        entry.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        entry.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(64*1024)});
        entry.setHint("Type or paste here");
        if(suggested!=null)entry.setText(suggested);
        add(panel,entry,12);
        add(panel,option("Paste from clipboard","copy",()->{
            android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
            ClipData data=clipboard.getPrimaryClip();
            if(data==null||data.getItemCount()==0||data.getItemAt(0).getText()==null){
                Toast.makeText(this,"No plain text on clipboard",Toast.LENGTH_SHORT).show();
                return;
            }
            entry.setText(data.getItemAt(0).getText());
            entry.setSelection(entry.length());
        }),4);
        add(panel,text(peer==null?"You’ll choose a receiver before sending.":extraPeers.isEmpty()?"Sending to "+peer.host:"Sending to "+(1+extraPeers.size())+" receivers",14,MUTED,false),6);
        add(panel,button(peer==null?"Continue":"Send text",true,()->{
            String value=entry.getText().toString();
            if(value.trim().isEmpty()||value.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>64*1024){
                entry.setError("Enter between 1 and 65,536 UTF-8 bytes");return;
            }
            sheet.dismiss();
            if(peer==null){
                draftText=value;
                showSend();
            }else{
                draftText=null;
                stageClipboard(value);
            }
        }),16);
        sheet.setContentView(scroll);
        sheet.setCanceledOnTouchOutside(true);
        Window window=sheet.getWindow();
        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.BOTTOM);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        sheet.show();
        window.setLayout(Math.min(dp(560),getResources().getDisplayMetrics().widthPixels),-2);
        Motion.enter(panel);
    }
    private void stageClipboard(String value){
        beginStaging("Preparing shared text…");sending.submit(()->{File prepared=null,staged=null;try{
            File dir=new File(getCacheDir(),"clipboard-stage");prepared=ClipboardShare.stage(dir,value);
            String name=prepared.getName();staged=File.createTempFile("payload-",".bin",staging());
            try(InputStream in=new FileInputStream(prepared);FileOutputStream out=new FileOutputStream(staged)){byte[] buf=new byte[8192];for(int n;(n=in.read(buf))!=-1;)out.write(buf,0,n);out.getFD().sync();}
            addStaged(staged,name);staged=null;finishStage(peer!=null);
        }catch(Exception e){status("Text not sent: "+safe(e));}finally{if(prepared!=null)prepared.delete();if(staged!=null)staged.delete();sendEnded();}});
    }
    private void previewClipboard(File file){
        try{String shared=ClipboardShare.read(file);ScrollView scroll=new ScrollView(this);TextView preview=text(shared,16,TEXT,false);preview.setPadding(dp(20),dp(10),dp(20),dp(10));preview.setTextIsSelectable(true);scroll.addView(preview);
            new AlertDialog.Builder(this).setTitle("Shared text • review before copying").setView(scroll).setPositiveButton("Copy text",(d,w)->{
                ClipData clip=ClipData.newPlainText("NearDrop shared text",shared);if(Build.VERSION.SDK_INT>=33){PersistableBundle extras=new PersistableBundle();extras.putBoolean("android.content.extra.IS_SENSITIVE",true);clip.getDescription().setExtras(extras);}((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(clip);Toast.makeText(this,"Text copied",Toast.LENGTH_SHORT).show();
            }).setNegativeButton("Close",null).show();
        }catch(Exception e){error("Cannot preview this shared text: "+safe(e));}
    }
    private TransferEngine.DuplicatePolicy chooseDuplicate(TransferEngine.Offer offer,File existing){
        if(!receivingWanted||destroyed)return TransferEngine.DuplicatePolicy.SKIP;
        CountDownLatch latch=new CountDownLatch(1);AtomicReference<TransferEngine.DuplicatePolicy> choice=new AtomicReference<>(TransferEngine.DuplicatePolicy.SKIP);
        synchronized(this){if(approval!=null)return TransferEngine.DuplicatePolicy.RENAME;approval=latch;}
        AtomicReference<AlertDialog> owned=new AtomicReference<>();
        ui(()->{if(!receivingWanted||destroyed||approval!=latch){latch.countDown();return;}
            AlertDialog dialog=new AlertDialog.Builder(this).setTitle("File already exists")
                .setMessage(offer.name+"\nExisting: "+bytes(existing.length())+" • Incoming: "+bytes(offer.bytes)+"\nKeep both, skip the incoming file, or replace the existing local copy?")
                .setPositiveButton("Keep both",(d,w)->{choice.set(TransferEngine.DuplicatePolicy.RENAME);latch.countDown();})
                .setNeutralButton("Skip",(d,w)->latch.countDown())
                .setNegativeButton("Replace",(d,w)->{choice.set(TransferEngine.DuplicatePolicy.REPLACE);latch.countDown();})
                .setOnCancelListener(d->latch.countDown()).create();owned.set(dialog);approvalDialog=dialog;dialog.show();
        });try{latch.await(60,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        synchronized(this){if(approval==latch)approval=null;}ui(()->{AlertDialog dialog=owned.get();if(dialog!=null)dialog.dismiss();if(approvalDialog==dialog)approvalDialog=null;});return receivingWanted?choice.get():TransferEngine.DuplicatePolicy.SKIP;
    }
    private void choosePreferredFolder(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);startActivityForResult(i,PREFERRED_FOLDER);
    }
    private void exportPreferred(File file){
        String saved=prefs().getString("exportFolder",null);if(saved==null){choosePreferredFolder();return;}
        saving.submit(()->{Uri created=null;try{
            Uri tree=Uri.parse(saved);Uri parent=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));
            String type=getContentResolver().getType(ReceivedProvider.uri(this,relativeReceived(file)));if(type==null)type="application/octet-stream";
            Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));
            Set<String> used=new HashSet<>();try(Cursor entries=getContentResolver().query(children,new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},null,null,null)){if(entries==null)throw new IOException("Cannot read preferred folder");while(entries.moveToNext())if(entries.getString(0)!=null)used.add(entries.getString(0).toLowerCase(Locale.ROOT));}
            String name=safeDisplayName(file.getName(),used);created=DocumentsContract.createDocument(getContentResolver(),parent,type,name);if(created==null)throw new IOException("Cannot create file");
            try(InputStream in=new FileInputStream(file);OutputStream out=getContentResolver().openOutputStream(created,"w")){if(out==null)throw new IOException("Cannot write destination");byte[] b=new byte[128*1024];for(int n;(n=in.read(b))!=-1;)out.write(b,0,n);}
            ui(()->Toast.makeText(this,"Saved to preferred folder: "+name,Toast.LENGTH_LONG).show());
        }catch(Exception e){if(created!=null)try{DocumentsContract.deleteDocument(getContentResolver(),created);}catch(Exception ignored){}ui(()->error("Could not save to preferred folder. Choose it again or use Save a copy."));}});
    }
    private String relativeReceived(File f){
        try{return receiveDir().getCanonicalFile().toPath().relativize(f.getCanonicalFile().toPath()).toString().replace(File.separatorChar,'/');}catch(Exception e){return f.getName();}
    }
    private File[] receivedFiles(){
        List<File> files=new ArrayList<>();collectReceived(receiveDir(),files,0);return files.toArray(new File[0]);
    }
    private void collectReceived(File directory,List<File> files,int depth){
        if(depth>16||files.size()>=2000||java.nio.file.Files.isSymbolicLink(directory.toPath()))return;
        File[] children=directory.listFiles();if(children==null)return;for(File f:children){
            if(files.size()>=2000)break;if(f.getName().startsWith(".")||java.nio.file.Files.isSymbolicLink(f.toPath()))continue;
            if(f.isDirectory())collectReceived(f,files,depth+1);else if(f.isFile())files.add(f);
        }
    }
    private void previewFile(File file){
        if(file.getName().toLowerCase(Locale.ROOT).matches(".*\\.(txt|md)$")){
            if(file.length()>64*1024){error("This text is too large for the preview. Open it in your preferred app.");return;}
            try{String value=new String(java.nio.file.Files.readAllBytes(file.toPath()),java.nio.charset.StandardCharsets.UTF_8);TextView t=text(value,16,TEXT,false);t.setTextIsSelectable(true);t.setPadding(dp(18),dp(10),dp(18),dp(10));ScrollView sc=new ScrollView(this);sc.addView(t);new AlertDialog.Builder(this).setTitle(file.getName()).setView(sc).setPositiveButton("Close",null).show();}catch(Exception e){error("Preview unavailable.");}return;
        }
        saving.submit(()->{try{BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getAbsolutePath(),o);if(o.outWidth<=0||o.outHeight<=0||o.outWidth>32768||o.outHeight>32768)throw new IOException("Unsupported image");int sample=1;while(Math.max(o.outWidth,o.outHeight)/sample>1200)sample*=2;o.inSampleSize=sample;o.inJustDecodeBounds=false;Bitmap preview=BitmapFactory.decodeFile(file.getAbsolutePath(),o);if(preview==null)throw new IOException("Cannot decode image");
            ui(()->{ImageView view=new ImageView(this);view.setAdjustViewBounds(true);view.setScaleType(ImageView.ScaleType.FIT_CENTER);view.setImageBitmap(preview);AlertDialog d=new AlertDialog.Builder(this).setTitle(file.getName()).setView(view).setPositiveButton("Close",null).create();d.setOnDismissListener(v->{view.setImageDrawable(null);preview.recycle();});d.show();});
        }catch(Exception|OutOfMemoryError e){ui(()->error("Image preview unavailable. Open the file in another app."));}});
    }
    private void goHome(){
        if(draftText!=null){
            new AlertDialog.Builder(this).setTitle("Discard your message?")
                .setMessage("Your draft will be lost if you leave.")
                .setPositiveButton("Discard",(d,w)->showHome())
                .setNegativeButton("Keep editing",(d,w)->clipboardDialog(draftText)).show();
            return;
        }
        if(receivingWanted){new AlertDialog.Builder(this).setTitle("Stop receiving?").setMessage("The pairing session will close.").setPositiveButton("Stop",(d,w)->stopReceive()).setNegativeButton("Stay",null).show();return;}
        if(activeSend){new AlertDialog.Builder(this).setTitle("Return to Home?").setMessage("The current transfer can continue in the background with its notification. Open Transfers to monitor it.").setPositiveButton("Go Home",(d,w)->showHome()).setNegativeButton("Stay",null).show();return;}showHome();
    }
    @Override protected void onResume(){super.onResume();foreground=true;tileLaunch();if("home".equals(screen))showHome();else if("settings".equals(screen))showSettings();}
    private void openReceived(File file,boolean share){Uri u=ReceivedProvider.uri(this,relativeReceived(file));String mime=getContentResolver().getType(u);if(mime==null)mime="application/octet-stream";Intent i;if(share)i=new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM,u);else i=new Intent(Intent.ACTION_VIEW).setDataAndType(u,mime);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);i.setClipData(ClipData.newRawUri(file.getName(),u));try{startActivity(Intent.createChooser(i,share?"Share file":"Open file"));}catch(ActivityNotFoundException e){error("No application can open this type of file.");}}
    @Override public void onBackPressed(){if(screen.equals("home"))super.onBackPressed();else goHome();}
    private void scanPermission(){
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA_PERMISSION);return;}showScanner();
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(request,permissions,grants);if(request==CAMERA_PERMISSION){if(grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED)showScanner();else error("Camera access was denied. Enter the sender’s six digits instead.");}
    }
    private void showScanner(){
        if(!receivingWanted||receiver==null)return;
        CameraScanner surface=new CameraScanner(this);
        Dialog dlg=new Dialog(this);
        LinearLayout content=card();
        add(content,heading("Scan sender QR",22),0);
        add(content,text("Open Send on the other device. Fit the entire QR inside the frame.",15,MUTED,false),6);
        FrameLayout frame=new FrameLayout(this);
        frame.setBackground(bg(accentText(),16,0));frame.setPadding(dp(3),dp(3),dp(3),dp(3));
        frame.addView(surface,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,Math.min(dp(360),getResources().getDisplayMetrics().heightPixels/2));
        lp.topMargin=dp(16);content.addView(frame,lp);
        add(content,button("Enter six digits instead",false,()->{dlg.dismiss();senderCode(null);}),14);
        add(content,button("Cancel",false,dlg::dismiss),6);
        ScrollView scroll=new ScrollView(this);scroll.addView(content);dlg.setContentView(scroll);
        dlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        surface.result=code->{dlg.dismiss();joinSender(null,code);};
        dlg.setOnDismissListener(d->surface.release());dlg.show();
        dlg.getWindow().setLayout(Math.min(dp(440),getResources().getDisplayMetrics().widthPixels-dp(24)),-2);
        Motion.enter(content);
    }
    private class CameraScanner extends SurfaceView implements SurfaceHolder.Callback,Camera.PreviewCallback{
        Camera camera;java.util.function.Consumer<String> result;AtomicBoolean busy=new AtomicBoolean(),closed=new AtomicBoolean();ExecutorService decoder=Executors.newSingleThreadExecutor();
        CameraScanner(Context c){super(c);setLayoutParams(new LinearLayout.LayoutParams(-1,dp(360)));getHolder().addCallback(this);}
        public void surfaceCreated(SurfaceHolder h){
            try{camera=Camera.open();Camera.Parameters p=camera.getParameters();List<String> focus=p.getSupportedFocusModes();if(focus!=null&&focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
                p.setPreviewFormat(android.graphics.ImageFormat.NV21);camera.setParameters(p);Camera.CameraInfo info=new Camera.CameraInfo();Camera.getCameraInfo(0,info);camera.setDisplayOrientation((info.orientation-getWindowManager().getDefaultDisplay().getRotation()*90+360)%360);camera.setPreviewDisplay(h);camera.setPreviewCallback(this);camera.startPreview();
            }catch(Exception e){release();ui(()->error("Camera unavailable. Enter the sender code instead."));}
        }
        public void surfaceChanged(SurfaceHolder h,int f,int w,int t){}
        public void surfaceDestroyed(SurfaceHolder h){release();}
        public void onPreviewFrame(byte[] data,Camera cam){
            if(closed.get()||!busy.compareAndSet(false,true))return;
            Camera.Size s=cam.getParameters().getPreviewSize();final int w=s.width,h=s.height;final byte[] snapshot=Arrays.copyOf(data,w*h);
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
        destroyed=true;snippets.enable(false);endInvite();cancel.set(true);receivingWanted=false;closeAdvertiser();releaseDiscoveryLock();if(approval!=null)approval.countDown();TransferService.stopCallback=null;TransferService.finish(this);
        TransferEngine.Receiver r=receiver;receiver=null;if(r!=null)try{r.close();}catch(Exception ignored){}
        sending.shutdownNow();receiverWork.shutdownNow();saving.shutdownNow();discoveryWork.shutdownNow();super.onDestroy();
    }
}
