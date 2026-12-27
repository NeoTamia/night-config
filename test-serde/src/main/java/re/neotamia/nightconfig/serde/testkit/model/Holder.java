package re.neotamia.nightconfig.serde.testkit.model;

import java.util.Objects;

/**
 * A field of each previous model, to check that the engines convert the models once nested.
 */
public final class Holder {

    public Scalars scalars = new Scalars();
    public Mode mode = Mode.ALPHA;
    public Nested nested = new Nested();
    public Derived derived = new Derived();
    public Point point = new Point(0, 0);
    public Collections collections = new Collections();

    /**
     * @return an instance whose values all differ from the ones of the constructor
     */
    public static Holder filled() {
        Holder holder = new Holder();
        holder.scalars = Scalars.filled();
        holder.mode = Mode.BETA;
        holder.nested = Nested.filled();
        holder.derived = Derived.filled();
        holder.point = Point.filled();
        holder.collections = Collections.filled();
        return holder;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof Holder holder)) {
            return false;
        }
        return Objects.equals(scalars, holder.scalars)
                && mode == holder.mode
                && Objects.equals(nested, holder.nested)
                && Objects.equals(derived, holder.derived)
                && Objects.equals(point, holder.point)
                && Objects.equals(collections, holder.collections);
    }

    @Override
    public int hashCode() {
        return Objects.hash(scalars, mode, nested, derived, point, collections);
    }

    @Override
    public String toString() {
        return "Holder[scalars=" + scalars + ", mode=" + mode + ", nested=" + nested
                + ", derived=" + derived + ", point=" + point
                + ", collections=" + collections + "]";
    }
}
