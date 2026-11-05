package io.github.jamsesso.jsonlogic;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.jamsesso.jsonlogic.ast.JsonLogicArray;
import io.github.jamsesso.jsonlogic.compiler.JsonLogicCompiler;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicEvaluationException;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicEvaluator;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicExpression;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** A custom operation registered under a built-in name must replace the built-in in every engine. */
public class BuiltInOverrideTests {
  private static final String ENGINES = "io.github.jamsesso.jsonlogic.JsonLogicTestEngines#builders";

  /** Replaces {@code operator} with one that returns its name and its evaluated arguments. */
  private static JsonLogic overriding(JsonLogicCompiler.Builder builder, String... operators) {
    for (String operator : operators) {
      builder.addOperation(operator, args -> operator + Arrays.toString(args));
    }
    return new JsonLogic(builder.build());
  }

  private static double number(Object value) {
    return ((Number) value).doubleValue();
  }

  // ---- arithmetic ----

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void plus(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = new JsonLogic(builder.addOperation("+", args -> number(args[0]) - number(args[1])).build());
    assertEquals(-1.0, jsonLogic.apply("{\"+\":[1,2]}", null));
    assertEquals(4.0, jsonLogic.apply("{\"+\":[{\"var\":\"a\"},{\"var\":\"b\"}]}", Map.of("a", 7, "b", 3)));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void plusInsideNativeArithmetic(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = new JsonLogic(builder.addOperation("+", args -> number(args[0]) - number(args[1])).build());
    // '*' stays native, its '+' operand must not be folded into the inlined double arithmetic
    assertEquals(-3.0, jsonLogic.apply("{\"*\":[{\"+\":[{\"var\":\"a\"},2]},3]}", Map.of("a", 1)));
    assertEquals(Boolean.TRUE, jsonLogic.apply("{\"<\":[{\"+\":[1,2]},0]}", null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void plusInsideReduceBody(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = new JsonLogic(builder.addOperation("+", args -> number(args[0]) * number(args[1])).build());
    final String rule = "{\"reduce\":[{\"var\":\"items\"},{\"+\":[{\"var\":\"current\"},{\"var\":\"accumulator\"}]},1]}";
    assertEquals(24.0, jsonLogic.apply(rule, Map.of("items", List.of(2, 3, 4))));
  }

  // ---- boolean-typed operators ----

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void equalityUsedAsCondition(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    // '==' now means "not equal": a compiler that still treats it as a native boolean would pick the wrong branch
    JsonLogic jsonLogic = new JsonLogic(builder.addOperation("==", args -> !args[0].equals(args[1])).build());
    assertEquals("different", jsonLogic.apply("{\"if\":[{\"==\":[{\"var\":\"a\"},1]},\"different\",\"same\"]}",
        Map.of("a", 2.0)));
    assertEquals(Boolean.FALSE, jsonLogic.apply("{\"and\":[{\"==\":[1,1]},true]}", null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void equalityReturningNonBoolean(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = overriding(builder, "==");
    assertEquals("==[1.0, 2.0]", jsonLogic.apply("{\"==\":[1,2]}", null));
    assertEquals("yes", jsonLogic.apply("{\"if\":[{\"==\":[1,2]},\"yes\",\"no\"]}", null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void notInsideFilterBody(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = new JsonLogic(builder.addOperation("!", args -> number(args[0]) > 1).build());
    assertEquals(List.of(2.0, 3.0), jsonLogic.apply("{\"filter\":[{\"var\":\"items\"},{\"!\":[{\"var\":\"\"}]}]}",
        Map.of("items", List.of(1, 2, 3))));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void inWithLiteralHaystack(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = overriding(builder, "in");
    assertEquals("in[a, [a, b]]", jsonLogic.apply("{\"in\":[\"a\",[\"a\",\"b\"]]}", null));
  }

  // ---- control flow ----

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void ifAndOr(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = overriding(builder, "if", "and", "or");
    assertEquals("if[true, 1.0, 2.0]", jsonLogic.apply("{\"if\":[true,1,2]}", null));
    assertEquals("and[]", jsonLogic.apply("{\"and\":[]}", null));
    assertEquals("or[false, x]", jsonLogic.apply("{\"or\":[false,{\"var\":\"a\"}]}", Map.of("a", "x")));
    assertEquals("if[and[true], or[]]", jsonLogic.apply("{\"if\":[{\"and\":[true]},{\"or\":[]}]}", null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void lazyOverrideOfIf(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    // An expression that is not pre-evaluated: evaluates only its last argument
    JsonLogic jsonLogic = new JsonLogic(builder.addOperation(new JsonLogicExpression() {
      @Override
      public String key() {
        return "if";
      }

      @Override
      public Object evaluate(JsonLogicEvaluator evaluator, JsonLogicArray arguments, Object data, String jsonPath)
          throws JsonLogicEvaluationException {
        return evaluator.evaluate(arguments.get(arguments.size() - 1), data);
      }
    }).build());
    assertEquals("last", jsonLogic.apply("{\"if\":[true,{\"var\":\"missing.deeply.0.x\"},\"last\"]}", null));
  }

  // ---- collections and strings ----

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void collectionOperators(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = overriding(builder, "map", "filter", "all", "some", "none", "reduce", "merge");
    Map<String, Object> data = Map.of("items", List.of(1, 2));
    assertEquals("map[[1, 2], 1.0]", jsonLogic.apply("{\"map\":[{\"var\":\"items\"},1]}", data));
    assertEquals("filter[[1, 2], true]", jsonLogic.apply("{\"filter\":[{\"var\":\"items\"},true]}", data));
    assertEquals("all[[1, 2], true]", jsonLogic.apply("{\"all\":[{\"var\":\"items\"},true]}", data));
    assertEquals("some[[1, 2], true]", jsonLogic.apply("{\"some\":[{\"var\":\"items\"},true]}", data));
    assertEquals("none[[1, 2], true]", jsonLogic.apply("{\"none\":[{\"var\":\"items\"},true]}", data));
    assertEquals("reduce[[1, 2], null, 0.0]", jsonLogic.apply("{\"reduce\":[{\"var\":\"items\"},{\"var\":\"current\"},0]}", data));
    assertEquals("merge[[1, 2], 3.0]", jsonLogic.apply("{\"merge\":[{\"var\":\"items\"},3]}", data));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void stringAndDataOperators(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = overriding(builder, "cat", "substr", "missing", "missing_some", "log", "min");
    assertEquals("cat[a, 1.0]", jsonLogic.apply("{\"cat\":[\"a\",1]}", null));
    assertEquals("substr[abc, 1.0]", jsonLogic.apply("{\"substr\":[\"abc\",1]}", null));
    assertEquals("missing[a]", jsonLogic.apply("{\"missing\":[\"a\"]}", null));
    assertEquals("missing_some[1.0, [a]]", jsonLogic.apply("{\"missing_some\":[1,[\"a\"]]}", null));
    assertEquals("log[x]", jsonLogic.apply("{\"log\":[\"x\"]}", null));
    assertEquals("min[1.0, 2.0]", jsonLogic.apply("{\"min\":[1,2]}", null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void otherBuiltInsStayIntact(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = overriding(builder, "cat");
    assertEquals(3.0, jsonLogic.apply("{\"+\":[1,2]}", null));
    assertEquals(Boolean.TRUE, jsonLogic.apply("{\"==\":[{\"cat\":[1]},\"cat[1.0]\"]}", null));
  }
}
