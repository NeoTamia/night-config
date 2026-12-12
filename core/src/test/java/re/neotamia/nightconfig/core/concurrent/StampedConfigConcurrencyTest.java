package re.neotamia.nightconfig.core.concurrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.fail;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.Timeout.ThreadMode;

import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.InMemoryCommentedFormat;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;

/**
 * Stresses the paths of {@link StampedConfig} where several threads lock the same
 * configuration: a regression must fail on the timeout, never hang the build.
 */
public class StampedConfigConcurrencyTest {
	// CI runners often have 2 cores: the contention has to come from the number of
	// threads, not from the number of cores, or a lost update slips through.
	private static final int THREADS = Math.max(8, Runtime.getRuntime().availableProcessors());
	private static final long DEADLOCK_TIMEOUT_SECONDS = 20;

	@SuppressWarnings("deprecation")
	private static StampedConfig newConfig() {
		return new StampedConfig(InMemoryCommentedFormat.defaultInstance(),
				Config.getDefaultMapCreator(false));
	}

	@Test
	@Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = ThreadMode.SEPARATE_THREAD)
	public void concurrentWritesCreateEachIntermediateLevelOnce() throws Exception {
		final int iterations = 3000;
		final StampedConfig config = newConfig();
		final Config[][] captured = new Config[THREADS][iterations];
		final CyclicBarrier barrier = new CyclicBarrier(THREADS);

		runConcurrently(THREADS, t -> {
			for (int i = 0; i < iterations; i++) {
				final int value = t * iterations + i;
				// all threads race to create the same levels: r<i>, r<i>.x, r<i>.y, r<i>.b.c.d
				barrier.await();
				config.set("r" + i + ".x.t" + t, value);
				config.set("r" + i + ".y.t" + t, value);
				config.add("r" + i + ".b.c.d.t" + t, value);
				config.setComment("r" + i + ".b.c.d.t" + t, "comment " + value);
				// distinct levels created side by side in the same map
				config.set("t" + t + "_" + i + ".a", value);
				// writes through a level captured after the thread's own write must stay visible
				final Config level = config.get("r" + i + ".b.c");
				level.set("via" + t, value);
				captured[t][i] = level;
			}
		});

		for (int i = 0; i < iterations; i++) {
			for (int t = 0; t < THREADS; t++) {
				final int value = t * iterations + i;
				final String where = "thread " + t + ", iteration " + i;
				assertEquals(value, config.<Integer>get("r" + i + ".x.t" + t), where);
				assertEquals(value, config.<Integer>get("r" + i + ".y.t" + t), where);
				assertEquals(value, config.<Integer>get("r" + i + ".b.c.d.t" + t), where);
				assertEquals("comment " + value, config.getComment("r" + i + ".b.c.d.t" + t),
						where);
				assertEquals(value, config.<Integer>get("t" + t + "_" + i + ".a"), where);
				assertEquals(value, config.<Integer>get("r" + i + ".b.c.via" + t), where);
				assertSame(config.get("r" + i + ".b.c"), captured[t][i],
						"the level captured by " + where + " was replaced");
			}
			assertEquals(THREADS, config.<Config>get("r" + i + ".x").size());
			assertEquals(THREADS, config.<Config>get("r" + i + ".y").size());
			assertEquals(THREADS, config.<Config>get("r" + i + ".b.c.d").size());
		}
		assertEquals(iterations * (1 + THREADS), config.size());
	}

	@Test
	@Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = ThreadMode.SEPARATE_THREAD)
	public void configsGivenToEachOtherOnTwoThreadsDoNotDeadlock() throws Exception {
		final int rounds = 20000;
		final StampedConfig a = newConfig();
		final StampedConfig b = newConfig();
		for (int k = 0; k < 20; k++) {
			a.set("a" + k, k);
			b.set("b" + k, k);
		}

		// each pair of threads uses the two configs in opposite orders
		runConcurrently(4, t -> {
			final StampedConfig self = t % 2 == 0 ? a : b;
			final StampedConfig other = t % 2 == 0 ? b : a;
			for (int i = 0; i < rounds; i++) {
				if (t < 2) {
					self.putAll(other);
					self.removeAll(other);
					self.set((t == 0 ? "a" : "b") + (i % 20), i);
				} else {
					self.equals(other);
				}
			}
		});
	}

	@Test
	@Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = ThreadMode.SEPARATE_THREAD)
	public void replacingTwoConfigsByEachOtherDoesNotDeadlock() throws Exception {
		final int rounds = 20000;
		final StampedConfig[][] pairs = new StampedConfig[rounds][];
		for (int i = 0; i < rounds; i++) {
			pairs[i] = new StampedConfig[] {newConfig(), newConfig()};
		}
		final CyclicBarrier barrier = new CyclicBarrier(2);

		runConcurrently(2, t -> {
			for (int i = 0; i < rounds; i++) {
				barrier.await();
				final StampedConfig self = pairs[i][t];
				final StampedConfig other = pairs[i][1 - t];
				try {
					self.replaceContentBy(other);
				} catch (IllegalStateException e) {
					// the other thread consumed this config first
				}
			}
		});
	}

	@Test
	@Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = ThreadMode.SEPARATE_THREAD)
	public void replacingAParentByItsChildDoesNotDeadlockWithReadersOfTheParent() throws Exception {
		// the readers lock the parent then the child, the replacement the two of them
		final int rounds = 20000;
		final StampedConfig[] parents = new StampedConfig[rounds];
		for (int i = 0; i < rounds; i++) {
			parents[i] = newConfig();
			parents[i].set("c.k", i);
		}
		final CyclicBarrier barrier = new CyclicBarrier(2);

		runConcurrently(2, t -> {
			for (int i = 0; i < rounds; i++) {
				barrier.await();
				final StampedConfig parent = parents[i];
				if (t == 0) {
					parent.replaceContentBy(parent.<StampedConfig>get("c"));
				} else {
					parent.newAccumulatorCopy();
				}
			}
		});
		assertEquals(rounds - 1, parents[rounds - 1].<Integer>get("k"));
	}

	@Test
	@Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = ThreadMode.SEPARATE_THREAD)
	public void usingASubConfigConsumedMeanwhileFailsWithAnIllegalStateException() throws Exception {
		// the parent finds the sub-config, then another thread consumes it before it is used
		final int rounds = 20000;
		final StampedConfig[] parents = new StampedConfig[rounds];
		for (int i = 0; i < rounds; i++) {
			parents[i] = newConfig();
			parents[i].set("c.k", i);
			parents[i].set("c.d.k", i);
			parents[i].setComment("c.k", "comment");
		}
		final CyclicBarrier barrier = new CyclicBarrier(2);

		runConcurrently(2, t -> {
			for (int i = 0; i < rounds; i++) {
				barrier.await();
				final StampedConfig parent = parents[i];
				if (t == 0) {
					newConfig().replaceContentBy(parent.<StampedConfig>get("c"));
				} else {
					try {
						parent.set("c.z", i);
						parent.set("c.d.z", i);
						parent.set("c.n.z", i);
						parent.setComment("c.n.k", "comment");
						parent.<StampedConfig>get("c").size();
						parent.get("c.k");
						parent.contains("c.k");
						parent.setComment("c.z", "comment");
						parent.getComment("c.k");
						parent.remove("c.k");
						parent.removeComment("c.k");
					} catch (IllegalStateException e) {
						// the sub-config was consumed first
					}
				}
			}
		});
	}

	@Test
	@Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = ThreadMode.SEPARATE_THREAD)
	public void bulkReadsInALoopLetTheWritersIn() throws Exception {
		// tryReadLock() lets a reader pass a queued writer: with readers in a loop, the writer
		// waited about a millisecond for each write
		final int writes = 50000;
		final StampedConfig config = newConfig();
		config.set("written", -1);
		final AtomicInteger writersLeft = new AtomicInteger(1);

		runConcurrently(THREADS, t -> {
			if (t == 0) {
				for (int i = 0; i < writes; i++) {
					config.set("written", i);
				}
				writersLeft.decrementAndGet();
			} else {
				while (writersLeft.get() > 0 && !Thread.interrupted()) {
					config.bulkRead(UnmodifiableConfig::size);
				}
			}
		});
		assertEquals(writes - 1, config.<Integer>get("written"));
	}

	@Test
	@Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = ThreadMode.SEPARATE_THREAD)
	public void putAllCommentsIntoTargetsSharingSwappedSubConfigsDoesNotDeadlock() throws Exception {
		// one target holds a then b, the other b then a: locking the sub-configs of one target
		// together, each copy would hold one and wait for the other
		final int copies = 20000;
		final StampedConfig source = newConfig();
		source.set("a.k", 1);
		source.setComment("a.k", "comment a.k");
		source.set("b.k", 2);
		source.setComment("b.k", "comment b.k");
		final StampedConfig first = newConfig();
		first.set("a.k", 1);
		first.set("b.k", 2);
		final StampedConfig second = newConfig();
		second.set("a", first.get("b"));
		second.set("b", first.get("a"));

		runConcurrently(2, t -> {
			StampedConfig target = t == 0 ? first : second;
			for (int i = 0; i < copies; i++) {
				target.putAllComments(source);
			}
		});

		// the sub-configs are shared: each holds the comment of the last copy into it
		assertNotNull(first.getComment("a.k"));
		assertNotNull(first.getComment("b.k"));
	}

	@Test
	@Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = ThreadMode.SEPARATE_THREAD)
	public void putAllCommentsDoesNotDeadlockWithWritersOfTheSource() throws Exception {
		final int copies = 8000;
		final int copiers = 2;
		// A few readers only: StampedLock lets new readers in while a writer is queued, so
		// many readers in tight loops would starve the writer and hit the timeout anyway.
		final int readers = 2;
		final StampedConfig source = newConfig();
		final StampedConfig target = newConfig();
		for (int k = 0; k < 10; k++) {
			source.set("k" + k, k);
			source.setComment("k" + k, "comment k" + k);
			source.set("sub.k" + k, k);
			source.setComment("sub.k" + k, "comment sub.k" + k);
			target.set("sub.k" + k, k);
		}
		final AtomicInteger copiersLeft = new AtomicInteger(copiers);

		// Copiers hold the read lock of the source while writers queue for its write lock
		// and readers compete for its read lock.
		runConcurrently(copiers + 1 + readers, t -> {
			if (t < copiers) {
				for (int i = 0; i < copies; i++) {
					target.putAllComments(source);
				}
				copiersLeft.decrementAndGet();
			} else if (t == copiers) {
				for (int i = 0; copiersLeft.get() > 0 && !Thread.interrupted(); i++) {
					source.set("written", i);
				}
			} else {
				while (copiersLeft.get() > 0 && !Thread.interrupted()) {
					source.bulkRead(UnmodifiableConfig::size);
				}
			}
		});

		for (int k = 0; k < 10; k++) {
			assertEquals("comment k" + k, target.getComment("k" + k));
			assertEquals("comment sub.k" + k, target.getComment("sub.k" + k));
		}
	}

	@Test
	@Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = ThreadMode.SEPARATE_THREAD)
	public void removingNestedEntriesThroughAViewDoesNotBreakTheReadersOfTheSubConfig() throws Exception {
		final int keys = 32;
		final int reads = 400;
		final int removals = 2000;
		final StampedConfig config = newConfig();
		for (int k = 0; k < keys; k++) {
			config.set("a.b.k" + k, k);
			config.setComment("a.b.k" + k, "comment " + k);
		}
		final StampedConfig sub = config.get("a.b");
		final StampedConfig commentsSink = newConfig();

		runConcurrently(THREADS, t -> {
			if (t == 0) {
				// The view of the root config removes entries and comments of the sub-config
				// "a.b": it must lock the sub-config, not write into its maps directly.
				for (int i = 0; i < removals; i++) {
					final String key = "a.b.k" + (i % keys);
					final int value = i;
					config.bulkCommentedUpdate(view -> {
						view.remove(key);
						view.set(key, value);
						view.removeComment(key);
						view.setComment(key, "comment " + value);
						return null;
					});
				}
			} else {
				// readers of the sub-config, which was never locked by the writes above
				for (int i = 0; i < reads; i++) {
					sub.bulkCommentedRead(view -> {
						int seen = view.size();
						for (UnmodifiableCommentedConfig.Entry entry : view.entrySet()) {
							entry.getKey();
							entry.getRawValue();
							// the writer also removes and restores the comments of the sub-config
							entry.getComment();
							seen++;
						}
						return seen;
					});
					sub.toString();
					sub.entrySet().forEach(UnmodifiableConfig.Entry::getKey);
					sub.getComment("k" + (i % keys));
					// getComment only reads one key: copying the comments of "a.b" iterates its
					// comment map under its read lock, which a write that skipped the lock corrupts
					commentsSink.putAllComments(sub);
				}
			}
		});

		assertEquals(keys, sub.size());
	}

	@Test
	public void replaceContentBySelfFailsInsteadOfHanging() {
		final StampedConfig config = newConfig();
		config.set("key", "value");
		assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
			assertThrows(IllegalArgumentException.class, () -> config.replaceContentBy(config));
		});
		assertEquals("value", config.get("key"));
		config.set("key", "still usable");
		assertEquals("still usable", config.get("key"));
	}

	/** A task run by one thread, given the thread's number. */
	@FunctionalInterface
	private interface ThreadTask {
		void run(int thread) throws Exception;
	}

	/**
	 * Runs the task on {@code threads} daemon threads and waits for all of them.
	 * Fails with a thread dump when they do not finish in time, which is how a
	 * deadlock shows up.
	 */
	private static void runConcurrently(int threads, ThreadTask task) throws Exception {
		final ExecutorService executor = Executors.newFixedThreadPool(threads, r -> {
			final Thread thread = new Thread(r, "stamped-config-test");
			thread.setDaemon(true); // a deadlocked thread must not keep the JVM alive
			return thread;
		});
		try {
			final List<Future<Void>> futures = new ArrayList<>();
			for (int t = 0; t < threads; t++) {
				final int thread = t;
				final Callable<Void> callable = () -> {
					task.run(thread);
					return null;
				};
				futures.add(executor.submit(callable));
			}
			final long deadline = System.nanoTime()
					+ TimeUnit.SECONDS.toNanos(DEADLOCK_TIMEOUT_SECONDS);
			for (Future<Void> future : futures) {
				try {
					future.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
				} catch (TimeoutException e) {
					fail("threads did not finish in " + DEADLOCK_TIMEOUT_SECONDS
							+ "s, probably a deadlock:\n" + dumpTestThreads());
				} catch (ExecutionException e) {
					throw new AssertionError("a thread failed", e.getCause());
				}
			}
		} finally {
			executor.shutdownNow();
		}
	}

	private static String dumpTestThreads() {
		final StringBuilder dump = new StringBuilder();
		for (ThreadInfo info : ManagementFactory.getThreadMXBean().dumpAllThreads(false, false)) {
			if (info.getThreadName().startsWith("stamped-config-test")) {
				dump.append(info);
			}
		}
		return dump.toString();
	}
}
