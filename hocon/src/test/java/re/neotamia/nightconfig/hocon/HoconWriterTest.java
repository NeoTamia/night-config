package re.neotamia.nightconfig.hocon;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.InMemoryCommentedFormat;
import re.neotamia.nightconfig.core.concurrent.StampedConfig;
import re.neotamia.nightconfig.core.concurrent.SynchronizedConfig;

/**
 * @author TheElectronWill
 */
public class HoconWriterTest {
	@Test
	public void emptyStringRoundTrips() {
		CommentedConfig config = HoconFormat.newConfig();
		config.set("text", "");

		String written = HoconFormat.instance().createWriter().writeToString(config);
		CommentedConfig parsed = HoconFormat.instance().createParser().parse(written);
		assertEquals("", parsed.get("text"));
	}

	/** Strings the HOCON parser reads differently when they are written without quotes. */
	@ParameterizedTest
	@ValueSource(strings = {" ", " a", "a ", "\u00a0a", "\ufeffa", "true", "false", "null", "truex",
		"null x", "42", "-1", "1e5", "1.5", "a//b", "x\ny", "x\ry", "a\tb", "a\u0001b", " \u0001\b\f"})
	public void aStringValueRoundTrips(String value) {
		List<String> path = Collections.singletonList("k");
		CommentedConfig config = HoconFormat.newConfig();
		config.set(path, value);

		String written = HoconFormat.instance().createWriter().writeToString(config);
		CommentedConfig parsed = HoconFormat.instance().createParser().parse(written);
		assertEquals(value, parsed.get(path), () -> "written as: " + written);
	}

	/** Keys the HOCON parser reads differently when they are written without quotes. */
	@ParameterizedTest
	@ValueSource(strings = {" ", " a", "a ", "a.b", "1.0.0", "include", "include x", "a//b", "x\ny",
		"a\u0001b"})
	public void aKeyRoundTrips(String key) {
		CommentedConfig config = HoconFormat.newConfig();
		config.set(Collections.singletonList(key), "v");

		String written = HoconFormat.instance().createWriter().writeToString(config);
		CommentedConfig parsed = HoconFormat.instance().createParser().parse(written);
		assertEquals(Collections.singleton(key), parsed.valueMap().keySet(), () -> "written as: " + written);
	}

	/** Plain words, versions and paths stay unquoted. */
	@Test
	public void aPlainStringStaysUnquoted() {
		CommentedConfig config = HoconFormat.newConfig();
		config.set("name", "a b");
		config.set("version", "v1.0.0");
		config.set("path", "a/b");
		config.set("dir", "/tmp/");

		String written = HoconFormat.instance().createWriter().writeToString(config);
		assertEquals("name: a b\nversion: v1.0.0\npath: a/b\ndir: /tmp/\n", written.replace("\r\n", "\n"));
	}

	@Test
	public void write() throws IOException {
		CommentedConfig config = CommentedConfig.inMemory();
		Util.populateTest(config);

		String result = new HoconWriter().writeToString(config);
		assertEquals("""
                # Comment 1
                # Comment 2
                # Comment 3
                string: "\\"value\\""
                integer: 2
                long: 123456789
                double: 3.1415926535
                bool_array: [
                	true,\s
                	false,\s
                	true,\s
                	false
                ]
                config {
                	string: test
                	enum: C
                	sub {}
                }
                config_list: [
                	{
                		string: test
                		enum: C
                		sub {}
                	},\s
                	{
                		string: test
                		enum: C
                		sub {}
                	},\s
                	{
                		string: test
                		enum: C
                		sub {}
                	}
                ]
                enum: A
                """, result.replaceAll("\r\n", "\n"));
	}

	@Test
	public void writeSynchronizedConfig() {
		CommentedConfig config = new SynchronizedConfig(InMemoryCommentedFormat.defaultInstance(), HashMap::new);
		Util.populateTest(config);
		String result = new HoconWriter().writeToString(config);
		assertEquals(Util.EXPECTED_SERIALIZED, result);
	}

	@Test
	public void writeStampedConfig() {
		CommentedConfig config = new StampedConfig(InMemoryCommentedFormat.defaultInstance(), HashMap::new);
		Util.populateTest(config);
		String result = new HoconWriter().writeToString(config);
		assertEquals(Util.EXPECTED_SERIALIZED, result);
	}

}
