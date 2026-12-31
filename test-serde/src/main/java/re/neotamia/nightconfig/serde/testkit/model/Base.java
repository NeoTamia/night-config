package re.neotamia.nightconfig.serde.testkit.model;

import java.util.Objects;

/**
 * The superclass of {@link Derived}: the written order of the keys of a subclass is part of what
 * the engines must respect.
 */
public class Base {

    public int baseValue = 0;
    public String baseName = "blank base name";

    @Override
    public boolean equals(Object other) {
        if (other == null || other.getClass() != getClass()) {
            return false;
        }
        Base base = (Base) other;
        return baseValue == base.baseValue && Objects.equals(baseName, base.baseName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(baseValue, baseName);
    }

    @Override
    public String toString() {
        return "Base[baseValue=" + baseValue + ", baseName=" + baseName + "]";
    }
}
