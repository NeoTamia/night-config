package re.neotamia.nightconfig.core.serde;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.AllReadSkipped;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.AssertThenConstraint;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Backup;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.BadAllowed;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.BadDecimal;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.BadInterval;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.BadLength;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.BadPattern;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.BadRange;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.BadShape;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.BadType;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.BoxAdapter;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ConstraintThenAssert;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ConstraintThenNestedAssert;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.CountingDefault;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.CustomSkip;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Derived;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.DurationAdapter;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Holder;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.HolderOfBad;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Limits;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ParentOfAllReadSkipped;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ParentOfAllWriteSkipped;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Plain;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Point;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ReadSkips;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ServerConfig;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Shape;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.SharedBaseFirst;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.SharedSkip;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.SharedSubFirst;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.SkipIfEmptyMinTwo;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.UnreportableThenAssert;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ViewA1;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ViewA2;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ViewA2List;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ViewA4;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.WithBadWriteDefault;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.WithBox;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.WithDefault;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.WithDefaultSection;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.WithDuration;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.WithLists;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.WithSkip;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Chain;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ConcreteBase;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ConstrainedSubtype;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Counter;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Node3;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.OptionalAdapter;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.OptionalAlone;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.OptionalWithSibling;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.SubtypeAlone;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.SubtypeWithSibling;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.WithTransient;

import java.lang.reflect.Type;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The constraints checked by the default engine, in both directions (contract constraints-api
 * § 8, C1 to C7; research R8, R8b, R12, R20, R21).
 */
class DefaultEngineConstraintTest {

    private final ObjectSerializer serializer = ObjectSerializer.standard();
    private final ObjectDeserializer deserializer = ObjectDeserializer.standard();

    // ---- helpers ----

    private Config valid() {
        return serializer.serializeFields(new ServerConfig(), Config::inMemory);
    }

    private static Config section(Object... keysAndValues) {
        Config config = Config.inMemory();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            config.set((String)keysAndValues[i], keysAndValues[i + 1]);
        }
        return config;
    }

    private static List<List<Object>> paths(SerdeConstraintException error) {
        List<List<Object>> paths = new ArrayList<>();
        for (ConstraintViolation violation : error.getViolations()) {
            paths.add(violation.path());
        }
        return paths;
    }

    private static SerdeConstraintException assertViolations(Runnable conversion,
                                                             List<?>... expectedPaths) {
        SerdeConstraintException error = assertThrows(SerdeConstraintException.class,
            conversion::run);
        assertEquals(List.of(expectedPaths), paths(error), error::getMessage);
        return error;
    }

    private SerdeConstraintException readError(Config config) {
        return assertThrows(SerdeConstraintException.class,
            () -> deserializer.deserializeFields(config, ServerConfig::new));
    }

    private static Map<String, Object> entries(UnmodifiableConfig config) {
        Map<String, Object> map = new HashMap<>();
        for (UnmodifiableConfig.Entry entry : config.entrySet()) {
            map.put(entry.getKey(), entry.getRawValue());
        }
        return map;
    }

    // ---- read: one violation of each kind (US1-1 to US1-6) ----

    @Test
    void aReadReportsAValueBelowTheMinimum() {
        Config config = valid();
        config.set("port", 0);
        SerdeConstraintException error = readError(config);

        assertEquals(List.of(List.of("port")), paths(error));
        ConstraintViolation violation = error.getViolations().get(0);
        assertEquals("port: must be at least 1, found 0", violation.message());
        assertEquals(0, violation.value());
        assertInstanceOf(FieldConstraints.Minimum.class, violation.constraint());
        assertEquals("port", violation.field().getName());
        assertEquals(List.of("port"), error.getConfigPath());
    }

    @Test
    void aReadReportsADecimalOnAnExclusiveBound() {
        Config config = valid();
        config.set("ratio", 0.0);
        assertEquals("ratio: must be greater than 0, found 0.0",
            readError(config).getViolations().get(0).message());
    }

    @Test
    void aReadReportsATextTooLongAPatternAndAnAllowedValue() {
        Config config = valid();
        config.set("name", "Abcdefghijklmnopq");
        config.set("mode", "hardcore");
        SerdeConstraintException error = readError(config);

        assertEquals(List.of(List.of("name"), List.of("name"), List.of("mode")), paths(error));
        assertInstanceOf(FieldConstraints.Length.class, error.getViolations().get(0).constraint());
        assertInstanceOf(FieldConstraints.Pattern.class, error.getViolations().get(1).constraint());
        assertEquals("mode: must be one of \"survival\", \"creative\", found \"hardcore\"",
            error.getViolations().get(2).message());
    }

    @Test
    void aReadReportsTheSizeOfAListAMapAndAnArray() {
        Config config = valid();
        config.set("servers", List.of());
        Config weights = section("a", 1, "b", 2, "c", 3, "d", 4);
        config.set("weights", weights);
        config.set("tags", List.of());
        SerdeConstraintException error = readError(config);

        assertEquals(List.of(List.of("servers"), List.of("weights"), List.of("tags")),
            paths(error));
        assertEquals("weights: must have at most 3 entries, found 4 entries",
            error.getViolations().get(1).message());
    }

    @Test
    void aReadReportsEveryViolationAtOnceAtThreeDepths() {
        Config config = valid();
        config.set("port", 0);
        config.set("limits", section("players", 101));
        config.set("backups", List.of(section("port", 1), section("port", 0)));

        SerdeConstraintException error = readError(config);
        assertEquals(List.of(List.of("port"), List.of("limits", "players"),
            List.of("backups", 1, "port")), paths(error));
        assertEquals("backups[1].port: must be at least 1, found 0",
            error.getViolations().get(2).message());
        assertTrue(error.getMessage().startsWith("3 constraint violations:\n  - port: "),
            error.getMessage());
    }

    @Test
    void aReadChecksTheDefaultValue() {
        SerdeConstraintException error = assertThrows(SerdeConstraintException.class,
            () -> deserializer.deserializeFields(section("name", "x"), WithDefault::new));
        assertEquals(List.of(List.of("slots")), paths(error));
        assertEquals(500, error.getViolations().get(0).value());
    }

    @Test
    void aReadChecksTheComponentsOfARecord() {
        SerdeConstraintException error = assertThrows(SerdeConstraintException.class,
            () -> deserializer.deserializeToRecord(section("x", -1, "y", 10), Point.class));
        assertEquals(List.of(List.of("x"), List.of("y")), paths(error));
        assertDoesNotThrow(
            () -> deserializer.deserializeToRecord(section("x", 0, "y", 9), Point.class));
    }

    @Test
    void aNullValueIsNotReported() {
        Config config = valid();
        config.set("name", null);
        config.set("servers", null);
        ServerConfig read = deserializer.deserializeFields(config, ServerConfig::new);
        assertEquals(null, read.name);

        ServerConfig nulls = new ServerConfig();
        nulls.name = null;
        nulls.mode = null;
        nulls.tags = null;
        assertDoesNotThrow(() -> serializer.serializeFields(nulls, Config::inMemory));
    }

    @Test
    void aFieldOfASuperclassIsChecked() {
        assertViolations(() -> deserializer.deserializeFields(section("level", 11, "own", "o"),
            Derived::new), List.of("level"));
        Derived derived = new Derived();
        derived.level = 11;
        assertViolations(() -> serializer.serializeFields(derived, Config::inMemory),
            List.of("level"));
    }

    // ---- write ----

    @Test
    void aWriteRefusesTheSameObjectAndLeavesTheDestinationEmpty() {
        ServerConfig server = new ServerConfig();
        server.port = 70000;
        server.limits.players = 101;
        server.backups.get(1).port = 0;
        Config destination = Config.inMemory();

        SerdeConstraintException error = assertViolations(
            () -> serializer.serializeFields(server, destination), List.of("port"),
            List.of("limits", "players"), List.of("backups", 1, "port"));
        assertEquals("port: must be at most 65535, found 70000",
            error.getViolations().get(0).message());
        assertTrue(destination.isEmpty());
    }

    @Test
    void aWriteIntoAnExistingConfigurationLeavesItsEntriesAndComments() {
        CommentedConfig destination = CommentedConfig.inMemory();
        destination.set("port", 80);
        destination.setComment("port", "the port");
        destination.set("kept", "yes");
        destination.set("list", List.of(1, 2));
        CommentedConfig nested = CommentedConfig.inMemory();
        nested.set("a", 1);
        nested.setComment("a", "nested comment");
        destination.set("limits", nested);
        CommentLayout layout = destination.getCommentLayout();
        layout.setBlankLinesBefore("kept", 2);
        layout.setComment("kept", CommentTarget.VALUE, CommentPosition.INLINE, "inline");
        layout.setComment("port", CommentTarget.KEY, CommentPosition.AFTER, "after the key");
        layout.getOrCreateListComments("list").setAbove(0, "first item");
        layout.getOrCreateListComments("list").setInline(1, "second item");
        layout.setFooterComment("the footer");
        layout.setBlankLinesBeforeFooter(3);
        Map<String, Object> before = entries(destination);

        ServerConfig server = new ServerConfig();
        server.backups.get(0).port = 0;
        assertViolations(() -> serializer.serializeFields(server, destination),
            List.of("backups", 0, "port"));

        assertEquals(before, entries(destination));
        assertEquals(List.of("port", "kept", "list", "limits"),
            new ArrayList<>(destination.valueMap().keySet()));
        assertSame(nested, destination.get("limits"));
        assertEquals("nested comment", nested.getComment("a"));
        assertEquals("the port", destination.getComment("port"));
        CommentLayout after = destination.getCommentLayout();
        assertEquals(2, after.getBlankLinesBefore("kept"));
        assertEquals("inline", after.getComment("kept", CommentTarget.VALUE,
            CommentPosition.INLINE));
        assertEquals("after the key", after.getComment("port", CommentTarget.KEY,
            CommentPosition.AFTER));
        assertEquals("first item", after.getListComments("list").getAbove(0));
        assertEquals("second item", after.getListComments("list").getInline(1));
        assertEquals("the footer", after.getFooterComment());
        assertEquals(3, after.getBlankLinesBeforeFooter());
    }

    @Test
    void aWriteChecksTheSerializingDefaultInPlaceOfTheEmptyText() {
        Config written = serializer.serializeFields(new WithDefault(), Config::inMemory);
        assertEquals("named", written.get("name"));

        SerdeConstraintException error = assertViolations(
            () -> serializer.serializeFields(new WithBadWriteDefault(), Config::inMemory),
            List.of("name"));
        assertEquals("too long", error.getViolations().get(0).value());
    }

    @Test
    void aWriteDefaultProviderIsCalledOnceAndItsValueIsChecked() {
        CountingDefault model = new CountingDefault();
        Config first = serializer.serializeFields(model, Config::inMemory);
        assertEquals(1, model.calls);
        assertEquals(1, (int)first.getInt("value"));

        SerdeConstraintException error = assertViolations(
            () -> serializer.serializeFields(model, Config::inMemory), List.of("value"));
        assertEquals(2, model.calls);
        assertEquals(70000, error.getViolations().get(0).value());
    }

    @Test
    void aCustomSkipPredicateIsEvaluatedOnce() {
        CustomSkip writes = new CustomSkip();
        writes.answers = new boolean[] {false, true};
        assertViolations(() -> serializer.serializeFields(writes, Config::inMemory),
            List.of("port"));
        assertEquals(1, writes.calls);

        CustomSkip skips = new CustomSkip();
        skips.answers = new boolean[] {true, false};
        Config written = serializer.serializeFields(skips, Config::inMemory);
        assertEquals(1, skips.calls);
        assertFalse(written.contains("port"));
    }

    @Test
    void aNestedAssertionAfterAViolationRaisesTheViolationNotTheWrapper() {
        CommentedConfig destination = CommentedConfig.inMemory();
        destination.set("kept", 1);
        destination.setComment("kept", "c");

        SerdeConstraintException error = assertThrows(SerdeConstraintException.class,
            () -> serializer.serializeFields(new ConstraintThenNestedAssert(), destination));
        assertEquals(List.of(List.of("port")), paths(error));
        assertEquals(Map.of("kept", 1), entries(destination));
        assertEquals("c", destination.getComment("kept"));
    }

    @Test
    void aSectionGivenByADefaultProviderIsLocated() {
        assertViolations(
            () -> serializer.serializeFields(new WithDefaultSection(), Config::inMemory),
            List.of("limits", "players"));
    }

    // ---- skips (C3) ----

    @Test
    void aFieldSkippedAlwaysIsNeverReported() {
        WithSkip model = new WithSkip();
        Config written = serializer.serializeFields(model, Config::inMemory);
        assertFalse(written.contains("always"));
        assertFalse(written.contains("tags"));

        assertViolations(() -> serializer.serializeFields(new SkipIfEmptyMinTwo(),
            Config::inMemory), List.of("tags"));
    }

    @Test
    void aFieldSkippedOnReadOnlyIsCheckedOnWrite() {
        WithSkip model = new WithSkip();
        model.readSkipped = 0;
        assertViolations(() -> serializer.serializeFields(model, Config::inMemory),
            List.of("readSkipped"));
        // skipped on read, so not checked
        assertDoesNotThrow(() -> deserializer.deserializeFields(section("other", 2,
            "readSkipped", 0, "always", 0), WithSkip::new));
    }

    @Test
    void anAbsentKeySkippedOnWriteIsNotReportedOnReadAndAPresentOneIs() {
        WithSkip read = deserializer.deserializeFields(section("other", 2), WithSkip::new);
        assertEquals(List.of(), read.tags);

        assertViolations(() -> deserializer.deserializeFields(section("other", 2,
            "tags", List.of()), WithSkip::new), List.of("tags"));
    }

    @Test
    void theReadSkipsOfASectionThatHasAConvertedFieldAreNotReported() {
        ReadSkips read = deserializer.deserializeFields(section("other", 2, "custom", 5),
            ReadSkips::new);
        assertEquals(0, read.port);
        assertEquals(0, read.custom);
    }

    @Test
    void aSectionWhoseFieldsAreAllSkippedOnWriteIsNotChecked() {
        ParentOfAllWriteSkipped model = new ParentOfAllWriteSkipped();
        assertDoesNotThrow(() -> serializer.serializeFields(model, Config::inMemory));
        assertEquals(1, model.section.calls);
    }

    @Test
    void aSectionWhoseFieldsAreAllSkippedOnReadIsCheckedNotLocated() {
        SerdeConstraintException error = assertThrows(SerdeConstraintException.class,
            () -> deserializer.deserializeFields(section("section", Config.inMemory()),
                ParentOfAllReadSkipped::new));
        assertEquals(List.of(List.of()), paths(error));
        assertEquals("port of " + AllReadSkipped.class.getName()
            + " (not located): must be at least 1, found 0",
            error.getViolations().get(0).message());
    }

    @Test
    void anInstanceSharedBySkippedAndWrittenFieldsIsReportedOnce() {
        SharedSkip model = new SharedSkip();
        model.shown = model.hidden = new Backup(0);
        assertViolations(() -> serializer.serializeFields(model, Config::inMemory),
            List.of("shown", "port"));
    }

    // ---- restore (C7) ----

    @Test
    void aRefusedReadIntoAnExistingObjectLeavesItAsBefore() {
        ServerConfig existing = new ServerConfig();
        Limits limits = existing.limits;
        List<Backup> backups = existing.backups;
        Config config = valid();
        config.set("port", 0);
        config.set("limits", section("players", 101));
        config.set("backups", List.of(section("port", 0)));

        assertThrows(SerdeConstraintException.class,
            () -> deserializer.deserializeFields(config, existing));
        assertEquals(25565, existing.port);
        assertSame(limits, existing.limits);
        assertEquals(10, existing.limits.players);
        assertSame(backups, existing.backups);
        assertEquals(2, existing.backups.size());
    }

    @Test
    void aReadWithATypeErrorKeepsTheCurrentBehavior() {
        Config config = valid();
        config.set("limits", "not a section");
        SerdeException error = assertThrows(SerdeException.class,
            () -> deserializer.deserializeFields(config, new ServerConfig()));
        assertFalse(error instanceof SerdeConstraintException);
    }

    // ---- order on write (C5, R20) ----

    @Test
    void aViolationBeforeAFailedAssertionIsRaisedAsAViolation() {
        assertViolations(() -> serializer.serializeFields(new ConstraintThenAssert(),
            Config::inMemory), List.of("port"));
        assertThrows(SerdeAssertException.class,
            () -> serializer.serializeFields(new AssertThenConstraint(), Config::inMemory));
    }

    // ---- every entry point (R12) ----

    @Test
    void everyEntryPointOfTheSerializerChecks() {
        Backup backup = new Backup(0);
        Config destination = Config.inMemory();
        assertViolations(() -> serializer.serialize(backup, Config::inMemory), List.of("port"));
        assertViolations(() -> serializer.serializeFields(backup, Config::inMemory),
            List.of("port"));
        assertViolations(() -> serializer.serializeFields(backup, destination), List.of("port"));
        assertViolations(() -> serializer.serialize(List.of(new Backup(1), backup),
            Config::inMemory), List.of(1, "port"));
    }

    @Test
    void everyEntryPointOfTheDeserializerChecks() throws Exception {
        Config bad = section("port", 0);
        assertViolations(() -> deserializer.deserializeFields(bad, new Backup()),
            List.of("port"));
        assertViolations(() -> deserializer.deserializeFields(bad, Backup::new),
            List.of("port"));
        assertViolations(() -> deserializer.deserialize(bad, Backup.class), List.of("port"));
        Type listOfBackups = ServerConfig.class.getField("backups").getGenericType();
        List<Config> list = List.of(section("port", 1), bad);
        assertViolations(() -> deserializer.deserialize(list, listOfBackups),
            List.of(1, "port"));
        assertViolations(() -> deserializer.deserializeToCollection(list, ArrayList.class,
            Backup.class), List.of(1, "port"));
        assertViolations(() -> deserializer.deserializeToMap(section("a", bad), HashMap.class,
            Backup.class), List.of("a", "port"));
        assertViolations(() -> deserializer.deserializeToRecord(section("x", -1, "y", 1),
            Point.class), List.of("x"));
    }

    @Test
    void theTypedAccessOfAContextChecks() {
        SerdeContext context = new SerdeContext(ObjectSerializer.standard(),
            ObjectDeserializer.standard());
        assertViolations(() -> context.serialize(new Backup(0)), List.of("port"));
        assertViolations(() -> context.deserialize(section("port", 0), Backup.class),
            List.of("port"));
    }

    // ---- not located (R21) ----

    @Test
    void aSectionConvertedByAnAdapterIsCheckedNotLocated() {
        ObjectSerializer boxSerializer = ObjectSerializer.builder().build();
        boxSerializer.registerTypeAdapter(new BoxAdapter());
        ObjectDeserializer boxDeserializer = ObjectDeserializer.builder().build();
        boxDeserializer.registerTypeAdapter(new BoxAdapter());
        String expected = "port of " + Backup.class.getName()
            + " (not located): must be at least 1, found 0";

        WithBox model = new WithBox();
        model.box = new ConstraintModels.Box<>(new Backup(0));
        SerdeConstraintException write = assertViolations(
            () -> boxSerializer.serializeFields(model, Config::inMemory), List.of());
        assertEquals(expected, write.getViolations().get(0).message());
        assertEquals(List.of(), write.getConfigPath());

        SerdeConstraintException read = assertViolations(
            () -> boxDeserializer.deserializeFields(section("box", section("port", 0),
                "port", 1), WithBox::new), List.of());
        assertEquals(expected, read.getViolations().get(0).message());

        model.port = 0;
        assertViolations(() -> boxSerializer.serializeFields(model, Config::inMemory),
            List.of("port"), List.of());
        assertViolations(() -> boxDeserializer.deserializeFields(section("box",
            section("port", 0), "port", 0), WithBox::new), List.of("port"), List.of());
    }

    // ---- open and closed types (C4) ----

    @Test
    void theModelHeldByAnOpenTypeIsCheckedOnWrite() {
        Holder holder = new Holder();
        ServerConfig server = new ServerConfig();
        server.port = 0;
        holder.value = server;
        assertViolations(() -> serializer.serializeFields(holder, Config::inMemory),
            List.of("value", "port"));

        Holder read = deserializer.deserializeFields(section("value", section("port", 0)),
            Holder::new);
        assertInstanceOf(UnmodifiableConfig.class, read.value);
    }

    @Test
    void aJdkTypeConvertedByAnAdapterIsNotWalked() {
        ObjectSerializer durationSerializer = ObjectSerializer.builder().build();
        durationSerializer.registerTypeAdapter(new DurationAdapter());
        ObjectDeserializer durationDeserializer = ObjectDeserializer.builder().build();
        durationDeserializer.registerTypeAdapter(new DurationAdapter());

        Config written = durationSerializer.serializeFields(new WithDuration(), Config::inMemory);
        WithDuration read = durationDeserializer.deserializeFields(written, WithDuration::new);
        assertEquals(Duration.ofSeconds(5), read.timeout);

        written.set("port", 0);
        assertViolations(() -> durationDeserializer.deserializeFields(written,
            WithDuration::new), List.of("port"));
        WithDuration invalid = new WithDuration();
        invalid.port = 0;
        assertViolations(() -> durationSerializer.serializeFields(invalid, Config::inMemory),
            List.of("port"));
    }

    // ---- inconsistent declarations (US3-1, SC-004) ----

    @Test
    void everyInconsistentModelIsRefusedBeforeTheReadTouchesTheObject() throws Exception {
        List<Supplier<Object>> models = List.of(BadRange::new, BadPattern::new, BadType::new,
            BadDecimal::new, BadLength::new, BadAllowed::new, BadInterval::new);
        for (Supplier<Object> model : models) {
            Object existing = model.get();
            Object valueBefore = existing.getClass().getField("value").get(existing);
            Config config = section("before", 2, "value", 3);
            SerdeException error = assertThrows(SerdeException.class,
                () -> deserializer.deserializeFields(config, existing));
            assertFalse(error instanceof SerdeConstraintException);
            assertTrue(error.getMessage().startsWith("Invalid constraint on field "
                + existing.getClass().getName() + ".value: "), error.getMessage());
            assertEquals(1, existing.getClass().getField("before").get(existing));
            assertEquals(valueBefore, existing.getClass().getField("value").get(existing));
        }
    }

    private static ObjectDeserializer shapeDeserializer(ValueDeserializer<Object, Shape> shapes) {
        ObjectDeserializer engine = ObjectDeserializer.builder().build();
        engine.registerDeserializerProvider((valueClass, resultType) ->
            resultType.getFullType() == Shape.class ? shapes : null);
        return engine;
    }

    @Test
    void aDeclarationErrorFoundByTheHookIsRaisedUnwrappedAndTheDestinationRestored() {
        ObjectDeserializer engine = shapeDeserializer((value, type, ctx) ->
            (Shape)ConstraintModels.fill((UnmodifiableConfig)value, new BadShape(), ctx));
        HolderOfBad existing = new HolderOfBad();

        SerdeException error = assertThrows(SerdeException.class,
            () -> engine.deserializeFields(section("before", 2, "shape", section("value", 3)),
                existing));
        assertTrue(error.getMessage().startsWith("Invalid constraint on field "
            + BadShape.class.getName() + ".value: "), error.getMessage());
        assertEquals(1, existing.before);
        assertEquals(null, existing.shape);
    }

    @Test
    void aDeclarationErrorFoundByTheWalkIsRaisedAndTheDestinationRestored() {
        ObjectDeserializer engine = shapeDeserializer((value, type, ctx) -> new BadShape());
        HolderOfBad existing = new HolderOfBad();

        SerdeException error = assertThrows(SerdeException.class,
            () -> engine.deserializeFields(section("before", 2, "shape", section("value", 3)),
                existing));
        assertTrue(error.getMessage().startsWith("Invalid constraint on field "
            + BadShape.class.getName() + ".value: "), error.getMessage());
        assertEquals(1, existing.before);
        assertEquals(null, existing.shape);
    }

    @Test
    void aDeclarationErrorFoundByTheWriteHookLeavesTheDestinationAsBefore() {
        HolderOfBad model = new HolderOfBad();
        model.shape = new BadShape();
        Config destination = section("kept", 1);

        SerdeException error = assertThrows(SerdeException.class,
            () -> serializer.serializeFields(model, destination));
        assertTrue(error.getMessage().startsWith("Invalid constraint on field "
            + BadShape.class.getName() + ".value: "), error.getMessage());
        assertEquals(Map.of("kept", 1), entries(destination));
    }

    // ---- restore of nested state (C7, R8b) ----

    @Test
    void aSectionUpdatedInPlaceAndAListUpdatedInPlaceAreRestored() throws Exception {
        ServerConfig existing = new ServerConfig();
        Type backupsType = ServerConfig.class.getField("backups").getGenericType();
        ObjectDeserializer engine = ObjectDeserializer.builder().build();
        engine.registerDeserializerProvider((valueClass, resultType) -> {
            if (resultType.getFullType() == Limits.class) {
                return (ValueDeserializer<Object, Object>)(value, type, ctx) -> {
                    existing.limits.players = ((UnmodifiableConfig)value).getInt("players");
                    return existing.limits;
                };
            }
            if (resultType.getFullType().equals(backupsType)) {
                return (ValueDeserializer<Object, Object>)(value, type, ctx) -> {
                    existing.backups.clear();
                    existing.backups.add(new Backup(9));
                    return existing.backups;
                };
            }
            return null;
        });
        Backup first = existing.backups.get(0);
        Backup second = existing.backups.get(1);
        Config config = valid();
        config.set("port", 0);
        config.set("limits", section("players", 50));

        assertViolations(() -> engine.deserializeFields(config, existing), List.of("port"));
        assertEquals(10, existing.limits.players);
        assertEquals(List.of(first, second), existing.backups);

        config.set("port", 1);
        config.set("limits", section("players", 101));
        SerdeConstraintException error = assertViolations(
            () -> engine.deserializeFields(config, existing), List.of());
        assertEquals("players of " + Limits.class.getName()
            + " (not located): must be at most 100, found 101",
            error.getViolations().get(0).message());
        assertEquals(10, existing.limits.players);
    }

    @Test
    void anInstanceBuiltByCodeOfTheDeveloperIsCheckedNotLocated() {
        ObjectDeserializer engine = ObjectDeserializer.builder().build();
        engine.registerDeserializerProvider((valueClass, resultType) ->
            resultType.getFullType() == Limits.class
                ? (ValueDeserializer<Object, Object>)(value, type, ctx) -> new Limits(101)
                : null);
        assertViolations(() -> engine.deserializeFields(valid(), ServerConfig::new),
            List.of());
    }

    @Test
    void theUnchangedFixedAndImmutableListsAreNotTouched() {
        WithLists existing = new WithLists();
        List<String> fixed = existing.fixed;
        List<String> immutable = existing.immutable;
        Config config = section("port", 0, "fixed", List.of("c", "d"), "immutable", List.of("y"));

        assertViolations(() -> deserializer.deserializeFields(config, existing),
            List.of("port"));
        assertSame(fixed, existing.fixed);
        assertSame(immutable, existing.immutable);
        assertEquals(List.of("a", "b"), existing.fixed);
        assertEquals(List.of("x"), existing.immutable);
    }

    @Test
    void aFixedListChangedElementWiseIsRestoredElementWise() throws Exception {
        WithLists existing = new WithLists();
        List<String> fixed = existing.fixed;
        Type listOfStrings = WithLists.class.getField("fixed").getGenericType();
        ObjectDeserializer engine = ObjectDeserializer.builder().build();
        engine.registerDeserializerProvider((valueClass, resultType) ->
            resultType.getFullType().equals(listOfStrings)
                ? (ValueDeserializer<Object, Object>)(value, type, ctx) -> {
                    List<?> read = (List<?>)value;
                    if (read.size() == 2 && read.get(0).equals("c")) {
                        existing.fixed.set(0, "c");
                        existing.fixed.set(1, "d");
                        return existing.fixed;
                    }
                    return new ArrayList<>(Arrays.asList(read.toArray(new String[0])));
                }
                : null);

        assertViolations(() -> engine.deserializeFields(section("port", 0,
            "fixed", List.of("c", "d"), "immutable", List.of("y")), existing), List.of("port"));
        assertSame(fixed, existing.fixed);
        assertEquals(List.of("a", "b"), existing.fixed);
    }

    // ---- assertions (C5) ----

    @Test
    void aFailedAssertionOnReadComesBeforeTheConstraints() {
        assertThrows(SerdeAssertException.class,
            () -> deserializer.deserializeFields(section("port", 0, "name", null),
                ConstraintThenAssert::new));
    }

    // ---- models without constraint (FR-015) ----

    @Test
    void aModelWithoutConstraintIsConvertedAsBefore() {
        Plain plain = new Plain();
        Config written = serializer.serializeFields(plain, Config::inMemory);
        Plain read = deserializer.deserializeFields(written, Plain::new);
        assertEquals(1, read.a);
        assertEquals("b", read.b);
        assertEquals(List.of(1, 2), read.c);
        assertNotNull(serializer.serialize(List.of(plain), Config::inMemory));
    }

    // ---- review of Phase 4 ----

    @Test
    void theSnapshotOfAReadFollowsTheDescriptionOnly() {
        WithTransient existing = new WithTransient();
        Node3 chain = new Node3();
        Node3 last = chain;
        for (int i = 0; i < 3_000; i++) {
            last.next = new Node3();
            last = last.next;
        }
        existing.chain = chain;
        Counter counter = existing.counter;
        ObjectDeserializer engine = ObjectDeserializer.builder().build();
        engine.registerDeserializerProvider((valueClass, resultType) ->
            resultType.getFullType() == Limits.class
                ? (ValueDeserializer<Object, Object>)(value, type, ctx) -> {
                    counter.count++;
                    return new Limits(((UnmodifiableConfig)value).getInt("players"));
                }
                : null);

        // a valid read: the transient chain is not walked
        engine.deserializeFields(section("port", 2, "limits", section("players", 1),
            "constant", 5), existing);
        assertEquals(1, counter.count);
        assertEquals(2, existing.port);

        // a refused read: the foreign state is not rolled back
        SerdeConstraintException error = assertViolations(() -> engine.deserializeFields(
            section("port", 0, "limits", section("players", 1), "constant", 5), existing),
            List.of("port"));
        assertEquals(2, counter.count);
        assertSame(counter, existing.counter);
        assertSame(existing, existing.back);
        assertSame(chain, existing.chain);
        assertEquals(2, existing.port);
        assertEquals(0, error.getSuppressed().length);
    }

    @Test
    void aDeepChainOfSectionsIsSnapshottedWithoutRecursion() {
        Chain existing = new Chain();
        Chain last = existing;
        for (int i = 0; i < 20_000; i++) {
            last.next = new Chain();
            last = last.next;
        }
        assertViolations(() -> deserializer.deserializeFields(section("value", 6), existing),
            List.of("value"));
        assertEquals(1, existing.value);
        assertDoesNotThrow(() -> deserializer.deserializeFields(section("value", 2), existing));
        assertEquals(2, existing.value);
    }

    @Test
    void aConstraintOfARuntimeSubtypeOfAConcreteTypeIsNeverChecked() {
        assertDoesNotThrow(() -> serializer.serializeFields(new SubtypeAlone(), Config::inMemory));
        assertDoesNotThrow(
            () -> serializer.serializeFields(new SubtypeWithSibling(), Config::inMemory));

        ObjectDeserializer engine = ObjectDeserializer.builder().build();
        engine.registerDeserializerProvider((valueClass, resultType) ->
            resultType.getFullType() == ConcreteBase.class
                ? (ValueDeserializer<Object, Object>)(value, type, ctx) ->
                    ConstraintModels.fill((UnmodifiableConfig)value, new ConstrainedSubtype(), ctx)
                : null);
        Config base = section("x", 1, "port", 0);
        assertDoesNotThrow(() -> engine.deserializeFields(section("base", base),
            SubtypeAlone::new));
        assertDoesNotThrow(() -> engine.deserializeFields(section("base", base, "other", 1),
            SubtypeWithSibling::new));
    }

    @Test
    void aConstraintBehindAValueAnAdapterWritesIsNeverChecked() {
        ObjectSerializer engine = ObjectSerializer.builder().build();
        engine.registerTypeAdapter(new OptionalAdapter());
        assertDoesNotThrow(() -> engine.serializeFields(new OptionalAlone(), Config::inMemory));
        assertDoesNotThrow(() -> engine.serializeFields(new OptionalWithSibling(),
            Config::inMemory));
    }

    @Test
    void aViolationOfANestedEntryPointRestoresTheOuterDestination() {
        ObjectDeserializer engine = ObjectDeserializer.builder().build();
        engine.registerDeserializerProvider((valueClass, resultType) ->
            resultType.getFullType() == Limits.class
                ? (ValueDeserializer<Object, Object>)(value, type, ctx) -> {
                    Limits limits = new Limits();
                    engine.deserializeFields((UnmodifiableConfig)value, limits);
                    return limits;
                }
                : null);
        ServerConfig existing = new ServerConfig();
        Limits limits = existing.limits;
        Config config = valid();
        config.set("port", 80);
        config.set("limits", section("players", 101));

        SerdeConstraintException error = assertThrows(SerdeConstraintException.class,
            () -> engine.deserializeFields(config, existing));
        assertEquals(List.of(List.of("players")), paths(error));
        assertEquals(25565, existing.port);
        assertSame(limits, existing.limits);
    }

    // ---- the declared view of a runtime subtype (B1, B2) ----

    @Test
    void theFieldsOnlyASubtypeDeclaresAreNeverCheckedWhateverTheOtherFields() {
        assertDoesNotThrow(() -> serializer.serializeFields(new ViewA1(), Config::inMemory));
        assertDoesNotThrow(() -> serializer.serializeFields(new ViewA2(), Config::inMemory));
        assertDoesNotThrow(() -> serializer.serializeFields(new ViewA2List(), Config::inMemory));
    }

    @Test
    void theConstraintsOfTheDeclaredClassAreCheckedOnARuntimeSubtype() {
        SerdeConstraintException write = assertViolations(
            () -> serializer.serializeFields(new ViewA4(), Config::inMemory), List.of("a", "x"));
        assertEquals("a.x: must be at least 1, found 0", write.getViolations().get(0).message());

        Config file = section("a", section("x", 0, "y", 5));
        assertViolations(() -> deserializer.deserializeFields(file, ViewA4::new),
            List.of("a", "x"));
    }

    @Test
    void aSubtypeInstanceAtASubtypeKeyAndABaseKeyIsReportedOnceInBothOrders() {
        assertViolations(() -> serializer.serializeFields(new SharedSubFirst(), Config::inMemory),
            List.of("b", "y"));
        assertViolations(() -> serializer.serializeFields(new SharedBaseFirst(), Config::inMemory),
            List.of("b", "y"));
    }

    @Test
    void aFailedAssertionAfterOnlyUnreportableViolationsIsRaisedAsAnAssertion() {
        assertThrows(SerdeAssertException.class, () -> serializer.serializeFields(
            new UnreportableThenAssert(), Config::inMemory));
    }

    // ---- follow-ups of the reviews of phases 4 and 5 ----

    @Test
    void aSubtypeValueThatAnAdapterWritesIsReportedNotLocatedWithOrWithoutABaseKey() {
        ObjectSerializer engine = ObjectSerializer.builder().build();
        engine.registerTypeAdapter(new ConstraintModels.SubBoxAdapter());
        SerdeConstraintException alone = assertThrows(SerdeConstraintException.class,
            () -> engine.serializeFields(new ConstraintModels.BaseAndBox(false), Config::inMemory));
        assertEquals(List.of(List.of()), paths(alone));
        SerdeConstraintException withBase = assertThrows(SerdeConstraintException.class,
            () -> engine.serializeFields(new ConstraintModels.BaseAndBox(true), Config::inMemory));
        assertEquals(List.of(List.of()), paths(withBase));
    }

    @Test
    void theAbsentKeyRuleHoldsUnderANestedEntryPoint() {
        ObjectDeserializer engine = ObjectDeserializer.builder().build();
        engine.registerDeserializerProvider((valueClass, resultType) -> resultType.getFullType() == SkipIfEmptyMinTwo.class
            ? (ValueDeserializer<Object, Object>)(value, type, ctx) -> engine.deserializeFields((UnmodifiableConfig)value, SkipIfEmptyMinTwo::new)
            : null);
        ConstraintModels.HolderOfSkipIfEmpty read = assertDoesNotThrow(
            () -> engine.deserializeFields(section("s", Config.inMemory()), ConstraintModels.HolderOfSkipIfEmpty::new));
        assertEquals(List.of(), read.s.tags);
    }
}
