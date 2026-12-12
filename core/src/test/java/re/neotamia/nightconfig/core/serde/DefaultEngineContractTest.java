package re.neotamia.nightconfig.core.serde;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Checks that the default engine implements the two contracts, and that plugging it into a
 * {@link SerdeContext} does not change what it produces (spec 001, FR-002).
 */
class DefaultEngineContractTest {

    private static final ParameterizedType LIST_OF_INTEGER = new ListOfInteger();

    enum MyEnum {
        A, B
    }

    public static final class Pojo {
        public int id;
        public String name;
    }

    static final class ListOfInteger implements ParameterizedType {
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
            return new Type[]{Integer.class};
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
    }

    private static Config section() {
        Config config = Config.inMemory();
        config.set("id", 7);
        config.set("name", "seven");
        return config;
    }

    /** The default engine assigns to both contracts without any adapter. */
    @Test
    void defaultEngineImplementsTheContracts() {
        ConfigSerializer serializer = ObjectSerializer.standard();
        ConfigDeserializer deserializer = ObjectDeserializer.standard();
        assertNotNull(serializer);
        assertNotNull(deserializer);
    }

    /** A value is deserialized with a full generic target type. */
    @Test
    void deserializesAListOfIntegers() {
        ConfigDeserializer deserializer = ObjectDeserializer.standard();
        List<Integer> read = deserializer.deserialize(List.of(1, 2), LIST_OF_INTEGER);
        assertEquals(List.of(1, 2), read);
    }

    /** A section is deserialized into the fields of a POJO. */
    @Test
    void deserializesASectionIntoAPojo() {
        ConfigDeserializer deserializer = ObjectDeserializer.standard();
        Pojo pojo = deserializer.deserialize(section(), Pojo.class);
        assertEquals(7, pojo.id);
        assertEquals("seven", pojo.name);
    }

    /** A string is deserialized into an enum constant, by name. */
    @Test
    void deserializesAnEnumByName() {
        ConfigDeserializer deserializer = ObjectDeserializer.standard();
        assertEquals(MyEnum.B, deserializer.deserialize("B", MyEnum.class));
    }

    /** Going through a SerdeContext gives the same result as calling the engine directly. */
    @Test
    void defaultBehaviourIsUnchanged() {
        ConfigDeserializer deserializer = ObjectDeserializer.standard();
        SerdeContext context = new SerdeContext(ObjectSerializer.standard(), ObjectDeserializer.standard());

        List<Integer> directList = deserializer.deserialize(List.of(1, 2), LIST_OF_INTEGER);
        List<Integer> contextList = context.deserialize(List.of(1, 2), LIST_OF_INTEGER);
        assertEquals(directList, contextList);

        Pojo direct = deserializer.deserialize(section(), Pojo.class);
        Pojo throughContext = context.deserialize(section(), Pojo.class);
        assertEquals(direct.id, throughContext.id);
        assertEquals(direct.name, throughContext.name);

        MyEnum directEnum = deserializer.deserialize("B", MyEnum.class);
        MyEnum contextEnum = context.deserialize("B", MyEnum.class);
        assertEquals(directEnum, contextEnum);
    }
}
