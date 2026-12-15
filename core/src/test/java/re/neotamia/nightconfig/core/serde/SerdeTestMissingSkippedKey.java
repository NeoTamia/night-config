package re.neotamia.nightconfig.core.serde;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault;
import re.neotamia.nightconfig.core.serde.annotations.SerdePhase;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip.SkipIf;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipDeserializingIf;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipDeserializingIf.SkipDeIf;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf.SkipSerIf;

/**
 * A key that a conditional serialization skip left out of the config is read as the value its
 * condition implies: the deserializer reads back what the serializer wrote.
 */
public final class SerdeTestMissingSkippedKey {
	private static Config serialize(Object o) {
		return ObjectSerializer.standard().serializeFields(o, Config::inMemory);
	}

	private static ObjectDeserializer deserializer() {
		return ObjectDeserializer.standard();
	}

	// ---- top-level fields whose default does not satisfy the condition ----

	static class Cleared {
		@SerdeSkipSerializingIf(SkipSerIf.IS_NULL)
		String nick = "anon";

		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		List<String> tags = new ArrayList<>(List.of("default"));

		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		String motd = "hello";

		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		Set<String> set = Set.of("x");

		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		Map<String, Integer> map = new LinkedHashMap<>(Map.of("a", 1));

		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		String[] array = { "a" };

		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		int[] ints = { 1 };

		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		Config section = Config.inMemory();

		Cleared() {
			section.set("k", "v");
		}

		Cleared clear() {
			nick = null;
			tags.clear();
			motd = "";
			set = Set.of();
			map.clear();
			array = new String[0];
			ints = new int[0];
			section = Config.inMemory();
			return this;
		}
	}

	@Test
	public void clearedValuesAreReadAsTheirCondition() {
		Config serialized = serialize(new Cleared().clear());
		assertTrue(serialized.isEmpty(), serialized.toString());

		Cleared read = deserializer().deserializeFields(serialized, Cleared::new);
		assertNull(read.nick);
		assertEquals(List.of(), read.tags);
		assertInstanceOf(ArrayList.class, read.tags);
		assertEquals("", read.motd);
		assertEquals(Set.of(), read.set);
		assertEquals(Map.of(), read.map);
		assertArrayEquals(new String[0], read.array);
		assertArrayEquals(new int[0], read.ints);
		assertTrue(read.section.isEmpty());
	}

	static class WithOptional {
		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		Optional<String> optional = Optional.of("o");
	}

	@Test
	public void anEmptyOptionalIsReadEmpty() {
		assertEquals(Optional.empty(), deserializer().deserializeFields(Config.inMemory(), WithOptional::new).optional);
	}

	static class WithCharSequence {
		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		CharSequence text = new StringBuilder("t");
	}

	@Test
	public void anEmptyCharSequenceIsReadAsAnEmptyString() {
		assertEquals("", deserializer().deserializeFields(Config.inMemory(), WithCharSequence::new).text);
	}

	@Test
	public void valuesThatAreWrittenStillRoundTrip() {
		Config serialized = serialize(new Cleared());

		Cleared read = deserializer().deserializeFields(serialized, Cleared::new);
		assertEquals("anon", read.nick);
		assertEquals(List.of("default"), read.tags);
		assertEquals("hello", read.motd);
		assertEquals(Set.of("x"), read.set);
		assertEquals(Map.of("a", 1), read.map);
		assertArrayEquals(new String[] { "a" }, read.array);
		assertArrayEquals(new int[] { 1 }, read.ints);
		assertEquals("v", read.section.get("k"));
	}

	// ---- CUSTOM keeps the current value ----

	static class Custom {
		@SerdeSkipSerializingIf(value = SkipSerIf.CUSTOM, customCheck = "isDefaultPort")
		int port = 25565;

		boolean isDefaultPort(int value) {
			return value == 25565;
		}
	}

	@Test
	public void customKeepsTheCurrentValue() {
		Config serialized = serialize(new Custom());
		assertTrue(serialized.isEmpty(), serialized.toString());

		assertEquals(25565, deserializer().deserializeFields(serialized, Custom::new).port);
		Custom current = new Custom();
		current.port = 42;
		deserializer().deserializeFields(serialized, current);
		assertEquals(42, current.port);
	}

	// ---- combined conditions: IS_EMPTY, then IS_NULL, then the current value ----

	static class Section {
		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		List<String> tags = new ArrayList<>(List.of("default"));

		Section() {}

		Section(List<String> tags) {
			this.tags = new ArrayList<>(tags);
		}
	}

	static class Combined {
		@SerdeSkipSerializingIf({ SkipSerIf.IS_NULL, SkipSerIf.IS_EMPTY })
		List<String> list = new ArrayList<>(List.of("default"));

		@SerdeSkipSerializingIf({ SkipSerIf.IS_NULL, SkipSerIf.IS_EMPTY })
		Section section = new Section(List.of("current"));

		@SerdeSkipSerializingIf(SkipSerIf.IS_NULL)
		Section nullable = new Section();

		@SerdeSkip(SkipIf.IS_EMPTY)
		@SerdeSkipSerializingIf(value = SkipSerIf.CUSTOM, customCheck = "isDefault")
		Section custom = new Section();

		boolean isDefault(Section value) {
			return value != null && value.tags.equals(List.of("default"));
		}
	}

	@Test
	public void combinedConditionsFollowTheirPrecedence() {
		Combined read = deserializer().deserializeFields(Config.inMemory(), Combined::new);
		// IS_EMPTY first: the list is read empty, not null.
		assertEquals(List.of(), read.list);
		// IS_EMPTY without an empty value for a plain object keeps the current value, even with IS_NULL.
		assertEquals(List.of("current"), read.section.tags);
		// IS_NULL alone reads null.
		assertNull(read.nullable);
		// No empty value and no IS_NULL: the current value is kept.
		assertEquals(List.of("default"), read.custom.tags);
	}

	static class EmptyObject {
		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		Section section = new Section(List.of("current"));
	}

	@Test
	public void anEmptyValueThatCannotBeBuiltKeepsTheCurrentValue() {
		EmptyObject read = deserializer().deserializeFields(Config.inMemory(), EmptyObject::new);
		assertEquals(List.of("current"), read.section.tags);
	}

	static class MultiBound<T extends CharSequence & Comparable<T>> {
		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		T text;
	}

	@Test
	public void anEmptyValueOfATypeVariableWithSeveralBoundsKeepsTheCurrentValue() {
		MultiBound<StringBuilder> read = new MultiBound<>();
		read.text = new StringBuilder("current");
		deserializer().deserializeFields(Config.inMemory(), read);
		assertEquals("current", read.text.toString());
	}

	static class MultiBoundArray<T extends CharSequence & Comparable<T>> {
		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		T[] items;
	}

	@Test
	public void anEmptyValueOfASeveralBoundsArrayKeepsTheCurrentValue() {
		MultiBoundArray<StringBuilder> read = new MultiBoundArray<>();
		read.items = new StringBuilder[] { new StringBuilder("current") };
		deserializer().deserializeFields(Config.inMemory(), read);
		assertEquals("current", read.items[0].toString());
	}

	// ---- what does not change ----

	static class PrimitiveIsNull {
		@SerdeSkipSerializingIf(SkipSerIf.IS_NULL)
		int count = 3;
	}

	@Test
	public void aPrimitiveIsNeverSkippedAsNullSoItsMissingKeyStillFails() {
		Config serialized = serialize(new PrimitiveIsNull());
		assertEquals(3, (int)serialized.<Integer>get("count"));
		assertThrows(SerdeException.class, () -> deserializer().deserializeFields(Config.inMemory(), PrimitiveIsNull::new));
	}

	static class PrimitiveIsEmpty {
		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		int count = 3;
	}

	@Test
	public void aPrimitiveIsNeverSkippedAsEmptySoItsMissingKeyStillFails() {
		Config serialized = serialize(new PrimitiveIsEmpty());
		assertEquals(3, (int)serialized.<Integer>get("count"));

		SerdeException e = assertThrows(SerdeException.class,
				() -> deserializer().deserializeFields(Config.inMemory(), PrimitiveIsEmpty::new));
		assertTrue(e.getMessage().contains("Missing configuration entry [count]"), e.getMessage());
		assertTrue(e.getMessage().contains("PrimitiveIsEmpty.count"), e.getMessage());
	}

	static class BoxedNumberIsEmpty {
		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		Integer count = 3;
	}

	@Test
	public void aBoxedNumberIsNeverSkippedAsEmptySoItsMissingKeyStillFails() {
		Config serialized = serialize(new BoxedNumberIsEmpty());
		assertEquals(3, (int)serialized.<Integer>get("count"));

		SerdeException e = assertThrows(SerdeException.class,
				() -> deserializer().deserializeFields(Config.inMemory(), BoxedNumberIsEmpty::new));
		assertTrue(e.getMessage().contains("Missing configuration entry [count]"), e.getMessage());
		assertTrue(e.getMessage().contains("BoxedNumberIsEmpty.count"), e.getMessage());
	}

	static class Always {
		@SerdeSkipSerializingIf
		String name = "n";
	}

	static class Ordinary {
		String name = "n";
	}

	@Test
	public void anUnconditionalSkipAndAnOrdinaryFieldStillRequireTheirKey() {
		SerdeException always = assertThrows(SerdeException.class,
				() -> deserializer().deserializeFields(Config.inMemory(), Always::new));
		assertTrue(always.getMessage().contains("Missing configuration entry"), always.getMessage());
		SerdeException ordinary = assertThrows(SerdeException.class,
				() -> deserializer().deserializeFields(Config.inMemory(), Ordinary::new));
		assertTrue(ordinary.getMessage().contains("Missing configuration entry"), ordinary.getMessage());
	}

	static class WithDefault {
		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		@SerdeDefault(provider = "provided", phase = SerdePhase.DESERIALIZING)
		List<String> tags = new ArrayList<>(List.of("current"));

		List<String> provided() {
			return List.of("provided");
		}
	}

	static class WithSkipDeserializing {
		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		@SerdeSkipDeserializingIf(SkipDeIf.IS_MISSING)
		List<String> tags = new ArrayList<>(List.of("current"));
	}

	@Test
	public void aDefaultForAMissingKeyAndADeserializationSkipKeepPriority() {
		assertEquals(List.of("provided"), deserializer().deserializeFields(Config.inMemory(), WithDefault::new).tags);
		assertEquals(List.of("current"), deserializer().deserializeFields(Config.inMemory(), WithSkipDeserializing::new).tags);
	}

	// ---- @SerdeSkip and @SerdeConfig ----

	static class OtherAnnotations {
		@SerdeSkip(SkipIf.IS_EMPTY)
		List<String> skipEmpty = new ArrayList<>(List.of("default"));

		@SerdeSkip(SkipIf.IS_NULL)
		String skipNull = "default";

		@SerdeConfig(skipSerializingIf = @SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY))
		List<String> configSkipSerializing = new ArrayList<>(List.of("default"));

		@SerdeConfig(skip = @SerdeSkip(SkipIf.IS_NULL))
		String configSkip = "default";
	}

	@Test
	public void serdeSkipAndSerdeConfigSkipsAreReadAsTheirCondition() {
		OtherAnnotations cleared = new OtherAnnotations();
		cleared.skipEmpty.clear();
		cleared.skipNull = null;
		cleared.configSkipSerializing.clear();
		cleared.configSkip = null;
		Config serialized = serialize(cleared);
		assertTrue(serialized.isEmpty(), serialized.toString());

		OtherAnnotations read = deserializer().deserializeFields(serialized, OtherAnnotations::new);
		assertEquals(List.of(), read.skipEmpty);
		assertNull(read.skipNull);
		assertEquals(List.of(), read.configSkipSerializing);
		assertNull(read.configSkip);
	}

	static class AlwaysSkipped {
		@SerdeSkip(SkipIf.ALWAYS)
		String name = "current";

		@SerdeConfig(skip = @SerdeSkip(SkipIf.ALWAYS))
		String other = "current";
	}

	@Test
	public void anAlwaysSkipLeavesTheCurrentValuesOfItsMissingKeys() {
		Config serialized = serialize(new AlwaysSkipped());
		assertTrue(serialized.isEmpty(), serialized.toString());

		AlwaysSkipped current = new AlwaysSkipped();
		current.name = "kept";
		current.other = "kept";
		deserializer().deserializeFields(serialized, current);
		assertEquals("kept", current.name);
		assertEquals("kept", current.other);
	}

	// ---- nesting ----

	static class Nested {
		Section section = new Section();
		List<Section> list = new ArrayList<>(List.of(new Section()));
		Map<String, Section> map = new LinkedHashMap<>(Map.of("a", new Section()));
		List<List<Section>> listOfLists = new ArrayList<>(List.of(new ArrayList<>(List.of(new Section()))));
		Map<String, List<Section>> mapOfLists = new LinkedHashMap<>(Map.of("a", new ArrayList<>(List.of(new Section()))));
		List<? extends Section> wildcard = new ArrayList<>(List.of(new Section()));

		Nested clear() {
			section.tags.clear();
			list.get(0).tags.clear();
			map.get("a").tags.clear();
			listOfLists.get(0).get(0).tags.clear();
			mapOfLists.get("a").get(0).tags.clear();
			wildcard.get(0).tags.clear();
			return this;
		}
	}

	@Test
	public void nestedSectionsAreReadAsTheirCondition() {
		Nested read = deserializer().deserializeFields(serialize(new Nested().clear()), Nested::new);
		assertEquals(List.of(), read.section.tags);
		assertEquals(List.of(), read.list.get(0).tags);
		assertEquals(List.of(), read.map.get("a").tags);
		assertEquals(List.of(), read.listOfLists.get(0).get(0).tags);
		assertEquals(List.of(), read.mapOfLists.get("a").get(0).tags);
		assertEquals(List.of(), read.wildcard.get(0).tags);
	}

	// ---- records ----

	record Server(
		String name,
		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY) List<String> tags,
		@SerdeSkipSerializingIf(SkipSerIf.IS_NULL) String nick
	) {
	}

	static class Servers {
		List<Server> servers = new ArrayList<>();
	}

	@Test
	public void recordComponentsAreReadAsTheirCondition() {
		Config serialized = serialize(new Server("main", List.of(), null));
		assertEquals(Set.of("name"), serialized.valueMap().keySet());

		Server read = deserializer().deserializeToRecord(serialized, Server.class);
		assertEquals(new Server("main", List.of(), null), read);

		Servers servers = new Servers();
		servers.servers.add(new Server("a", List.of(), null));
		servers.servers.add(new Server("b", List.of("t"), "n"));
		Servers readServers = deserializer().deserializeFields(serialize(servers), Servers::new);
		assertEquals(servers.servers, readServers.servers);
	}

	record CustomServer(
		String name,
		@SerdeSkipSerializingIf(value = SkipSerIf.CUSTOM, customCheck = "isDefaultPort") int port
	) {
		boolean isDefaultPort(int value) {
			return value == 25565;
		}
	}

	record ObjectServer(String name, @SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY) Section section) {
	}

	@Test
	public void aRecordComponentWithoutAnImpliedValueFailsWithItsName() {
		Config serialized = serialize(new CustomServer("main", 25565));
		assertEquals(Set.of("name"), serialized.valueMap().keySet());
		SerdeException custom = assertThrows(SerdeException.class,
				() -> deserializer().deserializeToRecord(serialized, CustomServer.class));
		assertTrue(custom.getMessage().contains("component `port` is skipped on save"), custom.getMessage());
		assertTrue(custom.getMessage().contains("no current value to keep"), custom.getMessage());

		Config onlyName = Config.inMemory();
		onlyName.set("name", "main");
		SerdeException object = assertThrows(SerdeException.class,
				() -> deserializer().deserializeToRecord(onlyName, ObjectServer.class));
		assertTrue(object.getMessage().contains("component `section` is skipped on save"), object.getMessage());
	}

	record Plain(String name, String other) {
	}

	@Test
	public void aRecordStillListsItsOrdinaryMissingComponents() {
		SerdeException e = assertThrows(SerdeException.class,
				() -> deserializer().deserializeToRecord(Config.inMemory(), Plain.class));
		assertTrue(e.getMessage().contains("name, other"), e.getMessage());
	}

	record Listed(@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY) List<String> tags, String name) {
	}

	@Test
	public void aRecordDoesNotListAComponentItsConditionImplies() {
		SerdeException e = assertThrows(SerdeException.class,
				() -> deserializer().deserializeToRecord(Config.inMemory(), Listed.class));
		assertTrue(e.getMessage().contains("missing: name"), e.getMessage());
		assertFalse(e.getMessage().contains("tags"), e.getMessage());
		assertFalse(e.getMessage().contains("skipped on save"), e.getMessage());
	}

	// ---- a CUSTOM @SerdeSkip is never called with a missing key ----

	static class SkipCustom {
		@SerdeSkip(value = SkipIf.CUSTOM, customCheck = "isDefaultPort")
		int port = 25565;

		@SerdeConfig(skip = @SerdeSkip(value = SkipIf.CUSTOM, customCheck = "isDefaultName"))
		String name = "main";

		boolean isDefaultPort(int value) {
			return value == 25565;
		}

		boolean isDefaultName(String value) {
			return value.equals("main");
		}
	}

	@Test
	public void aCustomSerdeSkipKeepsTheCurrentValueOfAMissingKey() {
		Config serialized = serialize(new SkipCustom());
		assertTrue(serialized.isEmpty(), serialized.toString());

		SkipCustom current = new SkipCustom();
		current.port = 42;
		current.name = "other";
		deserializer().deserializeFields(serialized, current);
		assertEquals(42, current.port);
		assertEquals("other", current.name);
	}

	// ---- an empty value the deserializer cannot build keeps the current value ----

	enum Color { RED, GREEN }

	static class Unbuildable {
		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		java.util.EnumSet<Color> colors = java.util.EnumSet.of(Color.RED);

		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		java.util.EnumMap<Color, String> names = new java.util.EnumMap<>(Map.of(Color.GREEN, "g"));
	}

	@Test
	public void anEmptyValueTheDeserializerCannotBuildKeepsTheCurrentValue() {
		Unbuildable read = deserializer().deserializeFields(Config.inMemory(), Unbuildable::new);
		assertEquals(java.util.EnumSet.of(Color.RED), read.colors);
		assertEquals(Map.of(Color.GREEN, "g"), read.names);
	}

	public static final class Bag {
		private final List<String> items;

		Bag(List<String> items) {
			this.items = items;
		}

		public boolean isEmpty() {
			return items.isEmpty();
		}
	}

	static class EmptyableClass {
		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		Bag bag = new Bag(List.of("current"));
	}

	@Test
	public void aClassThatDeclaresIsEmptyIsSkippedWhenEmptyAndKeepsItsCurrentValue() {
		EmptyableClass cleared = new EmptyableClass();
		cleared.bag = new Bag(List.of());
		Config serialized = serialize(cleared);
		assertTrue(serialized.isEmpty(), serialized.toString());

		EmptyableClass read = deserializer().deserializeFields(serialized, EmptyableClass::new);
		assertEquals(List.of("current"), read.bag.items);
	}

	public static final class NotTheIsEmptyOfUtil {
		public int isEmpty() {
			return 0;
		}
	}

	static class NonBooleanIsEmpty {
		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		NotTheIsEmptyOfUtil value = new NotTheIsEmptyOfUtil();
	}

	@Test
	public void anIsEmptyThatUtilDoesNotCallCannotBeSkippedSoItsMissingKeyStillFails() {
		Config serialized = serialize(new NonBooleanIsEmpty());
		assertTrue(serialized.contains("value"), serialized.toString());

		SerdeException e = assertThrows(SerdeException.class,
				() -> deserializer().deserializeFields(Config.inMemory(), NonBooleanIsEmpty::new));
		assertTrue(e.getMessage().contains("Missing configuration entry [value]"), e.getMessage());
	}

	static class WithBuffer {
		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		java.nio.ByteBuffer buffer = java.nio.ByteBuffer.wrap(new byte[] { 1 });
	}

	@Test
	public void anEmptyBufferIsSkippedAndItsMissingKeyKeepsTheCurrentValue() {
		WithBuffer cleared = new WithBuffer();
		cleared.buffer = java.nio.ByteBuffer.wrap(new byte[0]);
		Config serialized = serialize(cleared);
		assertTrue(serialized.isEmpty(), serialized.toString());

		WithBuffer read = deserializer().deserializeFields(serialized, WithBuffer::new);
		assertEquals(1, read.buffer.remaining());
	}

	// ---- errors name the key ----

	record KeyedServer(
		String name,
		@re.neotamia.nightconfig.core.serde.annotations.SerdeKey("server-port")
		@SerdeSkipSerializingIf(value = SkipSerIf.CUSTOM, customCheck = "isDefaultPort") int port
	) {
		boolean isDefaultPort(int value) {
			return value == 25565;
		}
	}

	@Test
	public void aRecordErrorNamesTheComponentByItsKey() {
		Config onlyName = Config.inMemory();
		onlyName.set("name", "main");
		SerdeException e = assertThrows(SerdeException.class,
				() -> deserializer().deserializeToRecord(onlyName, KeyedServer.class));
		assertTrue(e.getMessage().contains("missing: server-port"), e.getMessage());
		assertTrue(e.getMessage().contains("component `server-port` is skipped on save"), e.getMessage());
	}

	static class AssertedImplied {
		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		@re.neotamia.nightconfig.core.serde.annotations.SerdeAssert(
			re.neotamia.nightconfig.core.serde.annotations.SerdeAssert.AssertThat.NOT_EMPTY)
		String motd = "hello";
	}

	@Test
	public void anAssertionFailingOnAnImpliedValueSaysTheKeyWasMissing() {
		SerdeAssertException e = assertThrows(SerdeAssertException.class,
				() -> deserializer().deserializeFields(Config.inMemory(), AssertedImplied::new));
		assertTrue(e.getMessage().contains("missing key"), e.getMessage());
	}

	static class AssertedDefault {
		@SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
		@SerdeDefault(provider = "empty", phase = SerdePhase.DESERIALIZING)
		@re.neotamia.nightconfig.core.serde.annotations.SerdeAssert(
			re.neotamia.nightconfig.core.serde.annotations.SerdeAssert.AssertThat.NOT_EMPTY)
		List<String> tags = new ArrayList<>(List.of("current"));

		List<String> empty() {
			return new ArrayList<>();
		}
	}

	@Test
	public void anAssertionFailingOnADefaultDoesNotBlameTheMissingKey() {
		SerdeAssertException e = assertThrows(SerdeAssertException.class,
				() -> deserializer().deserializeFields(Config.inMemory(), AssertedDefault::new));
		assertTrue(e.getMessage().contains("invalid value"), e.getMessage());
		assertFalse(e.getMessage().contains("missing key"), e.getMessage());
	}
}
