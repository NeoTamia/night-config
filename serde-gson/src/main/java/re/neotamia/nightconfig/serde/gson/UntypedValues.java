package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.reflect.TypeToken;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.SerdeException;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Set;

/**
 * Turns the sections Gson builds for untyped targets ({@code Object}, the values of a
 * {@code Map<String, Object>}) into configurations (FR-011, rule S1).
 * <p>
 * Gson gives a dictionary of its own package, which the fork must not hand to a user: the value
 * cannot be read through the API of the configurations, and that package is not exported by the
 * named module of Gson (research R18). Its {@code Object} adapter belongs to the built-in
 * factories that no module can override, so the conversion happens on the result of the read,
 * guided by the declared types: an {@code Object} value becomes a configuration (or a list, or the
 * scalar as it is), the values of a declared dictionary, collection or array are converted in
 * place. The key of a dictionary is the one Gson read, through the adapter of the declared type of
 * the keys, so a dictionary keyed by an enum or by a number finds its values whatever text the
 * configuration wrote.
 * <p>
 * A target whose type says nothing about its values holds values of type {@code Object}: a
 * wildcard ({@code List<?>}, {@code Map<String, ?>}), a dictionary or a collection declared raw,
 * and a type variable, resolved against the declaration it is read with ({@code Box<T>} read as
 * {@code Box<Object>}). A variable without a declaration falls back on its bound.
 * <p>
 * A field that carries {@code @JsonAdapter}, and a class whose annotation names a
 * {@code TypeAdapter}, a {@code JsonSerializer} or a {@code JsonDeserializer}, are left to their
 * adapter: the value it builds is not the dictionary of Gson. A class whose annotation names a
 * {@code TypeAdapterFactory} is converted like any other class, since such a factory may return
 * null, or the adapter of Gson, and leave the fields to Gson.
 * <p>
 * The conversion never writes into a container it did not create. Only the list Gson builds for an
 * untyped target is rebuilt, and only when one of its elements changed: a list, a set or a
 * dictionary of the developer keeps its class and its instance, even inside a shared static
 * dictionary. A read follows only the fields whose key the configuration carries at that level,
 * whether it fills a new instance or an existing one, so an object Gson built for a section keeps
 * the defaults its constructor set, and a read into an existing instance keeps the containers that
 * {@link #containersOfTheRead(Object, Set)} finds before it runs.
 * <p>
 * Four limits, documented in the README. The dictionary of a target declared as a {@code Map} stays
 * the map Gson chose (its declared type is a map, not a configuration, and its <em>values</em> are
 * configurations). At Gson 2.15.0, the dictionary of an untyped target is a
 * {@code java.util.LinkedHashMap}, the class of the dictionaries of the developers: every
 * dictionary of that class already in an untyped place before the conversion is converted, a
 * value an {@code InstanceCreator} set included, wherever it sits, which a read escapes for the
 * fields its configuration does not carry. A final field of a normal class is replaced, since Gson
 * sets it by reflection; only a value the JVM refuses to assign, a component of a record for
 * example, keeps the one Gson gave, and the containers it holds are converted in place, so the
 * elements of a list or of a dictionary of a record are configurations too. A static field is walked
 * only when the read names it, since the exclusions of the instance may keep the statics. A graph
 * deeper than {@link #MAX_DEPTH} levels is a {@link SerdeException}: a conversion with Gson is
 * recursive, and a deeper value would lose the stack instead of reporting the problem.
 * <p>
 * A configuration read this way is in memory: the format of the file is not reachable from an
 * adapter, which Gson builds once for the whole instance. The keys, their order and the values are
 * those of the file.
 */
final class UntypedValues {

    /**
     * The class of the dictionary Gson builds for an untyped target, probed once: only that class
     * is converted, so that a map of the developer is never replaced.
     */
    private static final Class<?> UNTYPED_MAP = new Gson().fromJson("{}", Object.class).getClass();

    /** The class of the list Gson builds for an untyped target, probed once. */
    private static final Class<?> UNTYPED_LIST = new Gson().fromJson("[]", Object.class).getClass();

    /** The deepest graph a conversion follows: a deeper value is an error, not a lost stack. */
    static final int MAX_DEPTH = 512;

    /**
     * The fields a conversion looks at, by class: the ones of the class and of its superclasses
     * that Gson can fill, which no annotation adapts. A static field is among them, since the
     * exclusions of the instance may keep the statics, and only a field the read names is walked
     * when it is static. A final field is among them too, and is walked without ever being
     * replaced: the components of a record cannot be set, but the containers they hold are the ones
     * Gson filled, and converting them in place is what gives a configuration. Computed once per
     * class, since a read of a file converts many values of the same ones.
     */
    private static final ClassValue<List<Field>> FIELDS = new ClassValue<>() {

        @Override
        protected List<Field> computeValue(Class<?> type) {
            List<Field> fields = new ArrayList<>();
            for (Class<?> current = type; current != null && current != Object.class;
                 current = current.getSuperclass()) {
                for (Field field : current.getDeclaredFields()) {
                    if (field.isSynthetic()
                            || adapted(field.getAnnotation(JsonAdapter.class))
                            || !field.trySetAccessible()) {
                        continue;
                    }
                    fields.add(field);
                }
            }
            return List.copyOf(fields);
        }
    };

    private UntypedValues() {
    }

    /**
     * The members of a read, level by level: the description of the type of an object says which
     * of its fields the member of the tree fills (contract key-access K1, E14).
     */
    interface Members {

        /** @return whether the registered adapter owns the value and its fields */
        default boolean isOpaque(@NotNull Type type) {
            return false;
        }

        /**
         * @param member the member of the tree the object comes from, or null when the read does
         *               not say where the object comes from
         * @param type   the declared type of the object
         * @return the member of the tree that fills each field of the object, by field, or
         *         null when the fields cannot be decided and every one of them has to be followed
         */
        @Nullable
        Map<Field, JsonElement> fieldsOf(@Nullable JsonElement member, @NotNull Type type);

        /**
         * @param name    a key of the tree, as the configuration writes it
         * @param keyType the declared type of the keys of the dictionary it belongs to
         * @return the key Gson reads that name as, or null when Gson cannot read it
         */
        @Nullable
        Object readKey(@NotNull String name, @NotNull Type keyType);

        /**
         * Reads a key exactly as the dictionary adapter of Gson does, with the adapter of the key
         * type and nothing else: a key that adapter reads as null is the null key of the
         * dictionary Gson built, never the constant whose text the name happens to be.
         *
         * @param name    a key of the tree, as the configuration writes it
         * @param keyType the declared type of the keys of the dictionary it belongs to
         * @return the key the adapter reads, possibly null
         * @throws RuntimeException when the adapter cannot read the name, which fails the read of
         *                          Gson too
         */
        @Nullable
        Object readKeyAsGson(@NotNull String name, @NotNull Type keyType);
    }

    /**
     * Converts the untyped values of a graph, leaving the containers that existed before the read
     * alone, and following only the fields the read fills, level by level: a read replaces the
     * fields whose key is in the configuration at that level and keeps the others, whose values
     * are the ones of the developer (E14).
     *
     * @param value   the value read by Gson, or the destination of a read into an existing
     *                instance
     * @param type    the declared type of the value
     * @param kept    the dictionaries and lists that existed before the read, by identity
     * @param member  the member of the tree the value comes from, or null when it comes from none
     * @param members the members of the read, which say what each level fills
     * @return the same graph, with the sections of the untyped values turned into configurations
     */
    static @Nullable Object toConfigValues(@Nullable Object value, @NotNull Type type,
                                           @NotNull Set<Object> kept, @Nullable JsonElement member,
                                           @NotNull Members members) {
        return convert(value, type, Map.of(), Collections.newSetFromMap(new IdentityHashMap<>()),
                kept, 0, member, members);
    }

    /**
     * The dictionaries and lists reachable from the fields a read may fill, by identity: the read
     * replaces those fields, so the containers they hold belong to the developer, and none of them
     * is converted (E14).
     *
     * @param value  the destination of a read, before it runs
     * @param fields the fields the read may fill, by java name, or null for all of them
     * @return the dictionaries and lists to leave as they are
     */
    static @NotNull Set<Object> containersOfTheRead(@NotNull Object value,
                                                    @Nullable Set<Field> fields) {
        Set<Object> found = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Field field : FIELDS.get(value.getClass())) {
            if (fields != null && !fields.contains(field)) {
                continue;
            }
            try {
                collectContainers(field.get(value), found, visited, 0);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // a field the fork cannot read holds no container the read could replace
            }
        }
        return found;
    }

    private static void collectContainers(Object value, Set<Object> found, Set<Object> visited,
                                          int depth) {
        if (value == null || depth > MAX_DEPTH || !visited.add(value)) {
            return;
        }
        if (value instanceof Map<?, ?> map) {
            found.add(value);
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                collectContainers(entry.getValue(), found, visited, depth + 1);
            }
            return;
        }
        if (value instanceof Collection<?> collection) {
            found.add(value);
            for (Object element : collection) {
                collectContainers(element, found, visited, depth + 1);
            }
            return;
        }
        if (value.getClass().isArray()) {
            for (int index = 0; index < Array.getLength(value); index++) {
                collectContainers(Array.get(value, index), found, visited, depth + 1);
            }
            return;
        }
        if (!hasFields(value.getClass())) {
            return;
        }
        for (Field field : FIELDS.get(value.getClass())) {
            try {
                collectContainers(field.get(value), found, visited, depth + 1);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // a field the fork cannot read holds no container it could replace
            }
        }
    }

    private static Object convert(Object value, Type type, Map<TypeVariable<?>, Type> variables,
                                  Set<Object> visited, Set<Object> kept, int depth,
                                  @Nullable JsonElement member, @NotNull Members members) {
        checkDepth(depth);
        Type resolved = resolve(type, variables);
        if (value == null || resolved == Object.class) {
            return toConfigurationValue(value, visited, kept, depth);
        }
        if (isLeaf(value)) {
            // a string, a number, a boolean, a character or a constant is a value of the
            // configuration as it is: it is neither walked nor recorded, which a primitive array
            // and a list of leaves would otherwise pay for every element (E14)
            return value;
        }
        if (adapted(resolved) || members.isOpaque(resolved)) {
            // An explicit adapter owns its result, even if a set element has no source member.
            return value;
        }
        if (!visited.add(value)) {
            return value;
        }
        if (resolved instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> rawClass) {
            Map<TypeVariable<?>, Type> context = variables(parameterized);
            if (Map.class.isAssignableFrom(rawClass)) {
                // the arguments of the class need not be those of its dictionary: a subclass may
                // declare its own (code review of the PR, comment 5091409332)
                Type[] mapArguments = superArguments(rawClass, resolved, Map.class);
                Type keyType = mapArguments == null || mapArguments.length < 2
                        ? Object.class : mapArguments[0];
                Type valueType = mapArguments == null || mapArguments.length < 2
                        ? Object.class : mapArguments[1];
                convertMapValues(value, keyType, valueType, context, visited, kept, depth, member,
                        members);
            } else if (Collection.class.isAssignableFrom(rawClass)) {
                // a class that only implements Iterable is an object like another: Gson builds it
                // from its fields, and those are the ones the conversion follows
                Type[] elementArguments = superArguments(rawClass, resolved, Collection.class);
                return convertElements(value,
                        elementArguments == null || elementArguments.length == 0
                                ? Object.class : elementArguments[0],
                        context, visited, kept, depth, member, members);
            } else if (hasFields(rawClass)) {
                convertFields(value, context, visited, kept, depth,
                        members.fieldsOf(member, resolved), members);
            }
            return value;
        }
        if (resolved instanceof GenericArrayType array) {
            return convertElements(value, array.getGenericComponentType(), variables, visited,
                    kept, depth, member, members);
        }
        if (resolved instanceof Class<?> rawClass) {
            if (rawClass.isArray()) {
                return convertElements(value, rawClass.getComponentType(), Map.of(), visited, kept,
                        depth, member, members);
            }
            if (Map.class.isAssignableFrom(rawClass)) {
                // a dictionary declared raw: its values are values of arbitrary type
                convertMapValues(value, Object.class, Object.class, Map.of(), visited, kept,
                        depth, member, members);
                return value;
            }
            if (Collection.class.isAssignableFrom(rawClass)) {
                // a collection declared as a class may still declare its element type, in the
                // supertype it extends (E14)
                Type[] elementArguments = superArguments(rawClass, resolved, Collection.class);
                return convertElements(value,
                        elementArguments == null || elementArguments.length == 0
                                ? Object.class : elementArguments[0],
                        Map.of(), visited, kept, depth, member, members);
            }
            if (hasFields(rawClass)) {
                convertFields(value, variables(resolved), visited, kept, depth,
                        members.fieldsOf(member, resolved), members);
            }
        }
        return value;
    }

    /**
     * @param type a declared type
     * @return true if the class of the type carries an adapter of its own, which decides the value
     */
    private static boolean adapted(Type type) {
        Class<?> raw = rawOf(type);
        return raw != null && adapted(raw.getAnnotation(JsonAdapter.class));
    }

    /**
     * @param annotation the annotation of a class or of a field, null without one
     * @return true if it names an adapter, a serializer or a deserializer, which decides what the
     *         value is: a factory may return null or the adapter of Gson, which reads the fields
     */
    /**
     * @param value a value of the graph
     * @return true if it is a value of the configuration as it is, which holds nothing to convert
     */
    private static boolean isLeaf(Object value) {
        return value instanceof String
                || value instanceof Number
                || value instanceof Boolean
                || value instanceof Character
                || value instanceof Enum<?>;
    }

    private static boolean adapted(@Nullable JsonAdapter annotation) {
        return annotation != null
                && !TypeAdapterFactory.class.isAssignableFrom(annotation.value());
    }

    static @Nullable Class<?> rawOf(Type type) {
        if (type instanceof Class<?> clazz) {
            return clazz;
        }
        if (type instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> raw) {
            return raw;
        }
        return null;
    }

    /**
     * @param depth the depth of the value in the graph
     * @throws SerdeException if the graph is deeper than {@link #MAX_DEPTH}, which a recursive
     *                        conversion with Gson cannot follow without losing its stack
     */
    private static void checkDepth(int depth) {
        if (depth > MAX_DEPTH) {
            throw new SerdeException("The untyped values of the read are nested more than "
                    + MAX_DEPTH + " levels deep, which Gson does not convert");
        }
    }

    /**
     * @param rawClass a class
     * @return true if the values it holds are the fields of an object, worth converting
     */
    private static boolean hasFields(Class<?> rawClass) {
        return !rawClass.isPrimitive() && rawClass != String.class && rawClass != Object.class
                && !rawClass.isEnum() && !Number.class.isAssignableFrom(rawClass)
                && !rawClass.isInterface() && !rawClass.isArray();
    }

    /**
     * Replaces the type variables and the wildcards of a declared type by what the declaration
     * says, so that a value of a wildcard, of a raw container or of a variable is a value of
     * {@code Object}.
     *
     * @param type      the declared type
     * @param variables the type arguments of the declaration, by variable
     * @return the type to work with
     */
    static Type resolve(Type type, Map<TypeVariable<?>, Type> variables) {
        return resolve(type, variables, new HashSet<>());
    }

    /**
     * @param type      the declared type
     * @param variables the type arguments of the declaration, by variable
     * @param followed  the variables this resolution already followed, which it removes on the way
     *                  back up: a mapping that comes back to one of them is a cycle
     * @return the type to work with
     */
    private static Type resolve(Type type, Map<TypeVariable<?>, Type> variables,
                                Set<TypeVariable<?>> followed) {
        if (type instanceof TypeVariable<?> variable) {
            Type declared = variables.get(variable);
            if (declared == null || declared == variable) {
                // a variable the declaration binds to itself, which `Box<T>` read as `Box<T>`
                // gives: followed, it resolves to itself for ever (comment 5092373558)
                return boundOf(variable);
            }
            if (!followed.add(variable)) {
                // a cycle of mappings, `A` to `B` and `B` to `A`, which `Pair<B, A>` gives: the
                // variable it comes back to stays as it is, and Gson builds the type
                // (comment 5092373558)
                return variable;
            }
            try {
                return resolve(declared, variables, followed);
            } finally {
                followed.remove(variable);
            }
        }
        if (type instanceof WildcardType wildcard) {
            Type[] upper = wildcard.getUpperBounds();
            return upper.length == 0 ? Object.class : resolve(upper[0], variables, followed);
        }
        if (type instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> raw) {
            Type[] arguments = parameterized.getActualTypeArguments();
            Type[] resolved = new Type[arguments.length];
            boolean changed = false;
            for (int i = 0; i < arguments.length; i++) {
                resolved[i] = resolve(arguments[i], variables, followed);
                changed |= resolved[i] != arguments[i];
            }
            return changed ? TypeToken.getParameterized(raw, resolved).getType() : type;
        }
        if (type instanceof GenericArrayType array) {
            Type component = resolve(array.getGenericComponentType(), variables, followed);
            return component == array.getGenericComponentType() ? type
                    : TypeToken.getArray(component).getType();
        }
        return type;
    }

    /**
     * @param variable a variable the declaration does not bind
     * @return its bound when a class can stand for it ({@code Object} when it declares none), the
     *         variable itself when its bound names it again ({@code T extends Comparable<T>}),
     *         which no class satisfies
     */
    private static Type boundOf(TypeVariable<?> variable) {
        Type[] bounds = variable.getBounds();
        if (bounds[0] instanceof Class<?> bound) {
            return bound;
        }
        // a bound such as `Comparable<T>`: replacing the variable by a class would give a type Gson
        // refuses, while the declaration of the field, with its variable, is one Gson builds
        // (code review of the PR, comment 5092373558)
        return variable;
    }

    /**
     * @param type a declared type
     * @return the type arguments of the declaration it names and of its superclasses, by variable
     */
    static Map<TypeVariable<?>, Type> variables(Type type) {
        Map<TypeVariable<?>, Type> variables = new HashMap<>();
        fill(type, variables);
        return variables;
    }

    /**
     * @param type      a declaration, its type arguments resolved against the one of its subclass
     * @param variables the type arguments collected so far, by variable
     */
    private static void fill(Type type, Map<TypeVariable<?>, Type> variables) {
        Class<?> raw;
        if (type instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> parameterizedRaw) {
            raw = parameterizedRaw;
            TypeVariable<?>[] parameters = raw.getTypeParameters();
            Type[] arguments = parameterized.getActualTypeArguments();
            for (int i = 0; i < parameters.length && i < arguments.length; i++) {
                variables.putIfAbsent(parameters[i], arguments[i]);
            }
        } else if (type instanceof Class<?> clazz) {
            // a class without type argument still inherits the declaration of its superclass
            raw = clazz;
        } else {
            return;
        }
        Type parent = raw.getGenericSuperclass();
        if (parent != null) {
            // the superclass declares its own variables, which the arguments of this one resolve
            fill(resolve(parent, variables), variables);
        }
    }

    /** An {@code Object} value: a section becomes a configuration, a list a list of them. */
    private static Object toConfigurationValue(Object value, Set<Object> visited,
                                               Set<Object> kept, int depth) {
        checkDepth(depth);
        if (value == null || value instanceof UnmodifiableConfig) {
            return value;
        }
        if (value.getClass() == UNTYPED_MAP) {
            if (kept.contains(value)) {
                // the dictionary was there before the read: it is not one Gson built
                return value;
            }
            Map<?, ?> map = (Map<?, ?>) value;
            if (!visited.add(map)) {
                return value;
            }
            Config config = Config.inMemory();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                config.set(List.of(String.valueOf(entry.getKey())),
                        toConfigurationValue(entry.getValue(), visited, kept, depth + 1));
            }
            return config;
        }
        if (value instanceof Collection<?> collection) {
            if (kept.contains(collection) || value.getClass() != UNTYPED_LIST) {
                // only the list Gson builds for an untyped target is converted, and a list that
                // was there before the read keeps its elements (E14)
                return value;
            }
            if (!visited.add(collection)) {
                return value;
            }
            List<Object> converted = new ArrayList<>(collection.size());
            boolean changed = false;
            for (Object element : collection) {
                Object convertedElement = toConfigurationValue(element, visited, kept, depth + 1);
                changed |= convertedElement != element;
                converted.add(convertedElement);
            }
            // the same list when no element changed, so a read never replaces what it leaves
            return changed ? converted : value;
        }
        return value;
    }

    private static void convertMapValues(Object value, Type keyType, Type valueType,
                                         Map<TypeVariable<?>, Type> variables,
                                         Set<Object> visited, Set<Object> kept, int depth,
                                         @Nullable JsonElement member, @NotNull Members members) {
        if (!(value instanceof Map<?, ?> map) || kept.contains(value)) {
            // the read did not create this dictionary: it belongs to the developer
            return;
        }
        JsonObject tree = member instanceof JsonObject object ? object : null;
        Map<Object, JsonElement> children = childrenOf(tree, keyType, members);
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            JsonElement child = childOf(tree, children, entry.getKey());
            Object converted = convert(entry.getValue(), valueType, variables, visited, kept,
                    depth + 1, child, members);
            if (converted == entry.getValue()) {
                continue;
            }
            setValue(entry, converted);
        }
    }

    /**
     * The members of a dictionary, by the key Gson read them as: an enum key is written under its
     * {@code @SerializedName}, a number under any text the configuration gave it, so the text of
     * the java key is not the text of the tree.
     *
     * @param tree    the member of the tree the dictionary comes from, or null
     * @param keyType the declared type of its keys
     * @param members the members of the read
     * @return the member of the tree of each key, by that key, or null when the text of a key has
     *         to be used as it is
     */
    private static @Nullable Map<Object, JsonElement> childrenOf(@Nullable JsonObject tree,
                                                                 @NotNull Type keyType,
                                                                 @NotNull Members members) {
        if (tree == null || keyType == String.class) {
            return null;
        }
        Map<Object, JsonElement> children = new HashMap<>(tree.size());
        for (Map.Entry<String, JsonElement> member : tree.entrySet()) {
            // only the adapter decides, as in the dictionary Gson built: a name it reads as null is
            // the null key, so it never takes the place of the constant its text names (code
            // review of the PR, comment 5092509004)
            Object key;
            try {
                key = members.readKeyAsGson(member.getKey(), keyType);
            } catch (RuntimeException unreadable) {
                continue;
            }
            children.putIfAbsent(key, member.getValue());
        }
        return children;
    }

    /**
     * @param tree     the member of the tree the dictionary comes from, or null
     * @param children its members by key, or null when the text of the key is its member
     * @param key      a key of the dictionary
     * @return the member of the tree the value of the key comes from, or null
     */
    private static @Nullable JsonElement childOf(@Nullable JsonObject tree,
                                                 @Nullable Map<Object, JsonElement> children,
                                                 @Nullable Object key) {
        if (tree == null) {
            return null;
        }
        if (children != null) {
            JsonElement member = children.get(key);
            if (member != null) {
                return member;
            }
        }
        return tree.get(String.valueOf(key));
    }

    private static Object convertElements(Object value, Type elementType,
                                        Map<TypeVariable<?>, Type> variables,
                                        Set<Object> visited, Set<Object> kept, int depth,
                                        @Nullable JsonElement member, @NotNull Members members) {
        if (!holdsUntyped(elementType, variables)) {
            // a value of a declared type that holds no untyped value has nothing to convert, so a
            // container of them is not walked at all (E14)
            return value;
        }
        if (value instanceof List<?> list) {
            if (kept.contains(value)) {
                // the read did not create this list: it belongs to the developer
                return value;
            }
            JsonArray tree = member instanceof JsonArray array ? array : null;
            ListIterator<?> elements = list.listIterator();
            for (int index = 0; elements.hasNext(); index++) {
                Object element = elements.next();
                JsonElement child = tree == null || index >= tree.size() ? null : tree.get(index);
                Object converted = convert(element, elementType, variables, visited, kept,
                        depth + 1, child, members);
                if (converted != element) {
                    setNext(list, elements, index, converted);
                }
            }
            return value;
        }
        if (value.getClass().isArray()) {
            JsonArray tree = member instanceof JsonArray array ? array : null;
            for (int i = 0; i < Array.getLength(value); i++) {
                JsonElement child = tree == null || i >= tree.size() ? null : tree.get(i);
                Object converted = convert(Array.get(value, i), elementType, variables, visited,
                        kept, depth + 1, child, members);
                if (converted != Array.get(value, i)) {
                    try {
                        Array.set(value, i, converted);
                    } catch (RuntimeException ignored) {
                        // an array of another element type keeps the value Gson gave it
                    }
                }
            }
            return value;
        }
        if (!(value instanceof Collection<?> collection) || kept.contains(value)) {
            return value;
        }
        // a collection that is not a list cannot be walked in place: the elements are converted
        // into a collection of the same kind, and the original is kept when nothing changed
        // a set orders or drops its elements itself, so the index of an element says nothing of the
        // member it was read from: none is followed (code review of the PR, comments 5092373579 and
        // 5092561437)
        JsonArray tree = collection instanceof Set<?> || !(member instanceof JsonArray array)
                ? null : array;
        List<Object> converted = new ArrayList<>(collection.size());
        boolean changed = false;
        int index = 0;
        for (Object element : collection) {
            JsonElement child = tree == null || index >= tree.size() ? null : tree.get(index);
            Object next = convert(element, elementType, variables, visited, kept, depth + 1, child,
                    members);
            changed |= next != element;
            converted.add(next);
            index++;
        }
        if (!changed) {
            return value;
        }
        Collection<Object> rebuilt = collectionLike(collection);
        rebuilt.addAll(converted);
        return rebuilt;
    }

    /**
     * @param source a collection of the developer or of Gson
     * @return an empty collection of the same kind, which accepts the converted elements
     * @throws SerdeException if the collection cannot be built again, since the elements it would
     *                        lose are the ones the read converted: a silent loss breaks rule D1
     *                        (code review of the PR, comment 5092373583)
     */
    @SuppressWarnings("unchecked")
    private static Collection<Object> collectionLike(Collection<?> source) {
        try {
            return (Collection<Object>) source.getClass().getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException | RuntimeException cannotBeBuilt) {
            throw new SerdeException("The collection of the read, a " + source.getClass().getName()
                    + ", cannot be built again to hold the elements the conversion changed:"
                    + " declare a collection the engine can build, or one whose elements it does"
                    + " not convert (E14)", cannotBeBuilt);
        }
    }

    /**
     * The type arguments of a dictionary or of a collection, seen from a subclass: the class of the
     * value may declare arguments of its own, and the dictionary is one of its supertypes.
     *
     * @param raw    the class of the declared type
     * @param type   the declared type
     * @param viewed the supertype whose arguments are wanted
     * @return the arguments of the supertype, or {@code null} when one of its supertypes hides it
     */
    private static @Nullable Type[] superArguments(@NotNull Class<?> raw, @NotNull Type type,
                                                  @NotNull Class<?> viewed) {
        if (raw == viewed) {
            return type instanceof ParameterizedType parameterized
                    ? parameterized.getActualTypeArguments() : new Type[0];
        }
        return walkSupertype(raw, variables(type), viewed);
    }

    private static @Nullable Type[] walkSupertype(Class<?> raw,
                                                  Map<TypeVariable<?>, Type> variables,
                                                  Class<?> viewed) {
        List<Type> parents = new ArrayList<>(Arrays.asList(raw.getGenericInterfaces()));
        if (raw.getGenericSuperclass() != null) {
            parents.add(raw.getGenericSuperclass());
        }
        for (Type parent : parents) {
            Class<?> parentRaw = rawOf(parent);
            if (parentRaw == null || !viewed.isAssignableFrom(parentRaw)) {
                continue;
            }
            Type resolvedParent = variables.isEmpty() ? parent : resolve(parent, variables);
            if (parentRaw == viewed) {
                return resolvedParent instanceof ParameterizedType parameterized
                        ? parameterized.getActualTypeArguments() : new Type[0];
            }
            Type[] deeper = walkSupertype(parentRaw, variables(resolvedParent), viewed);
            if (deeper != null) {
                return deeper;
            }
        }
        return null;
    }

    private static void convertFields(Object value, Map<TypeVariable<?>, Type> variables,
                                      Set<Object> visited, Set<Object> kept, int depth,
                                      @Nullable Map<Field, JsonElement> fields,
                                      @NotNull Members members) {
        for (Field field : FIELDS.get(value.getClass())) {
            JsonElement member = fields == null ? null : fields.get(field);
            if (fields == null && Modifier.isStatic(field.getModifiers())) {
                // Gson binds a static field only when the exclusions of the instance keep it, and
                // the description says which: without it, only a field the read names is walked
                continue;
            }
            if (fields != null && member == null) {
                // the read does not fill this field: its value belongs to the developer
                continue;
            }
            try {
                Object current = field.get(value);
                Object converted = convert(current, field.getGenericType(), variables, visited,
                        kept, depth + 1, member, members);
                if (converted != current) {
                    // a final field of a normal class is set by Gson itself, so the conversion
                    // replaces it too: only a component of a record, a static final, or anything
                    // else the JVM refuses keeps the value Gson gave it, and a container it holds
                    // was converted in place by the walk above (E14)
                    trySet(field, value, converted);
                }
            } catch (SerdeException exception) {
                throw exception;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // a field the fork cannot replace keeps the value Gson gave it
            }
        }
    }

    private static void trySet(Field field, Object instance, Object value) {
        try {
            field.set(instance, value);
        } catch (ReflectiveOperationException | RuntimeException refused) {
            // a record component, a static final, a hidden class: the field keeps the value Gson
            // gave it, and the containers it holds were converted in place
        }
    }

    @SuppressWarnings("unchecked")
    private static void setValue(Map.Entry<?, ?> entry, Object value) {
        // the value replaces the one of the entry in place: a put of the same key on an access
        // ordered dictionary moves the entry, and the order of the read is lost (E14)
        try {
            ((Map.Entry<Object, Object>) entry).setValue(value);
        } catch (RuntimeException immutable) {
            // an immutable dictionary keeps the value Gson gave it
        }
    }

    @SuppressWarnings("unchecked")
    private static void setNext(List<?> list, ListIterator<?> iterator, int index, Object value) {
        try {
            ((ListIterator<Object>) iterator).set(value);
        } catch (UnsupportedOperationException unsupported) {
            // Snapshot iterators cannot replace elements even when the list can.
            try {
                ((List<Object>) list).set(index, value);
            } catch (UnsupportedOperationException immutable) {
                // An immutable list keeps the value Gson gave it.
            }
        }
    }

    /**
     * @param type      the declared type of the elements of a container
     * @param variables the type arguments of the declaration, by variable
     * @return true if one of them can hold an untyped value, which the conversion may turn into a
     *         configuration: a value of no declared type, a container, or an object of its fields
     */
    private static boolean holdsUntyped(Type type, Map<TypeVariable<?>, Type> variables) {
        Type resolved = resolve(type, variables);
        if (resolved == Object.class) {
            return true;
        }
        if (resolved instanceof ParameterizedType || resolved instanceof GenericArrayType) {
            return true;
        }
        if (resolved instanceof Class<?> raw) {
            return raw.isArray()
                    || Map.class.isAssignableFrom(raw)
                    || Collection.class.isAssignableFrom(raw)
                    || hasFields(raw) && !UnmodifiableConfig.class.isAssignableFrom(raw);
        }
        // a variable or a wildcard that no declaration binds: the walk decides
        return true;
    }
}
