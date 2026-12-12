package re.neotamia.nightconfig.core;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * A supplier of backing maps that knows whether the maps it makes can be used from several threads,
 * so that the types that need thread-safe maps do not have to guess it from the map.
 * <p>
 * Package-private: {@link Config#getDefaultMapCreator(boolean)} keeps returning a
 * {@link Supplier}, so this type is not part of the public API.
 *
 * @param <T> the type of the values of the maps
 * @author NeoTamia
 */
final class BackingMapCreator<T> implements Supplier<Map<String, T>> {
	private final boolean concurrent;
	private final boolean insertionOrderPreserved;

	BackingMapCreator(boolean concurrent, boolean insertionOrderPreserved) {
		this.concurrent = concurrent;
		this.insertionOrderPreserved = insertionOrderPreserved;
	}

	/**
	 * Checks if the maps this supplier makes can be used from several threads.
	 *
	 * @return {@code true} if they can, {@code false} otherwise
	 */
	boolean concurrent() {
		return concurrent;
	}

	@Override
	public Map<String, T> get() {
		if (insertionOrderPreserved) {
			return concurrent
					? Collections.synchronizedMap(new LinkedHashMap<>())
					: new LinkedHashMap<>();
		}
		return concurrent ? new ConcurrentHashMap<>() : new HashMap<>();
	}
}
