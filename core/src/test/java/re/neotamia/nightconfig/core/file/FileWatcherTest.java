package re.neotamia.nightconfig.core.file;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.parallel.ExecutionMode.SAME_THREAD;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.Isolated;

// other threads can slow down the threads in this test, which will make the "awaits" time out
@Isolated
@Execution(SAME_THREAD)
public class FileWatcherTest {

	@TempDir
	static Path tmp;

	static final Consumer<Throwable> onWatcherException = e -> {
		throw new RuntimeException(e); // fail the test
	};

	@Test
	public void singleFile() throws Exception {
		// no debouncing, no waiting on underlying filesystem watcher (handles new
		// messages immediately)
		FileWatcher watcher = new FileWatcher(Duration.ZERO, Duration.ZERO, onWatcherException);

		// ---- watch new file
		Path file = tmp.resolve("fileNotifications.txt"); // does not exist yet
		AtomicReference<CountDownLatch> ref = new AtomicReference<>(new CountDownLatch(1));
		watcher.addWatch(file, () -> ref.get().countDown());
		// wait for the background thread to handle the command sent by addWatch
		awaitCommands(watcher);

		Files.createFile(file); // creates the file (1st notif)
		assertTrue(ref.get().await(10, TimeUnit.SECONDS), "creation not detected");

		// reset count and write
		ref.set(new CountDownLatch(1));
		Files.write(file, Arrays.asList("something something")); // writes (2nd notif)
		assertTrue(ref.get().await(10, TimeUnit.SECONDS), "write not detected");

		// reset count and write again
		ref.set(new CountDownLatch(1));
		Files.write(file, Arrays.asList("something else")); // writes (3rd notif)
		assertTrue(ref.get().await(10, TimeUnit.SECONDS), "write not detected");

		ref.set(null); // if the handler is called again, which it should not, fail the test

		// ---- watch existing file
		file = tmp.resolve("fileNotifications-2.txt");
		ref.set(new CountDownLatch(1));
		Files.createFile(file);
		watcher.addWatch(file, () -> ref.get().countDown());
		awaitCommands(watcher);

		Files.write(file, Arrays.asList("test2"));
		assertTrue(ref.get().await(10, TimeUnit.SECONDS));

		// ---- change the watcher
		CountDownLatch newLatch = new CountDownLatch(1);
		watcher.setWatch(file, newLatch::countDown);
		awaitCommands(watcher);
		Files.write(file, Arrays.asList(":)"));
		assertTrue(newLatch.await(10, TimeUnit.SECONDS), "the new handler was not called");

		// ---- stop watching
		ref.set(null);
		watcher.removeWatch(file);
		awaitCommands(watcher);
		Files.write(file, Arrays.asList("..."));
		Thread.sleep(50);

		// ---- shutdown the watcher
		watcher.stop();
	}

	/** Watches multiple files in multiple directories. */
	@Test
	public void multipleFiles() throws Exception {
		int nDirs = 10;
		int nFiles = 10;
		FileWatcher watcher = new FileWatcher(Duration.ZERO, Duration.ZERO, onWatcherException);
		CountDownLatch latch = new CountDownLatch(nDirs * nFiles);
		// watch many files
		for (int i = 0; i < nDirs; i++) {
			Path dir = tmp.resolve("sub-" + i);
			Files.createDirectory(dir);
			for (int j = 0; j < nFiles; j++) {
				Path file = dir.resolve("multipleFilesNotifications-" + j);
				watcher.addWatch(file, latch::countDown);
			}
		}
		awaitCommands(watcher);
		// generate an event on all the files
		for (int i = 0; i < nDirs; i++) {
			for (int j = 0; j < nFiles; j++) {
				Path dir = tmp.resolve("sub-" + i);
				Path file = dir.resolve("multipleFilesNotifications-" + j);
				writeAndSync(file, Arrays.asList("test"));
				assertTrue(Files.exists(file));
			}
		}
		// check that all the handlers have been called
		assertTrue(latch.await(10, TimeUnit.SECONDS));

		// stop watching
		watcher.stop();
	}

	/**
	 * Watches files in some directories, and remove one of the dirs after a while.
	 */
	@Test
	public void dirNoLongerAccessible() throws Exception {
		FileWatcher watcher = new FileWatcher(Duration.ZERO, Duration.ZERO, onWatcherException);

		// create the directories
		Path dir1 = tmp.resolve("dir1");
		Path dir2 = tmp.resolve("dir2");
		Files.createDirectory(dir1);
		Files.createDirectory(dir2);

		// watch the files
		Path file1 = dir1.resolve("file1");
		Path file2 = dir2.resolve("file2");
		AtomicInteger notifCount1 = new AtomicInteger(0);
		AtomicInteger notifCount2 = new AtomicInteger(0);
		watcher.addWatch(file1, notifCount1::incrementAndGet);
		watcher.addWatch(file2, notifCount2::incrementAndGet);

		awaitCommands(watcher);

		// generate events on the files
		writeAndSync(file1, Arrays.asList("1"));
		writeAndSync(file2, Arrays.asList("2"));
		// wait for the event handlers to be called, then for the events that follow a write
		for (int tries = 0; tries < 1000 && (notifCount1.get() == 0 || notifCount2.get() == 0); tries++) {
			Thread.sleep(10);
		}
		Thread.sleep(50);
		int midCount1 = notifCount1.get();
		int midCount2 = notifCount2.get();
		assertTrue(midCount1 > 0, "the write to file1 was not notified");
		assertTrue(midCount2 > 0, "the write to file2 was not notified");

		// remove one directory
		Files.delete(file1);
		Files.delete(dir1);

		// generate events on the remaining files
		writeAndSync(file2, Arrays.asList("22"));
		for (int tries = 0; tries < 1000 && notifCount2.get() == midCount2; tries++) {
			Thread.sleep(10);
		}
		int finalCount1 = notifCount1.get();
		int finalCount2 = notifCount2.get();
		assertEquals(midCount1, finalCount1);
		assertNotEquals(midCount2, finalCount2);
		assertTrue(finalCount2 > midCount2);

		// a watcher with no poll timeout spins until it is stopped
		watcher.stop();
	}

	@Test
	public void multipleThreads() throws Exception {
		int n = 100;
		Path tmpFile = tmp.resolve("multipleThreads.txt");
		FileWatcher watcher = new FileWatcher(Duration.ofMillis(100), Duration.ZERO, onWatcherException);
		CountDownLatch latch = new CountDownLatch(n);
		List<Thread> threads = new ArrayList<>(n);
		// watch the file, from different threads
		for (int i = 0; i < n; i++) {
			Thread adder = new Thread(() -> {
				watcher.addWatch(tmpFile, latch::countDown);
			});
			threads.add(adder);
			adder.start();
		}
		for (Thread adder : threads) {
			adder.join(TimeUnit.SECONDS.toMillis(10));
			assertFalse(adder.isAlive(), "addWatch did not return");
		}
		awaitCommands(watcher);
		// write to the file (generates an event)
		writeAndSync(tmpFile, Arrays.asList("test"));

		// check that all the handlers have been called
		assertTrue(latch.await(10, TimeUnit.SECONDS));

		// stop watching
		watcher.stop();
	}

	@Test
	public void rejectWhenStopped() throws Exception {
		FileWatcher watcher = new FileWatcher();
		watcher.stop();
		assertThrows(IllegalStateException.class, () -> {
			watcher.addWatch(tmp.resolve("whatever"), () -> {
				throw new RuntimeException("I should not be called!");
			});
		});
	}

	@Test
	public void debouncing() throws Exception {
		int n = 100;
		Path file = tmp.resolve("debouncing");
		// long enough that a slow write in a busy build is not seen as the end of a burst
		Duration debounceTime = Duration.ofMillis(300);
		FileWatcher watcher = new FileWatcher(debounceTime, onWatcherException);

		// watch the file, noting when the handler runs
		AtomicInteger callCounter = new AtomicInteger(0);
		AtomicLong lastCall = new AtomicLong();
		Runnable handler = () -> {
			lastCall.set(System.nanoTime());
			callCounter.getAndIncrement();
		};
		// wait until the watcher thread has registered the watch, or a busy build loses the events
		watcher.addWatchFuture(file, handler).get(10, TimeUnit.SECONDS);

		// generate plenty of events, they should be debounced to only one
		Files.createFile(file);
		long beforeLastWrite = 0;
		for (int i = 0; i < n; i++) {
			beforeLastWrite = System.nanoTime();
			writeAndSync(file, Arrays.asList("a" + i));
		}
		awaitCallsThenNoMore(callCounter, 1, debounceTime);
		assertCalledAfterTheDebounceTime(lastCall.get(), beforeLastWrite, debounceTime);

		// modify the file again
		for (int j = 0; j < n; j++) {
			beforeLastWrite = System.nanoTime();
			writeAndSync(file, Arrays.asList("b" + j, "second line"));
		}
		awaitCallsThenNoMore(callCounter, 2, debounceTime);
		assertCalledAfterTheDebounceTime(lastCall.get(), beforeLastWrite, debounceTime);
		watcher.stop();
	}

	/**
	 * Waits for the counter to reach {@code expected}, however late the debounced call runs,
	 * then checks that no other call follows within twice the debounce time.
	 */
	private static void awaitCallsThenNoMore(AtomicInteger counter, int expected, Duration debounceTime)
			throws InterruptedException {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (counter.get() < expected && System.nanoTime() < deadline) {
			Thread.sleep(10);
		}
		assertEquals(expected, counter.get(), "debounced call missing or repeated");
		Thread.sleep(debounceTime.multipliedBy(2).toMillis());
		assertEquals(expected, counter.get(), "the burst was not debounced to one call");
	}

	/** A debounced call waits for the debounce time after the last event, never less. */
	private static void assertCalledAfterTheDebounceTime(long call, long beforeLastWrite,
			Duration debounceTime) {
		assertTrue(call - beforeLastWrite >= debounceTime.toNanos(),
				"called " + TimeUnit.NANOSECONDS.toMillis(call - beforeLastWrite)
						+ " ms after the last write, before the debounce time");
	}

	@Test
	public void debouncingInternals() throws Exception {
		ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
		// long enough that a busy build does not run a call in the middle of a burst
		Duration debounceDuration = Duration.ofMillis(300);

		AtomicInteger callCounter = new AtomicInteger(0);
		AtomicLong lastCall = new AtomicLong();
		DebouncedRunnable r = new DebouncedRunnable(() -> {
			lastCall.set(System.nanoTime());
			callCounter.getAndIncrement();
		}, debounceDuration);

		// call the DebouncedRunnable once and check that it's debounced
		long beforeLastRun = System.nanoTime();
		r.run(executor);
		assertEquals(0, callCounter.get());
		awaitCallsThenNoMore(callCounter, 1, debounceDuration);
		assertCalledAfterTheDebounceTime(lastCall.get(), beforeLastRun, debounceDuration);

		// call it many times and check
		int n = 100;
		for (int i = 0; i < n; i++) {
			beforeLastRun = System.nanoTime();
			r.run(executor);
		}
		assertEquals(1, callCounter.get());
		awaitCallsThenNoMore(callCounter, 2, debounceDuration);
		assertCalledAfterTheDebounceTime(lastCall.get(), beforeLastRun, debounceDuration);
		executor.shutdownNow();
	}

	/**
	 * Waits until the watcher thread has handled the commands sent before, which addWatch,
	 * setWatch and removeWatch do not wait for: the commands of a file system are handled in the
	 * order they are sent, so a watch added with a future after them is ready only once they are.
	 */
	private static void awaitCommands(FileWatcher watcher) throws Exception {
		watcher.addWatchFuture(tmp.resolve("commands-handled"), () -> {}).get(10, TimeUnit.SECONDS);
	}

	private void writeAndSync(Path file, List<String> lines) throws IOException {
		try (FileChannel chan = FileChannel.open(file, StandardOpenOption.WRITE, StandardOpenOption.CREATE)) {
			for (String line : lines) {
				chan.write(ByteBuffer.wrap(line.getBytes(StandardCharsets.UTF_8)));
			}
			chan.force(true);
		}
	}

	@Test
	public void badDirWatch() throws Exception {
		Path dir = Files.createDirectory(tmp.resolve("I am a directory"));
		FileWatcher watcher = new FileWatcher();
		assertThrows(IllegalArgumentException.class, () -> {
			watcher.addWatch(dir, () -> fail("should not happen"));
		});
	}
}
