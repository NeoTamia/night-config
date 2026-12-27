package re.neotamia.nightconfig.serde.testkit.model;

import java.util.Objects;

/**
 * A section: the scalars, plus an enum.
 */
public final class Nested {

    public Scalars scalars = new Scalars();
    public Mode mode = Mode.ALPHA;

    /**
     * @return an instance whose values all differ from the ones of the constructor
     */
    public static Nested filled() {
        Nested nested = new Nested();
        nested.scalars = Scalars.filled();
        nested.mode = Mode.GAMMA;
        return nested;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof Nested nested)) {
            return false;
        }
        return Objects.equals(scalars, nested.scalars) && mode == nested.mode;
    }

    @Override
    public int hashCode() {
        return Objects.hash(scalars, mode);
    }

    @Override
    public String toString() {
        return "Nested[scalars=" + scalars + ", mode=" + mode + "]";
    }
}
