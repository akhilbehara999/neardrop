package com.ak.neardrop;
import android.app.*;
import android.content.*;
import android.os.*;
/** User-started foreground session supporting screen lock and app switching.
 * Force-closing or process death stops the session; durable staging can be resumed after fresh pairing.
 */
public final class TransferService extends Service {
    private static final String CHANNEL="neardrop.transfer", ACT_STOP="com.ak.neardrop.STOP_TRANSFER";
    static volatile Runnable stopCallback;
    private PowerManager.WakeLock wakeLock;
    private static volatile Notification.Builder notification;
    private static long updated;
    static synchronized void progress(Context c,long bytes,long total,long rate){
        Notification.Builder b=notification;long now=SystemClock.elapsedRealtime();
        if(b==null||total<=0||bytes<total&&now-updated<500)return;
        updated=now;int n=(int)Math.min(100,100d*bytes/total);
        String eta=rate>0&&bytes<total?" • "+Math.max(1,(total-bytes)/rate)+"s left":"";
        try{c.getSystemService(NotificationManager.class).notify(302,b.setProgress(100,n,false).setContentText(n+"% transferred"+eta).build());}catch(SecurityException ignored){}
    }
    static void begin(Context c,String detail){Intent i=new Intent(c,TransferService.class);i.putExtra("detail",detail);c.startForegroundService(i);}
    static void finish(Context c){c.stopService(new Intent(c,TransferService.class));}
    @Override public void onCreate(){super.onCreate();NotificationManager nm=getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel(CHANNEL,"NearDrop transfers",NotificationManager.IMPORTANCE_LOW));}
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(i!=null&&ACT_STOP.equals(i.getAction())){pauseAndStop();return START_NOT_STICKY;}
        String detail=i==null?"Local transfer in progress":i.getStringExtra("detail");
        Intent open=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPI=PendingIntent.getActivity(this,303,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Intent stop=new Intent(this,TransferService.class).setAction(ACT_STOP);
        PendingIntent stopPI=PendingIntent.getService(this,304,stop,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        notification=new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_upload).setContentTitle("NearDrop • local transfer").setContentText(detail).setContentIntent(openPI).setOnlyAlertOnce(true).setOngoing(true).addAction(new Notification.Action.Builder(null,"Pause or stop",stopPI).build());
        startForeground(302,notification.build());
        if(wakeLock==null){PowerManager pm=getSystemService(PowerManager.class);if(pm!=null){wakeLock=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"NearDrop:Transfer");wakeLock.setReferenceCounted(false);wakeLock.acquire(6L*60*60*1000);}}
        return START_NOT_STICKY;
    }
    @Override public void onTimeout(int startId,int fgsType){pauseAndStop();}
    private void pauseAndStop(){Runnable r=stopCallback;if(r!=null)r.run();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}
    @Override public void onDestroy(){notification=null;if(wakeLock!=null&&wakeLock.isHeld())wakeLock.release();super.onDestroy();}
    @Override public IBinder onBind(Intent i){return null;}
}
