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
    private WebPlayer player;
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
        viewingStage = new ViewingStage(this, fonts);
        cover = viewingStage.cover;
        menu = new GuideView(this, fonts, schedules, availability);
        panel = new TransportView(this, fonts, schedules);
        root.addView(viewingStage);
        root.addView(panel);
        root.addView(menu);
        numberView = new NumberView(this, fonts);
        root.addView(numberView);
        player = new WebPlayer(viewingStage.surface, this);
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
        viewingStage.preview(false);
        cancelNumber();
        browsePending = false;
        menu.hide();
        panel.hide();
        cover.hide();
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
        if (player.failed()) player.retry(target);
        else player.play(target);
    }

    private Tune displayed() {
        return tuning || player.current() == null ? target : player.resumable();
    }

    private void showCover() {
        cover.show(target, stage, schedules.currentTitle(target.channel.code), active && !menu.isShown());
    }

    @Override public void onStage(Stage next) {
        if (!active || tuning) return;
        stage = next;
        if (next == Stage.PLAYING || next == Stage.RESTRICTED) {
            availability.update(target, next == Stage.RESTRICTED, System.currentTimeMillis());
        }
        if (menu.isShown()) {
            menu.watch(displayed(), next);
            menu.update(false);
        }
        if (next == Stage.PLAYING || next == Stage.PAUSED) {
            boolean first = cover.getVisibility() == View.VISIBLE;
            cover.hide();
            if (first) {
                getPreferences(MODE_PRIVATE).edit().putString("channel", target.channel.code).apply();
                if (!menu.isShown()) showPanel(false);
            }
            if (panel.controls()) showPanelUpdate();
        } else {
            hidePanel();
            showCover();
        }
    }

    @Override public void onFrameInfo(PlaybackInfo info) {
        if (tuning || !active) return;
        if (target.isReplay() && info.shifted && player.playing()) {
            long position = info.replayPosition(target);
            if (position >= target.end - 1000) {
                tune(Tune.live(target.channel), 0);
                return;
            }
        }
        if (panel.isShown()) showPanelUpdate();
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
        if (menu.isShown()) {
            menu.watch(displayed(), stage);
            menu.update(false);
            if (!browsePending) requestSelected();
        } else if (cover.isShown()) showCover();
        else if (panel.isShown()) showPanelUpdate();
        ui.removeCallbacks(updateGuide);
        ui.postDelayed(updateGuide, schedules.nextUpdateDelay());
    }

    private void requestSelected() {
        browsePending = false;
        if (!active || !menu.isShown()) return;
        GuideCursor cursor = menu.cursor;
        schedules.refreshGuide(cursor.channel().code, cursor.daysAgo(), false);
        if (cursor.daysAgo() > 0) schedules.refreshGuide(cursor.channel().code, false);
    }

    private void openGuide(long eventTime) {
        long started = SystemClock.elapsedRealtimeNanos();
        hidePanel();
        cover.animateMotion(false);
        viewingStage.preview(true);
        menu.show(displayed(), stage, eventTime);
        requestSelected();
        if (BuildConfig.DEBUG) {
            Log.d("VeluneMenu", "open bindUs=" + (SystemClock.elapsedRealtimeNanos() - started) / 1000);
        }
    }

    private void closeGuide() {
        ui.removeCallbacks(browse);
        browsePending = false;
        menu.hide();
        viewingStage.preview(false);
        root.requestFocus();
        cover.animateMotion(active);
    }

    private void moveFocus(boolean horizontal, int delta, boolean smooth) {
        GuideCursor cursor = menu.cursor;
        int previous = cursor.index();
        if (horizontal) cursor.horizontal(delta);
        else cursor.vertical(delta);
        if (previous != cursor.index()) {
            ui.removeCallbacks(browse);
            browsePending = true;
            ui.postDelayed(browse, 120);
        }
        menu.update(smooth);
    }

    private void confirmGuide() {
        GuideCursor cursor = menu.cursor;
        if (cursor.confirmControl()) {
            requestSelected();
            menu.update(false);
        } else if (cursor.area() == GuideCursor.Area.REFRESH) {
            if (cursor.daysAgo() == 0) schedules.refresh(cursor.channel().code, true);
            else schedules.refreshGuide(cursor.channel().code, cursor.daysAgo(), true);
            menu.update(false);
        } else {
            if (cursor.emptyProgramSelection()) {
                schedules.refreshGuide(cursor.channel().code, cursor.daysAgo(), true);
                menu.update(false);
                return;
            }
            Tune selection = cursor.selection(System.currentTimeMillis());
            closeGuide();
            if (!selection.sameProgram(target) || player.failed()) tune(selection, 0);
        }
    }

    private void showPanel(boolean controls) {
        if (tuning || !player.playing() || menu.isShown()) return;
        panel.show(displayed(), player.info(), controls, player.paused(), player.deferredQuality());
        deferHide();
    }

    private void showPanelUpdate() {
        panel.update(displayed(), player.info(), player.paused(), player.deferredQuality());
    }

    private void deferHide() {
        ui.removeCallbacks(hidePanel);
        if (!panel.choosingQuality() && !player.paused()) {
            ui.postDelayed(hidePanel, panel.controls() ? 6500 : 2600);
        }
    }

    private void hidePanel() {
        ui.removeCallbacks(hidePanel);
        panel.hide();
        if (!menu.isShown()) root.requestFocus();
    }

    private void confirmPanel(long eventTime) {
        if (panel.choosingQuality()) {
            player.select(panel.selectedId());
            panel.quality(false);
            showPanelUpdate();
        } else {
            switch (panel.action()) {
                case GUIDE: openGuide(eventTime); return;
                case QUALITY: panel.quality(true); break;
                case LIVE: tune(Tune.live(target.channel), 0); return;
                case PLAY: case PAUSE: player.togglePause(); break;
                case EARLIER: seek(-30); return;
                case LATER: seek(30); return;
            }
        }
        deferHide();
    }

    private void seek(int seconds) {
        if (!target.isReplay()) return;
        Tune current = displayed();
        long time = current.position + seconds * 1000L;
        if (time >= current.end) tune(Tune.live(current.channel), 0);
        else tune(current.at(time), 240);
    }

    private void cancelNumber() {
        ui.removeCallbacks(finishNumber);
        number.cancel();
        numberView.hide();
    }

    private void selectNumber(Channel channel) {
        cancelNumber();
        if (channel == null) return;
        if (menu.isShown()) closeGuide();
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
        if (number.active()) cancelNumber();
        else if (menu.isShown()) {
            if (!menu.cursor.back()) closeGuide();
            else menu.update(false);
        } else if (panel.choosingQuality()) {
            panel.quality(false);
            deferHide();
        } else if (panel.controls()) hidePanel();
        else if (target.isReplay()) tune(Tune.live(target.channel), 0);
        else finishAndRemoveTask();
    }

    // API 23–32 deliver the system back key here. API 33+ registers its callback in onCreate.
    @SuppressLint("GestureBackNavigation")
    @Override public void onBackPressed() { back(); }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        boolean down = event.getAction() == ACTION_DOWN;
        boolean press = down && event.getRepeatCount() == 0;
        if (!active) return super.dispatchKeyEvent(event);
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
                    if (menu.isShown()) closeGuide();
                    else openGuide(event.getEventTime());
                }
                return true;
            case KEYCODE_PAGE_UP: case KEYCODE_PAGE_DOWN:
                if (press) {
                    if (!menu.isShown()) openGuide(event.getEventTime());
                    menu.cursor.jumpToNetwork(code == KEYCODE_PAGE_DOWN);
                    requestSelected();
                    menu.update(false);
                }
                return true;
            case KEYCODE_DPAD_CENTER: case KEYCODE_ENTER: case KEYCODE_NUMPAD_ENTER:
                if (press) {
                    if (menu.isShown()) confirmGuide();
                    else if (!tuning && player.failed()) tune(target, 0);
                    else if (panel.controls()) confirmPanel(event.getEventTime());
                    else if (stage == Stage.PLAYING || stage == Stage.PAUSED) showPanel(true);
                    else openGuide(event.getEventTime());
                }
                return true;
            case KEYCODE_DPAD_LEFT: case KEYCODE_DPAD_RIGHT:
                if (press) {
                    int delta = code == KEYCODE_DPAD_LEFT ? -1 : 1;
                    if (menu.isShown()) moveFocus(true, delta, true);
                    else if (panel.choosingQuality()) {
                        if (delta < 0) panel.quality(false);
                        deferHide();
                    } else if (panel.controls()) {
                        panel.move(delta);
                        deferHide();
                    } else if (target.isReplay()) seek(delta * 30);
                    else if (delta < 0) openGuide(event.getEventTime());
                    else {
                        showPanel(true);
                        if (panel.controls() && !player.info().choices.isEmpty()) panel.move(1);
                    }
                }
                return true;
            case KEYCODE_DPAD_UP: case KEYCODE_DPAD_DOWN:
            case KEYCODE_CHANNEL_UP: case KEYCODE_CHANNEL_DOWN:
                if (down) {
                    int delta = code == KEYCODE_DPAD_UP || code == KEYCODE_CHANNEL_UP ? -1 : 1;
                    if (menu.isShown() && (code == KEYCODE_CHANNEL_UP || code == KEYCODE_CHANNEL_DOWN)) {
                        if (press) {
                            menu.cursor.jumpToNetwork(!menu.cursor.channel().isCctv());
                            requestSelected();
                            menu.update(false);
                        }
                    } else if (menu.isShown()) moveFocus(false, delta, press);
                    else if (panel.choosingQuality()) panel.move(delta);
                    else if (press || event.getRepeatCount() % 3 == 0) switchChannel(delta);
                }
                return true;
            case KEYCODE_MEDIA_PLAY_PAUSE: case KEYCODE_MEDIA_PLAY: case KEYCODE_MEDIA_PAUSE:
                if (press && !menu.isShown() && target.isReplay() && !tuning) {
                    if (code == KEYCODE_MEDIA_PLAY_PAUSE || (code == KEYCODE_MEDIA_PLAY) == player.paused()) {
                        player.togglePause();
                        showPanel(true);
                    }
                }
                return true;
            case KEYCODE_MEDIA_FAST_FORWARD: case KEYCODE_MEDIA_REWIND:
                if (press && !menu.isShown()) seek(code == KEYCODE_MEDIA_REWIND ? -30 : 30);
                return true;
            default: return super.dispatchKeyEvent(event);
        }
    }
}
