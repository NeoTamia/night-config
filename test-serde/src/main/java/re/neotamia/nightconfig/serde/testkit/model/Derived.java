package re.neotamia.nightconfig.serde.testkit.model;

import java.util.Objects;

/**
 * The subclass: its own fields are written before those of {@link Base}, as the default engine
 * does.
 */
public final class Derived extends Base {

    public int derivedValue = 0;
    public String derivedName = "";

    /**
     * @return an instance whose values all differ from the ones of the constructor
     */
    public static Derived filled() {
        Derived derived = new Derived();
        derived.derivedValue = -11;
        derived.derivedName = "derived value";
        derived.baseValue = 21;
        derived.baseName = "base value";
        return derived;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof Derived derived)) {
            return false;
        }
        return super.equals(derived)
                && derivedValue == derived.derivedValue
                && Objects.equals(derivedName, derived.derivedName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), derivedValue, derivedName);
    }

    @Override
    public String toString() {
        return "Derived[derivedValue=" + derivedValue + ", derivedName=" + derivedName
                + ", baseValue=" + baseValue + ", baseName=" + baseName + "]";
    }
}
