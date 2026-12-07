package io.github.jamsesso.jsonlogic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.jamsesso.jsonlogic.compiler.Extension;
import io.github.jamsesso.jsonlogic.compiler.JsonLogicCompilationException;
import io.github.jamsesso.jsonlogic.compiler.JsonLogicCompiler;
import io.github.jamsesso.jsonlogic.compiler.JsonLogicRule;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicEvaluationException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Constants are bound when a rule is compiled, and read like data keys. */
public class ConstantTests {
  private static final String ENGINES = "io.github.jamsesso.jsonlogic.JsonLogicTestEngines#builders";

  private static Object evaluate(JsonLogicCompiler.Builder builder, String rule, Map<String, ?> constants, Object data)
      throws JsonLogicException {
    return builder.build().compile(rule, constants).evaluate(data);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void scalarConstants(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    final Map<String, Object> constants = new HashMap<>();
    constants.put("greeting", "hello");
    constants.put("limit", 10);
    constants.put("enabled", true);
    constants.put("nothing", null);
    final String rule = "{\"if\":[{\"and\":[{\"var\":\"enabled\"},{\">\":[{\"var\":\"score\"},{\"var\":\"limit\"}]}]},"
        + "{\"cat\":[{\"var\":\"greeting\"},\" \",{\"var\":\"name\"}]},{\"var\":\"nothing\"}]}";
    final JsonLogicRule compiled = builder.build().compile(rule, constants);

    assertEquals("hello Sam", compiled.evaluate(Map.of("score", 11, "name", "Sam")));
    assertEquals(null, compiled.evaluate(Map.of("score", 10, "name", "Sam")));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void numberConstantsAreDoubles(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    assertEquals(42.0, evaluate(builder, "{\"var\":\"answer\"}", Map.of("answer", 42), null));
    assertEquals(Boolean.TRUE, evaluate(builder, "{\"===\":[{\"var\":\"answer\"},42]}", Map.of("answer", 42L), null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void constantShadowsData(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    assertEquals("constant", evaluate(builder, "{\"var\":\"x\"}", Map.of("x", "constant"), Map.of("x", "data")));
    assertEquals("constant", evaluate(builder, "{\"var\":[\"x\",\"default\"]}", Map.of("x", "constant"), null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void listConstant(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    final JsonLogicRule rule = builder.build().compile(
        "{\"in\":[{\"var\":\"role\"},{\"var\":\"allowed\"}]}", Map.of("allowed", List.of("admin", "owner")));

    assertEquals(Boolean.TRUE, rule.evaluate(Map.of("role", "owner")));
    assertEquals(Boolean.FALSE, rule.evaluate(Map.of("role", "guest")));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void objectConstantIsPassedAsIs(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    final Object marker = new Object();
    final JsonLogicCompiler compiler = builder.addOperation("identity", args -> args[0]).build();

    assertSame(marker, compiler.compile("{\"var\":\"marker\"}", Map.of("marker", marker)).evaluate(null));
    assertSame(marker, compiler.compile("{\"identity\":[{\"var\":\"marker\"}]}", Map.of("marker", marker)).evaluate(null));
    assertEquals(List.of(1.0, 2.0, 3.0),
        compiler.compile("{\"merge\":[{\"var\":\"a\"},[3]]}", Map.of("a", List.of(1, 2))).evaluate(null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void dottedKeyReadsInsideAConstant(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    final Map<String, Object> constants = Map.of(
        "config", Map.of("limit", 5, "tags", List.of("a", "b")),
        "config.override", "exact");

    assertEquals(5.0, evaluate(builder, "{\"var\":\"config.limit\"}", constants, null));
    assertEquals("b", evaluate(builder, "{\"var\":\"config.tags.1\"}", constants, null));
    assertEquals("exact", evaluate(builder, "{\"var\":\"config.override\"}", constants, null));
    assertEquals("fallback", evaluate(builder, "{\"var\":[\"config.missing\",\"fallback\"]}", constants, null));
    assertEquals("from data", evaluate(builder, "{\"var\":[\"config.missing\",{\"var\":\"d\"}]}", constants,
        Map.of("d", "from data")));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void unresolvableDottedKeyFailsCompilation(String name, JsonLogicCompiler.Builder builder) {
    final JsonLogicCompiler compiler = builder.build();
    assertThrows(JsonLogicCompilationException.class,
        () -> compiler.compile("{\"var\":\"list.x\"}", Map.of("list", List.of(1))));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void constantsInsideCollectionBodies(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    final JsonLogicCompiler compiler = builder.build();
    final Map<String, Object> constants = Map.of("factor", 10, "threshold", 15);
    final Map<String, Object> data = Map.of("items", List.of(1, 2, 3));

    assertEquals(List.of(10.0, 20.0, 30.0), compiler.compile(
        "{\"map\":[{\"var\":\"items\"},{\"*\":[{\"var\":\"\"},{\"var\":\"factor\"}]}]}", constants).evaluate(data));
    assertEquals(List.of(2.0, 3.0), compiler.compile(
        "{\"filter\":[{\"var\":\"items\"},{\">\":[{\"*\":[{\"var\":\"\"},{\"var\":\"factor\"}]},{\"var\":\"threshold\"}]}]}",
        constants).evaluate(data));
    assertEquals(60.0, compiler.compile(
        "{\"reduce\":[{\"var\":\"items\"},{\"+\":[{\"var\":\"accumulator\"},{\"*\":[{\"var\":\"current\"},{\"var\":\"factor\"}]}]},0]}",
        constants).evaluate(data));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void reduceIterationIsNotShadowed(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    final String rule = "{\"reduce\":[{\"var\":\"items\"},{\"+\":[{\"var\":\"current\"},{\"var\":\"accumulator\"}]},"
        + "{\"var\":\"current\"}]}";
    // 'current' as the initial accumulator is outside the body, so it is the constant
    assertEquals(106.0, evaluate(builder, rule, Map.of("current", 100, "accumulator", 1000),
        Map.of("items", List.of(1, 2, 3))));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void dynamicKeyIsNotBound(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    assertEquals("data", evaluate(builder, "{\"var\":{\"cat\":[\"x\"]}}", Map.of("x", "constant"), Map.of("x", "data")));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void sameRuleWithDifferentConstants(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    final JsonLogicCompiler compiler = builder.build();
    final String rule = "{\"cat\":[{\"var\":\"prefix\"},{\"var\":\"name\"}]}";
    final JsonLogicRule hello = compiler.compile(rule, Map.of("prefix", "Hello "));
    final JsonLogicRule bye = compiler.compile(rule, Map.of("prefix", "Bye "));

    assertEquals("Hello Sam", hello.evaluate(Map.of("name", "Sam")));
    assertEquals("Bye Sam", bye.evaluate(Map.of("name", "Sam")));
    assertEquals("nullSam", compiler.compile(rule, Collections.emptyMap()).evaluate(Map.of("name", "Sam")));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void evaluationErrorsCarryTheRootPath(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    final JsonLogicRule rule = builder.build().compile("{\"filter\":[{\"var\":\"items\"},true]}", Map.of("items", "x"));
    final JsonLogicEvaluationException e = assertThrows(JsonLogicEvaluationException.class, () -> rule.evaluate(null));
    assertEquals("$.filter[0]", e.getJsonPath());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void extensionsWorkWithConstants(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    final JsonLogicCompiler compiler = builder
        .enableExtension(Extension.STARTS_WITH)
        .enableExtension(Extension.ENDS_WITH)
        .build();
    final String rule = "{\"if\":[{\"starts_with\":[{\"var\":\"env\"},\"prod\"]},"
        + "{\"ends_with\":[{\"var\":\"file\"},{\"var\":\"suffix\"}]},\"skipped\"]}";

    final JsonLogicRule prod = compiler.compile(rule, Map.of("env", "production", "suffix", ".json"));
    assertEquals(true, prod.evaluate(Map.of("file", "a.json")));
    assertEquals(false, prod.evaluate(Map.of("file", "a.xml")));
    assertEquals("skipped", compiler.compile(rule, Map.of("env", "test", "suffix", ".json"))
        .evaluate(Map.of("file", "a.json")));
  }
}
