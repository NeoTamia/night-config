package re.neotamia.nightconfig.toml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.io.ParsingException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The default TOML version of the fork is 1.0: TOML 1.1 is available, but it has to be enabled on
 * the parser. This test pins that choice.
 */
class TomlVersionDefaultTest {

    /** The {@code \e} escape (CSI, U+001B) only exists in TOML 1.1. */
    private static final String V1_1_ONLY = "csi = \"\\e[\"\n";

    @Test
    void defaultsToTomlV1_0() {
        assertEquals(TomlVersion.v1_0, new TomlParser().getTomlVersion());
    }

    @Test
    void refusesTomlV1_1ConstructsByDefault() {
        assertThrows(ParsingException.class, () -> new TomlParser().parse(V1_1_ONLY));
    }

    @Test
    void acceptsTomlV1_1ConstructsWhenEnabled() {
        TomlParser parser = new TomlParser();
        parser.setTomlVersion(TomlVersion.v1_1);

        CommentedConfig config = parser.parse(V1_1_ONLY);

        assertEquals(String.valueOf((char) 0x1B) + "[", config.get("csi"));
    }
}
