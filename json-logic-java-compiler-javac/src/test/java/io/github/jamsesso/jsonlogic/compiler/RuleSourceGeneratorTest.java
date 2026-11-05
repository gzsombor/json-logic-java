package io.github.jamsesso.jsonlogic.compiler;

import io.github.jamsesso.jsonlogic.JsonLogic;
import io.github.jamsesso.jsonlogic.JsonLogicException;
import io.github.jamsesso.jsonlogic.ast.JsonLogicParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Smoke-tests for specific rules to make it easy to inspect generated source and
 * assert individual behaviours without running the full fixture suite.
 */
public class RuleSourceGeneratorTest {

  private JsonLogic compiled;

  @BeforeEach
  public void setUp() {
    compiled = new JsonLogic();
  }

  // ---- primitives ----

  @Test
  public void nullLiteral() throws JsonLogicException {
    assertNull(compiled.apply("null", null));
  }

  @Test
  public void trueLiteral() throws JsonLogicException {
    assertEquals(Boolean.TRUE, compiled.apply("true", null));
  }

  @Test
  public void numberLiteral() throws JsonLogicException {
    assertEquals(42.0, compiled.apply("42", null));
  }

  @Test
  public void stringLiteral() throws JsonLogicException {
    assertEquals("hello", compiled.apply("\"hello\"", null));
  }

  // ---- var ----

  @Test
  public void varSimpleKey() throws JsonLogicException {
    Map<String, Object> data = new HashMap<>();
    data.put("x", 7);
    assertEquals(7.0, compiled.apply("{\"var\":\"x\"}", data));
  }

  @Test
  public void varMissingKeyReturnsDefault() throws JsonLogicException {
    assertEquals("fallback",
        compiled.apply("{\"var\":[\"missing\",\"fallback\"]}", new HashMap<>()));
  }

  @Test
  public void varEmptyKeyReturnsData() throws JsonLogicException {
    Map<String, Object> data = new HashMap<>();
    data.put("a", 1);
    assertSame(data, compiled.apply("{\"var\":\"\"}", data));
  }

  // ---- equality ----

  @Test
  public void looseEqSameType() throws JsonLogicException {
    assertEquals(Boolean.TRUE, compiled.apply("{\"==\":[1,1]}", null));
  }

  @Test
  public void looseEqDifferentType() throws JsonLogicException {
    assertEquals(Boolean.TRUE, compiled.apply("{\"==\":[1,\"1\"]}", null));
  }

  @Test
  public void looseNeq() throws JsonLogicException {
    assertEquals(Boolean.TRUE, compiled.apply("{\"!=\":[1,2]}", null));
  }

  @Test
  public void strictEq() throws JsonLogicException {
    assertEquals(Boolean.TRUE,  compiled.apply("{\"===\":[1,1]}", null));
    assertEquals(Boolean.FALSE, compiled.apply("{\"===\":[1,\"1\"]}", null));
  }

  // ---- boolean logic ----

  @Test
  public void andShortCircuitsOnFalse() throws JsonLogicException {
    Map<String, Object> data = new HashMap<>();
    data.put("flag", false);
    assertEquals(Boolean.FALSE,
        compiled.apply("{\"and\":[false,true]}", null));
  }

  @Test
  public void orShortCircuitsOnTrue() throws JsonLogicException {
    assertEquals(Boolean.TRUE,
        compiled.apply("{\"or\":[true,false]}", null));
  }

  @Test
  public void andReturnsLastWhenAllTruthy() throws JsonLogicException {
    assertEquals("last",
        compiled.apply("{\"and\":[true,true,\"last\"]}", null));
  }

  @Test
  public void orReturnsFalsyLast() throws JsonLogicException {
    assertEquals(Boolean.FALSE,
        compiled.apply("{\"or\":[false,false]}", null));
  }

  // ---- if ----

  @Test
  public void ifTrue() throws JsonLogicException {
    assertEquals("yes", compiled.apply("{\"if\":[true,\"yes\",\"no\"]}", null));
  }

  @Test
  public void ifFalse() throws JsonLogicException {
    assertEquals("no", compiled.apply("{\"if\":[false,\"yes\",\"no\"]}", null));
  }

  @Test
  public void ifElseIfChain() throws JsonLogicException {
    assertEquals("c",
        compiled.apply("{\"if\":[false,\"a\",false,\"b\",\"c\"]}", null));
  }

  @Test
  public void ifNoElseMissingBranch() throws JsonLogicException {
    assertNull(compiled.apply("{\"if\":[false,\"a\"]}", null));
  }

  // ---- numeric comparisons ----

  @Test
  public void greaterThan() throws JsonLogicException {
    assertEquals(Boolean.TRUE,  compiled.apply("{\">\":[10,5]}", null));
    assertEquals(Boolean.FALSE, compiled.apply("{\">\":[5,10]}", null));
  }

  @Test
  public void betweenExclusive() throws JsonLogicException {
    assertEquals(Boolean.TRUE,
        compiled.apply("{\"<\":[1,5,10]}", null));
    assertEquals(Boolean.FALSE,
        compiled.apply("{\"<\":[1,1,10]}", null));
  }

  // ---- arithmetic ----

  @Test
  public void addition() throws JsonLogicException {
    assertEquals(3.0, compiled.apply("{\"+\":[1,2]}", null));
  }

  @Test
  public void unaryMinus() throws JsonLogicException {
    assertEquals(-5.0, compiled.apply("{\"-\":[5]}", null));
  }

  @Test
  public void minMax() throws JsonLogicException {
    assertEquals(1.0, compiled.apply("{\"min\":[3,1,2]}", null));
    assertEquals(3.0, compiled.apply("{\"max\":[3,1,2]}", null));
  }

  // ---- not ----

  @Test
  public void notTrue() throws JsonLogicException {
    assertEquals(Boolean.FALSE, compiled.apply("{\"!\":[true]}", null));
  }

  @Test
  public void doubleNot() throws JsonLogicException {
    assertEquals(Boolean.TRUE, compiled.apply("{\"!!\":[1]}", null));
  }

  // ---- string rule with var (benchmark scenario) ----

  @Test
  public void twoStringComparisons() throws JsonLogicException {
    Map<String, Object> data = new HashMap<>();
    data.put("role", "admin");
    data.put("region", "us");
    String rule = "{\"if\":[{\"and\":[{\"==\":[{\"var\":\"role\"},\"admin\"]},"
        + "{\"==\":[{\"var\":\"region\"},\"us\"]}]},"
        + "\"full-access\",\"limited\"]}";
    assertEquals("full-access", compiled.apply(rule, data));

    data.put("role", "user");
    assertEquals("limited", compiled.apply(rule, data));
  }

  // ---- fallback for unknown operators ----

  @Test
  public void customOperatorFallsBackToInterpreter() throws JsonLogicException {
    JsonLogic withCustom = new JsonLogic(JsonLogicCompiler.builder()
        .addOperation("double", args -> ((Number) args[0]).doubleValue() * 2)
        .build());

    assertEquals(10.0, withCustom.apply("{\"double\":[5]}", null));
  }

  @Test
  public void overriddenBuiltInIsDelegatedToTheInterpreter() throws Exception {
    final String ruleJson = "{\"if\":[{\"==\":[{\"var\":\"a\"},1]},{\"+\":[{\"var\":\"a\"},2]},0]}";
    final String source = new RuleSourceGenerator("+"::equals).generate(JsonLogicParser.parse(ruleJson), "TestRule");

    assertTrue(source.contains("looseEq("), "'==' is not overridden and must stay compiled");
    assertTrue(source.contains("fallback.evaluate(fallbackNodes[0]"), "'+' must be evaluated by the interpreter");
    assertFalse(source.contains("isNumeric("), "no native arithmetic may be emitted for the overridden '+'");
  }

  @Test
  public void reduceWithInterpretedBodyIsEvaluatedByTheInterpreter() throws Exception {
    final String ruleJson = "{\"reduce\":[{\"var\":\"items\"},{\"+\":[{\"var\":\"current\"},{\"var\":\"accumulator\"}]},0]}";
    final String source = new RuleSourceGenerator("+"::equals).generate(JsonLogicParser.parse(ruleJson), "TestRule");

    assertFalse(source.contains("for (Object reduceItem_"), "the body cannot be inlined");
    assertEquals(1, countOccurrences(source, "fallback.evaluate("), "the whole reduce must be one fallback");
  }

  @Test
  public void enabledExtensionIsCompiledNatively() throws Exception {
    final String ruleJson = "{\"and\":[{\"starts_with\":[{\"var\":\"a\"},\"x\"]},{\"ends_with\":[{\"var\":\"a\"},\"y\"]}]}";
    final String source = new RuleSourceGenerator(op -> false).generate(JsonLogicParser.parse(ruleJson), "TestRule");

    assertTrue(source.contains("startsWith("));
    assertTrue(source.contains("endsWith("));
    assertFalse(source.contains("fallback.evaluate"));
  }

  @Test
  public void extensionOperatorThatIsNotEnabledIsDelegatedToTheInterpreter() throws Exception {
    final String ruleJson = "{\"starts_with\":[{\"var\":\"a\"},\"x\"]}";
    final String source = new RuleSourceGenerator(op -> true).generate(JsonLogicParser.parse(ruleJson), "TestRule");

    assertFalse(source.contains("startsWith("));
    assertTrue(source.contains("fallback.evaluate"));
  }

  @Test
  public void reduceIsCompiledNatively() throws Exception {
    final String ruleJson = "{\"reduce\":[{\"var\":\"items\"},{\"+\":[{\"var\":\"current\"},{\"var\":\"accumulator\"}]},0]}";
    final var generator = new RuleSourceGenerator();
    final String source = generator.generate(JsonLogicParser.parse(ruleJson), "TestRule");

    assertTrue(source.contains("for (Object reduceItem_"));
    assertTrue(source.contains("Object reduceAccumulator_"));
    assertFalse(source.contains("reduceContext("));
    assertFalse(source.contains("fallback.evaluate"));
  }

  // ---- var deduplication ----

  @Test
  public void repeatedVarIsResolvedOnlyOnce() throws Exception {
    Map<String, Object> data = new HashMap<>();
    data.put("score", 75);
    String rule = "{\"and\":[{\">=\":[{\"var\":\"score\"},50]},{\"<\":[{\"var\":\"score\"},100]}]}";
    assertEquals(Boolean.TRUE, compiled.apply(rule, data));

    data.put("score", 25);
    assertEquals(Boolean.FALSE, compiled.apply(rule, data));

    data.put("score", 100);
    assertEquals(Boolean.FALSE, compiled.apply(rule, data));
  }

  @Test
  public void unconditionallyReadVarIsResolvedOnceInThePreamble() throws Exception {
    final String ruleJson = "{\"and\":[{\">\":[{\"var\":\"x\"},0]},{\"<\":[{\"var\":\"x\"},10]}]}";
    final String source = new RuleSourceGenerator().generate(
        io.github.jamsesso.jsonlogic.ast.JsonLogicParser.parse(ruleJson), "TestRule");

    assertEquals(1, countOccurrences(source, "resolveVarChecked(data, \"x\", null)"),
        "Expected exactly 1 resolveVarChecked call for 'x'");
    assertTrue(source.contains("final Object var_x_"), "Expected a final Object local for var 'x'");
    assertTrue(!source.contains("UNRESOLVED"), "A variable that is always evaluated needs no lazy guard");
  }

  @Test
  public void conditionallyReadVarIsResolvedLazily() throws Exception {
    // 'a' is read before any branch, 'x' only in operands that are skipped when 'a' is falsy.
    final String ruleJson = "{\"and\":[{\">\":[{\"var\":\"a\"},0]},"
        + "{\"<\":[{\"var\":\"x\"},10]},{\">\":[{\"var\":\"x\"},5]}]}";
    final String source = new RuleSourceGenerator().generate(
        io.github.jamsesso.jsonlogic.ast.JsonLogicParser.parse(ruleJson), "TestRule");

    assertTrue(source.contains("final Object var_a_"), "Expected 'a' to be resolved in the preamble");
    assertEquals(1, countOccurrences(source, "Object var_x_"), "Expected exactly 1 local for var 'x'");
    assertEquals(1, countOccurrences(source, "= UNRESOLVED;"), "Expected the local for 'x' to start unresolved");
    assertEquals(2, countOccurrences(source, "!= UNRESOLVED ?"), "Expected each read of 'x' to be guarded");
  }

  private static int countOccurrences(String haystack, String needle) {
    int count = 0;
    int idx = 0;
    while ((idx = haystack.indexOf(needle, idx)) != -1) {
      count++;
      idx += needle.length();
    }
    return count;
  }

  // ---- toString ----

  @Test
  public void compiledRuleToStringContainsRuleJson() throws Exception {
    final String ruleJson = "{\"==\":[{\"var\":\"x\"},1]}";
    final var compiler = JsonLogicCompiler.builder().provider(new JavacJsonLogicCompilerProvider()).build();
    final var rule = compiler.compile(ruleJson);

    assertEquals("CompiledRule(" + ruleJson + ")", rule.getCompiledRule().toString());
  }
}
