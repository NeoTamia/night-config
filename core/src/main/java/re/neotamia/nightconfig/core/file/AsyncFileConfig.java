package re.neotamia.nightconfig.core.file;

import static java.nio.file.StandardOpenOption.*;

import java.io.BufferedWriter;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.concurrent.*;

import re.neotamia.nightconfig.core.*;
import re.neotamia.nightconfig.core.concurrent.ConcurrentCommentedConfig;
import re.neotamia.nightconfig.core.concurrent.StampedConfig;
import re.neotamia.nightconfig.core.io.*;
import re.neotamia.nightconfig.core.utils.ConcurrentCommentedConfigWrapper;

/**
 * @author TheElectronWill
 */
final class AsyncFileConfig extends ConcurrentCommentedConfigWrapper<StampedConfig>
		implements CommentedFileConfig {
	/**
	 * Holder for the executor service: allows to create the executor on demand in a thread-safe way
	 * (thanks to class initialization rules).
	 */
	private static final class LazyExecutorHolder {
		// Lazily evaluated executor service, shared between all instances of WriteAsyncFileConfig.
		private static final ScheduledExecutorService sharedExecutor;
		static {
			int poolSize = Runtime.getRuntime().availableProcessors();
			ThreadFactory defaultFactory = Executors.defaultThreadFactory();
			ThreadFactory factory = r -> {
				Thread t = defaultFactory.newThread(r);
				t.setDaemon(true);
				return t;
			};
			sharedExecutor = Executors.newScheduledThreadPool(poolSize, factory);
		}
	}

	/**
	 * When a config is modified, wait for the debounce time to expire before saving it to the file.
	 * Any modification resets the countdown, there needs to be a period of "calm" before the save is triggered.
	 */
	static final Duration DEFAULT_WRITE_DEBOUNCE_TIME = Duration.ofSeconds(1);

	/** True to make load() asynchronous (false by default). */
	private final boolean asyncLoad;

	/** True if the FileConfig is closed and cannot be used anymore. */
	private volatile boolean closed;

	/** Path of the file associated to the config. */
	private final Path nioPath;

	/** Debounced saving task. It runs on the shared executor. */
	private final DebouncedRunnable saveTask;

	// Serializing
	private final ConfigWriter configWriter;
	private final WritingMode writingMode;

	// Parsing
	private final ConfigParser<?> configParser;
	private final ParsingMode parsingMode;
	private final FileNotFoundAction notFoundAction;
	private final Charset charset;

	// Listeners
	private final ConfigLoadFilter reloadFilter;
	private final Runnable saveListener, loadListener;

	AsyncFileConfig(StampedConfig config, Path nioPath, Charset charset, ConfigWriter writer,
			WritingMode writingMode, ConfigParser<?> parser,
			ParsingMode parsingMode, FileNotFoundAction notFoundAction,
			boolean asyncLoad, ConfigLoadFilter reloadFilter,
			Runnable saveListener, Runnable loadListener,
			Duration debounceTime) {

		super(config);
		this.asyncLoad = asyncLoad;
		this.nioPath = nioPath;

		// writing
		this.writingMode = writingMode;
		this.configWriter = writer;
		this.saveTask = new DebouncedRunnable(this::saveNow, debounceTime);

		// parsing
		this.configParser = parser;
		this.parsingMode = parsingMode;
		this.notFoundAction = notFoundAction;
		this.charset = charset;

		// listeners
		this.reloadFilter = reloadFilter;
		this.saveListener = saveListener;
		this.loadListener = loadListener;
	}

	// ----- internal -----
	/**
	 * Saves the configuration now (blocking IO).
	 * It avoids locking the StampedConfig during the IO operation:
	 * - copy the config into a new config (lock!)
	 * - write the copy to the file (no lock)
	 */
	private void saveNow() {
		UnmodifiableConfig copy = config.newAccumulatorCopy();
		synchronized (this) {
			// If REPLACE_ATOMIC, write to a temporary file and then move it atomically to the config file.
			// The FileWriter is not kept open in that case, because the temporary file will no longer exist after the
			// move.
			if (writingMode == WritingMode.REPLACE_ATOMIC) {
				Path tmp = nioPath.resolveSibling(IoUtils.tempConfigFileName(nioPath));
				try (BufferedWriter writer = Files.newBufferedWriter(tmp, charset, WRITE, CREATE, TRUNCATE_EXISTING)) {
					configWriter.write(copy, writer);
				} catch (IOException e) {
					String msg = String.format("Failed to write (%s) the config to: %s",
                            writingMode, tmp);
					throw new WritingException(msg, e);
				}
				// Flush and close the output before atomically moving the file.
				try {
					IoUtils.retryIfAccessDenied("move", () -> Files.move(tmp, nioPath, StandardCopyOption.ATOMIC_MOVE));
				} catch (AtomicMoveNotSupportedException e) {
					// can fail in some conditions (OS and filesystem-dependent)
					String msg = String.format(
							"Failed to atomically move the config from '%s' to '%s': WritingMode.REPLACE_ATOMIC is not supported for this path, use WritingMode.REPLACE instead.\n%s",
                            tmp, nioPath,
							"Note: you may see *.new.tmp files after this error, they contain the \"new version\" of your configurations and can be safely removed."
									+ "If you want, you can manually copy their content into your regular configuration files (replacing the old config).");
					throw new WritingException(msg, e);
				} catch (IOException e) {
					// regular IO exception
					String msg = String.format("Failed to atomically write (%s) the config to: %s",
                            writingMode, tmp);
					throw new WritingException(msg, e);
				}
			} else {
				BufferedWriter fileWriter;
				OpenOption lastOption = (writingMode == WritingMode.APPEND) ? APPEND : TRUNCATE_EXISTING;
				try {
					fileWriter = Files.newBufferedWriter(nioPath, charset, WRITE, CREATE, lastOption);
				} catch (IOException e) {
					throw new WritingException("Failed to open a BufferedWriter on: " + nioPath, e);
				}
				configWriter.write(copy, fileWriter);
				try {
					if (closed) {
						fileWriter.close();
					} else {
						fileWriter.flush();
					}
				} catch (IOException e) {
					String op = closed ? "close" : "flush";
					String msg = String
							.format("Buffer %s failed while saving asynchronous FileConfig.", op);
					throw new WritingException(msg, e);
				}
			}
		}
		saveListener.run();
	}

	/**
	 * Loads the configuration now (blocking IO).
	 * <p>
	 * A REPLACE load locks the StampedConfig for a minimal amount of time:
	 * - read the bytes of the file, then parse them into a new config (no config lock, the parser
	 * is taken alone)
	 * - convert the config entries to be compatible with StampedConfig (make the subconfigs all StampedConfigs -
	 * no lock)
	 * - atomically replace the old config by the new config (lock!)
	 * <p>
	 * A MERGE or an ADD load does not parse the file into a new config: the bytes of the file are
	 * read once, outside the lock, then parsed into the config, under its lock, by the parsing
	 * mode. Only a REPLACE load reads the file into a configuration of its own.
	 */
	private void loadNow() {
		if (parsingMode != ParsingMode.REPLACE) {
			if (loadWithParsingMode(configParser, nioPath, notFoundAction, charset, parsingMode,
					reloadFilter, config)) {
				loadListener.run();
			}
			return;
		}
		// A parser is not thread-safe, and the loads of a FileConfig, or of the configs built from
		// one builder, share one: they parse one at a time. A MERGE or an ADD load locks the
		// config first and takes the parser second, never the other way round; a REPLACE load
		// holds no config, so it takes the parser alone. The file, and the file-not-found action,
		// are read outside the parser's monitor.
		byte[] data;
		try {
			data = Files.notExists(nioPath) && !notFoundAction.run(nioPath, configParser.getFormat())
					? null : Files.readAllBytes(nioPath);
		} catch (IOException e) {
			throw new WritingException("An I/O error occured", e);
		}
		Config newConfig;
		synchronized (configParser) {
			newConfig = data == null ? configParser.getFormat().createConfig()
					: configParser.parse(new ByteArrayInputStream(data), charset);
		}
		CommentedConfig newCC = CommentedConfig.fake(newConfig);

		if (reloadFilter != null && !reloadFilter.acceptNewVersion(newCC)) {
			return; // reload cancelled
		}

		// We cannot choose the type of the config returned by the parser.
		// Even configParser.parse(nioPath, conf) is flawed because it creates subconfigs whose type
		// depends on the parser, not with conf.createSubConfig()!
		StampedConfig newSafeContent = config.createSubConfig(); // this is actually an independant config
		newSafeContent.putAll(newCC);
		newSafeContent.putAllComments(newCC);
		String headerComment = newCC.getHeaderComment();
		if (headerComment != null) {
			newSafeContent.setHeaderComment(headerComment);
		}
		ConfigComments.copyAll(newCC, newSafeContent);
		config.replaceContentBy(newSafeContent); // replaces the header and the layout too, under the same lock
		// It could work with SynchronizedConfig too:
		// if (config instanceof SynchronizedConfig) {
		// 		SynchronizedConfig real = (SynchronizedConfig) config;
		// 		SynchronizedConfig newSafeContent = real.createSubConfig(); // not totally independent but ok for replace
		// 		convertConfig(newCC, newSafeContent);
		// 		real.replaceContentBy(newSafeContent);
		// }
		loadListener.run();
	}

	/**
	 * Loads a file into a configuration with MERGE or ADD. The file is read once; the filter, if
	 * any, judges it as a new configuration; then the parser reads it into the configuration,
	 * under its lock, and puts it by the mode exactly as a parse into that configuration does:
	 * the tables are merged key by key, a value the format writes whole, a TOML inline table, is
	 * put whole, and the comments follow the values.
	 *
	 * @return {@code false} if the filter refused the new version of the file
	 */
	static boolean loadWithParsingMode(ConfigParser<?> parser, Path file,
			FileNotFoundAction notFoundAction, Charset charset, ParsingMode parsingMode,
			ConfigLoadFilter filter, ConcurrentCommentedConfig config) {
		byte[] data;
		try {
			data = Files.notExists(file) && !notFoundAction.run(file, parser.getFormat())
					? null : Files.readAllBytes(file);
		} catch (IOException e) {
			throw new WritingException("An I/O error occured", e);
		}
		if (filter != null) {
			// the parser is not thread-safe: one load parses at a time. The config is not touched
			// here, so the parser is only taken, never while the config is held
			Config newConfig;
			synchronized (parser) {
				newConfig = data == null ? parser.getFormat().createConfig()
						: parser.parse(new ByteArrayInputStream(data), charset);
			}
			if (!filter.acceptNewVersion(CommentedConfig.fake(newConfig))) {
				return false; // reload cancelled
			}
		}
		if (data != null) {// no file: nothing to merge nor to add
			config.bulkCommentedUpdate(view -> {
				// the config is locked first, the parser second: a load never takes the config
				// while it holds the parser
				synchronized (parser) {
					parser.parse(new ByteArrayInputStream(data), view, parsingMode, charset);
				}
			});
		}
		return true;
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
		saveTask.run(LazyExecutorHolder.sharedExecutor);
	}

	/** Loads the config from a background thread. Returns quickly, without waiting the loading to complete. */
	public void asyncLoad() {
		LazyExecutorHolder.sharedExecutor.execute(this::loadNow);
	}

	@Override
	public void load() {
		if (closed) {
			throw new IllegalStateException("This FileConfig is closed, cannot load().");
		}
		if (asyncLoad) {
			asyncLoad();
		} else {
			loadNow(); // blocking operation
		}
	}

	@Override
	public void close() {
		this.closed = true;
	}
}
