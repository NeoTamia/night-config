package re.neotamia.nightconfig.serde.testkit.model;

import re.neotamia.nightconfig.core.serde.annotations.SerdeAllowedValues;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert.AssertThat;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDecimalMax;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDecimalMin;
import re.neotamia.nightconfig.core.serde.annotations.SerdeLength;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMax;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMin;
import re.neotamia.nightconfig.core.serde.annotations.SerdePattern;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSize;

import java.util.ArrayList;
import java.util.List;

/**
 * The model of the constraint equivalence suite (spec 004, T033): the kinds of constraint of the
 * server of contract constraint-annotations § 5, a nested section, a list of sections and a record.
 * The fields are public so that every engine sees them (gap E5 of spec 003).
 */
public class ConstraintModel {

    @SerdeMin(1) @SerdeMax(65535)
    public int port = 25565;

    @SerdeDecimalMin(value = 0, exclusive = true) @SerdeDecimalMax(1)
    public double ratio = 0.5;

    @SerdeLength(min = 1, max = 16) @SerdePattern("^[a-z][a-z0-9_]*$")
    public String name = "server";

    @SerdeAllowedValues({"survival", "creative"})
    public String mode = "survival";

    @SerdeSize(min = 1, max = 5)
    public List<String> servers = new ArrayList<>(List.of("example.org"));

    public Limits limits = new Limits();

    public List<Backup> backups = new ArrayList<>(List.of(new Backup(1), new Backup(2)));

    public Coordinates point = new Coordinates(0, 0);

    /** A nested section. */
    public static class Limits {
        @SerdeMax(100)
        public int players = 10;
    }

    /** An element of a list of sections. */
    public static class Backup {
        @SerdeMin(1)
        public int port = 1;

        public Backup() {
        }

        public Backup(int port) {
            this.port = port;
        }
    }

    /** A record with constrained components. */
    public record Coordinates(@SerdeMin(0) int x, @SerdeMax(9) int y) {
    }

    /** A constraint violation, then a failed assertion. */
    public static class ConstraintThenAssert {
        @SerdeMin(1)
        public int port = 0;
        @SerdeAssert(AssertThat.NOT_NULL)
        public String owner = null;
    }

    /** A failed assertion, then a constraint violation. */
    public static class AssertThenConstraint {
        @SerdeAssert(AssertThat.NOT_NULL)
        public String owner = null;
        @SerdeMin(1)
        public int port = 0;
    }

    /** A section whose field fails an assertion, held by a field with a check that fails. */
    public static class Parent {
        @SerdeAssert(value = AssertThat.CUSTOM, customCheck = "never")
        public Child child = new Child();

        public boolean never(Child child) {
            return false;
        }
    }

    /** The nested section of {@link Parent}. */
    public static class Child {
        @SerdeAssert(AssertThat.NOT_EMPTY)
        public String name = "";
    }

    /** A check that throws. */
    public static class Throwing {
        @SerdeAssert(value = AssertThat.CUSTOM, customCheck = "boom")
        public String value = "v";

        public boolean boom(String value) {
            throw new IllegalStateException("boom " + value);
        }
    }

    /** A section whose field fails two conditions. */
    public static class TwoConditions {
        @SerdeAssert(value = {AssertThat.NOT_EMPTY, AssertThat.CUSTOM}, customCheck = "refuse")
        public String text = "";

        public boolean refuse(String text) {
            return false;
        }
    }

    /** One instance at two keys. */
    public static class SharedPair {
        public TwoConditions a;
        public TwoConditions b;
    }
}
