package re.neotamia.nightconfig.core.serde;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.serde.annotations.SerdeLength;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMax;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMin;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Backup;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Holder;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Plain;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ServerConfig;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.WithJdkFields;

import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Type;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The fast path and the caches of the check (FR-016; research R11; data-model § 6).
 */
class ConstraintCheckTest {

    static class OnlyInList {
        List<Backup> backups;
    }

    static class OnlyInMapValues {
        Map<String, Backup[]> backups;
    }

    static class Generic<T> {
        T value;
    }

    static class CycleA {
        CycleB b;
        int a;
    }

    static class CycleB {
        CycleA a;
        String b;
    }

    static class ConstrainedCycleA {
        ConstrainedCycleB b;
    }

    static class ConstrainedCycleB {
        ConstrainedCycleA a;
        @SerdeMax(3)
        int b;
    }

    static class Counted {
        @SerdeMin(1)
        int port;
        @SerdeLength(max = 3)
        String name;
        int plain;
        CountedSection section;
    }

    static class CountedSection {
        @SerdeMax(9)
        int value;
    }

    @Test
    void aClassWithoutConstraintNorOpenTypeCannotReachOne() {
        assertFalse(ConstraintCheck.mayReachConstraint(Plain.class));
        assertFalse(ConstraintCheck.mayReachConstraint(WithJdkFields.class));
        assertFalse(ConstraintCheck.mayReachConstraint(Duration.class));
        assertFalse(ConstraintCheck.mayReachConstraint(String.class));
        assertFalse(ConstraintCheck.mayReachConstraint(CycleA.class));
    }

    @Test
    void aClassWithAConstraintOrAnOpenTypeMayReachOne() {
        assertTrue(ConstraintCheck.mayReachConstraint(ServerConfig.class));
        assertTrue(ConstraintCheck.mayReachConstraint(OnlyInList.class));
        assertTrue(ConstraintCheck.mayReachConstraint(OnlyInMapValues.class));
        assertTrue(ConstraintCheck.mayReachConstraint(Holder.class));
        assertTrue(ConstraintCheck.mayReachConstraint(Generic.class));
        assertTrue(ConstraintCheck.mayReachConstraint(ConstrainedCycleA.class));
    }

    @Test
    void theRootsAreFollowedIntoTheirElements() throws Exception {
        Type listOfBackups = OnlyInList.class.getDeclaredField("backups").getGenericType();
        assertTrue(ConstraintCheck.mayReachConstraint(listOfBackups));
        assertTrue(ConstraintCheck.rootMayReachConstraint(new Backup[0]));
        assertTrue(ConstraintCheck.rootMayReachConstraint(List.of(new Backup(1))));
        assertTrue(ConstraintCheck.rootMayReachConstraint(Map.of("a", new Backup(1))));
        assertFalse(ConstraintCheck.rootMayReachConstraint(List.of(new Plain())));
        assertFalse(ConstraintCheck.rootMayReachConstraint(new Plain()));
        assertFalse(ConstraintCheck.rootMayReachConstraint(new int[3]));
    }

    @Test
    void theDeclarationCheckOfAClassReadsItsFieldsOnce() {
        long before = ConstraintReader.READINGS.get();
        ConstraintCheck.checkDeclarations(Counted.class);
        long first = ConstraintReader.READINGS.get() - before;
        ConstraintCheck.checkDeclarations(Counted.class);
        long second = ConstraintReader.READINGS.get() - before - first;

        assertEquals(5, first);
        assertEquals(0, second);

        ConstraintCheck.checkDeclarations(ServerConfig.class);
        long afterServer = ConstraintReader.READINGS.get();
        ConstraintCheck.checkDeclarations(ServerConfig.class);
        assertEquals(afterServer, ConstraintReader.READINGS.get());
    }

    @Test
    void neitherCacheKeepsAThrowawayClassAlive() throws Exception {
        WeakReference<Class<?>> reference = loadAndCheckInAThrowawayLoader();
        for (int i = 0; i < 100 && reference.get() != null; i++) {
            System.gc();
            Thread.sleep(20);
        }
        assertNull(reference.get(), "the class of a dropped loader is still reachable");
    }

    private static WeakReference<Class<?>> loadAndCheckInAThrowawayLoader() throws Exception {
        String name = CountedSection.class.getName();
        ClassLoader loader = new ClassLoader(ConstraintCheckTest.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(String className, boolean resolve)
                throws ClassNotFoundException {
                if (!className.equals(name)) {
                    return super.loadClass(className, resolve);
                }
                synchronized (getClassLoadingLock(className)) {
                    Class<?> loaded = findLoadedClass(className);
                    if (loaded != null) {
                        return loaded;
                    }
                    String resource = className.replace('.', '/') + ".class";
                    try (InputStream in = getParent().getResourceAsStream(resource)) {
                        byte[] bytes = in.readAllBytes();
                        return defineClass(className, bytes, 0, bytes.length);
                    } catch (IOException e) {
                        throw new ClassNotFoundException(className, e);
                    }
                }
            }
        };
        Class<?> throwaway = loader.loadClass(name);
        assertNotEquals(CountedSection.class, throwaway);
        assertTrue(ConstraintCheck.mayReachConstraint(throwaway));
        ConstraintCheck.checkDeclarations(throwaway);
        assertFalse(SerdeConstraints.of(throwaway.getDeclaredField("value")).isEmpty());
        return new WeakReference<>(throwaway);
    }
}
