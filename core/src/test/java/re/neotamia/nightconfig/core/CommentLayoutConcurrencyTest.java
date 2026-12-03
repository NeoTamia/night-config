package re.neotamia.nightconfig.core;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.concurrent.StampedConfig;
import re.neotamia.nightconfig.core.concurrent.SynchronizedConfig;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * The comment layout of a configuration that is used from several threads is published once, and
 * its writes are synchronized or backed by concurrent maps.
 *
 * @author NeoTamia
 */
class CommentLayoutConcurrencyTest {
	private static final int THREADS = 8;

	private static CommentedConfig concurrentInMemory() {
		return new SimpleCommentedConfig(new ConcurrentHashMap<>(),
				InMemoryCommentedFormat.defaultInstance());
	}

	private static void assertPublishedOnce(CommentedConfig config) throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(THREADS);
		try {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<CommentLayout>> futures = new ArrayList<>(THREADS);
			for (int i = 0; i < THREADS; i++) {
				futures.add(executor.submit(() -> {
					start.await();
					return config.getCommentLayout();
				}));
			}
			start.countDown();
			CommentLayout expected = futures.get(0).get(5, TimeUnit.SECONDS);
			for (Future<CommentLayout> future : futures) {
				assertSame(expected, future.get(5, TimeUnit.SECONDS));
			}
		} finally {
			executor.shutdownNow();
		}
	}

	private static void writeFromSeveralThreads(CommentLayout layout) throws Exception {
		int perThread = 50;
		ExecutorService executor = Executors.newFixedThreadPool(THREADS);
		try {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<?>> futures = new ArrayList<>(THREADS);
			for (int thread = 0; thread < THREADS; thread++) {
				int threadIndex = thread;
				futures.add(executor.submit(() -> {
					start.await();
					for (int index = 0; index < perThread; index++) {
						layout.setComment("k" + threadIndex + "-" + index,
								CommentTarget.VALUE, CommentPosition.INLINE,
								"c" + threadIndex + "-" + index);
					}
					return null;
				}));
			}
			start.countDown();
			for (Future<?> future : futures) {
				future.get(5, TimeUnit.SECONDS);
			}
		} finally {
			executor.shutdownNow();
		}

		for (int thread = 0; thread < THREADS; thread++) {
			for (int index = 0; index < 50; index++) {
				assertEquals("c" + thread + "-" + index, layout.getComment(
						"k" + thread + "-" + index, CommentTarget.VALUE, CommentPosition.INLINE));
			}
		}
	}

	@Test
	public void testTheLayoutOfAConcurrentInMemoryConfigIsPublishedOnce() throws Exception {
		assertPublishedOnce(concurrentInMemory());
	}

	@Test
	public void testTheLayoutOfAStampedConfigIsPublishedOnce() throws Exception {
		assertPublishedOnce(new StampedConfig());
	}

	@Test
	public void testTheLayoutOfASynchronizedConfigIsPublishedOnce() throws Exception {
		assertPublishedOnce(SynchronizedConfig.convert(CommentedConfig.inMemory()));
	}

	@Test
	public void testTheLayoutOfAConcurrentConfigTakesConcurrentWrites() throws Exception {
		CommentedConfig config = concurrentInMemory();
		writeFromSeveralThreads(config.getCommentLayout());
	}

	@Test
	public void testTheLayoutOfASynchronizedMapConfigTakesConcurrentWrites() throws Exception {
		// Config.getDefaultMapCreator(true) makes a Collections.synchronizedMap: thread-safe, but
		// not a ConcurrentMap
		Map<String, Object> values = Config.getDefaultMapCreator(true).get();
		CommentedConfig config = new SimpleCommentedConfig(values,
				InMemoryCommentedFormat.defaultInstance());

		writeFromSeveralThreads(config.getCommentLayout());
	}

	@Test
	public void testTheLayoutOfAStampedConfigTakesConcurrentWrites() throws Exception {
		writeFromSeveralThreads(new StampedConfig().getCommentLayout());
	}

	@Test
	public void testTheLayoutOfASynchronizedConfigTakesConcurrentWrites() throws Exception {
		writeFromSeveralThreads(SynchronizedConfig.convert(CommentedConfig.inMemory())
				.getCommentLayout());
	}

	/**
	 * The copy of an accumulator takes the read lock of the configuration, then reads the layout of
	 * that configuration. A StampedLock is not reentrant: reading the entries of the configuration
	 * there would take the lock a second time, and wait on itself as soon as a writer is queued.
	 */
	@Test
	public void testACopyUnderTheLockDoesNotHang() {
		assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
			StampedConfig config = new StampedConfig();
			for (int index = 0; index < 20; index++) {
				config.set("k" + index, index);
			}
			AtomicBoolean stop = new AtomicBoolean();
			List<Future<?>> futures = new ArrayList<>();
			try (ExecutorService executor = Executors.newFixedThreadPool(11, runnable -> {
				Thread thread = new Thread(runnable);
				thread.setDaemon(true); // a hang must not keep the test JVM alive
				return thread;
			})) {
				for (int thread = 0; thread < 4; thread++) {
					int index = thread;
					futures.add(executor.submit(() -> {
						while (!stop.get()) {
							config.set("w" + index, index);
							config.setComment("w" + index, "comment " + index);
						}
					}));
				}
				for (int thread = 0; thread < 4; thread++) {
					futures.add(executor.submit(() -> {
						while (!stop.get()) {
							config.bulkCommentedRead(view -> view.size() + view.getComment("w0"));
						}
					}));
				}
				for (int thread = 0; thread < 3; thread++) {
					futures.add(executor.submit(() -> {
						while (!stop.get()) {
							config.newAccumulatorCopy();
						}
					}));
				}

				Thread.sleep(2000);
				stop.set(true);
				for (Future<?> future : futures) {
					future.get(5, TimeUnit.SECONDS);
				}
			}
		});
	}

	@Test
	public void testTheLayoutOfAStampedConfigIsItsOwnAfterReplacingTheContent() {
		StampedConfig config = new StampedConfig();
		StampedConfig.Accumulator accumulator = config.newAccumulator();
		accumulator.set("a", 1);
		CommentLayout accumulatorLayout = accumulator.getCommentLayout();
		accumulatorLayout.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, "inline a");

		config.replaceContentBy(accumulator);

		// the content of the accumulator is copied, not shared: its layout is not concurrent
		assertNotSame(accumulatorLayout, config.getCommentLayout());
		assertEquals("inline a", config.getCommentLayout()
				.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
	}
}
