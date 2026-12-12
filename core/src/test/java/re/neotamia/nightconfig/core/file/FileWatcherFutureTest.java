package re.neotamia.nightconfig.core.file;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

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
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;

@Isolated
public class FileWatcherFutureTest {

	@TempDir
	static Path tmp;

	static final Consumer<Throwable> onWatcherException = e -> {
		throw new RuntimeException(e); // fail the test
	};

	@Test
	public void stopFuture() throws Exception {
		// FileWatcher with no started threads
		FileWatcher watcher = new FileWatcher(Duration.ZERO, Duration.ZERO, onWatcherException);
		watcher.stopFuture().get(10, TimeUnit.SECONDS);

		// "Active" FileWatcher
		watcher = new FileWatcher(Duration.ZERO, Duration.ZERO, onWatcherException);
		Path file = tmp.resolve("fileNotifications.txt"); // does not exist yet
		watcher.addWatchFuture(file, () -> {}).get(10, TimeUnit.SECONDS);
		watcher.stopFuture().get(10, TimeUnit.SECONDS);
	}

	@Test
	public void singleFile() throws Exception {
		// no debouncing, no waiting on underlying filesystem watcher (handles new messages immediately)
		FileWatcher watcher = new FileWatcher(Duration.ZERO, Duration.ZERO, onWatcherException);

		// ---- watch new file
		Path file = tmp.resolve("fileNotifications.txt"); // does not exist yet
		AtomicReference<CountDownLatch> ref = new AtomicReference<>(new CountDownLatch(1));
		watcher.addWatchFuture(file, () -> ref.get().countDown()).get(10, TimeUnit.SECONDS);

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
		watcher.addWatchFuture(file, () -> ref.get().countDown()).get(10, TimeUnit.SECONDS);

		Files.write(file, Arrays.asList("test2"));
		assertTrue(ref.get().await(10, TimeUnit.SECONDS));

		// ---- change the watcher
		CountDownLatch newLatch = new CountDownLatch(1);
		watcher.setWatchFuture(file, newLatch::countDown).get(10, TimeUnit.SECONDS);
		Files.write(file, Arrays.asList(":)"));
		assertTrue(newLatch.await(10, TimeUnit.SECONDS), "the new handler was not called");

		// ---- stop watching
		ref.set(null);
		watcher.removeWatchFuture(file).get(10, TimeUnit.SECONDS);
		Files.write(file, Arrays.asList("..."));
		Thread.sleep(50);

		// ---- shutdown the watcher
		watcher.stopFuture().get(10, TimeUnit.SECONDS);
	}

	/** Watches multiple files in multiple directories. */
	@Test
	public void multipleFiles() throws Exception {
		int nDirs = 10;
		int nFiles = 10;
		FileWatcher watcher = new FileWatcher(Duration.ZERO, Duration.ZERO, onWatcherException);
		CountDownLatch latch = new CountDownLatch(nDirs * nFiles);
		// watch many files
		List<CompletableFuture<Void>> futures = new ArrayList<>(nDirs);
		for (int i = 0; i < nDirs; i++) {
			Path dir = tmp.resolve("sub-" + i);
			Files.createDirectory(dir);
			for (int j = 0; j < nFiles; j++) {
				Path file = dir.resolve("multipleFilesNotifications-" + j);
				CompletableFuture<Void> future = watcher.addWatchFuture(file, latch::countDown);
				futures.add(future);
			}
		}
		// wait for the watchers to activate (should be quick)
		CompletableFuture.allOf(futures.toArray(new CompletableFuture[nDirs])).get(10, TimeUnit.SECONDS);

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
		watcher.stopFuture().get(10, TimeUnit.SECONDS);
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
		watcher.addWatchFuture(file1, notifCount1::incrementAndGet).get(10, TimeUnit.SECONDS);
		watcher.addWatchFuture(file2, notifCount2::incrementAndGet).get(10, TimeUnit.SECONDS);

		// generate events on the files
		writeAndSync(file1, Arrays.asList("1"));
		writeAndSync(file2, Arrays.asList("2"));
		// wait for the event handlers to be called, then for the events that follow a write
		for (int tries = 0; tries < 1000 && (notifCount1.get() == 0 || notifCount2.get() == 0); tries++) {
			Thread.sleep(10);
		}
		Thread.sleep(50);
		int midCount1 = notifCount1.get();
		assertTrue(midCount1 > 0, "the write to file1 was not notified");
		int midCount2 = notifCount2.get();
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

		watcher.stopFuture().get(10, TimeUnit.SECONDS);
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
				try {
					watcher.addWatchFuture(tmpFile, latch::countDown).get(10, TimeUnit.SECONDS);
				} catch (Exception ex) {
					fail(ex);
				}
			});
			threads.add(adder);
			adder.start();
		}
		for (Thread adder : threads) {
			adder.join(10);
		}
		// write to the file (generates an event)
		writeAndSync(tmpFile, Arrays.asList("test"));

		// check that all the handlers have been called
		latch.await(200, TimeUnit.MILLISECONDS);

		// stop watching
		watcher.stopFuture().get(10, TimeUnit.SECONDS);
	}

	@Test
	public void rejectWhenStopped() throws Exception {
		FileWatcher watcher = new FileWatcher();
		watcher.stopFuture().get(10, TimeUnit.SECONDS);
		assertThrows(IllegalStateException.class, () -> {
			watcher.addWatchFuture(tmp.resolve("whatever"), () -> {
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

		watcher.stopFuture().get(10, TimeUnit.SECONDS);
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
			try {
				watcher.addWatchFuture(dir, () -> fail("should not happen")).join();
			} catch (CompletionException ex) {
				throw ex.getCause();
			}
		});
	}
}
