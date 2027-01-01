package tv.ztv.core;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;

/** Requests run on the worker. Cache transitions and notifications run on the UI dispatcher. */
public final class ProgramGuideManager {
    static final long SUMMARY_REFRESH_MS = 60_000;
    static final long GUIDE_REFRESH_MS = 5 * 60_000;
    static final long RETRY_MS = 30_000;
    private static final long MIN_REQUEST_MS = 2_000;

    public interface Source {
        Map<String, String> loadCurrentPrograms() throws Exception;
        ProgramGuide loadSchedule(String code, String date) throws Exception;
        Map<String, ProgramGuide> loadCctv(String date) throws Exception;
    }

    public interface Clock {
        long wallTime();
        long elapsedTime();
    }

    public static final class State {
        ProgramGuide guide;
        boolean loading;
        boolean failed;
        long lastAttempt = -1;
        long loadedAt = -1;
        long updatedAt;

        public ProgramGuide guide() { return guide; }
        public boolean loading() { return loading; }
        public boolean failed() { return failed; }
        public boolean lastAttemptMissing() { return lastAttempt < 0; }
        public long updatedAt() { return updatedAt; }

        boolean due(long now, boolean force, long interval) {
            long wait = force ? MIN_REQUEST_MS : failed ? RETRY_MS : interval;
            return !loading && (lastAttempt < 0 || now - lastAttempt >= wait);
        }

        void begin(long now) {
            loading = true;
            lastAttempt = now;
        }

        void complete(boolean ok, Clock clock) {
            loading = false;
            failed = !ok;
            if (ok) {
                loadedAt = clock.elapsedTime();
                updatedAt = clock.wallTime();
            }
        }
    }

    private final Source source;
    private final Executor executor;
    private final Executor dispatcher;
    private final Clock clock;
    private Runnable listener;
    private final Map<String, State> local = new HashMap<>();
    private final Map<Integer, Map<String, State>> cctv = new HashMap<>();
    private Map<String, String> summaries = Collections.emptyMap();
    private State summary = new State();
    private long today;
    private long dayGeneration;
    private volatile boolean closed;

    public ProgramGuideManager(Source source, Executor executor, Executor dispatcher,
                               Clock clock, Runnable listener) {
        this.source = source;
        this.executor = executor;
        this.dispatcher = dispatcher;
        this.clock = clock;
        this.listener = listener;
        today = ProgramGuide.dayStart(clock.wallTime());
    }

    public State state(String code) { return state(code, 0); }

    public State state(String code, int daysAgo) {
        checkDate();
        if (!code.startsWith("cctv")) {
            if (daysAgo != 0) throw new IllegalArgumentException("Live only");
            if (!local.containsKey(code)) local.put(code, new State());
            return local.get(code);
        }
        if (daysAgo < 0 || daysAgo > Tune.MAX_DAYS_AGO) throw new IllegalArgumentException("Date");
        Map<String, State> day = cctv.get(daysAgo);
        if (day == null) {
            day = new HashMap<>();
            for (Channel channel : Channel.ALL) {
                if (channel.isCctv()) day.put(channel.code, new State());
            }
            cctv.put(daysAgo, day);
        }
        State state = day.get(code);
        if (state == null) throw new IllegalArgumentException("Unknown channel");
        return state;
    }

    public String currentTitle(String code) {
        State state = state(code);
        String current = summary.loadedAt >= 0
                && clock.elapsedTime() - summary.loadedAt < 2 * SUMMARY_REFRESH_MS
                ? summaries.get(code) : null;
        if (state.guide != null) {
            int i = state.guide.currentIndex(clock.wallTime());
            if (i >= 0) {
                if (current != null && clock.elapsedTime() - state.loadedAt >= GUIDE_REFRESH_MS) {
                    return current;
                }
                return state.guide.programs.get(i).title;
            }
        }
        return current;
    }

    boolean isSummaryLoading() { return summary.loading; }

    public void refresh(String code, boolean force) {
        if (closed) return;
        checkDate();
        refreshSummaries(force && !code.startsWith("cctv"));
        refreshGuide(code, force);
    }

    public void refreshGuide(String code, boolean force) {
        refreshGuide(code, 0, force);
    }

    public void refreshGuide(String code, int daysAgo, boolean force) {
        if (closed) return;
        State target = state(code, daysAgo);
        long now = clock.elapsedTime();
        if (!target.due(now, force, daysAgo == 0 ? GUIDE_REFRESH_MS : Long.MAX_VALUE)) return;
        boolean batch = code.startsWith("cctv");
        Map<String, State> requested = batch ? cctv.get(daysAgo) : Collections.singletonMap(code, target);
        // One HTTP request covers every CCTV channel on a day, even while scrolling quickly.
        for (State state : requested.values()) {
            if (state.loading || (state.lastAttempt >= 0 && now - state.lastAttempt < MIN_REQUEST_MS)) return;
        }
        for (State state : requested.values()) state.begin(now);
        String date = ProgramGuide.dateAt(today - daysAgo * ProgramGuide.DAY);
        changed();
        submit(() -> batch ? source.loadCctv(date)
                : Collections.singletonMap(code, source.loadSchedule(code, date)), result -> {
            for (Map.Entry<String, State> entry : requested.entrySet()) {
                State state = entry.getValue();
                ProgramGuide guide = result == null ? null : result.get(entry.getKey());
                boolean ok = guide != null && date.equals(guide.date);
                if (ok) state.guide = guide;
                state.complete(ok, clock);
            }
        });
    }

    public long nextUpdateDelay() {
        checkDate();
        long now = clock.wallTime();
        long next = Math.min(now + 15_000, today + ProgramGuide.DAY);
        next = nextBoundary(local, now, next);
        next = nextBoundary(cctv.get(0), now, next);
        return Math.max(250, next - now);
    }

    private long nextBoundary(Map<String, State> states, long now, long next) {
        if (states != null) {
            for (State state : states.values()) {
                if (state.guide != null) next = Math.min(next, state.guide.nextBoundary(now));
            }
        }
        return next;
    }

    public void close() {
        closed = true;
        listener = null;
    }

    private void refreshSummaries(boolean force) {
        long now = clock.elapsedTime();
        if (!summary.due(now, force, SUMMARY_REFRESH_MS)) return;
        summary.begin(now);
        submit(source::loadCurrentPrograms, result -> {
            if (result != null) summaries = result;
            summary.complete(result != null, clock);
        });
    }

    private interface Query<T> { T run() throws Exception; }
    private interface Result<T> { void accept(T value); }

    private <T> void submit(Query<T> request, Result<T> result) {
        long requestedGeneration = dayGeneration;
        executor.execute(() -> {
            if (closed) return;
            T value;
            try {
                value = request.run();
            } catch (Exception unavailable) {
                value = null;
            }
            if (closed) return;
            T data = value;
            dispatcher.execute(() -> {
                if (closed) return;
                checkDate();
                if (dayGeneration != requestedGeneration) return;
                result.accept(data);
                changed();
            });
        });
    }

    private void checkDate() {
        long now = ProgramGuide.dayStart(clock.wallTime());
        if (today != now) {
            today = now;
            dayGeneration++;
            local.clear();
            cctv.clear();
            summaries = Collections.emptyMap();
            summary = new State();
        }
    }

    private void changed() {
        if (!closed && listener != null) listener.run();
    }
}
