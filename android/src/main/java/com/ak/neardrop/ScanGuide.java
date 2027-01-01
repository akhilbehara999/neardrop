package com.ak.neardrop;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Transparent scan window with a dim surround and four rounded corner marks. */
final class ScanGuide extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mask=new Path(),corners=new Path();
    private final RectF box=new RectF();
    private final float density;
    ScanGuide(Context context){super(context);density=getResources().getDisplayMetrics().density;}
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        float side=Math.min(320*density,Math.min(w,h)*.76f);
        box.set((w-side)/2,(h-side)/2,(w+side)/2,(h+side)/2);
        mask.reset();mask.setFillType(Path.FillType.EVEN_ODD);
        mask.addRect(0,0,w,h,Path.Direction.CW);
        mask.addRoundRect(box,22*density,22*density,Path.Direction.CW);
        float r=22*density;
        corners.reset();corners.moveTo(box.left,box.top+2*r);
        corners.lineTo(box.left,box.top+r);corners.quadTo(box.left,box.top,box.left+r,box.top);
        corners.lineTo(box.left+2*r,box.top);
    }
    @Override protected void onDraw(Canvas c){
        paint.setStyle(Paint.Style.FILL);paint.setColor(0x99070a10);c.drawPath(mask,paint);
        paint.setColor(0xffff936a);paint.setStrokeWidth(4*density);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStyle(Paint.Style.STROKE);
        c.save();
        for(int i=0;i<4;i++){c.drawPath(corners,paint);c.rotate(90,box.centerX(),box.centerY());}
        c.restore();
        if(isShown()&&ValueAnimator.areAnimatorsEnabled()){
            float phase=(android.os.SystemClock.uptimeMillis()%3000)/3000f;
            float y=box.centerY()+box.height()*.39f*(float)Math.sin(phase*2*Math.PI);
            paint.setStrokeWidth(2*density);paint.setAlpha(190);
            c.drawLine(box.left+18*density,y,box.right-18*density,y,paint);postInvalidateOnAnimation();
        }
    }
}
