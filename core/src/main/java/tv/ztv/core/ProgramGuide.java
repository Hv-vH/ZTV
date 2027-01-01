package tv.ztv.core;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/** A broadcaster day. All instants in the domain are epoch milliseconds, never seconds. */
public final class ProgramGuide {
    public static final long DAY = 86_400_000L;
    private static final long OFFSET = 8 * 3_600_000L;
    private static final String[] TIMES = buildTimes();
    private static final ThreadLocal<DateLabel> LABEL = new ThreadLocal<DateLabel>() {
        @Override protected DateLabel initialValue() { return new DateLabel(); }
    };

    public static final class Program {
        public final String title;
        public final long startTime;
        public final long duration;

        public Program(String title, long startTime, long duration) {
            this.title = title == null ? "" : title.trim();
            this.startTime = startTime;
            this.duration = duration;
        }
    }

    public final String date;
    public final List<Program> programs;
    private final long[] ends;
    private final long dayStart;

    public ProgramGuide(String date, List<Program> input) {
        this.date = date;
        List<Program> sorted = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Program program : input) {
            if (program == null || program.title.isEmpty() || program.startTime <= 0
                    || !date.equals(dateAt(program.startTime))) continue;
            if (seen.add(program.startTime + "\n" + program.title)) sorted.add(program);
        }
        Collections.sort(sorted, (first, second) -> Long.compare(first.startTime, second.startTime));
        this.programs = Collections.unmodifiableList(sorted);
        dayStart = sorted.isEmpty() ? 0 : dayStart(sorted.get(0).startTime);
        ends = new long[sorted.size()];
        for (int i = 0; i < sorted.size(); i++) {
            Program program = sorted.get(i);
            boolean last = i + 1 == sorted.size();
            long next = last ? dayStart + DAY : sorted.get(i + 1).startTime;
            long end = program.duration <= 0 ? next :
                    (program.startTime > Long.MAX_VALUE - program.duration
                            ? Long.MAX_VALUE : program.startTime + program.duration);
            ends[i] = last ? end : Math.min(end, next);
        }
    }

    public long endTime(int index) {
        return ends[index];
    }

    private int upperBound(long now) {
        int low = 0;
        int high = programs.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (programs.get(middle).startTime > now) high = middle;
            else low = middle + 1;
        }
        return low;
    }

    public int currentIndex(long now) {
        if (now < dayStart || now >= dayStart + DAY) return -1;
        int i = upperBound(now) - 1;
        return i >= 0 && now < ends[i] ? i : -1;
    }

    public int suggestedIndex(long now) {
        int current = currentIndex(now);
        return current >= 0 ? current : Math.max(0, Math.min(upperBound(now), programs.size() - 1));
    }

    public int find(Program target, int fallback) {
        if (target != null) {
            for (int i = upperBound(target.startTime) - 1; i >= 0; i--) {
                Program candidate = programs.get(i);
                if (candidate.startTime != target.startTime) break;
                if (candidate.title.equals(target.title)) return i;
            }
        }
        return Math.max(0, Math.min(fallback, programs.size() - 1));
    }

    long nextBoundary(long now) {
        long next = nextDayStart(now);
        int i = upperBound(now);
        if (i > 0 && ends[i - 1] > now) next = Math.min(next, ends[i - 1]);
        if (i < programs.size()) next = Math.min(next, programs.get(i).startTime);
        return next;
    }

    // Contemporary broadcasts use Beijing time (UTC+8) regardless of the TV's timezone.
    public static long dayStart(long time) {
        long withinDay = (time % DAY + OFFSET + DAY) % DAY;
        return time - withinDay;
    }

    public static long nextDayStart(long time) {
        return dayStart(time) + DAY;
    }

    public static String dateAt(long time) {
        DateLabel label = LABEL.get();
        long start = dayStart(time);
        if (label.start != start) {
            label.text = format("yyyyMMdd", start);
            label.start = start;
        }
        return label.text;
    }

    public static String displayTime(long time) {
        return TIMES[(int) ((time - dayStart(time)) / 60_000)];
    }

    public static String displayClock(long time) {
        int second = (int) ((time - dayStart(time)) / 1000 % 60);
        return displayTime(time) + (second < 10 ? ":0" : ":") + second;
    }

    public static String displayEnd(long start, long end) {
        return end == nextDayStart(start) ? "24:00" : displayTime(end);
    }

    public static String displayDate(long time) { return format("yyyy年M月d日", time); }

    public static String displayDayLabel(long time) { return format("M月d日 EEEE", time); }

    private static String format(String pattern, long time) {
        SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.CHINA);
        format.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
        return format.format(new Date(time));
    }

    private static final class DateLabel {
        long start = Long.MIN_VALUE;
        String text;
    }

    private static String[] buildTimes() {
        String[] result = new String[1440];
        for (int i = 0; i < result.length; i++) {
            int h = i / 60, m = i % 60;
            result[i] = (h < 10 ? "0" : "") + h + ":" + (m < 10 ? "0" : "") + m;
        }
        return result;
    }
}
