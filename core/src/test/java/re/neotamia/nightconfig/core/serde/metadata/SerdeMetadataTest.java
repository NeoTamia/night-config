package re.neotamia.nightconfig.core.serde.metadata;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.NullObject;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.ConfigKeyDescriber;
import re.neotamia.nightconfig.core.serde.KeyEntry;
import re.neotamia.nightconfig.core.serde.ObjectDeserializer;
import re.neotamia.nightconfig.core.serde.ObjectSerializer;
import re.neotamia.nightconfig.core.serde.ReadPlan;
import re.neotamia.nightconfig.core.serde.SerdeAssertException;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.core.serde.SerdeMetadata;
import re.neotamia.nightconfig.core.serde.TypeKeys;
import re.neotamia.nightconfig.core.serde.WritePlan;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert.AssertThat;
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault.WhenValue;
import re.neotamia.nightconfig.core.serde.annotations.SerdePhase;

import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The metadata layer with an engine that reads no annotation ({@link NaiveEngine}), compared with
 * the default engine on a model equivalent to the {@code MetadataModel} of {@code test-serde}
 * (contract metadata-layer M1 to M5, M7 to M9).
 */
class SerdeMetadataTest {

    private static final ConfigKeyDescriber DESCRIBER =
            ConfigKeyDescriber.of(ObjectSerializer.standard()).orElseThrow();

    private final NaiveEngine naive = new NaiveEngine(DESCRIBER);

    // ====== models ======

    /** The providers of another class than the model. */
    static final class Defaults {
        static final String MOTD = "A null message";
        static final int LEVEL = 50;
        static final int PORT = 8080;
        static final String USER_NAME = "anonymous";

        static String motd() {
            return MOTD;
        }

        static int level() {
            return LEVEL;
        }

        static int port() {
            return PORT;
        }

        static String userName() {
            return USER_NAME;
        }
    }

    /** A commented section, held by a field and by a list. */
    public static final class Place {
        static final int DEFAULT_HEIGHT = 128;

        @SerdeComment("The name of the place")
        @SerdeAssert(AssertThat.NOT_EMPTY)
        public String label = "home";

        @SerdeComment("The height of the place")
        @SerdeComment("In blocks")
        @SerdeDefault(provider = "defaultHeight", whenValue = WhenValue.IS_MISSING,
                phase = SerdePhase.DESERIALIZING)
        public int height = 64;

        public Place() {
        }

        Place(String label) {
            this.label = label;
        }

        private int defaultHeight() {
            return DEFAULT_HEIGHT;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Place place && Objects.equals(label, place.label)
                    && height == place.height;
        }

        @Override
        public int hashCode() {
            return Objects.hash(label, height);
        }

        @Override
        public String toString() {
            return "Place[" + label + ", " + height + "]";
        }
    }

    /** The equivalent of {@code MetadataModel}. */
    public static final class Player {
        static final String DEFAULT_TITLE = "Untitled";
        static final List<String> DEFAULT_TAGS = List.of("default", "tags");

        @SerdeComment("The name of the player")
        @SerdeComment("Shown in the list of players")
        @SerdeAssert(AssertThat.NOT_EMPTY)
        public String name = "Steve";

        @SerdeComment("The title of the player")
        @SerdeDefault(provider = "defaultTitle", whenValue = WhenValue.IS_NULL,
                phase = SerdePhase.SERIALIZING)
        public String title = "Knight";

        @SerdeDefault(cls = Defaults.class, provider = "motd", whenValue = WhenValue.IS_NULL,
                phase = SerdePhase.DESERIALIZING)
        public String motd = "Welcome";

        @SerdeDefault(cls = Defaults.class, provider = "level", whenValue = WhenValue.IS_MISSING,
                phase = SerdePhase.DESERIALIZING)
        public int level = 1;

        @SerdeComment("The tags of the player")
        @SerdeDefault(provider = "defaultTags", whenValue = WhenValue.IS_EMPTY)
        public List<String> tags = new ArrayList<>(List.of("new"));

        @SerdeDefault(cls = Defaults.class, provider = "port", whenValue = WhenValue.IS_EMPTY,
                phase = SerdePhase.DESERIALIZING)
        public int port = 25565;

        @SerdeComment("The maximum health")
        public int maxHP = 20;

        @SerdeConfig(comments = @SerdeComment("The name of the account"),
                defaults = @SerdeDefault(cls = Defaults.class, provider = "userName",
                        whenValue = WhenValue.IS_MISSING),
                asserts = @SerdeAssert(AssertThat.NOT_NULL))
        public String userName = "steve";

        @SerdeAssert(value = AssertThat.CUSTOM, customCheck = "isValidCode")
        public String code = "abc";

        @SerdeComment("The home of the player")
        @SerdeAssert(AssertThat.NOT_NULL)
        public Place home = new Place();

        @SerdeComment("The places the player visited")
        public List<Place> visited = new ArrayList<>(List.of(new Place("spawn"),
                new Place("village")));

        private String defaultTitle() {
            return DEFAULT_TITLE;
        }

        private List<String> defaultTags() {
            return new ArrayList<>(DEFAULT_TAGS);
        }

        private boolean isValidCode(String value) {
            return value != null && value.length() == 3;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Player p && Objects.equals(name, p.name)
                    && Objects.equals(title, p.title) && Objects.equals(motd, p.motd)
                    && level == p.level && Objects.equals(tags, p.tags) && port == p.port
                    && maxHP == p.maxHP && Objects.equals(userName, p.userName)
                    && Objects.equals(code, p.code) && Objects.equals(home, p.home)
                    && Objects.equals(visited, p.visited);
        }

        @Override
        public int hashCode() {
            return Objects.hash(name, title, motd, level, tags, port, maxHP, userName, code, home,
                    visited);
        }

        @Override
        public String toString() {
            return "Player[" + name + ", " + title + ", " + motd + ", " + level + ", " + tags
                    + ", " + port + ", " + maxHP + ", " + userName + ", " + code + ", " + home
                    + ", " + visited + "]";
        }
    }

    /** A holder whose own assertion fails on read, as the one of its section. */
    public static final class Holder {
        @SerdeAssert(value = AssertThat.CUSTOM, customCheck = "rejects",
                phase = SerdePhase.DESERIALIZING)
        public Place place = new Place();

        private boolean rejects(Place place) {
            return false;
        }
    }

    /** A field with a {@code @SerdeConfig} comment and a standalone one. */
    public static final class TwoComments {
        @SerdeConfig(comments = @SerdeComment("From SerdeConfig"))
        @SerdeComment("Standalone")
        public int value = 1;
    }

    /** A record: written with its metadata, read without (E3). */
    public record Spot(
            @SerdeComment("The name of the spot")
            @SerdeAssert(AssertThat.NOT_EMPTY)
            @SerdeDefault(cls = Defaults.class, provider = "userName",
                    whenValue = WhenValue.IS_NULL)
            String name,
            int x) {
    }

    /** A field read under an alternate name, given by a test describer. */
    public static final class Renamed {
        @SerdeDefault(cls = Defaults.class, provider = "userName",
                whenValue = {WhenValue.IS_MISSING, WhenValue.IS_EMPTY},
                phase = SerdePhase.DESERIALIZING)
        public String name = "initial";
    }

    // ====== comments (M1) ======

    @Test
    void theCommentsAreTheOnesOfTheDefaultEngine() {
        CommentedConfig expected = CommentedConfig.inMemory();
        ObjectSerializer.standard().serializeFields(new Player(), expected);
        CommentedConfig actual = CommentedConfig.inMemory();
        naive.serializeFields(new Player(), actual);

        assertEquals("The name of the player\nShown in the list of players",
                expected.getComment(List.of("name")));
        assertEquals(expected, actual);
        assertSameComments(expected, actual);
    }

    @Test
    void theCommentsOfASerializedValueAreTheOnesOfTheDefaultEngine() {
        Object expected = ObjectSerializer.standard().serialize(new Player(),
                CommentedConfig::inMemory);
        Object actual = naive.serialize(new Player(), CommentedConfig::inMemory);

        assertEquals(expected, actual);
        assertSameComments((UnmodifiableConfig) expected, (UnmodifiableConfig) actual);
        assertEquals("The height of the place\nIn blocks",
                ((UnmodifiableCommentedConfig) visited((Config) actual, 1))
                        .getComment(List.of("height")));
    }

    @Test
    void aSerdeConfigCommentReplacesTheStandaloneComment() {
        CommentedConfig expected = CommentedConfig.inMemory();
        ObjectSerializer.standard().serializeFields(new TwoComments(), expected);
        CommentedConfig actual = CommentedConfig.inMemory();
        naive.serializeFields(new TwoComments(), actual);

        assertEquals("From SerdeConfig", expected.getComment(List.of("value")));
        assertEquals("From SerdeConfig", actual.getComment(List.of("value")));
    }

    @Test
    void aConfigWithoutCommentsIsLeftAlone() {
        Config written = Config.inMemory();
        naive.serializeFields(new Player(), written);

        assertEquals("Steve", written.get(List.of("name")));
    }

    // ====== default values (M2, M4) ======

    @Test
    void theDefaultValuesOfTheSerializingPhaseAreTheOnesOfTheDefaultEngine() {
        Player player = new Player();
        player.title = null;
        player.tags = new ArrayList<>();

        CommentedConfig expected = CommentedConfig.inMemory();
        ObjectSerializer.standard().serializeFields(player, expected);
        CommentedConfig actual = CommentedConfig.inMemory();
        naive.serializeFields(player, actual);

        assertEquals(Player.DEFAULT_TITLE, expected.get(List.of("title")));
        assertEquals(Player.DEFAULT_TAGS, expected.get(List.of("tags")));
        assertEquals(expected, actual);
        assertEquals(keys(expected), keys(actual), "a default is written at the key's place");
        assertSameComments(expected, actual);
    }

    @Test
    void theWritePlanGivesTheReplacements() {
        Player player = new Player();
        player.title = null;

        WritePlan plan = SerdeMetadata.of(DESCRIBER).planWrite(player);

        assertTrue(plan.replaces(List.of("title")));
        assertEquals(Player.DEFAULT_TITLE, plan.replacement(List.of("title")));
        assertFalse(plan.replaces(List.of("name")));
        assertThrows(IllegalArgumentException.class, () -> plan.replacement(List.of("name")));
    }

    @Test
    void theDefaultValuesOfTheDeserializingPhaseAreTheOnesOfTheDefaultEngine() {
        Config source = sourceWithDefaults();

        Player expected = ObjectDeserializer.standard().deserialize(source, Player.class);
        Player actual = naive.deserialize(source, Player.class);

        assertDefaultsRead(expected);
        assertEquals(expected, actual);
    }

    @Test
    void theDefaultValuesAreReadIntoAnExistingObjectToo() {
        Config source = sourceWithDefaults();

        Player expected = existingPlayer();
        ObjectDeserializer.standard().deserializeFields(source, expected);
        Player actual = existingPlayer();
        naive.deserializeFields(source, actual);

        assertDefaultsRead(expected);
        assertEquals(expected, actual);
    }

    @Test
    void anEmptyStringTowardsAnIntIsNeverConverted() {
        Config source = written(new Player());
        source.set(List.of("port"), "");

        ReadPlan plan = SerdeMetadata.of(DESCRIBER).planRead(source, Player.class);
        assertTrue(plan.omits(List.of("port")));
        assertFalse(plan.omits(List.of("name")));

        Player expected = ObjectDeserializer.standard().deserialize(source, Player.class);
        Player actual = naive.deserialize(source, Player.class);
        assertEquals(Defaults.PORT, expected.port);
        assertEquals(Defaults.PORT, actual.port);
    }

    // ====== assertions (M3, M7) ======

    @Test
    void anAssertionOfATopLevelFieldFailsLikeTheDefaultEngineOnWrite() {
        Player player = new Player();
        player.name = "";

        SerdeAssertException thrown = assertSameAssertion(
                () -> ObjectSerializer.standard().serializeFields(player, Config.inMemory()),
                () -> naive.serializeFields(player, Config.inMemory()));
        assertEquals(List.of("name"), thrown.getConfigPath());
    }

    @Test
    void anAssertionOfANestedFieldFailsLikeTheDefaultEngineOnWrite() {
        Player player = new Player();
        player.visited.get(1).label = "";

        SerdeAssertException thrown = assertSameAssertion(
                () -> ObjectSerializer.standard().serializeFields(player, Config.inMemory()),
                () -> naive.serializeFields(player, Config.inMemory()));
        assertEquals(List.of("visited", 1, "label"), thrown.getConfigPath());
    }

    @Test
    void anAssertionFailsBeforeAnyConversion() {
        Player player = new Player();
        player.code = "too long";
        Config destination = Config.inMemory();

        assertThrows(SerdeAssertException.class,
                () -> naive.serializeFields(player, destination));
        assertTrue(destination.isEmpty(), "nothing is written: " + destination);
    }

    @Test
    void anAssertionOfATopLevelFieldFailsLikeTheDefaultEngineOnRead() {
        Config source = written(new Player());
        source.set(List.of("userName"), NullObject.NULL_OBJECT);

        SerdeAssertException thrown = assertSameAssertion(
                () -> ObjectDeserializer.standard().deserialize(source, Player.class),
                () -> naive.deserialize(source, Player.class));
        assertEquals(List.of("userName"), thrown.getConfigPath());
    }

    @Test
    void anAssertionOfANestedFieldFailsLikeTheDefaultEngineOnRead() {
        Config source = written(new Player());
        source.set(List.of("home", "label"), "");

        SerdeAssertException thrown = assertSameAssertion(
                () -> ObjectDeserializer.standard().deserializeFields(source, new Player()),
                () -> naive.deserializeFields(source, new Player()));
        assertEquals(List.of("home", "label"), thrown.getConfigPath());
    }

    @Test
    void theAssertionOfANestedFieldIsCheckedBeforeTheOneOfItsHolder() {
        Config source = written(new Holder());
        source.set(List.of("place", "label"), "");

        SerdeAssertException thrown = assertSameAssertion(
                () -> ObjectDeserializer.standard().deserialize(source, Holder.class),
                () -> naive.deserialize(source, Holder.class));
        assertTrue(thrown.getMessage().contains("label"), thrown.getMessage());
        assertEquals(List.of("place", "label"), thrown.getConfigPath());

        // the holder fails alone once its section is valid
        Config valid = written(new Holder());
        SerdeAssertException holder = assertSameAssertion(
                () -> ObjectDeserializer.standard().deserialize(valid, Holder.class),
                () -> naive.deserialize(valid, Holder.class));
        assertEquals(List.of("place"), holder.getConfigPath());
    }

    // ====== records (M5) ======

    @Test
    void aRecordIsWrittenWithItsMetadata() {
        Spot spot = new Spot(null, 3);

        CommentedConfig expected = CommentedConfig.inMemory();
        ObjectSerializer.standard().serializeFields(spot, expected);
        CommentedConfig actual = CommentedConfig.inMemory();
        naive.serializeFields(spot, actual);

        assertEquals(Defaults.USER_NAME, expected.get(List.of("name")));
        assertEquals("The name of the spot", expected.getComment(List.of("name")));
        assertEquals(expected, actual);
        assertSameComments(expected, actual);

        Spot empty = new Spot("", 3);
        assertSameAssertion(
                () -> ObjectSerializer.standard().serializeFields(empty, Config.inMemory()),
                () -> naive.serializeFields(empty, Config.inMemory()));
    }

    @Test
    void aRecordIsReadWithoutItsMetadata() {
        Config empty = Config.inMemory();
        empty.set(List.of("name"), "");
        empty.set(List.of("x"), 3);
        Config nullName = Config.inMemory();
        nullName.set(List.of("name"), NullObject.NULL_OBJECT);
        nullName.set(List.of("x"), 3);

        assertFalse(SerdeMetadata.of(DESCRIBER).planRead(nullName, Spot.class)
                .omits(List.of("name")));
        Spot expected = ObjectDeserializer.standard().deserialize(empty, Spot.class);
        Spot actual = naive.deserialize(empty, Spot.class);
        assertEquals(expected, actual);
        assertEquals(new Spot("", 3), naive.deserialize(empty, Spot.class));
        assertEquals(new Spot(null, 3),
                ObjectDeserializer.standard().deserialize(nullName, Spot.class));
        assertEquals(new Spot(null, 3), naive.deserialize(nullName, Spot.class));
    }

    // ====== alternate names (M8) ======

    @Test
    void anAlternateNamePresentReplacesTheKey() {
        ConfigKeyDescriber renaming = type -> {
            TypeKeys keys = DESCRIBER.describe(type);
            if (type != Renamed.class) {
                return keys;
            }
            KeyEntry entry = ((TypeKeys.Section) keys).entries().get(0);
            return new TypeKeys.Section(type, List.of(new KeyEntry(entry.javaName(), entry.kind(),
                    entry.key(), List.of("old-name"), entry.valueType(), entry.writeSkip(),
                    entry.readSkip(), entry.field())));
        };
        SerdeMetadata metadata = SerdeMetadata.of(renaming);
        NaiveEngine engine = new NaiveEngine(renaming);

        Config emptyAlternate = Config.inMemory();
        emptyAlternate.set(List.of("old-name"), "");
        ReadPlan plan = metadata.planRead(emptyAlternate, Renamed.class);
        assertTrue(plan.omits(List.of("old-name")), "the alternate name present is omitted");
        assertFalse(plan.omits(List.of("name")));
        assertEquals(Defaults.USER_NAME,
                engine.<Renamed>deserialize(emptyAlternate, Renamed.class).name);

        Config alternate = Config.inMemory();
        alternate.set(List.of("old-name"), "bob");
        assertFalse(metadata.planRead(alternate, Renamed.class).omits(List.of("old-name")));
        assertEquals("bob", engine.<Renamed>deserialize(alternate, Renamed.class).name);

        Config missing = Config.inMemory();
        assertTrue(metadata.planRead(missing, Renamed.class).omits(List.of("name")));
        assertEquals(Defaults.USER_NAME, engine.<Renamed>deserialize(missing, Renamed.class).name);
    }

    // ====== errors of the walk (M9) ======

    @Test
    void anErrorOfDescribeIsSurfacedWithThePathOfTheSection() {
        SerdeException refusal = new SerdeException("Place cannot be described", null,
                List.of("label"));
        ConfigKeyDescriber refusing = type -> {
            if (type == Place.class) {
                throw refusal;
            }
            return DESCRIBER.describe(type);
        };
        SerdeMetadata metadata = SerdeMetadata.of(refusing);

        SerdeException onWrite = assertThrows(SerdeException.class,
                () -> metadata.planWrite(new Player()));
        assertEquals(refusal.getMessage(), onWrite.getMessage());
        assertSame(refusal, onWrite.getCause());
        assertEquals(List.of("home", "label"), onWrite.getConfigPath());

        SerdeException onRead = assertThrows(SerdeException.class,
                () -> metadata.planRead(written(new Player()), Player.class));
        assertEquals(refusal.getMessage(), onRead.getMessage());
        assertSame(refusal, onRead.getCause());
        assertEquals(List.of("home", "label"), onRead.getConfigPath());
    }

    // ====== limits of the walk ======

    /** Sections with metadata held by a set, which orders its elements in its own way. */
    public static final class SetHolder {
        public Set<Place> places = new LinkedHashSet<>();
    }

    @Test
    void theSectionsWithMetadataOfASetAreRefusedOnReadWithThePath() {
        Config source = Config.inMemory();
        Config place = source.createSubConfig();
        place.set(List.of("label"), "spawn");
        source.set(List.of("places"), new ArrayList<>(List.of(place)));
        SetHolder read = new SetHolder();
        read.places.add(new Place("spawn"));

        ReadPlan plan = SerdeMetadata.of(DESCRIBER).planRead(source, SetHolder.class);
        assertTrue(plan.omits(List.of("places", 0, "height")));

        SerdeException error = assertThrows(SerdeException.class, () -> plan.complete(read));
        assertEquals(List.of("places"), error.getConfigPath());
        assertTrue(error.getMessage().contains(LinkedHashSet.class.getName()),
                error.getMessage());
    }

    @Test
    void theCommentsOfAListOfSectionsAtTheRootAreNotPlaced() {
        // known gap: WritePlan.applyComments takes the configuration written at the root, and a
        // list at the root is not one, so the comments of its sections are not placed
        List<Place> places = List.of(new Place("spawn"));

        Object written = naive.serialize(places, CommentedConfig::inMemory);

        assertTrue(written instanceof List<?>, String.valueOf(written));
        CommentedConfig first = (CommentedConfig) ((List<?>) written).get(0);
        assertEquals("spawn", first.get(List.of("label")));
        assertNull(first.getComment(List.of("label")));
    }

    /** A chain of sections, as deep as the test makes it. */
    public static final class Chain {
        public Chain next;
    }

    @Test
    void aGraphNestedTooDeepIsAnErrorOfTheWalk() {
        Chain root = new Chain();
        Chain current = root;
        for (int i = 0; i < 20_000; i++) {
            current.next = new Chain();
            current = current.next;
        }

        SerdeException error = assertThrows(SerdeException.class,
                () -> SerdeMetadata.of(DESCRIBER).planWrite(root));

        assertTrue(error.getMessage().contains("deep"), error.getMessage());
        assertTrue(error.getConfigPath().size() <= 64, "path of "
                + error.getConfigPath().size() + " elements");
    }

    /** A chain of lists, as deep as the test makes it. */
    public static final class Lists {
        public List<Object> values = new ArrayList<>();
    }

    private static Chain chain(int sections) {
        Chain root = new Chain();
        Chain current = root;
        for (int i = 1; i < sections; i++) {
            current.next = new Chain();
            current = current.next;
        }
        return root;
    }

    private static Lists lists(int depth) {
        // a section that holds depth nested lists, the last one holding a section
        Lists root = new Lists();
        List<Object> current = root.values;
        for (int i = 1; i < depth; i++) {
            List<Object> inner = new ArrayList<>();
            current.add(inner);
            current = inner;
        }
        current.add(new Chain());
        return root;
    }

    @Test
    void theDepthLimitIsTheSameForSectionsAndForLists() {
        SerdeMetadata metadata = SerdeMetadata.of(DESCRIBER);

        // the rule is the length of the path: a value that is not a scalar, more than 512 keys and
        // indexes below the root, is refused. The last section of chain(513) is 512 keys below
        // the root; the section of lists(511) is below the key of the field and 511 indexes
        metadata.planWrite(chain(513));
        assertThrows(SerdeException.class, () -> metadata.planWrite(chain(514)));
        metadata.planWrite(lists(511));
        assertThrows(SerdeException.class, () -> metadata.planWrite(lists(512)));
    }

    @Test
    void theDepthErrorOfAReadNamesThePathAndTheConfiguration() {
        Config source = Config.inMemory();
        Config current = source;
        for (int i = 0; i < 600; i++) {
            Config next = Config.inMemory();
            current.set(List.of("next"), next);
            current = next;
        }

        SerdeException error = assertThrows(SerdeException.class,
                () -> SerdeMetadata.of(DESCRIBER).planRead(source, Chain.class));

        assertTrue(error.getMessage().contains("configuration"), error.getMessage());
        assertTrue(error.getMessage().contains("next.next"), error.getMessage());
    }

    // ====== helpers ======

    private static Config written(Object source) {
        Config written = Config.inMemory();
        ObjectSerializer.standard().serializeFields(source, written);
        return written;
    }

    private static Config visited(Config config, int index) {
        List<?> visited = config.get(List.of("visited"));
        return (Config) visited.get(index);
    }

    private static Config sourceWithDefaults() {
        Config source = written(new Player());
        source.remove(List.of("level"));
        source.set(List.of("motd"), NullObject.NULL_OBJECT);
        source.set(List.of("tags"), new ArrayList<>());
        source.set(List.of("port"), "");
        source.remove(List.of("userName"));
        source.remove(List.of("home", "height"));
        visited(source, 1).remove(List.of("height"));
        return source;
    }

    private static Player existingPlayer() {
        Player player = new Player();
        player.level = 7;
        player.motd = "existing";
        player.port = 1;
        player.userName = "existing";
        return player;
    }

    private static void assertDefaultsRead(Player read) {
        assertEquals(Defaults.LEVEL, read.level, "level");
        assertEquals(Defaults.MOTD, read.motd, "motd");
        assertEquals(Player.DEFAULT_TAGS, read.tags, "tags");
        assertEquals(Defaults.PORT, read.port, "port");
        assertEquals(Defaults.USER_NAME, read.userName, "userName");
        assertEquals(Place.DEFAULT_HEIGHT, read.home.height, "home.height");
        assertEquals(Place.DEFAULT_HEIGHT, read.visited.get(1).height, "visited[1].height");
    }

    private static List<String> keys(UnmodifiableConfig config) {
        List<String> keys = new ArrayList<>();
        config.entrySet().forEach(entry -> keys.add(entry.getKey()));
        return keys;
    }

    /**
     * @return the assertion the engine under test raised, after checking that both chains hold a
     *         SerdeAssertException with the same message, and that the layer raised it directly
     */
    private static SerdeAssertException assertSameAssertion(Executable reference,
                                                            Executable engine) {
        SerdeException expected = assertThrows(SerdeException.class, reference);
        SerdeException actual = assertThrows(SerdeException.class, engine);
        SerdeAssertException expectedAssertion = firstAssertion(expected);
        assertNotNull(expectedAssertion, "the default engine raises an assertion");
        assertTrue(actual instanceof SerdeAssertException,
                "the layer raises the assertion directly: " + actual);
        assertEquals(expectedAssertion.getMessage(), actual.getMessage());
        return (SerdeAssertException) actual;
    }

    private static SerdeAssertException firstAssertion(Throwable thrown) {
        for (Throwable current = thrown; current != null; current = current.getCause()) {
            if (current instanceof SerdeAssertException assertion) {
                return assertion;
            }
        }
        return null;
    }

    private static void assertSameComments(UnmodifiableConfig expected,
                                           UnmodifiableConfig actual) {
        walkComments(expected, actual, new ArrayList<>());
    }

    private static void walkComments(Object expected, Object actual, List<Object> path) {
        if (expected instanceof UnmodifiableConfig section) {
            UnmodifiableConfig other = (UnmodifiableConfig) actual;
            for (UnmodifiableConfig.Entry entry : section.entrySet()) {
                path.add(entry.getKey());
                List<String> key = List.of(entry.getKey());
                String expectedComment = section instanceof UnmodifiableCommentedConfig c
                        ? c.getComment(key) : null;
                String actualComment = other instanceof UnmodifiableCommentedConfig c
                        ? c.getComment(key) : null;
                assertEquals(expectedComment, actualComment, "comment at " + path);
                walkComments(entry.getValue(), other.get(key), path);
                path.remove(path.size() - 1);
            }
        } else if (expected instanceof List<?> list) {
            List<?> other = (List<?>) actual;
            for (int i = 0; i < list.size(); i++) {
                path.add(i);
                walkComments(list.get(i), other.get(i), path);
                path.remove(path.size() - 1);
            }
        }
    }
}
