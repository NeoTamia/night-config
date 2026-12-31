# Contract: constraint annotations

**Module**: `core` · **Package**: `re.neotamia.nightconfig.core.serde.annotations`
**Consumers**: developers of models; integrators through [constraints-api.md](constraints-api.md)
**Requirements**: FR-001 to FR-004, FR-040, FR-062 · **Decisions**: [research.md](../research.md) R1, R2, R6, R7, R15

This document is authoritative for the public signatures. The Javadoc of each annotation states its
applicable types, its comparison rule and an example. Code style of the fork files of
`core.serde`: 4 spaces, lines of 100 characters at most.

Common declaration of every annotation:

```java
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT})
public @interface SerdeXxx { ... }
```

---

## 1. Numeric bounds

```java
/** The value must be greater than or equal to value(). Numeric fields (R2). */
public @interface SerdeMin {
    /** @return the inclusive lower bound */
    long value();
}

/** The value must be less than or equal to value(). Numeric fields (R2). */
public @interface SerdeMax {
    /** @return the inclusive upper bound */
    long value();
}

/**
 * The value must be greater than value(), or equal to it unless exclusive() is true.
 * The bound is the shortest decimal text of the double (0.1 is 0.1). Numeric fields (R2).
 */
public @interface SerdeDecimalMin {
    /** @return the lower bound, a finite number */
    double value();
    /** @return true if a value equal to the bound is refused */
    boolean exclusive() default false;
}

/** Symmetric of SerdeDecimalMin. */
public @interface SerdeDecimalMax {
    double value();
    boolean exclusive() default false;
}
```

## 2. Length and size

```java
/** The text must have between min() and max() Unicode code points. Text fields (R2). */
public @interface SerdeLength {
    /** @return the minimum length, 0 or more */
    int min() default 0;
    /** @return the maximum length; Integer.MAX_VALUE for no maximum */
    int max() default Integer.MAX_VALUE;
}

/**
 * The collection, map, configuration or array must have between min() and max() elements
 * (entries for a map or a configuration). Collection, map, configuration and array fields (R2).
 */
public @interface SerdeSize {
    int min() default 0;
    int max() default Integer.MAX_VALUE;
}
```

## 3. Text

```java
/**
 * The text must contain a match of the pattern, which is written in the portable subset of
 * ECMA-262 (contracts/pattern-subset.md) and has the ECMA-262 meaning. Not anchored: write ^ and $
 * for a whole match. Text fields (R2).
 */
public @interface SerdePattern {
    /** @return the pattern */
    String value();
}

/** The text must be equal to one of the values, case sensitive. Text fields (R2). */
public @interface SerdeAllowedValues {
    /** @return the allowed values, non-empty, without repeat */
    String[] value();
}
```

## 4. Rules

- A1. **Null**: no annotation of this contract refuses `null`.
- A2. **Both directions**: checked on read and on write (research R8); no phase member.
- A3. **Declared type**: an annotation on a declared type outside its family (data-model § 1) is an
  inconsistent declaration ([constraints-api.md](constraints-api.md) § 7).
- A4. **One bound per side**: `SerdeMin` with `SerdeDecimalMin`, or `SerdeMax` with `SerdeDecimalMax`, on
  the same field is an inconsistent declaration.
- A5. **Kotlin**: without a use-site target, the annotation lands on the backing field of a property;
  `@field:SerdeMax(10)` is equivalent. `@param:` is refused by the Kotlin compiler (no `PARAMETER`
  target).
- A6. **Records**: an annotation on a component is present on the component and on its private field.
- A7. **Upstream**: the annotations import nothing outside `java.lang.annotation`.

## 5. Example

```java
public class ServerConfig {
    @SerdeMin(1) @SerdeMax(65535)
    int port = 25565;

    @SerdeDecimalMin(value = 0, exclusive = true) @SerdeDecimalMax(1)
    double ratio = 0.5;

    @SerdeLength(min = 1, max = 16) @SerdePattern("^[a-z][a-z0-9_]*$")
    String name = "server";

    @SerdeAllowedValues({"survival", "creative"})
    String mode = "survival";

    @SerdeSize(min = 1, max = 5)
    List<String> servers = List.of("example.org");
}
```
