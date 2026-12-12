package re.neotamia.nightconfig.core.serde.external;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.ConfigDeserializer;
import re.neotamia.nightconfig.core.serde.ConfigSerializer;
import re.neotamia.nightconfig.core.serde.DeserializerContext;
import re.neotamia.nightconfig.core.serde.ObjectDeserializer;
import re.neotamia.nightconfig.core.serde.ObjectSerializer;
import re.neotamia.nightconfig.core.serde.SerdeAssertException;
import re.neotamia.nightconfig.core.serde.SerdeContext;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.core.serde.SerializerContext;
import re.neotamia.nightconfig.core.serde.TypeAdapter;
import re.neotamia.nightconfig.core.serde.TypeConstraint;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract test for the pluggable serde engine (spec 001, user story 1).
 * <p>
 * It lives outside the {@code re.neotamia.nightconfig.core.serde} package on purpose: everything it
 * uses must be public. The engine it plugs in, {@link RecordingEngine}, is written by hand and uses
 * no class of the default engine, which is what SC-002 asks for.
 */
class SerdeEngineContractTest {

    private static final ParameterizedType TYPE_LIST_POINT = new ListOfPoint();

    /** A record the recording engine converts by hand. */
    record Point(int x, int y) {
    }

    /** A plain object, for the type adapter of case (e). */
    public static final class Wrapped {
        public int value;

        public Wrapped() {
        }

        Wrapped(int value) {
            this.value = value;
        }
    }

    /** {@code List<Point>} as seen by an integrator: Gson and Jackson expose such a type. */
    static final class ListOfPoint implements ParameterizedType {
        @Override
        public Type getRawType() {
            return List.class;
        }

        @Override
        public Type getOwnerType() {
            return null;
        }

        @Override
        public Type[] getActualTypeArguments() {
            return new Type[]{Point.class};
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof ParameterizedType other)) {
                return false;
            }
            return other.getRawType() == List.class
                    && Arrays.equals(other.getActualTypeArguments(), getActualTypeArguments());
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(getActualTypeArguments()) * 31 + List.class.hashCode();
        }

        @Override
        public String toString() {
            return List.class.getName() + "<" + Point.class.getName() + ">";
        }
    }

    /**
     * A minimal engine, written by hand: it knows {@link Point} and {@code List<Point>} only, and
     * records every call it receives. It uses no class of the default engine.
     */
    static final class RecordingEngine implements ConfigSerializer, ConfigDeserializer {
        final List<String> calls = new ArrayList<>();
        final List<Type> types = new ArrayList<>();
        RuntimeException failure;

        @Override
        public Object serialize(Object value, Supplier<? extends Config> configSupplier) {
            calls.add("serialize");
            if (value == null) {
                return null;
            }
            if (value instanceof Point point) {
                return pointToConfig(point, configSupplier);
            }
            if (value instanceof List<?> list) {
                List<Object> serialized = new ArrayList<>(list.size());
                for (Object element : list) {
                    serialized.add(serialize(element, configSupplier));
                }
                return serialized;
            }
            return value;
        }

        @Override
        public void serializeFields(Object source, Config destination) {
            calls.add("serializeFields");
            if (source instanceof Point point) {
                destination.set("x", point.x());
                destination.set("y", point.y());
            }
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T deserialize(Object configValue, Type targetType) {
            calls.add("deserialize");
            types.add(targetType);
            if (failure != null) {
                throw failure;
            }
            if (targetType == Point.class) {
                return (T) toPoint((UnmodifiableConfig) configValue);
            }
            if (targetType instanceof ParameterizedType parameterized && parameterized.getRawType() == List.class) {
                List<Object> points = new ArrayList<>();
                for (Object element : (List<?>) configValue) {
                    points.add(toPoint((UnmodifiableConfig) element));
                }
                return (T) points;
            }
            throw new SerdeException("the recording engine cannot convert to " + targetType);
        }

        @Override
        public void deserializeFields(UnmodifiableConfig source, Object destination) {
            calls.add("deserializeFields");
            if (destination instanceof Wrapped wrapped) {
                wrapped.value = source.getInt("value");
            }
        }

        private static Config pointToConfig(Point point, Supplier<? extends Config> configSupplier) {
            Config config = configSupplier.get();
            config.set("x", point.x());
            config.set("y", point.y());
            return config;
        }

        private static Point toPoint(UnmodifiableConfig config) {
            return new Point(config.getInt("x"), config.getInt("y"));
        }
    }

    /** An adapter only the default engine could use, for case (e). */
    static final class WrappedAdapter implements TypeAdapter<Wrapped, String> {
        @Override
        public boolean canHandle(Type type) {
            return type == Wrapped.class;
        }

        @Override
        public String serialize(Wrapped value, Type type, SerializerContext ctx) {
            return "wrapped:" + value.value;
        }

        @Override
        public Wrapped deserialize(String value, Type type, DeserializerContext ctx) {
            return new Wrapped(Integer.parseInt(value.substring("wrapped:".length())));
        }
    }

    private static Config configWith(ConfigSerializer serializer, ConfigDeserializer deserializer) {
        Config config = Config.inMemory();
        config.setSerdeContext(new SerdeContext(serializer, deserializer));
        return config;
    }

    private static Config configWith(RecordingEngine engine) {
        return configWith(engine, engine);
    }

    /** (a) setTyped then getTyped go through the engine, and the point round-trips. */
    @Test
    void typedAccessUsesTheEngine() {
        RecordingEngine engine = new RecordingEngine();
        Config config = configWith(engine);

        config.setTyped("p", new Point(1, 2));
        assertTrue(engine.calls.contains("serialize"), "setTyped must call the engine: " + engine.calls);

        Point read = config.getTyped("p", Point.class);
        assertEquals(new Point(1, 2), read);
        assertTrue(engine.calls.contains("deserialize"), "getTyped must call the engine: " + engine.calls);
    }

    /** (b) A generic type reaches the engine, and the result is a List<Point>. */
    @Test
    void genericTypeReachesTheEngine() {
        RecordingEngine engine = new RecordingEngine();
        Config config = configWith(engine);
        config.setTyped("l", List.of(new Point(1, 2), new Point(3, 4)));

        engine.calls.clear();
        engine.types.clear();
        List<Point> read = config.getTyped("l", TYPE_LIST_POINT);
        assertEquals(List.of(new Point(1, 2), new Point(3, 4)), read);
        assertEquals(1, engine.types.size(), "the engine must be called once: " + engine.calls);
        assertInstanceOf(ParameterizedType.class, engine.types.get(0));
        assertEquals(TYPE_LIST_POINT, engine.types.get(0));

        List<Point> orElse = config.getTypedOrElse(List.of("l"), TYPE_LIST_POINT, List.of(new Point(9, 9)));
        assertEquals(List.of(new Point(1, 2), new Point(3, 4)), orElse);
        assertEquals(TYPE_LIST_POINT, engine.types.get(engine.types.size() - 1));
    }

    /** (c) An exception created by the engine is propagated as the same instance. */
    @Test
    void engineExceptionsArePropagatedAsIs() {
        RecordingEngine engine = new RecordingEngine();
        Config config = configWith(engine);
        config.setTyped("p", new Point(1, 2));

        SerdeException failure = new SerdeException("bad");
        engine.failure = failure;
        assertSame(failure, assertThrows(SerdeException.class, () -> config.getTyped("p", Point.class)));

        SerdeAssertException assertFailure = new SerdeAssertException("bad", new IllegalStateException("cause"));
        engine.failure = assertFailure;
        assertSame(assertFailure, assertThrows(SerdeAssertException.class, () -> config.getTyped("p", Point.class)));
    }

    /** (d) The default-engine accessors fail explicitly, and the contract accessors work. */
    @Test
    void defaultEngineAccessorsFailWithAnExternalEngine() {
        RecordingEngine engine = new RecordingEngine();
        SerdeContext context = new SerdeContext(engine, engine);

        IllegalStateException onSerializer = assertThrows(IllegalStateException.class, context::getSerializer);
        assertTrue(onSerializer.getMessage().contains("getConfigSerializer"),
                "the message must point to getConfigSerializer: " + onSerializer.getMessage());

        IllegalStateException onDeserializer = assertThrows(IllegalStateException.class, context::getDeserializer);
        assertTrue(onDeserializer.getMessage().contains("getConfigDeserializer"),
                "the message must point to getConfigDeserializer: " + onDeserializer.getMessage());

        assertSame(engine, context.getConfigSerializer());
        assertSame(engine, context.getConfigDeserializer());
    }

    /** (e) A mixed context refuses type adapters, and registers nothing. */
    @Test
    void mixedContextRefusesTypeAdaptersWithoutRegisteringThem() {
        RecordingEngine reader = new RecordingEngine();
        SerdeContext context = new SerdeContext(ObjectSerializer.standard(), reader);
        Config config = configWith(context.getConfigSerializer(), context.getConfigDeserializer());

        assertThrows(IllegalStateException.class, () -> context.registerTypeAdapter(new WrappedAdapter()));

        config.setTyped("w", new Wrapped(7));
        Object stored = config.get("w");
        assertInstanceOf(UnmodifiableConfig.class, stored,
                "without the adapter the default engine writes a section, got: " + stored);
        assertEquals(7, ((Number) ((UnmodifiableConfig) stored).get("value")).intValue());
    }

    /** (f) The existing constructor keeps working and exposes the same instance. */
    @Test
    void defaultEngineConstructorKeepsTheInstance() {
        ObjectSerializer serializer = ObjectSerializer.standard();
        ObjectDeserializer deserializer = ObjectDeserializer.standard();
        SerdeContext context = new SerdeContext(serializer, deserializer);
        assertSame(serializer, context.getSerializer());
        assertSame(deserializer, context.getDeserializer());
    }

    /** (g) An absent value returns null without calling the engine. */
    @Test
    void absentValueReturnsNullWithoutCallingTheEngine() {
        RecordingEngine engine = new RecordingEngine();
        Config config = configWith(engine);

        assertNull(config.getTyped("absent", TYPE_LIST_POINT));
        assertTrue(engine.calls.isEmpty(), "the engine must not be called: " + engine.calls);
    }

    /** (h) deserializeToRecord delegates to deserialize, and refuses a class that is not a record. */
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void defaultDeserializeToRecordDelegates() {
        RecordingEngine engine = new RecordingEngine();
        Config config = Config.inMemory();
        config.set("x", 1);
        config.set("y", 2);

        assertEquals(new Point(1, 2), engine.deserializeToRecord(config, Point.class));
        assertTrue(engine.calls.contains("deserialize"), "the default method must delegate: " + engine.calls);

        assertThrows(IllegalArgumentException.class, () -> engine.deserializeToRecord(config, (Class) String.class));
    }

    /** (i) Without a SerdeContext, the typed access fails with IllegalStateException. */
    @Test
    void typedAccessWithoutContextFails() {
        Config config = Config.inMemory();
        assertThrows(IllegalStateException.class, () -> config.getTyped("p", TYPE_LIST_POINT));
    }
}
