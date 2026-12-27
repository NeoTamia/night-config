package re.neotamia.nightconfig.serde.testkit;

import re.neotamia.nightconfig.core.UnmodifiableConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The assertions shared by the engine suites: a deep comparison of two configurations, and a check
 * that a written configuration carries no object of the engine that wrote it.
 * <p>
 * The comparison walks the entries in order (the key order is part of what an engine must respect),
 * descends into the sections and the lists, and compares the classes of the scalars: an
 * {@code Integer} of the default engine against a {@code Long} of an engine is a difference, not a
 * match. A section is a section whatever its {@code Config} implementation class. A failure names
 * the path of the difference, in the form {@code section.list[0].key}.
 */
public final class ConfigAssertions {

    private ConfigAssertions() {
    }

    /**
     * Checks that two configurations have the same keys, in the same order, with values of the same
     * class.
     *
     * @param expected the reference configuration
     * @param actual   the configuration to compare
     * @throws AssertionError if the configurations differ, with the path of the difference
     */
    public static void assertSameConfig(UnmodifiableConfig expected, UnmodifiableConfig actual) {
        compareSection(expected, actual, new ArrayList<>());
    }

    /**
     * Checks that no value of a configuration, at any depth, is of a class of the given packages.
     * <p>
     * Used to prove that a written configuration carries no object of the engine that wrote it
     * (rule S1): a section is a {@code Config}, a list is a {@code List}, a scalar is a type the
     * format accepts.
     *
     * @param config          the configuration to inspect
     * @param packagePrefixes the refused prefixes of package or class names
     * @throws AssertionError if a value comes from one of the packages, with the path of the value
     */
    public static void assertNoClassesFrom(UnmodifiableConfig config, String... packagePrefixes) {
        inspectClasses(config, packagePrefixes, new ArrayList<>());
    }

    private static void compareSection(UnmodifiableConfig expected, UnmodifiableConfig actual,
                                       List<Object> path) {
        List<? extends UnmodifiableConfig.Entry> expectedEntries = new ArrayList<>(expected.entrySet());
        List<? extends UnmodifiableConfig.Entry> actualEntries = new ArrayList<>(actual.entrySet());
        if (expectedEntries.size() != actualEntries.size()) {
            throw new AssertionError("Configurations differ at " + render(path) + ": " + expectedEntries.size()
                    + " keys expected, " + actualEntries.size() + " found");
        }
        for (int i = 0; i < expectedEntries.size(); i++) {
            String expectedKey = expectedEntries.get(i).getKey();
            String actualKey = actualEntries.get(i).getKey();
            if (!expectedKey.equals(actualKey)) {
                throw new AssertionError("Configurations differ at " + render(path) + ": key " + i
                        + " is '" + expectedKey + "' but '" + actualKey + "' was found");
            }
            path.add(expectedKey);
            compareValue(expectedEntries.get(i).getValue(), actualEntries.get(i).getValue(), path);
            path.remove(path.size() - 1);
        }
    }

    private static void compareValue(Object expected, Object actual, List<Object> path) {
        if (expected == null || actual == null) {
            if (expected != actual) {
                throw new AssertionError("Configurations differ at " + render(path) + ": " + describe(expected)
                        + " expected, " + describe(actual) + " found");
            }
            return;
        }
        // a section is a section whatever its implementation class: a parsed configuration is a
        // CommentedConfig, an in-memory one is a Config
        if (expected instanceof UnmodifiableConfig expectedSection && actual instanceof UnmodifiableConfig) {
            compareSection(expectedSection, (UnmodifiableConfig) actual, path);
            return;
        }
        if (expected instanceof List<?> expectedList && actual instanceof List<?>) {
            compareList(expectedList, (List<?>) actual, path);
            return;
        }
        if (expected instanceof Map<?, ?> expectedMap && actual instanceof Map<?, ?>) {
            compareMap(expectedMap, (Map<?, ?>) actual, path);
            return;
        }
        if (expected.getClass() != actual.getClass()) {
            throw new AssertionError("Configurations differ at " + render(path) + ": " + describe(expected)
                    + " expected, " + describe(actual) + " found");
        }
        if (!expected.equals(actual)) {
            throw new AssertionError("Configurations differ at " + render(path) + ": " + describe(expected)
                    + " expected, " + describe(actual) + " found");
        }
    }

    private static void compareList(List<?> expected, List<?> actual, List<Object> path) {
        if (expected.size() != actual.size()) {
            throw new AssertionError("Configurations differ at " + render(path) + ": " + expected.size()
                    + " elements expected, " + actual.size() + " found");
        }
        for (int i = 0; i < expected.size(); i++) {
            path.add(i);
            compareValue(expected.get(i), actual.get(i), path);
            path.remove(path.size() - 1);
        }
    }

    private static void compareMap(Map<?, ?> expected, Map<?, ?> actual, List<Object> path) {
        List<? extends Map.Entry<?, ?>> expectedEntries = new ArrayList<>(expected.entrySet());
        List<? extends Map.Entry<?, ?>> actualEntries = new ArrayList<>(actual.entrySet());
        if (expectedEntries.size() != actualEntries.size()) {
            throw new AssertionError("Configurations differ at " + render(path) + ": " + expectedEntries.size()
                    + " entries expected, " + actualEntries.size() + " found");
        }
        for (int i = 0; i < expectedEntries.size(); i++) {
            Object expectedKey = expectedEntries.get(i).getKey();
            Object actualKey = actualEntries.get(i).getKey();
            if (!expectedKey.equals(actualKey)) {
                throw new AssertionError("Configurations differ at " + render(path) + ": entry " + i
                        + " is '" + expectedKey + "' but '" + actualKey + "' was found");
            }
            path.add(expectedKey);
            compareValue(expectedEntries.get(i).getValue(), actualEntries.get(i).getValue(), path);
            path.remove(path.size() - 1);
        }
    }

    private static void inspectClasses(Object value, String[] packagePrefixes, List<Object> path) {
        if (value == null) {
            return;
        }
        if (value instanceof UnmodifiableConfig section) {
            for (UnmodifiableConfig.Entry entry : section.entrySet()) {
                path.add(entry.getKey());
                inspectClasses(entry.getValue(), packagePrefixes, path);
                path.remove(path.size() - 1);
            }
            return;
        }
        if (value instanceof List<?> list) {
            for (int i = 0; i < list.size(); i++) {
                path.add(i);
                inspectClasses(list.get(i), packagePrefixes, path);
                path.remove(path.size() - 1);
            }
            return;
        }
        if (value instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                path.add(entry.getKey());
                inspectClasses(entry.getValue(), packagePrefixes, path);
                path.remove(path.size() - 1);
            }
            return;
        }
        String className = value.getClass().getName();
        for (String prefix : packagePrefixes) {
            if (className.startsWith(prefix)) {
                throw new AssertionError("Value at " + render(path) + " is of class " + className
                        + ", which comes from " + prefix);
            }
        }
    }

    private static String describe(Object value) {
        if (value == null) {
            return "null";
        }
        return value + " (" + value.getClass().getName() + ")";
    }

    private static String render(List<Object> path) {
        if (path.isEmpty()) {
            return "<root>";
        }
        StringBuilder builder = new StringBuilder();
        for (Object element : path) {
            if (element instanceof Integer index) {
                builder.append('[').append(index).append(']');
            } else {
                if (builder.length() > 0) {
                    builder.append('.');
                }
                builder.append(element);
            }
        }
        return builder.toString();
    }
}
