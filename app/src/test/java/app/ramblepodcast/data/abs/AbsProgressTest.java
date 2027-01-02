package app.ramblepodcast.data.abs;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.Test;

public class AbsProgressTest {
    private JSONObject remote(
            double time, double duration, double fraction, boolean finished, long stamp)
            throws Exception {
        return new JSONObject()
                .put("currentTime", time)
                .put("duration", duration)
                .put("progress", fraction)
                .put("isFinished", finished)
                .put("lastUpdate", stamp);
    }

    @Test
    public void ordinaryUpdateOmitsCompletionFlagAndUsesBookWideSeconds() throws Exception {
        JSONObject p = AbsProgress.payload(4500000, 9000000, false, new JSONObject(), 1234);
        assertFalse(p.has("isFinished"));
        assertEquals(4500, p.getDouble("currentTime"), 0);
        assertEquals(9000, p.getDouble("duration"), 0);
        assertEquals(.5, p.getDouble("progress"), 0);
        assertEquals(1234, p.getLong("lastUpdate"));
    }

    @Test
    public void completionResetAndReplayAreDifferentOperations() throws Exception {
        JSONObject done = remote(120, 120, 1, true, 10);
        assertTrue(AbsProgress.payload(120000, 120000, true, done, 11).getBoolean("isFinished"));
        JSONObject reset = AbsProgress.payload(0, 120000, false, done, 11);
        assertFalse(reset.getBoolean("isFinished"));
        assertEquals(0, reset.getDouble("progress"), 0);
        assertFalse(
                AbsProgress.payload(0, 120000, false, remote(33, 120, .275, false, 10), 11)
                        .has("isFinished"));
        assertFalse(AbsProgress.payload(25000, 120000, false, done, 11).has("isFinished"));
    }

    @Test
    public void successfulHttpWithoutMatchingStateIsNotAcknowledged() throws Exception {
        assertFalse(AbsProgress.acknowledged(new JSONObject(), 60000, 120000, false));
        assertFalse(
                AbsProgress.acknowledged(remote(60, 120, .25, false, 20), 60000, 120000, false));
        assertFalse(AbsProgress.acknowledged(remote(15, 120, .5, false, 20), 60000, 120000, false));
        assertFalse(AbsProgress.acknowledged(remote(0, 120, 0, true, 20), 0, 120000, false));
        assertFalse(AbsProgress.acknowledged(remote(60, 120, .5, false, 20), 60000, 120000, true));
        assertTrue(AbsProgress.acknowledged(remote(60, 120, .5, false, 20), 60000, 120000, false));
        assertTrue(AbsProgress.acknowledged(remote(60, 120, 1, true, 20), 120000, 120000, true));
    }

    @Test
    public void staleSerializedPercentageCanBeRepairedWithoutMovingPosition() throws Exception {
        JSONObject old = remote(60, 120, .25, false, 20);
        JSONObject p = AbsProgress.payload(60000, 120000, false, old, 21);
        assertEquals(60, p.getDouble("currentTime"), 0);
        assertFalse(p.has("isFinished"));
        assertNotEquals(.5, p.getDouble("progress"), 0);
        assertEquals(.5, p.getDouble("progress"), 1e-12);
    }

    @Test
    public void newerOtherDeviceWinsButLostOwnAcknowledgmentDoesNotDiscardPendingWrite() {
        assertTrue(AbsProgress.localWins(100, 90, 110, 110));
        assertFalse(AbsProgress.localWins(100, 90, 110, 111));
        assertTrue(AbsProgress.localWins(112, 90, 110, 111));
        assertFalse(AbsProgress.localWins(0, 90, 110, 110));
        assertEquals(111, AbsProgress.writeTime(100, 110, 110));
        assertEquals(120, AbsProgress.writeTime(120, 110, 110));
    }

    @Test
    public void serverAutomaticCompletionNearEndDoesNotCauseEndlessRetries() throws Exception {
        assertTrue(AbsProgress.acknowledged(remote(115, 120, 1, true, 20), 115000, 120000, false));
        assertFalse(AbsProgress.acknowledged(remote(60, 120, 1, true, 20), 60000, 120000, false));
    }

    @Test
    public void malformedRemoteIsNotAResetAndActualDurationIsPreferred() throws Exception {
        assertTrue(AbsProgress.validRemote(new JSONObject()));
        assertFalse(AbsProgress.validRemote(new JSONObject().put("lastUpdate", 20)));
        assertFalse(
                AbsProgress.validRemote(
                        new JSONObject().put("currentTime", -1).put("isFinished", false)));
        assertTrue(AbsProgress.validRemote(remote(0, 120, 0, false, 20)));
        assertEquals(126000, AbsProgress.duration(126000, 120000));
        assertEquals(120000, AbsProgress.duration(0, 120000));
        assertEquals(126000, AbsProgress.position(130000, 126000));
        assertEquals(0, AbsProgress.position(-1, 126000));
    }

    @Test
    public void onlySuccessfulAudiobookReplayReopensAFinishedItem() {
        assertTrue(AbsProgress.startsReplay(true, true, 0, 120000));
        assertFalse(AbsProgress.startsReplay(true, false, 0, 120000));
        assertFalse(AbsProgress.startsReplay(false, true, 0, 120000));
        assertFalse(AbsProgress.startsReplay(true, true, 120000, 120000));
        assertFalse(AbsProgress.startsReplay(true, true, 0, 0));
    }

    @Test
    public void brokenCompletionFlagCannotClearHistoryOrAcknowledgeAWrite() throws Exception {
        for (Object value : new Object[] {JSONObject.NULL, "unknown", 0, 1, new JSONObject()}) {
            JSONObject invalid = remote(60, 120, .5, false, 20).put("isFinished", value);
            assertFalse(AbsProgress.validRemote(invalid));
            assertFalse(AbsProgress.acknowledged(invalid, 60000, 120000, false));
        }
        assertTrue(
                AbsProgress.validRemote(remote(60, 120, .5, false, 20).put("isFinished", "false")));
    }

    @Test
    public void incompleteAccountCannotResetMissingBooksButKeepsValidOnes() throws Exception {
        JSONObject good = remote(24, 120, .2, false, 15).put("libraryItemId", "a");
        for (Object bad :
                new Object[] {
                    JSONObject.NULL,
                    "broken",
                    new JSONObject(),
                    new JSONObject().put("libraryItemId", " ")
                }) {
            AbsProgress.Snapshot snapshot =
                    new AbsProgress.Snapshot(new org.json.JSONArray().put(good).put(bad));
            assertSame(good, snapshot.forBook("a"));
            assertFalse(AbsProgress.validRemote(snapshot.forBook("b")));
        }
    }

    @Test
    public void duplicateProgressDoesNotDependOnResponseOrder() throws Exception {
        JSONObject first = remote(24, 120, .2, false, 15).put("libraryItemId", "a");
        JSONObject second = remote(48, 120, .4, false, 16).put("libraryItemId", "a");
        AbsProgress.Snapshot snapshot =
                new AbsProgress.Snapshot(new org.json.JSONArray().put(first).put(second));
        assertNull(snapshot.forBook("a"));
    }

    @Test
    public void episodeProgressIsIgnoredAndACompleteListStillSupportsResets() throws Exception {
        JSONObject episode =
                remote(50, 100, .5, false, 10)
                        .put("libraryItemId", "a")
                        .put("episodeId", "podcast");
        AbsProgress.Snapshot snapshot =
                new AbsProgress.Snapshot(new org.json.JSONArray().put(episode));
        assertEquals(0, snapshot.forBook("a").length());
        assertTrue(AbsProgress.validRemote(snapshot.forBook("a")));
    }
}
