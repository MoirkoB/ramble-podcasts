package app.ramblepodcast.data;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class ArtworkVariantTest {
    @Test
    public void resolvesEpisodeArtworkInPreferenceOrder() throws Exception {
        String xml =
                "<rss xmlns:i='http://www.itunes.com/dtds/podcast-1.0.dtd'"
                        + " xmlns:p='https://podcastindex.org/namespace/1.0'"
                        + " xmlns:m='http://search.yahoo.com/mrss/'><channel><title>Show</title><i:image"
                        + " href='show.jpg'/><item><title>A</title><i:image"
                        + " src='first.jpg'/><m:group><m:thumbnail"
                        + " url='second.jpg'/></m:group><enclosure url='audio.mp3'"
                        + " type='audio/mpeg'/></item><item><title>B</title><p:images srcset='small.jpg"
                        + " 180w, medium.jpg 640w, giant.jpg 2000w'/><enclosure url='other.mp3'"
                        + " type='audio/mpeg'/></item><item><title>C</title><image>third.jpg</image><enclosure"
                        + " url='three.mp3' type='audio/mpeg'/></item></channel></rss>";
        String base = "https://shows.test/feed.xml";
        Feed feed =
                Feed.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), base);
        org.junit.Assert.assertTrue(
                feed.episodes
                        .get(0)
                        .artworkUrls
                        .equals(
                                Arrays.asList(
                                        "https://shows.test/first.jpg",
                                        "https://shows.test/second.jpg",
                                        "https://shows.test/show.jpg")));
        org.junit.Assert.assertTrue(feed.episodes.get(1).artwork.endsWith("/medium.jpg"));
        org.junit.Assert.assertTrue(feed.episodes.get(2).artwork.endsWith("/third.jpg"));
    }
}
