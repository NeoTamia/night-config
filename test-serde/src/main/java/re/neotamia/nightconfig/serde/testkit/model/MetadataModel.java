package re.neotamia.nightconfig.serde.testkit.model;

import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert.AssertThat;
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault.WhenValue;
import re.neotamia.nightconfig.core.serde.annotations.SerdePhase;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The model of the metadata equivalence suite (US2, SC-005): public fields that carry the metadata
 * annotations of the fork, which an engine applies through the metadata layer.
 * <ul>
 * <li>comments: several {@code @SerdeComment} on one field, a commented nested section, a list of
 * commented sections, and the comments of a {@code @SerdeConfig} without {@code key};</li>
 * <li>default values: a provider in the class (instance method) and in another class
 * ({@link MetadataDefaults}, static method), under the conditions {@code IS_MISSING},
 * {@code IS_NULL} and {@code IS_EMPTY}, in the phases {@code SERIALIZING}, {@code DESERIALIZING}
 * and {@code BOTH}; an {@code int} read from an empty string, a value the default engine does not
 * convert;</li>
 * <li>assertions: {@code NOT_NULL}, {@code NOT_EMPTY} and {@code CUSTOM};</li>
 * <li>keys: {@code maxHP} and {@code userName} follow the naming strategy ({@code max-hp} and
 * {@code user-name} in kebab-case).</li>
 * </ul>
 */
public final class MetadataModel {

    /** The default of {@link #title}, written for a null value. */
    public static final String DEFAULT_TITLE = "Untitled";

    /** The default of {@link #tags}, written and read for an empty list. */
    public static final List<String> DEFAULT_TAGS = List.of("default", "tags");

    @SerdeComment("The name of the player")
    @SerdeComment("Shown in the list of players")
    @SerdeAssert(AssertThat.NOT_EMPTY)
    public String name = "Steve";

    @SerdeComment("The title of the player")
    @SerdeDefault(provider = "defaultTitle", whenValue = WhenValue.IS_NULL,
            phase = SerdePhase.SERIALIZING)
    public String title = "Knight";

    @SerdeDefault(cls = MetadataDefaults.class, provider = "motd", whenValue = WhenValue.IS_NULL,
            phase = SerdePhase.DESERIALIZING)
    public String motd = "Welcome";

    @SerdeDefault(cls = MetadataDefaults.class, provider = "level",
            whenValue = WhenValue.IS_MISSING, phase = SerdePhase.DESERIALIZING)
    public int level = 1;

    @SerdeComment("The tags of the player")
    @SerdeDefault(provider = "defaultTags", whenValue = WhenValue.IS_EMPTY)
    public List<String> tags = new ArrayList<>(List.of("new"));

    @SerdeDefault(cls = MetadataDefaults.class, provider = "port", whenValue = WhenValue.IS_EMPTY,
            phase = SerdePhase.DESERIALIZING)
    public int port = 25565;

    @SerdeComment("The maximum health")
    public int maxHP = 20;

    @SerdeConfig(comments = @SerdeComment("The name of the account"),
            defaults = @SerdeDefault(cls = MetadataDefaults.class, provider = "userName",
                    whenValue = WhenValue.IS_MISSING),
            asserts = @SerdeAssert(AssertThat.NOT_NULL))
    public String userName = "steve";

    @SerdeAssert(value = AssertThat.CUSTOM, customCheck = "isValidCode")
    public String code = "abc";

    @SerdeComment("The home of the player")
    @SerdeAssert(AssertThat.NOT_NULL)
    public MetadataSection home = new MetadataSection();

    @SerdeComment("The places the player visited")
    public List<MetadataSection> visited =
            new ArrayList<>(List.of(new MetadataSection("spawn"), new MetadataSection("village")));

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
        return other instanceof MetadataModel model
                && Objects.equals(name, model.name)
                && Objects.equals(title, model.title)
                && Objects.equals(motd, model.motd)
                && level == model.level
                && Objects.equals(tags, model.tags)
                && port == model.port
                && maxHP == model.maxHP
                && Objects.equals(userName, model.userName)
                && Objects.equals(code, model.code)
                && Objects.equals(home, model.home)
                && Objects.equals(visited, model.visited);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, title, motd, level, tags, port, maxHP, userName, code, home,
                visited);
    }

    @Override
    public String toString() {
        return "MetadataModel[name=" + name + ", title=" + title + ", motd=" + motd + ", level="
                + level + ", tags=" + tags + ", port=" + port + ", maxHP=" + maxHP
                + ", userName=" + userName + ", code=" + code + ", home=" + home + ", visited="
                + visited + "]";
    }
}
