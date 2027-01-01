![Night Config](logo.png)

[![Maven Central](https://img.shields.io/maven-central/v/re.neotamia.night-config/core.svg)](https://central.sonatype.com/search?q=g%3Are.neotamia.night-config)
[![javadoc](https://javadoc.io/badge2/re.neotamia.night-config/core/javadoc.svg)](https://javadoc.io/doc/re.neotamia.night-config/core)

# Introduction

Original Code made by ElectronWill
NightConfig is a powerful yet easy-to-use java configuration library, written in Java 21.

It supports the following formats:
- [JSON](https://www.json.org/)
- [YAML v1.2](https://yaml.org/)
- [TOML](https://github.com/toml-lang/toml) v1.0 and v1.1
- [HOCON](https://github.com/typesafehub/config/blob/master/HOCON.md)

---

# Table of Contents

- [Quick Start](#quick-start)
- [Features](#features)
  - [Basic Configuration Operations](#basic-configuration-operations)
  - [FileConfig: File-Based Configuration](#fileconfig-file-based-configuration)
  - [CommentedConfig: Configuration with Comments](#commentedconfig-configuration-with-comments)
  - [YAML: Unknown Tags](#yaml-unknown-tags)
  - [ConfigSpec: Validation & Correction](#configspec-validation--correction)
  - [Serde System: Advanced Serialization/Deserialization](#serde-system-advanced-serializationdeserialization)
  - [TypeAdapter: Custom Generic Type Handling](#typeadapter-custom-generic-type-handling)
  - [SerdeContext: Type-Aware Config Operations](#serdecontext-type-aware-config-operations)
  - [Gson engine](#gson-engine)
  - [Jackson engine](#jackson-engine)
  - [Concurrent Configurations](#concurrent-configurations)
- [Modules and Dependencies](#modules-and-dependencies)
- [Running the Examples](#running-the-examples)
- [Project Building](#project-building)

---

# Quick Start

```java
// Simple builder:
FileConfig conf = FileConfig.of("the/file/config.toml");

// Advanced builder, default resource, autosave and much more (-> cf the wiki)
CommentedFileConfig config = CommentedFileConfig.builder("myConfig.toml")
    .defaultResource("defaultConfig.toml")
    .autosave()
    .build();
config.load(); // This actually reads the config

String name = config.get("username"); // Generic return type!
List<String> names = config.get("users_list"); // Generic return type!
long id = config.getLong("account.id"); // Compound path: key "id" in subconfig "account"
int points = config.getIntOrElse("account.score", defaultScore); // Default value

config.set("account.score", points * 2);

String comment = config.getComment("user");
// NightConfig saves the config's comments (for TOML, HOCON and YAML)

// config.save(); not needed here thanks to autosave()
config.close(); // Close the FileConfig once you're done with it :)
```

---

# Features

## Basic Configuration Operations

The `Config` interface provides core operations for reading and writing configuration values.

### Creating Configurations

```java
// In-memory config (not thread-safe)
Config config = Config.inMemory();

// In-memory config with concurrent map (basic thread-safety for Map operations)
Config concurrentConfig = Config.inMemoryConcurrent();

// From specific format
Config tomlConfig = TomlFormat.instance().createConfig();
```

### Reading Values

```java
// Get with automatic type inference
String value = config.get("key");
List<String> list = config.get("myList");

// Get with type-specific methods
int intValue = config.getInt("number");
long longValue = config.getLong("bigNumber");
double doubleValue = config.getDouble("decimal");
boolean boolValue = config.getBoolOrElse("flag", false);

// Get with default values
String name = config.getOrElse("username", "anonymous");
int score = config.getIntOrElse("score", 0);

// Nested paths (dot notation)
String nested = config.get("database.connection.host");
```

### Writing Values

```java
// Set values
config.set("key", "value");
config.set("nested.path.key", 123);

// Add only if not exists
boolean added = config.add("key", "value");

// Remove values
Object removed = config.remove("key");

// Clear all values
config.clear();

// Bulk operations
config.putAll(anotherConfig);  // Overwrites existing
config.addAll(anotherConfig);  // Only adds missing entries
```

---

## FileConfig: File-Based Configuration

`FileConfig` ties a configuration to a file, with automatic format detection and many builder options.

### Basic Usage

```java
// Auto-detect format from extension
FileConfig config = FileConfig.of("config.toml");
config.load();

// Use values...
String value = config.get("key");
config.set("key", "newValue");

// Save and close
config.save();
config.close();
```

### Builder Pattern

```java
FileConfig config = FileConfig.builder("config.toml")
    .charset(StandardCharsets.UTF_8)              // Character encoding
    .writingMode(WritingMode.REPLACE_ATOMIC)      // Atomic file writes
    .parsingMode(ParsingMode.REPLACE)             // How to merge loaded data
    .onFileNotFound(FileNotFoundAction.CREATE_EMPTY) // Action when file missing
    .build();
```

### Atomic Writes

With `WritingMode.REPLACE_ATOMIC`, a save writes the whole file to a temporary file in the same directory, then
renames it over the file: a crash during the save leaves either the old file or the new one, never a truncated one.
It works the same with `sync()` and `async()`, and with `ConfigWriter.write(config, path, WritingMode.REPLACE_ATOMIC)`.

- **Symbolic links** are followed, relative ones against the directory of the link. The file at the end of the chain
  is replaced and the links stay in place. A dangling link creates its target.
- **Permissions**: on a file system with POSIX permissions, the temporary file is created with the permissions of
  the existing file, so a `0600` file stays `0600` and its new content is never readable by others, not even during
  the write. A new file gets the same permissions as with `REPLACE`. The group of the existing file is kept when
  the user belongs to it. Giving back the bits that the umask removed, and the group, is best effort: on file systems
  that refuse it (vfat, CIFS, NFS...), the file stays less readable than before, or gets the default group.
- **Concurrent writes** to the same file each use their own temporary file (`config.new.<random>.tmp.toml`): the file
  ends up with one complete write, the last one.
- **Read-only files** are refused with a `WritingException` caused by an `AccessDeniedException`, like `REPLACE`
  does, although a rename only needs the directory to be writable. Unlike `REPLACE`, a writable file in a read-only
  directory cannot be replaced either: the temporary file cannot be created there.
- **Durability**: the content of the temporary file is forced to the disk before the rename, so a power loss cannot
  leave an empty file. This costs a few milliseconds per write (about 6 ms on ext4 and NVMe, against 0.1 ms without
  it), which adds up with a synchronous `autosave()` that saves on every change. Run with
  `-Dnightconfig.atomicWriteSync=false` to skip it: writes stay atomic for other processes, but a power loss may then
  leave an empty or old file.
- **Failures**: if the write or the rename fails, the temporary file is deleted and the file is left untouched. A
  file system that cannot rename atomically makes the write fail; use `REPLACE` there.
- **What is not kept**: the new file is a new inode. It belongs to the user who writes it; ACLs and extended
  attributes are lost (an ACL mask becomes the group permission bits); the setuid, setgid and sticky bits are
  dropped; other hard links to the old file keep the old content.

### Default Resource

Copy a default config from your JAR resources if the file doesn't exist:

```java
FileConfig config = FileConfig.builder("config.toml")
    .defaultResource("defaultConfig.toml")  // Path in resources
    .build();
config.load(); // Creates file from resource if not found
```

### Autosave

Automatically save the config whenever it's modified:

```java
FileConfig config = FileConfig.builder("config.json")
    .autosave()
    .build();
config.load();

config.set("value", 123);
// File is saved automatically!

config.close();
```

### Autoreload

Automatically reload the config when the file changes on disk:

```java
FileConfig config = FileConfig.builder("config.json")
    .autoreload()
    .build();
config.load();

// Config automatically reloads when file is modified externally
// Reloading is throttled to prevent excessive reads

config.close();
```

### Sync vs Async Writing

```java
// Synchronous: save() blocks until complete
FileConfig syncConfig = FileConfig.builder("config.toml")
    .sync()
    .build();

// Asynchronous: save() returns immediately
FileConfig asyncConfig = FileConfig.builder("config.toml")
    .async()
    .build();

// Async with custom debouncing
FileConfig debouncedConfig = FileConfig.builder("config.toml")
    .asyncWithDebouncing(Duration.ofMillis(500))
    .build();
```

### Bulk Updates

Group multiple operations to avoid triggering autosave on each change:

```java
config.bulkUpdate(c -> {
    c.set("key1", "value1");
    c.set("key2", "value2");
    c.set("key3", "value3");
    // Autosave triggers only once at the end
});
```

---

## CommentedConfig: Configuration with Comments

For formats that support comments (TOML, YAML, HOCON), use `CommentedConfig`:

```java
CommentedFileConfig config = CommentedFileConfig.builder("config.toml").build();
config.load();

// Set values with comments
config.set("database.host", "localhost");
config.setComment("database.host", "The database server hostname");

// Get comments
String comment = config.getComment("database.host");

// Remove comments
config.removeComment("database.host");

config.save();
config.close();
```

`getComment` / `setComment` are the comment above a key. The other places a file can hold one live in
the comment layout of the configuration, `config.getCommentLayout()`: the end of the line, the lines
after the entry, the footer of a section, the blank lines before an entry, the header of the file, and
the comments of a list, item by item.

```java
CommentLayout layout = config.getCommentLayout();
layout.setComment("database.host", CommentTarget.VALUE, CommentPosition.INLINE, "port 5432");
layout.setFooterComment("end of the database section");
layout.setBlankLinesBefore("database", 1);
```

### Where Each Format Can Keep a Comment

YAML and TOML do not have the same places, so a comment read from one and written to the other keeps
its text but not always its position. `ConfigComments.copyAll(source, target)` copies every kind of
comment from one configuration to another of the same shape, `ConfigComments.move` moves them from one
entry to another, and `ConfigComments.getComment` / `setComment` read and write them by path.

A comment keeps its text as the file writes it: the marker and the single space that may follow it are
not part of it, so a comment set by code with a leading space keeps it (`" Server"` is written
`#  Server`), and the end of a line is trimmed in both formats.

| Place in the model | YAML | TOML |
|---|---|---|
| Above the key | lines above the key | lines above the `key =` line or the `[table]` header |
| Before the value | same lines, after the ones above the key | merged with the lines above the key |
| End of the line of the key | the line of a section (`server: # …`) | the line of a table header (`[table] # …`) |
| End of the line of the value | the line of the value | the line of the entry (`key = value # …`), or of the header when the value becomes a table |
| After the key, after the value | lines after the entry, then a blank line | the footer of the section, or the lines above the next entry |
| Footer of a section | lines at the indentation of the section, after its last entry | after its last entry, then a blank line before the next header; above its first sub-table when the section has no entry of its own |
| End of the file | footer of the root | footer of the root: the block after the last table, in column 0 |

Some positions have no place of their own, and the writer falls back on the closest one:

- a comment of a YAML list item is kept item by item, with the layout the engine prints (`- # …`, the
  value on its own line); when the list changes, the fingerprint of the items no longer matches and
  every item comment is written above the key of the list instead;
- "after the key" and "before the value" of an entry whose value is a YAML block sequence, and "after
  the key" of an entry whose value is a section, are written above the key of the entry, after the
  comment above it: the engine attaches any line between the key and the first item to that item;
- "after the value" of a YAML scalar is written at the indentation of the entry, not on the line of the
  value, below the blank lines of what follows (the next key, the footer) or above the next item of a
  list: the next read takes it as the comment above the following key, the start of the footer, or
  the comment of the next item, so the position moves once, on the first write;
- a YAML block scalar (`|`, `>`) ends with its last line: the comment at the end of the line of a value
  written as a block goes above the key, the comment lines below a block belong to what follows it,
  and no blank line is written below a block, which the engine would read as the end of the block. A
  string on several lines that the emitter of the engine refuses as a block (a space before a line
  break or at the end, a tab, a carriage return) is written between double quotes, as a plain value:
  its end of line comments stay where they are and the blank lines below it are kept;
- an empty YAML section is written `{}`, with no line for a footer: the footer is written after it, as
  "after the value"; the footer of a section that is an item of a list, followed by another item, is
  written above that item, where the engine reads it back;
- the comments of a YAML item that is itself a list are written above that item, or above the first
  key of the section that list opens when its first item is a section, at any depth, where the engine
  reads them back; those written above the header of each element of a TOML array of tables are
  folded above the first element: the model holds one comment per key of the parent;
- TOML has one place per line: "before the value" is merged into "before the key", the end of the line
  of the key and of the value share one `#`, and "after the key" and "after the value" share the lines
  after the entry. The comments of a TOML list are folded above the key of the list, the list stays on
  one line;
- a YAML end of line comment has one line: a comment line aligned below it, which the engine reads as
  its continuation, goes to the block place that follows; an empty collection (`{}`, `[]`) and a key
  that is empty, very long or on several lines (`? key`) have no place for a comment on their line,
  so their comments are written above the key; when a section or a list carries an end of line
  comment on both its key and its value, the one of the value is written above the key;
- the blank lines between the sections of a YAML list are written at the end of the item above; a
  blank line between the key and the first `- `, or between a scalar item and a section item, is not
  kept;
- an entry written as a TOML table has one line, its header: the comments after the key, before and
  after the value are written above the header, and both end of line comments on it;
- a comment inside an inline collection (`[1, 2]`, `{a: 1}`) is neither read nor written, in both
  formats; the comments of the sections of a YAML list that mixes sections and scalars, which TOML
  writes as an array of inline tables, are folded above the TOML entry.

The values of a commented YAML configuration are written so that the parser reads them back: a value
the engine would write with a tag the parser refuses (`!!set`, `!!binary`, a Java tag), or that would
come back different (a `BigDecimal` as a `Double`, an `AtomicInteger` as a float), is written as its
text, as before; an array is written as a list of its items (read back as a `List`), and `NaN` and
infinities as `.nan` / `.inf`. A configuration that is not a `CommentedConfig` is dumped by the engine,
unchanged; a `CommentedConfig` (the YAML default) follows these rules even without any comment. The
directives of the `DumpSettings` (`setYamlDirective`, `setTagDirective`) are written as the engine
writes them, except for a configuration without any entry, whose comments a `---` marker would lose.

Reading a file and writing it back keeps the text and settles the position on the first write: every
write after it gives the same text, except for a few rare TOML layouts (tables without a simple entry
above sub-tables), listed with the other known limits in `specs/002-comment-roundtrip/data-model.md`
§ 8, which settle on a later write.

---

## YAML: Unknown Tags

A YAML document can carry a tag that is not part of the YAML 1.2 core schema, for example
`a: !foo bar`. By default the parser refuses such a document with a `ParsingException` that names
the tag and its position, on both reading paths, with and without comments:

```java
YamlFormat format = YamlFormat.defaultInstance();
CommentedConfig config = format.createParser().parse(new StringReader("a: !foo bar"));
// ParsingException: unknown YAML tag !foo at line 1, column 4
```

To ignore the tag and keep the data instead, opt in with `UnknownTagPolicy.KEEP_RAW`. A scalar then
becomes a `String`, a sequence a `List`, and a mapping a `Config`:

```java
YamlFormat format = YamlFormat.configuredInstance(
        YamlFormat.LOAD_SETTINGS, YamlFormat.DUMP_SETTINGS, UnknownTagPolicy.KEEP_RAW);
CommentedConfig config = format.createParser().parse(new StringReader("a: !foo bar"));
String value = config.get("a"); // "bar"
```

Whatever the policy, no class is loaded nor instantiated from a tag, and duplicate, non-scalar or
recursive keys are refused.

---

## ConfigSpec: Validation & Correction

`ConfigSpec` defines constraints for configuration values and can automatically correct invalid configs.

### Defining a Spec

```java
ConfigSpec spec = new ConfigSpec();

// Define with default values
spec.define("username", "anonymous");

// Define numeric ranges (inclusive)
spec.defineInRange("port", 8080, 1, 65535);
spec.defineInRange("volume", 0.5, 0.0, 1.0);

// Define allowed values
spec.defineInList("difficulty", "normal", Arrays.asList("easy", "normal", "hard"));

// Define with enum class
spec.defineOfClass("logLevel", LogLevel.INFO, LogLevel.class);
```

### Validation and Correction

```java
Config config = Config.inMemory();
config.set("port", 99999);     // Invalid: out of range
config.set("extra_key", "x");  // Not in spec

// Check if config is valid
boolean isCorrect = spec.isCorrect(config);

// Auto-correct the config
spec.correct(config);
// - port is reset to default (8080)
// - extra_key is removed
// - missing entries are added with defaults
```

---

## Serde System: Advanced Serialization/Deserialization

The `serde` package provides a modern, flexible serialization system with `ObjectSerializer` and `ObjectDeserializer`.

### Basic Usage

```java
// Serialization: Object -> Config
ObjectSerializer serializer = ObjectSerializer.standard();
Config config = serializer.serializeFields(myObject, Config::inMemory);

// Deserialization: Config -> Object
ObjectDeserializer deserializer = ObjectDeserializer.standard();
MyClass object = deserializer.deserializeFields(config, MyClass::new);

// Deserialize to a Record (Java 17+)
MyRecord record = deserializer.deserializeToRecord(config, MyRecord.class);
```

### Serde Annotations

#### `@SerdeKey` - Custom Key Name

```java
class User {
    @SerdeKey("user_id")
    private String id;  // Serializes to "user_id" in config
}
```

#### `@SerdeSkip` - Skip Fields

```java
class User {
    @SerdeSkip  // Always skip this field
    private transient Object cache;

    @SerdeSkip(value = SkipIf.IS_NULL)  // Skip only if null
    private String optional;

    @SerdeSkip(value = SkipIf.IS_EMPTY)  // Skip if empty collection/string
    private List<String> items;

    @SerdeSkip(value = SkipIf.CUSTOM, customCheck = "shouldSkip")
    private String conditional;

    private boolean shouldSkip(Object value) {
        return value == null || value.toString().isEmpty();
    }
}
```

#### `@SerdeSkipDeserializingIf` / `@SerdeSkipSerializingIf`

Fine-grained control for skip behavior during specific phases:

```java
class Config {
    @SerdeSkipDeserializingIf(SkipIf.IS_NULL)  // Skip when deserializing if config value is null
    private String value;

    @SerdeSkipSerializingIf(SkipIf.IS_EMPTY)   // Skip when serializing if field is empty
    private List<String> items;
}
```

A key that a conditional skip (`IS_NULL`, `IS_EMPTY`, `CUSTOM`, from `@SerdeSkipSerializingIf`,
`@SerdeSkip` or `@SerdeConfig`) left out of the config is read back as the value its condition
implies, so a config is read as it was written:

| Condition | Missing key read as |
|---|---|
| `IS_EMPTY` | an empty value of the declared type (collection, map, array, config, string, `Optional`); a type whose empty value cannot be built (`EnumSet`, `EnumMap`...) keeps its current value, and so does a type that is not final (a plain class, an interface, an abstract class), since a subtype may declare `isEmpty()` |
| `IS_NULL` | `null`; a primitive is never skipped as null, so its missing key still fails |
| `CUSTOM` | the current value of the field (a `CUSTOM` `@SerdeSkip` predicate is not called) |
| several | `IS_EMPTY` first (empty value, or current value when none can be built), then `IS_NULL`, then the current value |
| `ALWAYS` | nothing: the missing key fails, as for a field without any skip |

A missing key is read as the implied value only when the serializer could have skipped such a
value, since `Util.isEmpty` is what decides what it skips. A condition no value of the declared
type can satisfy is vacuous: a primitive, a boxed number, a `Boolean`, an enum without constant
bodies and a final class without a public `boolean isEmpty()` method are never skipped as empty,
so their missing key is a genuinely missing key and fails, exactly like a primitive skipped as
null. A type that is not final, a plain class, an interface or an abstract class, is the
opposite case: a value of it may be of a subtype that declares `isEmpty()`, so its field keeps
its current value.

A record component has no current value: when the current value would be kept, its missing key
fails with an error that names it. `@SerdeDefault` for `IS_MISSING` and `@SerdeSkipDeserializingIf`
keep their priority. `@SerdeDefault` for `IS_NULL` or `IS_EMPTY` is not applied to an implied
value: the serializer skips the field before looking at its defaults, so the implied value is the
one that was skipped.

#### `@SerdeDefault` - Default Value Providers

```java
class MyConfig {
    // Default from a method
    @SerdeDefault(provider = "defaultServers")
    private List<String> servers;

    List<String> defaultServers() {
        return Arrays.asList("localhost");
    }

    // Default when null
    @SerdeDefault(provider = "getDefaultName", whenValue = {WhenValue.IS_NULL})
    private String name;

    // Default when missing, null, or empty
    @SerdeDefault(
        provider = "getDefaultItems",
        whenValue = {WhenValue.IS_MISSING, WhenValue.IS_NULL, WhenValue.IS_EMPTY}
    )
    private List<String> items;

    // Different defaults for serializing vs deserializing
    @SerdeDefault(provider = "defaultForDeserializing", phase = SerdePhase.DESERIALIZING)
    @SerdeDefault(provider = "defaultForSerializing", phase = SerdePhase.SERIALIZING)
    private String bidirectional;
}
```

#### `@SerdeComment` - Add Comments (for CommentedConfig)

```java
class ServerConfig {
    @SerdeComment("The server hostname or IP address")
    private String host;

    @SerdeComment("First line of comment")
    @SerdeComment("Second line of comment")
    private int port;
}
```

#### `@SerdeAssert` - Field Validation

Throw an exception if a field doesn't match specified conditions:

```java
class User {
    @SerdeAssert(AssertThat.NOT_NULL)  // Throws if null
    private String username;

    @SerdeAssert(AssertThat.NOT_EMPTY)  // Throws if empty
    private List<String> roles;

    @SerdeAssert(value = AssertThat.CUSTOM, customCheck = "isValidEmail")
    private String email;

    private boolean isValidEmail(String value) {
        return value != null && value.contains("@");
    }
}
```

Assertions can be scoped to specific phases:

```java
@SerdeAssert(value = AssertThat.NOT_NULL, phase = SerdePhase.DESERIALIZING)
private String requiredOnLoad;
```

#### `@SerdeConfig` - Combined Configuration

Consolidate multiple serde annotations into a single annotation:

```java
class Player {
    @SerdeConfig(
        key = "player_name",
        comments = @SerdeComment("The player's display name"),
        asserts = @SerdeAssert(AssertThat.NOT_NULL),
        defaults = @SerdeDefault(provider = "defaultName")
    )
    private String name;

    String defaultName() {
        return "Anonymous";
    }

    @SerdeConfig(
        skip = @SerdeSkip(value = SkipIf.IS_NULL),
        skipSerializingIf = @SerdeSkipSerializingIf(SkipIf.IS_EMPTY)
    )
    private List<String> achievements;
}
```

Available `@SerdeConfig` options:
- `key` - Custom config key name; when omitted, the key comes from `@SerdeKey`, then from `@SerdeWords`, then from the naming strategy
- `comments` - Array of `@SerdeComment`
- `asserts` - Array of `@SerdeAssert`
- `defaults` - Array of `@SerdeDefault`
- `skip` - Array of `@SerdeSkip`
- `skipDeserializingIf` - Array of `@SerdeSkipDeserializingIf`
- `skipSerializingIf` - Array of `@SerdeSkipSerializingIf`

#### `@SerdeWords` - Give the Words of the Key to the Naming Strategy

`@SerdeKey("max-hp-value")` writes `max-hp-value` in every format, because the key is used as is.
`@SerdeWords` gives the *words* of the key instead, and the naming strategy joins them in its own
convention. Use it when the same class is serialized with different strategies, or when the words of
a name cannot be split automatically (`IPv4Address`, `OAuth2`, `maxHPValue`):

```java
class Player {
    @SerdeWords({"max", "hp", "value"})
    private int maxHPValue;

    @SerdeWords({"ipv4", "address"})
    private String ipv4Address;
}
```

| Naming strategy | `{"max", "hp", "value"}` | `{"ipv4", "address"}` |
| --- | --- | --- |
| `IDENTITY` | `maxHpValue` | `ipv4Address` |
| `SNAKE_CASE` | `max_hp_value` | `ipv4_address` |
| `KEBAB_CASE` | `max-hp-value` | `ipv4-address` |
| `CAMEL_CASE` | `maxHpValue` | `ipv4Address` |
| `PASCAL_CASE` | `MaxHpValue` | `Ipv4Address` |

`IDENTITY`, and any strategy written as a lambda, join the words in camelCase and then apply the
strategy; the built-in strategies join them exactly. Prefer `@SerdeKey` for a key that is fixed by an
external format, and `@SerdeWords` for a key that must follow the strategy of the serializer.

A field can have both: the key of a field is a non-blank `@SerdeConfig(key = ...)` first, then
`@SerdeKey`, then `@SerdeWords`, then the naming strategy applied to the field name. The words are
checked when the field is (de)serialized: at least one word, and every word non-empty and made of
letters or digits only, otherwise a `SerdeException` names the class, the field and the bad word.

### Constraints

Eight annotations declare the valid values of a field. The default engine checks them in both
directions, every time it reads a configuration into an object and every time it writes an object
into a configuration, and reports every violation of the conversion at once.

The engines of `serde-gson` and `serde-jackson` check the same constraints, through the metadata layer
of the fork: they raise the same `SerdeConstraintException`, with the same violations in the same
order, the keys being those of the engine (a field renamed by `@SerializedName` or `@JsonProperty` is
reported under its written key). See [Constraints with Gson and Jackson](#constraints-with-gson-and-jackson).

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

| Annotation | Members | Applies to | Meaning |
| --- | --- | --- | --- |
| `@SerdeMin` | `long value` | numbers | at least `value` |
| `@SerdeMax` | `long value` | numbers | at most `value` |
| `@SerdeDecimalMin` | `double value`, `boolean exclusive` (false) | numbers | at least `value`, or more than it if `exclusive` |
| `@SerdeDecimalMax` | `double value`, `boolean exclusive` (false) | numbers | at most `value`, or less than it if `exclusive` |
| `@SerdeLength` | `int min` (0), `int max` (`Integer.MAX_VALUE`) | texts | between `min` and `max` code points |
| `@SerdeSize` | `int min` (0), `int max` (`Integer.MAX_VALUE`) | collections, maps, configurations, arrays | between `min` and `max` elements (entries for a map or a configuration) |
| `@SerdePattern` | `String value` | texts | contains a match of the pattern (portable subset below) |
| `@SerdeAllowedValues` | `String[] value` | texts | equal to one of the values |

*Numbers* are `byte`, `short`, `int`, `long`, `float`, `double`, their wrappers, `BigInteger` and
`BigDecimal`; *texts* are `String` and any `CharSequence`. An annotation on another declared type
(`Object`, `Number`, `Optional`, an enum, `char`, a date, a type variable), two lower or two upper
bounds on one field, a decimal bound that is not finite, an empty interval, an interval that no value
of the type satisfies (`@SerdeMin(300)` on a `byte`), an invalid length or size, a pattern outside
the subset, or allowed values that are empty, repeated or refused by the `@SerdeLength` or the
`@SerdePattern` of the field are *inconsistent declarations*: they are refused at the first use of the
class, before anything is read, with a `SerdeException` whose message names the class, the field, the
annotations and the reason:

```
Invalid constraint on field com.example.BadConfig.count: @SerdeMin(10) is above @SerdeMax(1)
```

A bound wider than the type stays accepted (`@SerdeMax(1000)` on a `byte`).

#### Comparison rules

- `null` is never reported: combine with `@SerdeAssert(NOT_NULL)` to refuse it.
- Numbers are compared exactly, as decimal numbers: a `long` above 2<sup>53</sup> or a `BigDecimal`
  is not rounded, a `float` is compared by its shortest text (`0.1f` is `0.1`), a decimal bound by the
  shortest text of its `double` (`@SerdeDecimalMin(0.1)` is `0.1`). NaN violates every bound; positive
  infinity satisfies every minimum and violates every maximum, negative infinity the reverse.
- The verdict of night-config is exact, while the JavaScript validators that editors use (ajv, the
  JSON service of VS Code) compare doubles: a `long` `9007199254740993` against
  `@SerdeMax(9007199254740992)` is refused by night-config and accepted by such an editor, and so is a
  `BigDecimal` beyond 17 significant digits. For an integer bound beyond 2<sup>53</sup>, use `@SerdeMin`
  and `@SerdeMax` (exact `long` values) rather than the decimal bounds, whose `double` cannot hold it
  (`@SerdeDecimalMax(-9.223372036854775808E18)` on a `long` is refused as an empty interval).
- A length counts Unicode code points, like JSON Schema: an emoji counts one, an unpaired surrogate
  counts one.
- A pattern is searched anywhere in the text, like JSON Schema's `pattern`: write `^` and `$` for a
  whole match.
- The allowed values are compared whole and case sensitive.
- Kotlin unsigned types (`UInt`, `ULong`) are not supported: a bound compares the signed value behind
  them.

#### Portable patterns

A pattern is an ECMA-262 regular expression (Unicode mode, flag `u`) restricted to constructs that
have the same meaning in every engine, so that the verdict of night-config is the one of a JSON Schema
validator. A consumer that checks the pattern with an ECMA-262 engine must compile it with the flag
`u`. Accepted constructs:

| # | Construct | Examples |
| --- | --- | --- |
| P1 | Literal code point outside a class, other than `^ $ \ . * + ? ( ) [ ] { } \|` | `a`, `-`, `é`, `😀`, `/` |
| P2 | Escaped syntax character | `\. \* \+ \? \( \) \[ \] \{ \} \\| \^ \$ \\ \/` |
| P3 | Control escape | `\t \n \r \f \v` |
| P4 | Code escape | `\xHH`, `\uHHHH` (outside `D800`-`DFFF`) |
| P5 | Class escape | `\d \D \w \W` (ASCII) |
| P6 | White space class | `\s \S` (the ECMA-262 white spaces and line terminators) |
| P7 | Any character | `.` (any code point but `\n \r \u2028 \u2029`) |
| P8 | Character class | `[abc]`, `[^a-z0-9_]`, `[\d\s.-]`, `[{}()*+?.$^\|/]` |
| P9 | Range in a class | `a-z`, `\u0041-\u005A`; after a range, `-` then a member is a literal `-` (`[a-b-c]`) |
| P10 | Literal `-` in a class | first or last member, or `\-` |
| P11 | Anchors | `^`, `$` (`$` is the end of the text only) |
| P12 | Word boundary | `\b`, `\B` (outside a class, ASCII word characters) |
| P13 | Groups | `(...)`, `(?:...)` |
| P14 | Lookahead | `(?=...)`, `(?!...)`, not quantified |
| P15 | Alternation | `a\|b`, `a\|` |
| P16 | Quantifiers | `* + ?`, `{n}`, `{n,}`, `{n,m}` with `n <= m <= 2147483647`, each lazy or not |

Refused constructs, with the name given in the message and the 0-based position of the construct:

| Construct | Name |
| --- | --- |
| `(?<=...)`, `(?<!...)` | `lookbehind` |
| `(?<name>...)` | `named group` |
| `\k<name>` (also `[\k]`) | `named backreference` |
| `\1` to `\9` (also in a class) | `backreference` |
| `\0` | `null escape` |
| `(?i)`, `(?i:...)`, any `(?` not in P13 and P14 | `inline flag` (or `atomic group` for `(?>`) |
| `a*+`, `a++`, `a?+`, `a{2}+` | `possessive quantifier` |
| `\p{...}`, `\P{...}` | `Unicode property escape` |
| `\cX` | `control letter escape` |
| any other escaped letter (`\A`, `\z`, `\Z`, `\G`, `\Q`, `\E`, `\h`, `\R`, `\X`, `\e`...), and `\B` in a class | `unknown escape \X` |
| escape of a character other than `^ $ \ . * + ? ( ) [ ] { } \| /` (and `-` in a class): `\-` outside a class, `\,`, `\:`... | `invalid identity escape` |
| `\u{...}` (write the character itself) | `code point escape` |
| quantifier bound above 2147483647 | `quantifier bound too large` |
| `\b` inside a class | `backspace escape in a class` |
| `[` inside a class, `&&` inside a class | `nested class or class intersection` |
| `[]`, `[^]` | `empty class` |
| class escape as the end of a range (`[\d-z]`) | `class escape in a range` |
| `\uD800` to `\uDFFF` escaped | `surrogate escape` |
| quantified lookahead (`(?=a)*`) | `quantified lookahead` |
| quantified assertion (`^*`, `$+`, `\b?`, `\B{2}`) | `quantified assertion` |
| group that may match the empty text under a minimum of 2 or more (`(?:a*){3}`, `(a\|){2,}`) | `quantified group that may match empty` |
| quantifier without an atom (`*a`, `a**`, `\|*`) | `nothing to repeat` |
| lone `{`, `}` or `]` | `lone brace or bracket` |
| `{n,m}` with `n > m`, unbalanced parentheses, unterminated class or escape, a pattern nested too deeply | invalid pattern (detail in the message) |

The subset does not bound the cost of a match: `java.util.regex` backtracks recursively, so a group
repeated over a long text (`^(?:a|b)*$` on a few thousand characters) can exhaust the stack (the check
then raises a `SerdeException` with the field, the pattern and the length of the text, never a
`StackOverflowError`), and nested quantifiers (`(a+)+b`) can take a time exponential in the length of
the text. Write a class rather than an alternation of single characters (`[ab]*`, which matches
1,000,000 characters, rather than `(?:a|b)*`) and avoid nested quantifiers.

#### The error

A conversion that finds violations raises one `SerdeConstraintException` (a `SerdeException`) with all
of them:

```
2 constraint violations:
  - port: must be at most 65535, found 70000
  - servers: must have between 1 and 5 elements, found 6 elements
```

`getViolations()` gives each `ConstraintViolation`: its path (keys and list indexes, like
`SerdeException.getConfigPath()`), its field, the described constraint, the value found and the
message; `getConfigPath()` is the path of the first located violation, empty when none is located. The path of an element of a `Set` is its
index in iteration order (the position in the file for a `LinkedHashSet` built from a list), and the path
of a map value is `String.valueOf(key)`. A violation inside a section that code of the developer
converts (a `TypeAdapter` that calls `ctx.serializeValue`, a `ValueDeserializer` that builds the
instance) is still reported, with an empty path and a message that names the field and its class:
`port of com.example.Backup (not located): must be at least 1, found 0`.

- **Write**: the value checked is the value actually written, after the skip decision and the default
  value of the engine; each `@SerdeDefault` provider and each skip predicate is called once, by the
  engine. On a violation, a `serializeFields` into an existing configuration leaves it as it was: its
  entries, their comments, the blank lines, the comments of the list items and the footer.
- **Read**: a read into an existing object (`deserializeFields(config, object)`, the reload of a live
  configuration) that ends with a `SerdeConstraintException` leaves the object as it was: the fields of
  the object and of its sections, and the content of the collections, maps and arrays that the read
  updated in place (restored element by element when the size did not change, so a fixed-size
  `Arrays.asList` works). Any other conversion error keeps the current behavior.
- **Skipped keys**: a key the engine does not write is not checked on write, and a key absent from the
  file because it is skipped on write under a condition is not checked on read (its value is the one the
  skip implies).
- **Assertions**: on read, a failed `@SerdeAssert` is raised before the constraints; on write, the
  constraints of a field come before its assertions, and the first failed assertion raises the
  violations found before it, if any.
- **Declared types**: the check follows the declared types of the model. Under a key declared with a
  concrete class, an instance of a subtype is checked with the constraints of the declared class, at
  their paths (`Base base = new Derived()` checks the constraints of `Base`); the fields that only the
  subtype declares are never checked. Under an open declared type (`Object`, an interface, an abstract
  class), the runtime class is checked. A constraint behind a value that an adapter writes under a type
  the description does not follow (an `Optional<Inner>`) is never checked. The describer of a
  deserializer alone reads the shape of a type from its class: a class converted by a deserializer of the
  developer and carrying constraints on its own fields is still walked and checked, not located.
- **Cost**: a model that reaches no constraint is converted as before, without any check. A model
  without constraints but with an open type (`Object`, `Map<String, Object>`, an interface) may hold a
  constrained object at runtime, so it is checked: its conversion is slower.
- **Records and Kotlin**: the annotations target fields and record components; on a record component
  they are present on the component and on its private field, and the constraints are read from the
  field. On a Kotlin property without use-site target, the annotation lands on the backing field
  (`@field:SerdeMax(10)` is equivalent); a `@JvmRecord data class` works the same way.

#### Reading the constraints and checking without converting

```java
FieldConstraints port = SerdeConstraints.of(ServerConfig.class.getDeclaredField("port"));
port.minimum();          // Optional[Minimum[value=1, exclusive=false]]
port.maximum();          // Optional[Maximum[value=65535, exclusive=false]]
port.violatedBy(70000);  // [Maximum[value=65535, exclusive=false]]

ConfigKeyDescriber describer = ConfigKeyDescriber.of(ObjectSerializer.standard()).orElseThrow();
TypeKeys.Section section = (TypeKeys.Section) describer.describe(ServerConfig.class);
for (KeyEntry entry : section.entries()) {
    FieldConstraints constraints = SerdeConstraints.of(entry.field());
    // export entry.key() with constraints.all() into a schema
}

ConstraintValidator validator = SerdeConstraints.validator(describer);
validator.checkDeclarations(ServerConfig.class);                           // refuses a bad model
List<ConstraintViolation> violations = validator.validate(new ServerConfig()); // [] if valid
```

`validate` gives the verdict of a write of the object without converting it: it resolves the
`SERIALIZING` default values and the skip annotations itself, so its verdict equals the one of a real
write when the custom skip predicates and the default providers of the model are deterministic (a real
write needs no such thing). It does not see a section that an adapter of the developer writes.

#### Evaluating every assertion and constraint

`SerdeConstraints.evaluator(context)` runs the real conversion in a collecting mode, bound to the
thread and to the duration of the call: a failed assertion keeps its value and the conversion goes on.

```java
SerdeEvaluator evaluator = SerdeConstraints.evaluator(context).orElseThrow();
ModelEvaluation read = evaluator.evaluateRead(config, Server.class);
read.assertionFailures();    // one AssertionFailure per failed condition, with its path
read.constraintViolations(); // every ConstraintViolation
read.all();                  // on read the assertions then the constraints
read.result();               // the object read, with the values of the file
ModelEvaluation write = evaluator.evaluateWrite(server); // constraints then assertions
```

A `CUSTOM` check that throws gives a failure whose `cause()` is its exception. Another error (a wrong
type, a missing key, a check that cannot be found) stops the evaluation with a
`SerdeEvaluationException` whose `getPartialEvaluation()` holds what was collected before it. The same
engines used anywhere else raise as usual.

#### Constraints with Gson and Jackson

The engines of `serde-gson` and `serde-jackson` check the constraints through the metadata layer
(`SerdeMetadata`): before the conversion on write, after it on read, with the same verdict, the same
order and the same restore of an existing configuration or object as the default engine.
`SerdeConstraints.validator(context)` and `SerdeConstraints.evaluator(context)` work with a context of
these engines too. The differences:

- **Conditional keys of Jackson**: whether a key under `@JsonInclude` is written is decided by the
  conversion (`NON_NULL` writes an empty text, `NON_EMPTY` does not). Such a key is checked after the
  conversion, on the value actually written: a violation is raised once the keys are known, and an
  existing configuration given to `serializeFields` is restored first. `validate`, which does not
  convert, checks such a key as if it were written, so it may report a violation that the write would
  not raise (an empty text under `NON_EMPTY`), never miss one. The constraints below a conditional key
  that is not written are not checked either (the fields of a section or of the elements of a list that
  Jackson leaves out), while the assertions of such keys are still raised (the fourth difference).
- **An error of a later field**: with a violation in an earlier field, no conditional key before it,
  and an error that is neither a constraint nor an assertion in a later field (an adapter that fails),
  the default engine raises the later error (it checks field by field during the conversion), while
  Gson and Jackson raise the `SerdeConstraintException` before converting, and leave the destination
  untouched.
- **Sections built by code of the developer**: a section converted by an adapter or a deserializer of
  the developer is reported with an empty path by the default engine (not located), while Gson and
  Jackson report the paths they know.
- **A conditional key before a failed assertion**: the error of Gson and Jackson then waits for the
  conversion, so an error of a later field (an adapter that fails) wins over that assertion, where the
  default engine raises the assertion, or the written conditional key, before converting the later
  field. Gson and Jackson build the tree of the whole value before they write into the destination, so
  an existing configuration given to `serializeFields` is left untouched by that error; the default
  engine restores it when it raises the written conditional key, and leaves the fields converted before
  the assertion written when it raises the assertion.
- **The assertions of a skipped key**: the default engine does not assert a key it skips, nor the fields
  of a section it skips (`@SerdeSkipSerializingIf` on the key, a `CUSTOM` skip of a section: the write
  gives `{}` without error), while Gson and Jackson raise the assertions of every entry whatever they
  write (a key left out under `@JsonInclude` included), in a write as in an evaluation.

#### Replacing the deprecated `@Spec*` annotations

| Deprecated | Replacement in the serde |
| --- | --- |
| `@SpecIntInRange(min, max)`, `@SpecLongInRange` | `@SerdeMin(min)` and `@SerdeMax(max)` |
| `@SpecDoubleInRange`, `@SpecFloatInRange` | `@SerdeDecimalMin` and `@SerdeDecimalMax` |
| `@SpecStringInArray(value)` | `@SerdeAllowedValues(value)` (no `ignoreCase`) |
| `@SpecStringInRange(min, max)` | none (lexicographic order, not exportable) |
| `@SpecEnum` | an enum field |
| `@SpecNotNull` | `@SerdeAssert(NOT_NULL)` |
| `@SpecClassInArray`, `@SpecValidator` | none (`@SerdeAssert(CUSTOM)`, not exportable) |

### Naming Strategies

Transform field names automatically during serialization. An acronym counts as a word of its own,
so `maxHPValue` gives `max_hp_value` in snake_case and `max-hp-value` in kebab-case:

```java
ObjectSerializer serializer = ObjectSerializer.builder()
    .withNamingStrategy(NamingStrategy.SNAKE_CASE)
    .build();

ObjectDeserializer deserializer = ObjectDeserializer.builder()
    .withNamingStrategy(NamingStrategy.SNAKE_CASE)
    .build();
```

The strategy applies to every field without an explicit key, including fields annotated with
`@SerdeConfig` without `key`. A key set with `@SerdeConfig(key = ...)` or `@SerdeKey` is used as is.
A field annotated with `@SerdeWords` is a key whose words are already split: every strategy joins
them in its own convention, so the same class gives `max-hp-value` with `KEBAB_CASE` and
`max_hp_value` with `SNAKE_CASE`. See
[`@SerdeWords`](#serdewords---give-the-words-of-the-key-to-the-naming-strategy) above.

Available strategies:
- `IDENTITY` - No transformation (default)
- `SNAKE_CASE` - `userName` → `user_name`
- `KEBAB_CASE` - `userName` → `user-name`
- `CAMEL_CASE` - `user_name` → `userName`, `MAX_PLAYERS` → `maxPlayers` (a camelCase name such as `serverURL` is kept unchanged)
- `PASCAL_CASE` - `userName` → `UserName`

Only `SNAKE_CASE` and `KEBAB_CASE` split the words: `maxHPValue` gives `max_hp_value` and
`max-hp-value`, and a lone plural `s` stays in the acronym, so `userIDs` gives `user_ids` and
`allowedIPs` gives `allowed-ips`. A mixed-case token is not an acronym (`IPv4Address` gives
`i_pv4_address`), name such a key explicitly with `@SerdeKey`.

---

## TypeAdapter: Custom Generic Type Handling

`TypeAdapter` allows custom serialization/deserialization of generic types while preserving type information.

### Example: Box<T> Wrapper

```java
// Generic wrapper class
class Box<T> {
    private T value;

    public Box(T value) { this.value = value; }
    public T getValue() { return value; }
}

// TypeAdapter implementation
class BoxTypeAdapter<T> implements TypeAdapter<Box<T>, Object> {

    @Override
    public boolean canHandle(Type type) {
        if (type instanceof ParameterizedType pt) {
            return pt.getRawType() == Box.class;
        }
        return type == Box.class;
    }

    @Override
    public Object serialize(Box<T> value, Type type, SerializerContext ctx) {
        return ctx.serializeValue(value.getValue());
    }

    @Override
    public Box<T> deserialize(Object value, Type type, DeserializerContext ctx) {
        Type valueType = Object.class;
        if (type instanceof ParameterizedType pt) {
            Type[] typeArgs = pt.getActualTypeArguments();
            if (typeArgs.length > 0) {
                valueType = typeArgs[0];
            }
        }
        T innerValue = (T) ctx.deserializeValue(value, new TypeConstraint(valueType));
        return new Box<>(innerValue);
    }
}

// Usage
ObjectSerializer serializer = ObjectSerializer.builder()
    .withTypeAdapter(new BoxTypeAdapter<>())
    .build();

ObjectDeserializer deserializer = ObjectDeserializer.builder()
    .withTypeAdapter(new BoxTypeAdapter<>())
    .build();
```

---

## SerdeContext: Type-Aware Config Operations

`SerdeContext` allows you to use TypeAdapters directly with `Config.get()` and `Config.set()` methods, enabling automatic type conversion without manual handling.

### Basic Usage

```java
// Create context with TypeAdapters
SerdeContext ctx = SerdeContext.builder()
    .withTypeAdapter(new ResourceLocationTypeAdapter())
    .build();

// Attach to any Config
Config config = Config.inMemory();
config.setSerdeContext(ctx);

// Use setTyped/getTyped for automatic conversion
ResourceLocation loc = new ResourceLocation("minecraft", "stone");
config.setTyped("block", loc);  // Automatically serializes to String

ResourceLocation retrieved = config.getTyped("block", ResourceLocation.class);
// Automatically deserializes back to ResourceLocation
```

### With Default Values

```java
ResourceLocation defaultLoc = new ResourceLocation("minecraft", "air");
ResourceLocation result = config.getTypedOrElse("missing", ResourceLocation.class, defaultLoc);
```

### Runtime Registration

You can register TypeAdapters at runtime:

```java
SerdeContext ctx = SerdeContext.builder().build();
config.setSerdeContext(ctx);

// Register later
ctx.registerTypeAdapter(new MyTypeAdapter());

// Now it works
config.setTyped("key", myCustomObject);
```

### Integration with FileConfig

Works seamlessly with FileConfig and other Config implementations:

```java
FileConfig config = FileConfig.of("config.toml");
config.load();

SerdeContext ctx = SerdeContext.builder()
    .withTypeAdapter(new ResourceLocationTypeAdapter())
    .build();

config.setSerdeContext(ctx);

// Save custom types
config.setTyped("spawn.location", new ResourceLocation("minecraft", "plains"));
config.save();
config.close();
```

### Using another serialization engine

A `SerdeContext` does not have to use the default engine. Give it a `ConfigSerializer` and a `ConfigDeserializer` - for example the engine of the Gson module,
see [Gson engine](#gson-engine), or of the Jackson module, see [Jackson engine](#jackson-engine) - and every typed operation goes through them. These engines
check the constraints of the serde too (see [Constraints with Gson and Jackson](#constraints-with-gson-and-jackson)).

```java
GsonSerdeEngine engine = GsonSerdeEngine.of(gson);

SerdeContext ctx = new SerdeContext(engine, engine); // or engine.serdeContext()
Config config = Config.inMemory();
config.setSerdeContext(ctx);
```

`getTyped` also accepts a full `java.lang.reflect.Type`, which is how a generic type is read. The
type of a generic parameter comes from the engine you use, for example `TypeToken.getType()` with
Gson or a `TypeReference` with Jackson:

```java
Type listOfLocations = new TypeToken<List<ResourceLocation>>() {}.getType();

List<ResourceLocation> locations = config.getTyped("locations", listOfLocations);
```

The operations that belong to the default engine are only available when that engine is the one in
use: `getSerializer()`, `getDeserializer()` and `registerTypeAdapter(...)` throw an
`IllegalStateException` otherwise. Type adapters are registered in the external engine itself, with
its own configuration (`GsonBuilder`, `ObjectMapper`, ...). Mixing the engines is allowed: writing
with the default engine and reading with an external one is a valid setup.

The Gson engine refuses a local, anonymous or synthetic class instead of writing it as nothing, but
only for the value it is given: a field of type `Object` that holds an anonymous class, inside a
named class, is written as a `null` entry, because the exclusions of Gson answer before any factory
of the module. An enum constant that has a body is not concerned, it is written under the name of
its constant. A constant held by a configuration is written as Gson writes it, so a `@SerializedName`
applies in both directions: a configuration holding `Level.LOW`, whose constant is renamed `low`, is
read into a field of that enum.

Describing the keys of a type reads one key at a time, in a reader that refuses every value, so that
a description never writes into the class it describes. An adapter of yours that builds its value
without asking the reader for one, and one that catches `Throwable` around its read, cannot be
refused: such a key is described as read, and a static field bound to it is assigned with the value
of the adapter. An adapter that skips the value is refused like any other read, and the key it skips
is the one the description calls skipped.

A description needs fresh instances: one for the write, and one per key for the reads, so the
constructor of the class, or your `InstanceCreator`, runs that many times. The description of a type
is computed once and kept, and a read only needs it once: the extra instances happen on the first
read of a class, not on the following ones. A class the describer refuses (no usable constructor, a
constructor that refuses the default values) is read without a description, and the refusal is kept
too, so it is decided once per type. A class with two fields of the same key, a `transient` field and
a `@SerializedName` field that names it for example, is described key by key: both fields carry the
verdicts of the key. Gson binds only the field its exclusions keep, and the conversion follows that
one.

A value of a type that says nothing about its contents comes back as a configuration, not as a
dictionary of Gson: `Object`, the values of a `Map<String, Object>`, a wildcard (`List<?>`,
`Map<String, ?>`), a dictionary or a collection declared raw, and a type variable read through its
declaration (`Box<T>` read as `Box<Object>`, superclass and generic arrays included). A key of a
dictionary is the one Gson read, not the text of the java key: a dictionary keyed by an enum whose
constants are renamed with `@SerializedName`, by an enum that overrides `toString()`, or by a number
the file writes `1` for `1.0`, finds the values of each of its keys. An explicit `TypeAdapter`
or `JsonDeserializer` owns the values it reads, including elements of a set. A factory that
returns the same adapter instance for both the supplied and derived Gson owns its results too.
A factory that creates a fresh adapter for each Gson leaves post-read conversion enabled, even
if that adapter builds its own values. This lets factories that wrap Gson's delegate keep
converting untyped dictionaries into configurations. A serializer-only Gson registration also
leaves the read walk enabled when Gson exposes the registration's direction.

A field-level `@JsonAdapter` naming a `TypeAdapter`, `JsonSerializer`, or `JsonDeserializer` leaves
the field value as Gson supplied it. The same rule applies to these class-level annotations.
An annotation naming a `TypeAdapterFactory` leaves post-read conversion enabled at either level,
including when the factory builds the value itself.

Four limits remain. A target declared as a `Map` keeps the map class Gson chose,
and only its values become configurations. When you run Gson 2.15.0, whose untyped dictionary is a
`java.util.LinkedHashMap` and not the internal class of 2.10.1, any `java.util.LinkedHashMap`
already in an untyped place before the conversion is converted: a value an `InstanceCreator` set,
including inside a typed map or list. A read follows only the fields its configuration carries,
whether it fills a new instance or an existing one, so a value the constructor of the type built for
a key the file does not mention keeps its value at both bounds, and the containers reachable from
the fields a read into an existing instance replaces are left as they are. A final field of a normal
class is replaced like any other field, since Gson sets it by reflection, so a Kotlin `val x: Any?`
comes back as a configuration. Only a value the JVM refuses to assign, a component of a record or a
static final for example, keeps the value Gson gave it, and the containers it holds are converted in
place: the elements of a list, or the values of a dictionary, of a record come back as
configurations. A graph deeper than 512 levels is a `SerdeException`, as said below.

The Gson engine writes held configurations, including live unmodifiable views, as sections.
At Gson 2.10.1, a configuration whose class is anonymous or local (a `new UnmodifiableConfig() { ... }`
of your own) is still written as null, because that version of Gson skips such classes before any
adapter runs; Gson 2.15.0 writes it as a section. Give such a configuration a named class.
A field declared as `Config`, `UnmodifiableConfig` or `CommentedConfig` reads an in-memory
configuration of the corresponding kind. A concrete configuration type needs a Gson adapter if the in-memory implementation is
incompatible with it. A registered configuration adapter takes precedence in the direction it
handles. A general factory that creates a fresh wrapper around Gson's delegate leaves section
conversion to the engine. If that wrapping factory is registered after a configuration adapter
and hides it, the engine uses section conversion instead of the hidden adapter.

When Gson's named module blocks inspection of tree adapter directions, the engine delegates both
directions to Gson. A combined serializer and deserializer handles both directions. A
serializer-only registration handles writes, while Gson can fail to instantiate a `Config`
interface on read. A deserializer-only registration handles reads, while Gson writes through its
delegate and may emit an empty object instead of the section's contents, for a declared `Config`
interface as for a configuration held in an `Object` field. This fallback also leaves model instances returned by tree adapters as Gson built them.

The JSON tree carries the section's keys and values. Comments are lost when a held
configuration passes through that tree. A `Number` whose text is not a decimal, such as a
fraction, raises a `SerdeException` that names it and its path. A write error inside a subclass
names the path through the class the value really has.

A static field is the business of Gson: the default exclusions skip it, and one that Gson binds (an
instance built with `excludeFieldsWithModifiers(Modifier.TRANSIENT)`, for example) is read and
converted like an instance field.

The conversion never writes into a container it did not create. A list of the read is edited in
place, element by element, and a value of a dictionary is replaced in its entry, so a
`CopyOnWriteArrayList`, an access ordered `LinkedHashMap` or a list of yours keeps its class, its
instance and its order, even when it sits inside a shared static map. A collection that is not a
list cannot be edited in place: it is rebuilt in its own kind, and only when one of its elements
changed, so the
elements of a `Set` become configurations too. A collection of yours is left alone, and one an
adapter of yours built that cannot be built again is a `SerdeException` naming it, rather than a
collection of another kind that would lose the elements the conversion changed. A graph deeper than
512 levels is a `SerdeException`, since the conversion is recursive.

A sorted set orders its elements, which is where the number policy of the engine shows: with exact
numbers, `[1, 2.5]` is an `Integer` and a `Double`, which no natural order compares, where a plain
Gson reads two `Double`s. A set declared `SortedSet`, `NavigableSet` or `TreeSet`, whose element type
is untyped (`SortedSet<Object>`, or one declared raw), is therefore read with an order of value: two
numbers compare by the value of their literal, so `1` and `2.5` are ordered, and `1` and `1.0` are
the one element Gson keeps. A subclass of those declarations keeps the order of Gson, and so does a
set an adapter of yours reads: `[1, 2.5]` then fails as it would without this engine. The elements
of such a set are never sections, which no order compares: a section is an error that says to
declare the type of the elements, or to use a set that does not sort. A sorted set of a declared
element type is left to Gson, whose `TreeSet` orders it, and when those elements are not comparable
the engine says that a sorted set needs comparable elements or a comparator. Because a set orders
or drops its elements, the conversion of an element of a set is not told which member of the file it
came from, so it follows all of its fields, unlike the rest of the read: an element that follows a
duplicate of another one keeps its own untyped sections. The comparator of a `TreeSet` you already
hold is not reused either, since Gson builds the set of the read.

A class that implements `Iterable` without being a `Collection` is an object like another: Gson
builds it from its fields, and the conversion follows those fields.

Numbers keep the type their literal is written with: `100` is read as an `Integer`, `1E2` as a
`Double`, and a literal no double carries exactly, `1e400` or `12345678901234567890.5`, as a
`BigDecimal`, where a plain Gson would give an `Infinity` or lose a digit.

---

## Gson engine

The `serde-gson` module converts your objects with the Gson of your environment, so that the
annotations and the adapters you already use with Gson (`@SerializedName`, `@Expose`,
`@JsonAdapter`, `TypeAdapter`, `InstanceCreator`, ...) apply to your configuration files, in every
format of the fork. The comments, the default values, the assertions and the naming strategy of
the fork are applied on top of it.

### Dependency

Gson is not a dependency of the module: it is provided by the environment (Minecraft, a server),
and neither the POM nor the Gradle metadata of `serde-gson` cite it. Outside such an environment,
add Gson yourself.

```kotlin
dependencies {
    implementation("re.neotamia.night-config:serde-gson:VERSION")
    // only outside Minecraft or a server that provides Gson
    implementation("com.google.code.gson:gson:2.10.1")
}
```

The module is compiled against Gson 2.10.1 and tested against 2.10.1 and 2.15.0, the bounds of the
supported range, which follow the Gson of the Minecraft versions that can load the fork:

| Minecraft | Gson |
|-----------|------|
| 1.20.5 to 1.21.3 | 2.10.1 |
| 1.21.4 to 1.21.10 | 2.11.0 |
| 1.21.11 to 26.1.2 | 2.13.2 |
| 26.2 and 26.3 | 2.14.0 |
| 26.4 | 2.15.0 |

Minecraft 1.20 to 1.20.4 run on Java 17 and cannot load the fork, which requires Java 21. How to
raise a bound is described in [CONTRIBUTING.md](CONTRIBUTING.md#raising-the-supported-gson-version).

Under NeoForge and Forge, Gson is loaded as a named module: the module refers to none of its internal
packages, so it needs no `--add-exports`.

### Build and attach the context

```java
Gson gson = new GsonBuilder()
        .registerTypeAdapter(Color.class, new ColorAdapter())
        .create();

// the default naming of Gson (the Java names, or the policy of your instance)
GsonSerdeEngine engine = GsonSerdeEngine.of(gson);

// or with a naming strategy of the fork
GsonSerdeEngine kebab = GsonSerdeEngine.builder(gson)
        .namingStrategy(NamingStrategy.KEBAB_CASE)
        .build();

CommentedFileConfig config = CommentedFileConfig.of("settings.toml");
config.load();
config.setSerdeContext(kebab.serdeContext());

Settings settings = config.getTyped("settings", Settings.class);
config.setTyped("settings", settings); // comments, defaults and assertions of the fork applied
```

`serdeContext()` returns a new `SerdeContext` that reads and writes with the engine. The engine also
implements `ConfigSerializer` and `ConfigDeserializer` directly (`serialize`, `serializeFields`,
`deserialize`, `deserializeFields`, `deserializeToRecord`), and `ConfigKeyDescriber`, which gives
the keys it writes and reads for a type.

Your instance of Gson is never modified: the engine derives its own with `gson.newBuilder()`, which
keeps every setting of yours, and only changes what the fork needs:

- null fields are written (`serializeNulls()`), so that a `null` gives the same entry as with the
  default engine;
- numbers keep the Java type they are written with (`Integer`, `Long`, `Short`, `Byte`, `Float`,
  `Double`), `BigInteger` and `BigDecimal` are written as text, and a decimal towards an integer is
  refused unless it is whole (`3.0` is read as `3`, `3.5` is an error);
- enums are strict: an unknown name is an error that lists the accepted names;
- Gson does not build an object through `Unsafe` (`disableJdkUnsafe()`): a class without a usable
  no-argument constructor needs an `InstanceCreator`, instead of being read half built;
- the naming bridge, when you ask for it.

The output options of your instance (indentation, HTML escaping) have no effect: the text of the
file is written by the format of the fork.

### `GsonNamingBridge`

`GsonNamingBridge.of(strategy)` turns a `NamingStrategy` of the fork into a `FieldNamingStrategy` of
Gson, for an instance you build yourself: it gives the same keys as the `namingStrategy` option of
the builder.

```java
Gson gson = new GsonBuilder()
        .setFieldNamingStrategy(GsonNamingBridge.of(NamingStrategy.KEBAB_CASE))
        .create();
```

The bridge names every field by its Java name, a field that carries `@SerdeConfig` included, like
the default engine. A `@SerializedName` wins over the bridge. The strategies of the fork and the
policies of Gson differ: `NamingStrategy.KEBAB_CASE` names `maxHP` `max-hp`, where
`FieldNamingPolicy.LOWER_CASE_WITH_DASHES` names it `max-h-p`, so a file written by the default
engine in kebab-case is read back by the bridge, not by the policy.

### Annotations of the fork with Gson

`@SerdeComment`, `@SerdeDefault`, `@SerdeAssert`, and a `@SerdeConfig` that only fills `comments`,
`defaults` or `asserts`, are applied with Gson as with the default engine, and so are the constraint annotations (see
[Constraints with Gson and Jackson](#constraints-with-gson-and-jackson)). The annotations of the
default engine that change a key or the presence of a field are refused, on key access as on every
conversion, with a `SerdeException` that names the class, the field and the equivalent of Gson, at
the path of the field:

| Annotation of the default engine | Equivalent with Gson |
|----------------------------------|----------------------|
| `@SerdeKey("k")`, `@SerdeConfig(key = "k")` | `@SerializedName("k")` |
| `@SerdeSkip` (`ALWAYS`), `@SerdeConfig(skip = ...)` | `transient`, or `@Expose` with `excludeFieldsWithoutExposeAnnotation()` |
| `@SerdeSkipSerializingIf(ALWAYS)` | `@Expose(serialize = false)` |
| `@SerdeSkipDeserializingIf(ALWAYS)` | `@Expose(deserialize = false)` |
| `@SerdeSkip...` according to the value (`IS_NULL`, `IS_EMPTY`, `IS_MISSING`, `CUSTOM`) | none |

An assertion that fails is a `SerdeAssertException` with the path of the entry, at any depth; the
default engine wraps the one of a nested section in a `SerdeException`, with the same message.

### Known gaps

Compared with the default engine:

- a key missing from the file, without a default value, leaves the field as the constructor built
  it, where the default engine raises an error;
- a `char` is written as a string, where the default engine writes a `Character`;
- a dictionary with keys that are not text (`Map<Integer, String>`) is written with text keys and
  read back, where the default engine raises an error;
- a native date of TOML or YAML (`LocalDate`, ...) cannot be read, with or without an adapter, since
  a JSON tree carries no date: the error names the path and the type. On write, an adapter of
  yours writes what it produces (a string);
- a numeric string is accepted for a number (`"3"` is read into an `int`);
- `NaN` and the infinities are refused, unless your instance is built with
  `serializeSpecialFloatingPointValues()`; a decimal towards a `float` is rounded, where the
  default engine refuses a lossy conversion;
- a record is read without its metadata (default values, assertions), like the default engine
  does; it is written with them;
- a class without a usable no-argument constructor is refused without an `InstanceCreator`;
- polymorphism is out of scope: a field is read as its declared type.

Key access (`describe`) needs fresh instances of a class to observe what Gson writes and reads.
A class without a usable constructor, or whose constructor refuses the default values (a record
with `requireNonNull` in its canonical constructor), cannot be described, nor enter a schema
generated from the description, as long as an `InstanceCreator` does not return a valid instance.
The metadata of such a class cannot be applied either, so the fields Gson binds of it must not
carry annotations of the fork: such an annotation is refused at the path of the field, with the
equivalent of Gson for an annotation that changes a key or the presence of a field, and with the
reason of the refusal for a comment, a default value or an assertion. The metadata annotations of
a field Gson does not bind (`transient`, `static`, excluded by `@Expose`, a version or an exclusion
strategy) are not concerned, and neither is the value of a field with its own `@JsonAdapter` (its
own annotations are checked, like those of any bound field) or of a type with an adapter. An
annotation that changes a key or the presence of a field (`@SerdeKey`, `@SerdeSkip...`) is refused
by key access (`describe`) on any field, bound or not. The values of the other fields are walked
like those of any section: a section below such a class gets its metadata, and a value whose class
carries an annotation Gson does not apply is refused at its path. Gson converts the class itself as
it can: a record that refuses the default values is written and read; a class without a usable
no-argument constructor is written, and refused on read without an `InstanceCreator`.

The check happens before the conversion, so it can take the place of an error of Gson: an abstract
declared type whose field carries a metadata annotation, read without an adapter (`Shape shape`
with `@SerdeComment` on `Shape.kind`), gives the refusal of the metadata at `[shape, kind]` rather
than the "Abstract classes can't be instantiated" of Gson. With an `InstanceCreator`, the type is
described and read with its metadata.

Two more limits of the metadata layer: the sections with metadata of a `Set` (or of another
collection that is not a list) are refused on read with the path of the collection, since its
elements cannot be paired with the entries of the file; and when the root of a write is a list of
sections (`serialize(List.of(section), ...)`), the comments of its sections are not placed.

---

## Jackson engine

The `serde-jackson` module converts your objects with a Jackson `ObjectMapper` you configure, so
that the annotations, the modules and the serializers you already use with Jackson
(`@JsonProperty`, `@JsonAlias`, `@JsonIgnore`, `@JsonInclude`, `SimpleModule`, ...) apply to your
configuration files, in every format of the fork. The comments, the default values, the assertions
and the naming strategy of the fork are applied on top of it.

### Dependency

The module supports Jackson 3.x only: the packages `tools.jackson` (`tools.jackson.databind.ObjectMapper`),
with the annotations of `com.fasterxml.jackson.annotation`, which Jackson 3 keeps. A Jackson 2.x
mapper (`com.fasterxml.jackson.databind.ObjectMapper`) is another class and does not compile with the
module. Jackson is not provided by Minecraft, so it is a dependency of the module
(`tools.jackson.core:jackson-databind` 3.3.0), transitive for the projects that choose it; the other
modules of the fork never depend on it. The module is tested against 3.3.0 and against the latest
3.x release (3.3.1, the `jacksonUpperBound` suite of `./gradlew :serde-jackson:check`).

```kotlin
dependencies {
    implementation("re.neotamia.night-config:serde-jackson:VERSION")
}
```

### Build and attach the context

```java
ObjectMapper mapper = JsonMapper.builder()
        .addModule(new SimpleModule().addSerializer(Color.class, new ColorSerializer()))
        .build();

// the naming of your mapper
JacksonSerdeEngine engine = JacksonSerdeEngine.of(mapper);

// or with a naming strategy of the fork
JacksonSerdeEngine kebab = JacksonSerdeEngine.builder(mapper)
        .namingStrategy(NamingStrategy.KEBAB_CASE)
        .build();

config.setSerdeContext(kebab.serdeContext());
Settings settings = config.getTyped("settings", Settings.class);
```

Like the Gson engine, it implements `ConfigSerializer`, `ConfigDeserializer` and
`ConfigKeyDescriber`, and `serdeContext()` returns a new `SerdeContext` that uses it in both
directions.

Your mapper is never modified: the engine derives its own with `mapper.rebuild()`, which keeps every
setting of yours, and only changes what the fork needs:

- the default inclusion is `ALWAYS`, so that a `null` field gives the same entry as with the default
  engine, whatever the inclusion of your mapper; an explicit `@JsonInclude` on a class or a property
  is kept;
- `ACCEPT_FLOAT_AS_INT` is disabled, and a `byte` keeps its type (a module writes it as a
  `POJONode`; a `short` already keeps its type) and its range: Jackson would read `200` as `-56`,
  the engine refuses a number out of -128 to 127. The serializer and the deserializer of `byte` of
  the engine take precedence over yours;
- an enum constant is written and read under its name, like the default engine, where Jackson 3
  uses `toString()` by default (`WRITE_ENUMS_USING_TO_STRING` and `READ_ENUMS_USING_TO_STRING` are
  disabled); `@JsonProperty` and `@JsonValue` on a constant still apply;
- the properties follow the order of the default engine (the fields of the class, then those of its
  superclasses, in declaration order), although Jackson 3 sorts them alphabetically by default; an
  explicit `@JsonPropertyOrder` or `@JsonProperty(index = ...)` is respected;
- a value read into an untyped target (`Object`, the values of a `Map<String, Object>`, the elements
  of a `List<Object>`) is a configuration value: a section becomes an in-memory configuration, and a
  date of TOML or YAML stays a date; a configuration you hold is written as the section it is, and a
  field declared as a `Config` reads an in-memory configuration. The engine registers its own
  deserializer for `Object` and for the configuration interfaces, which takes precedence over one of
  yours for those types;
- the naming bridge, when you ask for it.

A date of TOML or YAML is read as it is: the tree carries it in a `POJONode`, which the deserializers
of `java.time` accept.

### `JacksonNamingBridge`

`JacksonNamingBridge.of(strategy)` turns a `NamingStrategy` of the fork into a
`PropertyNamingStrategy` of Jackson, for a mapper you build yourself, with the same keys as the
`namingStrategy` option of the builder:

```java
ObjectMapper mapper = JsonMapper.builder()
        .propertyNamingStrategy(JacksonNamingBridge.of(NamingStrategy.KEBAB_CASE))
        .build();
```

The bridge renames the implicit name of every property (field, accessor, creator parameter), a field
that carries `@SerdeConfig` included; a `@JsonProperty` with a name wins. The strategies of the fork
and of Jackson differ on some names: `userID2Name` is `user-id2-name` with
`NamingStrategy.KEBAB_CASE` and `user-i-d2-name` with `PropertyNamingStrategies.KEBAB_CASE`.

### Annotations of the fork with Jackson

`@SerdeComment`, `@SerdeDefault`, `@SerdeAssert`, and a `@SerdeConfig` that only fills `comments`,
`defaults` or `asserts`, are applied with Jackson as with the default engine, and so are the constraint annotations (see
[Constraints with Gson and Jackson](#constraints-with-gson-and-jackson)). The annotations of the
default engine that change a key or the presence of a field are refused, on key access as on every
conversion, with the equivalent of Jackson in the message and the path of the field:

| Annotation of the default engine | Equivalent with Jackson |
|----------------------------------|-------------------------|
| `@SerdeKey("k")`, `@SerdeConfig(key = "k")` | `@JsonProperty("k")` |
| `@SerdeSkip` (`ALWAYS`), `@SerdeConfig(skip = ...)` | `@JsonIgnore` |
| `@SerdeSkipSerializingIf(ALWAYS)` | `@JsonProperty(access = WRITE_ONLY)` |
| `@SerdeSkipDeserializingIf(ALWAYS)` | `@JsonProperty(access = READ_ONLY)` |
| `@SerdeSkip...` according to the value (`IS_NULL`, `IS_EMPTY`, `IS_MISSING`) | `@JsonInclude(NON_NULL / NON_EMPTY)` on write; none on read |
| `@SerdeSkip...` with `CUSTOM` | `@JsonInclude(value = CUSTOM, valueFilter = ...)` on write; none on read |

A class whose keys are not fixed cannot be described key by key, nor converted: a property
`@JsonUnwrapped`, an any-getter (`@JsonAnyGetter`) and an any-setter (`@JsonAnySetter`) are refused
with a `SerdeException` at the path of the section.

### Known gaps

Compared with the default engine:

- visibility is the one of your mapper: a private field without accessor is not a property, so it
  is neither written nor read, where the default engine converts every field (the models should
  have public fields, accessors, or be records);
- a decimal towards an integer is refused, even `3.0`, which the default engine reads as `3`;
- an explicit `@JsonInclude` omits the property (key access reports it `CONDITIONAL`), where the
  default engine writes a `null` entry;
- a key missing from the file, without a default value, leaves the property as the constructor
  built it, where the default engine raises an error;
- a `char` is written as a string, and Jackson reads a text of several characters (`"12"`) or a
  number (`65`) into a `char`;
- a number too large for a `float` (`1e40`) is read as `Infinity`;
- a dictionary with keys that are not text (`Map<Integer, String>`) is written with text keys and
  read back, where the default engine raises an error;
- an array of bytes is written as a list of `Byte`, like the default engine, and read back from a
  list of numbers in the range of a byte; a text (base64) is refused, like the default engine
  does; an array of bytes held by a configuration reaches an untyped target as a list of `Byte`;
- a `byte` is read from a number in its range only, never from a text; the other integer types
  accept a numeric text (`"12"`), which the default engine refuses;
- a record is read without its metadata (default values, assertions), like the default engine
  does, and cannot be read into an existing instance (`deserializeFields` refuses it, since Jackson
  builds a record from its components);
- a cycle Jackson breaks itself (`@JsonIdentityInfo`, an ignoral or an inclusion of the back
  reference, a serializer of the back field) is written as Jackson writes it; a cycle it does not
  break (two objects that hold each other) fails in Jackson, and the engine reports it as a
  `SerdeException` that names the cycle, with a path cut after 64 keys;
- the metadata layer refuses a value nested more than 512 levels deep (a value that is not a
  scalar, more than 512 keys and list indexes below the root), with the Gson engine as with the
  Jackson engine. The limit follows the fields of the sections and the elements of the lists and
  dictionaries: the content of an `Optional`, of an `AtomicReference` or of a property with a
  getter only is not followed. The bound assumes a thread stack of at least 512 KiB;
- polymorphism is out of scope.

The limits of the metadata layer are the same as with Gson: the sections with metadata of a `Set`
are refused on read with the path of the collection, and when the root of a write is a list of
sections, the comments of its sections are not placed.

---

## Concurrent Configurations

For multi-threaded applications, use thread-safe configurations from the `concurrent` package.

### Available Implementations

- **`SynchronizedConfig`** - Uses synchronized blocks
- **`StampedConfig`** - Uses `StampedLock` for better performance

### Bulk Operations

The key feature is atomic bulk operations:

```java
ConcurrentConfig config = new SynchronizedConfig();

// Atomic bulk update
List<String> result = config.bulkUpdate(c -> {
    List<String> players = c.get("players");
    players.add("NewPlayer");
    players.remove("BadPlayer");
    c.set("players", players);
    return players;
});

// Atomic bulk read
String data = config.bulkRead(c -> {
    String name = c.get("name");
    int score = c.getInt("score");
    return name + ": " + score;
});
```

> **Important:** In bulk operations, only use the config view provided to your function (`c`), not the original config reference.

### FileConfig Thread Safety

`FileConfig` uses `ConcurrentConfig` internally and supports the same bulk operations:

```java
FileConfig config = FileConfig.builder("config.toml").build();

config.bulkUpdate(c -> {
    c.set("key1", "value1");
    c.set("key2", "value2");
});
```

---

# Modules and Dependencies

NightConfig is modular. Add only what you need:

| Module | Description | Dependency |
|--------|-------------|------------|
| `core` | Core API (Config, FileConfig, etc.) | Always required |
| `toml` | TOML format support | `re.neotamia.night-config:toml` |
| `json` | JSON format support | `re.neotamia.night-config:json` |
| `yaml` | YAML format support | `re.neotamia.night-config:yaml` |
| `hocon` | HOCON format support | `re.neotamia.night-config:hocon` |
| `serde-gson` | Conversion engine backed by Gson, provided by the environment ([Gson engine](#gson-engine)) | `re.neotamia.night-config:serde-gson` |
| `serde-jackson` | Conversion engine backed by Jackson 3.x, a dependency of the module ([Jackson engine](#jackson-engine)) | `re.neotamia.night-config:serde-jackson` |

### Repository Configuration

Add the NeoTamia repository to your build configuration:

#### Gradle (Kotlin DSL)

```kotlin
repositories {
    maven {
        url = uri("https://repo.neotamia.re/releases")
    }
    // For snapshots:
    // maven {
    //     url = uri("https://repo.neotamia.re/snapshots")
    // }
}

dependencies {
    implementation("re.neotamia.night-config:core:VERSION")
    implementation("re.neotamia.night-config:toml:VERSION")
}
```

#### Gradle (Groovy DSL)

```groovy
repositories {
    maven { url 'https://repo.neotamia.re/releases' }
    // For snapshots:
    // maven { url 'https://repo.neotamia.re/snapshots' }
}

dependencies {
    implementation 're.neotamia.night-config:core:VERSION'
    implementation 're.neotamia.night-config:toml:VERSION'
}
```

#### Maven

```xml
<repositories>
    <repository>
        <id>neotamia-releases</id>
        <url>https://repo.neotamia.re/releases</url>
    </repository>
    <!-- For snapshots:
    <repository>
        <id>neotamia-snapshots</id>
        <url>https://repo.neotamia.re/snapshots</url>
    </repository>
    -->
</repositories>

<dependencies>
    <dependency>
        <groupId>re.neotamia.night-config</groupId>
        <artifactId>core</artifactId>
        <version>VERSION</version>
    </dependency>
    <dependency>
        <groupId>re.neotamia.night-config</groupId>
        <artifactId>toml</artifactId>
        <version>VERSION</version>
    </dependency>
</dependencies>
```

---

# Running the Examples

Each file in `examples/src/main/java` has a main function and shows how to use NightConfig for many different use cases.

To run an example:
1. Clone this repository.
2. `cd` to it
3. Run `./gradlew examples:run -PmainClass=${CLASS}` by replacing `${CLASS}` with the example of your choice.

For example, to run [FileConfigExample.java](examples/src/main/java/FileConfigExample.java):
```sh
./gradlew examples:run -PmainClass=FileConfigExample
```

Available examples:
- `FileConfigExample` - Basic file configuration usage
- `AutosaveExample` - Automatic saving on modification
- `AutoreloadExample` - Automatic reloading on file change
- `ConfigSpecExample` - Configuration validation and correction
- `TypeAdapterExample` - Custom generic type handling
- `TypeAdapterWithListExample` - TypeAdapter with collections
- `SerdeContextExample` - Type-aware get/set with TypeAdapters
- `CommentedConfigExample` - Working with comments

---

# Project Building

NightConfig is built with Gradle. The project is divided in several modules, the "core" module plus one module per supported configuration format. Please [read the wiki for more information](https://github.com/TheElectronWill/Night-Config/wiki/Modules-and-dependencies).

## Publishing

Releases are published to `https://repo.neotamia.re/releases`, and also to
[Maven Central](https://central.sonatype.com/artifact/re.neotamia.night-config/core) when the `MAVEN_CENTRAL`
repository variable is `true`. The Central publication is set up by the
[`com.vanniktech.maven.publish.base`](https://vanniktech.github.io/gradle-maven-publish-plugin/) plugin in
`buildSrc/src/main/kotlin/night-config-lib.gradle.kts`.

The CI publishes on `v*` tags only; other runs (branches, pull requests, manual runs on a branch) only build and
test. On a tag, when `MAVEN_CENTRAL` is `true`, it first runs
`./gradlew publishAndReleaseToMavenCentral -PmavenCentral=true`. That task uploads the deployment, then waits (up to
15 minutes) until Central has validated it, and fails the job if Central rejects it. The CI then runs
`./gradlew publish -Drepository.name=releases` for `repo.neotamia.re/releases`. Credentials alone never enable
Central: only `-PmavenCentral=true` does, and it is refused for a `-SNAPSHOT` version, because Maven Central never
accepts snapshots.

| Gradle property | Organization secret / variable |
|-----------------|--------------------------------|
| `mavenCentralUsername` | `MAVEN_CENTRAL_USERNAME` (Central Portal user token) |
| `mavenCentralPassword` | `MAVEN_CENTRAL_PASSWORD` |
| `signingInMemoryKey` | `SIGNING_KEY` (ASCII-armored GPG private key) |
| `signingInMemoryKeyPassword` | `SIGNING_PASSWORD` |

The workflow passes them as `ORG_GRADLE_PROJECT_*` environment variables, together with `MAVEN_USERNAME` and
`MAVEN_PASSWORD` for repo.neotamia.re. The artifacts are signed only when `SIGNING_KEY` is set, on every repository.
So once `SIGNING_KEY` is set, a wrong `SIGNING_PASSWORD` makes every publication fail, repo.neotamia.re included.

Locally, only `./gradlew publishToMavenLocal` works without credentials. `./gradlew publish` targets
`https://repo.neotamia.re/snapshots` (`-Drepository.name=releases` for the releases) and needs the `MAVEN_USERNAME`
and `MAVEN_PASSWORD` environment variables, or the `neotamiaSnapshotsUsername` / `neotamiaSnapshotsPassword`
(`neotamiaReleases*`) Gradle properties.

If Central accepted a release but the repo.neotamia.re step then failed, rerunning the job would publish the same
version to Central again, which Central refuses. Instead, set the `MAVEN_CENTRAL` variable to `false`, start a new
run of the workflow on the tag (Actions, *Run workflow*, pick the tag), then set the variable back to `true`. Or
publish by hand from the tag with `./gradlew publish -Drepository.name=releases`, with the signing properties set so
that the artifacts are signed like the CI ones.

## Old Android modules

Older versions of Android (before Android Oreo) didn't provide the packages `java.util.function` and `java.nio.file`, which NightConfig heavily uses.
To attempt to mitigate these issues, I made a special version of each modules, suffixed with `_android`, that you could use instead of the regular modules.

These old `_android` modules are deprecated and will no longer receive updates.
The maintainance burden of these modules is not worth it, and these versions of Android have reached end of life since several years already.
