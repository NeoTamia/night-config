package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.InstanceCreator;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.json.JsonFormat;

import java.io.IOException;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The containers of the conversion of the untyped values, beyond the ones of the equivalence suite:
 * a collection that is not a list, a container the read did not create, the kind a collection an
 * adapter built keeps, a collection of no known kind, a variable without a declaration, and a graph
 * an adapter nested too deeply (rule S1, E14).
 */
class GsonUntypedConversionTest {

    /** A class that only implements {@code Iterable}: Gson builds it from its fields. */
    static class Bag implements Iterable<Object> {
        Object extra = null;

        @Override
        public java.util.Iterator<Object> iterator() {
            return List.of().iterator();
        }
    }

    /** A set whose elements Gson reads as values of no declared type. */
    static class Sets {
        Set<Object> levels = new LinkedHashSet<>();
    }

    /** A dictionary whose values Gson reads as values of no declared type. */
    static class Dictionaries {
        Map<String, Object> entries = new LinkedHashMap<>();
    }

    /** A box whose variable is read without a declaration. */
    static class Box<T> {
        List<T> items = new ArrayList<>();
    }

    /** A holder of a box read raw, so that its variable has no binding at all. */
    static class RawBox {
        Box box = new Box();
    }

    /** A value an adapter of the developer builds: whatever the adapter returns. */
    abstract static class BuiltAdapter extends TypeAdapter<Object> {

        @Override
        public void write(JsonWriter out, Object value) throws IOException {
            out.nullValue();
        }
    }

    /** A factory of the value of the field it annotates. */
    abstract static class BuiltFactory implements TypeAdapterFactory {

        abstract Object built();

        @Override
        @SuppressWarnings("unchecked")
        public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
            return (TypeAdapter<T>) new BuiltAdapter() {
                @Override
                public Object read(JsonReader in) throws IOException {
                    // the value is read, then replaced by the one the factory builds: an adapter
                    // that never asks the reader would make its key look skipped
                    in.peek();
                    in.skipValue();
                    return built();
                }
            };
        }
    }

    /** A factory that builds a list of another kind than the one of Gson, holding a section. */
    static final class LinkedValues extends BuiltFactory {

        @Override
        Object built() {
            return new LinkedList<>(
                    List.of(new Gson().fromJson("{\"k\":1}", Object.class)));
        }
    }

    /** A value of a set, ordered and equal to another by its name, holding an untyped section. */
    static class Named implements Comparable<Named> {

        String name = "n";

        Object extra = null;

        @Override
        public int compareTo(Named other) {
            return name.compareTo(other.name);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Named named && name.equals(named.name);
        }

        @Override
        public int hashCode() {
            return name.hashCode();
        }
    }

    /** A set of such values, which drops a duplicate and orders them its own way. */
    static class HashNamed {
        Set<Named> items = new HashSet<>();
    }

    /** A set of such values that keeps the order of the read, and drops a duplicate too. */
    static class OrderedNamed {
        Set<Named> items = new LinkedHashSet<>();
    }

    /** A value of a list, holding an untyped section. */
    static class Tagged {

        String name = "n";

        Object extra = null;
    }

    static final class TaggedMap extends AbstractMap<String, Tagged> {

        private final Map<String, Tagged> entries = new LinkedHashMap<>();

        @Override
        public Tagged put(String key, Tagged value) {
            return entries.put(key, value);
        }

        @Override
        public Set<Entry<String, Tagged>> entrySet() {
            return entries.entrySet();
        }
    }

    static class TaggedDictionary {
        TaggedMap map;
    }

    /** A list that refuses to be read by index: the conversion has to walk it with its iterator. */
    static class Indexless extends LinkedList<Tagged> {

        @Override
        public Tagged get(int index) {
            throw new UnsupportedOperationException("a list is walked with its iterator");
        }
    }

    /** A list of such values. */
    static class TaggedList {
        Indexless items = new Indexless();
    }

    /** A list of scalars that counts how the conversion reads it: it holds nothing to convert. */
    static class Counted extends LinkedList<String> {

        static int indexReads;

        static int walks;

        @Override
        public String get(int index) {
            indexReads++;
            return super.get(index);
        }

        @Override
        public ListIterator<String> listIterator() {
            walks++;
            return super.listIterator();
        }
    }

    /** A list of scalars. */
    static class ScalarList {
        Counted items = new Counted();
    }

    /** A dictionary of untyped values, which the instance creator makes access ordered. */
    static class Lru {
        Map<String, Object> cache = new LinkedHashMap<>();
    }

    /** A normal class whose field is final: Gson sets it by reflection, like any other. */
    static class FinalHolder {

        final Object any;

        FinalHolder() {
            any = "orig";
        }
    }

    /** A holder of a primitive array and of a list of leaves. */
    static class Leaves {
        double[] values = new double[0];
        List<String> names = new ArrayList<>();
    }

    /** A sorted set of such values. */
    static class SortedNamed {
        SortedSet<Named> items = new TreeSet<>();
    }

    /** A factory that builds an unmodifiable set holding a section of Gson. */
    static final class UnmodifiableSet extends BuiltFactory {

        @Override
        Object built() {
            return Collections.unmodifiableSet(
                    new LinkedHashSet<>(List.of(new Gson().fromJson("{\"k\":1}", Object.class))));
        }
    }

    /** A factory that builds an unmodifiable collection of no known kind. */
    static final class UnmodifiableValues extends BuiltFactory {

        @Override
        Object built() {
            return Collections.unmodifiableCollection(
                    new LinkedHashSet<>(List.of(new Gson().fromJson("{\"k\":1}", Object.class))));
        }
    }

    /** A factory that builds a section several hundred levels deep. */
    static final class DeepValues extends BuiltFactory {

        @Override
        Object built() {
            // the maps are built one level at a time: Gson refuses to parse a text nested deeper
            // than its own limit, and the limit of the conversion is what this value tests
            Object deep = new Gson().fromJson("{\"leaf\":1}", Object.class);
            for (int level = 0; level < 600; level++) {
                @SuppressWarnings("unchecked")
                Map<Object, Object> wrapper =
                        (Map<Object, Object>) new Gson().fromJson("{}", Object.class);
                wrapper.put("a", deep);
                deep = wrapper;
            }
            return deep;
        }
    }

    /** A factory that builds an immutable list holding a section of Gson. */
    static final class ImmutableValues extends BuiltFactory {

        @Override
        Object built() {
            return List.of(new Gson().fromJson("{\"k\":1}", Object.class));
        }
    }

    /** A list built by an adapter, which the conversion cannot write into. */
    static class Immutable {
        @JsonAdapter(value = ImmutableValues.class, nullSafe = false)
        List<Object> value = null;
    }

    /** A value built by an adapter, of the kind of its factory. */
    static class Linked {
        @JsonAdapter(value = LinkedValues.class, nullSafe = false)
        Object value = null;
    }

    /** A set built by an adapter, an unmodifiable set of sections. */
    static class Unmodifiable {
        @JsonAdapter(value = UnmodifiableSet.class, nullSafe = false)
        Set<Object> value = null;
    }

    /** A collection built by an adapter, an unmodifiable collection of sections. */
    static class UnmodifiableCollection {
        @JsonAdapter(value = UnmodifiableValues.class, nullSafe = false)
        Collection<Object> value = null;
    }

    /** A value built by an adapter, several hundred levels deep. */
    static class Deep {
        @JsonAdapter(value = DeepValues.class, nullSafe = false)
        Object value = null;
    }

    private static GsonSerdeEngine engine() {
        return GsonSerdeEngine.of(new Gson());
    }


    private static Config section() {
        Config section = JsonFormat.fancyInstance().createConfig();
        section.set("k", 1);
        return section;
    }

    @Test
    void aClassThatOnlyImplementsIterableIsConvertedThroughItsFields() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("extra", section());

        Bag read = engine().deserialize(source, Bag.class);

        assertInstanceOf(UnmodifiableConfig.class, read.extra);
    }

    @Test
    void aSetOfScalarsKeepsItsInstanceAndItsClass() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("levels", List.of("b", "a"));

        Sets read = engine().deserialize(source, Sets.class);

        assertEquals(LinkedHashSet.class, read.levels.getClass());
        assertEquals(2, read.levels.size());
        assertTrue(read.levels.containsAll(List.of("a", "b")));
    }

    @Test
    void aSetTheReadDoesNotTouchKeepsItsInstance() {
        Sets destination = new Sets();
        Set<Object> before = destination.levels;

        engine().deserializeFields(JsonFormat.fancyInstance().createConfig(), destination);

        assertSame(before, destination.levels);
        assertTrue(destination.levels.isEmpty(), "the read wrote nothing into the set");
    }

    @Test
    void aDictionaryTheReadDoesNotTouchKeepsItsInstance() {
        Dictionaries destination = new Dictionaries();
        Map<String, Object> before = destination.entries;

        engine().deserializeFields(JsonFormat.fancyInstance().createConfig(), destination);

        assertSame(before, destination.entries);
        assertTrue(destination.entries.isEmpty(), "the read wrote nothing into the map");
    }

    @Test
    void aListOfAnotherKindAnAdapterBuildKeepsItsClassAndItsElements() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("value", 1);

        Linked read = engine().deserialize(source, Linked.class);

        assertInstanceOf(LinkedList.class, read.value);
        Object element = ((Collection<?>) read.value).iterator().next();
        assertFalse(element instanceof UnmodifiableConfig, "only the list of Gson is converted");
        assertNotNull(element);
    }

    @Test
    void aCollectionAnAdapterBuildThatCannotBeBuiltAgainIsRefused() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("value", 1);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, Unmodifiable.class));

        assertTrue(error.getMessage().contains("cannot be built again"), error.getMessage());
    }

    @Test
    void aCollectionOfNoKindThatCannotBeBuiltAgainIsRefusedToo() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("value", 1);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, UnmodifiableCollection.class));

        assertTrue(error.getMessage().contains("cannot be built again"), error.getMessage());
    }

    @Test
    void theElementsOfASortedSetAreConvertedWhateverTheirOrder() {
        Config first = JsonFormat.fancyInstance().createConfig();
        first.set("name", "b");
        first.set("extra", section());
        Config second = JsonFormat.fancyInstance().createConfig();
        second.set("name", "a");
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("items", List.of(first, second));

        SortedNamed read = engine().deserialize(source, SortedNamed.class);

        List<String> names = new ArrayList<>();
        for (Named named : read.items) {
            names.add(named.name);
        }
        assertEquals(List.of("a", "b"), names, "the set is ordered by the value of its elements");
        assertEquals(1, ((UnmodifiableConfig) read.items.last().extra).entrySet().size(),
                "the section of an element the set reordered is converted");
        assertNull(read.items.first().extra, "the element without a section keeps none");
    }

    @Test
    void theElementsOfASetThatDroppedADuplicateAreConvertedToo() {
        Config duplicate = JsonFormat.fancyInstance().createConfig();
        duplicate.set("name", "a");
        Config named = JsonFormat.fancyInstance().createConfig();
        named.set("name", "b");
        named.set("extra", section());
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("items", List.of(duplicate, duplicate, named));

        OrderedNamed ordered = engine().deserialize(source, OrderedNamed.class);
        HashNamed hashed = engine().deserialize(source, HashNamed.class);

        for (Set<Named> items : List.of(ordered.items, hashed.items)) {
            assertEquals(2, items.size(), "the duplicate is one element of the set");
            for (Named element : items) {
                if (element.name.equals("b")) {
                    assertInstanceOf(UnmodifiableConfig.class, element.extra,
                            "the element after the duplicate keeps the section of its own member");
                } else {
                    assertNull(element.extra);
                }
            }
        }
    }

    @Test
    void aFinalFieldOfANormalClassIsReplacedByTheConfiguration() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("any.a", 1);

        FinalHolder read = engine().deserialize(source, FinalHolder.class);

        assertInstanceOf(UnmodifiableConfig.class, read.any,
                "Gson sets a final field of a normal class, so the conversion replaces it");
    }

    record RecordWithUntypedValues(Object any, List<Object> nested) {
    }

    static class ReusedContainers {
        List<Object> list;
        Map<String, Object> map;
    }

    static final class MapWithReadOnlyEntries extends LinkedHashMap<String, Object> {

        @Override
        public Set<Map.Entry<String, Object>> entrySet() {
            Set<Map.Entry<String, Object>> readonly = new LinkedHashSet<>();
            for (Map.Entry<String, Object> entry : super.entrySet()) {
                readonly.add(new AbstractMap.SimpleImmutableEntry<>(entry));
            }
            return Collections.unmodifiableSet(readonly);
        }
    }

    static final class NarrowArrayValues extends BuiltFactory {

        @Override
        Object built() {
            return new Map<?, ?>[] {(Map<?, ?>) new Gson().fromJson("{\"k\":1}", Object.class)};
        }
    }

    static class NarrowArray {
        @JsonAdapter(value = NarrowArrayValues.class, nullSafe = false)
        Object[] values;
    }

    static final class CyclicValues extends BuiltFactory {

        @Override
        @SuppressWarnings("unchecked")
        Object built() {
            Gson gson = new Gson();
            Map<String, Object> map = (Map<String, Object>) gson.fromJson("{}", Object.class);
            List<Object> list = (List<Object>) gson.fromJson("[]", Object.class);
            map.put("self", map);
            list.add(list);
            list.add(map);
            return list;
        }
    }

    static class CyclicField {
        @JsonAdapter(value = CyclicValues.class, nullSafe = false)
        Object value;
    }

    @Test
    void aRecordKeepsItsUnassignableFieldAndConvertsTheListItHolds() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("any.k", 1);
        source.set("nested", List.of(section()));

        RecordWithUntypedValues read = engine().deserialize(source, RecordWithUntypedValues.class);

        assertInstanceOf(Map.class, read.any());
        assertInstanceOf(UnmodifiableConfig.class, read.nested().get(0));
    }

    @Test
    void reusedTypedContainersKeepTheirContentsDuringAnExistingInstanceRead() {
        Gson untyped = new Gson();
        Object oldMap = untyped.fromJson("{\"a\":1}", Object.class);
        Object oldListMember = untyped.fromJson("{\"b\":2}", Object.class);
        ReusedContainers model = new ReusedContainers();
        List<Object> oldList = new ArrayList<>(List.of(oldListMember));
        Map<String, Object> oldDictionary = new LinkedHashMap<>(Map.of("old", oldMap));
        model.list = oldList;
        model.map = oldDictionary;
        Gson gson = new GsonBuilder()
                .registerTypeAdapter(new TypeToken<List<Object>>() {}.getType(),
                        (InstanceCreator<List<Object>>) type -> oldList)
                .registerTypeAdapter(new TypeToken<Map<String, Object>>() {}.getType(),
                        (InstanceCreator<Map<String, Object>>) type -> oldDictionary)
                .create();
        Config input = JsonFormat.fancyInstance().createConfig();
        input.set("list", List.of(section()));
        input.set("map.new", section());

        GsonSerdeEngine.of(gson).deserializeFields(input, model);

        assertSame(oldList, model.list);
        assertSame(oldListMember, model.list.get(0));
        assertInstanceOf(Map.class, model.list.get(1));
        assertSame(oldDictionary, model.map);
        assertSame(oldMap, model.map.get("old"));
        assertInstanceOf(Map.class, model.map.get("new"));
    }

    @Test
    void aMapWhoseEntriesCannotBeSetKeepsTheValuesGsonRead() {
        Gson gson = new GsonBuilder()
                .registerTypeAdapter(new TypeToken<Map<String, Object>>() {}.getType(),
                        (InstanceCreator<Map<String, Object>>) type -> new MapWithReadOnlyEntries())
                .create();
        Config input = JsonFormat.fancyInstance().createConfig();
        input.set("entries.value.a", 1);

        Dictionaries read = GsonSerdeEngine.of(gson).deserialize(input, Dictionaries.class);

        assertInstanceOf(MapWithReadOnlyEntries.class, read.entries);
        assertEquals(1, assertInstanceOf(Map.class, read.entries.get("value")).get("a"));
    }

    @Test
    void anArrayKeepsTheValueWhenItsRuntimeComponentRejectsAConfiguration() {
        Config input = JsonFormat.fancyInstance().createConfig();
        input.set("values", List.of(section()));

        NarrowArray read = engine().deserialize(input, NarrowArray.class);

        assertInstanceOf(Map[].class, read.values);
        assertEquals(1.0, assertInstanceOf(Map.class, read.values[0]).get("k"));
    }

    @Test
    void theUntypedWalkStopsAtRepeatedMapsAndLists() {
        Config input = JsonFormat.fancyInstance().createConfig();
        input.set("value", 1);

        CyclicField read = engine().deserialize(input, CyclicField.class);

        List<?> converted = assertInstanceOf(List.class, read.value);
        List<?> original = assertInstanceOf(List.class, converted.get(0));
        UnmodifiableConfig config = assertInstanceOf(UnmodifiableConfig.class, converted.get(1));
        Map<?, ?> raw = assertInstanceOf(Map.class, config.get("self"));
        assertSame(raw, raw.get("self"));
        assertSame(original, original.get(0));
    }

    static final class SharedTaggedValues extends BuiltFactory {

        @Override
        Object built() {
            Tagged tagged = new Tagged();
            tagged.extra = new Gson().fromJson("{\"k\":1}", Object.class);
            return new ArrayList<>(List.of(tagged, tagged));
        }
    }

    static class SharedTaggedList {
        @JsonAdapter(value = SharedTaggedValues.class, nullSafe = false)
        List<Tagged> items;
    }

    @Test
    void theTypedWalkKeepsSharedValuesAndConvertsTheirFields() {
        Config input = JsonFormat.fancyInstance().createConfig();
        Config entry = JsonFormat.fancyInstance().createConfig();
        entry.set("extra", section());
        input.set("items", List.of(entry, entry));

        SharedTaggedList read = engine().deserialize(input, SharedTaggedList.class);

        assertSame(read.items.get(0), read.items.get(1));
        assertEquals(1, assertInstanceOf(UnmodifiableConfig.class, read.items.get(0).extra)
                .getInt("k"));
    }

    @Test
    void readsPrimitiveArraysAndScalarListsWithoutChangingTheirValues() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("values", List.of(0.5, 1.5));
        source.set("names", List.of("a", "b"));

        Leaves read = engine().deserialize(source, Leaves.class);

        assertArrayEquals(new double[] { 0.5, 1.5 }, read.values);
        assertEquals(List.of("a", "b"), read.names);
    }

    @Test
    void aDictionaryAnInstanceCreatorBuildsKeepsItsValuesAndItsOrder() {
        Gson lru = new GsonBuilder()
                .registerTypeAdapter(new TypeToken<Map<String, Object>>() {
                }.getType(),
                        (InstanceCreator<Map<String, Object>>) type ->
                                new LinkedHashMap<>(16, 0.75f, true))
                .create();
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("cache.a.x", 1);
        source.set("cache.b.x", 2);
        source.set("cache.c.x", 3);

        Lru read = GsonSerdeEngine.of(lru).deserialize(source, Lru.class);

        assertEquals(List.of("a", "b", "c"), new ArrayList<>(read.cache.keySet()),
                "an access ordered dictionary keeps the order of the read");
        for (Object value : read.cache.values()) {
            assertInstanceOf(UnmodifiableConfig.class, value,
                    "every value of the dictionary is converted");
        }
    }

    @Test
    void aConcreteMapSubclassConvertsUntypedFieldsOfItsValues() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("map.k.extra.a", 1);

        TaggedDictionary read = engine().deserialize(source, TaggedDictionary.class);

        UnmodifiableConfig extra = assertInstanceOf(UnmodifiableConfig.class,
                read.map.get("k").extra);
        assertEquals(1, extra.getInt("a"));
    }

    @Test
    void aListOfUntypedValuesIsWalkedWithItsIterator() {
        Config first = JsonFormat.fancyInstance().createConfig();
        first.set("name", "a");
        Config second = JsonFormat.fancyInstance().createConfig();
        second.set("name", "b");
        second.set("extra", section());
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("items", List.of(first, second));

        TaggedList read = engine().deserialize(source, TaggedList.class);

        assertEquals(2, read.items.size());
        Tagged last = read.items.getLast();
        assertEquals("b", last.name);
        assertInstanceOf(UnmodifiableConfig.class, last.extra,
                "the section of an element of a list is converted");
    }

    @Test
    void aListOfScalarsIsNotWalkedAtAll() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("items", List.of("a", "b"));
        Counted.indexReads = 0;
        Counted.walks = 0;

        ScalarList read = engine().deserialize(source, ScalarList.class);

        assertEquals(2, read.items.size());
        assertEquals("a", read.items.peekFirst());
        assertEquals("b", read.items.peekLast());
        assertEquals(0, Counted.indexReads, "a list of scalars is not read by index");
        assertEquals(0, Counted.walks, "a list of scalars is not walked at all");
    }

    @Test
    void aListAnAdapterBuildThatCannotBeWrittenKeepsItsElement() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("value", 1);

        Immutable read = engine().deserialize(source, Immutable.class);

        Object element = read.value.get(0);
        assertFalse(element instanceof UnmodifiableConfig, "the list keeps the value Gson gave it");
        assertNotNull(element);
    }

    @Test
    void aVariableWithoutADeclarationUsesItsBound() {
        Config items = JsonFormat.fancyInstance().createConfig();
        items.set("k", 1);
        Config box = JsonFormat.fancyInstance().createConfig();
        box.set("items", List.of(items));
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("box", box);

        RawBox read = engine().deserialize(source, RawBox.class);

        assertEquals(1, read.box.items.size());
        assertInstanceOf(UnmodifiableConfig.class, read.box.items.get(0));
    }

    @Test
    void aGraphAnAdapterNestedTooDeeplyIsAnError() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("value", 1);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, Deep.class));

        assertTrue(error.getMessage().contains("nested"), error.getMessage());
        // the conversion does not track the path of a value an adapter built: the message names
        // the limit, and the path is empty (T039)
        assertTrue(error.getConfigPath().isEmpty(), error.getConfigPath().toString());
    }
}
