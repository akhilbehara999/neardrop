package com.ak.neardrop;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Lightweight vector artwork; scales with the physical view, no bitmap assets. */
final class NearGraphic extends View {
    static final int INK=0xff0c252d, TEAL=0xff007d72, GREEN=0xff00a78c, PALE=0xffd9eee9;
    private final String type;
    private final int color;
    private final Paint p=new Paint(3);
    private float completion;
    private String percent="0%", rate="Waiting";
    NearGraphic(Context c,String type,int color){super(c);this.type=type;this.color=color;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    void progress(float f,String percent,String rate){this.completion=Math.max(0,Math.min(1,f));this.percent=percent;this.rate=rate;invalidate();}
    private void paint(int c,float width){p.setColor(c);p.setStrokeWidth(width);p.setStyle(width>0?Paint.Style.STROKE:Paint.Style.FILL);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);}
    private void line(Canvas c,float x1,float y1,float x2,float y2,int col,float w){paint(col,w);c.drawLine(x1,y1,x2,y2,p);}
    private void rounded(Canvas c,float l,float t,float r,float b,float radius,int col,float w){paint(col,w);c.drawRoundRect(l,t,r,b,radius,radius,p);}
    private void circle(Canvas c,float x,float y,float radius,int col,float w){paint(col,w);c.drawCircle(x,y,radius,p);}
    private void path(Canvas c,int color,float width,float... xy){Path q=new Path();q.moveTo(xy[0],xy[1]);for(int i=2;i<xy.length;i+=2)q.lineTo(xy[i],xy[i+1]);paint(color,width);if(width==0)q.close();c.drawPath(q,p);}
    private void logo(Canvas c,int col){
        paint(col,6);c.drawArc(6,20,50,64,30,277,false,p);c.drawArc(50,20,94,64,210,277,false,p);
        path(c,col,0,39,8,60,21,39,35);path(c,col,0,61,51,40,64,61,77);circle(c,50,42,5,col,0);
    }
    private void folder(Canvas c,float x,float y,float scale){c.save();c.translate(x,y);c.scale(scale,scale);
        path(c,0xffaee4d9,0,0,11,0,1,6,-3,18,-3,23,3,38,3,41,7,41,26,37,31,3,31,0,27);
        path(c,INK,3,0,11,0,1,6,-3,18,-3,23,3,38,3,41,7,41,26,37,31,3,31,0,27,0,11);c.restore();}
    private void hero(Canvas c){
        paint(0xfff0f8f5,0);c.drawCircle(160,100,92,p);
        paint(0xffb8e9df,2.5f);c.drawCircle(160,100,86,p);
        double[] degrees={247,338,60,128};for(double a:degrees){double rad=Math.toRadians(a);float x=160+(float)Math.cos(rad)*86,y=100+(float)Math.sin(rad)*86;circle(c,x,y,6,0xfff4f9f8,0);circle(c,x,y,4,GREEN,0);}
        // Smartphone, laptop and a shared document, as in the approved concept.
        rounded(c,51,54,111,161,10,0xfffafcfb,0);rounded(c,51,54,111,161,10,INK,3);
        line(c,76,62,86,62,INK,3);folder(c,68,99,0.67f);
        rounded(c,207,72,300,139,5,0xfffafcfb,0);rounded(c,207,72,300,139,5,INK,3);
        folder(c,237,98,0.67f);rounded(c,200,139,307,146,4,0xffd8efeb,0);rounded(c,200,139,307,146,4,INK,3);
        c.save();c.translate(123,79);c.scale(.74f,.74f);logo(c,GREEN);c.restore();
    }
    @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);
        canvas.save();
        if(type.equals("hero")){
            float s=Math.min(getWidth()/345f,getHeight()/205f);canvas.translate((getWidth()-345*s)/2,(getHeight()-205*s)/2);canvas.scale(s,s);hero(canvas);
        }else if(type.equals("ring")){
            float s=Math.min(getWidth(),getHeight())/160f;canvas.translate((getWidth()-160*s)/2,(getHeight()-160*s)/2);canvas.scale(s,s);
            circle(canvas,80,80,69,0xffd0e4e3,10);paint(TEAL,10);canvas.drawArc(11,11,149,149,-90,completion*360,false,p);
            paint(INK,0);p.setTypeface(Typeface.create("sans-serif-medium",Typeface.BOLD));p.setTextSize(34);p.setTextAlign(Paint.Align.CENTER);canvas.drawText(percent,80,82,p);
            paint(TEAL,0);p.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));p.setTextSize(15);canvas.drawText(rate,80,105,p);
        }else{
            float s=Math.min(getWidth()-getPaddingLeft()-getPaddingRight(),getHeight()-getPaddingTop()-getPaddingBottom())/32f;canvas.translate((getWidth()-32*s)/2,(getHeight()-32*s)/2);canvas.scale(s,s);int a=color;
            switch(type){
                case "logo":canvas.scale(.32f,.38f);logo(canvas,a);break;
                case "back":path(canvas,a,2.4f,20,7,10,16,20,25);line(canvas,10,16,27,16,a,2.4f);break;
                case "home":path(canvas,a,0,3,15,16,3,29,15,26,15,26,28,19,28,19,20,13,20,13,28,6,28,6,15);break;
                case "transfers":path(canvas,a,2.4f,6,10,26,10,20,4);path(canvas,a,2.4f,26,22,6,22,12,28);break;
                case "settings":circle(canvas,16,16,9,a,2.4f);circle(canvas,16,16,3.2f,a,2.4f);for(int i=0;i<8;i++){double k=i*Math.PI/4;line(canvas,16+(float)Math.cos(k)*9,16+(float)Math.sin(k)*9,16+(float)Math.cos(k)*13,16+(float)Math.sin(k)*13,a,2.8f);}break;
                case "send":path(canvas,a,2.5f,9,12,16,5,23,12);line(canvas,16,5,16,23,a,2.5f);path(canvas,a,2.5f,5,20,5,27,27,27,27,20);break;
                case "receive":path(canvas,a,2.5f,9,16,16,23,23,16);line(canvas,16,5,16,23,a,2.5f);path(canvas,a,2.5f,5,20,5,27,27,27,27,20);break;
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
