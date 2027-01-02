package app.ramblepodcast.data;

import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/** Check job cancellation on every read, and bound repeated Android/record queries. */
final class DownloadGate implements BooleanSupplier {
    private static final long CHECK_INTERVAL = TimeUnit.MILLISECONDS.toNanos(100);
    private final BooleanSupplier running, allowed;
    private final LongSupplier clock;
    private boolean checked, permitted;
    private long checkedAt;

    DownloadGate(BooleanSupplier running, BooleanSupplier allowed) {
        this(running, allowed, System::nanoTime);
    }

    DownloadGate(BooleanSupplier running, BooleanSupplier allowed, LongSupplier clock) {
        this.running = running;
        this.allowed = allowed;
        this.clock = clock;
    }

    boolean checkNow() {
        if (!running.getAsBoolean()) return false;
        permitted = allowed.getAsBoolean();
        checkedAt = clock.getAsLong();
        checked = true;
        return permitted;
    }

    @Override
    public boolean getAsBoolean() {
        if (!running.getAsBoolean()) return false;
        if (!checked || clock.getAsLong() - checkedAt >= CHECK_INTERVAL) return checkNow();
        return permitted;
    }
}
