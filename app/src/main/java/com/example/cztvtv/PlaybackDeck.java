package com.example.cztvtv;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Log;
import android.widget.FrameLayout;

import androidx.webkit.WebViewFeature;

import tv.ztv.core.Channel;
import tv.ztv.core.PlaybackInfo;
import tv.ztv.core.Tune;

import static com.example.cztvtv.WebPlayer.Stage;

/**
 * Keep one CCTV document across provider changes. While Zhejiang is on screen the
 * national player can initialize, muted, then pause. Never run two CCTV documents.
 * Older WebViews without independent mute use just one page.
 */
final class PlaybackDeck {
    private static final long RECENT_LIVE_MS = 6000;
    private final WebPlayer.Listener listener;
    private final FrameLayout surface;
    private final SharedPreferences history;
    private final Slot local, national;
    private Slot current;
    private boolean active;
    private boolean dual;
    private boolean soundPending;
    private long requested;
    private long audioGeneration;
    private String lastNational;
    private Channel highlighted;
    private Channel preferred;
    private final Runnable preview = this::prepareHighlighted;

    PlaybackDeck(FrameLayout surface, WebPlayer.Listener listener) {
        this.listener = listener;
        this.surface = surface;
        history = surface.getContext().getSharedPreferences("playback", Context.MODE_PRIVATE);
        String first = Channel.ALL.get(Channel.FIRST_CCTV).code;
        lastNational = history.getString("national", first);
        if (Channel.indexOf(lastNational) < Channel.FIRST_CCTV) lastNational = first;
        local = new Slot(surface);
        national = new Slot(surface);
        current = local;
    }

    private final class Slot implements WebPlayer.Listener {
        final WebPlayer player;
        Tune pending;
        boolean warm;
        boolean parked;
        long since;

        Slot(FrameLayout surface) {
            player = new WebPlayer(surface, this);
        }

        @Override public void onFrameInfo(PlaybackInfo info) {
            if (active && current == this && !warm && pending == null) listener.onFrameInfo(info);
        }

        @Override public void onControlsReady() {
            if (!active || !warm) return;
            if (current != this) {
                if (preferred != null && player.current().channel != preferred) prepare(preferred);
                return;
            }
            if (pending == null || pending.sameProgram(player.current())) return;
            Tune next = pending;
            pending = null;
            warm = false;
            player.warming(false);
            if (BuildConfig.DEBUG) Log.d("VelunePlayer", "retarget warm page after " + (now() - requested));
            player.play(next, false, false);
        }

        @Override public void onStage(Stage stage) {
            if (!active) return;
            boolean good = stage == Stage.PLAYING || stage == Stage.PAUSED;
            if (warm) {
                if (!good && !player.failed()) return;
                warm = false;
                player.warming(false);
                if (BuildConfig.DEBUG) Log.d("VeluneWarm", "result=" + stage + " ms=" + (now() - since));
                if (pending != null && current == this) {
                    Tune next = pending;
                    pending = null;
                    if (!next.sameProgram(player.current())) {
                        player.play(next, false, false);
                        return;
                    }
                } else {
                    if (preferred != null && player.current().channel != preferred && (good || stage == Stage.RESTRICTED)) {
                        prepare(preferred);
                        return;
                    }
                    if (good) park();
                    else if (stage != Stage.RESTRICTED) clear();
                    return;
                }
            }
            if (current != this) return;
            if (good) {
                player.show();
                if (player.current().channel.isCctv() && !lastNational.equals(player.current().channel.code)) {
                    lastNational = player.current().channel.code;
                    history.edit().putString("national", lastNational).apply();
                }
                if (BuildConfig.DEBUG) Log.d("VelunePlayer", "displayMs=" + (now() - requested)
                        + " channel=" + player.current().channel.code + " replay=" + player.current().isReplay());
            }
            listener.onStage(stage);
            if (good && current == this && active && !soundPending) {
                // The host has now hidden its cover. Let that draw run before releasing audio.
                long ticket = ++audioGeneration;
                if (stage == Stage.PLAYING) surface.postOnAnimation(() -> {
                    if (active && current == this && ticket == audioGeneration) player.enableSound();
                });
                if (this == local && dual && national.player.current() == null) {
                    national.prepare(Channel.byCode(lastNational));
                }
            }
        }

        void prepare(Channel channel) {
            preferred = null;
            warm = true;
            parked = false;
            player.warming(true);
            since = now();
            player.play(Tune.live(channel), false, false);
        }

        void park() {
            player.park();
            parked = true;
            since = now();
        }

        boolean fresh(Tune next) {
            return parked && !next.isReplay() && next.sameProgram(player.current())
                    && now() - since < RECENT_LIVE_MS && player.canResume();
        }

        void clear() {
            pending = null;
            warm = parked = false;
            player.warming(false);
            player.suspend();
        }
    }

    // Wait for the guide cursor to settle. An unconfirmed choice must never change
    // the foreground player, its audio, or the saved last-watched channel.
    void highlight(Channel channel) {
        if (channel == highlighted) return;
        surface.removeCallbacks(preview);
        preferred = null;
        highlighted = channel;
        if (channel != null && channel.isCctv() && current == local && dual
                && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            surface.postDelayed(preview, 420);
        }
    }

    private void prepareHighlighted() {
        if (!active || current != local || !local.player.playing() || highlighted == null || !dual) return;
        Tune next = Tune.live(highlighted);
        if (national.fresh(next)) return;
        if (national.warm) {
            if (!next.sameProgram(national.player.current())) {
                preferred = highlighted;
                if (national.player.info().canSwitch) national.onControlsReady();
            }
        } else if (!national.player.failed() || !next.sameProgram(national.player.current())) {
            national.prepare(highlighted);
        }
    }

    void play(Tune next, boolean seek, boolean pauseAfter) {
        highlight(null);
        active = true;
        soundPending = false;
        audioGeneration++;
        requested = now();
        dual = WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO);
        Slot selected = dual && next.channel.isCctv() ? national : local;
        if (current != selected) {
            current.pending = null;
            if (current == national && current.player.playing()) current.park();
            else if (!current.warm) current.clear();
            current = selected;
        }
        if (current.warm) {
            current.pending = next;
            if (BuildConfig.DEBUG) Log.d("VelunePlayer", "joining warm page");
            if (current.player.info().canSwitch) current.onControlsReady();
            return;
        }
        if (current.parked) {
            boolean fresh = current.fresh(next);
            current.parked = false;
            if (fresh) {
                current.player.resumeParked();
                return;
            }
        }
        if (seek && current.player.playing() && next.sameProgram(current.player.current())
                && next.position == current.player.resumable().position) {
            // A quick left-right can cancel a pending jump before it reached the website.
            // Keep the verified frame and decoder, including the previous pause state.
            if (next.isReplay() && current.player.paused() != pauseAfter) current.player.togglePause();
            else current.onStage(current.player.paused() ? Stage.PAUSED : Stage.PLAYING);
            return;
        }
        if (current.player.failed() && !seek) current.player.retry(next);
        else current.player.play(next, seek, pauseAfter && next.isReplay());
        if (current == local && dual && national.player.current() == null
                && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            national.prepare(Channel.byCode(lastNational));
        }
    }

    void silence() {
        soundPending = true;
        audioGeneration++;
        current.player.silence();
    }

    void suspend() {
        active = false;
        highlight(null);
        audioGeneration++;
        local.clear();
        national.clear();
        current = local;
    }

    Tune current() { return current.pending != null ? current.pending : current.player.current(); }
    Tune resumable() { return current.pending != null ? current.pending : current.player.resumable(); }
    boolean failed() { return current.pending == null && current.player.failed(); }
    boolean playing() { return current.pending == null && current.player.playing(); }
    boolean paused() { return current.player.paused(); }
    String deferredQuality() { return current.player.deferredQuality(); }
    PlaybackInfo info() { return current.player.info(); }
    void select(String id) { current.player.select(id); }
    void togglePause() { current.player.togglePause(); }
    void pauseAtTarget(boolean value) { current.player.pauseAtTarget(value); }
    private static long now() { return SystemClock.elapsedRealtime(); }
}
