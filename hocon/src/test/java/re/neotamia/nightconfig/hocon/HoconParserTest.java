package re.neotamia.nightconfig.hocon;

import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.InMemoryCommentedFormat;
import re.neotamia.nightconfig.core.concurrent.StampedConfig;
import re.neotamia.nightconfig.core.concurrent.SynchronizedConfig;
import re.neotamia.nightconfig.core.file.FileNotFoundAction;
import re.neotamia.nightconfig.core.io.ParsingMode;

import java.io.File;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.HashMap;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author TheElectronWill
 */
class HoconParserTest {

	@Test
	public void readWriteReadAgain() {
		File file = new File("test.hocon");
		CommentedConfig parsed = new HoconParser().parse(file, FileNotFoundAction.THROW_ERROR);
		Util.checkExample(parsed);

		java.io.StringWriter sw = new StringWriter();
		HoconWriter writer = new HoconWriter();
		writer.write(parsed, sw);

		CommentedConfig reparsed = new HoconParser().parse(new StringReader(sw.toString()));
		Util.checkExample(reparsed);
		assertEquals(parsed, reparsed);
	}

	/**
	 * HOCON keeps the header and the comments above the keys, and nothing else: a configuration that
	 * carries the positions of the layout, its blank lines and its footers is written like the same
	 * configuration without them (spec 002, FR-024).
	 */
	@Test
	public void theLayoutIsNotWritten() {
		CommentedConfig plain = InMemoryCommentedFormat.defaultInstance().createConfig();
		plain.set("a", 1);

		CommentedConfig commented = InMemoryCommentedFormat.defaultInstance().createConfig();
		commented.set("a", 1);
		commented.setHeaderComment("the header");
		commented.setComment("a", "above a");
		CommentLayout layout = commented.getCommentLayout();
		layout.setComment("a", CommentTarget.KEY, CommentPosition.INLINE, "inline a");
		layout.setComment("a", CommentTarget.VALUE, CommentPosition.BEFORE, "before the value");
		layout.setComment("a", CommentTarget.VALUE, CommentPosition.AFTER, "after the value");
		layout.setBlankLinesBefore("a", 2);
		layout.setFooterComment("the footer");

		StringWriter written = new StringWriter();
		new HoconWriter().write(commented, written);

		StringWriter expected = new StringWriter();
		new HoconWriter().write(plain, expected);

		// the header and the comment above the key are the two places HOCON has, and only those
		assertEquals("# the header\n\n# above a\na: 1\n", written.toString());
		String withoutComments = expected.toString().substring(expected.toString().indexOf("a: 1"));
		assertTrue(written.toString().endsWith(withoutComments));
	}

	@Test
	public void readToSynchronizedConfig() {
		File f = new File("test.hocon");
		SynchronizedConfig config = new SynchronizedConfig(InMemoryCommentedFormat.defaultInstance(), HashMap::new);
		new HoconParser().parse(f, config, ParsingMode.REPLACE, FileNotFoundAction.THROW_ERROR);
		Util.checkExample(config);
	}

	@Test
	public void readToStampedConfig() {
		File f = new File("test.hocon");
		StampedConfig config = new StampedConfig(InMemoryCommentedFormat.defaultInstance(), HashMap::new);
		new HoconParser().parse(f, config, ParsingMode.REPLACE, FileNotFoundAction.THROW_ERROR);
		Util.checkExample(config);
	}

}
