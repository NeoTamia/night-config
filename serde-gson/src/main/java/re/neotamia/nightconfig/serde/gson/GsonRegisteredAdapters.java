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
    private final @Nullable Field serializer;
    private final @Nullable Field deserializer;
    private final @Nullable Method delegate;

    GsonRegisteredAdapters(Gson supplied) {
        this(supplied, SERIALIZER, DESERIALIZER, DELEGATE);
    }

    GsonRegisteredAdapters(Gson supplied, @Nullable Field serializer,
                           @Nullable Field deserializer, @Nullable Method delegate) {
        this.supplied = supplied;
        this.serializer = serializer;
        this.deserializer = deserializer;
        this.delegate = delegate;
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
        return ownsDirection(type, adapter, deserializer);
    }

    boolean ownsWrite(TypeToken<?> type, TypeAdapter<?> adapter) {
        return ownsDirection(type, adapter, serializer);
    }

    private boolean ownsDirection(TypeToken<?> type, TypeAdapter<?> adapter,
                                  @Nullable Field direction) {
        int delegated = 0;
        while (adapter.getClass() == TREE_ADAPTER) {
            if (direction == null) {
                return true;
            }
            try {
                if (direction.get(adapter) != null) {
                    return true;
                }
                // A serializer and a deserializer can be registered separately. Gson tries
                // the earlier registration when the most recent one has no matching direction.
                if (delegate == null) {
                    return true;
                }
                adapter = (TypeAdapter<?>) delegate.invoke(adapter);
                delegated++;
            } catch (IllegalAccessException inaccessible) {
                return true;
            } catch (InvocationTargetException unavailable) {
                // A missing direction may delegate to a type the reflective adapter cannot use.
                return false;
            }
        }
        return ownsBoth(type, adapter, delegated);
    }

    private boolean ownsBoth(TypeToken<?> type, TypeAdapter<?> adapter, int delegated) {
        if (GsonKeyDescriber.isReflective(adapter)) {
            return false;
        }
        // Direct TypeAdapter registrations and factories returning a shared adapter reuse the
        // instance. Gson itself creates a fresh wrapper for hierarchy TypeAdapter registrations.
        if (adapter.getClass() != HIERARCHY_ADAPTER && !isShared(type, adapter, delegated)) {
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

    private boolean isShared(TypeToken<?> type, TypeAdapter<?> adapter, int delegated) {
        TypeAdapter<?> original = supplied.getAdapter(type);
        try {
            // Compare the same registration in both Gsons, including when a one-direction
            // tree registration delegates to an earlier TypeAdapter.
            for (int step = 0; step < delegated; step++) {
                if (delegate == null || original.getClass() != TREE_ADAPTER) {
                    return false;
                }
                original = (TypeAdapter<?>) delegate.invoke(original);
            }
            return original == adapter;
        } catch (ReflectiveOperationException unavailable) {
            return false;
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
