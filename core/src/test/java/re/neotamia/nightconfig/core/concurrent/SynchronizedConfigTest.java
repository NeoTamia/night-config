package re.neotamia.nightconfig.core.concurrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.InMemoryCommentedFormat;

public class SynchronizedConfigTest {
    @SuppressWarnings("deprecation")
	static SynchronizedConfig newConfig() {
        return new SynchronizedConfig(InMemoryCommentedFormat.defaultInstance(),
                Config.getDefaultMapCreator(false));
    }

    @Test
    public void replaceContentByReplacesTheHeader() {
        SynchronizedConfig config = newConfig();
        config.setHeaderComment("old header");

        SynchronizedConfig withHeader = newConfig();
        withHeader.set("key", 1);
        withHeader.setHeaderComment("new header");
        config.replaceContentBy(withHeader);
        assertEquals("new header", config.getHeaderComment());

        SynchronizedConfig withoutHeader = newConfig();
        withoutHeader.set("key", 2);
        config.replaceContentBy(withoutHeader);
        assertNull(config.getHeaderComment());
        assertEquals(2, config.<Integer>get("key"));
    }

    @Test
    public void replaceContentBySelfFailsInsteadOfNullingTheConfig() {
        SynchronizedConfig config = newConfig();
        config.set("key", "value");

        assertThrows(IllegalArgumentException.class, () -> config.replaceContentBy(config));

        assertEquals("value", config.get("key"));
        config.set("key", "still usable");
        assertEquals("still usable", config.get("key"));
    }

    @Test
    public void basicSanity() {
        CommonTests.testBasicSanity(newConfig());
    }

    @Test
    public void comments() {
        CommonTests.testComments(newConfig());
    }

    @Test
    public void errors() {
        CommonTests.testErrors(newConfig());
    }

    @Test
    public void putAll() {
        CommonTests.testPutAll(newConfig(), newConfig());
        CommonTests.testPutAll(newConfig(), StampedConfigTest.newAccumulator());
    }

    @Test
    public void removeAll() {
        CommonTests.testRemoveAll(newConfig(), newConfig());
        CommonTests.testRemoveAll(newConfig(), StampedConfigTest.newAccumulator());
    }

    @Test
    public void putAllComments() {
        CommonTests.testPutAllComments(newConfig(), newConfig());
        CommonTests.testPutAllComments(newConfig(), StampedConfigTest.newAccumulator());
    }

    @Test
    public void iterators() {
        CommonTests.testIterators(newConfig());
    }

    @Test
    public void concurrentCounters() throws InterruptedException {
        CommonTests.testConcurrentCounters(newConfig());
    }

    @Test
    public void bulk() {
        CommonTests.testBulkOperations(newConfig());
    }

    @Test
    public void replaceContentByAccumulator() throws InterruptedException {
        CommonTests.testReplaceContent(4, newConfig(), StampedConfigTest.newAccumulator(), SynchronizedConfig::replaceContentBy);
    }

    @Test
    public void replaceContentByConfig() throws InterruptedException {
        CommonTests.testReplaceContent(4, newConfig(), newConfig(), SynchronizedConfig::replaceContentBy);
    }
}
