package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;

import java.lang.reflect.Type;
import java.util.Objects;

/**
 * Applies the metadata annotations of the fork ({@code @SerdeComment}, {@code @SerdeDefault},
 * {@code @SerdeAssert} and those members of {@code @SerdeConfig}) with a conversion engine that
 * does not know them (contract metadata-layer, FR-040).
 * <p>
 * The layer finds the sections, their fields and their keys with a {@link ConfigKeyDescriber},
 * the only source of the keys, so the paths it gives are those the engine writes and reads. An
 * engine follows a protocol:
 * <ul>
 * <li>write: {@link #planWrite(Object)} before the conversion, which resolves the default values
 * and checks the assertions of the {@code SERIALIZING} phase; during the conversion, a
 * {@link WritePlan#replacement(List) default value} is converted in place of the value of the
 * field; then {@link WritePlan#applyComments(re.neotamia.nightconfig.core.Config)};</li>
 * <li>read: {@link #planRead(Object, Type)} or {@link #planReadInto(UnmodifiableConfig, Object)}
 * before the conversion; the engine does not convert the {@link ReadPlan#omits(List) omitted}
 * entries; then {@link ReadPlan#complete(Object)}, which assigns the default values and checks the
 * assertions of the {@code DESERIALIZING} phase.</li>
 * </ul>
 * The rules are those of the default engine, which does not use this layer and does not change
 * (FR-041). An assertion that fails is raised as a {@link SerdeAssertException} at any depth, with
 * the path of the entry, where the default engine wraps the one of a nested section in a
 * {@link SerdeException}. A record is read without metadata, like the default engine does.
 * <p>
 * A layer is immutable and safe under concurrent access, if its describer is.
 *
 * @see WritePlan
 * @see ReadPlan
 */
public final class SerdeMetadata {

    private final MetadataWalker walker;

    private SerdeMetadata(@NotNull ConfigKeyDescriber describer) {
        this.walker = new MetadataWalker(describer);
    }

    /**
     * Creates a metadata layer that finds sections, fields and keys with a describer.
     *
     * @param describer the describer of the engine that converts
     * @return a metadata layer
     * @throws NullPointerException if {@code describer} is null
     */
    public static @NotNull SerdeMetadata of(@NotNull ConfigKeyDescriber describer) {
        return new SerdeMetadata(Objects.requireNonNull(describer, "describer"));
    }

    /**
     * Resolves the default values and checks the assertions of the {@code SERIALIZING} phase on a
     * source and on every section reachable from it, before any conversion.
     *
     * @param source the value about to be written, possibly null
     * @return the plan of the write
     * @throws SerdeAssertException if an assertion fails, with the path of the entry
     * @throws SerdeException       if a default value provider is invalid or fails, or if the
     *                              describer cannot describe a section, with the path of the
     *                              section in front of the path of its error
     */
    public @NotNull WritePlan planWrite(@Nullable Object source) {
        return walker.planWrite(source, null);
    }

    /**
     * Resolves the metadata of a value written into an existing configuration, with the check of its constraints (contract M10): as
     * {@link #planWrite(Object)}, and the destination is kept in a snapshot, so that a violation that waits for the conversion restores it before the
     * error of {@link WritePlan#applyComments(Object)}.
     *
     * @param source      the value about to be written, or null
     * @param destination the configuration written into
     * @return the plan of the write
     * @throws SerdeConstraintException if the value violates a constraint, decided before the conversion
     * @throws SerdeAssertException     if an assertion fails, decided before the conversion
     * @throws SerdeException           if a default value provider is invalid or fails, if a declaration is inconsistent, or if the value is nested
     *                                  too deeply, as {@link #planWrite(Object)}
     */
    public @NotNull WritePlan planWrite(@Nullable Object source, @NotNull Config destination) {
        Objects.requireNonNull(destination, "destination");
        return walker.planWrite(source, destination);
    }

    /**
     * Decides, from the raw values of a source, which default values of the
     * {@code DESERIALIZING} phase apply, for a value of a target type.
     *
     * @param source the configuration value about to be read
     * @param target the type the engine reads it into, generic parameters included
     * @return the plan of the read
     * @throws SerdeException if a default value annotation is invalid, or if the describer cannot
     *                        describe a section, with the path of the section in front of the path
     *                        of its error
     */
    public @NotNull ReadPlan planRead(@NotNull Object source, @NotNull Type target) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(target, "target");
        return walker.planRead(source, target, null);
    }

    /**
     * Same as {@link #planRead(Object, Type)}, for a read into an existing object.
     *
     * @param source      the configuration about to be read
     * @param destination the object the engine fills
     * @return the plan of the read
     * @throws SerdeException if a default value annotation is invalid, or if the describer cannot
     *                        describe a section, with the path of the section in front of the path
     *                        of its error
     */
    public @NotNull ReadPlan planReadInto(@NotNull UnmodifiableConfig source,
                                          @NotNull Object destination) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(destination, "destination");
        return walker.planRead(source, destination.getClass(), destination);
    }
}
