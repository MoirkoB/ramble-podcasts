package app.singleshow.podcast;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public final class ChapterImportTest {
    private static Feed.ImportedChapters read(String json) throws IOException {
        return Feed.parseChapterImport(
                new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void namespaceJsonKeepsTitlesAndFractionalSeekPositions() throws Exception {
        String json =
                "\uFEFF{\"version\":\"1.2.0\",\"chapters\":["
                        + "{\"startTime\":6100,\"title\":\"Outro\"},"
                        + "{\"startTime\":0,\"title\":\"Εισαγωγή\"},"
                        + "{\"startTime\":3.125,\"title\":\"  A [chapter] \\\"title\\\"\","
                        + "\"img\":\"https://example.com/image.jpg\",\"url\":\"https://example.com/notes\"},"
                        + "{\"startTime\":4,\"toc\":false,\"img\":\"https://example.com/silent.jpg\"},"
                        + "{\"startTime\":168}]}";
        Feed.ImportedChapters imported = read(json);
        assertArrayEquals(json.getBytes(StandardCharsets.UTF_8), imported.bytes);
        assertEquals(4, imported.chapters.size());
        assertEquals(0, imported.chapters.get(0).startMs);
        assertEquals("Εισαγωγή", imported.chapters.get(0).title);
        assertEquals(3125, imported.chapters.get(1).startMs);
        assertEquals("A [chapter] \"title\"", imported.chapters.get(1).title);
        assertEquals("https://example.com/image.jpg", imported.chapters.get(1).artwork);
        assertEquals("https://example.com/notes", imported.chapters.get(1).url);
        assertEquals("Chapter 5", imported.chapters.get(2).title);
        assertEquals(6100000, imported.chapters.get(3).startMs);
    }

    @Test
    public void wanSizedChapterListDoesNotTruncate() throws Exception {
        StringBuilder json = new StringBuilder("{\"version\":\"1.2.0\",\"chapters\":[");
        for (int i = 0; i < 69; i++) {
            if (i > 0) json.append(',');
            json.append("{\"startTime\":")
                    .append(i * 217)
                    .append(",\"title\":\"Marker ")
                    .append(i)
                    .append("\"}");
        }
        Feed.ImportedChapters imported = read(json.append("]}").toString());
        assertEquals(69, imported.chapters.size());
        assertEquals(14_756_000L, imported.chapters.get(68).startMs);
    }

    @Test
    public void malformedAndEmptyFilesAreRejected() {
        for (String invalid :
                new String[] {
                    "",
                    "<chapters/>",
                    "[]",
                    "{\"chapters\":[{\"startTime\":1}]}",
                    "{\"version\":1,\"chapters\":[{\"startTime\":1}]}",
                    "{\"version\":\"1.2.0\",\"chapters\":[]}",
                    "{\"version\":\"1.2.0\",\"chapters\":[{\"startTime\":1,\"toc\":false}]}",
                    "{\"version\":\"1.2.0\",\"chapters\":[{\"startTime\":1},{\"startTime\":-2}]}",
                    "{\"version\":\"1.2.0\",\"chapters\":[{\"startTime\":\"1\"}]}",
                    "{\"version\":\"1.2.0\",\"chapters\":[{\"startTime\":1e300}]}",
                    "{\"version\":\"1.2.0\",\"chapters\":[{\"startTime\":1}]}{}"
                }) assertThrows(invalid, IOException.class, () -> read(invalid));
    }

    @Test
    public void oversizedAndExcessivelyNestedImportsAreRejected() {
        assertThrows(IOException.class, () -> read(" ".repeat(4 * 1024 * 1024 + 1)));
        assertThrows(IOException.class, () -> read("[".repeat(49) + "]".repeat(49)));
    }
}
