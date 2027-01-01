package com.ak.neardrop;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;

/** Four targets per ring, with more rings available by scrolling. */
final class Radar extends FrameLayout {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ValueAnimator sweep=ValueAnimator.ofFloat(0,360);
    private final int accent;
    Radar(Context context,int color){
        super(context);
        accent=color;
        setWillNotDraw(false);
        sweep.setDuration(3200);
        sweep.setRepeatCount(ValueAnimator.INFINITE);
        sweep.setInterpolator(new LinearInterpolator());
        sweep.addUpdateListener(a->invalidate());
    }
    @Override protected void onAttachedToWindow(){
        super.onAttachedToWindow();
        if(ValueAnimator.areAnimatorsEnabled())sweep.start();
    }
    @Override protected void onDetachedFromWindow(){sweep.cancel();super.onDetachedFromWindow();}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        float x=getWidth()/2f,y=getHeight()/2f,r=Math.min(x,y)*.96f;
        paint.setColor(accent);paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(MobileUi.dp(getContext(),1));paint.setAlpha(70);
        for(int i=1;i<=3;i++)c.drawCircle(x,y,r*i/3,paint);
        paint.setStyle(Paint.Style.FILL);
        if(sweep.isRunning()){
            float angle=(float)sweep.getAnimatedValue();
            for(int i=0;i<12;i++){
                paint.setAlpha(3+i*3);
                c.drawArc(x-r,y-r,x+r,y+r,angle+i*5,5,true,paint);
            }
        }
        paint.setAlpha(255);
        c.drawCircle(x,y,MobileUi.dp(getContext(),6),paint);
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
        super.onLayout(changed,l,t,r,b);
        for(int i=0;i<getChildCount();i++){
            View child=getChildAt(i);
            double angle=-Math.PI/2+2*Math.PI*i/getChildCount();
            int left=(int)((getWidth()-child.getMeasuredWidth())*(.5+.48*Math.cos(angle)));
            int top=(int)((getHeight()-child.getMeasuredHeight())*(.5+.46*Math.sin(angle)));
            child.layout(left,top,left+child.getMeasuredWidth(),top+child.getMeasuredHeight());
        }
    }
}
