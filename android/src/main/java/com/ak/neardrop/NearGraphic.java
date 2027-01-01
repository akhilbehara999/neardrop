package com.ak.neardrop;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Lightweight vector artwork; scales with the physical view, no bitmap assets. */
final class NearGraphic extends View {
    static final int INK=0xff20211f, ORANGE=0xfff04e28;
    private Bitmap brand;
    private final String type;
    private final int color;
    private final boolean dark;
    private final Paint p=new Paint(3);
    private float completion;
    private String percent="0%", rate="Waiting";
    NearGraphic(Context c,String type,int color){super(c);this.type=type;this.color=color;this.dark=c.getSharedPreferences("neardrop",0).getBoolean("dark",false);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);if(type.equals("logo")){int id=c.getResources().getIdentifier("near_mark","drawable",c.getPackageName());if(id!=0)brand=BitmapFactory.decodeResource(c.getResources(),id);}}
    void progress(float f,String percent,String rate){this.completion=Math.max(0,Math.min(1,f));this.percent=percent;this.rate=rate;invalidate();}
    private void paint(int c,float width){p.setColor(c);p.setStrokeWidth(width);p.setStyle(width>0?Paint.Style.STROKE:Paint.Style.FILL);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);}
    private void line(Canvas c,float x1,float y1,float x2,float y2,int col,float w){paint(col,w);c.drawLine(x1,y1,x2,y2,p);}
    private void rounded(Canvas c,float l,float t,float r,float b,float radius,int col,float w){paint(col,w);c.drawRoundRect(l,t,r,b,radius,radius,p);}
    private void circle(Canvas c,float x,float y,float radius,int col,float w){paint(col,w);c.drawCircle(x,y,radius,p);}
    private void path(Canvas c,int color,float width,float... xy){Path q=new Path();q.moveTo(xy[0],xy[1]);for(int i=2;i<xy.length;i+=2)q.lineTo(xy[i],xy[i+1]);paint(color,width);if(width==0)q.close();c.drawPath(q,p);}
    private void hero(Canvas c){
        int ink=dark?0xfff7f5f0:INK,paper=dark?0xff42372d:0xfff7f0e4,shadow=dark?0xff352b20:0xffded0ba;
        paint(shadow,0);c.drawOval(18,158,103,168,p);c.drawOval(203,157,328,168,p);
        // One continuous orange route links the phone, shared document, and desktop.
        Path cable=new Path();cable.moveTo(89,108);cable.cubicTo(130,108,99,80,135,80);cable.lineTo(204,80);cable.cubicTo(232,80,201,119,239,119);paint(ORANGE,5);c.drawPath(cable,p);
        c.save();c.rotate(-2,59,107);rounded(c,37,58,83,154,8,paper,0);rounded(c,37,58,83,154,8,ink,3.6f);line(c,50,65,65,65,ink,3);circle(c,60,110,4.8f,ORANGE,0);c.restore();
        c.save();c.rotate(1.8f,273,110);rounded(c,229,67,315,136,6,paper,0);rounded(c,229,67,315,136,6,ink,3.8f);circle(c,272,101,5.3f,ORANGE,0);rounded(c,218,139,327,151,6,paper,0);rounded(c,218,139,327,151,6,ink,3.5f);c.restore();
        // Editorial document icon with folded corner.
        Path doc=new Path();doc.moveTo(141,41);doc.lineTo(163,41);doc.lineTo(179,56);doc.lineTo(179,99);doc.quadTo(179,104,174,104);doc.lineTo(141,104);doc.quadTo(136,104,136,99);doc.lineTo(136,46);doc.quadTo(136,41,141,41);doc.close();paint(paper,0);c.drawPath(doc,p);paint(ink,3.1f);c.drawPath(doc,p);path(c,ink,2.6f,163,42,163,56,178,56);
        line(c,145,67,170,67,ORANGE,3);line(c,145,76,170,76,ORANGE,3);line(c,145,85,165,85,ORANGE,3);
        line(c,173,21,173,32,ORANGE,4);line(c,185,36,194,29,ORANGE,4);line(c,190,47,202,45,ORANGE,4);
    }
    @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);
        canvas.save();
        if(type.equals("hero")){
            float s=Math.min(getWidth()/350f,getHeight()/185f);canvas.translate((getWidth()-350*s)/2,(getHeight()-185*s)/2);canvas.scale(s,s);hero(canvas);
        }else if(type.equals("track")){
            float h=getHeight(),w=getWidth();rounded(canvas,0,0,w,h,h/2,dark?0xff54483c:0xffe4dac9,0);
            if(completion>0)rounded(canvas,0,0,Math.max(h,w*completion),h,h/2,color,0);
        }else if(type.equals("indicator")){
            float side=Math.min(getWidth(),getHeight());canvas.translate((getWidth()-side)/2,(getHeight()-side)/2);canvas.scale(side/32f,side/32f);
            if(percent.equals("done")){circle(canvas,16,16,13,color,0);path(canvas,0xffffffff,2.7f,9,16,14,21,23,11);}
            else if(percent.equals("queued")){int muted=dark?0xffbcb1a4:0xff77726c;circle(canvas,16,16,12,muted,2.2f);path(canvas,muted,2.2f,16,8,16,16,22,19);}
            else {circle(canvas,16,16,11,dark?0xff51483f:0xffe4dac9,4);paint(color,4);canvas.drawArc(5,5,27,27,-90,completion*360,false,p);}
        }else{
            float s=Math.min(getWidth()-getPaddingLeft()-getPaddingRight(),getHeight()-getPaddingTop()-getPaddingBottom())/32f;canvas.translate((getWidth()-32*s)/2,(getHeight()-32*s)/2);canvas.scale(s,s);int a=color;
            switch(type){
                case "logo":if(brand!=null){float w=brand.getWidth(),h=brand.getHeight(),v=Math.min(30/w,30/h);paint(0xffffffff,0);p.setFilterBitmap(true);canvas.drawBitmap(brand,null,new RectF((32-w*v)/2,(32-h*v)/2,(32+w*v)/2,(32+h*v)/2),p);}break;
                case "back":path(canvas,a,2.4f,20,7,10,16,20,25);line(canvas,10,16,27,16,a,2.4f);break;
                case "home":path(canvas,a,0,3,15,16,3,29,15,26,15,26,28,19,28,19,20,13,20,13,28,6,28,6,15);break;
                case "transfers":path(canvas,a,2.4f,6,10,26,10,20,4);path(canvas,a,2.4f,26,22,6,22,12,28);break;
                case "settings":circle(canvas,16,16,9,a,2.4f);circle(canvas,16,16,3.2f,a,2.4f);for(int i=0;i<8;i++){double k=i*Math.PI/4;line(canvas,16+(float)Math.cos(k)*9,16+(float)Math.sin(k)*9,16+(float)Math.cos(k)*13,16+(float)Math.sin(k)*13,a,2.8f);}break;
                case "send":path(canvas,a,3.7f,7,25,25,7,10,7);line(canvas,25,7,25,22,a,3.7f);break;
                case "receive":path(canvas,a,3.7f,7,7,25,25,25,10);line(canvas,25,25,10,25,a,3.7f);break;
                case "copy":rounded(canvas,11,9,27,27,3,a,2.2f);path(canvas,a,2.2f,8,22,5,22,5,5,22,5,22,7);break;
                case "pause":line(canvas,11,7,11,25,a,4);line(canvas,21,7,21,25,a,4);break;
                case "play":path(canvas,a,0,10,6,25,16,10,26);break;
                case "stop":rounded(canvas,6,6,26,26,3,a,2.7f);break;
                case "cancel":line(canvas,8,8,24,24,a,2.5f);line(canvas,24,8,8,24,a,2.5f);break;
                case "device":rounded(canvas,4,5,28,23,3,a,2.2f);path(canvas,a,2.2f,2,24,30,24,28,27,4,27,2,24);break;
                case "qr":for(int[] q:new int[][]{{4,4},{20,4},{4,20}}){rounded(canvas,q[0],q[1],q[0]+8,q[1]+8,0,a,2);rounded(canvas,q[0]+3,q[1]+3,q[0]+5,q[1]+5,0,a,0);}line(canvas,20,20,20,25,a,3);line(canvas,25,27,28,27,a,3);line(canvas,27,19,27,23,a,3);break;
                case "file":path(canvas,a,2.2f,7,3,20,3,26,9,26,29,7,29,7,3);path(canvas,a,2.2f,20,3,20,10,26,10);line(canvas,11,16,22,16,a,2);line(canvas,11,21,22,21,a,2);break;
                case "video":rounded(canvas,3,6,29,26,4,a,2.4f);path(canvas,a,0,12,11,22,16,12,21);break;
                case "image":rounded(canvas,3,5,29,28,3,a,2.2f);circle(canvas,21,12,3,a,0);path(canvas,a,2.4f,5,24,13,15,20,22,24,18,28,22);break;
                case "shield":path(canvas,a,2.5f,16,3,28,8,26,22,16,29,6,22,4,8,16,3);path(canvas,a,2.5f,10,16,14,20,22,11);break;
                case "wifi":paint(a,2.5f);canvas.drawArc(2,5,30,28,-143,106,false,p);canvas.drawArc(8,12,24,27,-143,106,false,p);circle(canvas,16,24,2.5f,a,0);break;
                case "check":path(canvas,a,2.7f,5,16,12,23,27,8);break;
                default:circle(canvas,16,16,10,a,2);break;
            }
        }canvas.restore();
    }
}
