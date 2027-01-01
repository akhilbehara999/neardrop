package com.ak.neardrop;
import android.service.quicksettings.TileService;
import android.app.PendingIntent;
import android.os.Build;
import android.content.Intent;

public final class QuickTile extends TileService {
    @Override public void onClick(){
        Runnable launch=()->{
            Intent i=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);
            // Use a private in-process marker rather than trusting an exported activity's extras.
            MainActivity.tileTime=android.os.SystemClock.elapsedRealtime();
            if(Build.VERSION.SDK_INT>=34)startActivityAndCollapse(PendingIntent.getActivity(this,81,i,PendingIntent.FLAG_IMMUTABLE));
            else startActivityAndCollapse(i);
        };
        if(isLocked())unlockAndRun(launch);else launch.run();
    }
}
