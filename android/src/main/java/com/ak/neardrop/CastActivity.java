package com.ak.neardrop;

import android.app.*;
import android.Manifest;
import android.content.pm.PackageManager;
import android.hardware.Camera;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.ak.neardrop.core.*;
import com.google.zxing.*;
import com.google.zxing.common.*;
import com.google.zxing.qrcode.QRCodeWriter;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Same-network screen casting hub. Viewer stays visible; sender keeps a foreground Stop notification. */
public final class CastActivity extends Activity {
    private int bg=0xfff4f6fa,ink=0xff192131,card=0xffffffff,accent=0xffc73d12,muted=0xff586477,stroke=0xffdce1ea;
    private static final int REQUEST_CAPTURE=512,IMPORT_QR=513,CAMERA_PERMISSION=514;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService network=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"NearDrop Cast UI");t.setDaemon(true);return t;});
    private final AtomicReference<Bitmap> latest=new AtomicReference<>();
    private final AtomicInteger generation=new AtomicInteger();
    private volatile CastSession.Receiver receiver;
    private LinearLayout body;private ImageView preview,qr;private TextView status,code;private EditText input;
    private LinearLayout viewing,sharing;
    private Button watchTab,shareTab;
    private boolean showingShare, dark;
    private Spinner addresses;private Button watch,share,stop,copy,importQr,scan;
    private AlertDialog approval,scanner;
    private Dialog fullViewer;private ImageView fullPreview;private Button expand;
    private String lastServiceStatus="";
    private boolean viewer,requesting;
    private String pendingPair,pendingRequest;
    private final Runnable tick=new Runnable(){
        public void run(){
            if(!viewer){String value=CastCaptureService.status();if(!value.equals(lastServiceStatus)){status.setText(value);lastServiceStatus=value;}buttons(CastCaptureService.active()||requesting);}
            ui.postDelayed(this,300);
        }
    };
    @Override public void onCreate(Bundle saved){
        dark=getSharedPreferences("neardrop",MODE_PRIVATE).getBoolean("dark",false);
        if(dark){setTheme(getResources().getIdentifier("AppDark","style",getPackageName()));bg=0xff12151b;ink=0xfff4f6fa;card=0xff1e222b;accent=0xffff9876;muted=0xffb3bdcc;stroke=0xff393f4b;}
        super.onCreate(saved);getWindow().setStatusBarColor(bg);getWindow().setNavigationBarColor(bg);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(bg);
        root.setOnApplyWindowInsetsListener((v,insets)->{if(Build.VERSION.SDK_INT>=35){android.graphics.Insets s=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());root.setPadding(s.left,s.top,s.right,s.bottom);}return insets;});
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);root.addView(scroll,new LinearLayout.LayoutParams(-1,-1));body=new LinearLayout(this);body.setOrientation(1);body.setPadding(dp(20),dp(12),dp(20),dp(24));scroll.addView(body);
        LinearLayout header=new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        NearGraphic back=new NearGraphic(this,"back",ink);
        back.setContentDescription("Back");
        back.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        back.setFocusable(true);
        back.setPadding(dp(10),dp(10),dp(10),dp(10));
        back.setOnClickListener(v->finish());
        Motion.press(back);
        header.addView(back,new LinearLayout.LayoutParams(dp(48),dp(48)));
        header.addView(text("Cast screen",22,true));
        add(body,header,0);
        add(body,text("Share your screen over Wi-Fi. Audio and remote control stay off.",15,false),10);

        LinearLayout tabs=new LinearLayout(this);
        tabs.setBackground(box(dark?0xff292f39:0xffe6eaf0,0));
        tabs.setPadding(dp(4),dp(4),dp(4),dp(4));
        watchTab=button("Watch",false,()->selectMode(false));
        shareTab=button("Share",false,()->selectMode(true));
        tabs.addView(watchTab,new LinearLayout.LayoutParams(0,-2,1));
        tabs.addView(shareTab,new LinearLayout.LayoutParams(0,-2,1));
        add(body,tabs,22);
        status=text("Ready",15,true);
        status.setGravity(Gravity.CENTER);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);

        viewing=panel();
        add(viewing,text("Watch another device",20,true),0);
        add(viewing,text("Choose your local network, then enter the code on the sharing device.",15,false),6);
        addresses=new Spinner(this);
        addresses.setMinimumHeight(dp(48));
        add(viewing,addresses,12);
        watch=button("Create viewer code",true,this::startViewer);add(viewing,watch,9);
        qr=new ImageView(this);qr.setScaleType(ImageView.ScaleType.FIT_CENTER);qr.setContentDescription("One-time Cast QR code");qr.setVisibility(View.GONE);viewing.addView(qr,new LinearLayout.LayoutParams(-1,dp(184)));
        code=text("",32,true);code.setGravity(Gravity.CENTER);code.setLetterSpacing(.14f);code.setVisibility(View.GONE);code.setTextIsSelectable(true);add(viewing,code,4);
        copy=button("Copy Cast code",false,()->{if(code.length()>0)((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("NearDrop Cast",code.getText()));});copy.setVisibility(View.GONE);add(viewing,copy,5);
        add(body,viewing,12);
        preview=new ImageView(this);preview.setBackgroundColor(0xff201f1e);preview.setScaleType(ImageView.ScaleType.FIT_CENTER);preview.setContentDescription("Remote screen preview");preview.setVisibility(View.GONE);LinearLayout.LayoutParams pv=new LinearLayout.LayoutParams(-1,dp(320));pv.topMargin=dp(12);body.addView(preview,pv);expand=button("Full-screen viewer",false,this::fullScreen);expand.setVisibility(View.GONE);add(body,expand,6);
        sharing=panel();
        add(sharing,text("Share this phone",20,true),0);
        add(sharing,text("On the other device, open Cast and choose Watch. Enter its six digits below.",15,false),6);
        input=MobileUi.pin(this,ink,muted,bg,accent);
        add(sharing,input,16);
        share=button("Share my screen",true,this::requestCapture);
        add(sharing,share,12);
        importQr=button("Import QR",false,()->{
            Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i,IMPORT_QR);
        });
        scan=button("Scan QR",false,this::scanPermission);
        LinearLayout alternate=new LinearLayout(this);
        MobileUi.pair(alternate,scan,importQr);
        add(sharing,alternate,10);
        add(body,sharing,12);
        add(body,status,18);
        stop=button("Stop cast",false,this::stop);
        add(body,stop,12);
        selectMode(CastCaptureService.active());
        setContentView(root);Motion.enter(body);if(Build.VERSION.SDK_INT>=35)root.requestApplyInsets();buttons(CastCaptureService.active());
    }
    @Override protected void onResume(){super.onResume();
        if(!viewer){
            ArrayList<String> ips=new ArrayList<>();
            for(InetAddress a:CastSession.localAddresses())ips.add(a.getHostAddress());
            addresses.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,ips));
            addresses.setVisibility(ips.isEmpty()?View.GONE:View.VISIBLE);
            watch.setText(ips.isEmpty()?"Connect to Wi-Fi":"Create viewer code");
        }
        ui.removeCallbacks(tick);ui.post(tick);
    }
    @Override protected void onPause(){super.onPause();ui.removeCallbacks(tick);}
    // Viewing is foreground-only; capture service may continue with its visible Stop notification.
    @Override protected void onStop(){super.onStop();if(viewer)endViewer("Viewer closed");}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable box(int fill,int line){GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(14));if(line!=0)d.setStroke(dp(1),line);return d;}
    private LinearLayout panel(){LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(dp(18),dp(20),dp(18),dp(18));l.setBackground(box(card,0));return l;}
    private TextView text(String s,int size,boolean strong){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setLineSpacing(dp(3),1);t.setTextColor(strong?ink:muted);if(strong)t.setTypeface(Typeface.create(Typeface.DEFAULT,620,false));return t;}
    private Button button(String title,boolean primary,Runnable run){Button b=new Button(this);b.setAllCaps(false);b.setText(title);b.setTextSize(16);b.setTextColor(primary&&!dark?Color.WHITE:ink);if(primary&&dark)b.setTextColor(0xff271609);b.setLetterSpacing(0);b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(8),dp(10),dp(8),dp(10));b.setMinHeight(dp(52));b.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x22888888),box(primary?accent:bg,0),box(Color.WHITE,0)));Motion.press(b);b.setOnClickListener(v->run.run());return b;}
    private void add(LinearLayout l,View v,int gap){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(gap);l.addView(v,p);}
    private void selectMode(boolean sharingMode){
        boolean changed=showingShare!=sharingMode;
        showingShare=sharingMode;
        viewing.setVisibility(sharingMode?View.GONE:View.VISIBLE);
        sharing.setVisibility(sharingMode?View.VISIBLE:View.GONE);
        styleTab(watchTab,!sharingMode);
        styleTab(shareTab,sharingMode);
        if(changed)Motion.enter(sharingMode?sharing:viewing,sharingMode?1:-1);
    }

    private void styleTab(Button button,boolean chosen){
        button.setSelected(chosen);
        button.setTextColor(chosen?ink:muted);
        button.setBackground(box(chosen?card:Color.TRANSPARENT,0));
    }

    private void buttons(boolean busy){
        watchTab.setEnabled(!busy);
        shareTab.setEnabled(!busy);
        watch.setVisibility(busy?View.GONE:View.VISIBLE);
        share.setEnabled(!busy);
        importQr.setEnabled(!busy);
        scan.setEnabled(!busy);
        addresses.setEnabled(!busy);
        input.setEnabled(!busy);
        stop.setVisibility(busy?View.VISIBLE:View.GONE);
        status.setVisibility(busy || !"Ready".contentEquals(status.getText())?View.VISIBLE:View.GONE);
        if(showingShare)sharing.setVisibility(busy?View.GONE:View.VISIBLE);
    }
    private void startViewer(){
        if(CastCaptureService.active()||viewer)return;
        Object ip=addresses.getSelectedItem();if(ip==null){try{startActivity(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS));}catch(ActivityNotFoundException e){message("Connect to Wi-Fi or hotspot first.");}return;}
        final int token=generation.incrementAndGet();viewer=true;getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);buttons(true);status.setText("Preparing viewer…");
        network.execute(()->{
            try{
                CastSession.Receiver r=CastSession.listen(InetAddress.getByName(ip.toString()),new CastSession.Viewer(){
                    public boolean approve(String request)throws InterruptedException{
                        CompletableFuture<Boolean> result=new CompletableFuture<>();
                        runOnUiThread(()->{if(generation.get()!=token){result.complete(false);return;}
                            approval=new AlertDialog.Builder(CastActivity.this).setTitle("Accept screen cast?").setMessage("Compare this code with the sender: "+request+"\nAccept only if both devices match.")
                                .setPositiveButton("Accept",(d,w)->result.complete(true)).setNegativeButton("Decline",(d,w)->result.complete(false)).setOnCancelListener(d->result.complete(false)).show();
                        });
                        try{return result.get(75,TimeUnit.SECONDS);}catch(TimeoutException|ExecutionException e){return false;}
                        finally{result.complete(false);runOnUiThread(()->{if(approval!=null){approval.dismiss();approval=null;}});}
                    }
                    public void frame(byte[] jpeg)throws IOException{
                        int[] dims=CastSession.jpegDimensions(jpeg);BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
                        BitmapFactory.decodeByteArray(jpeg,0,jpeg.length,options);
                        if(options.outWidth!=dims[0]||options.outHeight!=dims[1]||!"image/jpeg".equals(options.outMimeType))throw new IOException("Invalid frame");
                        Bitmap b=BitmapFactory.decodeByteArray(jpeg,0,jpeg.length);
                        if(b==null)throw new IOException("Cannot decode frame");
                        if(generation.get()!=token){b.recycle();return;}
                        Bitmap old=latest.getAndSet(b);
                        if(old!=null)old.recycle();
                        else preview.postOnAnimation(()->{
                            Bitmap frame=latest.getAndSet(null);
                            if(frame==null)return;
                            if(!viewer){frame.recycle();return;}
                            preview.setImageBitmap(frame);
                            if(fullPreview!=null)fullPreview.setImageBitmap(frame);
                        });
                    }
                    public void status(String text){runOnUiThread(()->{if(generation.get()!=token)return;status.setText(text);if(text.startsWith("Connected")){viewing.setVisibility(View.GONE);code.setVisibility(View.GONE);code.setText("");qr.setVisibility(View.GONE);copy.setVisibility(View.GONE);preview.setVisibility(View.VISIBLE);expand.setVisibility(View.VISIBLE);}if(text.startsWith("Cast ended"))endViewer(text);});}
                });
                receiver=r;if(generation.get()!=token){r.close();receiver=null;return;}String value=CastSession.code(r.pairing());Bitmap matrix=qr(value);
                runOnUiThread(()->{if(generation.get()!=token){if(matrix!=null)matrix.recycle();return;}code.setText(r.pin());code.setVisibility(r.pin().isEmpty()?View.GONE:View.VISIBLE);if(matrix!=null){qr.setImageBitmap(matrix);qr.setVisibility(View.VISIBLE);}copy.setVisibility(r.pin().isEmpty()?View.GONE:View.VISIBLE);status.setText("Waiting for sender • expires in 5 minutes");});
            }catch(Exception e){runOnUiThread(()->{if(generation.get()==token)endViewer("Could not open Cast viewer");});}
        });
    }
    private void fullScreen(){
        if(!viewer||fullViewer!=null)return;
        Dialog dialog=new Dialog(this,android.R.style.Theme_Material_NoActionBar);fullViewer=dialog;
        LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setBackgroundColor(0xff201f1e);
        l.setOnApplyWindowInsetsListener((v,insets)->{if(Build.VERSION.SDK_INT>=30){android.graphics.Insets d=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());l.setPadding(d.left,d.top,d.right,d.bottom);}return insets;});
        fullPreview=new ImageView(this);fullPreview.setScaleType(ImageView.ScaleType.FIT_CENTER);fullPreview.setImageDrawable(preview.getDrawable());fullPreview.setContentDescription("Full screen remote display");
        l.addView(fullPreview,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout actions=new LinearLayout(this);actions.setPadding(dp(9),dp(4),dp(9),dp(7));
        Button back=button("Exit full screen",false,dialog::dismiss);Button end=button("Stop cast",true,()->endViewer("Viewer stopped"));
        actions.addView(back,new LinearLayout.LayoutParams(0,-2,1));LinearLayout.LayoutParams second=new LinearLayout.LayoutParams(0,-2,1);second.leftMargin=dp(6);actions.addView(end,second);l.addView(actions);
        dialog.setContentView(l);dialog.setOnDismissListener(d->{fullViewer=null;fullPreview=null;});dialog.show();
        if(dialog.getWindow()!=null){dialog.getWindow().setLayout(-1,-1);dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);dialog.getWindow().setStatusBarColor(0xff201f1e);dialog.getWindow().setNavigationBarColor(0xff201f1e);}l.requestApplyInsets();
    }
    private String scannedCast;
    private void useScanned(String value){
        selectMode(true);
        scannedCast=value;
        input.setText("");
        input.setHint("QR ready");
    }
    private void requestCapture(){
        if(viewer||requesting||CastCaptureService.active())return;
        String entered=input.getText().toString();
        if(entered.isEmpty()&&scannedCast!=null) pendingPair=scannedCast;
        else if(entered.matches("[0-9]{6}")) pendingPair=entered;
        else {message("Enter six digits or scan the viewer QR.");return;}
        scannedCast=null;
        input.setHint("000000");
        pendingRequest=CastSession.newRequestCode();requesting=true;buttons(true);
        try{MediaProjectionManager m=(MediaProjectionManager)getSystemService(MEDIA_PROJECTION_SERVICE);startActivityForResult(m.createScreenCaptureIntent(),REQUEST_CAPTURE);}
        catch(Exception e){requesting=false;pendingPair=null;buttons(false);message("Screen capture permission unavailable.");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==REQUEST_CAPTURE){
            requesting=false;
            if(result==RESULT_OK&&data!=null&&pendingPair!=null){try{CastCaptureService.begin(this,data,result,pendingPair,pendingRequest);input.setText("");}catch(Exception e){message("Could not start screen sharing.");}}
            else message("Screen sharing not permitted.");
            pendingPair=null;pendingRequest=null;buttons(CastCaptureService.active());
        }else if(request==IMPORT_QR&&result==RESULT_OK&&data!=null&&data.getData()!=null){
            final android.net.Uri uri=data.getData();
            network.execute(()->{try{
                BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
                try(InputStream in=getContentResolver().openInputStream(uri)){BitmapFactory.decodeStream(in,null,opts);}
                if(opts.outWidth<1||opts.outHeight<1)throw new IOException();
                opts.inSampleSize=1;while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>1800)opts.inSampleSize*=2;opts.inJustDecodeBounds=false;
                Bitmap b;try(InputStream in=getContentResolver().openInputStream(uri)){b=BitmapFactory.decodeStream(in,null,opts);}
                if(b==null)throw new IOException();int w=b.getWidth(),h=b.getHeight();int[] pixels=new int[w*h];b.getPixels(pixels,0,w,0,0,w,h);b.recycle();
                BinaryBitmap image=new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(w,h,pixels)));String val=new MultiFormatReader().decode(image).getText();CastSession.parse(val);runOnUiThread(()->useScanned(val));
            }catch(Exception e){runOnUiThread(()->message("No valid NearDrop Cast QR code in this image."));}});
        }
    }
    private void scanPermission(){
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA_PERMISSION);return;}showScanner();
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(request,permissions,grants);
        if(request==CAMERA_PERMISSION){if(grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED)showScanner();else message("Camera denied. Paste or import the Cast QR instead.");}
    }
    private void showScanner(){
        if(isFinishing()||viewer||CastCaptureService.active())return;
        ScanSurface surface=new ScanSurface(this);
        scanner=new AlertDialog.Builder(this).setTitle("Scan NearDrop Cast QR").setView(surface).setNegativeButton("Cancel",null).create();
        surface.result=value->{if(scanner!=null)scanner.dismiss();useScanned(value);};
        scanner.setOnDismissListener(d->{surface.release();scanner=null;});scanner.show();
    }
    private class ScanSurface extends SurfaceView implements SurfaceHolder.Callback,Camera.PreviewCallback{
        Camera camera;java.util.function.Consumer<String> result;final AtomicBoolean busy=new AtomicBoolean(),closed=new AtomicBoolean();
        final ExecutorService decoder=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"NearDrop Cast QR");t.setDaemon(true);return t;});
        ScanSurface(Context c){super(c);setLayoutParams(new LinearLayout.LayoutParams(-1,dp(300)));getHolder().addCallback(this);}
        public void surfaceCreated(SurfaceHolder h){
            try{camera=Camera.open();Camera.Parameters p=camera.getParameters();List<String> focus=p.getSupportedFocusModes();
                if(focus!=null&&focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
                p.setPreviewFormat(ImageFormat.NV21);Camera.Size best=null;
                for(Camera.Size size:p.getSupportedPreviewSizes())if(size.width<=1280&&size.height<=960&&(best==null||size.width*size.height>best.width*best.height))best=size;
                if(best!=null)p.setPreviewSize(best.width,best.height);
                camera.setParameters(p);camera.setDisplayOrientation(90);camera.setPreviewDisplay(h);camera.setPreviewCallback(this);camera.startPreview();
            }catch(Exception e){release();runOnUiThread(()->{if(scanner!=null)scanner.dismiss();message("Camera unavailable. Paste the Cast code.");});}
        }
        public void surfaceChanged(SurfaceHolder h,int f,int w,int t){}
        public void surfaceDestroyed(SurfaceHolder h){release();}
        public void onPreviewFrame(byte[] data,Camera cam){
            if(closed.get()||!busy.compareAndSet(false,true))return;
            try{Camera.Size size=cam.getParameters().getPreviewSize();final int w=size.width,h=size.height;final byte[] snapshot=data.clone();
                decoder.submit(()->{try{
                    MultiFormatReader decoder=new MultiFormatReader();Map<DecodeHintType,Object> hints=new EnumMap<>(DecodeHintType.class);
                    hints.put(DecodeHintType.POSSIBLE_FORMATS,Collections.singletonList(BarcodeFormat.QR_CODE));hints.put(DecodeHintType.TRY_HARDER,true);
                    String value=decoder.decode(new BinaryBitmap(new HybridBinarizer(new PlanarYUVLuminanceSource(snapshot,w,h,0,0,w,h,false))),hints).getText();
                    CastSession.parse(value);if(closed.compareAndSet(false,true))runOnUiThread(()->{if(scanner!=null&&result!=null)result.accept(value);});
                }catch(Exception ignored){}finally{busy.set(false);}});
            }catch(Exception ignored){busy.set(false);}
        }
        void release(){closed.set(true);if(camera!=null){try{camera.setPreviewCallback(null);camera.stopPreview();}catch(Exception ignored){}camera.release();camera=null;}decoder.shutdownNow();}
    }
    private static Bitmap qr(String value){try{BitMatrix m=new QRCodeWriter().encode(value,BarcodeFormat.QR_CODE,512,512);Bitmap b=Bitmap.createBitmap(512,512,Bitmap.Config.ARGB_8888);int[] pixels=new int[512*512];for(int y=0;y<512;y++)for(int x=0;x<512;x++)pixels[y*512+x]=m.get(x,y)?Color.BLACK:Color.WHITE;b.setPixels(pixels,0,512,0,0,512,512);return b;}catch(Exception e){return null;}}
    private void message(String text){new AlertDialog.Builder(this).setMessage(text).setPositiveButton("OK",null).show();}
    private void stop(){if(viewer)endViewer("Viewer stopped");CastCaptureService.stop(this);requesting=false;pendingPair=null;buttons(false);}
    private void endViewer(String reason){
        generation.incrementAndGet();viewer=false;viewing.setVisibility(View.VISIBLE);getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);CastSession.Receiver r=receiver;if(r!=null)r.close();receiver=null;
        if(approval!=null){approval.dismiss();approval=null;}Bitmap b=latest.getAndSet(null);if(b!=null)b.recycle();
        if(fullViewer!=null){fullViewer.dismiss();fullViewer=null;fullPreview=null;}expand.setVisibility(View.GONE);preview.setImageDrawable(null);preview.setVisibility(View.GONE);qr.setImageDrawable(null);qr.setVisibility(View.GONE);code.setVisibility(View.GONE);code.setText("");copy.setVisibility(View.GONE);status.setText(reason);buttons(CastCaptureService.active());
    }
    @Override protected void onDestroy(){ui.removeCallbacks(tick);if(viewer)endViewer("Viewer closed");if(scanner!=null)scanner.dismiss();network.shutdownNow();super.onDestroy();}
}
