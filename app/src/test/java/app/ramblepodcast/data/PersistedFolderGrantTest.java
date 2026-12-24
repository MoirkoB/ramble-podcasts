package app.ramblepodcast.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

public final class PersistedFolderGrantTest {
    private static final int READ = 1;
    private static final int WRITE = 2;
    private static final int BOTH = READ | WRITE;

    @Test
    public void failedFolderValidationReleasesOnlyNewlyAcquiredModes() {
        AtomicInteger access = new AtomicInteger(READ);
        AtomicInteger released = new AtomicInteger();
        assertThrows(
                IOException.class,
                () ->
                        PersistedFolderGrant.select(
                                BOTH,
                                BOTH,
                                access::get,
                                access::set,
                                flags -> {
                                    released.set(flags);
                                    access.set(access.get() & ~flags);
                                },
                                () -> {
                                    throw new IOException("Not a writable folder");
                                }));
        assertEquals(WRITE, released.get());
        assertEquals(READ, access.get());
    }

    @Test
    public void keepsAnExistingGrantAndARetainedNewGrant() throws Exception {
        AtomicInteger access = new AtomicInteger(BOTH);
        AtomicInteger acquired = new AtomicInteger();
        assertThrows(
                IOException.class,
                () ->
                        PersistedFolderGrant.select(
                                BOTH,
                                0,
                                access::get,
                                acquired::set,
                                flags -> {
                                    throw new AssertionError("Existing grant was revoked");
                                },
                                () -> {
                                    throw new IOException("Folder save failed");
                                }));
        assertEquals(0, acquired.get());
        access.set(0);
        PersistedFolderGrant.select(
                BOTH,
                BOTH,
                access::get,
                access::set,
                flags -> {
                    throw new AssertionError("Successful grant was revoked");
                },
                () -> {});
        assertEquals(BOTH, access.get());
    }
}
