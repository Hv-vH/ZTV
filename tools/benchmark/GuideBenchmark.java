package tv.ztv.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Compares v0.4.1 and the current guide on identical, deterministic broadcaster days.
 * One operation resolves the playing row + next update and formats five visible time ranges.
 * The checksum depends on every result. This excludes IO, layout, display and the WebView.
 */
public final class GuideBenchmark {
    private static final long DAY = 1792598400000L;
    private static final int ROWS = 113;
    private static final int QUERIES = 256;
    private static final int ROUNDS = 7;
    private static final long STEP = 86_400_000L / ROWS;
    private static final long[] TIMES = new long[QUERIES];
    private static final ProgramGuide CURRENT;
    private static final PreviousGuide PREVIOUS;
    private static volatile long sink;

    static {
        List<ProgramGuide.Program> current = new ArrayList<>();
        List<PreviousGuide.Program> previous = new ArrayList<>();
        for (int i = 0; i < ROWS; i++) {
            long start = DAY + STEP * i;
            current.add(new ProgramGuide.Program("Programme " + i, start, 0));
            previous.add(new PreviousGuide.Program("Programme " + i, start, 0));
        }
        CURRENT = new ProgramGuide("20261022", current);
        PREVIOUS = new PreviousGuide("20261022", previous);
        for (int i = 0; i < QUERIES; i++) TIMES[i] = DAY + (137 + i * 753_479L) % 86_400_000;
    }

    private static long current(long t) {
        int selected = CURRENT.currentIndex(t);
        long hash = selected + CURRENT.nextBoundary(t);
        int first = Math.max(0, Math.min(ROWS - 5, selected - 2));
        for (int row = first; row < first + 5; ++row) {
            hash = 31 * hash + ProgramGuide.displayTime(CURRENT.programs.get(row).startTime).hashCode();
            hash = 31 * hash + ProgramGuide.displayTime(CURRENT.endTime(row)).hashCode();
        }
        return hash;
    }

    private static long previous(long t) {
        int selected = PREVIOUS.currentIndex(t);
        long hash = selected + PREVIOUS.nextBoundary(t);
        int first = Math.max(0, Math.min(ROWS - 5, selected - 2));
        for (int row = first; row < first + 5; ++row) {
            hash = 31 * hash + PreviousGuide.displayTime(PREVIOUS.programs.get(row).startTime).hashCode();
            hash = 31 * hash + PreviousGuide.displayTime(PREVIOUS.endTime(row)).hashCode();
        }
        return hash;
    }

    private static double time(boolean current, int batches) {
        long result = 0;
        long started = System.nanoTime();
        for (int i = 0; i < batches; i++) {
            for (long t : TIMES) result += current ? current(t) : previous(t);
        }
        sink = result;
        return (System.nanoTime() - started) / (double) (batches * QUERIES);
    }

    public static void main(String[] args) {
        for (long t : TIMES) {
            if (current(t) != previous(t)) throw new AssertionError("Result differs at " + t);
        }
        // Warm both implementations, then alternate order to reduce thermal/order bias.
        double oldCost = time(false, 2);
        double newCost = time(true, 64);
        int oldBatches = batches(oldCost);
        int newBatches = batches(newCost);
        double[] oldNs = new double[ROUNDS];
        double[] newNs = new double[ROUNDS];
        System.out.printf(Locale.ROOT, "guide rows=%d queries=%d previous_batches=%d current_batches=%d%n",
                ROWS, QUERIES, oldBatches, newBatches);
        for (int i = 0; i < ROUNDS; i++) {
            if (i % 2 == 0) {
                oldNs[i] = time(false, oldBatches);
                newNs[i] = time(true, newBatches);
            } else {
                newNs[i] = time(true, newBatches);
                oldNs[i] = time(false, oldBatches);
            }
            System.out.printf(Locale.ROOT, "round=%d previous_ns=%.1f current_ns=%.1f%n",
                    i + 1, oldNs[i], newNs[i]);
        }
        Arrays.sort(oldNs);
        Arrays.sort(newNs);
        System.out.printf(Locale.ROOT, "median previous_ns=%.1f current_ns=%.1f speedup=%.1fx checksum=%d%n",
                oldNs[ROUNDS / 2], newNs[ROUNDS / 2], oldNs[ROUNDS / 2] / newNs[ROUNDS / 2], sink);
    }

    private static int batches(double nsPerQuery) {
        return Math.max(1, Math.min(4096, (int) (120_000_000 / (QUERIES * nsPerQuery))));
    }
}
