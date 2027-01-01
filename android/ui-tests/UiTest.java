package com.ak.neardrop;
import android.graphics.*;
import android.app.*;
import android.view.*;
import android.widget.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import java.io.*;
import java.lang.reflect.*;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w384dp-h820dp-mdpi",application=Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class UiTest{
 void render(View v,String name)throws Exception{
    org.robolectric.shadows.ShadowLooper.shadowMainLooper().idleFor(400,TimeUnit.MILLISECONDS);
    int w=RuntimeEnvironment.getApplication().getResources().getConfiguration().screenWidthDp;
    int h=w==320?680:820;
    v.measure(View.MeasureSpec.makeMeasureSpec(w,1073741824),View.MeasureSpec.makeMeasureSpec(h,1073741824));
    v.layout(0,0,w,h);
    Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
    v.draw(new Canvas(b));
    try(FileOutputStream out=new FileOutputStream(prefix+name+".png")){b.compress(Bitmap.CompressFormat.PNG,100,out);}
    System.out.println("Rendered "+name);
 }
 void go(Activity a,String method)throws Exception{
    Method m=MainActivity.class.getDeclaredMethod(method);m.setAccessible(true);m.invoke(a);
 }
 View label(View v,String value){
    if(v instanceof TextView && value.contentEquals(((TextView)v).getText()))return v;
    if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++){
       View child=label(g.getChildAt(i),value);
       if(child!=null)return child;
    }
    return null;
 }
 String prefix;
 @Test public void dark()throws Exception{prefix="";check(true);}
 @Test @Config(qualifiers="w320dp-h680dp-mdpi") public void small()throws Exception{prefix="light-";check(false);}
 void check(boolean night)throws Exception{
    RuntimeEnvironment.getApplication().getSharedPreferences("neardrop",0).edit().putBoolean("dark",night).commit();
    MainActivity a=Robolectric.buildActivity(MainActivity.class).setup().get();
    View root=a.findViewById(android.R.id.content);
    render(root,"home");
    go(a,"showSend");render(root,"send");
    Method apply=MainActivity.class.getDeclaredMethod("applyPair",String.class);apply.setAccessible(true);
    apply.invoke(a,new com.ak.neardrop.core.Pairing("192.168.0.7",12455,"1".repeat(64),"2".repeat(64)).encode());
    render(root,"paired");
    go(a,"browseFiles");
    Dialog library=org.robolectric.shadows.ShadowDialog.getLatestDialog();
    render(library.getWindow().getDecorView(),"browser");
    Assert.assertNotNull(label(library.getWindow().getDecorView(),"Browse device"));
    library.dismiss();go(a,"clearRecipients");
    Method receive=MainActivity.class.getDeclaredMethod("showReceive",com.ak.neardrop.core.Pairing.class);receive.setAccessible(true);
    receive.invoke(a,new com.ak.neardrop.core.Pairing("192.168.0.7",12455,"1".repeat(64),"2".repeat(64)));render(root,"receive"); Assert.assertNotNull(label(root,"Scan sender QR"));
    go(a,"showRecent");render(root,"history");
    go(a,"showSettings");render(root,"settings");
    Assert.assertNotNull(label(root,"Check stable releases at startup"));
    View keep=label(root,"Keep synced text");Assert.assertNotNull(keep);keep.performClick();
    go(a,"showHome");
    Assert.assertNotNull(label(root,"Clipboard history"));
    go(a,"showClips");Assert.assertNotNull(label(root,"No synced text yet"));
    render(root,"snippets");
    go(a,"showSettings");label(root,"Keep synced text").performClick();
    go(a,"checkNetwork");render(root,"network");
    go(a,"showHome");
    Method m=MainActivity.class.getDeclaredMethod("clipboardDialog",String.class);m.setAccessible(true);m.invoke(a,"Test message");
    Dialog dlg=org.robolectric.shadows.ShadowDialog.getLatestDialog();
    render(dlg.getWindow().getDecorView(),"clip");
    label(dlg.getWindow().getDecorView(),"Continue").performClick();
    Assert.assertNotNull(label(root,"Find nearby receivers"));
    apply.invoke(a,new com.ak.neardrop.core.Pairing("192.168.0.7",12455,"1".repeat(64),"2".repeat(64)).encode());
    Assert.assertNotNull(label(root,"Test message"));
    label(root,"Review and send").performClick();
    Dialog review=org.robolectric.shadows.ShadowDialog.getLatestDialog();
    Assert.assertNotNull(label(review.getWindow().getDecorView(),"Send text"));
    review.dismiss();
 }}
