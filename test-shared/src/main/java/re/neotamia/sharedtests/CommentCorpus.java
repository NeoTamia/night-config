package re.neotamia.sharedtests;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * Loader for the comment round-trip corpus, shared by the tests of the format modules.
 * <p>
 * A case is a pair of files in {@code /comments/}: the input {@code case.extension}, and the
 * expected result of reading it and writing it back, {@code case.expected.extension}. They are
 * plain text files, read as UTF-8.
 *
 * @author NeoTamia
 */
public final class CommentCorpus {
	/**
	 * Directory of the corpus, relative to the root of the classpath.
	 */
	public static final String DIRECTORY = "/comments/";

	private CommentCorpus() {
	}

	/**
	 * Reads the input text of a case.
	 *
	 * @param caseName  the name of the case, for example {@code above-inline}
	 * @param extension the file extension, for example {@code yaml}
	 * @return the text of the file {@code caseName.extension}, never null
	 */
	public static String input(String caseName, String extension) {
		return read(caseName + "." + extension);
	}

	/**
	 * Reads the text expected after reading the input of a case and writing it back.
	 *
	 * @param caseName  the name of the case, for example {@code above-inline}
	 * @param extension the file extension, for example {@code yaml}
	 * @return the text of the file {@code caseName.expected.extension}, never null
	 */
	public static String expected(String caseName, String extension) {
		return read(caseName + ".expected." + extension);
	}

	private static String read(String fileName) {
		String resource = DIRECTORY + fileName;
		try (InputStream in = CommentCorpus.class.getResourceAsStream(resource)) {
			if (in == null) {
				throw new IllegalStateException("Missing comment corpus resource: " + resource);
			}
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new UncheckedIOException("Cannot read comment corpus resource: " + resource, e);
		}
	}
}
