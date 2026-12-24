package app.ramblepodcast.data.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public final class SyncGenerationTest {
    @Test
    public void disconnectedOrSupersededAuthorizationCannotCommit() {
        SyncGeneration gate = new SyncGeneration();
        AtomicReference<String> owner = new AtomicReference<>();
        long disconnected = gate.next();
        gate.invalidate(() -> owner.set(null));
        assertFalse(gate.commitIfCurrent(disconnected, () -> owner.set("old")));
        assertNull(owner.get());

        long superseded = gate.next();
        long latest = gate.next();
        assertFalse(gate.commitIfCurrent(superseded, () -> owner.set("old")));
        assertTrue(gate.commitIfCurrent(latest, () -> owner.set("current")));
        assertEquals("current", owner.get());
    }

    @Test
    public void disconnectWipesACommitAlreadyInFlight() throws Exception {
        SyncGeneration gate = new SyncGeneration();
        AtomicReference<String> owner = new AtomicReference<>();
        long attempt = gate.next();
        CountDownLatch committing = new CountDownLatch(1);
        CountDownLatch proceed = new CountDownLatch(1);
        ExecutorService worker = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> commit =
                    worker.submit(
                            () ->
                                    gate.commitIfCurrent(
                                            attempt,
                                            () -> {
                                                committing.countDown();
                                                try {
                                                    if (!proceed.await(5, TimeUnit.SECONDS))
                                                        throw new AssertionError(
                                                                "Commit was not released");
                                                } catch (InterruptedException e) {
                                                    Thread.currentThread().interrupt();
                                                    throw new AssertionError(e);
                                                }
                                                owner.set("old");
                                            }));
            assertTrue(committing.await(5, TimeUnit.SECONDS));
            Future<?> disconnect = worker.submit(() -> gate.invalidate(() -> owner.set(null)));
            proceed.countDown();
            assertTrue(commit.get(5, TimeUnit.SECONDS));
            disconnect.get(5, TimeUnit.SECONDS);
            assertNull(owner.get());
            assertFalse(gate.isCurrent(attempt));
        } finally {
            worker.shutdownNow();
        }
    }
}
