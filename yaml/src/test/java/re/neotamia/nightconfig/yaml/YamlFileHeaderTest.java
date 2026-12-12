package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import re.neotamia.nightconfig.core.file.CommentedFileConfig;
import re.neotamia.nightconfig.core.io.ParsingMode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks that the header comment of a file survives a real load/save cycle of a
 * {@link CommentedFileConfig}, for the synchronous and the asynchronous implementations.
 */
public class YamlFileHeaderTest {
    private static final String NL = "\n"; // the line break used by the YAML writer
    private static final String CONTENT = "# h" + NL + NL + "# k" + NL + "key: 1" + NL;
    private static final Duration DEBOUNCE = Duration.ofMillis(10);

    @TempDir
    Path tempDir;

    @Test
    public void testSyncLoadAndSaveKeepsHeader() throws IOException {
        Path file = writeFile("sync.yaml", CONTENT);

        try (CommentedFileConfig config = CommentedFileConfig.builder(file, YamlFormat.defaultInstance())
                .sync()
                .build()) {
            config.load();
            assertEquals("h", config.getHeaderComment());
            assertEquals("k", config.getComment("key"));
            config.set("key", 2);
            config.save();
        }

        assertEquals("# h" + NL + NL + "# k" + NL + "key: 2" + NL, Files.readString(file));
    }

    @Test
    public void testAsyncLoadAndSaveKeepsHeader() throws Exception {
        Path file = writeFile("async.yaml", CONTENT);
        CountDownLatch loaded = new CountDownLatch(1);
        CountDownLatch saved = new CountDownLatch(1);

        try (CommentedFileConfig config = CommentedFileConfig.builder(file, YamlFormat.defaultInstance())
                .asyncWithDebouncing(DEBOUNCE)
                .onLoad(loaded::countDown)
                .onSave(saved::countDown)
                .build()) {
            config.load();
            assertTrue(loaded.await(10, TimeUnit.SECONDS), "the asynchronous load didn't complete");
            assertEquals("h", config.getHeaderComment());
            config.set("key", 2);
            config.save();
            assertTrue(saved.await(10, TimeUnit.SECONDS), "the asynchronous save didn't complete");
        }

        assertEquals("# h" + NL + NL + "# k" + NL + "key: 2" + NL, Files.readString(file));
    }

    @Test
    public void testSyncReloadWithFilterKeepsHeader() throws IOException {
        Path file = writeFile("filter.yaml", CONTENT);

        try (CommentedFileConfig config = CommentedFileConfig.builder(file, YamlFormat.defaultInstance())
                .sync()
                .onLoadFilter(newConfig -> true)
                .build()) {
            config.load();
            assertEquals("h", config.getHeaderComment());
            config.set("key", 2);
            config.save();
        }

        assertEquals("# h" + NL + NL + "# k" + NL + "key: 2" + NL, Files.readString(file));
    }

    @Test
    public void testAddModeTakesTheFileHeaderWhenTheDestinationHasNone() throws IOException {
        Path file = writeFile("add-empty.yaml", CONTENT);

        try (CommentedFileConfig config = CommentedFileConfig.builder(file, YamlFormat.defaultInstance())
                .sync()
                .parsingMode(ParsingMode.ADD)
                .build()) {
            assertNull(config.getHeaderComment(), "the destination starts without a header");
            config.load();
            assertEquals("h", config.getHeaderComment());
            assertEquals("k", config.getComment("key"));
            config.set("key", 2);
            config.save();
        }

        assertEquals("# h" + NL + NL + "# k" + NL + "key: 2" + NL, Files.readString(file));
    }

    private Path writeFile(String name, String content) throws IOException {
        Path file = tempDir.resolve(name);
        Files.writeString(file, content);
        return file;
    }
}