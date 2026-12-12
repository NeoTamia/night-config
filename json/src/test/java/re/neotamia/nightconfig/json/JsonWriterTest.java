package re.neotamia.nightconfig.json;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.nio.file.Path;
import java.nio.file.Files;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.InMemoryCommentedFormat;
import re.neotamia.nightconfig.core.concurrent.StampedConfig;
import re.neotamia.nightconfig.core.concurrent.SynchronizedConfig;
import re.neotamia.nightconfig.core.io.WritingMode;

/**
 * @author TheElectronWill
 */
public class JsonWriterTest {
    @TempDir
    Path tmp;

    @Test
    public void write() throws IOException {
        Config config = new SynchronizedConfig(InMemoryCommentedFormat.defaultInstance(), HashMap::new);
        Util.populateTest(config);

        var fancy = new FancyJsonWriter().writeToString(config);
        assertEquals(Util.EXPECTED_SERIALIZED_FANCY, fancy);

        var minimal = new MinimalJsonWriter().writeToString(config);
        assertEquals(Util.EXPECTED_SERIALIZED_MINIMAL, minimal);
    }

    @Test
    public void writeSynchronizedConfig() {
        Config config = new SynchronizedConfig(InMemoryCommentedFormat.defaultInstance(), HashMap::new);
        Util.populateTest(config);

        var fancy = new FancyJsonWriter().writeToString(config);
        assertEquals(Util.EXPECTED_SERIALIZED_FANCY, fancy);

        var minimal = new MinimalJsonWriter().writeToString(config);
        assertEquals(Util.EXPECTED_SERIALIZED_MINIMAL, minimal);
    }

    @Test
    public void writeStampedConfig() {
        Config config = new StampedConfig(InMemoryCommentedFormat.defaultInstance(), HashMap::new);
        Util.populateTest(config);

        var fancy = new FancyJsonWriter().writeToString(config);
        assertEquals(Util.EXPECTED_SERIALIZED_FANCY, fancy);

        var minimal = new MinimalJsonWriter().writeToString(config);
        assertEquals(Util.EXPECTED_SERIALIZED_MINIMAL, minimal);
    }

    @Test
    public void writeAppend() throws IOException {
        Config config = new SynchronizedConfig(InMemoryCommentedFormat.defaultInstance(), HashMap::new);
        Util.populateTest(config);

        Path configFile = tmp.resolve("appended.json");
        new MinimalJsonWriter().write(config, configFile, WritingMode.APPEND);
        assertEquals(Util.EXPECTED_SERIALIZED_MINIMAL, Files.readString(configFile));

        new MinimalJsonWriter().write(config, configFile, WritingMode.APPEND);
        assertEquals(Util.EXPECTED_SERIALIZED_MINIMAL + Util.EXPECTED_SERIALIZED_MINIMAL, Files.readString(configFile));
    }

    @Test
    public void writeAtomic() throws IOException {
        Config config = new SynchronizedConfig(InMemoryCommentedFormat.defaultInstance(), HashMap::new);
        Util.populateTest(config);

        Path configFile = tmp.resolve("config.json");
        assertFalse(Files.exists(configFile));

        new FancyJsonWriter().write(config, configFile, WritingMode.REPLACE_ATOMIC);
        assertEquals(List.of(), temporaryFiles(), "no temporary file is left behind");
        assertTrue(Files.exists(configFile));
        assertEquals(Util.EXPECTED_SERIALIZED_FANCY, Files.readString(configFile));

        new MinimalJsonWriter().write(config, configFile, WritingMode.REPLACE_ATOMIC);
        assertEquals(List.of(), temporaryFiles(), "no temporary file is left behind");
        assertTrue(Files.exists(configFile));
        assertEquals(Util.EXPECTED_SERIALIZED_MINIMAL, Files.readString(configFile));
    }


    /** The temporary files of REPLACE_ATOMIC, named like {@code config.new.k3x9qa.tmp.json}. */
    private List<Path> temporaryFiles() throws IOException {
        try (Stream<Path> files = Files.list(tmp)) {
            return files.filter(p -> p.getFileName().toString().startsWith("config.new.")).collect(Collectors.toList());
        }
    }
}
