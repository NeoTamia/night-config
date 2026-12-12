package re.neotamia.nightconfig.core.concurrent;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.Timeout.ThreadMode;

import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.InMemoryCommentedFormat;
import re.neotamia.nightconfig.core.UnmodifiableConfig;

public class StampedConfigTest {
    @SuppressWarnings("deprecation")
	private static StampedConfig newConfig() {
        return new StampedConfig(InMemoryCommentedFormat.defaultInstance(),
                Config.getDefaultMapCreator(false));
    }

    @SuppressWarnings("deprecation")
	static StampedConfig.Accumulator newAccumulator() {
        return new StampedConfig.Accumulator(InMemoryCommentedFormat.defaultInstance(),
                Config.getDefaultMapCreator(false));
    }

    @Test
    public void replaceContentByAStampedConfigReplacesTheHeader() {
        StampedConfig config = newConfig();
        config.setHeaderComment("old header");

        StampedConfig withHeader = newConfig();
        withHeader.set("key", 1);
        withHeader.setHeaderComment("new header");
        config.replaceContentBy(withHeader);
        assertEquals("new header", config.getHeaderComment());

        StampedConfig withoutHeader = newConfig();
        withoutHeader.set("key", 2);
        config.replaceContentBy(withoutHeader);
        assertNull(config.getHeaderComment());
        assertEquals(2, config.<Integer>get("key"));
    }

    @Test
    public void replaceContentByAnAccumulatorReplacesTheHeader() {
        StampedConfig config = newConfig();
        config.setHeaderComment("old header");

        StampedConfig.Accumulator withHeader = config.newAccumulator();
        withHeader.set("key", 1);
        withHeader.setHeaderComment("new header");
        config.replaceContentBy(withHeader);
        assertEquals("new header", config.getHeaderComment());

        StampedConfig.Accumulator withoutHeader = config.newAccumulator();
        withoutHeader.set("key", 2);
        config.replaceContentBy(withoutHeader);
        assertNull(config.getHeaderComment());
        assertEquals(2, config.<Integer>get("key"));
    }

    @Test
    public void consumedConfigFailsWithIllegalStateException() {
        StampedConfig config = newConfig();
        config.set("key", "value");
        config.set("sub.key", "nested");
        config.setComment("sub.key", "comment");

        StampedConfig newContent = newConfig();
        newContent.set("other", 1);
        newContent.setComment("other", "comment");
        config.replaceContentBy(newContent);
        assertEquals(1, config.<Integer>get("other"));

        List<Runnable> operations = List.of(
                () -> newContent.get("other"),
                () -> newContent.set("key", 1),
                () -> newContent.add("key", 1),
                () -> newContent.remove("key"),
                () -> newContent.contains("key"),
                newContent::size,
                newContent::clear,
                newContent::toString,
                () -> newContent.entrySet().iterator(),
                () -> newContent.bulkRead((UnmodifiableConfig view) -> view.size()),
                () -> newContent.bulkUpdate((Config view) -> view.size()),
                () -> newContent.getComment("other"),
                () -> newContent.setComment("other", "new comment"),
                () -> newContent.removeComment("other"),
                () -> newContent.containsComment("other"));
        for (Runnable operation : operations) {
            IllegalStateException exception = assertThrows(IllegalStateException.class,
                    operation::run);
            assertEquals("this config has been consumed by replaceContentBy",
                    exception.getMessage());
        }

        // The consumed config is also rejected where it is the argument rather than the receiver:
        // copying its null maps would otherwise lose the content of the target config.
        StampedConfig target = newConfig();
        target.set("kept", "value");
        target.set("sub.kept", "nested");
        List<Runnable> argumentOperations = List.of(
                () -> target.replaceContentBy(newContent),
                newContent::newAccumulatorCopy,
                () -> target.putAll(newContent),
                () -> target.putAllComments(newContent),
                () -> target.removeAll(newContent));
        for (Runnable operation : argumentOperations) {
            IllegalStateException exception = assertThrows(IllegalStateException.class,
                    operation::run);
            assertEquals("this config has been consumed by replaceContentBy",
                    exception.getMessage());
        }
        assertEquals(2, target.size());
        assertEquals("value", target.get("kept"));
        assertEquals("nested", target.get("sub.kept"));
        target.set("kept", "still usable");
        assertEquals("still usable", target.get("kept"));
    }

    @Test
    public void putAllCommentsCopiesNothingWhenANestedSourceIsConsumed() {
        StampedConfig source = newConfig();
        source.set("top", 1);
        source.setComment("top", "source top");
        source.set("sub.deep.key", 2);
        source.setComment("sub.deep.key", "source deep");
        // consume a nested config that is still attached to its parent
        StampedConfig consumedDeep = source.get("sub.deep");
        newConfig().replaceContentBy(consumedDeep);

        StampedConfig target = newConfig();
        target.set("top", 1);
        target.setComment("top", "target top");
        target.set("sub.deep.key", 2);
        target.setComment("sub", "target sub");

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> target.putAllComments(source));
        assertEquals("this config has been consumed by replaceContentBy", exception.getMessage());
        assertEquals("target top", target.getComment("top"));
        assertEquals("target sub", target.getComment("sub"));
        assertNull(target.getComment("sub.deep.key"));
    }

    @Test
    public void putAllCommentsCopiesNothingWhenANestedTargetIsConsumed() {
        StampedConfig source = newConfig();
        source.set("top", 1);
        source.setComment("top", "source top");
        source.set("sub.deep.x.y", 2);
        StampedConfig target = newConfig();
        target.set("top", 1);
        target.setComment("top", "target top");
        target.set("sub.deep.x.y", 2);
        newConfig().replaceContentBy(target.<StampedConfig>get("sub.deep"));
        IllegalStateException exception = assertTimeoutPreemptively(Duration.ofSeconds(10),
                () -> assertThrows(IllegalStateException.class, () -> target.putAllComments(source)));
        assertEquals("this config has been consumed by replaceContentBy", exception.getMessage());
        assertEquals("target top", target.getComment("top"));
    }

    @Test
    public void putAllCommentsCopiesNothingFromAPlainSourceOrInAViewWhenANestedSourceIsConsumed() {
        StampedConfig consumed = newConfig();
        consumed.set("k", 1);
        newConfig().replaceContentBy(consumed);
        CommentedConfig plain = CommentedConfig.inMemory();
        plain.set("top", 1);
        plain.setComment("top", "source top");
        plain.set("sub", consumed);

        StampedConfig target = newConfig();
        target.set("top", 1);
        target.setComment("top", "target top");
        target.set("sub.k", 1);
        assertThrows(IllegalStateException.class, () -> target.putAllComments(plain));
        assertEquals("target top", target.getComment("top"));

        StampedConfig stampedSource = newConfig();
        stampedSource.set("top", 1);
        stampedSource.setComment("top", "source top");
        stampedSource.set("sub.deep.k", 2);
        newConfig().replaceContentBy(stampedSource.<StampedConfig>get("sub.deep"));
        target.set("sub.deep.k", 2);
        assertThrows(IllegalStateException.class,
                () -> target.bulkCommentedUpdate(view -> {
                    view.putAllComments(stampedSource);
                }));
        assertEquals("target top", target.getComment("top"));
    }

    @Test
    public void putAllCommentsCopiesTheCommentsOfKeysWithoutAValue() {
        CommentedConfig plain = CommentedConfig.inMemory();
        plain.set("sub.k", 1);
        plain.setComment("novalue", "no value");
        plain.setComment("sub.ghost", "ghost");
        StampedConfig target = newConfig();
        target.set("sub.k", 1);
        target.putAllComments(plain);
        assertEquals("no value", target.getComment("novalue"));
        assertEquals("ghost", target.getComment("sub.ghost"));

        assertThrows(IllegalArgumentException.class,
                () -> target.bulkCommentedUpdate(view -> {
                    view.putAllComments(view);
                }));
    }

    @Test
    public void putAllCommentsBetweenAConfigAndItsSubConfigsDoesNotWait() {
        // the target is a sub-config of the source
        StampedConfig root = newConfig();
        root.set("a.a.k", 1);
        root.setComment("a.a", "a.a of the root");
        root.setComment("a.a.k", "k");
        StampedConfig child = root.get("a");
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> child.putAllComments(root));
        assertEquals("k", child.getComment("a.k"));

        // the source is a sub-config of the target
        StampedConfig parent = newConfig();
        parent.set("a.a.k", 1);
        parent.setComment("a.a.k", "inner");
        StampedConfig sub = parent.get("a");
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> parent.putAllComments(sub));
        assertEquals("inner", parent.getComment("a.a.k"));

        // the target contains itself
        StampedConfig selfContaining = newConfig();
        selfContaining.set("s", selfContaining);
        StampedConfig other = newConfig();
        other.set("s.k", 1);
        other.setComment("s", "s comment");
        other.setComment("s.k", "k comment");
        assertTimeoutPreemptively(Duration.ofSeconds(10),
                () -> selfContaining.putAllComments(other));
        assertEquals("s comment", selfContaining.getComment("s"));
        assertEquals("k comment", selfContaining.getComment("k"));

        // the source contains itself
        StampedConfig cyclic = newConfig();
        cyclic.set("c", cyclic);
        cyclic.setComment("c", "cycle");
        StampedConfig copy = newConfig();
        copy.set("c.c", 1);
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> copy.putAllComments(cyclic));
        assertEquals("cycle", copy.getComment("c"));
    }

    @Test
    public void putAllCopiesAnImmutableListWithoutChangingIt() {
        CommentedConfig source = CommentedConfig.inMemory();
        source.set("list", List.of(1, 2));
        CommentedConfig table = CommentedConfig.inMemory();
        table.set("k", 1);
        List<Object> tables = new ArrayList<>(List.of(table));
        source.set("tables", tables);

        StampedConfig target = newConfig();
        target.putAll(source);
        assertEquals(List.of(1, 2), target.get("list"));
        List<Object> copied = target.get("tables");
        assertTrue(copied.getFirst() instanceof StampedConfig);
        assertEquals(1, ((Config) copied.getFirst()).<Integer>get("k"));
    }

    @Test
    public void putAllConvertsTheSubConfigsOfAnUnmodifiableSourceWithoutChangingIt() {
        Config plain = Config.inMemory();
        plain.set("sub.deep.k", 1);
        Config sub = plain.get("sub");
        Config deep = plain.get("sub.deep");
        StampedConfig target = newConfig();
        target.putAll(plain.unmodifiable());
        assertInstanceOf(StampedConfig.class, target.get("sub"));
        assertInstanceOf(StampedConfig.class, target.get("sub.deep"));
        assertEquals(1, target.<Integer>get("sub.deep.k"));
        assertSame(sub, plain.get("sub"));
        assertSame(deep, plain.get("sub.deep"));
    }

    @Test
    public void putAllIntoItselfThrows() {
        StampedConfig config = newConfig();
        config.set("k", 1);
        assertThrows(IllegalArgumentException.class, () -> config.putAll(config));
        assertThrows(IllegalArgumentException.class,
                () -> config.bulkUpdate((Config view) -> view.putAll(config)));
        assertEquals(1, config.<Integer>get("k"));
    }

    @Test
    public void aViewPutsAndRemovesAllTheEntriesOfAnotherConfig() {
        StampedConfig target = newConfig();
        target.set("a", 1);
        target.set("b", 2);
        Config added = Config.inMemory();
        added.set("c", 3);
        Config removed = Config.inMemory();
        removed.set("a", 0);
        target.bulkUpdate((Config view) -> {
            view.putAll(added);
            view.removeAll(removed);
        });
        assertFalse(target.contains("a"));
        assertEquals(2, target.<Integer>get("b"));
        assertEquals(3, target.<Integer>get("c"));
    }

    @Test
    public void anEntryOfTheEntrySetSetsAndRemovesItsComment() {
        StampedConfig config = newConfig();
        config.set("k", 1);
        CommentedConfig.Entry entry = config.entrySet().iterator().next();
        assertNull(entry.setComment("comment"));
        assertEquals("comment", config.getComment("k"));
        assertEquals("comment", entry.removeComment());
        assertNull(config.getComment("k"));
    }

    @Test
    public void valueMapGetReturnsNullForANonStringKey() {
        StampedConfig config = newConfig();
        config.set("key", "value");
        Map<String, Object> map = config.valueMap();
        assertEquals("value", map.get("key"));
        assertNull(map.get(1), "a Map returns null for a key it does not contain");
        assertNull(map.get(null));
        assertFalse(map.containsKey(1));
    }

    @Test
    public void basicSanity() {
        CommonTests.testBasicSanity(newConfig());
    }

    @Test
    public void errors() {
        CommonTests.testErrors(newConfig());
    }

    @Test
    public void comments() {
        CommonTests.testComments(newConfig());
    }

    @Test
    public void putAll() {
        CommonTests.testPutAll(newConfig(), newConfig());
        CommonTests.testPutAll(newConfig(), newAccumulator());
        CommonTests.testPutAll(newConfig(), SynchronizedConfigTest.newConfig());
    }

    @Test
    public void removeAll() {
        CommonTests.testRemoveAll(newConfig(), newConfig());
        CommonTests.testRemoveAll(newConfig(), newAccumulator());
        CommonTests.testPutAll(newConfig(), SynchronizedConfigTest.newConfig());
    }

    @Test
    @Timeout(value = 1, unit = TimeUnit.SECONDS, threadMode = ThreadMode.SEPARATE_THREAD)
    public void putAllComments() {
        CommonTests.testPutAllComments(newConfig(), newConfig());
        CommonTests.testPutAllComments(newConfig(), newAccumulator());
        CommonTests.testPutAll(newConfig(), SynchronizedConfigTest.newConfig());
    }

    @Test
    public void iterators() {
        CommonTests.testIterators(newConfig());
    }

    @Test
    public void concurrentCounters() throws InterruptedException {
        CommonTests.testConcurrentCounters(newConfig());
    }

    @Test
    public void bulk() {
        CommonTests.testBulkOperations(newConfig());
    }

    @Test
    public void accumulator() {
        CommonTests.testBasicSanity(newAccumulator(), false);
        CommonTests.testErrors(newAccumulator());
        CommonTests.testComments(newAccumulator());
        CommonTests.testIterators(newAccumulator());
    }

    @Test
    public void replaceContentByAccumulator() throws InterruptedException {
        CommonTests.testReplaceContent(4, newConfig(), newAccumulator(),
                StampedConfig::replaceContentBy);
    }

    @Test
    public void replaceContentByConfig() throws InterruptedException {
        CommonTests.testReplaceContent(4, newConfig(), newConfig(),
                StampedConfig::replaceContentBy);
    }

    @Test
    @Timeout(value = 250, unit = TimeUnit.MILLISECONDS, threadMode = ThreadMode.SEPARATE_THREAD)
    public void illegalBulkOperations() {
        var config = newConfig();
        config.set("a.b", "value of a.b");
        config.set("key", "value of key");

        var error = AssertionError.class;
        var exception = IllegalStateException.class;

        // bulkRead
        assertThrows(error, () -> {
            config.bulkRead(view -> {
                config.get("a.b"); // bad! rejected by assertion, accepted if assertions are disabled because multiple concurrent reads are allowed
            });
        }, "bulkRead(view -> config.get(\"a.b\", ...)) should be rejected by assertion");
        assertThrows(exception, () -> {
            config.bulkRead(view -> {
                config.set("c", "..."); // 100% wrong, rejected!
            });
        }, "bulkRead(view -> config.set(\"c\", ...)) should be rejected");

        assertThrows(error, () -> {
            config.bulkRead(view -> {
                config.set("a.b", "..."); // currently accepted too, because we first read "a" and then modify it to add entry "b"
            });
        }, "bulkRead(view -> config.set(\"a.b\", ...)) should be rejected by assertion");

        assertThrows(error, () -> {
            config.bulkRead(view -> {
                config.remove("a.b");
            });
        }, "bulkRead(view -> config.remove(\"a.b\", ...)) should be rejected by assertions");

        assertThrows(exception, () -> {
            config.bulkRead(view -> {
                config.remove("c");
            });
        }, "bulkRead(view -> config.remove(\"c\", ...)) should be rejected");

        assertThrows(exception, () -> {
            config.bulkRead(view -> {
                config.clear();
            });
        }, "bulkRead(view -> config.clear()) should be rejected");

        // bulkCommentedRead
        assertThrows(exception, () -> {
            config.bulkCommentedRead(view -> {
                config.set("c", "..."); // wrong
            });
        }, "bulkCommentedRead(view -> config.set(\"c\", ...)) should be rejected");

        assertThrows(error, () -> {
            config.bulkCommentedRead(view -> {
                config.set("a.b", "..."); // wrong
            });
        }, "bulkCommentedRead(view -> config.set(\"a.b\", ...)) should be rejected by assertions");

        assertThrows(exception, () -> {
            config.bulkCommentedRead(view -> {
                config.setComment("c", "..."); // wrong
            });
        }, "bulkCommentedRead(view -> config.setComment(\"c\", ...)) should be rejected");

        assertThrows(error, () -> {
            config.bulkCommentedRead(view -> {
                config.setComment("a.b", "..."); // wrong
            });
        }, "bulkCommentedRead(view -> config.setComment(\"a.b\", ...)) should be rejected by assertions");

        assertThrows(error, () -> {
            config.bulkCommentedRead(view -> {
                config.remove("a.b"); // wrong
            });
        }, "bulkCommentedRead(view -> config.remove(\"a.b\", ...)) should be rejected by assertions");

        assertThrows(exception, () -> {
            config.bulkCommentedRead(view -> {
                config.clearComments(); // wrong
            });
        }, "bulkCommentedRead(view -> config.clearComments()) should be rejected");

        assertThrows(exception, () -> {
            config.bulkCommentedRead(view -> {
                config.clear(); // wrong
            });
        }, "bulkCommentedRead(view -> config.clear()) should be rejected");

        // bulkUpdate
        assertThrows(exception, () -> {
            config.bulkUpdate(view -> {
                config.get("a.b"); // wrong
            });
        });

        assertThrows(exception, () -> {
            config.bulkUpdate(view -> {
                config.set("x", "value"); // wrong
            });
        });

        assertThrows(exception, () -> {
            config.bulkUpdate(view -> {
                config.getRaw("x"); // wrong
            });
        });

        assertThrows(exception, () -> {
            config.bulkUpdate(view -> {
                config.add("x", "value"); // wrong
            });
        });

        assertThrows(exception, () -> {
            // wrong
            config.bulkUpdate(config::addAll);
        });
        System.out.println("221");

        assertThrows(exception, () -> {
            // wrong
            config.bulkUpdate(config::putAll);
        });
        System.out.println("228");

        assertThrows(exception, () -> {
            config.bulkCommentedUpdate(view -> {
                config.putAllComments(view); // wrong
            });
        });
        System.out.println("235");

        assertThrows(exception, () -> {
            // wrong
            config.bulkUpdate(config::removeAll);
        });
        System.out.println("242");

        assertThrows(exception, () -> {
            config.bulkUpdate(view -> {
                view.addAll(config); // wrong
            });
        });
        System.out.println("249");

        assertThrows(Exception.class, () -> {
            config.bulkUpdate(view -> {
                view.putAll(config); // wrong
            });
        });
        System.out.println("256");

        assertThrows(exception, () -> {
            config.bulkCommentedUpdate(view -> {
                view.putAllComments(config); // wrong
            });
        });
        System.out.println("263");

        assertThrows(Exception.class, () -> {
            config.bulkUpdate(view -> {
                view.removeAll(config); // wrong
            });
        });
        System.out.println("270");

        assertThrows(exception, () -> {
            config.bulkUpdate(view -> {
                config.remove("a.b"); // wrong
            });
        });
        System.out.println("277");

        assertThrows(exception, () -> {
            config.bulkUpdate(view -> {
                config.clear(); // wrong
            });
        });
        System.out.println("284");

        assertThrows(exception, () -> {
            config.bulkUpdate(view -> {
                config.clearComments(); // wrong
            });
        });
        System.out.println("291");

        assertThrows(exception, () -> {
            // wrong
            config.bulkUpdate(config::removeAll);
        });
        System.out.println("298");
    }

    @Test
    @Timeout(value = 500, unit = TimeUnit.MILLISECONDS, threadMode = ThreadMode.SEPARATE_THREAD)
    public void illegalIterationOperations() {
        var config = newConfig();
        config.set("a.b", "value of a.b");
        config.set("key", "value of key");

        var exception = IllegalStateException.class;

        // during a bulk operation, iteration on the config (not the view)
        assertThrows(exception, () -> {
            config.bulkRead(view -> {
                config.entrySet().forEach(System.out::println);
            });
        });
        assertThrows(exception, () -> {
            config.bulkRead(view -> {
                config.entrySet().iterator().forEachRemaining(System.out::println);
            });
        });

        assertThrows(exception, () -> {
            config.bulkRead(view -> {
                config.entrySet().forEach(entry -> {
                    if (entry.equals(config.get("a.b"))) {
                        fail("this should never happen: illegal state should have been thrown earlier");
                    }
                });
            });
        });

        // For now, this works because:
        // 1. the iterator is a snapshot of the config at the moment of its creation
        // 2. config.remove() does not check the config thread state if the lock can be optimistically acquired
        // BUT you should probably NOT do this in your code.
        assertDoesNotThrow(() -> {
            var it = config.entrySet().iterator();
            if (it.hasNext()) {
                var entry = it.next();
                config.remove(entry.getKey()); // discouraged: use it.remove() instead!
            }
        });

        // this is not ok
        assertThrows(exception, () -> {
            config.entrySet().forEach(e -> {
                config.entrySet().iterator().forEachRemaining(o -> fail());
            });
        });
        assertThrows(exception, () -> {
            config.entrySet().forEach(e -> {
                config.bulkRead(view -> {
                    fail();
                });
            });
        });
        assertThrows(exception, () -> {
            config.entrySet().forEach(e -> {
                config.bulkUpdate(view -> {
                    fail();
                });
            });
        });
        assertThrows(exception, () -> {
            config.entrySet().forEach(e -> {
                config.bulkCommentedRead(view -> {
                    fail();
                });
            });
        });
        assertThrows(exception, () -> {
            config.entrySet().forEach(e -> {
                config.bulkCommentedUpdate(view -> {
                    fail();
                });
            });
        });
    }

    @Test
    @Timeout(value = 1, unit = TimeUnit.SECONDS, threadMode = ThreadMode.SEPARATE_THREAD)
    public void multithreadDeadlockPrevention() throws InterruptedException {
        var config = newConfig();
        config.set("a.b", "value of a.b");
        config.set("key", "value of key");

        var runFlag = new AtomicBoolean(true);
        int nThreads = Runtime.getRuntime().availableProcessors();
        var executor = Executors.newFixedThreadPool(nThreads);

        var nGoodThreads = Math.max(2, nThreads - 2);
        var nBadThreads = 2;

        var goodFutures = new ArrayList<Future<?>>();
        var badFutures = new ArrayList<Future<?>>();

        for (int i = 0; i < nGoodThreads; i++) {
            var threadNumber = i;
            var future = executor.submit(() -> {
                while (runFlag.get()) {
                    assertDoesNotThrow(() -> {
                        config.get("a.b.c");
                        config.set("key", "new value from thread " + threadNumber);
                    });
                }
            });
            goodFutures.add(future);
        }
        for (int i = 0; i < nBadThreads; i++) {
            var future = executor.submit(() -> {
                while (runFlag.get()) {
                    assertThrows(IllegalStateException.class, () -> {
                        config.bulkRead(view -> {
                            config.bulkUpdate(view2 -> {
                                config.entrySet().forEach(e -> fail());
                            });
                        });
                    });
                }
            });
            badFutures.add(future);
        }
        Thread.sleep(500); // wait for 0.5 seconds
        runFlag.set(false);
        executor.shutdownNow();
        executor.awaitTermination(100, TimeUnit.MILLISECONDS);

        for (var f : goodFutures) {
            try {
                assertNull(f.get());
            } catch (InterruptedException e) {
                e.printStackTrace();
            } catch (ExecutionException e) {
                fail("\"good\" future failed ! " + e);
            }
        }

        for (var f : goodFutures) {
            try {
                assertNull(f.get());
            } catch (InterruptedException e) {
                e.printStackTrace();
            } catch (ExecutionException e) {
                fail("\"bad\" future failed ! " + e);
            }
        }

        // check the config
        assertEquals("value of a.b", config.get("a.b"));
        assertTrue(config.<String>get("key").startsWith("new value from thread"),
                "wrong value: key = " + config.get("key"));
    }
}
