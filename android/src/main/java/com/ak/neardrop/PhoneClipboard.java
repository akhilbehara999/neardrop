package com.ak.neardrop;

import android.app.KeyguardManager;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.text.Html;
import android.text.Spanned;
import com.ak.neardrop.core.ClipLink;
import java.io.*;

final class PhoneClipboard implements ClipLink.Adapter {
    private final MainActivity screen;
    private final ClipboardManager clipboard;
    private final Runnable finished;
    private long stamp=-1;
    private ClipLink.Item cached;

    PhoneClipboard(MainActivity screen,Runnable finished){
        this.screen=screen;this.finished=finished;
        clipboard=screen.getSystemService(ClipboardManager.class);
    }
    public boolean available(){
        return screen.clipboardForeground()
            &&!screen.getSystemService(KeyguardManager.class).isDeviceLocked();
    }
    private void check()throws IOException{
        for(int i=0;i<12&&!screen.hasWindowFocus();i++)android.os.SystemClock.sleep(50);
        if(!available())
            throw new ClipLink.Unavailable();
    }
    public ClipLink.Item read()throws Exception{
        try{return readCurrent();}
        catch(SecurityException|FileNotFoundException transientGrant){stamp=-1;throw new ClipLink.Unavailable();}
    }
    private ClipLink.Item readCurrent()throws Exception{
        check();
        ClipDescription desc=clipboard.getPrimaryClipDescription();
        if(desc==null){check();return null;}
        if(desc.getExtras()!=null&&desc.getExtras().getBoolean("android.content.extra.IS_SENSITIVE"))return null;
        if(stamp==desc.getTimestamp()&&stamp>0)return cached;
        ClipData clip=clipboard.getPrimaryClip();
        if(clip==null){check();throw new ClipLink.Unavailable();}
        if(clip.getItemCount()!=1)return null;
        desc=clip.getDescription();
        if(desc.getExtras()!=null&&desc.getExtras().getBoolean("android.content.extra.IS_SENSITIVE"))return null;
        stamp=desc.getTimestamp();cached=null;
        ClipData.Item item=clip.getItemAt(0);
        Uri uri=item.getUri();
        if(uri!=null&&"content".equals(uri.getScheme())&&desc.hasMimeType("image/*")){
            ContentResolver resolver=screen.getContentResolver();
            BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
            try(InputStream in=resolver.openInputStream(uri)){BitmapFactory.decodeStream(in,null,o);}
            if(o.outWidth<=0||o.outHeight<=0||o.outWidth>16384||o.outHeight>16384)return null;
            o.inSampleSize=1;o.inJustDecodeBounds=false;
            while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>1024)o.inSampleSize*=2;
            try(InputStream in=resolver.openInputStream(uri)){
                Bitmap bitmap=BitmapFactory.decodeStream(in,null,o);
                if(bitmap==null)return null;
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                bitmap.compress(Bitmap.CompressFormat.PNG,100,bytes);bitmap.recycle();
                cached=ClipLink.Item.image(bytes.toByteArray());
            }
        }else if(item.getText()!=null){
            CharSequence text=item.getText();
            String html=item.getHtmlText();
            if(html==null&&text instanceof Spanned)html=Html.toHtml((Spanned)text,0);
            cached=ClipLink.Item.text(text.toString(),html);
        }
        return cached;
    }
    public void write(ClipLink.Item item)throws Exception{
        check();
        ClipData clip;
        if(item.png!=null){
            File temp=File.createTempFile("clip-",".png",screen.getCacheDir());
            try(FileOutputStream out=new FileOutputStream(temp)){out.write(item.png);}
            clip=ClipData.newUri(screen.getContentResolver(),"NearDrop",ReceivedProvider.uri(screen,".clip/"+temp.getName()));
        }else if(!item.html.isEmpty()){
            clip=ClipData.newHtmlText("NearDrop",Html.fromHtml(item.html,Html.FROM_HTML_MODE_COMPACT),item.html);
        }else clip=ClipData.newPlainText("NearDrop",item.text);
        check();clipboard.setPrimaryClip(clip);stamp=-1;
    }
    public void ended(){screen.runOnUiThread(finished);}
}
