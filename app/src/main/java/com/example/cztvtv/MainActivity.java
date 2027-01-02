package com.example.cztvtv;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.window.OnBackInvokedDispatcher;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import tv.ztv.core.Channel;
import tv.ztv.core.ChannelNumber;
import tv.ztv.core.GuideCursor;
import tv.ztv.core.ProgramAvailability;
import tv.ztv.core.ProgramGuideManager;
import tv.ztv.core.ProgramGuideRepository;
import tv.ztv.core.PlaybackInfo;
import tv.ztv.core.Tune;

import static android.view.KeyEvent.*;
import static com.example.cztvtv.WebPlayer.Stage;

/** A full-screen TV host. The broadcast page never owns D-pad focus. */
public final class MainActivity extends Activity implements WebPlayer.Listener {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService workers = Executors.newFixedThreadPool(3);
    private final Runnable updateGuide = this::updateGuide;
    private final Runnable browse = this::requestSelected;
    private final Runnable hidePanel = this::hidePanel;
    private final Runnable tunePending = this::startSelected;
    private final ProgramAvailability availability = new ProgramAvailability();
    private ProgramGuideManager schedules;
    private PlaybackDeck player;
    private ViewingStage viewingStage;
    private TuneCover cover;
    private GuideView menu;
    private TransportView panel;
    private FrameLayout root;
    private Tune target;
    private Stage stage;
    private boolean active;
    private boolean browsePending;
    private boolean tuning;
    private boolean seeking;
    private boolean stayPaused;
    private int seekDirection;
    private long lastSeekKey;
    private long selectedAt;
    private ExitView exit;
    private final ChannelNumber number = new ChannelNumber();
    private final Runnable finishNumber = () -> selectNumber(number.finish());
    private NumberView numberView;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        schedules = new ProgramGuideManager(new ProgramGuideRepository(), workers, ui::post,
                new ProgramGuideManager.Clock() {
                    @Override public long wallTime() { return System.currentTimeMillis(); }
                    @Override public long elapsedTime() { return SystemClock.elapsedRealtime(); }
                }, this::dataChanged);
        int channel = Channel.indexOf(getPreferences(Context.MODE_PRIVATE).getString("channel", "106"));
        target = Tune.live(Channel.ALL.get(channel < 0 ? Channel.DEFAULT_INDEX : channel));
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.setFocusable(true);
        root.setFocusableInTouchMode(true);
        TvCanvas.Fonts fonts = new TvCanvas.Fonts(this);
        viewingStage = new ViewingStage(this, fonts, this::backdrop);
        cover = viewingStage.cover;
        menu = new GuideView(this, fonts, schedules, availability, viewingStage);
        panel = new TransportView(this, fonts, schedules, this::backdrop);
        root.addView(viewingStage);
        root.addView(panel);
        root.addView(menu);
        numberView = new NumberView(this, fonts);
        root.addView(numberView);
        exit = new ExitView(this, fonts, this::backdrop);
        root.addView(exit);
        player = new PlaybackDeck(viewingStage.surface, this);
        setContentView(root);
        immersive();
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::back);
        }
        artwork(target.channel.isCctv());
        artwork(!target.channel.isCctv());
    }

    private void artwork(boolean national) {
        workers.execute(() -> {
            Bitmap image = BitmapFactory.decodeResource(getResources(),
                    national ? R.drawable.city_dusk : R.drawable.river_dawn);
            if (image != null) {
                image.prepareToDraw();
                ui.post(() -> { if (!isDestroyed()) viewingStage.art(national, image); });
            }
        });
    }

    private void immersive() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(WindowInsets.Type.systemBars());
            }
            return;
        }
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) immersive();
    }

    @Override protected void onResume() {
        super.onResume();
        active = true;
        immersive();
        schedules.refresh(target.channel.code, true);
        if (!target.channel.isCctv()) schedules.refreshGuide("cctv1", false);
        // The native cover can be presented before Chromium initialises.
        tune(target, 32);
    }

    @Override protected void onPause() {
        active = false;
        ui.removeCallbacks(tunePending);
        ui.removeCallbacks(updateGuide);
        ui.removeCallbacks(browse);
        ui.removeCallbacks(hidePanel);
        if (!tuning && player.current() != null) target = player.resumable();
        player.suspend();
        cancelNumber();
        exit.dismissNow();
        numberView.dismissNow();
        seeking = false;
        browsePending = false;
        menu.dismissNow();
        panel.dismissNow();
        cover.dismissNow();
        viewingStage.surface.clearBackdrop();
        super.onPause();
    }

    @Override protected void onDestroy() {
        schedules.close();
        workers.shutdownNow();
        ui.removeCallbacksAndMessages(null);
        player.suspend();
        super.onDestroy();
    }

    private void tune(Tune next, int delay) {
        ui.removeCallbacks(tunePending);
        hidePanel();
        seeking = false;
        player.silence();
        target = next;
        tuning = true;
        stage = Stage.CONNECTING;
        showCover();
        if (delay == 0) startSelected();
        else ui.postDelayed(tunePending, delay);
        updateGuide();
    }

    private void startSelected() {
        if (!active || !tuning) return;
        tuning = false;
        if (BuildConfig.DEBUG) selectedAt = SystemClock.elapsedRealtime();
        player.play(target, seeking, seeking && stayPaused);
    }

    @Override public void dump(String prefix, FileDescriptor fd, PrintWriter writer, String[] args) {
        if (BuildConfig.DEBUG && args != null && args.length == 1 && "velune-metrics".equals(args[0])) {
            if (menu != null) menu.dumpMeasurements(writer);
            return;
        }
        super.dump(prefix, fd, writer, args);
    }

    private Tune displayed() {
        return tuning || seeking || player.current() == null ? target : player.resumable();
    }

    private void showCover() {
        cover.show(target, stage, schedules.currentTitle(target.channel.code), active && !menu.open());
        backdrop();
    }

    private void backdrop() {
        if (!active) return;
        PlaybackSurface surface = viewingStage.surface;
        if (cover.open() || menu.open() || viewingStage.inPreview()) surface.clearBackdrop();
        else if (exit.presence.value() > .1f) exit.backdrop(surface);
        else panel.backdrop(surface);
    }

    @Override public void onStage(Stage next) {
        if (!active || tuning) return;
        stage = next;
        if (BuildConfig.DEBUG) menu.measure("VeluneHost", "stage=" + next);
        if (next == Stage.PLAYING || next == Stage.RESTRICTED) {
            availability.update(target, next == Stage.RESTRICTED, System.currentTimeMillis());
        }
        if (menu.open()) {
            menu.watch(displayed(), next);
            menu.update();
        }
        if (next == Stage.PLAYING || next == Stage.PAUSED) {
            boolean first = cover.open();
            if (BuildConfig.DEBUG && first) {
                menu.measure("VeluneHost", "firstFrameMs=" + (SystemClock.elapsedRealtime() - selectedAt));
            }
            boolean jumped = seeking;
            seeking = false;
            cover.hide();
            backdrop();
            if (jumped && panel.open()) {
                panel.settled();
                deferHide();
            }
            if (first) {
                getPreferences(MODE_PRIVATE).edit().putString("channel", target.channel.code).apply();
                if (!menu.open() && !exit.open()) showPanel(false);
            }
            if (panel.controls()) showPanelUpdate();
        } else if (!seeking || player.failed()) {
            seeking = false;
            hidePanel();
            showCover();
        }
    }

    @Override public void onFrameInfo(PlaybackInfo info) {
        if (tuning || seeking || !active) return;
        if (target.isReplay() && info.shifted && stage == Stage.PLAYING) {
            long position = player.resumable().position;
            if (position >= Math.min(target.end, System.currentTimeMillis()) - 1000) {
                returnLive();
                return;
            }
        }
        if (panel.open()) showPanelUpdate();
    }

    private void dataChanged() {
        if (!active) return;
        ui.removeCallbacks(updateGuide);
        ui.post(updateGuide);
    }

    private void updateGuide() {
        if (!active) return;
        ui.removeCallbacks(updateGuide);
        schedules.refresh(target.channel.code, false);
        if (stage == Stage.RESTRICTED && !target.isReplay() && availability.liveSlotChanged(target.channel,
                schedules.state(target.channel.code).guide(), System.currentTimeMillis())) {
            tune(target, 0);
            return;
        }
        if (menu.open()) {
            menu.watch(displayed(), stage);
            menu.update();
            if (!browsePending) requestSelected();
        } else if (cover.open()) showCover();
        else if (panel.open() && !seeking) showPanelUpdate();
        ui.removeCallbacks(updateGuide);
        ui.postDelayed(updateGuide, schedules.nextUpdateDelay());
    }

    private void requestSelected() {
        browsePending = false;
        if (!active || !menu.open()) return;
        GuideCursor cursor = menu.cursor;
        player.highlight(cursor.browsingChannels() ? cursor.channel() : null);
        schedules.refreshGuide(cursor.channel().code, cursor.daysAgo(), false);
        if (cursor.daysAgo() > 0) schedules.refreshGuide(cursor.channel().code, false);
    }

    private void openGuide(long eventTime) {
        long started = SystemClock.elapsedRealtimeNanos();
        hidePanel();
        cover.animateMotion(false);
        menu.show(displayed(), stage, eventTime);
        backdrop();
        requestSelected();
        if (BuildConfig.DEBUG) {
            menu.measure("VeluneMenu", "open bindUs=" + (SystemClock.elapsedRealtimeNanos() - started) / 1000);
        }
    }

    private void closeGuide() {
        player.highlight(null);
        ui.removeCallbacks(browse);
        browsePending = false;
        menu.hide();
        root.requestFocus();
        cover.animateMotion(active);
    }

    private void moveFocus(boolean horizontal, int delta) {
        GuideCursor cursor = menu.cursor;
        int previous = cursor.index();
        menu.move(horizontal, delta);
        if (previous != cursor.index()) {
            player.highlight(null);
            ui.removeCallbacks(browse);
            browsePending = true;
            ui.postDelayed(browse, 120);
        }
    }

    private void confirmGuide() {
        menu.press();
        GuideCursor cursor = menu.cursor;
        if (cursor.confirmControl()) {
            requestSelected();
            menu.update();
        } else if (cursor.area() == GuideCursor.Area.REFRESH) {
            menu.refreshPressed();
            if (cursor.daysAgo() == 0) schedules.refresh(cursor.channel().code, true);
            else schedules.refreshGuide(cursor.channel().code, cursor.daysAgo(), true);
            menu.update();
        } else {
            if (cursor.emptyProgramSelection()) {
                schedules.refreshGuide(cursor.channel().code, cursor.daysAgo(), true);
                menu.update();
                return;
            }
            Tune selection = cursor.selection(System.currentTimeMillis());
            closeGuide();
            if (!selection.sameProgram(target) || player.failed()) tune(selection, 0);
        }
    }

    private void showPanel(boolean controls) {
        if ((!seeking && (tuning || !player.playing())) || menu.open() || exit.open()) return;
        panel.show(displayed(), player.info(), controls, seeking ? stayPaused && target.isReplay() : player.paused(),
                player.deferredQuality());
        if (controls && seeking) panel.seekTo(target, seekDirection);
        deferHide();
    }

    private void showPanelUpdate() {
        panel.update(displayed(), player.info(), player.paused(), player.deferredQuality());
    }

    private void deferHide() {
        ui.removeCallbacks(hidePanel);
        if (!seeking && !panel.choosingQuality() && !player.paused()) {
            ui.postDelayed(hidePanel, panel.controls() ? 6500 : 2600);
        }
    }

    private void hidePanel() {
        ui.removeCallbacks(hidePanel);
        panel.hide();
        if (!menu.open() && !exit.open()) root.requestFocus();
    }

    private void confirmPanel(long eventTime) {
        panel.press();
        if (panel.choosingQuality()) {
            if (seeking) return;
            player.select(panel.selectedId());
            panel.quality(false);
            showPanelUpdate();
        } else if (panel.timeline()) {
            if (target.isReplay()) togglePause();
            else if (!seeking) { hidePanel(); return; }
        } else {
            switch (panel.action()) {
                case GUIDE: openGuide(eventTime); return;
                case LIVE: returnLive(); return;
                case QUALITY: if (!seeking) panel.quality(true); break;
                case TOGGLE: togglePause(); break;
            }
        }
        deferHide();
    }

    private void togglePause() {
        if (seeking) {
            stayPaused = !stayPaused;
            if (!tuning) player.pauseAtTarget(stayPaused);
            panel.pauseAtTarget(stayPaused);
        } else player.togglePause();
    }

    private void seek(int direction) {
        if (!seeking && (tuning || !player.playing())) return;
        if (!panel.controls()) showPanel(true);
        Tune current = displayed();
        Tune next = current.step(schedules.state(current.channel.code).guide(), direction,
                System.currentTimeMillis());
        if (BuildConfig.DEBUG) Log.d("VeluneRemote", "timeline direction=" + direction
                + " result=" + (next == current ? "edge" : next.isReplay() ? "replay" : "live"));
        if (next == current) {
            panel.bump(direction);
            deferHide();
            return;
        }
        jump(next, direction);
    }

    private void returnLive() {
        if (player.failed() || (!player.playing() && !seeking)) {
            tune(Tune.live(target.channel), 0);
        } else jump(Tune.live(target.channel), 1);
    }

    private void jump(Tune next, int direction) {
        if (!seeking) stayPaused = player.paused();
        player.silence();
        seekDirection = direction;
        seeking = tuning = true;
        target = next;
        ui.removeCallbacks(hidePanel);
        ui.removeCallbacks(tunePending);
        if (panel.controls()) panel.seekTo(next, direction);
        // Immediate feedback, one command for the last target of a rapid burst.
        ui.postDelayed(tunePending, 165);
    }

    private void dismissExit() {
        exit.hide();
        root.requestFocus();
    }

    private boolean exitKey(int code, boolean press) {
        if (code == KEYCODE_BACK) return false; // system callback handles both Back paths
        if (!press) return true;
        switch (code) {
            case KEYCODE_DPAD_LEFT: case KEYCODE_DPAD_RIGHT:
                exit.select(code == KEYCODE_DPAD_RIGHT);
                break;
            case KEYCODE_DPAD_CENTER: case KEYCODE_ENTER: case KEYCODE_NUMPAD_ENTER:
                exit.press();
                if (exit.exits()) finishAndRemoveTask();
                else dismissExit();
                break;
            case KEYCODE_ESCAPE: case KEYCODE_MENU: case KEYCODE_GUIDE:
                dismissExit();
                break;
            default: break;
        }
        return true;
    }

    private void cancelNumber() {
        ui.removeCallbacks(finishNumber);
        number.cancel();
        numberView.hide();
    }

    private void selectNumber(Channel channel) {
        cancelNumber();
        if (channel == null) return;
        if (menu.open()) closeGuide();
        Tune live = Tune.live(channel);
        if (!live.sameProgram(target) || player.failed()) tune(live, 0);
        else showPanel(false);
    }

    private void switchChannel(int delta) {
        int n = Channel.ALL.size();
        int index = (Channel.indexOf(target.channel.code) + delta + n) % n;
        tune(Tune.live(Channel.ALL.get(index)), 150);
    }

    private void back() {
        if (exit.open()) dismissExit();
        else if (number.active()) cancelNumber();
        else if (menu.open()) {
            if (!menu.cursor.back()) closeGuide();
            else menu.update();
        } else if (panel.choosingQuality()) {
            panel.quality(false);
            deferHide();
        } else if (panel.controls()) hidePanel();
        else if (target.isReplay()) returnLive();
        else {
            hidePanel();
            exit.show();
        }
    }

    // API 23–32 deliver the system back key here. API 33+ registers its callback in onCreate.
    @SuppressLint("GestureBackNavigation")
    @Override public void onBackPressed() { back(); }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        boolean down = event.getAction() == ACTION_DOWN;
        boolean press = down && event.getRepeatCount() == 0;
        if (!active) return super.dispatchKeyEvent(event);
        if (exit.open() && code != KEYCODE_VOLUME_UP && code != KEYCODE_VOLUME_DOWN
                && code != KEYCODE_VOLUME_MUTE) {
            return exitKey(code, press) || super.dispatchKeyEvent(event);
        }
        if (code >= KEYCODE_0 && code <= KEYCODE_9) {
            if (press) {
                ui.removeCallbacks(finishNumber);
                Channel channel = number.enter(code - KEYCODE_0, event.getEventTime());
                if (channel != null) selectNumber(channel);
                else {
                    numberView.show(number.digit());
                    ui.postDelayed(finishNumber, ChannelNumber.WAIT_MS);
                }
            }
            return true;
        }
        if (press && number.active()) {
            switch (code) {
                case KEYCODE_DPAD_CENTER: case KEYCODE_ENTER: case KEYCODE_NUMPAD_ENTER:
                    selectNumber(number.finish());
                    return true;
                case KEYCODE_DPAD_LEFT: case KEYCODE_DPAD_RIGHT: case KEYCODE_DPAD_UP: case KEYCODE_DPAD_DOWN:
                case KEYCODE_CHANNEL_UP: case KEYCODE_CHANNEL_DOWN: case KEYCODE_PAGE_UP: case KEYCODE_PAGE_DOWN:
                case KEYCODE_MENU: case KEYCODE_GUIDE:
                    cancelNumber();
                    break;
            }
        }
        switch (code) {
            case KEYCODE_ESCAPE:
                if (press) back();
                return true;
            case KEYCODE_MENU: case KEYCODE_GUIDE:
                if (press) {
                    if (menu.open()) closeGuide();
                    else openGuide(event.getEventTime());
                }
                return true;
            case KEYCODE_PAGE_UP: case KEYCODE_PAGE_DOWN:
                if (press) {
                    if (!menu.open()) openGuide(event.getEventTime());
                    menu.cursor.jumpToNetwork(code == KEYCODE_PAGE_DOWN);
                    requestSelected();
                    menu.update();
                }
                return true;
            case KEYCODE_DPAD_CENTER: case KEYCODE_ENTER: case KEYCODE_NUMPAD_ENTER:
                if (press) {
                    if (menu.open()) confirmGuide();
                    else if (!tuning && player.failed()) tune(target, 0);
                    else if (panel.controls()) confirmPanel(event.getEventTime());
                    else if (seeking || stage == Stage.PLAYING || stage == Stage.PAUSED) showPanel(true);
                    else openGuide(event.getEventTime());
                }
                return true;
            case KEYCODE_DPAD_LEFT: case KEYCODE_DPAD_RIGHT:
                if (down) {
                    int delta = code == KEYCODE_DPAD_LEFT ? -1 : 1;
                    if (menu.open()) {
                        if (press) moveFocus(true, delta);
                    } else if (panel.controls() && !panel.timeline()) {
                        if (press) panel.move(true, delta);
                        deferHide();
                    } else if (press || event.getEventTime() - lastSeekKey >= 120) {
                        lastSeekKey = event.getEventTime();
                        seek(delta);
                    }
                }
                return true;
            case KEYCODE_DPAD_UP: case KEYCODE_DPAD_DOWN:
            case KEYCODE_CHANNEL_UP: case KEYCODE_CHANNEL_DOWN:
                if (down) {
                    int delta = code == KEYCODE_DPAD_UP || code == KEYCODE_CHANNEL_UP ? -1 : 1;
                    if (menu.open() && (code == KEYCODE_CHANNEL_UP || code == KEYCODE_CHANNEL_DOWN)) {
                        if (press) {
                            menu.cursor.jumpToNetwork(!menu.cursor.channel().isCctv());
                            requestSelected();
                            menu.update();
                        }
                    } else if (menu.open()) moveFocus(false, delta);
                    else if (panel.controls() && (code == KEYCODE_DPAD_UP || code == KEYCODE_DPAD_DOWN)) {
                        if (press || panel.choosingQuality()) panel.move(false, delta);
                        deferHide();
                    } else if (press || event.getRepeatCount() % 3 == 0) switchChannel(delta);
                }
                return true;
            case KEYCODE_MEDIA_PLAY_PAUSE: case KEYCODE_MEDIA_PLAY: case KEYCODE_MEDIA_PAUSE:
                if (press && !menu.open() && target.isReplay() && (seeking || !tuning && player.playing())) {
                    boolean paused = seeking ? stayPaused : player.paused();
                    if (code == KEYCODE_MEDIA_PLAY_PAUSE || (code == KEYCODE_MEDIA_PLAY) == paused) {
                        togglePause();
                        showPanel(true);
                    }
                }
                return true;
            case KEYCODE_MEDIA_FAST_FORWARD: case KEYCODE_MEDIA_REWIND:
                if (press && !menu.open() && !panel.choosingQuality()) {
                    if (panel.controls() && !panel.timeline()) panel.move(false, -1);
                    seek(code == KEYCODE_MEDIA_REWIND ? -1 : 1);
                }
                return true;
            default: return super.dispatchKeyEvent(event);
        }
    }
}
