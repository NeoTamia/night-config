package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Reads and writes a sorted set whose elements Gson reads as values of no declared type, ordering
 * its numbers by value.
 * <p>
 * Gson reads the elements of a {@code SortedSet} into a {@code TreeSet} of its own, whose
 * {@code add} compares them with their natural order, and the elements of an untyped target are
 * numbers of several classes: with the exact number policy of the engine, {@code [1, 2.5]} is an
 * {@code Integer} and a {@code Double}, and {@code Integer.compareTo(Double)} is a
 * {@code ClassCastException}. A plain Gson reads both as a {@code Double} and does not fail, which
 * is why the limit only shows with this engine, and why the engine keeps its exact numbers and
 * takes the ordering instead: the set of the read compares two numbers by the value of their
 * literal, so that {@code 1} and {@code 2.5} are ordered, and {@code 1} and {@code 1.0} are the one
 * element a plain Gson keeps.
 * <p>
 * The elements of such a set are never sections: a dictionary is not {@code Comparable}, and a
 * configuration even less, so the read refuses one with a message that says what to declare
 * instead, and the sets of the elements of a declared type are left to Gson, which reports its own
 * failure (E14).
 * <p>
 * The write is Gson's, which the adapter delegates to: the engine only changes the order of the
 * reading of an untyped sorted set.
 */
final class UntypedSortedSets implements TypeAdapterFactory {

    /**
     * The adapter Gson gives a collection, probed once: only a set Gson reads with it is wrapped,
     * so that an adapter of the developer keeps its own values (code review of the PR, comment
     * 5092373573).
     */
    private static final Class<?> GSON_COLLECTION =
            new Gson().getAdapter(new TypeToken<List<String>>() {
            }).getClass();

    /**
     * The advice of a sorted set whose elements of a declared type are not comparable: the set
     * needs elements it can order, or a comparator, which the read cannot supply.
     */
    static final String ORDER =
            "the elements of a sorted set must be comparable, or the set needs a comparator (E14)";

    /**
     * The advice of a sorted set of untyped elements when one of them is a section: the section has
     * no declared type, so it is a dictionary, which no order compares.
     */
    static final String SECTIONS = "A sorted set orders its elements, and the sections Gson reads"
            + " for an untyped element are not Comparable: declare the type of the elements, or use"
            + " a set that does not sort (E14)";

    @Override
    public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
        Class<?> raw = type.getRawType();
        if (raw != SortedSet.class && raw != NavigableSet.class && raw != TreeSet.class) {
            return null;
        }
        if (!untyped(elementOf(type.getType()))) {
            // a declared element type is the business of Gson: its own order is the one of the user
            return null;
        }
        TypeAdapter<T> delegate = gson.getDelegateAdapter(this, type);
        if (delegate.getClass() != GSON_COLLECTION) {
            // an adapter of the developer reads this set: it decides what its elements are
            return null;
        }
        return new Adapter<>(delegate, gson.getAdapter(TypeToken.get(Object.class)));
    }

    /**
     * @param adapter an adapter of the engine
     * @return the adapter this module wraps, or null when it is another one
     */
    static @Nullable TypeAdapter<?> wrapped(@NotNull TypeAdapter<?> adapter) {
        return adapter instanceof Adapter<?> wrapper ? wrapper.delegate : null;
    }

    /**
     * @param type the declared type of a sorted set
     * @return the type of its elements, or null when it declares none
     */
    private static @Nullable Type elementOf(@NotNull Type type) {
        return type instanceof java.lang.reflect.ParameterizedType parameterized
                && parameterized.getActualTypeArguments().length == 1
                ? parameterized.getActualTypeArguments()[0] : null;
    }

    /**
     * @param element the declared type of the elements, or null for a set declared raw
     * @return true if the elements are values of no declared type
     */
    private static boolean untyped(@Nullable Type element) {
        return element == null || UntypedValues.resolve(element, Map.of()) == Object.class;
    }

    /**
     * The order of a sorted set of untyped elements: two numbers compare by the value of their
     * literal, and any other value compares with itself, which is what a set of strings needs.
     *
     * @param left  an element of the set
     * @param right the element it is compared with
     * @return the order of the two
     * @throws IllegalStateException if the two cannot be ordered, with the advice to the developer
     */
    static int compare(@Nullable Object left, @Nullable Object right) {
        if (left instanceof Number first && right instanceof Number second) {
            return compareNumbers(first, second);
        }
        if (left instanceof Comparable<?> comparable) {
            try {
                @SuppressWarnings("unchecked")
                Comparable<Object> order = (Comparable<Object>) comparable;
                return order.compareTo(right);
            } catch (ClassCastException notOrdered) {
                throw new IllegalStateException(ORDER, notOrdered);
            }
        }
        throw new IllegalStateException(ORDER);
    }

    /**
     * @param left  a number of the set
     * @param right the number it is compared with
     * @return the order of their values, whatever their classes
     */
    private static int compareNumbers(@NotNull Number left, @NotNull Number right) {
        try {
            return new BigDecimal(left.toString()).compareTo(new BigDecimal(right.toString()));
        } catch (NumberFormatException notADecimal) {
            // a NaN or an infinity, which has no decimal form: its own order is the only one
            return Double.compare(left.doubleValue(), right.doubleValue());
        }
    }

    /** Reads the array of the set with the order above, and writes it with the Gson of the user. */
    private static final class Adapter<T> extends TypeAdapter<T> {

        private final TypeAdapter<T> delegate;

        private final TypeAdapter<Object> elements;

        private Adapter(@NotNull TypeAdapter<T> delegate, @NotNull TypeAdapter<Object> elements) {
            this.delegate = delegate;
            this.elements = elements;
        }

        @Override
        public void write(@NotNull JsonWriter out, @Nullable T value) throws IOException {
            delegate.write(out, value);
        }

        @Override
        @SuppressWarnings("unchecked")
        public @Nullable T read(@NotNull JsonReader in) throws IOException {
            if (in.peek() == JsonToken.NULL) {
                in.nextNull();
                return null;
            }
            SortedSet<Object> set = new TreeSet<>(UntypedSortedSets::compare);
            in.beginArray();
            while (in.hasNext()) {
                Object element = elements.read(in);
                if (element instanceof Map<?, ?> || element instanceof Collection<?>) {
                    throw new IllegalStateException(SECTIONS);
                }
                set.add(element);
            }
            in.endArray();
            return (T) set;
        }
    }
}
