package com.example.cztvtv;

import android.animation.ValueAnimator;
import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import android.view.Choreographer;
import android.view.View;

import java.util.ArrayList;

import tv.ztv.core.Spring;

/** All properties of one overlay advance on the same display tick. Idle overlays own no callbacks. */
final class Motion implements Choreographer.FrameCallback {
    interface Target {
        void applyFrame();
    }

    private final ArrayList<Spring> springs = new ArrayList<>();
    private final Choreographer display = Choreographer.getInstance();
    private final Target target;
    private final View view;
    private boolean scheduled;
    private long lastNanos;
    private float scale = 1;

    Motion(View view, Target target) {
        this.target = target;
        this.view = view;
    }

    Spring spring(double frequency, double damping, double tolerance) {
        Spring s = new Spring(frequency, damping, tolerance);
        springs.add(s);
        return s;
    }

    boolean idle() { return !scheduled; }

    private static float systemScale(Context context) {
        if (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) return 0;
        return Build.VERSION.SDK_INT >= 33 ? ValueAnimator.getDurationScale()
                : Settings.Global.getFloat(context.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    static float durationScale(Context context) {
        float factor = systemScale(context);
        // At 0.3× a TV can miss the entire compression part of a button press.
        return factor <= 0 ? 0 : Math.max(.82f, factor);
    }

    static long duration(Context context, int millis) {
        float factor = systemScale(context);
        return factor > 0 && factor < .82f ? Math.round(millis * .82f / factor) : millis;
    }

    void start() {
        if (scheduled) return;
        boolean moving = false;
        for (int i = 0; i < springs.size(); i++) moving |= springs.get(i).moving();
        if (!moving) {
            target.applyFrame();
            return;
        }
        startAtScale(durationScale(view.getContext()));
    }

    void startAtScale(float factor) {
        if (!view.isAttachedToWindow() || factor <= 0) {
            finish();
            return;
        }
        if (scheduled) return;
        scale = factor;
        scheduled = true;
        lastNanos = System.nanoTime();
        display.postFrameCallback(this);
    }

    @Override public void doFrame(long frameTimeNanos) {
        if (!scheduled) return;
        double seconds = Math.max(0, frameTimeNanos - lastNanos) / (1e9 * scale);
        lastNanos = frameTimeNanos;
        boolean moving = false;
        for (int i = 0; i < springs.size(); i++) moving |= springs.get(i).step(seconds);
        scheduled = moving;
        if (moving) display.postFrameCallback(this);
        target.applyFrame();
    }

    void finish() {
        if (scheduled) display.removeFrameCallback(this);
        scheduled = false;
        for (int i = 0; i < springs.size(); i++) {
            Spring s = springs.get(i);
            s.snap(s.target());
        }
        target.applyFrame();
    }
}
