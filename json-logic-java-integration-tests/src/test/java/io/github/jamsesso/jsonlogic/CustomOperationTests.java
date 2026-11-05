package io.github.jamsesso.jsonlogic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.jamsesso.jsonlogic.compiler.JsonLogicCompiler;
import java.time.Year;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

public class CustomOperationTests {
  private static final String ENGINES = "io.github.jamsesso.jsonlogic.JsonLogicTestEngines#builders";

  // ---- basic custom operator registration ----

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void greet(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = new JsonLogic(builder.addOperation("greet", args -> String.format("Hello %s!", args[0])).build());
    assertEquals("Hello json-logic!", jsonLogic.apply("{\"greet\": [\"json-logic\"]}", null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void greetWithUppercaseName(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = new JsonLogic(builder.addOperation("Greet", args -> String.format("Hello %s!", args[0])).build());
    assertEquals("Hello json-logic!", jsonLogic.apply("{\"Greet\": [\"json-logic\"]}", null));
  }

  // ---- isUpperCase ----

  private static JsonLogic withIsUpperCase(JsonLogicCompiler.Builder builder) {
    return new JsonLogic(builder.addOperation("isUpperCase", args -> {
      final String value = (String) args[0];
      return value.equals(value.toUpperCase());
    }).build());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void isUpperCase_trueForAllCaps(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    assertEquals(Boolean.TRUE, withIsUpperCase(builder).apply("{\"isUpperCase\":[\"HELLO\"]}", null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void isUpperCase_falseForMixedCase(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    assertEquals(Boolean.FALSE, withIsUpperCase(builder).apply("{\"isUpperCase\":[\"Hello\"]}", null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void isUpperCase_usedInsideIf(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = withIsUpperCase(builder);
    final String rule = "{\"if\":[{\"isUpperCase\":[{\"var\":\"name\"}]},\"shouting\",\"normal\"]}";
    assertEquals("shouting", jsonLogic.apply(rule, Map.of("name", "ALICE")));
    assertEquals("normal",   jsonLogic.apply(rule, Map.of("name", "Alice")));
  }

  // ---- currentYear ----

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void currentYear_returnsCurrentYear(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = new JsonLogic(builder.addOperation("currentYear", args -> (double) Year.now().getValue()).build());
    assertEquals(
        (double) Year.now().getValue(),
        jsonLogic.apply("{\"currentYear\":[]}", null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void currentYear_usedInsideComparison(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = new JsonLogic(builder.addOperation("currentYear", args -> (double) Year.now().getValue()).build());
    final String rule = "{\"==\":[{\"var\":\"year\"},{\"currentYear\":[]}]}";
    final double thisYear = Year.now().getValue();
    assertEquals(Boolean.TRUE,  jsonLogic.apply(rule, Map.of("year", thisYear)));
    assertEquals(Boolean.FALSE, jsonLogic.apply(rule, Map.of("year", thisYear - 1)));
  }

  // ---- custom operations inside collection bodies ----

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void customOperationInsideReduceBodySeesTheIteration(String name, JsonLogicCompiler.Builder builder)
      throws JsonLogicException {
    JsonLogic jsonLogic = new JsonLogic(builder
        .addOperation("plus", args -> ((Number) args[0]).doubleValue() + ((Number) args[1]).doubleValue())
        .build());
    final String rule = "{\"reduce\":[{\"var\":\"items\"},{\"plus\":[{\"var\":\"current\"},{\"var\":\"accumulator\"}]},0]}";
    assertEquals(6.0, jsonLogic.apply(rule, Map.of("items", List.of(1, 2, 3))));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void customOperationInsideMapBodySeesTheItem(String name, JsonLogicCompiler.Builder builder)
      throws JsonLogicException {
    JsonLogic jsonLogic = new JsonLogic(builder
        .addOperation("double", args -> ((Number) args[0]).doubleValue() * 2)
        .build());
    final String rule = "{\"map\":[{\"var\":\"items\"},{\"double\":[{\"var\":\"\"}]}]}";
    assertEquals(List.of(2.0, 4.0, 6.0), jsonLogic.apply(rule, Map.of("items", List.of(1, 2, 3))));
  }

  // ---- builder semantics ----

  @Test
  public void operationRegisteredAfterBuildIsNotSeenByTheBuiltCompiler() throws JsonLogicException {
    JsonLogicCompiler.Builder builder = JsonLogicTestEngines.builder("jep484")
        .addOperation("double", args -> ((Number) args[0]).doubleValue() * 2);
    JsonLogic before = new JsonLogic(builder.build());
    JsonLogic after = new JsonLogic(builder.addOperation("double", args -> ((Number) args[0]).doubleValue() * 3).build());

    assertEquals(10.0, before.apply("{\"double\":[5]}", null));
    assertEquals(15.0, after.apply("{\"double\":[5]}", null));
  }

  @Test
  public void varCannotBeReplaced() {
    assertThrows(IllegalArgumentException.class,
        () -> JsonLogicCompiler.builder().addOperation("var", args -> null));
  }
}
