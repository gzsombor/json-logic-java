package io.github.jamsesso.jsonlogic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.jamsesso.jsonlogic.compiler.JsonLogicCompilationException;
import io.github.jamsesso.jsonlogic.compiler.JsonLogicCompiler;
import io.github.jamsesso.jsonlogic.compiler.JsonLogicRule;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Rules compiled for a data class call its accessors directly. Nothing is read by reflection, so everything the
 * declared types do not resolve is {@code null}.
 */
public class SpecializationTests {
  private static final String ENGINES = "io.github.jamsesso.jsonlogic.SpecializationTests#compilers";

  static Stream<Object[]> compilers() {
    return Stream.of("javac", "jep484").map(engine -> new Object[] {engine, JsonLogicTestEngines.builder(engine)});
  }

  public record Person(
      String name, int age, boolean member, Address address, List<Address> previous, Long visits,
      Map<String, Object> attributes, List<String> tags) {
    /** Public, but not a component: a rule cannot call it. */
    public String label() {
      return "label of " + name;
    }
  }

  public static class Address {
    private final String city;
    private final int zip;
    private final Country country;

    public Address(String city, int zip, Country country) {
      this.city = city;
      this.zip = zip;
      this.country = country;
    }

    public String getCity() {
      return city;
    }

    public int getZip() {
      return zip;
    }

    public Country getCountry() {
      return country;
    }

    public boolean isDomestic() {
      return country != null && "HU".equals(country.getCode());
    }
  }

  public interface Country {
    String getCode();
  }

  /** Fluent methods and inherited JDK methods are not accessors of a class. */
  public static class Counter extends Random {
    private int calls;

    public int next() {
      return ++calls;
    }

    public int calls() {
      return calls;
    }

    public int getCalls() {
      return calls;
    }

    public String getFluent() {
      return "bean";
    }

    public long getSeedLike() {
      return 7;
    }
  }

  /** Not public: generated code cannot name it. */
  static final class Hidden {
    public String getSecret() {
      return "s3";
    }
  }

  private static final Country HUNGARY = () -> "HU";
  private static final Address BUDAPEST = new Address("Budapest", 1011, HUNGARY);
  private static final Person SAM = new Person("Sam", 30, true, BUDAPEST,
      List.of(new Address("Vienna", 1010, null)), 7L, Map.of("color", "red"), List.of("a", "b"));

  private static Person person(String name, int age, Address address) {
    return new Person(name, age, true, address, null, null, null, null);
  }

  private static Object evaluate(JsonLogicCompiler.Builder builder, String rule, Person data) throws JsonLogicException {
    final JsonLogicRule<Person> compiled = builder.build().compile(rule, Map.of(), Person.class);
    return compiled.evaluate(data);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void readsRecordAndGetterAccessors(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    assertEquals("Sam", evaluate(builder, "{\"var\":\"name\"}", SAM));
    assertEquals("Budapest", evaluate(builder, "{\"var\":\"address.city\"}", SAM));
    assertEquals(true, evaluate(builder, "{\"var\":\"member\"}", SAM));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void readsNestedPathsThroughAllAccessorKinds(String name, JsonLogicCompiler.Builder builder)
      throws JsonLogicException {
    assertEquals("HU", evaluate(builder, "{\"var\":\"address.country.code\"}", SAM));
    assertEquals(true, evaluate(builder, "{\"var\":\"address.domestic\"}", SAM));
    assertEquals(1011.0, evaluate(builder, "{\"var\":\"address.zip\"}", SAM));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void numbersAreDoubles(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    assertEquals(30.0, evaluate(builder, "{\"var\":\"age\"}", SAM));
    assertEquals(7.0, evaluate(builder, "{\"var\":\"visits\"}", SAM));
    assertEquals(true, evaluate(builder, "{\"===\":[{\"var\":\"age\"},30]}", SAM));
    assertEquals(true, evaluate(builder, "{\">\":[{\"var\":\"address.zip\"},{\"var\":\"age\"}]}", SAM));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void usesTheVariableInSeveralPlaces(String name, JsonLogicCompiler.Builder builder)
      throws JsonLogicException {
    final String rule = "{\"if\":[{\"and\":[{\"var\":\"member\"},{\">=\":[{\"var\":\"age\"},18]}]},"
        + "{\"cat\":[{\"var\":\"name\"},\" (\",{\"var\":\"age\"},\") from \",{\"var\":\"address.city\"}]},\"no\"]}";
    assertEquals("Sam (30) from Budapest", evaluate(builder, rule, SAM));
    assertEquals("no", evaluate(builder, rule, person("Kid", 9, BUDAPEST)));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void nullsAlongThePathAreNull(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    final Person nobody = person(null, 1, null);
    assertNull(evaluate(builder, "{\"var\":\"name\"}", nobody));
    assertNull(evaluate(builder, "{\"var\":\"address.city\"}", nobody));
    assertNull(evaluate(builder, "{\"var\":\"address.country.code\"}", nobody));
    assertNull(evaluate(builder, "{\"var\":\"visits\"}", nobody));
    assertNull(evaluate(builder, "{\"var\":\"address.country.code\"}", person("x", 1, new Address("c", 1, null))));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void mapsAndListsReturnedByAccessorsAreReadAsUsual(String name, JsonLogicCompiler.Builder builder)
      throws JsonLogicException {
    assertEquals("red", evaluate(builder, "{\"var\":\"attributes.color\"}", SAM));
    assertEquals("b", evaluate(builder, "{\"var\":\"tags.1\"}", SAM));
    assertEquals("none", evaluate(builder, "{\"var\":[\"attributes.size\",\"none\"]}", SAM));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void objectsInsideCollectionsAreNotRead(String name, JsonLogicCompiler.Builder builder)
      throws JsonLogicException {
    assertNull(evaluate(builder, "{\"var\":\"previous.0.city\"}", SAM));
    assertEquals(java.util.Arrays.asList((Object) null),
        evaluate(builder, "{\"map\":[{\"var\":\"previous\"},{\"var\":\"city\"}]}", SAM));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void unknownPropertiesAreMissing(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    assertNull(evaluate(builder, "{\"var\":\"nothing\"}", SAM));
    assertNull(evaluate(builder, "{\"var\":\"address.nothing\"}", SAM));
    assertEquals("dflt", evaluate(builder, "{\"var\":[\"attributes.nothing\",\"dflt\"]}", SAM));
    assertEquals("Sam", evaluate(builder, "{\"var\":[\"name\",\"dflt\"]}", SAM));
    // like for a map that has the key: a null value is not replaced by the default
    assertNull(evaluate(builder, "{\"var\":[\"name\",\"dflt\"]}", person(null, 1, null)));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void methodsOfObjectCannotBeCalled(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    for (String key : List.of("class", "getClass", "hashCode", "toString", "wait", "notify", "notifyAll",
        "class.name", "address.class", "address.hashCode", "address.class.classLoader", "name.class",
        "name.length", "name.bytes")) {
      assertNull(evaluate(builder, "{\"var\":\"" + key + "\"}", SAM), key);
    }
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void onlyRecordComponentsAndBeanGettersAreAccessors(String name, JsonLogicCompiler.Builder builder)
      throws JsonLogicException {
    final Counter counter = new Counter();
    final JsonLogicCompiler compiler = builder.build();
    // getters of a class are read; its fluent methods and the methods it inherits from the JDK are not called
    assertEquals(0.0, compiler.compile("{\"var\":\"calls\"}", Map.of(), Counter.class).evaluate(counter));
    assertEquals("bean", compiler.compile("{\"var\":\"fluent\"}", Map.of(), Counter.class).evaluate(counter));
    for (String key : List.of("next", "nextInt", "nextLong", "nextDouble", "doubles", "ints", "seed", "setSeed")) {
      assertNull(compiler.compile("{\"var\":\"" + key + "\"}", Map.of(), Counter.class).evaluate(counter), key);
    }
    assertEquals(0, counter.calls());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void aRecordMethodThatIsNotAComponentIsNotAnAccessor(String name, JsonLogicCompiler.Builder builder)
      throws JsonLogicException {
    assertNull(evaluate(builder, "{\"var\":\"label\"}", SAM));
    assertNull(evaluate(builder, "{\"var\":\"getName\"}", SAM));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void aComputedKeyCannotReachAnAccessor(String name, JsonLogicCompiler.Builder builder)
      throws JsonLogicException {
    // The key is computed from the data, so no accessor is resolved for it: the rule cannot call a method by name.
    // The interpreter evaluates the key without being able to read the data, and a null key reads the data itself.
    final Person named = person("name", 1, null);
    assertNotEquals("name", evaluate(builder, "{\"var\":{\"var\":\"name\"}}", named));
    assertNotEquals(named.hashCode(), evaluate(builder, "{\"var\":{\"var\":\"name\"}}", person("hashCode", 1, null)));
    assertFalse(evaluate(builder, "{\"var\":{\"var\":\"name\"}}", person("getClass", 1, null)) instanceof Class);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void dataOfAnyOtherTypeIsNeverReflected(String name, JsonLogicCompiler.Builder builder)
      throws JsonLogicException {
    final JsonLogicRule<Object> unknown = builder.build().compile("{\"var\":\"name\"}");
    assertNull(unknown.evaluate(SAM));
    assertNull(unknown.evaluate(new Hidden()));
    final JsonLogicRule<Object> typedAsObject = builder.build().compile("{\"var\":\"secret\"}", Map.of(), Object.class);
    assertNull(typedAsObject.evaluate(new Hidden()));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void mapDataIsStillAccepted(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    final JsonLogicRule<Person> compiled = builder.build().compile(
        "{\"cat\":[{\"var\":\"name\"},\"/\",{\"var\":\"address.city\"}]}", Map.of(), Person.class);
    final Object mapData = Map.of("name", "Map", "address", Map.of("city", "Graz"));
    assertEquals("Map/Graz", compiled.getCompiledRule().apply(mapData));
    assertEquals("Sam/Budapest", compiled.evaluate(SAM));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void constantsShadowAccessors(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    final JsonLogicRule<Person> compiled =
        builder.build().compile("{\"var\":\"name\"}", Map.of("name", "constant"), Person.class);
    assertEquals("constant", compiled.evaluate(SAM));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void classesTheGeneratedCodeCannotNameHaveNoAccessors(String name, JsonLogicCompiler.Builder builder)
      throws JsonLogicException {
    final JsonLogicRule<Hidden> compiled =
        builder.build().compile("{\"var\":\"secret\"}", Map.of(), Hidden.class);
    assertNull(compiled.evaluate(new Hidden()));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void operationsOfTheInterpreterAreRejected(String name, JsonLogicCompiler.Builder builder) {
    final JsonLogicCompiler compiler = builder.addOperation("shout", args -> String.valueOf(args[0]).toUpperCase())
        .build();
    assertThrows(JsonLogicCompilationException.class,
        () -> compiler.compile("{\"shout\":[{\"var\":\"name\"}]}", Map.of(), Person.class));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("io.github.jamsesso.jsonlogic.JsonLogicTestEngines#builders")
  public void aRuleForADataClassNeedsACompiler(String name, JsonLogicCompiler.Builder builder) {
    if (!"interpreter".equals(name)) {
      return;
    }
    assertThrows(JsonLogicCompilationException.class,
        () -> builder.build().compile("{\"var\":\"name\"}", Map.of(), Person.class));
  }
}
