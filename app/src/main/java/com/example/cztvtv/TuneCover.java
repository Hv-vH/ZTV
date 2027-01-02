package com.example.cztvtv;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.view.animation.AccelerateDecelerateInterpolator;
import tv.ztv.core.ProgramGuide;
import tv.ztv.core.Tune;

import static com.example.cztvtv.WebPlayer.Stage;

/** The cover never reveals a browser poster or an uninitialised media element. */
@SuppressLint("ViewConstructor") // Constructed from code with a shared font cache, never inflated.
final class TuneCover extends TvCanvas {
    private final LinearGradient fade = new LinearGradient(0, 0, 740, 0,
            new int[]{0xde070c16,0xa3070c16,0x08070c16}, new float[]{0,.51f,1}, Shader.TileMode.CLAMP);
    private final LinearGradient floor = vertical(336, 540, 0x00070c16, 0xc4070c16);
    private final ValueAnimator pulse = ValueAnimator.ofFloat(0, 1);
    private Bitmap river, city;
    private Tune tune;
    private String primary, secondary, status, help;
    private boolean waiting;
    private float compact, phase = .5f;

    TuneCover(Context context, Fonts fonts) {
        super(context, fonts);
        setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        pulse.setDuration(1080);
        pulse.setRepeatMode(ValueAnimator.REVERSE);
        pulse.setRepeatCount(ValueAnimator.INFINITE);
        pulse.setInterpolator(new AccelerateDecelerateInterpolator());
        pulse.addUpdateListener(animation -> {
            phase = (float) animation.getAnimatedValue();
            invalidate();
        });
    }

    void art(boolean national, Bitmap image) {
        if (national) city = image;
        else river = image;
        if (open()) invalidate();
    }

    Bitmap art() {
        return tune != null && tune.channel.isCctv() ? city : river;
    }

    void preview(float amount) {
        float next = smooth((amount - .32f) / .55f);
        if (compact == next) return;
        if ((next > .5f) != (compact > .5f)) {
            setImportantForAccessibility(next > .5f ? IMPORTANT_FOR_ACCESSIBILITY_NO : IMPORTANT_FOR_ACCESSIBILITY_YES);
        }
        compact = next;
        if (open()) invalidate();
    }

    void show(Tune tune, Stage stage, String program, boolean motion) {
        this.tune = tune;
        boolean replay = tune.isReplay();
        primary = replay ? tune.program.title : tune.channel.title;
        secondary = replay ? tune.channel.title + "    " + ProgramGuide.displayDayLabel(tune.position)
                + "    " + ProgramGuide.displayClock(tune.position) : program;
        waiting = stage == Stage.CONNECTING || stage == Stage.PREPARING
                || stage == Stage.RECOVERING || stage == Stage.BUFFERING;
        switch (stage) {
            case BLOCKED: status = "按确定键开始播放"; break;
            case RESTRICTED: status = replay ? "该时段暂不提供回看" : "该节目暂不提供在线播放"; break;
            case FAILED: status = replay ? "暂时无法播放这档节目" : "暂时无法连接频道"; break;
            case RECOVERING: status = "正在重新连接"; break;
            case PREPARING: status = replay ? "正在缓冲回看画面" : "正在缓冲直播画面"; break;
            case BUFFERING: status = "正在缓冲"; break;
            default: status = replay ? "正在准备回看" : "正在连接直播";
        }
        help = waiting ? "菜单  选择频道" : replay ? "OK  重试       返回  看直播" : "OK  重试       菜单  选择频道";
        if (stage == Stage.RESTRICTED) help = replay ? "返回  看直播       菜单  选择其他节目" : "菜单  选择其他频道";
        setContentDescription(primary + "  " + status + "  " + help);
        coverNow(true);
        animateMotion(motion);
        invalidate();
    }

    void animateMotion(boolean enabled) {
        if (enabled && waiting && open() && Motion.durationScale(getContext()) > 0) {
            if (!pulse.isStarted()) {
                pulse.setDuration(Motion.duration(getContext(), 1080));
                pulse.start();
            }
        } else {
            pulse.cancel();
            phase = .5f;
        }
    }

    @Override void hide() {
        animateMotion(false);
        coverNow(false);
    }

    @Override void transition(float amount) { /* synchronous cover */ }

    @Override void drawScreen(Canvas c) {
        c.drawColor(INK);
        if (tune == null) return;
        Bitmap art = art();
        if (art != null) picture(c, art, 0, 0, 960, 540);
        // Use the same progress as the video window, even on a mid-flight reversal.
        // The opaque artwork stays in place until the player verifies a frame.
        if (compact < 1) {
            int save = c.getSaveCount();
            if (compact > 0) c.saveLayerAlpha(0, 0, 960, 540, Math.round(255 * (1 - compact)));
            drawDetails(c);
            c.restoreToCount(save);
        }
        if (compact > 0) {
            c.drawColor(opacity(0x46060a10, compact));
            float half = 72 + 20 * compact;
            picture(c, fonts.mark, 480 - half, 270 - half, 2 * half, 2 * half, compact);
        }
    }

    private void drawDetails(Canvas c) {
        shade(c, fade);
        shade(c, floor);
        brand(c, 49, 45);
        signal(c, 51, 207, COOL);
        text(c, (tune.channel.isCctv() ? "央视" : "浙江") + (tune.isReplay() ? "  /  节目回看" : "  /  电视直播"),
                76, 207, 15, fonts.strong, COOL);
        multiline(c, primary, 47, 263, 490, 43, fonts.strong, FROST, 2, 36);
        if (secondary != null) fit(c, secondary, 51, 317, 490, 18, fonts.regular, 0xffd5dfed);
        if (waiting) {
            float travel = phase * (1 - phase) * 4;
            float length = 21 + 42 * travel, head = 51 + (152 - length) * phase;
            box(c, 51, 366, 152, 3, 1.5f, 0x42ffffff);
            box(c, head - 2, 364, length + 4, 7, 3.5f, 0x2685d9ff);
            box(c, head, 366, length, 3, 1.5f, COOL);
            box(c, head + length * .27f, 366, length * .46f, 2, 1, 0xaaffffff);
        }
        text(c, status, 51, waiting ? 392 : 370, waiting ? 14 : 17, fonts.regular, waiting ? 0xffccd6e4 : FROST);
        text(c, help, 51, 493, 13, fonts.regular, 0xffc7d0e0);
    }
}
