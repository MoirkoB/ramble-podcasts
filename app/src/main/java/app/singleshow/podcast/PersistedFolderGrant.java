package app.singleshow.podcast;

import java.io.IOException;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/** Leaves pre-existing document access untouched if a folder cannot be selected. */
final class PersistedFolderGrant {
    private PersistedFolderGrant() {}

    interface SaveFolder {
        void run() throws IOException;
    }

    static void select(
            int required,
            int offered,
            IntSupplier currentAccess,
            IntConsumer takeAccess,
            IntConsumer releaseAccess,
            SaveFolder save)
            throws IOException {
        int previous = currentAccess.getAsInt();
        boolean triedToTake = false;
        boolean saved = false;
        try {
            if ((previous & required) != required) {
                if ((offered & required) != required) {
                    throw new IOException("The folder needs read and write access.");
                }
                triedToTake = true;
                takeAccess.accept(required);
                if ((currentAccess.getAsInt() & required) != required) {
                    throw new IOException("Android couldn’t retain access to that folder.");
                }
            }
            save.run();
            saved = true;
        } finally {
            if (!saved && triedToTake) {
                try {
                    int gained = currentAccess.getAsInt() & required & ~previous;
                    if (gained != 0) releaseAccess.accept(gained);
                } catch (RuntimeException ignored) {
                    // Cleanup is best effort. Preserve the original folder selection error.
                }
            }
        }
    }
}
