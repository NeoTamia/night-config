package re.neotamia.nightconfig.serde.jackson;

import com.fasterxml.jackson.annotation.JsonIdentityInfo;
import com.fasterxml.jackson.annotation.JsonIdentityReference;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonIncludeProperties;
import com.fasterxml.jackson.annotation.ObjectIdGenerators;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The cycles Jackson breaks itself are written, as they were before the guard of cycles (second
 * review of Phase 6): an object identity, an ignoral or an inclusion of the back reference, a
 * serializer of the back field. The engine only explains a cycle after Jackson fails on it.
 */
class JacksonCyclesJacksonBreaksTest {

    private final JacksonSerdeEngine engine = JacksonSerdeEngine.of(JsonMapper.builder().build());

    @JsonIdentityInfo(generator = ObjectIdGenerators.IntSequenceGenerator.class)
    public static final class Identified {
        public String name;
        public Identified other;
    }

    public static final class SelfReferenced {
        public String name = "self";

        @JsonIdentityReference(alwaysAsId = true)
        public Identified self;
    }

    public static final class Parent {
        public String name = "parent";

        @JsonIgnoreProperties("parent")
        public List<Child> kids = new ArrayList<>();
    }

    public static final class Child {
        public String name = "child";
        public Parent parent;
    }

    public static final class IgnoringParent {
        public String name = "parent";
        public IgnoringChild kid;
    }

    public static final class IgnoringChild {
        public String name = "kid";

        @JsonIgnoreProperties("kid")
        public IgnoringParent parent;
    }

    public static final class IncludingChild {
        public String name = "kid";

        @JsonIncludeProperties("name")
        public IncludingParent parent;
    }

    public static final class IncludingParent {
        public String name = "parent";
        public IncludingChild kid;
    }

    public static final class NameOnly extends ValueSerializer<Object> {
        @Override
        public void serialize(Object value, JsonGenerator gen, SerializationContext ctxt) {
            gen.writeString("back");
        }
    }

    public static final class SerializedChild {
        public String name = "kid";

        @JsonSerialize(using = NameOnly.class)
        public SerializedParent parent;
    }

    public static final class SerializedParent {
        public String name = "parent";
        public SerializedChild kid;
    }

    @Test
    void anObjectIdentityBreaksTheCycleAndIsReadBack() {
        Identified a = new Identified();
        a.name = "a";
        Identified b = new Identified();
        b.name = "b";
        a.other = b;
        b.other = a;

        Config written = engine.serializeFields(a, Config::inMemory);
        Identified read = engine.deserialize(written, Identified.class);

        assertEquals("b", read.other.name);
        assertSame(read, read.other.other);
    }

    @Test
    void aReferenceAlwaysWrittenAsAnIdIsWritten() {
        Identified target = new Identified();
        target.name = "t";
        target.other = target;
        SelfReferenced holder = new SelfReferenced();
        holder.self = target;

        Config written = engine.serializeFields(holder, Config::inMemory);

        assertTrue(written.contains(List.of("self")), String.valueOf(written));
    }

    @Test
    void anIgnoralOfTheBackReferenceOnTheListBreaksTheCycle() {
        Parent parent = new Parent();
        Child child = new Child();
        child.parent = parent;
        parent.kids.add(child);

        Config written = engine.serializeFields(parent, Config::inMemory);

        assertEquals("child", ((Config) written.<List<?>>get(List.of("kids")).get(0))
                .get(List.of("name")));
    }

    @Test
    void anIgnoralOrAnInclusionOnTheBackFieldBreaksTheCycle() {
        IgnoringParent ignoring = new IgnoringParent();
        ignoring.kid = new IgnoringChild();
        ignoring.kid.parent = ignoring;
        IncludingParent including = new IncludingParent();
        including.kid = new IncludingChild();
        including.kid.parent = including;

        Config first = engine.serializeFields(ignoring, Config::inMemory);
        Config second = engine.serializeFields(including, Config::inMemory);

        assertEquals("parent", first.get(List.of("kid", "parent", "name")));
        assertEquals("parent", second.get(List.of("kid", "parent", "name")));
    }

    @Test
    void aSerializerOfTheBackFieldBreaksTheCycle() {
        SerializedParent parent = new SerializedParent();
        parent.kid = new SerializedChild();
        parent.kid.parent = parent;

        Config written = engine.serializeFields(parent, Config::inMemory);

        assertEquals("back", written.get(List.of("kid", "parent")));
    }
}
