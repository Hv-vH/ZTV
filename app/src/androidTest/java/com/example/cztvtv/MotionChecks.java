package com.example.cztvtv;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import tv.ztv.core.GuideCursor;
import tv.ztv.core.Spring;

import static android.view.KeyEvent.*;
import static tv.ztv.core.GuideCursor.Area.*;
import static tv.ztv.core.TransportCursor.Action.QUALITY;

/**
 * On-device regressions for the real display clock, key routing and overlay lifetimes.
 * Built only into the Android test APK. No system settings, raw input injection or
 * private player data. Never send a key to another foreground app.
 */
public final class MotionChecks extends Instrumentation {
    private MainActivity host;
    private GuideView menu;
    private TransportView controls;
    private ExitView exit;
    private TuneCover cover;
    private ViewingStage stage;
    private boolean demo;
    private final StringBuilder checks = new StringBuilder();

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        demo = args != null && "true".equals(args.getString("demo"));
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        int code = Activity.RESULT_CANCELED;
        try {
            require(getTargetContext().getPackageName().equals("com.example.cztvtv.dev"), "Dev package required");
            Intent launch = new Intent(getTargetContext(), MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            host = (MainActivity) startActivitySync(launch);
            ui(() -> {
                View root = host.getWindow().getDecorView();
                menu = find(root, GuideView.class);
                stage = find(root, ViewingStage.class);
                controls = find(root, TransportView.class);
                exit = find(root, ExitView.class);
                cover = find(root, TuneCover.class);
                require(menu != null && stage != null && controls != null && exit != null && cover != null,
                        "Missing native overlay");
            });
            waitForPlayback();
            if (demo) showcase();
            else {
                reversal();
                navigation();
                transport();
                reducedMotion();
                confirmation();
            }
            code = Activity.RESULT_OK;
        } catch (Throwable failure) {
            result.putString("failure", failure.toString());
        } finally {
            if (host != null) runOnMainSync(() -> {
                if (!host.isFinishing() && !host.isDestroyed()) host.finishAndRemoveTask();
            });
            result.putString("verified", checks.toString());
            finish(code, result);
        }
    }

    private void waitForPlayback() {
        long limit = SystemClock.uptimeMillis() + 24000;
        boolean[] playing = {false};
        do {
            SystemClock.sleep(120);
            ui(() -> playing[0] = !cover.open() && host.hasWindowFocus());
            if (playing[0]) {
                checks.append("video ");
                return;
            }
        } while (SystemClock.uptimeMillis() < limit);
        throw new AssertionError("No playable frame in Dev within 24s");
    }

    private void reversal() {
        key(KEYCODE_MENU);
        SystemClock.sleep(72);
        boolean[] moving = {false};
        ui(() -> moving[0] = menu.open() && menu.presence.value() > 0 && menu.presence.value() < 1);
        key(KEYCODE_MENU);
        ui(() -> require(!menu.open(), "Close did not release input immediately"));
        SystemClock.sleep(32);
        key(KEYCODE_MENU);
        settle();
        ui(() -> {
            require(menu.open() && menu.isShown() && menu.presence.value() == 1, "Interrupted open failed");
            require(stage.getChildAt(0).getScaleX() < .4f && stage.getChildAt(0).getTranslationX() > 0,
                    "Preview not compact");
        });
        key(KEYCODE_MENU);
        SystemClock.sleep(48);
        key(KEYCODE_DPAD_CENTER);
        settle();
        ui(() -> {
            require(controls.controls() && controls.timeline(), "Closing menu consumed next key");
            require(!menu.isShown() && menu.motion.idle(), "Menu still drawing");
            if (Build.VERSION.SDK_INT >= 29 && stage.isHardwareAccelerated()) {
                require(stage.surface.hasBackdrop(), "Closing menu suppressed the next glass panel");
            }
            View picture = stage.getChildAt(0);
            require(picture.getScaleX() == 1 && picture.getScaleY() == 1
                    && picture.getTranslationX() == 0 && picture.getTranslationY() == 0
                    && !picture.getClipToOutline(), "Residual preview transform");
        });
        key(KEYCODE_ESCAPE);
        checks.append(moving[0] ? "mid-motion-reversal " : "reversal ");
    }

    private void navigation() {
        key(KEYCODE_PAGE_DOWN);
        key(KEYCODE_DPAD_LEFT);
        area(CHANNELS);
        // Page-down restores the last national station. Cross the wrap once
        // deliberately and finish on the fourth station from any starting point.
        int[] presses = {0};
        ui(() -> presses[0] = menu.cursor.count() - (menu.cursor.index() - menu.cursor.firstIndex()) + 3);
        for (int i = 0; i < presses[0]; i++) {
            repeat(KEYCODE_DPAD_DOWN, i);
            SystemClock.sleep(42);
        }
        ui(() -> require(menu.cursor.index() == menu.cursor.firstIndex() + 3, "Channel wrap skipped a row"));
        key(KEYCODE_DPAD_UP);
        key(KEYCODE_DPAD_UP);
        key(KEYCODE_DPAD_RIGHT);
        key(KEYCODE_DPAD_RIGHT);
        key(KEYCODE_DPAD_RIGHT);
        area(REFRESH);
        key(KEYCODE_DPAD_LEFT);
        area(PROGRAMS);
        key(KEYCODE_DPAD_RIGHT);
        key(KEYCODE_DPAD_UP);
        area(DATE);
        key(KEYCODE_DPAD_CENTER);
        area(CALENDAR);
        SystemClock.sleep(65);
        key(KEYCODE_DPAD_DOWN);
        key(KEYCODE_DPAD_LEFT);
        area(DATE);
        key(KEYCODE_DPAD_CENTER);
        key(KEYCODE_ESCAPE);
        area(PROGRAMS);
        key(KEYCODE_ESCAPE);
        area(CHANNELS);
        settle();
        ui(() -> require(menu.motion.idle() && !cover.open(), "Guide kept animating or player reloaded"));
        key(KEYCODE_ESCAPE);
        checks.append("held-scroll channel-wrap focus-boundaries calendar-reversal ");
    }

    private void transport() {
        key(KEYCODE_DPAD_CENTER);
        key(KEYCODE_DPAD_RIGHT);
        key(KEYCODE_DPAD_RIGHT);
        key(KEYCODE_DPAD_DOWN);
        ui(() -> require(controls.controls() && !controls.timeline(), "Missing action row"));
        key(KEYCODE_DPAD_RIGHT);
        boolean[] offered = {false};
        ui(() -> offered[0] = controls.action() == QUALITY);
        if (offered[0]) {
            key(KEYCODE_DPAD_CENTER);
            ui(() -> require(controls.choosingQuality(), "Missing sheet"));
            SystemClock.sleep(65);
            key(KEYCODE_DPAD_DOWN);
            key(KEYCODE_DPAD_LEFT);
            ui(() -> require(!controls.choosingQuality() && controls.action() == QUALITY, "Sheet lost its anchor"));
            SystemClock.sleep(34);
            key(KEYCODE_DPAD_CENTER);
            ui(() -> require(controls.choosingQuality(), "Sheet failed to reverse"));
            key(KEYCODE_ESCAPE);
            checks.append("quality-reversal ");
        }
        key(KEYCODE_DPAD_UP);
        settle();
        ui(() -> require(controls.timeline() && controls.motion.idle(), "Timeline never settled"));
        key(KEYCODE_ESCAPE);
        ui(() -> require(!controls.controls(), "Transport retained keys"));
        checks.append("live-edge transport ");
    }

    private void reducedMotion() {
        ui(() -> {
            int[] frames = {0};
            Motion m = new Motion(controls, () -> frames[0]++);
            Spring point = m.spring(25, .9, .001);
            point.to(1);
            m.startAtScale(0);
            require(frames[0] == 1 && m.idle() && point.value() == 1, "Zero scale did not snap");
            point.to(0);
            m.startAtScale(1);
            point.kick(320, 520);
            m.startAtScale(0);
            require(frames[0] == 2 && m.idle() && point.value() == 0 && point.speed() == 0,
                    "A frame survived the zero scale transition");
        });
        checks.append("scale-zero ");
    }

    private void confirmation() {
        key(KEYCODE_ESCAPE);
        ui(() -> require(exit.open() && !exit.exits(), "Unsafe default"));
        key(KEYCODE_DPAD_RIGHT);
        ui(() -> require(exit.exits(), "Right selection ignored"));
        SystemClock.sleep(44);
        key(KEYCODE_ESCAPE);
        key(KEYCODE_ESCAPE);
        ui(() -> require(exit.open() && !exit.exits(), "Exit retained destructive selection"));
        key(KEYCODE_DPAD_CENTER);
        settle();
        ui(() -> {
            for (TvCanvas v : new TvCanvas[]{exit, menu, controls}) {
                require(!v.open() && v.getVisibility() == View.GONE && v.motion.idle(), "Overlay still active");
            }
            require(!cover.open() && host.hasWindowFocus(), "Playback no longer visible");
            require(!stage.surface.hasBackdrop(), "Blur remained after dismiss");
        });
        checks.append("exit-default idle");
    }

    private void showcase() {
        SystemClock.sleep(1100);
        key(KEYCODE_MENU);
        SystemClock.sleep(820);
        key(KEYCODE_DPAD_RIGHT);
        SystemClock.sleep(600);
        for (int i = 0; i < 5; i++) {
            repeat(KEYCODE_DPAD_DOWN, i);
            SystemClock.sleep(102);
        }
        SystemClock.sleep(350);
        key(KEYCODE_DPAD_UP);
        SystemClock.sleep(300);
        key(KEYCODE_DPAD_RIGHT);
        SystemClock.sleep(580);
        key(KEYCODE_DPAD_LEFT);
        SystemClock.sleep(500);
        key(KEYCODE_DPAD_LEFT);
        SystemClock.sleep(620);
        key(KEYCODE_MENU);
        SystemClock.sleep(780);
        key(KEYCODE_MENU);
        SystemClock.sleep(86);
        key(KEYCODE_MENU);
        SystemClock.sleep(700);
        key(KEYCODE_DPAD_CENTER);
        SystemClock.sleep(680);
        key(KEYCODE_DPAD_RIGHT);
        SystemClock.sleep(500);
        key(KEYCODE_DPAD_DOWN);
        SystemClock.sleep(650);
        key(KEYCODE_DPAD_RIGHT);
        SystemClock.sleep(490);
        boolean[] quality = {false};
        ui(() -> quality[0] = controls.action() == QUALITY);
        if (quality[0]) {
            key(KEYCODE_DPAD_CENTER);
            SystemClock.sleep(680);
            key(KEYCODE_DPAD_DOWN);
            SystemClock.sleep(550);
            key(KEYCODE_DPAD_UP);
            SystemClock.sleep(480);
            key(KEYCODE_ESCAPE);
            SystemClock.sleep(580);
        }
        key(KEYCODE_DPAD_UP);
        SystemClock.sleep(580);
        key(KEYCODE_ESCAPE);
        SystemClock.sleep(470);
        key(KEYCODE_ESCAPE);
        SystemClock.sleep(700);
        key(KEYCODE_DPAD_RIGHT);
        SystemClock.sleep(460);
        key(KEYCODE_DPAD_LEFT);
        SystemClock.sleep(540);
        key(KEYCODE_DPAD_CENTER);
        settle();
        checks.append("remote-demo");
    }

    private void settle() {
        SystemClock.sleep(Math.max(550, (long) (650 * Motion.durationScale(getTargetContext()))));
    }

    private void area(GuideCursor.Area expected) {
        ui(() -> require(menu.open() && menu.cursor.area() == expected,
                "Expected " + expected + " found " + menu.cursor.area()));
    }

    private void key(int code) { repeat(code, 0); }

    private void repeat(int code, int count) {
        ui(() -> {
            require(host.hasWindowFocus() && !host.isFinishing(), "Dev lost focus");
            long now = SystemClock.uptimeMillis();
            host.dispatchKeyEvent(new KeyEvent(now, now, ACTION_DOWN, code, count));
            host.dispatchKeyEvent(new KeyEvent(now, now, ACTION_UP, code, 0));
        });
    }

    private void ui(Runnable action) {
        // Return failed checks to the test process without crashing the UI thread.
        Throwable[] error = new Throwable[1];
        runOnMainSync(() -> {
            try { action.run(); }
            catch (Throwable failure) { error[0] = failure; }
        });
        if (error[0] != null) throw new AssertionError(error[0].toString());
    }

    private static <T extends View> T find(View root, Class<T> type) {
        if (type.isInstance(root)) return type.cast(root);
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                T view = find(group.getChildAt(i), type);
                if (view != null) return view;
            }
        }
        return null;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
