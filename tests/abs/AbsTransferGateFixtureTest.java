package app.ramblepodcast.data;

import static org.junit.Assert.*;

import app.ramblepodcast.data.abs.AbsTransfer;
import com.sun.net.httpserver.HttpServer;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.file.Files;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** The real transfer still publishes byte-identical audio with far fewer policy queries. */
public final class AbsTransferGateFixtureTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void verifiedFileWithBoundedPolicyQueries() throws Exception {
        byte[] source = new byte[16 * 1024 * 1024];
        new Random(43).nextBytes(source);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/audio", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "audio/mpeg");
            exchange.sendResponseHeaders(200, source.length);
            try (var out = exchange.getResponseBody()) {
                out.write(source);
            }
        });
        server.start();
        try {
            URL url = new URL("http://127.0.0.1:" + server.getAddress().getPort() + "/audio");
            File dir = temporary.newFolder();
            AtomicInteger direct = new AtomicInteger(), bounded = new AtomicInteger();
            File directFile = new File(dir, "direct.audio");
            AbsTransfer.fetch(url, "test", new File(dir, "direct.part"), directFile,
                    source.length, () -> { direct.incrementAndGet(); return true; });
            AtomicLong syntheticClock = new AtomicLong();
            DownloadGate gate = new DownloadGate(() -> true,
                    () -> { bounded.incrementAndGet(); return true; },
                    () -> syntheticClock.addAndGet(1000));
            File boundedFile = new File(dir, "bounded.audio");
            AbsTransfer.fetch(url, "test", new File(dir, "bounded.part"), boundedFile,
                    source.length, gate);
            assertArrayEquals(source, Files.readAllBytes(directFile.toPath()));
            assertArrayEquals(source, Files.readAllBytes(boundedFile.toPath()));
            assertTrue(direct.get() >= 64);
            assertTrue(bounded.get() < direct.get());
            System.out.printf("16 MiB byte-identical HTTP transfer: policy checks %d vs %d (controlled clock)%n",
                    direct.get(), bounded.get());
        } finally {
            server.stop(0);
        }
    }
}
