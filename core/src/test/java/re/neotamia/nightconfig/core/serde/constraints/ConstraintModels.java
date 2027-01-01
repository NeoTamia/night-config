package re.neotamia.nightconfig.core.serde.constraints;

import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.DeserializerContext;
import re.neotamia.nightconfig.core.serde.SerializerContext;
import re.neotamia.nightconfig.core.serde.TypeAdapter;
import re.neotamia.nightconfig.core.serde.TypeConstraint;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAllowedValues;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert.AssertThat;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDecimalMax;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDecimalMin;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault.WhenValue;
import re.neotamia.nightconfig.core.serde.annotations.SerdeLength;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMax;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMin;
import re.neotamia.nightconfig.core.serde.annotations.SerdePattern;
import re.neotamia.nightconfig.core.serde.annotations.SerdePhase;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSize;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipDeserializingIf;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipDeserializingIf.SkipDeIf;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf.SkipSerIf;

import java.io.File;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.net.URL;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Models of the tests of the constraints, in a package of their own: the tests use them through
 * the public API only.
 */
public final class ConstraintModels {

    private ConstraintModels() {
    }

    // ---- the server of contract constraint-annotations § 5 ----

    public static class ServerConfig {
        @SerdeMin(1) @SerdeMax(65535)
        public int port = 25565;

        @SerdeDecimalMin(value = 0, exclusive = true) @SerdeDecimalMax(1)
        public double ratio = 0.5;

        @SerdeLength(min = 1, max = 16) @SerdePattern("^[a-z][a-z0-9_]*$")
        public String name = "server";

        @SerdeAllowedValues({"survival", "creative"})
        public String mode = "survival";

        @SerdeSize(min = 1, max = 5)
        public List<String> servers = List.of("example.org");

        public Limits limits = new Limits();

        public List<Backup> backups = new ArrayList<>(List.of(new Backup(1), new Backup(2)));

        @SerdeSize(max = 3)
        public Map<String, Integer> weights = new LinkedHashMap<>(Map.of("a", 1));

        @SerdeSize(min = 1)
        public String[] tags = {"main"};
    }

    public static class Limits {
        @SerdeMax(100)
        public int players = 10;

        public Limits() {
        }

        public Limits(int players) {
            this.players = players;
        }
    }

    public static class Backup {
        @SerdeMin(1) @SerdeMax(65535)
        public int port = 1;

        public Backup() {
        }

        public Backup(int port) {
            this.port = port;
        }
    }

    public record Point(@SerdeMin(0) int x, @SerdeMax(9) int y) {
    }

    // ---- default values ----

    public static class WithDefault {
        @SerdeDefault(provider = "defaultSlots", phase = SerdePhase.DESERIALIZING,
            whenValue = WhenValue.IS_MISSING)
        @SerdeMax(100)
        public int slots = 10;

        @SerdeDefault(provider = "defaultName", phase = SerdePhase.SERIALIZING,
            whenValue = WhenValue.IS_EMPTY)
        @SerdeLength(min = 1)
        public String name = "";

        public int defaultSlots() {
            return 500;
        }

        public String defaultName() {
            return "named";
        }
    }

    /** A write default that its own constraint refuses. */
    public static class WithBadWriteDefault {
        @SerdeDefault(provider = "defaultName", phase = SerdePhase.SERIALIZING,
            whenValue = WhenValue.IS_EMPTY)
        @SerdeLength(max = 3)
        public String name = "";

        public String defaultName() {
            return "too long";
        }
    }

    /** A write default provider that returns 1, then 70000. */
    public static class CountingDefault {
        public int calls;

        @SerdeDefault(provider = "next", phase = SerdePhase.SERIALIZING,
            whenValue = WhenValue.IS_NULL)
        @SerdeMax(100)
        public Integer value;

        public Integer next() {
            calls++;
            return calls == 1 ? 1 : 70000;
        }
    }

    /** A section given by a write default provider. */
    public static class WithDefaultSection {
        @SerdeDefault(provider = "defaultLimits", phase = SerdePhase.SERIALIZING,
            whenValue = WhenValue.IS_NULL)
        public Limits limits;

        public Limits defaultLimits() {
            return new Limits(101);
        }
    }

    // ---- skips ----

    public static class WithSkip {
        @SerdeSkip
        @SerdeMin(1)
        public int always = 0;

        @SerdeSkipDeserializingIf
        @SerdeMin(1)
        public int readSkipped = 1;

        @SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
        @SerdeSize(min = 1)
        public List<String> tags = List.of();

        public int other = 1;
    }

    public static class SkipIfEmptyMinTwo {
        @SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
        @SerdeSize(min = 2)
        public List<String> tags = List.of("a");
    }

    /** A custom write skip predicate that answers in turn the given values. */
    public static class CustomSkip {
        public boolean[] answers = {false, true};
        public int calls;

        @SerdeSkipSerializingIf(value = SkipSerIf.CUSTOM, customCheck = "skip")
        @SerdeMin(1)
        public int port = 0;

        public boolean skip(int value) {
            return answers[Math.min(calls++, answers.length - 1)];
        }
    }

    public static class ReadSkips {
        public int other = 1;

        @SerdeSkipDeserializingIf(SkipDeIf.IS_MISSING)
        @SerdeMin(1)
        public int port = 0;

        @SerdeSkipDeserializingIf(value = SkipDeIf.CUSTOM, customCheck = "always")
        @SerdeMin(1)
        public int custom = 0;

        public boolean always(Object value) {
            return true;
        }
    }

    public static class AllWriteSkipped {
        public int calls;

        @SerdeSkipSerializingIf(value = SkipSerIf.CUSTOM, customCheck = "skip")
        @SerdeMin(1)
        public int port = 0;

        public boolean skip(int value) {
            calls++;
            return true;
        }
    }

    public static class ParentOfAllWriteSkipped {
        public AllWriteSkipped section = new AllWriteSkipped();
    }

    public static class AllReadSkipped {
        @SerdeSkipDeserializingIf(SkipDeIf.IS_MISSING)
        @SerdeMin(1)
        public int port = 0;
    }

    public static class ParentOfAllReadSkipped {
        public AllReadSkipped section = new AllReadSkipped();
    }

    public static class SharedSkip {
        @SerdeSkip
        public Backup hidden;
        public Backup shown;
    }

    // ---- assertions and constraints ----

    public static class ConstraintThenAssert {
        @SerdeMin(1)
        public int port = 0;
        @SerdeAssert(AssertThat.NOT_NULL)
        public String name = null;
    }

    public static class AssertThenConstraint {
        @SerdeAssert(AssertThat.NOT_NULL)
        public String name = null;
        @SerdeMin(1)
        public int port = 0;
    }

    public static class AssertInner {
        @SerdeAssert(AssertThat.NOT_NULL)
        public String name = null;
    }

    /** A constraint violation, then a nested section whose field fails an assertion. */
    public static class ConstraintThenNestedAssert {
        @SerdeMin(1)
        public int port = 0;
        public AssertInner inner = new AssertInner();
    }

    // ---- inheritance, open and closed types ----

    public static class Base {
        @SerdeMax(10)
        public int level = 1;
    }

    public static class Derived extends Base {
        public String own = "own";
    }

    public static class Plain {
        public int a = 1;
        public String b = "b";
        public List<Integer> c = List.of(1, 2);
    }

    public static class Holder {
        public Object value;
    }

    public static class WithDuration {
        @SerdeMin(1)
        public int port = 1;
        public Duration timeout = Duration.ofSeconds(5);
    }

    public static final class DurationAdapter implements TypeAdapter<Duration, String> {
        @Override
        public boolean canHandle(Type type) {
            return type == Duration.class;
        }

        @Override
        public String serialize(Duration value, Type type,
                                SerializerContext ctx) {
            return value.toString();
        }

        @Override
        public Duration deserialize(String value, Type type,
                                             DeserializerContext ctx) {
            return Duration.parse(value);
        }
    }

    public static class WithJdkFields {
        public File file;
        public URL url;
        public Optional<String> optional;
        public AtomicInteger counter;
        public Config config;
    }

    public static class WithLists {
        @SerdeMin(1)
        public int port = 1;
        public List<String> fixed = Arrays.asList("a", "b");
        public List<String> immutable = List.of("x");
    }

    // ---- inconsistent declarations (R13) ----

    public static class BadRange {
        public int before = 1;
        @SerdeMin(10) @SerdeMax(1)
        public int value = 5;
    }

    public static class BadPattern {
        public int before = 1;
        @SerdePattern("(?i)a")
        public String value = "a";
    }

    public static class BadType {
        public int before = 1;
        @SerdeMin(1)
        public String value = "a";
    }

    public static class BadDecimal {
        public int before = 1;
        @SerdeDecimalMin(Double.NaN)
        public double value = 1;
    }

    public static class BadLength {
        public int before = 1;
        @SerdeLength(min = 3, max = 1)
        public String value = "ab";
    }

    public static class BadAllowed {
        public int before = 1;
        @SerdeAllowedValues({"a", "a"})
        public String value = "a";
    }

    public static class BadInterval {
        public int before = 1;
        @SerdeMin(300)
        public byte value = 1;
    }

    /** An inconsistent field in sections reached through a list, a map value and an array. */
    public static class ServerConfigWithBadNested {
        @SerdeMin(1)
        public int port = 1;
        public List<BadInList> inList = List.of();
        public Map<String, BadInMap> inMap = Map.of();
        public BadInArray[] inArray = {};
    }

    public static class BadInList {
        @SerdeMax(-1) @SerdeMin(1)
        public int value;
    }

    public static class BadInMap {
        @SerdeSize(min = 2, max = 1)
        public List<String> value;
    }

    public static class BadInArray {
        @SerdeLength(min = -1)
        public String value;
    }

    public interface Shape {
    }

    public static class BadShape implements Shape {
        @SerdeMin(10) @SerdeMax(1)
        public int value = 5;
    }

    public static class HolderOfBad {
        public int before = 1;
        public Shape shape;
    }

    // ---- a section converted by an adapter of the developer (R21) ----

    public static class Box<T> {
        private T value;

        public Box() {
        }

        public Box(T value) {
            this.value = value;
        }

        public T getValue() {
            return value;
        }
    }

    public static class WithBox {
        public Box<Backup> box = new Box<>(new Backup(1));
        @SerdeMin(1)
        public int port = 1;
    }

    /** Converts a {@code Box<T>} as its value, through the context. */
    public static final class BoxAdapter implements TypeAdapter<Box<?>, Object> {
        @Override
        public boolean canHandle(Type type) {
            return type == Box.class
                || (type instanceof ParameterizedType p && p.getRawType() == Box.class);
        }

        @Override
        public Object serialize(Box<?> value, Type type,
                                SerializerContext ctx) {
            return ctx.serializeValue(value.getValue());
        }

        @Override
        public Box<?> deserialize(Object value, Type type,
                                           DeserializerContext ctx) {
            Type content = type instanceof ParameterizedType p
                ? p.getActualTypeArguments()[0] : Object.class;
            return new Box<>(ctx.deserializeValue(value, new TypeConstraint(content)));
        }
    }

    // ---- review of Phase 4 ----

    public static final class Counter {
        public int count;
    }

    public static final class Node3 {
        public Node3 next;
    }

    /** Fields outside the description: a transient back-reference, a chain, a counter. */
    public static class WithTransient {
        @SerdeMin(1)
        public int port = 1;
        public Limits limits = new Limits();
        public transient Object back = this;
        public transient Node3 chain;
        public transient Counter counter = new Counter();
        public final int constant = 5;
    }

    public static class Chain {
        @SerdeMax(5)
        public int value = 1;
        @SerdeSkipDeserializingIf(SkipDeIf.IS_MISSING)
        public Chain next;
    }

    public static class ConcreteBase {
        public int x = 1;
    }

    public static class ConstrainedSubtype extends ConcreteBase {
        @SerdeMin(1)
        public int port = 0;
    }

    public static class SubtypeAlone {
        public ConcreteBase base = new ConstrainedSubtype();
    }

    public static class SubtypeWithSibling {
        public ConcreteBase base = new ConstrainedSubtype();
        @SerdeMin(1)
        public int other = 1;
    }

    public static class OptionalAlone {
        public Optional<Backup> backup = Optional.of(new Backup(0));
    }

    public static class OptionalWithSibling {
        public Optional<Backup> backup = Optional.of(new Backup(0));
        @SerdeMin(1)
        public int other = 1;
    }

    /** Writes an {@code Optional<T>} as its value, through the context. */
    public static final class OptionalAdapter implements TypeAdapter<Optional<?>, Object> {
        @Override
        public boolean canHandle(Type type) {
            return type == Optional.class
                || (type instanceof ParameterizedType p && p.getRawType() == Optional.class);
        }

        @Override
        public Object serialize(Optional<?> value, Type type, SerializerContext ctx) {
            return ctx.serializeValue(value.orElse(null));
        }

        @Override
        public Optional<?> deserialize(Object value, Type type, DeserializerContext ctx) {
            Type content = type instanceof ParameterizedType p
                ? p.getActualTypeArguments()[0] : Object.class;
            return Optional.ofNullable(ctx.deserializeValue(value, new TypeConstraint(content)));
        }
    }

    // ---- the declared view of a runtime subtype (review of Phase 4, B1 and B2) ----

    public static class ViewBase {
        @SerdeMin(1)
        public int x = 1;
    }

    public static class ViewSub extends ViewBase {
        @SerdeMin(1)
        public int y = 0;
    }

    public static class ViewA1 {
        public ViewBase a = new ViewSub();
    }

    public static class ViewA2 {
        public ViewBase a = new ViewSub();
        public ViewSub b = null;
    }

    public static class ViewA2List {
        public ViewBase a = new ViewSub();
        public List<ViewSub> subs = List.of();
    }

    public static class ViewA4 {
        public ViewBase a;

        public ViewA4() {
            ViewSub sub = new ViewSub();
            sub.x = 0;
            sub.y = 5;
            a = sub;
        }
    }

    /** One subtype instance at a key declared with the subtype, then at one declared with the base. */
    public static class SharedSubFirst {
        public ViewSub b;
        public ViewBase a;

        public SharedSubFirst() {
            b = new ViewSub();
            a = b;
        }
    }

    /** The same, with the base key first. */
    public static class SharedBaseFirst {
        public ViewBase a;
        public ViewSub b;

        public SharedBaseFirst() {
            b = new ViewSub();
            a = b;
        }
    }

    /** A violation only a subtype declares (never reported), then a failed assertion. */
    public static class UnreportableThenAssert {
        public ViewBase a = new ViewSub();
        @SerdeAssert(AssertThat.NOT_NULL)
        public String name = null;
    }

    // ---- validator (Phase 5) ----

    public static class Node {
        @SerdeMin(1)
        public int value = 0;
        public Node next;
    }

    public static class NullSkippedWithDefault {
        @SerdeSkipSerializingIf(SkipSerIf.IS_NULL)
        @SerdeDefault(provider = "defaultName", phase = SerdePhase.SERIALIZING,
            whenValue = WhenValue.IS_NULL)
        @SerdeLength(max = 1)
        public String name = null;

        public String defaultName() {
            return "too long";
        }
    }

    // ---- evaluation (Phase 5, quickstart § 2b) ----

    public static class Server {
        @SerdeAssert(AssertThat.NOT_NULL)
        public String owner = "me";

        @SerdeAssert(AssertThat.NOT_EMPTY)
        public String motd = "hello";

        @SerdeAssert(value = AssertThat.CUSTOM, customCheck = "isEven")
        public int slots = 2;

        @SerdeMax(65535)
        public int port = 1;

        @SerdeConfig(asserts = @SerdeAssert(AssertThat.NOT_EMPTY))
        public String description = "d";

        @SerdeAssert(value = {AssertThat.NOT_NULL, AssertThat.CUSTOM}, customCheck = "isLong")
        public String code = "abc";

        @SerdeAssert(value = {AssertThat.NOT_EMPTY, AssertThat.CUSTOM}, customCheck = "throwing")
        public String note = "n";

        @SerdeAssert(value = AssertThat.NOT_NULL, phase = SerdePhase.SERIALIZING)
        public String writeOnly = "w";

        public EvalLimits limits = new EvalLimits();

        public List<EvalBackup> backups =
            new ArrayList<>(List.of(new EvalBackup("a"), new EvalBackup("b")));

        public transient int evenCalls;

        public boolean isEven(int value) {
            evenCalls++;
            return value % 2 == 0;
        }

        public boolean isLong(String value) {
            return value == null || value.length() > 2;
        }

        public boolean throwing(String value) {
            if (value.isEmpty()) {
                throw new IllegalStateException("cannot check an empty note");
            }
            return true;
        }
    }

    /** A nested section with assertions only. */
    public static class EvalLimits {
        @SerdeAssert(value = AssertThat.CUSTOM, customCheck = "belowHundred")
        public int players = 10;

        public boolean belowHundred(int players) {
            return players < 100;
        }
    }

    public static class EvalBackup {
        @SerdeAssert(AssertThat.NOT_EMPTY)
        public String name = "b";

        public EvalBackup() {
        }

        public EvalBackup(String name) {
            this.name = name;
        }
    }

    /** A model with assertions only. */
    public static class AssertOnly {
        @SerdeAssert(AssertThat.NOT_NULL)
        public String value = "v";
    }

    public static final class ThrowingChecks {
        public static boolean staticCheck(String value) {
            throw new IllegalArgumentException("static check " + value);
        }
    }

    public static class Throwing {
        @SerdeAssert(value = AssertThat.CUSTOM, customClass = ThrowingChecks.class,
            customCheck = "staticCheck")
        public String first = "a";

        @SerdeAssert(value = AssertThat.CUSTOM, customCheck = "instanceCheck")
        public String second = "b";

        @SerdeAssert(value = AssertThat.CUSTOM, customCheck = "predicate")
        public String third = "c";

        public int after = 1;

        @SerdeAssert(AssertThat.NOT_EMPTY)
        public String last = "";

        public transient java.util.function.Predicate<String> predicate = value -> {
            throw new UnsupportedOperationException("predicate " + value);
        };

        public boolean instanceCheck(String value) {
            throw new IllegalStateException("instance check " + value);
        }
    }

    public static class MissingCheck {
        @SerdeAssert(value = AssertThat.CUSTOM, customCheck = "nope")
        public int value = 1;
    }

    public static class Child {
        @SerdeAssert(AssertThat.NOT_EMPTY)
        public String name = "";
    }

    public static class Parent {
        @SerdeAssert(value = AssertThat.CUSTOM, customCheck = "never")
        public Child child = new Child();

        public boolean never(Child child) {
            return false;
        }
    }

    public static class SharedWrite {
        public EvalBackup a;
        public EvalBackup b;
    }

    public static class Inner {
        @SerdeAssert(value = {AssertThat.NOT_EMPTY, AssertThat.CUSTOM}, customCheck = "refuse")
        public String text = "";

        public boolean refuse(String text) {
            return false;
        }
    }

    public static class InnerBase {
        public Inner base;
    }

    public static class InnerShared extends InnerBase {
        public Inner one;
        public Inner two;
        public List<Inner> list;
        public Map<String, Inner> map;
    }

    public static class Stateful {
        public transient int calls;

        @SerdeAssert(value = AssertThat.CUSTOM, customCheck = "firstOnly")
        public int value = 1;

        public boolean firstOnly(int value) {
            return calls++ == 0;
        }
    }

    public static class StatefulHolder {
        public Stateful a;
        public Stateful b;
    }

    public record EvalRecord(@SerdeAssert(AssertThat.NOT_EMPTY) String name, EvalBackup nested) {
    }

    public static class NullIntDefault {
        @SerdeDefault(provider = "nothing", whenValue = WhenValue.IS_MISSING)
        @SerdeAssert(value = {AssertThat.NOT_NULL, AssertThat.CUSTOM}, customCheck = "isEven")
        public int slots = 2;

        public int evenCalls;

        public Integer nothing() {
            return null;
        }

        public boolean isEven(int value) {
            evenCalls++;
            return value % 2 == 0;
        }
    }

    public static class WriteDefaultThrows {
        @SerdeDefault(provider = "boom", phase = SerdePhase.SERIALIZING,
            whenValue = WhenValue.IS_NULL)
        public String value;

        public String boom() {
            throw new IllegalStateException("provider failed");
        }
    }

    public static final class StaticDefaults {
        public static String boom() {
            throw new IllegalStateException("static provider failed");
        }
    }

    public static class WriteStaticDefaultThrows {
        @SerdeDefault(cls = StaticDefaults.class, provider = "boom",
            phase = SerdePhase.SERIALIZING, whenValue = WhenValue.IS_NULL)
        public String value;
    }

    /** Evaluates another read from inside its check. */
    public static class NestedEvaluation {
        public static java.util.function.Function<Object, Object> evaluator;
        public static Object nestedResult;

        @SerdeAssert(value = AssertThat.CUSTOM, customCheck = "evaluate")
        public int value = 1;

        public boolean evaluate(int value) {
            nestedResult = evaluator.apply(value);
            return false;
        }
    }

    public static class Outer {
        @SerdeMax(1)
        public int a = 1;
        public Backup inner = new Backup(1);
    }

    // ---- review of Phase 5 ----

    /** A model with assertions only, which takes the fast path of the constraints. */
    public static class Named {
        @SerdeAssert(AssertThat.NOT_EMPTY)
        public String name = "n";
    }

    /** Runs a conversion from inside its check. */
    public static class ConvertingCheck {
        public static java.util.function.Supplier<Object> conversion;
        public static Object outcome;

        @SerdeAssert(value = AssertThat.CUSTOM, customCheck = "convert")
        public int value = 1;

        public boolean convert(int value) {
            try {
                outcome = conversion.get();
            } catch (RuntimeException e) {
                outcome = e;
            }
            return true;
        }
    }

    /** A check that throws an Error. */
    public static class ErrorCheck {
        @SerdeAssert(value = AssertThat.CUSTOM, customCheck = "fails")
        public String value = "v";

        public transient java.util.function.Predicate<String> fails = value -> {
            throw new AssertionError("an error of the check");
        };
    }

    // ---- instances converted by a nested entry point of an evaluation (B-1) ----

    public static class SkippedPort {
        public String other = "o";
        @SerdeSkipDeserializingIf(SkipDeIf.IS_MISSING)
        @SerdeMin(1)
        public int port = 0;
    }

    public static class HolderOfSkippedPort {
        public SkippedPort x;
    }

    public static class HandBuiltChild {
        @SerdeAssert(AssertThat.NOT_EMPTY)
        public String name = "";
    }

    public static class ParentOfHandBuilt {
        public String other = "o";
        public HandBuiltChild child;
    }

    public static class HolderOfParent {
        public ParentOfHandBuilt x;
    }

    public static class CountedInner {
        public static int calls;

        @SerdeAssert(value = {AssertThat.NOT_EMPTY, AssertThat.CUSTOM}, customCheck = "refuse")
        public String text = "";

        public boolean refuse(String text) {
            calls++;
            return false;
        }
    }

    public static class Wrapper {
        public CountedInner inner;

        public Wrapper() {
        }

        public Wrapper(CountedInner inner) {
            this.inner = inner;
        }
    }

    public static class HolderOfWrapper {
        public Wrapper w;
    }

    // ---- follow-ups of the reviews of phases 4 and 5 ----

    /** Holds a subtype instance, written by {@link SubBoxAdapter} through the context. */
    public static class SubBox {
        public ViewSub sub;
    }

    /** A Base key and a box that an adapter writes, both holding the same subtype instance. */
    public static class BaseAndBox {
        public ViewBase a;
        public SubBox h = new SubBox();

        public BaseAndBox(boolean withBase) {
            h.sub = new ViewSub();
            a = withBase ? h.sub : null;
        }
    }

    /** Writes a {@link SubBox} as its subtype instance, through the context. */
    public static final class SubBoxAdapter implements TypeAdapter<SubBox, Object> {
        @Override
        public boolean canHandle(Type type) {
            return type == SubBox.class;
        }

        @Override
        public Object serialize(SubBox value, Type type, SerializerContext ctx) {
            return ctx.serializeValue(value.sub);
        }

        @Override
        public SubBox deserialize(Object value, Type type, DeserializerContext ctx) {
            return new SubBox();
        }
    }

    public static class HolderOfSkipIfEmpty {
        public SkipIfEmptyMinTwo s;
    }

    /** Builds a section of the given type, then fills it from the configuration. */
    public static Object fill(UnmodifiableConfig config, Object section,
                              DeserializerContext ctx) {
        ctx.deserializeFields(config, section);
        return section;
    }
}
