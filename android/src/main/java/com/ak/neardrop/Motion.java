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
        animator.setInterpolator(EASE);
        return animator;
    }
}
