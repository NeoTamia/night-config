package re.neotamia.nightconfig.serde.gson.other;

import com.google.gson.FieldNamingStrategy;

import java.lang.reflect.Field;
import java.util.List;

/**
 * The naming strategies another package can give to an engine, one of them of a class that is not
 * public: a lookup of the alias method on the class of such a strategy fails from another package,
 * which the describer must not depend on.
 */
public final class AliasingStrategies {

    private AliasingStrategies() {
    }

    /**
     * @return a strategy whose class is package-private and declares the aliases of Gson 2.13.1
     */
    public static FieldNamingStrategy aliasing() {
        return new PackageStrategy();
    }

    /** Not public: the reflective lookup on its own class fails from another package. */
    private static final class PackageStrategy implements FieldNamingStrategy {

        @Override
        public String translateName(Field field) {
            return field.getName();
        }

        @SuppressWarnings("unused")
        public List<String> alternateNames(Field field) {
            return List.of("alias");
        }
    }
}
