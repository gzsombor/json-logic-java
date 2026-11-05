package io.github.jamsesso.jsonlogic.compiler.classfile;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.jamsesso.jsonlogic.ast.JsonLogicParser;
import io.github.jamsesso.jsonlogic.compiler.Extension;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicEvaluator;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.PreEvaluatedArgumentsExpression;
import java.lang.constant.ClassDesc;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

public class ExtensionBytecodeTest {
  private static final String RULE = "{\"starts_with\":[{\"var\":\"a\"},\"x\"]}";

  private static String constantPool(JsonLogicEvaluator evaluator) throws Exception {
    return constantPool(evaluator, RULE);
  }

  private static String constantPool(JsonLogicEvaluator evaluator, String rule) throws Exception {
    final ClassDesc generated = ClassDesc.of(
        ClassFileJsonLogicCompiler.GENERATED_PACKAGE, ClassFileJsonLogicCompiler.classNameFor(rule));
    final byte[] bytes = new ClassFileJsonLogicCompiler(evaluator, true, false)
        .generateClass(generated, JsonLogicParser.parse(rule));
    return new String(bytes, StandardCharsets.ISO_8859_1);
  }

  private static JsonLogicExpression custom(String operator) {
    return new PreEvaluatedArgumentsExpression() {
      @Override
      public Object evaluate(List arguments, Object data, String jsonPath) {
        return "custom";
      }

      @Override
      public String key() {
        return operator;
      }
    };
  }

  @Test
  public void enabledExtensionCallsTheHelper() throws Exception {
    final String pool = constantPool(JsonLogicEvaluator.withOperations(List.of(), Set.of(Extension.STARTS_WITH)));
    assertTrue(pool.contains("startsWith"));
  }

  @Test
  public void extensionThatIsNotEnabledIsNotCompiled() {
    assertTrue(JsonLogicEvaluator.defaults().isOverridden("starts_with"));
    assertFalse(JsonLogicEvaluator.withOperations(List.of(), Set.of(Extension.STARTS_WITH)).isOverridden("starts_with"));
  }

  @Test
  public void customOperationReplacingTheExtensionIsInterpreted() throws Exception {
    final JsonLogicEvaluator evaluator =
        JsonLogicEvaluator.withOperations(List.of(custom("starts_with")), Set.of(Extension.STARTS_WITH));
    final String pool = constantPool(evaluator);
    assertFalse(pool.contains("startsWith"));
    assertTrue(pool.contains("fallback"));
  }

  @Test
  public void customOperationWithoutTheExtensionIsInterpreted() throws Exception {
    final String pool = constantPool(JsonLogicEvaluator.withOperations(List.of(custom("starts_with")), Set.of()));
    assertFalse(pool.contains("startsWith"));
    assertTrue(pool.contains("fallback"));
  }

  @Test
  public void operationThatIsNotEnabledAndNotRegisteredIsNotCompiled() {
    // An unknown operation is not supported, and no native code is generated for it.
    assertThrows(IllegalStateException.class, () -> constantPool(JsonLogicEvaluator.defaults()));
    assertThrows(IllegalStateException.class, () -> constantPool(
        JsonLogicEvaluator.withOperations(List.of(), Set.of(Extension.ENDS_WITH))));
  }

  @Test
  public void onlyTheEnabledExtensionIsCompiled() throws Exception {
    final JsonLogicEvaluator startsWithOnly = JsonLogicEvaluator.withOperations(List.of(), Set.of(Extension.STARTS_WITH));
    final String rule = "{\"and\":[{\"starts_with\":[{\"var\":\"a\"},\"x\"]},{\"ends_with\":[{\"var\":\"a\"},\"y\"]}]}";
    assertThrows(IllegalStateException.class, () -> constantPool(startsWithOnly, rule));

    final JsonLogicEvaluator withCustomEndsWith =
        JsonLogicEvaluator.withOperations(List.of(custom("ends_with")), Set.of(Extension.STARTS_WITH));
    final String pool = constantPool(withCustomEndsWith, rule);
    assertTrue(pool.contains("startsWith"));
    assertFalse(pool.contains("endsWith"));
  }
}
