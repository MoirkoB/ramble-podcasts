package app.ramblepodcast.data;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public final class DownloadGateTest {
    @Test
    public void costlyPolicyCheckIsBoundedButCancellationIsImmediate() {
        AtomicBoolean running = new AtomicBoolean(true);
        AtomicBoolean allowed = new AtomicBoolean(true);
        AtomicInteger checks = new AtomicInteger();
        AtomicLong time = new AtomicLong();
        DownloadGate gate =
                new DownloadGate(
                        running::get,
                        () -> {
                            checks.incrementAndGet();
                            return allowed.get();
                        },
                        time::get);
        for (int i = 0; i < 10_000; i++) assertTrue(gate.getAsBoolean());
        assertEquals(1, checks.get());
        time.set(TimeUnit.MILLISECONDS.toNanos(99));
        assertTrue(gate.getAsBoolean());
        assertEquals(1, checks.get());
        allowed.set(false);
        time.set(TimeUnit.MILLISECONDS.toNanos(100));
        assertFalse(gate.getAsBoolean());
        assertEquals(2, checks.get());
        allowed.set(true);
        assertTrue(gate.checkNow());
        running.set(false);
        assertFalse(gate.getAsBoolean());
        assertEquals(3, checks.get());
    }

    @Test
    public void trackBoundaryAlwaysRechecksPolicy() {
        AtomicBoolean permitted = new AtomicBoolean(true);
        DownloadGate gate = new DownloadGate(() -> true, permitted::get, () -> 0L);
        assertTrue(gate.getAsBoolean());
        permitted.set(false);
        assertFalse(gate.checkNow());
        assertFalse(gate.getAsBoolean());
    }
}
