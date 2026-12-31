/**
 * A conversion engine backed by Gson, for the configurations of the fork.
 * <p>
 * {@link re.neotamia.nightconfig.serde.gson.GsonSerdeEngine} implements the write and read
 * contracts of {@code re.neotamia.nightconfig.core.serde} with a Gson instance configured by the
 * developer: the annotations and the adapters of Gson are used in both directions, in every format
 * of the fork.
 * <p>
 * Gson is not a dependency of this module: it is provided by the runtime environment (Minecraft, a
 * server), and the module uses only its public API. The supported range is Gson <b>2.10.1</b> to
 * <b>2.15.0</b>: the module is compiled against 2.10.1 (the lower bound) and its tests run against
 * both bounds. Outside this range, nothing is promised. A project outside such an environment adds
 * Gson itself.
 * <p>
 * Gson may be loaded as a named module (NeoForge, Forge). The module therefore never references the
 * {@code internal} package of Gson, which Gson does not export: an object of a class of this
 * package is only manipulated through a public type or through {@link java.lang.Class} objects
 * obtained by {@code getClass()}.
 */
package re.neotamia.nightconfig.serde.gson;
