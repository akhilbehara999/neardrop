package com.ak.neardrop;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.StateListAnimator;
import android.animation.ValueAnimator;
import android.view.View;
import android.view.animation.PathInterpolator;

final class Motion {
    private static final PathInterpolator EASE = new PathInterpolator(.2f, .8f, .2f, 1f);

    static void enter(View view) {
        enter(view, 0);
    }

    static void enter(View view, int direction) {
        view.animate().cancel();
        float density = view.getResources().getDisplayMetrics().density;
        boolean animate = ValueAnimator.areAnimatorsEnabled();
        view.setTranslationX(animate ? direction * 16 * density : 0);
        view.setTranslationY(animate && direction == 0 ? 10 * density : 0);
        if (!animate) {
            view.setAlpha(1);
            return;
        }
        view.setAlpha(.65f);
        view.animate().translationX(0).translationY(0).alpha(1).setDuration(235).setInterpolator(EASE).start();
    }

    static void fly(View source,View destination){
        if(source==null||source.getWidth()==0||!ValueAnimator.areAnimatorsEnabled())return;
        View root=source.getRootView();
        android.graphics.Bitmap snapshot=android.graphics.Bitmap.createBitmap(source.getWidth(),source.getHeight(),android.graphics.Bitmap.Config.ARGB_8888);
        source.draw(new android.graphics.Canvas(snapshot));
        android.graphics.drawable.BitmapDrawable icon=new android.graphics.drawable.BitmapDrawable(root.getResources(),snapshot);
        int[] start=new int[2],end=new int[2];
        source.getLocationInWindow(start);destination.getLocationInWindow(end);
        int size=source.getWidth();
        root.getOverlay().add(icon);
        ValueAnimator flight=ValueAnimator.ofFloat(0,1);
        flight.setDuration(360);flight.setInterpolator(EASE);
        flight.addUpdateListener(a->{
            float t=(float)a.getAnimatedValue();
            int x=(int)(start[0]+(end[0]-start[0])*t+size*2*Math.sin(t*Math.PI));
            int y=(int)(start[1]+(end[1]-start[1])*t);
            int width=(int)(size*(1-.55*t));
            icon.setBounds(x,y,x+width,y+width);icon.setAlpha((int)(255*(1-t*t)));
        });
        flight.addListener(new android.animation.AnimatorListenerAdapter(){
            public void onAnimationEnd(android.animation.Animator a){root.getOverlay().remove(icon);}
        });
        flight.start();
    }

    static void success(View view){
        view.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
        if(!ValueAnimator.areAnimatorsEnabled())return;
        view.setScaleX(.82f);view.setScaleY(.82f);
        view.animate().scaleX(1).scaleY(1).setDuration(380).setInterpolator(new android.view.animation.OvershootInterpolator(1.3f)).start();
    }
    static void press(View view) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        StateListAnimator states = new StateListAnimator();
        states.addState(new int[]{android.R.attr.state_pressed, android.R.attr.state_enabled},
                scale(view, .976f, 95));
        states.addState(new int[0], scale(view, 1f, 200));
        view.setStateListAnimator(states);
    }

    private static ObjectAnimator scale(View view, float value, int duration) {
        ObjectAnimator animator = ObjectAnimator.ofPropertyValuesHolder(view,
                PropertyValuesHolder.ofFloat(View.SCALE_X, value),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, value));
        animator.setDuration(duration);
        animator.setInterpolator(value==1f?new android.view.animation.OvershootInterpolator(1.1f):EASE);
        return animator;
    }
}
