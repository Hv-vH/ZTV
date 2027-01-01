package com.example.cztvtv;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.view.animation.LinearInterpolator;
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
    private boolean compact;
    private float phase = .5f;

    TuneCover(Context context, Fonts fonts) {
        super(context, fonts);
        setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        pulse.setDuration(1080);
        pulse.setRepeatMode(ValueAnimator.REVERSE);
        pulse.setRepeatCount(ValueAnimator.INFINITE);
        pulse.setInterpolator(new LinearInterpolator());
        pulse.addUpdateListener(animation -> {
            phase = (float) animation.getAnimatedValue();
            invalidate();
        });
    }

    void art(boolean national, Bitmap image) {
        if (national) city = image;
        else river = image;
        if (isShown()) invalidate();
    }

    Bitmap art() {
        return tune != null && tune.channel.isCctv() ? city : river;
    }

    void preview(boolean value) {
        compact = value;
        setImportantForAccessibility(value ? IMPORTANT_FOR_ACCESSIBILITY_NO : IMPORTANT_FOR_ACCESSIBILITY_YES);
        invalidate();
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
        setVisibility(VISIBLE);
        animateMotion(motion);
        invalidate();
    }

    void animateMotion(boolean enabled) {
        if (enabled && waiting && isShown() && motionAllowed()) {
            if (!pulse.isStarted()) pulse.start();
        } else {
            pulse.cancel();
            phase = .5f;
        }
    }

    @Override void hide() {
        animateMotion(false);
        super.hide();
    }

    @Override void drawScreen(Canvas c) {
        c.drawColor(INK);
        if (tune == null) return;
        Bitmap art = art();
        if (art != null) picture(c, art, 0, 0, 960, 540);
        if (compact) {
            c.drawColor(0x46060a10);
            picture(c, fonts.mark, 388, 178, 184, 184);
            return;
        }
        shade(c, fade);
        shade(c, floor);
        brand(c, 49, 45);
        signal(c, 51, 207, COOL);
        text(c, (tune.channel.isCctv() ? "央视" : "浙江") + (tune.isReplay() ? "  /  节目回看" : "  /  电视直播"),
                76, 207, 15, fonts.strong, COOL);
        multiline(c, primary, 47, 263, 490, 43, fonts.strong, FROST, 2, 36);
        if (secondary != null) fit(c, secondary, 51, 317, 490, 18, fonts.regular, 0xffd5dfed);
        if (waiting) {
            box(c, 51, 366, 152, 2.8f, 1.4f, 0x42ffffff);
            box(c, 51 + 106 * phase, 366, 46, 2.8f, 1.4f, COOL);
        }
        text(c, status, 51, waiting ? 392 : 370, waiting ? 14 : 17, fonts.regular, waiting ? 0xffccd6e4 : FROST);
        text(c, help, 51, 493, 13, fonts.regular, 0xffc7d0e0);
    }
}
