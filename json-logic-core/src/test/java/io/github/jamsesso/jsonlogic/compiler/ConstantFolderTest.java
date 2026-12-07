package io.github.jamsesso.jsonlogic.compiler;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.jamsesso.jsonlogic.ast.JsonLogicArray;
import io.github.jamsesso.jsonlogic.ast.JsonLogicConstant;
import io.github.jamsesso.jsonlogic.ast.JsonLogicNode;
import io.github.jamsesso.jsonlogic.ast.JsonLogicNumber;
import io.github.jamsesso.jsonlogic.ast.JsonLogicObject;
import io.github.jamsesso.jsonlogic.ast.JsonLogicOperation;
import io.github.jamsesso.jsonlogic.ast.JsonLogicPrimitive;
import io.github.jamsesso.jsonlogic.ast.JsonLogicString;
import io.github.jamsesso.jsonlogic.ast.JsonLogicVariable;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import org.junit.jupiter.api.Test;

public class ConstantFolderTest {
  private static final JsonLogicCompiler COMPILER = JsonLogicCompiler.builder().compilation(false).build();

  @Test
  public void ifWithConstantConditionIsReplacedByTheSelectedBranch() throws Exception {
    final String rule = "{\"if\":[{\"==\":[{\"var\":\"environment\"},\"prod\"]},\"Hello World\",\"Hello Testers\"]}";

    assertEquals("\"Hello World\"", fold(rule, Map.of("environment", "prod")));
    assertEquals("\"Hello Testers\"", fold(rule, Map.of("environment", "test")));
  }

  @Test
  public void ifWithoutConstantsIsKept() throws Exception {
    final String rule = "{\"if\":[{\"==\":[{\"var\":\"environment\"},\"prod\"]},\"a\",\"b\"]}";

    assertEquals(rule, fold(rule, Collections.emptyMap()));
  }

  @Test
  public void ifDropsTheBranchesRuledOutByAConstantCondition() throws Exception {
    final String rule = "{\"if\":[{\"var\":\"a\"},1,{\"var\":\"b\"},2,{\"var\":\"c\"},3,4]}";

    assertEquals("{\"if\":[{\"var\":\"b\"},2,{\"var\":\"c\"},3,4]}", fold(rule, Map.of("a", false)));
    assertEquals("4", fold(rule, Map.of("a", false, "b", 0, "c", "")));
    assertEquals("null", fold("{\"if\":[{\"var\":\"a\"},1]}", Map.of("a", false)));
  }

  @Test
  public void andAndOrDropTheOperandsThatDoNotDecideTheResult() throws Exception {
    assertEquals("{\"var\":\"x\"}", fold("{\"and\":[{\"var\":\"t\"},{\"var\":\"x\"}]}", Map.of("t", true)));
    assertEquals("{\"and\":[{\"var\":\"x\"},0]}",
        fold("{\"and\":[{\"var\":\"x\"},{\"var\":\"f\"},{\"var\":\"y\"}]}", Map.of("f", 0)));
    assertEquals("{\"and\":[{\"var\":\"x\"},true]}", fold("{\"and\":[{\"var\":\"x\"},true]}", Map.of()));
    assertEquals("\"yes\"", fold("{\"or\":[false,\"yes\",{\"var\":\"x\"}]}", Map.of()));
    assertEquals("{\"var\":\"x\"}", fold("{\"or\":[false,{\"var\":\"x\"}]}", Map.of()));
  }

  @Test
  public void literalOperationsAreEvaluated() throws Exception {
    assertEquals("{\"*\":[{\"var\":\"price\"},0.75]}",
        fold("{\"*\":[{\"var\":\"price\"},{\"-\":[1,{\"var\":\"discount\"}]}]}", Map.of("discount", 0.25)));
    assertEquals("\"Hello, Acme!\"", fold("{\"cat\":[\"Hello, \",{\"var\":\"tenant\"},\"!\"]}", Map.of("tenant", "Acme")));
    assertEquals("true", fold("{\"in\":[\"prod\",{\"var\":\"allowed\"}]}", Map.of("allowed", List.of("prod"))));
  }

  @Test
  public void listResultsAreNotFolded() throws Exception {
    final String rule = "{\"merge\":[[1],[2]]}";

    assertEquals(rule, fold(rule, Map.of()));
  }

  @Test
  public void failingOperationsAreKept() throws Exception {
    final String rule = "{\"<\":[1]}";

    assertEquals(rule, fold(rule, Map.of()));
  }

  @Test
  public void sideEffectsAndDataReadsAreNotFolded() throws Exception {
    assertEquals("{\"log\":[\"x\"]}", fold("{\"log\":[\"x\"]}", Map.of()));
    assertEquals("{\"missing\":[\"a\"]}", fold("{\"missing\":[\"a\"]}", Map.of()));
  }

  @Test
  public void overriddenBuiltInsAndCustomOperationsAreNotFolded() throws Exception {
    final JsonLogicCompiler compiler = JsonLogicCompiler.builder()
        .compilation(false)
        .addOperation("==", args -> false)
        .addOperation("double", args -> ((Number) args[0]).doubleValue() * 2)
        .build();

    assertEquals("{\"==\":[1,1]}", render(compiler.parse("{\"==\":[1,1]}", Map.of())));
    assertEquals("{\"double\":[2]}", render(compiler.parse("{\"double\":[{\"+\":[1,1]}]}", Map.of())));
  }

  @Test
  public void enabledExtensionsAreFolded() throws Exception {
    final JsonLogicCompiler compiler = JsonLogicCompiler.builder()
        .compilation(false)
        .enableExtension(Extension.STARTS_WITH)
        .enableExtension(Extension.ENDS_WITH)
        .build();
    final String startsWith = "{\"starts_with\":[{\"var\":\"name\"},{\"var\":\"prefix\"}]}";

    assertEquals("true", render(compiler.parse(startsWith, Map.of("name", "foobar", "prefix", "foo"))));
    assertEquals("false", render(compiler.parse(startsWith, Map.of("name", "foobar", "prefix", "bar"))));
    assertEquals("null", render(compiler.parse(startsWith, Map.of("name", "foobar", "prefix", 1))));
    assertEquals("true", render(compiler.parse("{\"ends_with\":[\"foobar\",\"bar\"]}", Map.of())));
    // only the constant part is folded
    assertEquals("{\"starts_with\":[{\"var\":\"name\"},\"foo\"]}",
        render(compiler.parse(startsWith, Map.of("prefix", "foo"))));
    assertEquals("\"yes\"", render(compiler.parse(
        "{\"if\":[" + startsWith + ",\"yes\",\"no\"]}", Map.of("name", "foobar", "prefix", "foo"))));
  }

  @Test
  public void extensionsThatAreNotEnabledOrReplacedByACustomOperationAreNotFolded() throws Exception {
    final String rule = "{\"starts_with\":[\"foobar\",\"foo\"]}";
    assertEquals(rule, render(COMPILER.parse(rule, Map.of())));

    final JsonLogicCompiler custom = JsonLogicCompiler.builder()
        .compilation(false)
        .enableExtension(Extension.STARTS_WITH)
        .addOperation("starts_with", args -> "custom")
        .build();
    assertEquals(rule, render(custom.parse(rule, Map.of())));

    final JsonLogicCompiler customOnly = JsonLogicCompiler.builder()
        .compilation(false)
        .addOperation("starts_with", args -> "custom")
        .build();
    assertEquals(rule, render(customOnly.parse(rule, Map.of())));

    final JsonLogicCompiler otherExtension = JsonLogicCompiler.builder()
        .compilation(false)
        .enableExtension(Extension.ENDS_WITH)
        .build();
    assertEquals(rule, render(otherExtension.parse(rule, Map.of())));
  }

  private static String fold(String rule, Map<String, ?> constants) throws Exception {
    return render(COMPILER.parse(rule, constants));
  }

  /** Renders the tree as compact JSON, numbers without a fraction as integers. */
  private static String render(JsonLogicNode node) {
    if (node instanceof JsonLogicOperation) {
      final JsonLogicOperation operation = (JsonLogicOperation) node;
      return "{\"" + operation.getOperator() + "\":" + render(operation.getArguments()) + "}";
    }
    if (node instanceof JsonLogicVariable) {
      final JsonLogicVariable variable = (JsonLogicVariable) node;
      return "{\"var\":" + render(variable.getKey()) + "}";
    }
    if (node instanceof JsonLogicArray) {
      final StringJoiner joiner = new StringJoiner(",", "[", "]");
      for (JsonLogicNode element : (JsonLogicArray) node) {
        joiner.add(render(element));
      }
      return joiner.toString();
    }
    if (node instanceof JsonLogicObject) {
      final StringJoiner joiner = new StringJoiner(",", "{", "}");
      ((JsonLogicObject) node).getEntries().forEach((key, value) -> joiner.add("\"" + key + "\":" + render(value)));
      return joiner.toString();
    }
    if (node instanceof JsonLogicString) {
      return "\"" + ((JsonLogicString) node).getValue() + "\"";
    }
    if (node instanceof JsonLogicNumber) {
      final double value = ((JsonLogicNumber) node).getValue();
      return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
    }
    if (node instanceof JsonLogicConstant) {
      return "<" + ((JsonLogicConstant) node).getValue() + ">";
    }
    return String.valueOf(((JsonLogicPrimitive<?>) node).getValue());
  }
}
