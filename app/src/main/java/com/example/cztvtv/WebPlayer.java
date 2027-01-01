package com.example.cztvtv;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import androidx.webkit.WebMessageCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;

import tv.ztv.core.PlaybackWatchdog;
import tv.ztv.core.PlaybackWatchdog.Decision;
import tv.ztv.core.PlaybackWatchdog.Sample;
import tv.ztv.core.PlaybackInfo;
import tv.ztv.core.Tune;
import tv.ztv.core.ReplayCursor;

/** Owns one foreground WebView and a cancellable, independently timed playback session. */
final class WebPlayer {
    enum Stage { CONNECTING, PREPARING, BUFFERING, PLAYING, PAUSED, RECOVERING, FAILED, RESTRICTED, BLOCKED }
    interface Listener {
        void onStage(Stage stage);
        void onFrameInfo(PlaybackInfo info);
        default void onControlsReady() {}
    }

    private String tag = "VelunePlayer";
    private static final String READ = "window.__ztvPlayer ? window.__ztvPlayer.read() : null";
    private final FrameLayout surface;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ReplayCursor replayCursor = new ReplayCursor();
    private final PlaybackWatchdog guard = new PlaybackWatchdog();
    private final String adapter;
    private String install;
    private final Runnable checkDeadline = this::tick;
    private final Runnable read = this::poll;
    private WebView page;
    private String userAgent;
    private Tune tune;
    private Tune document;
    private boolean installed;
    private boolean inFlight;
    private boolean foreground;
    private boolean recovered;
    private boolean paused;
    private boolean ready;
    private long token;
    private long started;
    private long firstShiftWait;
    private boolean shifting;
    private boolean rendererRecovery;
    private boolean muted;
    private boolean nativeMute;
    private boolean pauseOnFrame;
    private boolean allowBuffered;
    private boolean parked;
    private long position;
    private Stage stage;
    private PlaybackInfo info = PlaybackInfo.EMPTY;
    private String quality;
    private String deferredQuality;

    WebPlayer(FrameLayout surface, Listener listener) {
        this.surface = surface;
        this.listener = listener;
        try (InputStream input = surface.getContext().getAssets().open("player.js");
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int n;
            while ((n = input.read(buffer)) != -1) output.write(buffer, 0, n);
            adapter = output.toString("UTF-8");
        } catch (IOException error) {
            throw new IllegalStateException("Missing playback adapter", error);
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void createPage() {
        Context context = surface.getContext();
        page = new WebView(context);
        if (tune.channel.isCctv() && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            WebViewCompat.setProfile(page, "CCTV");
            if (BuildConfig.DEBUG) Log.d(tag, "using independent CCTV profile");
        }
        nativeMute = WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO);
        muted = false;
        silence();
        page.setBackgroundColor(Color.BLACK);
        page.setFocusable(false);
        page.setFocusableInTouchMode(false);
        page.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        page.setOverScrollMode(View.OVER_SCROLL_NEVER);
        page.setVerticalScrollBarEnabled(false);
        page.setHorizontalScrollBarEnabled(false);
        WebSettings settings = page.getSettings();
        userAgent = settings.getUserAgentString();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setSupportZoom(false);
        if (tune.channel.isCctv() && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(page, "VeluneFrame", Collections.singleton("https://tv.cctv.com"),
                    (webView, message, origin, mainFrame, reply) -> {
                        if (!mainFrame || webView != page || !foreground || ready || paused || !guard.accepts(token)
                                || message.getType() != WebMessageCompat.TYPE_STRING
                                || document == null || !document.matchesPage(webView.getUrl())) return;
                        acceptFrame(message.getData());
                    });
        }
        page.setWebViewClient(new Client());
        page.setWebChromeClient(new WebChromeClient() {
            private final Bitmap poster = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
            @Override public Bitmap getDefaultVideoPoster() { return poster; }
        });
        // The most recently verified page remains in front during another page's first draw.
        surface.addView(page, 0, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    private final class Client extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest request) {
            return request.isForMainFrame() && (v != page || tune == null || !tune.matchesPage(request.getUrl().toString()));
        }

        @Override public boolean shouldOverrideUrlLoading(WebView v, String url) {
            return v != page || tune == null || !tune.matchesPage(url);
        }

        @Override public void onPageStarted(WebView v, String url, Bitmap favicon) {
            if (v == page && !shifting && document != null && document.matchesPage(url)) {
                installed = false;
                schedule(150);
            }
        }

        @Override public void onPageCommitVisible(WebView v, String url) {
            if (v == page && tune != null && tune.matchesPage(url)) schedule(0);
        }

        @Override public void onPageFinished(WebView v, String url) {
            if (v == page && tune.matchesPage(url) && !ready) schedule(0);
        }

        @Override public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError err) {
            if (req.isForMainFrame() && err.getErrorCode() != ERROR_UNKNOWN) failPage(v, req);
        }

        @Override public void onReceivedHttpError(WebView v, WebResourceRequest req, WebResourceResponse res) {
            if (req.isForMainFrame() && res.getStatusCode() >= 400) failPage(v, req);
        }

        private void failPage(WebView v, WebResourceRequest req) {
            if (v == page && guard.accepts(token) && tune.matchesPage(req.getUrl().toString())) {
                apply(guard.sample(Sample.ERROR, 0, now()));
            }
        }

        @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail details) {
            if (v != page) return true;
            boolean retry = foreground && !rendererRecovery && !failed();
            cancel();
            releasePage(true);
            if (retry) {
                rendererRecovery = true;
                setStage(Stage.RECOVERING);
                handler.post(() -> { if (foreground) load(resumable(), true); });
            } else if (foreground) {
                setStage(Stage.FAILED);
            }
            return true;
        }
    }

    void play(Tune next, boolean jump, boolean pauseAfter) {
        foreground = true;
        rendererRecovery = false;
        pauseOnFrame = pauseAfter;
        if (jump && shifting && guard.accepts(token) && next.sameProgram(tune)
                && next.position == tune.position) return;
        long seconds = jump && canSeekLocally(next) ? (next.position - resumable().position) / 1000 : 0;
        boolean reuse = page != null && tune != null && tune.channel.isCctv() && next.channel.isCctv()
                && (parked || tune.channel != next.channel || tune.isReplay() || next.isReplay())
                && installed && (playing() || shifting || (!ready && info.canSwitch && guard.accepts(token))
                        || (stage == Stage.RESTRICTED && !tune.sameProgram(next)))
                && document != null && document.matchesPage(page.getUrl());
        begin(next, false, now());
        allowBuffered = seconds != 0;
        if (!reuse) {
            navigate();
            return;
        }
        installed = shifting = true;
        long expected = token;
        // Some WebViews never call back during a hung page. The independent deadline remains armed.
        page.evaluateJavascript("window.__ztvPlayer && window.__ztvPlayer.shift('"
                        + next.channel.code + "'," + next.position / 1000 + "," + jump + "," + seconds + "," + token + ")",
                value -> {
                    if (!guard.accepts(expected)) return;
                    if ("true".equals(value)) {
                        if (BuildConfig.DEBUG) Log.d(tag, "inPage channel=" + next.channel.code
                                + " replay=" + next.isReplay() + " offset=" + (next.isReplay() ?
                                (next.position - next.program.startTime) / 1000 : 0));
                        schedule(35);
                    } else navigate();
                });
    }

    private void load(Tune next, boolean recovery) {
        if (!foreground) return;
        begin(next, recovery, now());
        navigate();
    }

    private void begin(Tune next, boolean recovery, long start) {
        cancel();
        silence();
        if (tune == null || tune.channel != next.channel) quality = null;
        else if (deferredQuality != null) quality = deferredQuality;
        deferredQuality = null;
        tune = next;
        allowBuffered = parked = false;
        replayCursor.reset();
        position = next.position;
        recovered = recovery;
        info = PlaybackInfo.EMPTY;
        installed = ready = paused = inFlight = shifting = false;
        firstShiftWait = 0;
        started = start;
        token = guard.start(started, recovery);
        if (document != null) updateInstallScript();
        stage = null;
        setStage(recovery ? Stage.RECOVERING : Stage.CONNECTING);
        handler.postDelayed(checkDeadline, 500);
    }

    private void updateInstallScript() {
        install = adapter + "(false," + JSONObject.quote(document.url) + "," + (!nativeMute && muted) + "," + token + ")";
    }

    private void navigate() {
        document = tune;
        shifting = installed = false;
        if (page == null) createPage();
        else page.stopLoading();
        updateInstallScript();
        // Request the desktop layout on television so the official quality and time controls exist.
        String ua = tune.channel.isCctv() ? userAgent.replaceFirst("\\(Linux;[^)]*\\)", "(X11; Linux x86_64)")
                .replace(" Mobile ", " ").replace("Version/4.0 ", "") : userAgent;
        if (!ua.equals(page.getSettings().getUserAgentString())) page.getSettings().setUserAgentString(ua);
        // Only the CCTV player is visible. Do not download the page's navigation images.
        if (page.getSettings().getBlockNetworkImage() != tune.channel.isCctv()) {
            page.getSettings().setBlockNetworkImage(tune.channel.isCctv());
        }
        page.loadUrl(tune.url);
        schedule(90);
        if (BuildConfig.DEBUG) Log.d(tag, "load channel=" + tune.channel.code + " replay=" + tune.isReplay());
    }

    private void schedule(long delay) {
        if (!foreground || inFlight || !guard.accepts(token) || paused) return;
        handler.removeCallbacks(read);
        handler.postDelayed(read, delay);
    }

    private void poll() {
        if (!foreground || !guard.accepts(token) || inFlight || page == null || paused) return;
        if (!document.matchesPage(page.getUrl())) {
            schedule(250);
            return;
        }
        long expected = token;
        boolean hadFrame = ready;
        inFlight = true;
        page.evaluateJavascript(installed ? READ : install, raw -> {
            if (!guard.accepts(expected) || !foreground) return;
            inFlight = false;
            if (paused) return;
            if (!hadFrame && ready) {
                // This poll started before a newer compositor notification won the race.
                schedule(300);
                return;
            }
            if (raw == null || "null".equals(raw)) {
                installed = false;
                schedule(160);
                return;
            }
            try {
                PlaybackInfo next = new PlaybackInfo(raw);
                installed = true;
                if (shifting && !ready && next.needsFreshPage(now() - started)) {
                    freshPage();
                    return;
                }
                if (!ready && next.sample == Sample.PENDING && stage == Stage.CONNECTING) {
                    setStage(Stage.PREPARING);
                }
                if (next.sample == Sample.PLAYING && !matches(next)) {
                    // Never label a silent fallback to live as successful replay.
                    if (firstShiftWait == 0) firstShiftWait = now();
                    if (now() - firstShiftWait >= 3500 && shifting) {
                        freshPage();
                    } else if (now() - firstShiftWait >= 3500) apply(Decision.FAILURE);
                    else schedule(300);
                    return;
                }
                firstShiftWait = 0;
                accept(next, expected);
            } catch (JSONException invalid) {
                installed = false;
            }
            if (guard.accepts(expected)) schedule(ready ? (tune.isReplay() ? 600 : 1000) : 50);
        });
    }

    private boolean matches(PlaybackInfo next) {
        return next.matches(tune, shifting, !ready && !(allowBuffered && next.localSeek))
                && (ready || !next.localSeek || allowBuffered);
    }

    private void acceptFrame(String message) {
        try {
            PlaybackInfo frame = PlaybackInfo.frame(message, token);
            if (frame == null || !tune.channel.code.equals(frame.channel) || !matches(frame)) return;
            if (BuildConfig.DEBUG) Log.d(tag, "frame signal ms=" + (now() - started));
            installed = true;
            long expected = token;
            accept(frame, expected);
            if (guard.accepts(expected)) schedule(300);
        } catch (JSONException ignored) {
            // A malformed page message cannot control the player. Keep the deadline and polling.
        }
    }

    private void accept(PlaybackInfo next, long expected) {
        if (next.sample == Sample.PLAYING && !next.choices.isEmpty() && !ready && quality != null
                && !next.isSelected(quality)) {
            select(quality);
        }
        if (next.sample == Sample.PLAYING || !ready) info = next;
        if (!ready && next.sample == Sample.PENDING && next.canSwitch) {
            listener.onControlsReady();
            if (!guard.accepts(expected)) return;
        }
        if (next.sample == Sample.PLAYING) position = replayCursor.update(tune, next);
        apply(guard.sample(next.sample, next.time, now()));
        if (guard.accepts(expected) && next.sample == Sample.PLAYING) listener.onFrameInfo(next);
    }

    // Invalidate pending callbacks without restarting the original connection deadline.
    private void freshPage() {
        begin(tune, recovered, started);
        navigate();
    }

    private void tick() {
        if (!foreground || !guard.accepts(token)) return;
        if (shifting && !ready && now() - started >= 9500) {
            freshPage();
            return;
        }
        long expected = token;
        apply(guard.tick(now()));
        if (guard.accepts(expected)) handler.postDelayed(checkDeadline, ready ? 1500 : 500);
    }

    private void apply(Decision decision) {
        switch (decision) {
            case READY:
                if (!ready && BuildConfig.DEBUG) {
                    Log.d(tag, "firstFrameMs=" + (now() - started) + " channel=" + tune.channel.code
                            + " replay=" + tune.isReplay() + " size=" + info.width + "x" + info.height);
                }
                if (!ready && page != null) {
                    if (BuildConfig.DEBUG && info.localSeek) Log.d(tag, "jump served from buffer");
                    page.evaluateJavascript("window.__ztvPlayer && window.__ztvPlayer.reveal()", null);
                }
                ready = true;
                shifting = false;
                if (pauseOnFrame && tune.isReplay()) {
                    pauseOnFrame = false;
                    paused = true;
                    guard.pause(true, now());
                    page.evaluateJavascript("window.__ztvPlayer && window.__ztvPlayer.toggle(true)", null);
                    setStage(Stage.PAUSED);
                } else setStage(Stage.PLAYING);
                break;
            case BUFFERING: setStage(Stage.BUFFERING); break;
            case RECOVER:
                setStage(Stage.RECOVERING);
                handler.postDelayed(() -> load(resumable(), true), 350);
                break;
            case FAILURE: case BLOCKED: case RESTRICTED:
                cancel();
                // A late page load must not start playing behind a terminal error.
                if (page != null && (decision == Decision.BLOCKED || decision == Decision.RESTRICTED)) {
                    page.evaluateJavascript("window.__ztvPlayer && window.__ztvPlayer.park(true)", null);
                } else if (page != null) {
                    page.stopLoading();
                    page.loadUrl("about:blank");
                }
                // The listener may immediately reuse or destroy the page.
                setStage(decision == Decision.RESTRICTED ? Stage.RESTRICTED
                        : decision == Decision.BLOCKED ? Stage.BLOCKED : Stage.FAILED);
                break;
            default: break;
        }
    }

    private void setStage(Stage value) {
        if (stage == value) return;
        stage = value;
        if (stage != Stage.PLAYING) silence();
        if (BuildConfig.DEBUG) Log.d(tag, "stage=" + value);
        listener.onStage(value);
    }

    void retry(Tune next) {
        if (stage != Stage.BLOCKED || page == null || document == null || !document.matchesPage(page.getUrl())
                || !next.sameProgram(tune) || !installed) {
            play(next, false, false);
            return;
        }
        begin(next, false, now());
        long expected = token;
        page.evaluateJavascript("window.__ztvPlayer && window.__ztvPlayer.resume(" + token + ")", result -> {
            if (!guard.accepts(expected)) return;
            if ("true".equals(result)) schedule(0);
            else navigate();
        });
    }

    boolean failed() { return stage == Stage.FAILED || stage == Stage.RESTRICTED || stage == Stage.BLOCKED; }
    boolean playing() { return stage == Stage.PLAYING || stage == Stage.PAUSED; }
    boolean paused() { return paused; }
    String deferredQuality() { return deferredQuality; }
    PlaybackInfo info() { return info; }
    Tune current() { return tune; }

    Tune resumable() {
        if (tune == null || !tune.isReplay()) return tune;
        return tune.at(position);
    }

    void pauseAtTarget(boolean value) {
        if (!ready && tune != null && tune.isReplay()) pauseOnFrame = value;
    }

    void togglePause() {
        if (!playing() || !tune.isReplay() || page == null) return;
        paused = !paused;
        guard.pause(paused, now());
        page.evaluateJavascript("window.__ztvPlayer && window.__ztvPlayer.toggle(" + paused + ")", null);
        setStage(paused ? Stage.PAUSED : Stage.PLAYING);
        if (paused) {
            handler.removeCallbacks(read);
        } else {
            if (deferredQuality != null) {
                String pending = deferredQuality;
                deferredQuality = null;
                select(pending);
            }
            schedule(0);
        }
    }

    void select(String id) {
        if (page == null || !PlaybackInfo.validId(id) || !guard.accepts(token)) return;
        if (paused) {
            // Rebuilding the provider stream can resume audio. Honour pause until the user resumes.
            deferredQuality = info.isSelected(id) ? null : id;
            return;
        }
        if (info.isSelected(id)) return;
        long expected = token;
        page.evaluateJavascript("window.__ztvPlayer && window.__ztvPlayer.select('" + id + "')", result -> {
            if (!guard.accepts(expected)) return;
            if ("true".equals(result)) {
                quality = id;
                if (BuildConfig.DEBUG) Log.d(tag, "quality=" + id);
            }
            schedule(180);
        });
    }

    private boolean canSeekLocally(Tune next) {
        if (page == null || !playing() || !next.isReplay() || !next.sameProgram(tune)) return false;
        long delta = next.position - resumable().position;
        return delta != 0 && (delta < 0 ? info.bufferedBefore > -delta + 200 : info.bufferedAfter > delta + 200);
    }

    void warming(boolean value) { tag = value ? "VeluneWarm" : "VelunePlayer"; }

    boolean canResume() {
        return page != null && document != null && document.matchesPage(page.getUrl()) && installed;
    }

    void show() {
        if (page != null) page.bringToFront();
    }

    void silence() {
        if (page == null || muted) return;
        muted = true;
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) WebViewCompat.setAudioMuted(page, true);
        else if (installed) {
            updateInstallScript();
            page.evaluateJavascript("window.__ztvPlayer && window.__ztvPlayer.mute(true)", null);
        }
    }

    void enableSound() {
        if (stage != Stage.PLAYING || page == null || !muted || parked) return;
        muted = false;
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) WebViewCompat.setAudioMuted(page, false);
        else {
            updateInstallScript();
            page.evaluateJavascript("window.__ztvPlayer && window.__ztvPlayer.mute(false)", null);
        }
        if (BuildConfig.DEBUG) Log.d(tag, "audible channel=" + tune.channel.code);
    }

    void park() {
        silence();
        if (page != null && installed) page.evaluateJavascript(
                "window.__ztvPlayer && window.__ztvPlayer.park(true)", null);
        cancel();
        parked = true;
        foreground = false;
    }

    void resumeParked() {
        foreground = true;
        pauseOnFrame = false;
        begin(tune, false, now());
        long expected = token;
        page.evaluateJavascript("window.__ztvPlayer && window.__ztvPlayer.resume(" + token + ")", result -> {
            if (!guard.accepts(expected)) return;
            if ("true".equals(result)) schedule(0);
            else navigate();
        });
    }

    void suspend() {
        foreground = false;
        silence();
        cancel();
        releasePage(false);
        tune = document = null;
        info = PlaybackInfo.EMPTY;
        stage = null;
        parked = paused = ready = installed = shifting = pauseOnFrame = false;
        quality = deferredQuality = null;
    }

    private void cancel() {
        guard.stop();
        handler.removeCallbacksAndMessages(null);
    }

    private void releasePage(boolean gone) {
        if (page == null) return;
        WebView old = page;
        page = null;
        if (!gone) {
            old.stopLoading();
            old.onPause();
        }
        surface.removeView(old);
        old.destroy();
    }

    private static long now() { return SystemClock.elapsedRealtime(); }
}
