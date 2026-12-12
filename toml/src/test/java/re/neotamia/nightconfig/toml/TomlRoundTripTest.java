package re.neotamia.nightconfig.toml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Regression guard for TOML 1.0: a document that uses the whole 1.0 syntax is read and written back
 * byte for byte as before, whatever the TOML 1.1 work changes elsewhere.
 * <p>
 * The expected file was produced by {@link TomlParser} and {@link TomlWriter} on the fork before the
 * TOML 1.1 port. It is not regenerated: a difference means the 1.0 output changed. Spec 002 changed
 * it once, on purpose: the blank lines before {@code literal}, {@code description} and {@code tags}
 * are the ones of the source, which FR-015 keeps.
 */
class TomlRoundTripTest {

    private static String read(String resource) {
        try (InputStream stream = TomlRoundTripTest.class.getResourceAsStream("/" + resource)) {
            if (stream == null) {
                throw new IllegalArgumentException("missing test resource: " + resource);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void v10DocumentIsWrittenBackUnchanged() {
        String source = read("roundtrip-v1.0.toml");

        CommentedConfig config = new TomlParser().parse(new StringReader(source));
        String written = new TomlWriter().writeToString(config);

        assertEquals(read("roundtrip-v1.0.expected.toml"), written);
    }
}
