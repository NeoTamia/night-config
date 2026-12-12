package re.neotamia.nightconfig.core.file;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Path;

import re.neotamia.nightconfig.core.*;
import re.neotamia.nightconfig.core.concurrent.SynchronizedConfig;
import re.neotamia.nightconfig.core.io.ConfigParser;
import re.neotamia.nightconfig.core.io.ConfigWriter;
import re.neotamia.nightconfig.core.io.ParsingMode;
import re.neotamia.nightconfig.core.io.WritingMode;
import re.neotamia.nightconfig.core.utils.ConcurrentCommentedConfigWrapper;

/**
 * @author TheElectronWill
 */
final class SyncFileConfig extends ConcurrentCommentedConfigWrapper<SynchronizedConfig> implements CommentedFileConfig {
	private final Path nioPath;
	private final Charset charset;
	private volatile boolean closed;

	// Serializing
	private final ConfigWriter writer;
	private final WritingMode writingMode;

	// Parsing
	private final ConfigParser<?> parser;
	private final FileNotFoundAction nefAction;
	private final ParsingMode parsingMode;

	// Listeners
	private final ConfigLoadFilter reloadFilter;
	private final Runnable saveListener, loadListener;

	SyncFileConfig(SynchronizedConfig config, Path nioPath, Charset charset, ConfigWriter writer,
			WritingMode writingMode, ConfigParser<?> parser,
			ParsingMode parsingMode, FileNotFoundAction nefAction,
			ConfigLoadFilter reloadFilter,
			Runnable saveListener, Runnable loadListener) {

		// Synchronize the reads and writes on the underlying configuration, to make it thread-safe.
		// Since this is `Write*Sync*FileConfig`, we only allow one read or write at a time.
		super(config);

		this.nioPath = nioPath;
		this.charset = charset;
		this.writer = writer;
		this.parser = parser;
		this.parsingMode = parsingMode;
		this.nefAction = nefAction;
		this.writingMode = writingMode;
		this.reloadFilter = reloadFilter;
		this.saveListener = saveListener;
		this.loadListener = loadListener;
	}

	// ---- FileConfig ----

	@Override
	public File getFile() {
		return nioPath.toFile();
	}

	@Override
	public Path getNioPath() {
		return nioPath;
	}

	@Override
	public void save() {
		if (closed) {
			throw new IllegalStateException("This FileConfig is closed, cannot save().");
		}
		config.bulkCommentedRead(config -> {
			writer.write(config, nioPath, writingMode, charset);
		});
		saveListener.run();
	}

	@Override
	public void load() {
		if (closed) {
			throw new IllegalStateException("This FileConfig is closed, cannot load().");
		}
		if (reloadFilter == null) {
			config.bulkCommentedUpdate(view -> {
				// the config is locked first, the parser second: a load never takes the config
				// while it holds the parser
				synchronized (parser) {
					parser.parse(nioPath, view, parsingMode, nefAction, charset);
				}
			});
		} else if (parsingMode == ParsingMode.REPLACE) {
			// the parser is not thread-safe, and the loads of the configs built from one builder
			// share one: one load parses at a time. The config is not touched here, so the parser
			// is only taken, never while the config is held
			Config newConfig;
			synchronized (parser) {
				newConfig = parser.parse(nioPath, nefAction, charset);
			}
			CommentedConfig newCC = CommentedConfig.fake(newConfig);
			if (!reloadFilter.acceptNewVersion(newCC)) {
				return; // reload cancelled
			}
			config.replaceContentBy(newCC);
		} else if (!AsyncFileConfig.loadWithParsingMode(parser, nioPath, nefAction, charset,
				parsingMode, reloadFilter, config)) {
			return; // reload cancelled
		}
		loadListener.run();
	}

	@Override
	public void close() {
		closed = true;
	}
}
