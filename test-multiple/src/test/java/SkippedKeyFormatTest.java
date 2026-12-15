import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.serde.ObjectDeserializer;
import re.neotamia.nightconfig.core.serde.ObjectSerializer;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf.SkipSerIf;
import re.neotamia.nightconfig.json.JsonFormat;
import re.neotamia.nightconfig.toml.TomlFormat;
import re.neotamia.nightconfig.yaml.YamlFormat;

/**
 * A config written with conditionally skipped keys, then parsed again, reads back the state that
 * was written, in every format.
 */
public class SkippedKeyFormatTest {
	public static class Section {
		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		public List<String> tags = new ArrayList<>(List.of("default"));
	}

	public record Server(
		String name,
		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY) List<String> tags,
		@SerdeSkipSerializingIf(SkipSerIf.IS_NULL) String nick
	) {
	}

	public static class Model {
		public String name = "d";

		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		public List<String> tags = new ArrayList<>(List.of("default"));

		@SerdeSkipSerializingIf(SkipSerIf.IS_NULL)
		public String nick = "anon";

		public Section section = new Section();

		public List<Section> sections = new ArrayList<>(List.of(new Section()));

		public Map<String, Section> byName = new LinkedHashMap<>(Map.of("x", new Section()));

		public List<Server> servers = new ArrayList<>();
	}

	static Stream<Arguments> formats() {
		return Stream.of(
			Arguments.of(JsonFormat.fancyInstance()),
			Arguments.of(YamlFormat.defaultInstance()),
			Arguments.of(TomlFormat.instance()));
	}

	@ParameterizedTest
	@MethodSource("formats")
	public void theSavedStateIsReadBack(ConfigFormat<?> format) {
		Model saved = new Model();
		saved.tags.clear();
		saved.nick = null;
		saved.section.tags.clear();
		saved.sections.get(0).tags.clear();
		saved.byName.get("x").tags.clear();
		saved.servers.add(new Server("a", List.of(), null));
		saved.servers.add(new Server("b", List.of("t"), "n"));

		Config written = ObjectSerializer.standard().serializeFields(saved, format::createConfig);
		String text = format.createWriter().writeToString(written);
		Config parsed = format.createParser().parse(text);
		assertFalse(parsed.contains("tags"), text);
		assertFalse(parsed.contains("nick"), text);
		assertFalse(parsed.contains("section.tags"), text);

		Model read = ObjectDeserializer.standard().deserializeFields(parsed, Model::new);

		assertEquals("d", read.name);
		assertEquals(List.of(), read.tags);
		assertNull(read.nick);
		assertEquals(List.of(), read.section.tags);
		assertEquals(List.of(), read.sections.get(0).tags);
		assertEquals(List.of(), read.byName.get("x").tags);
		assertEquals(saved.servers, read.servers);
	}
}
