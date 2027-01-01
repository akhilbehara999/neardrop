package com.ak.neardrop;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.*;
import android.hardware.display.*;
import android.media.*;
import android.media.projection.*;
import android.os.*;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import com.ak.neardrop.core.CastSession;

/** Explicit, OS-permitted, stop-on-task-dismiss screen capture. No audio or remote input. */
public final class CastCaptureService extends Service {
    private static final String CHANNEL="neardrop.cast", ACTION_STOP="com.ak.neardrop.STOP_CAST";
    private static volatile boolean active;
    private static volatile String status="Ready";
    static boolean active(){return active;}
    static String status(){return status;}
    static void begin(Context context,Intent permission,int resultCode,String code,String request){
        if(active)throw new IllegalStateException("A Cast session is already active");
        active=true;status="Waiting for viewer • code "+request;
        try{context.startForegroundService(new Intent(context,CastCaptureService.class).putExtra("permission",permission).putExtra("result",resultCode).putExtra("code",code).putExtra("request",request));}
        catch(RuntimeException e){active=false;status="Could not start screen capture";throw e;}
    }
    static void stop(Context context){active=false;context.stopService(new Intent(context,CastCaptureService.class));}
    private volatile boolean running;
    private volatile CastSession.Sender sender;
    private HandlerThread captureThread;private Handler capture;
    private MediaProjection projection;private VirtualDisplay virtual;private ImageReader reader;
    private int width,height,dpi;
    private final AtomicReference<byte[]> latest=new AtomicReference<>();
    private Thread network;
    private long lastFrame;
    private int[] argb;private byte[] rgba;private Bitmap encoderBitmap;
    private boolean screenReceiverRegistered;
    private final BroadcastReceiver screenOff=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){if(Intent.ACTION_SCREEN_OFF.equals(i.getAction()))end("Screen locked • Cast ended");}};
    private volatile boolean ending;
    private final Handler main=new Handler(Looper.getMainLooper());
    @Override public void onCreate(){super.onCreate();getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL,"NearDrop screen casting",NotificationManager.IMPORTANCE_LOW));}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent==null||ACTION_STOP.equals(intent.getAction())){end("Cast ended");return START_NOT_STICKY;}
        if(running){return START_NOT_STICKY;}if(!active){stopSelf();return START_NOT_STICKY;}
        try{
            Intent open=new Intent(this,CastActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_NEW_TASK);
            PendingIntent openPI=PendingIntent.getActivity(this,704,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            PendingIntent stopPI=PendingIntent.getService(this,705,new Intent(this,CastCaptureService.class).setAction(ACTION_STOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            Notification n=new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle("NearDrop • screen casting").setContentText("Your screen may be shared. Tap Stop to end.")
                .setOngoing(true).setContentIntent(openPI).addAction(new Notification.Action.Builder(null,"Stop",stopPI).build()).build();
            if(Build.VERSION.SDK_INT>=29)startForeground(707,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);else startForeground(707,n);
            Intent permission=intent.getParcelableExtra("permission");if(permission==null||intent.getIntExtra("result",0)!=Activity.RESULT_OK)throw new SecurityException("Screen capture not authorized");
            MediaProjectionManager manager=(MediaProjectionManager)getSystemService(MEDIA_PROJECTION_SERVICE);
            projection=manager.getMediaProjection(Activity.RESULT_OK,permission);if(projection==null)throw new SecurityException("Screen capture not authorized");
            captureThread=new HandlerThread("NearDrop Cast encoder");captureThread.start();capture=new Handler(captureThread.getLooper());
            projection.registerCallback(new MediaProjection.Callback(){
                @Override public void onStop(){main.post(()->end("Screen sharing stopped by Android"));}
                @Override public void onCapturedContentResize(int w,int h){if(running&&virtual!=null){try{resize(w,h,false);}catch(Exception e){main.post(()->end("Display capture size changed"));}}}
            },capture);
            running=true;active=true;if(Build.VERSION.SDK_INT>=33)registerReceiver(screenOff,new IntentFilter(Intent.ACTION_SCREEN_OFF),Context.RECEIVER_NOT_EXPORTED);else registerReceiver(screenOff,new IntentFilter(Intent.ACTION_SCREEN_OFF));screenReceiverRegistered=true;String pair=intent.getStringExtra("code"),request=intent.getStringExtra("request");
            network=new Thread(()->stream(pair,request),"NearDrop Cast network");network.setDaemon(true);network.start();
        }catch(Exception e){end("Could not start the permitted screen capture.");}
        return START_NOT_STICKY;
    }
    private void stream(String value,String request){
        try(CastSession.Sender s=new CastSession.Sender(CastSession.resolve(value,request),request)){
            sender=s;if(!running)return;s.connect();if(!running)return;
            CountDownLatch ready=new CountDownLatch(1);capture.post(()->{try{
                if(running){int[] size=displaySize();resize(size[0],size[1],true);}
            }catch(Exception e){running=false;main.post(()->end("Screen capture unavailable"));}finally{ready.countDown();}});
            if(!ready.await(10,TimeUnit.SECONDS)||!running)throw new IOException("Capture not available");
            status="Sharing screen • Stop ends sharing";
            while(running&&s.active()){
                long start=SystemClock.elapsedRealtime();byte[] b=latest.getAndSet(null);
                s.sendFrame(b);
                long delay=CastSession.FRAME_INTERVAL_MS-(SystemClock.elapsedRealtime()-start);
                if(delay>0)Thread.sleep(delay);
            }
            if(running)main.post(()->end("Viewer disconnected"));
        }catch(Exception e){if(running)main.post(()->end("Cast ended • viewer did not accept or local connection failed"));}
        finally{sender=null;}
    }
    private int[] displaySize(){
        WindowManager wm=(WindowManager)getSystemService(WINDOW_SERVICE);
        DisplayMetrics metrics=new DisplayMetrics();wm.getDefaultDisplay().getRealMetrics(metrics);dpi=Math.max(1,metrics.densityDpi);
        if(Build.VERSION.SDK_INT>=30){Rect b=wm.getMaximumWindowMetrics().getBounds();return new int[]{b.width(),b.height()};}
        return new int[]{metrics.widthPixels,metrics.heightPixels};
    }
    /** Must be called on the capture handler. Create virtual display once per grant. */
    private void resize(int naturalWidth,int naturalHeight,boolean first)throws Exception{
        if(!running||naturalWidth<=0||naturalHeight<=0)return;
        double scale=Math.min(1d,(double)CastSession.MAX_EDGE/Math.max(naturalWidth,naturalHeight));
        int w=Math.max(1,(int)(naturalWidth*scale)),h=Math.max(1,(int)(naturalHeight*scale));
        if(!first&&w==width&&h==height)return;
        ImageReader next=ImageReader.newInstance(w,h,PixelFormat.RGBA_8888,2);
        next.setOnImageAvailableListener(x->encodeLatest(x,w,h),capture);
        try{
            if(first){virtual=projection.createVirtualDisplay("NearDrop Cast",w,h,dpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,next.getSurface(),null,capture);if(virtual==null)throw new IOException("Display capture unavailable");}
            else{virtual.resize(w,h,dpi);virtual.setSurface(next.getSurface());}
            ImageReader old=reader;reader=next;width=w;height=h;latest.set(null);if(old!=null){old.setOnImageAvailableListener(null,null);old.close();}
        }catch(Exception e){next.close();throw e;}
    }
    private void encodeLatest(ImageReader source,int w,int h){
        try(Image image=source.acquireLatestImage()){
            if(image==null||source!=reader||!running)return;
            long now=SystemClock.elapsedRealtime();if(now-lastFrame<CastSession.FRAME_INTERVAL_MS)return;lastFrame=now;
            Image.Plane p=image.getPlanes()[0];ByteBuffer b=p.getBuffer();int pixel=p.getPixelStride(),stride=p.getRowStride();
            if(pixel!=4||stride<w*4||b.remaining()<(h-1L)*stride+w*4)return;
            // Read only actual pixels; row padding may include unallocated bytes.
            if(argb==null||argb.length!=w*h)argb=new int[w*h];if(rgba==null||rgba.length<w*4)rgba=new byte[w*4];int base=b.position();
            for(int y=0;y<h;y++){b.position(base+y*stride);b.get(rgba,0,w*4);for(int x=0;x<w;x++){int i=x*4;argb[y*w+x]=0xff000000|((rgba[i]&255)<<16)|((rgba[i+1]&255)<<8)|(rgba[i+2]&255);}}
            if(encoderBitmap==null||encoderBitmap.getWidth()!=w||encoderBitmap.getHeight()!=h){if(encoderBitmap!=null)encoderBitmap.recycle();encoderBitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);}
            encoderBitmap.setPixels(argb,0,w,0,0,w,h);
            ByteArrayOutputStream data=new ByteArrayOutputStream();boolean ok=encoderBitmap.compress(Bitmap.CompressFormat.JPEG,62,data);if(ok){byte[] frame=data.toByteArray();CastSession.jpegDimensions(frame);latest.set(frame);}
        }catch(Exception e){if(running)main.post(()->end("Capture interrupted"));}
    }
    @Override public void onConfigurationChanged(Configuration c){
        super.onConfigurationChanged(c);if(Build.VERSION.SDK_INT<34&&capture!=null&&running)capture.post(()->{try{if(virtual!=null){int[] s=displaySize();resize(s[0],s[1],false);}}catch(Exception e){main.post(()->end("Display capture size changed"));}});
    }
    private void end(String why){if(ending)return;ending=true;running=false;active=false;status=why;CastSession.Sender s=sender;if(s!=null)s.close();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}
    @Override public void onDestroy(){
        running=false;active=false;ending=true;CastSession.Sender s=sender;if(s!=null)s.close();if(network!=null)network.interrupt();
        latest.set(null);if(screenReceiverRegistered){unregisterReceiver(screenOff);screenReceiverRegistered=false;}if(capture!=null){capture.post(()->{if(encoderBitmap!=null){encoderBitmap.recycle();encoderBitmap=null;}if(virtual!=null)virtual.release();if(reader!=null)reader.close();if(projection!=null)projection.stop();captureThread.quitSafely();});}
        else if(projection!=null)projection.stop();
        if(status.startsWith("Sharing")||status.startsWith("Waiting"))status="Cast ended";
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent i){return null;}
}
