package re.neotamia.nightconfig.serde.testkit.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The collections and the dictionaries: lists of scalars, of records and of sections, dictionaries
 * with a known value type, and a dictionary of arbitrary values.
 * <p>
 * The arbitrary values are an {@code Integer}, a {@code Long} outside the range of an
 * {@code int}, a {@code Double} and a {@code String}: the four types a configuration gives back as
 * they are. A {@code BigInteger} stays out of it, since the engines write it as text (it would come
 * back as a {@code String}).
 */
public final class Collections {

    public List<String> names = new ArrayList<>();
    public List<Point> points = new ArrayList<>();
    public List<Nested> nested = new ArrayList<>();
    public Map<String, Integer> counts = new LinkedHashMap<>();
    public Map<String, Nested> sections = new LinkedHashMap<>();
    public Map<String, Object> untyped = new LinkedHashMap<>();

    /**
     * @return an instance whose values all differ from the ones of the constructor
     */
    public static Collections filled() {
        Collections collections = new Collections();
        collections.names.add("alpha");
        collections.names.add("beta");
        collections.points.add(new Point(1, 2));
        collections.points.add(new Point(-3, 4));
        collections.nested.add(Nested.filled());
        collections.nested.add(new Nested());
        collections.counts.put("wins", 12);
        collections.counts.put("losses", 0);
        collections.sections.put("first", Nested.filled());
        collections.untyped.put("integer", 42);
        collections.untyped.put("long", 9007199254740997L);
        collections.untyped.put("double", 1.5d);
        collections.untyped.put("text", "untyped value");
        return collections;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof Collections collections)) {
            return false;
        }
        return Objects.equals(names, collections.names)
                && Objects.equals(points, collections.points)
                && Objects.equals(nested, collections.nested)
                && Objects.equals(counts, collections.counts)
                && Objects.equals(sections, collections.sections)
                && Objects.equals(untyped, collections.untyped);
    }

    @Override
    public int hashCode() {
        return Objects.hash(names, points, nested, counts, sections, untyped);
    }

    @Override
    public String toString() {
        return "Collections[names=" + names + ", points=" + points + ", nested=" + nested
                + ", counts=" + counts + ", sections=" + sections + ", untyped=" + untyped + "]";
    }
}
