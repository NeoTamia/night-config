package re.neotamia.nightconfig.serde.jackson;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.AnnotationIntrospector;
import tools.jackson.databind.BeanDescription;
import tools.jackson.databind.SerializationConfig;
import tools.jackson.databind.introspect.AnnotatedClass;
import tools.jackson.databind.introspect.AnnotatedField;
import tools.jackson.databind.introspect.AnnotatedMember;
import tools.jackson.databind.introspect.AnnotatedMethod;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.BeanPropertyWriter;
import tools.jackson.databind.ser.ValueSerializerModifier;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Puts the properties of a class back in the order of the default engine (research R7, contract
 * engine-modules J3): the fields of the most derived class first, then those of its superclasses,
 * each in declaration order; the properties without a field come last, in the order of Jackson.
 * Jackson 3 sorts the properties alphabetically by default, and puts the fields of a superclass
 * first, which neither setting can undo.
 * <p>
 * An explicit order is respected: a {@code @JsonPropertyOrder} with names or {@code alphabetic},
 * or a {@code @JsonProperty(index = ...)} on one of the properties, and the order is then the one
 * of Jackson.
 */
final class DeclarationOrder {

    /** The name of the module, so that it is registered once. */
    static final String MODULE_NAME = "night-config-declaration-order";

    private DeclarationOrder() {
    }

    /**
     * @return a module that orders the properties of every class
     */
    static @NotNull SimpleModule module() {
        return new SimpleModule(MODULE_NAME).setSerializerModifier(new Modifier());
    }

    /**
     * @param config the configuration of the mapper
     * @param info   the annotated class
     * @return true if the class asks for an order of its own
     */
    static boolean hasExplicitOrder(@NotNull SerializationConfig config,
                                    @NotNull AnnotatedClass info) {
        AnnotationIntrospector introspector = config.getAnnotationIntrospector();
        if (introspector == null) {
            return false;
        }
        String[] names = introspector.findSerializationPropertyOrder(config, info);
        if (names != null && names.length > 0) {
            return true;
        }
        return Boolean.TRUE.equals(introspector.findSerializationSortAlphabetically(config, info));
    }

    /**
     * The fields of a class in the order of the default engine: the class, then its superclasses.
     *
     * @param type a class
     * @return its fields, most derived class first, in declaration order
     */
    static @NotNull List<Field> fieldsOf(@NotNull Class<?> type) {
        List<Field> fields = new ArrayList<>();
        for (Class<?> current = type; current != null && current != Object.class;
             current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (!field.isSynthetic()) {
                    fields.add(field);
                }
            }
        }
        return fields;
    }

    /**
     * The field behind a property: the field itself, or the field an accessor is named after.
     *
     * @param type   the class of the bean
     * @param member the member of the property, possibly null
     * @return the field, or null for a property without one
     */
    static @Nullable Field fieldOf(@NotNull Class<?> type, @Nullable AnnotatedMember member) {
        if (member instanceof AnnotatedField field) {
            return field.getAnnotated();
        }
        if (member instanceof AnnotatedMethod method) {
            // the name of the method first: the accessor of a record is named after its component
            // (`settings()`, `isEnabled()`), and a prefix is only stripped when no field has that
            // name (review of Phase 6)
            Field named = fieldNamed(type, method.getAnnotated().getName());
            if (named != null) {
                return named;
            }
            String stripped = withoutPrefix(method.getAnnotated());
            return stripped == null ? null : fieldNamed(type, stripped);
        }
        return null;
    }

    private static @Nullable Field fieldNamed(Class<?> type, String name) {
        for (Field field : fieldsOf(type)) {
            if (field.getName().equals(name)) {
                return field;
            }
        }
        return null;
    }

    private static @Nullable String withoutPrefix(Method method) {
        String name = method.getName();
        for (String prefix : new String[] {"get", "set", "is"}) {
            if (name.length() > prefix.length() && name.startsWith(prefix)) {
                String rest = name.substring(prefix.length());
                return Character.toLowerCase(rest.charAt(0)) + rest.substring(1);
            }
        }
        return null;
    }

    /**
     * @param type   the class of the bean
     * @param fields its fields in the order of the default engine
     * @param member the member of a property
     * @return the rank of the property: the position of its field, or after every field
     */
    static int rankOf(@NotNull Class<?> type, @NotNull List<Field> fields,
                      @Nullable AnnotatedMember member) {
        Field field = fieldOf(type, member);
        int index = field == null ? -1 : fields.indexOf(field);
        return index < 0 ? Integer.MAX_VALUE : index;
    }

    private static final class Modifier extends ValueSerializerModifier {

        private static final long serialVersionUID = 1L;

        @Override
        public List<BeanPropertyWriter> orderProperties(SerializationConfig config,
                                                        BeanDescription.Supplier beanDesc,
                                                        List<BeanPropertyWriter> properties) {
            if (properties.size() < 2) {
                return properties;
            }
            for (BeanPropertyWriter property : properties) {
                if (property.getMetadata().getIndex() != null) {
                    return properties;
                }
            }
            BeanDescription description = beanDesc.get();
            if (hasExplicitOrder(config, description.getClassInfo())) {
                return properties;
            }
            Class<?> type = description.getBeanClass();
            List<Field> fields = fieldsOf(type);
            List<BeanPropertyWriter> ordered = new ArrayList<>(properties);
            // a stable sort: the properties without a field keep the order of Jackson
            ordered.sort(Comparator.comparingInt(property ->
                    rankOf(type, fields, property.getMember())));
            return ordered;
        }
    }
}
