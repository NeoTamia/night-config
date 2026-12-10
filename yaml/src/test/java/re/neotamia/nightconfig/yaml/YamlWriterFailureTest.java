package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.io.WritingException;

import java.io.IOException;
import java.io.Writer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * What the writer does when the stream it writes to fails: the failure of the output is reported as
 * a {@link WritingException}, whether it comes from the characters of the document or from the flush
 * that ends it.
 *
 * @author NeoTamia
 */
public class YamlWriterFailureTest {

    /** A stream that refuses to be written to, or to be flushed. */
    private static final class FailingWriter extends Writer {
        private final boolean failsOnFlush;

        private FailingWriter(boolean failsOnFlush) {
            this.failsOnFlush = failsOnFlush;
        }

        @Override
        public void write(char[] chars, int offset, int length) throws IOException {
            if (!failsOnFlush) {
                throw new IOException("write failed");
            }
        }

        @Override
        public void flush() throws IOException {
            if (failsOnFlush) {
                throw new IOException("flush failed");
            }
        }

        @Override
        public void close() {
        }
    }

    private static CommentedConfig config() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.set("a", 1);
        return config;
    }

    /** The message of the failure itself, whatever the layers the writer wraps it in. */
    private static String rootMessage(Throwable throwable) {
        Throwable cause = throwable;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause.getMessage();
    }

    @Test
    public void testAFailingStreamIsReportedAsAWritingException() {
        WritingException exception = assertThrows(WritingException.class,
                () -> new YamlWriter().write(config(), new FailingWriter(false)));

        assertEquals("write failed", rootMessage(exception));
    }

    @Test
    public void testAFailingFlushIsReportedAsAWritingException() {
        WritingException exception = assertThrows(WritingException.class,
                () -> new YamlWriter().write(config(), new FailingWriter(true)));

        assertEquals("flush failed", rootMessage(exception));
    }
}
