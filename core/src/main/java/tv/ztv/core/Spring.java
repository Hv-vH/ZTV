package tv.ztv.core;

/**
 * Unit mass spring, solved in continuous time. A new target changes acceleration,
 * never position or velocity. Units are caller-defined, time is in seconds.
 */
public final class Spring {
    private final double frequency, decay, damped, tolerance;
    private double position, velocity, target;

    /** Natural angular frequency in rad/s, damping ratio in (0, 1], and rest distance. */
    public Spring(double frequency, double damping, double tolerance) {
        if (!(frequency > 0 && damping > 0 && damping <= 1 && tolerance > 0)) {
            throw new IllegalArgumentException("Invalid spring parameters");
        }
        this.frequency = frequency;
        this.decay = damping * frequency;
        this.damped = frequency * Math.sqrt(1 - damping * damping);
        this.tolerance = tolerance;
    }

    public float value() { return (float) position; }
    public float speed() { return (float) velocity; }
    public float target() { return (float) target; }
    public boolean moving() { return position != target || velocity != 0; }

    public void snap(float value) {
        target = position = value;
        velocity = 0;
    }

    public void to(float value) {
        target = value;
    }

    /** Bounded impulses avoid growing displacements from a held remote key. */
    public void kick(float impulse, float speedLimit) {
        velocity = Math.max(-speedLimit, Math.min(speedLimit, velocity + impulse));
    }

    /** Returns true while another frame is needed. */
    public boolean step(double seconds) {
        if (!moving()) return false;
        if (seconds <= 0) return true;
        double displacement = position - target;
        double envelope = Math.exp(-decay * seconds);
        double a = envelope * Math.cos(damped * seconds);
        double b = envelope * (damped == 0 ? seconds : Math.sin(damped * seconds) / damped);
        position = target + displacement * a + (velocity + decay * displacement) * b;
        velocity = velocity * a - (frequency * frequency * displacement + decay * velocity) * b;
        if (Math.abs(position - target) <= tolerance && Math.abs(velocity) <= frequency * tolerance) {
            snap(target());
        }
        return moving();
    }
}
