package re.neotamia.nightconfig.toml;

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
 * {@link CommentedFileConfig}, for the synchronous and the asynchronous implementations, with and
 * without a reload filter.
 */
public class TomlFileHeaderTest {
    private static final String NL = System.lineSeparator();
    private static final String CONTENT = "# h" + NL + NL + "# k" + NL + "key = 1" + NL;
    private static final Duration DEBOUNCE = Duration.ofMillis(10);

    @TempDir
    Path tempDir;

    @Test
    public void testSyncLoadAndSaveKeepsHeader() throws IOException {
        Path file = writeFile("sync.toml", CONTENT);

        try (CommentedFileConfig config = CommentedFileConfig.builder(file, TomlFormat.instance()).sync().build()) {
            config.load();
            assertEquals("h", config.getHeaderComment());
            config.set("key", 2);
            config.save();
        }

        assertEquals("# h" + NL + NL + "# k" + NL + "key = 2" + NL, Files.readString(file));
    }

    @Test
    public void testAsyncLoadAndSaveKeepsHeader() throws Exception {
        Path file = writeFile("async.toml", CONTENT);
        CountDownLatch loaded = new CountDownLatch(1);
        CountDownLatch saved = new CountDownLatch(1);

        try (CommentedFileConfig config = CommentedFileConfig.builder(file, TomlFormat.instance())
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

        assertEquals("# h" + NL + NL + "# k" + NL + "key = 2" + NL, Files.readString(file));
    }

    @Test
    public void testSyncReloadWithFilterKeepsHeader() throws IOException {
        Path file = writeFile("filter.toml", CONTENT);

        try (CommentedFileConfig config = CommentedFileConfig.builder(file, TomlFormat.instance())
                .sync()
                .onLoadFilter(newConfig -> true)
                .build()) {
            config.load();
            assertEquals("h", config.getHeaderComment());
            assertEquals("k", config.getComment("key"));
            config.set("key", 2);
            config.save();
        }

        assertEquals("# h" + NL + NL + "# k" + NL + "key = 2" + NL, Files.readString(file));
    }

    @Test
    public void testSyncReloadClearsARemovedHeader() throws IOException {
        Path file = writeFile("replace.toml", "# h" + NL + NL + "key = 1" + NL);

        try (CommentedFileConfig config = CommentedFileConfig.builder(file, TomlFormat.instance()).sync().build()) {
            config.load();
            assertEquals("h", config.getHeaderComment());
            Files.writeString(file, "key = 1" + NL);
            config.load();
            assertNull(config.getHeaderComment(), "a REPLACE load must not keep the old header");
        }
    }

    @Test
    public void testSyncReloadWithFilterClearsARemovedHeader() throws IOException {
        Path file = writeFile("replace-filter.toml", "# h" + NL + NL + "key = 1" + NL);

        try (CommentedFileConfig config = CommentedFileConfig.builder(file, TomlFormat.instance())
                .sync()
                .onLoadFilter(newConfig -> true)
                .build()) {
            config.load();
            assertEquals("h", config.getHeaderComment());
            Files.writeString(file, "key = 1" + NL);
            config.load();
            assertNull(config.getHeaderComment(), "a REPLACE reload must not keep the old header");
        }
    }

    @Test
    public void testAsyncReloadClearsARemovedHeader() throws Exception {
        Path file = writeFile("replace-async.toml", "# h" + NL + NL + "key = 1" + NL);
        CountDownLatch loaded = new CountDownLatch(1);

        try (CommentedFileConfig config = CommentedFileConfig.builder(file, TomlFormat.instance())
                .asyncWithDebouncing(DEBOUNCE)
                .onLoad(loaded::countDown)
                .build()) {
            config.load();
            assertTrue(loaded.await(10, TimeUnit.SECONDS), "the asynchronous load didn't complete");
            assertEquals("h", config.getHeaderComment());

            Files.writeString(file, "key = 1" + NL);
            config.load();
            // the listener only counts one call, so the second load is awaited by polling
            awaitHeader(config, null);
        }
    }

    @Test
    public void testMergeModeTakesTheFileHeader() throws IOException {
        Path file = writeFile("merge.toml", "# new" + NL + NL + "key = 1" + NL);

        try (CommentedFileConfig config = CommentedFileConfig.builder(file, TomlFormat.instance())
                .sync()
                .parsingMode(ParsingMode.MERGE)
                .build()) {
            config.setHeaderComment("existing");
            config.load();
            assertEquals("new", config.getHeaderComment());
        }
    }

    @Test
    public void testMergeModeKeepsTheExistingHeaderWhenTheFileHasNone() throws IOException {
        Path file = writeFile("merge-none.toml", "key = 1" + NL);

        try (CommentedFileConfig config = CommentedFileConfig.builder(file, TomlFormat.instance())
                .sync()
                .parsingMode(ParsingMode.MERGE)
                .build()) {
            config.setHeaderComment("existing");
            config.load();
            assertEquals("existing", config.getHeaderComment());
        }
    }

    @Test
    public void testAddModeTakesTheFileHeaderWhenTheDestinationHasNone() throws IOException {
        Path file = writeFile("add-empty.toml", CONTENT);

        try (CommentedFileConfig config = CommentedFileConfig.builder(file, TomlFormat.instance())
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

        assertEquals("# h" + NL + NL + "# k" + NL + "key = 2" + NL, Files.readString(file));
    }

    @Test
    public void testAsyncAddModeTakesTheFileHeaderWhenTheDestinationHasNone() throws Exception {
        Path file = writeFile("add-empty-async.toml", CONTENT);
        CountDownLatch loaded = new CountDownLatch(1);

        try (CommentedFileConfig config = CommentedFileConfig.builder(file, TomlFormat.instance())
                .asyncWithDebouncing(DEBOUNCE)
                .parsingMode(ParsingMode.ADD)
                .onLoad(loaded::countDown)
                .build()) {
            config.load();
            assertTrue(loaded.await(10, TimeUnit.SECONDS), "the asynchronous load didn't complete");
            awaitHeader(config, "h");
        }
    }

    @Test
    public void testAddModeNeverOverwritesTheHeader() throws IOException {
        Path file = writeFile("add.toml", "# new" + NL + NL + "key = 1" + NL);

        try (CommentedFileConfig config = CommentedFileConfig.builder(file, TomlFormat.instance())
                .sync()
                .parsingMode(ParsingMode.ADD)
                .build()) {
            config.setHeaderComment("existing");
            config.load();
            assertEquals("existing", config.getHeaderComment());
        }
    }

    private Path writeFile(String name, String content) throws IOException {
        Path file = tempDir.resolve(name);
        Files.writeString(file, content);
        return file;
    }

    /** Waits for the header of an asynchronously loaded config to reach the expected value. */
    private static void awaitHeader(CommentedFileConfig config, String expected) throws InterruptedException {
        for (int i = 0; i < 500; i++) {
            if (java.util.Objects.equals(expected, config.getHeaderComment()))
                return;
            Thread.sleep(10);
        }
        assertEquals(expected, config.getHeaderComment());
    }
}
