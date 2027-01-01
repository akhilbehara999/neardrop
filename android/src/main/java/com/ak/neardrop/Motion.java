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
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        view.setTranslationY(14 * view.getResources().getDisplayMetrics().density);
        view.setAlpha(.4f);
        view.animate().translationY(0).alpha(1).setDuration(260).setInterpolator(EASE).start();
    }

    static void press(View view) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        StateListAnimator states = new StateListAnimator();
        states.addState(new int[]{android.R.attr.state_pressed, android.R.attr.state_enabled},
                scale(view, .975f, 90));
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
