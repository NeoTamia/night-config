package re.neotamia.nightconfig.core.concurrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.fail;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.Timeout.ThreadMode;

import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.InMemoryCommentedFormat;

/**
 * Stresses the paths of {@link StampedConfig} where several threads lock the same
 * configuration: a regression must fail on the timeout, never hang the build.
 */
public class StampedConfigConcurrencyTest {
	private static final int THREADS = Math.max(4, Runtime.getRuntime().availableProcessors());
	private static final long DEADLOCK_TIMEOUT_SECONDS = 20;

	@SuppressWarnings("deprecation")
	private static StampedConfig newConfig() {
		return new StampedConfig(InMemoryCommentedFormat.defaultInstance(),
				Config.getDefaultMapCreator(false));
	}

	@Test
	@Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = ThreadMode.SEPARATE_THREAD)
	public void concurrentWritesCreateEachIntermediateLevelOnce() throws Exception {
		final int iterations = 300;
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
