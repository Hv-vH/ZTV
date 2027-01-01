package tv.ztv.core;

/** Holds incomplete remote-control input without starting an intermediate channel. */
public final class ChannelNumber {
    public static final long WAIT_MS = 900;
    private int pending = -1;
    private long entered;

    /** Returns the completed station or null while one more digit is possible. */
    public Channel enter(int digit, long uptime) {
        if (digit < 0 || digit > 9) throw new IllegalArgumentException("Expected a digit");
        int first = pending;
        pending = -1;
        if (first >= 0 && uptime >= entered && uptime - entered < WAIT_MS) {
            int number = first * 10 + digit;
            if (number > 0 && number <= Channel.ALL.size()) return Channel.ALL.get(number - 1);
        }
        if (digit * 10 > Channel.ALL.size()) return Channel.ALL.get(digit - 1);
        pending = digit;
        entered = uptime;
        return null;
    }

    public boolean active() { return pending >= 0; }
    public int digit() { return pending; }
    public void cancel() { pending = -1; }

    public Channel finish() {
        Channel result = pending > 0 ? Channel.ALL.get(pending - 1) : null;
        cancel();
        return result;
    }
}
