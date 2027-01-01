package re.neotamia.nightconfig.serde.gson;

import com.google.gson.FieldNamingStrategy;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.TypeAdapter;
import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.serde.KeyEntry;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.core.serde.TypeKeys;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The key access of the Gson engine (research R12; contract key-access K1 to K3 and K5).
 * <p>
 * The keys come from the candidate fields of {@link GsonFields}, and the exclusions come from what
 * Gson does rather than from a recomputation of its rules: {@link GsonFieldProbe} observes the keys
 * Gson writes for a fresh instance, and the keys it skips on read. A type is a section when its
 * adapter is the built-in one, which a throwaway {@link Gson} gives; a type whose adapter is
 * another
 * one belongs to the developer, and is an {@link TypeKeys.Value.Reason#ADAPTER opaque value}.
 * <p>
 * The limits are the ones of the probe (research R12): a class Gson cannot instantiate, or whose
 * constructor refuses the default values, cannot be described, and the {@link SerdeException} names
 * the class and the limit.
 * <p>
 * A dynamic type ({@link JsonElement}, {@code Object}) is described as a
 * {@link TypeKeys.Value.Reason#SCALAR single value}, which reads as "not described key by key":
 * Gson writes such a value by its runtime class, as a section when the value is an object or a
 * dictionary, and no description can name its keys before the value exists. An integrator treats it
 * as opaque, and the limit is in the contract and in E14.
 */
final class GsonKeyDescriber {

    private final Gson gson;

    private final GsonFieldProbe probe;

    /**
     * A default Gson, which gives the built-in adapters the engine compares with the ones of the
     * derived instance. One per describer: the comparison runs for every type described.
     */
    private final Gson defaults = new Gson();

    /**
     * @param gson the derived instance of the engine, never that of the developer
     */
    GsonKeyDescriber(@NotNull Gson gson) {
        this.gson = gson;
        this.probe = new GsonFieldProbe(gson);
    }

    /**
     * @param type the type to describe
     * @return how the engine writes values of this type
     * @throws SerdeException if Gson cannot describe the type key by key (rule K5)
     */
    @NotNull
    TypeKeys describe(@NotNull Type type) {
        try {
            return describeSafely(type);
        } catch (SerdeException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new SerdeException("Cannot describe " + type.getTypeName()
                    + " with Gson: " + exception.getMessage(), exception);
        }
    }

    private TypeKeys describeSafely(Type type) {
        // the body of an enum constant is an anonymous subclass of the enum: its constants are
        // those of the enum, and Gson writes them as such
        Class<?> raw = UnnamedClasses.enumDeclaration(rawType(type));
        TypeAdapter<?> actual = gson.getAdapter(TypeToken.get(type));
        if (raw.isEnum()) {
            return isBuiltIn(type, actual)
                    ? new TypeKeys.EnumConstants(type, writtenNames(raw, actual))
                    : new TypeKeys.Value(type, TypeKeys.Value.Reason.ADAPTER);
        }
        if (Map.class.isAssignableFrom(raw)) {
            return singleValue(type, actual, TypeKeys.Value.Reason.MAP);
        }
        if (Collection.class.isAssignableFrom(raw) || Iterable.class.isAssignableFrom(raw)
                || raw.isArray()) {
            return singleValue(type, actual, TypeKeys.Value.Reason.COLLECTION);
        }
        if (!isBuiltIn(type, actual)) {
            return new TypeKeys.Value(type, TypeKeys.Value.Reason.ADAPTER);
        }
        if (!raw.isRecord() && (isScalar(raw) || !isReflective(actual))) {
            return new TypeKeys.Value(type, TypeKeys.Value.Reason.SCALAR);
        }
        return new TypeKeys.Section(type, entries(type, raw));
    }

    private TypeKeys singleValue(Type type, TypeAdapter<?> actual, TypeKeys.Value.Reason reason) {
        if (!isBuiltIn(type, actual)) {
            return new TypeKeys.Value(type, TypeKeys.Value.Reason.ADAPTER);
        }
        return new TypeKeys.Value(type, reason);
    }

    private List<KeyEntry> entries(Type type, Class<?> raw) {
        // the read is observed for every candidate, statics included: a static field is not a key
        // by default, and is one as soon as the exclusions of the instance keep it on one side
        List<GsonFields.Candidate> candidates = GsonFields.candidates(gson, type);
        // an annotation of the default engine that changes a key or the presence of a field is
        // refused before the probe, which would not observe it (FR-019, rule K5)
        for (GsonFields.Candidate candidate : candidates) {
            DefaultEngineAnnotations.refuse(raw, candidate.field(), candidate.key());
        }
        // one fresh instance gives both what Gson writes and the fields that hold it
        GsonFieldProbe.Written observed = probe.writtenOf(type);
        Set<String> written = observed.keys();
        Set<String> skipped = probe.skippedOnRead(type, candidates.stream()
                .map(GsonFields.Candidate::key).toList());
        // a field that holds its own instance in the fresh object is omitted by Gson for its
        // value, not by an exclusion: Gson writes it as soon as the value is another one
        Set<String> selfReferences = observed.selfReferences();
        List<KeyEntry> entries = new ArrayList<>(candidates.size());
        for (GsonFields.Candidate candidate : candidates) {
            if (Modifier.isStatic(candidate.field().getModifiers())
                    && !written.contains(candidate.key())
                    && skipped.contains(candidate.key())) {
                // a static field neither written nor read is not a key at all
                continue;
            }
            entries.add(new KeyEntry(candidate.javaName(), kindOf(raw), candidate.key(),
                    alternateKeys(candidate), candidate.valueType(),
                    skipOnWrite(candidate, written, selfReferences),
                    skipped.contains(candidate.key()) ? KeyEntry.Skip.ALWAYS : KeyEntry.Skip.NEVER,
                    candidate.field()));
        }
        return entries;
    }

    private static KeyEntry.Skip skipOnWrite(GsonFields.Candidate candidate, Set<String> written,
                                             Set<String> selfReferences) {
        if (written.contains(candidate.key())) {
            return KeyEntry.Skip.NEVER;
        }
        return selfReferences.contains(candidate.javaName())
                ? KeyEntry.Skip.CONDITIONAL : KeyEntry.Skip.ALWAYS;
    }

    private static KeyEntry.Kind kindOf(Class<?> raw) {
        return raw.isRecord() ? KeyEntry.Kind.RECORD_COMPONENT : KeyEntry.Kind.FIELD;
    }

    /**
     * The names accepted on read in addition to the key: the {@code alternate} names of
     * {@code @SerializedName}, or, for a field without it, those the naming strategy declares from
     * Gson 2.13.1. Gson reads one or the other, never both, so the description does the same.
     *
     * @param candidate a candidate field
     * @return the alternate names, without the key and without duplicates
     */
    private List<String> alternateKeys(GsonFields.Candidate candidate) {
        if (candidate.field().getAnnotation(SerializedName.class) != null) {
            return candidate.alternateKeys();
        }
        List<String> alternates = new ArrayList<>(candidate.alternateKeys());
        for (String alternate : strategyAlternates(candidate.field())) {
            if (!alternate.isEmpty() && !alternate.equals(candidate.key())
                    && !alternates.contains(alternate)) {
                alternates.add(alternate);
            }
        }
        return alternates;
    }

    private List<String> strategyAlternates(Field field) {
        if (ALTERNATE_NAMES == null) {
            return List.of();
        }
        FieldNamingStrategy strategy = gson.fieldNamingStrategy();
        try {
            Object value = ALTERNATE_NAMES.invoke(strategy, field);
            if (value instanceof List<?> names) {
                List<String> alternates = new ArrayList<>(names.size());
                for (Object name : names) {
                    if (name instanceof String text) {
                        alternates.add(text);
                    }
                }
                return alternates;
            }
        } catch (ReflectiveOperationException | RuntimeException exception) {
            // a strategy that refuses the call gives no alternate name: the keys stay those of Gson
        }
        return List.of();
    }

    /**
     * @return the method {@code alternateNames(Field)} of the naming strategy, or null when the
     *         bound of Gson in use has none
     */
    private static @Nullable Method alternateNamesMethod() {
        try {
            return FieldNamingStrategy.class.getMethod("alternateNames", Field.class);
        } catch (NoSuchMethodException exception) {
            return null;
        }
    }

    private static Map<Enum<?>, String> writtenNames(Class<?> raw, TypeAdapter<?> adapter) {
        Map<Enum<?>, String> names = new LinkedHashMap<>();
        for (Object constant : raw.getEnumConstants()) {
            JsonElement written = writeConstant(adapter, constant);
            names.put((Enum<?>) constant, written.isJsonPrimitive() ? written.getAsString()
                    : written.toString());
        }
        return names;
    }

    @SuppressWarnings("unchecked")
    private static JsonElement writeConstant(TypeAdapter<?> adapter, Object constant) {
        return ((TypeAdapter<Object>) adapter).toJsonTree(constant);
    }

    /**
     * The comparisons below ask a plain Gson, whose version is not the one of the derived instance:
     * a type whose {@code @Since} and {@code @Until} exclude one of two fields of the same key
     * cannot be adapted by it, since without a version it keeps both and refuses the duplicate key.
     * The reflective adapter of a plain Gson is therefore observed on a class that always has it,
     * and the adapter of the type is only asked of the plain Gson when it can answer.
     *
     * @param type   a type
     * @param actual its adapter in the derived instance
     * @return true if the adapter is the one a default Gson gives, therefore not one of the
     *         developer
     */
    private boolean isBuiltIn(Type type, TypeAdapter<?> actual) {
        Class<?> derived = unwrap(actual).getClass();
        if (derived == REFLECTIVE_ADAPTER) {
            return true;
        }
        try {
            return derived == defaults.getAdapter(TypeToken.get(type)).getClass();
        } catch (RuntimeException exception) {
            // the plain Gson cannot adapt the type (a duplicate key under no version, for
            // example): only the reflective adapter above is known not to be one of the developer
            return false;
        }
    }

    /**
     * @param adapter an adapter of the engine
     * @return the adapter it wraps, when it is one of the wrappers this module registers
     */
    private static TypeAdapter<?> unwrap(TypeAdapter<?> adapter) {
        TypeAdapter<?> unwrapped = StrictEnums.wrapped(adapter);
        if (unwrapped != null) {
            return unwrapped;
        }
        TypeAdapter<?> integral = IntegralNumbers.wrapped(adapter);
        if (integral != null) {
            return integral;
        }
        TypeAdapter<?> sorted = UntypedSortedSets.wrapped(adapter);
        return sorted != null ? sorted : adapter;
    }

    /**
     * @param actual the adapter of the type in the derived instance
     * @return true if it is the reflective adapter, therefore if the type is a section rather than
     *         a value its own adapter writes
     */
    static boolean isReflective(TypeAdapter<?> actual) {
        return unwrap(actual).getClass() == REFLECTIVE_ADAPTER;
    }

    /** The adapter used for an ordinary class with no registered adapter. */
    private static final Class<?> REFLECTIVE_ADAPTER =
            new Gson().getAdapter(PlainProbe.class).getClass();

    /**
     * The method a naming strategy declares from Gson 2.13.1, resolved on the interface once: an
     * implementation of the developer may be a non-public class of another package, which the
     * lookup on its own class cannot reach (the exception is otherwise swallowed and no alternate
     * name is seen).
     */
    private static final @Nullable Method ALTERNATE_NAMES = alternateNamesMethod();

    /** A class a default Gson can only write with its reflective adapter. */
    private static final class PlainProbe {
        @SuppressWarnings("unused")
        int value;
    }

    /**
     * The classes Gson writes as one value with its own adapter. A {@code Number} subclass of the
     * developer is not one of them: without an adapter, Gson writes its fields, and the test below
     * on the reflective adapter is what answers for the numbers of Gson itself, {@code BigInteger}
     * and the other classes Gson has an adapter for.
     *
     * @param raw the class of the type
     * @return true if Gson writes it as one value whatever the instance
     */
    private static boolean isScalar(Class<?> raw) {
        return raw.isPrimitive()
                || raw == String.class
                || raw == Character.class
                || raw == Boolean.class
                || raw == Byte.class
                || raw == Short.class
                || raw == Integer.class
                || raw == Long.class
                || raw == Float.class
                || raw == Double.class
                || raw == Object.class
                || JsonElement.class.isAssignableFrom(raw);
    }

    private static Class<?> rawType(Type type) {
        if (type instanceof Class<?> clazz) {
            return clazz;
        }
        if (type instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> clazz) {
            return clazz;
        }
        try {
            return TypeToken.get(type).getRawType();
        } catch (RuntimeException exception) {
            throw new SerdeException("Cannot describe the type " + type.getTypeName()
                    + ": its class is unknown", exception);
        }
    }
}
