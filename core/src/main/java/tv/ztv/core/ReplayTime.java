package tv.ztv.core;

/** CCTV reports the programme clock separately from the media element's relative time. */
public final class ReplayTime {
    private ReplayTime() {}

    public static long instant(long expected, String date, String clock) {
        if (clock == null || clock.length() != 8 || clock.charAt(2) != ':' || clock.charAt(5) != ':') return -1;
        int h = digits(clock, 0), m = digits(clock, 3), s = digits(clock, 6);
        if (h < 0 || h > 23 || m < 0 || m > 59 || s < 0 || s > 59) return -1;
        String day = ProgramGuide.dateAt(expected);
        if (date == null || date.length() != 6 || date.charAt(2) != '月' || date.charAt(5) != '日'
                || digits(date, 0) != digits(day, 4)
                || digits(date, 3) != digits(day, 6)) return -1;
        return ProgramGuide.dayStart(expected) + (h * 3600L + m * 60L + s) * 1000;
    }

    private static int digits(String text, int start) {
        int first = text.charAt(start) - '0', second = text.charAt(start + 1) - '0';
        return first < 0 || first > 9 || second < 0 || second > 9 ? -1 : 10 * first + second;
    }

    public static boolean matches(Tune tune, String date, String clock) {
        long point = instant(tune.position, date, clock);
        return point >= 0 && Math.abs(point - tune.position) <= 20_000;
    }
}
