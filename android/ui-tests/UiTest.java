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
 int switches(View v){
    if(v instanceof Switch)return 1;
    int n=0;
    if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)n+=switches(g.getChildAt(i));
    return n;
 }
 void render(View v,String name)throws Exception{
    org.robolectric.shadows.ShadowLooper.shadowMainLooper().idleFor(400,TimeUnit.MILLISECONDS);
    int w=RuntimeEnvironment.getApplication().getResources().getConfiguration().screenWidthDp;
    int h=w==320?680:820;
    v.measure(View.MeasureSpec.makeMeasureSpec(w,1073741824),View.MeasureSpec.makeMeasureSpec(h,1073741824));
    v.layout(0,0,w,h);
    Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
    v.draw(new Canvas(b));
    try(FileOutputStream out=new FileOutputStream(prefix+name+".png")){b.compress(Bitmap.CompressFormat.PNG,100,out);}
    if(name.equals("invite")||name.equals("sync")){
        int[] rgb=new int[w*h];b.getPixels(rgb,0,w,0,0,w,h);
        var src=new com.google.zxing.RGBLuminanceSource(w,h,rgb);
        var bits=new com.google.zxing.BinaryBitmap(new com.google.zxing.common.HybridBinarizer(src));
        Assert.assertEquals("NDS1|192.0.2.1|12345|"+"0".repeat(64)+"|042618",new com.google.zxing.qrcode.QRCodeReader().decode(bits).getText());
    }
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
    Assert.assertNotNull(label(root,"Browse files"));
    Assert.assertNotNull(label(root,"Sync clipboard"));
    Assert.assertNull(label(root,"Find nearby receivers"));
    Assert.assertNull(label(root,"Ready to share"));
    ((View)label(root,"Browse files").getParent().getParent()).performClick();
    var intent=Shadows.shadowOf(a).getNextStartedActivityForResult().intent;
    Assert.assertEquals(android.content.Intent.ACTION_OPEN_DOCUMENT,intent.getAction());
    Assert.assertTrue(intent.getBooleanExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE,false));
    Method add=MainActivity.class.getDeclaredMethod("addStaged",File.class,String.class);
    add.setAccessible(true);
    File sample=File.createTempFile("preview",".txt",a.getCacheDir());
    try(FileOutputStream stream=new FileOutputStream(sample)){stream.write(new byte[4096]);}
    add.invoke(a,sample,"Travel notes.txt");
    Field status=MainActivity.class.getDeclaredField("transferStatus");status.setAccessible(true);status.set(a,"Ready to send");
    go(a,"showActive");render(root,"selection");
    Assert.assertNull(label(root,"Ready to share"));
    label(root,"Show QR and code").performClick();
    Field screen=MainActivity.class.getDeclaredField("screen");screen.setAccessible(true);
    Assert.assertEquals("invite",screen.get(a));
    go(a,"endInvite");
    Field body=MainActivity.class.getDeclaredField("body");body.setAccessible(true);
    LinearLayout panel=(LinearLayout)((LinearLayout)body.get(a)).getChildAt(0);
    Method draw=MainActivity.class.getDeclaredMethod("renderInvitation",LinearLayout.class,Bitmap.class,String.class,boolean.class);
    draw.setAccessible(true);
    // Offline example with a documentation-only IP, never a live invitation.
    var matrix=new com.google.zxing.qrcode.QRCodeWriter().encode("NDS1|192.0.2.1|12345|"+"0".repeat(64)+"|042618",com.google.zxing.BarcodeFormat.QR_CODE,640,640);
    Bitmap qr=Bitmap.createBitmap(640,640,Bitmap.Config.ARGB_8888);
    int[] pixels=new int[640*640];
    for(int i=0;i<pixels.length;i++)pixels[i]=matrix.get(i%640,i/640)?Color.BLACK:Color.WHITE;
    qr.setPixels(pixels,0,640,0,0,640,640);
    draw.invoke(a,panel,qr,"042618",false);render(root,"invite");
    Assert.assertNotNull(label(root,"042618"));
    a.onBackPressed();Assert.assertNotNull(label(root,"Show QR and code"));
    go(a,"discardPending");go(a,"showSend");
    ((View)label(root,"Sync clipboard").getParent().getParent()).performClick();
    Assert.assertEquals("send",screen.get(a));
    Assert.assertNull(label(root,"042618"));
    Assert.assertNotNull(label(root,"Scan the QR on your Windows PC"));
    a.onBackPressed();go(a,"chooseNetwork");render(root,"receive");
    Assert.assertNotNull(label(root,"Scan QR"));Assert.assertNotNull(label(root,"Enter code"));
    Assert.assertNull(label(root,"Stop receiving"));
    ((View)label(root,"Enter code").getParent().getParent()).performClick();
    Dialog code=org.robolectric.shadows.ShadowDialog.getLatestDialog();
    Assert.assertNotNull(label(code.getWindow().getDecorView(),"Connect"));
    code.dismiss();
    a.onBackPressed();Assert.assertEquals("home",screen.get(a));
    Field linked=MainActivity.class.getDeclaredField("link");linked.setAccessible(true);
    var link=new com.ak.neardrop.core.ClipLink(new com.ak.neardrop.core.ClipLink.Adapter(){
        public com.ak.neardrop.core.ClipLink.Item read(){return null;}
        public void write(com.ak.neardrop.core.ClipLink.Item item){}
    });
    linked.set(a,link);go(a,"showSettings");a.onBackPressed();
    Assert.assertSame(link,linked.get(a));Assert.assertFalse(link.stopped.get());
    Assert.assertNotNull(label(root,"Clipboard linked  •  Disconnect"));
    go(a,"disconnect");Assert.assertTrue(link.stopped.get());
    Field receiving=MainActivity.class.getDeclaredField("receivingWanted");receiving.setAccessible(true);
    receiving.set(a,true);go(a,"showRecent");a.onBackPressed();
    Assert.assertTrue(receiving.getBoolean(a));Assert.assertEquals("home",screen.get(a));
    receiving.set(a,false);
    go(a,"showRecent");render(root,"history");
    go(a,"showSettings");render(root,"settings");
    Assert.assertEquals(3,switches(root));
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
    Assert.assertEquals("invite",screen.get(a));
    Method apply=MainActivity.class.getDeclaredMethod("applyPair",String.class);apply.setAccessible(true);
    apply.invoke(a,new com.ak.neardrop.core.Pairing("192.168.0.7",12455,"1".repeat(64),"2".repeat(64)).encode());
    Assert.assertNotNull(label(root,"Test message"));
    label(root,"Review and send").performClick();
    Dialog review=org.robolectric.shadows.ShadowDialog.getLatestDialog();
    Assert.assertNotNull(label(review.getWindow().getDecorView(),"Send text"));
    review.dismiss();
    go(a,"sendEnded");
    Field peer=MainActivity.class.getDeclaredField("peer");peer.setAccessible(true);
    Assert.assertNull("Finished file batch must release its pairing",peer.get(a));
 }}
