package re.neotamia.nightconfig.serde.testkit.model;

import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert.AssertThat;
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault.WhenValue;
import re.neotamia.nightconfig.core.serde.annotations.SerdePhase;

import java.util.Objects;

/**
 * A commented section of {@link MetadataModel}, held by a field and by a list: its fields carry a
 * comment, a default value read from a missing key, and an assertion, so that the metadata of a
 * nested section is compared as well as the one of the root.
 */
public final class MetadataSection {

    /** The default of {@link #height}, read from a missing key. */
    public static final int DEFAULT_HEIGHT = 128;

    @SerdeComment("The name of the place")
    @SerdeAssert(AssertThat.NOT_EMPTY)
    public String label = "home";

    @SerdeComment("The height of the place")
    @SerdeComment("In blocks")
    @SerdeDefault(provider = "defaultHeight", whenValue = WhenValue.IS_MISSING,
            phase = SerdePhase.DESERIALIZING)
    public int height = 64;

    /**
     * A section with the values of its initializers.
     */
    public MetadataSection() {
    }

    /**
     * @param label the name of the place
     */
    public MetadataSection(String label) {
        this.label = label;
    }

    private int defaultHeight() {
        return DEFAULT_HEIGHT;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof MetadataSection section
                && Objects.equals(label, section.label) && height == section.height;
    }

    @Override
    public int hashCode() {
        return Objects.hash(label, height);
    }

    @Override
    public String toString() {
        return "MetadataSection[label=" + label + ", height=" + height + "]";
    }
}
