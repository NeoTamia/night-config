package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializer;
import com.google.gson.TypeAdapter;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Type;

/** Distinguishes adapters that own a conversion from factories that may wrap Gson delegates. */
final class GsonRegisteredAdapters {

    private static final Gson DEFAULTS = new Gson();

    private static final Class<?> TREE_ADAPTER = new GsonBuilder()
            .registerTypeAdapter(Probe.class, (JsonDeserializer<Probe>) (json, type, ctx) -> null)
            .create().getAdapter(Probe.class).getClass();

    private static final Class<?> HIERARCHY_ADAPTER = new GsonBuilder()
            .registerTypeHierarchyAdapter(Probe.class, new TypeAdapter<Probe>() {
                @Override
                public void write(JsonWriter out, Probe value) {
                }

                @Override
                public Probe read(JsonReader in) {
                    return null;
                }
            }).create().getAdapter(Probe.class).getClass();

    private static final @Nullable Field SERIALIZER = accessibleField("serializer");
    private static final @Nullable Field DESERIALIZER = accessibleField("deserializer");
    private static final @Nullable Method DELEGATE = delegateMethod();

    private final Gson supplied;

    GsonRegisteredAdapters(Gson supplied) {
        this.supplied = supplied;
    }

    boolean ownsRead(Gson gson, Type type) {
        if (UntypedValues.rawOf(type) == null) {
            return false;
        }
        try {
            TypeToken<?> token = TypeToken.get(type);
            return ownsRead(token, gson.getAdapter(token));
        } catch (RuntimeException unavailable) {
            // Gson may have read this value with a field adapter rather than an adapter for type.
            return false;
        }
    }

    boolean ownsRead(TypeToken<?> type, TypeAdapter<?> adapter) {
        return ownsDirection(type, adapter, DESERIALIZER, true);
    }

    boolean ownsWrite(TypeToken<?> type, TypeAdapter<?> adapter) {
        return ownsDirection(type, adapter, SERIALIZER, false);
    }

    private boolean ownsDirection(TypeToken<?> type, TypeAdapter<?> adapter,
                                  @Nullable Field direction, boolean fallback) {
        while (adapter.getClass() == TREE_ADAPTER) {
            if (direction == null) {
                return fallback;
            }
            try {
                if (direction.get(adapter) != null) {
                    return true;
                }
                // A serializer and a deserializer can be registered separately. Gson tries
                // the earlier registration when the most recent one has no matching direction.
                if (DELEGATE == null) {
                    return fallback;
                }
                adapter = (TypeAdapter<?>) DELEGATE.invoke(adapter);
            } catch (IllegalAccessException inaccessible) {
                return fallback;
            } catch (InvocationTargetException unavailable) {
                // A missing direction may delegate to a type the reflective adapter cannot use.
                return false;
            }
        }
        return ownsBoth(type, adapter);
    }

    private boolean ownsBoth(TypeToken<?> type, TypeAdapter<?> adapter) {
        if (GsonKeyDescriber.isReflective(adapter)) {
            return false;
        }
        // Direct TypeAdapter registrations and factories returning a shared adapter reuse the
        // instance. Gson itself creates a fresh wrapper for hierarchy TypeAdapter registrations.
        if (adapter.getClass() != HIERARCHY_ADAPTER && supplied.getAdapter(type) != adapter) {
            return false;
        }
        try {
            TypeAdapter<?> builtIn = DEFAULTS.getAdapter(type);
            return adapter != builtIn
                    && (adapter.getClass() != HIERARCHY_ADAPTER
                        || builtIn.getClass() != HIERARCHY_ADAPTER);
        } catch (RuntimeException unavailable) {
            return true;
        }
    }

    private static @Nullable Field accessibleField(String name) {
        try {
            Field field = TREE_ADAPTER.getDeclaredField(name);
            return field.trySetAccessible() ? field : null;
        } catch (ReflectiveOperationException | RuntimeException inaccessible) {
            return null;
        }
    }

    private static @Nullable Method delegateMethod() {
        try {
            Method method = TREE_ADAPTER.getDeclaredMethod("delegate");
            return method.trySetAccessible() ? method : null;
        } catch (ReflectiveOperationException | RuntimeException inaccessible) {
            return null;
        }
    }

    private static final class Probe {
    }
}
