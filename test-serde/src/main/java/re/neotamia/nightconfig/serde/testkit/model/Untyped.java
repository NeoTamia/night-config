package re.neotamia.nightconfig.serde.testkit.model;

import re.neotamia.nightconfig.core.Config;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The untyped values of a file: a section Gson reads as a dictionary, a dictionary of untyped
 * values, a list of them, and a section the model holds as a {@link Config}.
 * <p>
 * The sections of the file become configurations in both engines, so the model is written back as
 * the sections it came from, and a configuration is never written as the fields of its class.
 */
public final class Untyped {

    public Object any;

    public Map<String, Object> map = new LinkedHashMap<>();

    public List<Object> list = new ArrayList<>();

    public Config section = Config.inMemory();

    /**
     * @return an instance whose untyped values are all configurations
     */
    public static Untyped filled() {
        Untyped untyped = new Untyped();
        untyped.any = section(1);
        untyped.map.put("k", section(2));
        untyped.list.add(section(3));
        untyped.section = section(4);
        return untyped;
    }

    /**
     * @param value the value of the section
     * @return a configuration of one entry
     */
    public static Config section(int value) {
        Config section = Config.inMemory();
        section.set("value", value);
        return section;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof Untyped untyped)) {
            return false;
        }
        return Objects.equals(any, untyped.any)
                && Objects.equals(map, untyped.map)
                && Objects.equals(list, untyped.list)
                && Objects.equals(section, untyped.section);
    }

    @Override
    public int hashCode() {
        return Objects.hash(any, map, list, section);
    }

    @Override
    public String toString() {
        return "Untyped[any=" + any + ", map=" + map + ", list=" + list + ", section=" + section
                + "]";
    }
}
