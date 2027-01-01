import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.ObjectDeserializer;
import re.neotamia.nightconfig.core.serde.ObjectSerializer;
import re.neotamia.nightconfig.core.serde.SerdeConstraintException;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAllowedValues;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDecimalMax;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDecimalMin;
import re.neotamia.nightconfig.core.serde.annotations.SerdeLength;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMax;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMin;
import re.neotamia.nightconfig.core.serde.annotations.SerdePattern;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSize;
import re.neotamia.nightconfig.toml.TomlFormat;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Section 1 of the quickstart of spec 004: the constraints of a model read from a TOML file and
 * written back, with the default engine.
 */
public class ConstraintQuickstartTest {

    public static class ServerConfig {
        @SerdeMin(1) @SerdeMax(65535)
        public int port = 25565;

        @SerdeDecimalMin(value = 0, exclusive = true) @SerdeDecimalMax(1)
        public double ratio = 0.5;

        @SerdeLength(min = 1, max = 16) @SerdePattern("^[a-z][a-z0-9_]*$")
        public String name = "server";

        @SerdeAllowedValues({"survival", "creative"})
        public String mode = "survival";

        @SerdeSize(min = 1, max = 5)
        public List<String> servers = List.of("example.org");

        @SerdeLength(max = 16)
        public String title = "title";

        public Limits limits = new Limits();

        public List<Backup> backups = new ArrayList<>();
    }

    public static class Limits {
        @SerdeMax(100)
        public int players = 10;
    }

    public static class Backup {
        @SerdeMin(1) @SerdeMax(65535)
        public int port = 1;
    }

    private static final String FILE = """
        port = 70000
        ratio = 0.5
        name = "server"
        mode = "survival"
        servers = ["example.org"]
        title = "title"

        [limits]
        players = 101

        [[backups]]
        port = 1

        [[backups]]
        port = 0
        """;

    private static Config parse(String toml) {
        return TomlFormat.instance().createParser().parse(toml);
    }

    @Test
    void aFileWithThreeViolationsIsRefusedWithAllOfThem() {
        SerdeConstraintException error = assertThrows(SerdeConstraintException.class,
            () -> ObjectDeserializer.standard().deserializeFields(parse(FILE), ServerConfig::new));

        assertEquals("""
            3 constraint violations:
              - port: must be at most 65535, found 70000
              - limits.players: must be at most 100, found 101
              - backups[1].port: must be at least 1, found 0""", error.getMessage());
        assertEquals(List.of("backups", 1, "port"), error.getViolations().get(2).path());
    }

    @Test
    void theFixedFileIsReadWithItsValues() {
        String fixed = FILE.replace("port = 70000", "port = 8080")
            .replace("players = 101", "players = 20").replace("port = 0", "port = 2");
        ServerConfig read = ObjectDeserializer.standard().deserializeFields(parse(fixed),
            ServerConfig::new);

        assertEquals(8080, read.port);
        assertEquals(20, read.limits.players);
        assertEquals(2, read.backups.get(1).port);
    }

    @Test
    void aRefusedWriteLeavesTheDestinationEmpty() {
        ServerConfig server = new ServerConfig();
        server.ratio = 0;
        Config destination = TomlFormat.newConfig();

        SerdeConstraintException error = assertThrows(SerdeConstraintException.class,
            () -> ObjectSerializer.standard().serializeFields(server, destination));
        assertEquals(1, error.getViolations().size());
        assertEquals("ratio: must be greater than 0, found 0.0",
            error.getViolations().get(0).message());
        assertTrue(destination.isEmpty());
    }

    @Test
    void theLengthCountsTheEmojiAsOneCharacterEach() {
        ServerConfig server = new ServerConfig();
        String emoji = "\uD83D\uDE00";
        server.title = emoji.repeat(16);
        Config written = assertDoesNotThrow(
            () -> ObjectSerializer.standard().serializeFields(server, TomlFormat::newConfig));
        assertEquals(emoji.repeat(16), written.get("title"));

        server.title = emoji.repeat(17);
        SerdeConstraintException error = assertThrows(SerdeConstraintException.class,
            () -> ObjectSerializer.standard().serializeFields(server, TomlFormat::newConfig));
        assertEquals(1, error.getViolations().size());
        assertEquals("title: must have at most 16 characters, found \"" + emoji.repeat(17)
            + "\" (17 characters)", error.getViolations().get(0).message());
    }
}
