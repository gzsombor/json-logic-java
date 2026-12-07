package io.github.jamsesso.jsonlogic.compiler;

import io.github.jamsesso.jsonlogic.JsonLogic;
import io.github.jamsesso.jsonlogic.ast.JsonLogicArray;
import io.github.jamsesso.jsonlogic.ast.JsonLogicBoolean;
import io.github.jamsesso.jsonlogic.ast.JsonLogicConstant;
import io.github.jamsesso.jsonlogic.ast.JsonLogicNode;
import io.github.jamsesso.jsonlogic.ast.JsonLogicNull;
import io.github.jamsesso.jsonlogic.ast.JsonLogicNumber;
import io.github.jamsesso.jsonlogic.ast.JsonLogicObject;
import io.github.jamsesso.jsonlogic.ast.JsonLogicOperation;
import io.github.jamsesso.jsonlogic.ast.JsonLogicPrimitive;
import io.github.jamsesso.jsonlogic.ast.JsonLogicString;
import io.github.jamsesso.jsonlogic.ast.JsonLogicVariable;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicEvaluationException;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicEvaluator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Evaluates the parts of a rule that do not depend on the data at compile time, typically after
 * {@link ConstantBinder} replaced the reads of compile-time constants with their values.
 *
 * <ul>
 *   <li>A built-in operation whose arguments are all literals is evaluated and replaced by its result, when the
 *       result is a string, number, boolean or {@code null}: {@code {"==":["prod","prod"]}} becomes {@code true}.
 *   <li>{@code if} and {@code ?:} drop the branches a literal condition rules out, and are replaced by the selected
 *       branch when a literal condition is truthy.
 *   <li>{@code and} and {@code or} drop the literal operands that cannot end the evaluation, and are replaced by a
 *       literal operand that does.
 * </ul>
 *
 * <p>The operations of the enabled {@link Extension}s are folded like the built-in ones. An operation replaced by a
 * custom expression is never folded, nor is one with side effects ({@code log}) or one
 * that reads the data ({@code missing}, {@code missing_some}). An operation whose evaluation fails is kept, so the
 * failure still happens when the rule is evaluated.
 */
final class ConstantFolder {
  private static final Set<String> NOT_FOLDABLE = new HashSet<>(Arrays.asList("log", "missing", "missing_some"));

  private final JsonLogicEvaluator evaluator;

  private ConstantFolder(JsonLogicEvaluator evaluator) {
    this.evaluator = evaluator;
  }

  /** Returns {@code ast} with every data independent part evaluated; unchanged nodes are returned as is. */
  static JsonLogicNode fold(JsonLogicNode ast, JsonLogicEvaluator evaluator) {
    return new ConstantFolder(evaluator).fold(ast);
  }

  private JsonLogicNode fold(JsonLogicNode node) {
    if (node instanceof JsonLogicOperation) {
      return foldOperation((JsonLogicOperation) node);
    }
    if (node instanceof JsonLogicVariable) {
      final JsonLogicVariable variable = (JsonLogicVariable) node;
      final JsonLogicNode key = fold(variable.getKey());
      final JsonLogicNode defaultValue = fold(variable.getDefaultValue());
      return key == variable.getKey() && defaultValue == variable.getDefaultValue()
          ? variable
          : new JsonLogicVariable(key, defaultValue);
    }
    if (node instanceof JsonLogicArray) {
      final JsonLogicArray array = (JsonLogicArray) node;
      final JsonLogicArray folded = foldAll(array);
      return folded != null ? folded : array;
    }
    if (node instanceof JsonLogicObject) {
      final Map<String, JsonLogicNode> entries = ((JsonLogicObject) node).getEntries();
      final Map<String, JsonLogicNode> folded = new LinkedHashMap<>();
      boolean changed = false;
      for (Map.Entry<String, JsonLogicNode> entry : entries.entrySet()) {
        final JsonLogicNode value = fold(entry.getValue());
        changed |= value != entry.getValue();
        folded.put(entry.getKey(), value);
      }
      return changed ? new JsonLogicObject(folded) : node;
    }
    return node;
  }

  /** Folds every element, returns {@code null} if none of them changed. */
  private JsonLogicArray foldAll(JsonLogicArray array) {
    final List<JsonLogicNode> folded = new ArrayList<>(array.size());
    boolean changed = false;
    for (JsonLogicNode element : array) {
      final JsonLogicNode foldedElement = fold(element);
      changed |= foldedElement != element;
      folded.add(foldedElement);
    }
    return changed ? new JsonLogicArray(folded) : null;
  }

  private JsonLogicNode foldOperation(JsonLogicOperation operation) {
    final String operator = operation.getOperator();
    final JsonLogicArray foldedArgs = foldAll(operation.getArguments());
    final JsonLogicArray args = foldedArgs != null ? foldedArgs : operation.getArguments();
    final JsonLogicOperation folded = foldedArgs != null ? new JsonLogicOperation(operator, foldedArgs) : operation;
    if (!isFoldable(operator)) {
      return folded;
    }
    switch (operator) {
      case "if":
      case "?:":
        return foldIf(folded, args);
      case "and":
        return foldLogic(folded, args, true);
      case "or":
        return foldLogic(folded, args, false);
      default:
        return allLiteral(args) ? evaluate(folded) : folded;
    }
  }

  private boolean isFoldable(String operator) {
    final boolean builtIn = JsonLogicEvaluator.defaults().hasOperation(operator)
        || Extension.forOperator(operator) != null;
    // isOverridden also covers an extension that is not enabled, or was replaced by a custom operation
    return builtIn
        && !evaluator.isOverridden(operator)
        && !NOT_FOLDABLE.contains(operator);
  }

  private JsonLogicNode foldIf(JsonLogicOperation operation, JsonLogicArray args) {
    if (args.size() < 2) {
      return args.isEmpty() ? JsonLogicNull.NULL : args.get(0);
    }
    int first = 0;
    while (first + 1 < args.size() && isLiteral(args.get(first))) {
      if (JsonLogic.truthy(literalValue(args.get(first)))) {
        return args.get(first + 1);
      }
      first += 2;
    }
    if (first == 0) {
      return operation;
    }
    final int remaining = args.size() - first;
    if (remaining == 0) {
      return JsonLogicNull.NULL;
    }
    if (remaining == 1) {
      return args.get(first);
    }
    return new JsonLogicOperation(operation.getOperator(), new JsonLogicArray(args.subList(first, args.size())));
  }

  private JsonLogicNode foldLogic(JsonLogicOperation operation, JsonLogicArray args, boolean isAnd) {
    if (args.isEmpty()) {
      return operation; // invalid, keep it so it fails on evaluation
    }
    final List<JsonLogicNode> kept = new ArrayList<>(args.size());
    for (int i = 0; i < args.size(); i++) {
      final JsonLogicNode arg = args.get(i);
      final boolean last = i == args.size() - 1;
      if (isLiteral(arg)) {
        if (JsonLogic.truthy(literalValue(arg)) != isAnd) {
          // decides the result, the rest is never evaluated
          return kept.isEmpty() ? arg : new JsonLogicOperation(operation.getOperator(), withLast(kept, arg));
        }
        if (!last) {
          continue; // evaluation goes on to the next operand
        }
      }
      kept.add(arg);
    }
    if (kept.size() == 1) {
      return kept.get(0);
    }
    return kept.size() == args.size() ? operation : new JsonLogicOperation(operation.getOperator(), new JsonLogicArray(kept));
  }

  private static JsonLogicArray withLast(List<JsonLogicNode> nodes, JsonLogicNode last) {
    final List<JsonLogicNode> result = new ArrayList<>(nodes);
    result.add(last);
    return new JsonLogicArray(result);
  }

  private JsonLogicNode evaluate(JsonLogicOperation operation) {
    final Object value;
    try {
      value = evaluator.evaluate(operation, null);
    } catch (JsonLogicEvaluationException | RuntimeException e) {
      return operation; // keep it, so the failure happens on evaluation
    }
    if (value == null) {
      return JsonLogicNull.NULL;
    }
    if (value instanceof String) {
      return new JsonLogicString((String) value);
    }
    if (value instanceof Number) {
      return new JsonLogicNumber((Number) value);
    }
    if (value instanceof Boolean) {
      return (Boolean) value ? JsonLogicBoolean.TRUE : JsonLogicBoolean.FALSE;
    }
    // A list or map result would be shared by every evaluation; leave it to be created on each evaluation.
    return operation;
  }

  /** A string, number, boolean, {@code null} or compile-time constant. */
  private static boolean isLiteral(JsonLogicNode node) {
    return node instanceof JsonLogicPrimitive || node instanceof JsonLogicConstant;
  }

  private static Object literalValue(JsonLogicNode node) {
    return node instanceof JsonLogicConstant
        ? ((JsonLogicConstant) node).getValue()
        : ((JsonLogicPrimitive<?>) node).getValue();
  }

  /** {@code true} if no node of the trees reads the data or performs an operation. */
  private static boolean allLiteral(List<JsonLogicNode> nodes) {
    for (JsonLogicNode node : nodes) {
      if (node instanceof JsonLogicArray) {
        if (!allLiteral((JsonLogicArray) node)) {
          return false;
        }
      } else if (node instanceof JsonLogicObject) {
        if (!allLiteral(new ArrayList<>(((JsonLogicObject) node).getEntries().values()))) {
          return false;
        }
      } else if (!isLiteral(node)) {
        return false;
      }
    }
    return true;
  }
}
