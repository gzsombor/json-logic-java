package io.github.jamsesso.jsonlogic.evaluator;

import io.github.jamsesso.jsonlogic.JsonLogicException;
import io.github.jamsesso.jsonlogic.ast.JsonLogicArray;
import io.github.jamsesso.jsonlogic.ast.JsonLogicConstant;
import io.github.jamsesso.jsonlogic.ast.JsonLogicNode;
import io.github.jamsesso.jsonlogic.compiler.Extension;
import io.github.jamsesso.jsonlogic.ast.JsonLogicNumber;
import io.github.jamsesso.jsonlogic.ast.JsonLogicObject;
import io.github.jamsesso.jsonlogic.ast.JsonLogicOperation;
import io.github.jamsesso.jsonlogic.ast.JsonLogicPrimitive;
import io.github.jamsesso.jsonlogic.ast.JsonLogicVariable;
import io.github.jamsesso.jsonlogic.evaluator.expressions.AllExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.ArrayHasExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.ConcatenateExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.EqualityExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.FilterExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.IfExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.InExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.InequalityExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.LogExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.LogicExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.MapExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.MathExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.MergeExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.MissingExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.NotExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.NumericComparisonExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.ReduceExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.StrictEqualityExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.StrictInequalityExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.SubstringExpression;
import io.github.jamsesso.jsonlogic.utils.ArrayLike;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public class JsonLogicEvaluator {

  /**
   * Sentinel object to represent a missing value (for internal use only).
   */
  private static final Object MISSING = new Object();

  private static final Map<String, JsonLogicExpression> BUILT_IN_EXPRESSIONS = builtInExpressions();

  private static final JsonLogicEvaluator DEFAULTS = new JsonLogicEvaluator(Collections.emptyMap(), Collections.emptySet());

  /**
   * Registered custom operations only: new operators and replacements of built-in ones. The built-ins are never
   * copied here, a lookup checks this map first and falls back to {@link #BUILT_IN_EXPRESSIONS}.
   */
  private final Map<String, JsonLogicExpression> overrides;

  /** The enabled extensions, whose operations are registered in {@link #overrides} unless a custom one replaced them. */
  private final Set<Extension> extensions;

  private JsonLogicEvaluator(Map<String, JsonLogicExpression> overrides, Set<Extension> extensions) {
    this.overrides = overrides;
    this.extensions = extensions;
  }

  /** Returns an evaluator with the built-in operations only. */
  public static JsonLogicEvaluator defaults() {
    return DEFAULTS;
  }

  /**
   * Returns an evaluator with the built-in operations plus {@code operations}. An operation replaces the built-in of
   * the same name, a later operation replaces an earlier one. A built-in expression passed under its own name is not
   * an override.
   */
  public static JsonLogicEvaluator withOperations(JsonLogicExpression... operations) {
    return withOperations(Arrays.asList(operations));
  }

  /** See {@link #withOperations(JsonLogicExpression...)}. */
  public static JsonLogicEvaluator withOperations(Collection<? extends JsonLogicExpression> operations) {
    return withOperations(operations, Collections.emptySet());
  }

  /**
   * Returns an evaluator with the built-in operations, the operations of the enabled {@code extensions}, and
   * {@code operations}. A custom operation replaces the operation of an extension of the same name, which the
   * compilers can tell apart from the extension itself, see {@link #isOverridden(String)}.
   */
  public static JsonLogicEvaluator withOperations(
      Collection<? extends JsonLogicExpression> operations, Set<Extension> extensions) {
    final Set<Extension> enabled = extensions.isEmpty()
        ? Collections.emptySet()
        : Collections.unmodifiableSet(EnumSet.copyOf(extensions));
    final Map<String, JsonLogicExpression> overrides = new HashMap<>();
    for (Extension extension : enabled) {
      overrides.put(extension.operation().key(), extension.operation());
    }
    for (JsonLogicExpression operation : operations) {
      final String operator = operation.key();
      if (BUILT_IN_EXPRESSIONS.get(operator) == operation) {
        overrides.remove(operator);
      } else {
        overrides.put(operator, operation);
      }
    }
    return overrides.isEmpty() ? DEFAULTS : new JsonLogicEvaluator(Collections.unmodifiableMap(overrides), enabled);
  }

  public boolean hasOperation(String operator) {
    return lookup(operator) != null;
  }

  /**
   * Returns {@code true} when {@code operator} names a built-in operation whose implementation was replaced by a
   * custom expression. Compilers must not emit their native code for such an operator, but call the registered
   * expression instead. The same goes for the operator of an {@link Extension} that is not enabled, or whose
   * operation was replaced by a custom expression: only an enabled extension has native code.
   */
  public boolean isOverridden(String operator) {
    if (BUILT_IN_EXPRESSIONS.containsKey(operator)) {
      return overrides.containsKey(operator);
    }
    final Extension extension = Extension.forOperator(operator);
    return extension != null && !(extensions.contains(extension) && overrides.get(operator) == extension.operation());
  }

  /**
   * Returns {@code true} if compilers emit native code for {@code operator}: a built-in operation that was not
   * replaced, or the operation of an enabled {@link Extension}. Any other operation is evaluated by the interpreter.
   */
  public boolean isNative(String operator) {
    return (BUILT_IN_EXPRESSIONS.containsKey(operator) || Extension.forOperator(operator) != null)
        && !isOverridden(operator);
  }

  /** Returns the expression for {@code operator}: a registered override first, else the built-in, else null. */
  private JsonLogicExpression lookup(String operator) {
    final JsonLogicExpression override = overrides.get(operator);
    return override != null ? override : BUILT_IN_EXPRESSIONS.get(operator);
  }

  private static Map<String, JsonLogicExpression> builtInExpressions() {
    final Map<String, JsonLogicExpression> result = new LinkedHashMap<>();
    for (JsonLogicExpression expression : builtInExpressionList()) {
      result.put(expression.key(), expression);
    }
    return Collections.unmodifiableMap(result);
  }

  private static List<JsonLogicExpression> builtInExpressionList() {
    return Arrays.asList(
        MathExpression.ADD,
        MathExpression.SUBTRACT,
        MathExpression.MULTIPLY,
        MathExpression.DIVIDE,
        MathExpression.MODULO,
        MathExpression.MIN,
        MathExpression.MAX,
        NumericComparisonExpression.GT,
        NumericComparisonExpression.GTE,
        NumericComparisonExpression.LT,
        NumericComparisonExpression.LTE,
        IfExpression.IF,
        IfExpression.TERNARY,
        EqualityExpression.INSTANCE,
        InequalityExpression.INSTANCE,
        StrictEqualityExpression.INSTANCE,
        StrictInequalityExpression.INSTANCE,
        NotExpression.SINGLE,
        NotExpression.DOUBLE,
        LogicExpression.AND,
        LogicExpression.OR,
        LogExpression.STDOUT,
        MapExpression.INSTANCE,
        FilterExpression.INSTANCE,
        ReduceExpression.INSTANCE,
        AllExpression.INSTANCE,
        ArrayHasExpression.SOME,
        ArrayHasExpression.NONE,
        MergeExpression.INSTANCE,
        InExpression.INSTANCE,
        ConcatenateExpression.INSTANCE,
        SubstringExpression.INSTANCE,
        MissingExpression.ALL,
        MissingExpression.SOME);
  }

  public static Object transform(Object value) {
    if (value instanceof Number) {
      return ((Number) value).doubleValue();
    }

    return value;
  }

  @Deprecated
  public Object evaluate(JsonLogicNode node, Object data, String jsonPath) throws JsonLogicEvaluationException {
    try {
      return evaluate(node, data);
    } catch (JsonLogicEvaluationException e) {
      e.prependPartialJsonPath(jsonPath);
      throw e;
    }
  }

  public Object evaluate(JsonLogicNode node, Object data) throws JsonLogicEvaluationException {
    switch (node.getType()) {
      case PRIMITIVE:
        return evaluate((JsonLogicPrimitive) node);
      case VARIABLE:
        try {
          return evaluate((JsonLogicVariable) node, data);
        } catch (JsonLogicEvaluationException e) {
          e.prependPartialJsonPath(".var");
          throw e;
        }
      case ARRAY:
        return evaluate((JsonLogicArray) node, data);
      case OBJECT:
        return evaluate((JsonLogicObject) node, data);
      case CONSTANT:
        return ((JsonLogicConstant) node).getValue();
      default:
        return evaluate((JsonLogicOperation) node, data);
    }
  }

  public Object evaluate(JsonLogicPrimitive<?> primitive) {
    switch (primitive.getPrimitiveType()) {
      case NUMBER:
        return ((JsonLogicNumber) primitive).getValue();

      default:
        return primitive.getValue();
    }
  }

  @Deprecated
  public Object evaluate(JsonLogicVariable variable, Object data, String jsonPath)
      throws JsonLogicEvaluationException {
    try {
      return evaluate(variable, data);
    } catch (JsonLogicEvaluationException e) {
      e.prependPartialJsonPath(jsonPath);
      throw e;
    }
  }

  public Object evaluate(JsonLogicVariable variable, Object data)
      throws JsonLogicEvaluationException {
    Object defaultValue;

    try {
      defaultValue = evaluate(variable.getDefaultValue(), data);
    } catch (JsonLogicEvaluationException e) {
      e.prependPartialJsonPath("[1]");
      throw e;
    }

    if (data == null) {
      return defaultValue;
    }

    Object key;

    try {
      key = evaluate(variable.getKey(), data);
    } catch (JsonLogicEvaluationException e) {
      e.prependPartialJsonPath("[0]");
      throw e;
    }

    if (key == null) {
      Object varValue;
      try {
        varValue = evaluate(variable.getDefaultValue(), data);
      } catch (JsonLogicEvaluationException e) {
        e.prependPartialJsonPath("[0]");
        throw e;
      }

      return Optional.of(data)
          .map(JsonLogicEvaluator::transform)
          .orElse(varValue);
    }

    if (key instanceof Number) {
      int index = ((Number) key).intValue();

      if (ArrayLike.isEligible(data)) {
        List<Object> list = ArrayLike.toList(data);

        if (index >= 0 && index < list.size()) {
          return transform(list.get(index));
        }
      }

      return defaultValue;
    }

    // Handle the case when the key is a string, potentially referencing an infinitely-deep map: x.y.z
    if (key instanceof String) {
      String name = (String) key;

      if (name.isEmpty()) {
        return data;
      }

      String[] keys = name.split("\\.");
      Object result = data;

      for (String partial : keys) {
        try {
          result = evaluatePartialVariable(partial, result);
        } catch (JsonLogicEvaluationException e) {
          e.prependPartialJsonPath("[0]");
          throw e;
        }

        if (result == MISSING) {
          return defaultValue;
        } else if (result == null) {
          return null;
        }
      }

      return result;
    }

    throw new JsonLogicEvaluationException("var first argument must be null, number, or string", "[0]");
  }

  private Object evaluatePartialVariable(String key, Object data) throws JsonLogicEvaluationException {
    if (ArrayLike.isEligible(data)) {
      List<Object> list = ArrayLike.toList(data);
      int index;

      try {
        index = Integer.parseInt(key);
      } catch (NumberFormatException e) {
        throw new JsonLogicEvaluationException(e);
      }

      if (index < 0 || index >= list.size()) {
        return MISSING;
      }

      return transform(list.get(index));
    }

    if (data instanceof Map) {
      Map<?, ?> map = (Map<?, ?>) data;
      if (map.containsKey(key)) {
        return transform(map.get(key));
      } else {
        return MISSING;
      }
    }

    return null;
  }

  @Deprecated
  public List<Object> evaluate(JsonLogicArray array, Object data, String jsonPath) throws JsonLogicEvaluationException {
    try {
      return evaluate(array, data);
    } catch (JsonLogicEvaluationException e) {
      e.prependPartialJsonPath(jsonPath);
      throw e;
    }
  }

  public List<Object> evaluate(JsonLogicArray array, Object data) throws JsonLogicEvaluationException {
    List<Object> values = new ArrayList<>(array.size());

    for (int index = 0; index < array.size(); index++) {
      JsonLogicNode element = array.get(index);
      try {
        values.add(evaluate(element, data));
      } catch (JsonLogicEvaluationException e) {
        e.prependPartialJsonPath("[" + index + "]");
        throw e;
      }
    }

    return values;
  }

  public Map<String, Object> evaluate(JsonLogicObject object, Object data) throws JsonLogicEvaluationException {
    Map<String, Object> values = new LinkedHashMap<>();

    for (Map.Entry<String, JsonLogicNode> entry : object.getEntries().entrySet()) {
      try {
        values.put(entry.getKey(), evaluate(entry.getValue(), data));
      } catch (JsonLogicEvaluationException e) {
        e.prependPartialJsonPath("." + entry.getKey());
        throw e;
      }
    }

    return values;
  }

  @Deprecated
  public Object evaluate(JsonLogicOperation operation, Object data, String jsonPath) throws JsonLogicEvaluationException {
    try {
      return evaluate(operation, data);
    } catch (JsonLogicEvaluationException e) {
      e.prependPartialJsonPath(jsonPath);
      throw e;
    }
  }

  public Object evaluate(JsonLogicOperation operation, Object data) throws JsonLogicEvaluationException {
    JsonLogicExpression handler = lookup(operation.getOperator());

    if (handler == null) {
      throw new JsonLogicEvaluationException("Undefined operation '" + operation.getOperator() + "'");
    }

    try {
      return handler.evaluate(this, operation.getArguments(), data, "");
    } catch (JsonLogicException e) {
      e.prependPartialJsonPath("." + operation.getOperator());
      throw e;
    }
  }
}
