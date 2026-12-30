package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializer;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;

import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;

/** Distinguishes direct Gson registrations from factories that may wrap reflective reads. */
final class GsonRegisteredAdapters {

    private static final Class<?> TREE_ADAPTER = new GsonBuilder()
            .registerTypeAdapter(Probe.class, (JsonDeserializer<Probe>) (json, type, ctx) -> null)
            .create().getAdapter(Probe.class).getClass();

    private static final Field FACTORIES = accessibleField(GsonBuilder.class, "factories");

    private static final Field SERIALIZER = accessibleField(TREE_ADAPTER, "serializer");

    private static final Class<?> EXACT_FACTORY = factories(new GsonBuilder()
            .registerTypeAdapter(Probe.class, new TypeAdapter<Probe>() {
                @Override
                public void write(JsonWriter out, Probe value) {
                }

                @Override
                public Probe read(JsonReader in) {
                    return null;
                }
            })).stream().findFirst().map(Object::getClass).orElse(null);

    private final Gson supplied;
    private final List<TypeAdapterFactory> exactFactories;

    GsonRegisteredAdapters(Gson supplied) {
        this.supplied = supplied;
        exactFactories = factories(supplied.newBuilder()).stream()
                .filter(factory -> factory.getClass() == EXACT_FACTORY)
                .toList();
    }

    boolean isExplicit(Gson gson, Type type) {
        if (UntypedValues.rawOf(type) == null) {
            return false;
        }
        try {
            TypeToken<?> token = TypeToken.get(type);
            TypeAdapter<?> actual = gson.getAdapter(token);
            if (actual.getClass() == TREE_ADAPTER) {
                return true;
            }
            // An exact TypeAdapter registration returns the registered instance. A factory that
            // wraps it or the reflective adapter is free to do something else during the read.
            for (TypeAdapterFactory factory : exactFactories) {
                if (factory.create(gson, token) == actual) {
                    return true;
                }
            }
            if (FACTORIES == null && !GsonKeyDescriber.isReflective(actual)) {
                // In a closed Gson module, a direct registration still returns the same
                // instance in both Gsons. A factory with a shared adapter can do that too.
                return supplied.getAdapter(token) == actual && !isBuiltIn(token, actual);
            }
        } catch (RuntimeException unavailable) {
            // Gson may have read this value with a field adapter rather than an adapter for type.
        }
        return false;
    }

    private static final Gson DEFAULTS = new Gson();

    private static boolean isBuiltIn(TypeToken<?> token, TypeAdapter<?> actual) {
        try {
            return DEFAULTS.getAdapter(token) == actual;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    static boolean hasWriter(TypeAdapter<?> adapter) {
        if (adapter.getClass() != TREE_ADAPTER) {
            return !GsonKeyDescriber.isReflective(adapter);
        }
        try {
            return SERIALIZER != null && SERIALIZER.get(adapter) != null;
        } catch (IllegalAccessException inaccessible) {
            return false;
        }
    }

    private static Field accessibleField(Class<?> owner, String name) {
        try {
            // Gson exposes finished adapters but neither the origin of a raw TypeAdapter nor
            // whether a tree adapter was registered for one direction only.
            Field field = owner.getDeclaredField(name);
            return field.trySetAccessible() ? field : null;
        } catch (ReflectiveOperationException | RuntimeException inaccessible) {
            return null;
        }
    }

    private static List<TypeAdapterFactory> factories(GsonBuilder builder) {
        if (FACTORIES == null) {
            return List.of();
        }
        try {
            List<TypeAdapterFactory> result = new ArrayList<>();
            for (Object factory : (List<?>) FACTORIES.get(builder)) {
                if (factory instanceof TypeAdapterFactory registration) {
                    result.add(registration);
                }
            }
            return result;
        } catch (IllegalAccessException inaccessible) {
            return List.of();
        }
    }

    private static final class Probe {
    }
}
