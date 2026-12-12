package re.neotamia.nightconfig.json;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.io.ParsingException;
import re.neotamia.nightconfig.core.io.ParsingMode;

import java.io.StringReader;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * MERGE and ADD merge the objects of the document into the ones of the destination key by key,
 * as every format does: MERGE puts the values of the document, ADD keeps the ones of the
 * destination, both keep the keys only the destination has. A list is put whole.
 *
 * @author NeoTamia
 */
public class JsonParsingModeTest {

	private static final List<Supplier<Config>> DESTINATIONS = List.of(Config::inMemory,
			CommentedConfig::inMemory, CommentedConfig::inMemoryConcurrent);

	private static Config parse(Supplier<Config> destination, String text, ParsingMode mode) {
		Config config = destination.get();
		new JsonParser().parse(new StringReader("{\"t\": {\"x\": 0, \"y\": 2}, \"l\": [0]}"),
				config, ParsingMode.REPLACE);
		new JsonParser().parse(new StringReader(text), config, mode);
		return config;
	}

	@Test
	public void testTheObjectsAreMergedKeyByKey() {
		String text = "{\"t\": {\"x\": 1, \"z\": 3}, \"l\": [1, 2]}";
		for (Supplier<Config> destination : DESTINATIONS) {
			Config merged = parse(destination, text, ParsingMode.MERGE);
			assertEquals(1, merged.<Integer>get("t.x"));
			assertEquals(2, merged.<Integer>get("t.y"));
			assertEquals(3, merged.<Integer>get("t.z"));
			assertEquals(List.of(1, 2), merged.get("l"));

			Config added = parse(destination, text, ParsingMode.ADD);
			assertEquals(0, added.<Integer>get("t.x"));
			assertEquals(2, added.<Integer>get("t.y"));
			assertEquals(3, added.<Integer>get("t.z"));
			assertEquals(List.of(0), added.get("l"));
		}
	}

	@Test
	public void testARefusedDocumentLeavesTheDestinationAsItWas() {
		for (Supplier<Config> destination : DESTINATIONS) {
			for (ParsingMode mode : new ParsingMode[] {ParsingMode.MERGE, ParsingMode.ADD}) {
				Config config = destination.get();
				config.set("t.y", 2);

				assertThrows(ParsingException.class, () -> new JsonParser()
						.parse(new StringReader("{\"t\": {\"z\": 3}, \"a\": 1,, }"), config, mode));

				assertEquals(1, config.size(), mode.name());
				assertEquals(1, config.<Config>get("t").size(), mode.name());
			}
		}
	}
}
