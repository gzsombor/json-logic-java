package io.github.jamsesso.jsonlogic.compiler;

import io.github.jamsesso.jsonlogic.ast.JsonLogicArray;
import io.github.jamsesso.jsonlogic.ast.JsonLogicBoolean;
import io.github.jamsesso.jsonlogic.ast.JsonLogicConstant;
import io.github.jamsesso.jsonlogic.ast.JsonLogicNode;
import io.github.jamsesso.jsonlogic.ast.JsonLogicNull;
import io.github.jamsesso.jsonlogic.ast.JsonLogicNumber;
import io.github.jamsesso.jsonlogic.ast.JsonLogicObject;
import io.github.jamsesso.jsonlogic.ast.JsonLogicOperation;
import io.github.jamsesso.jsonlogic.ast.JsonLogicString;
import io.github.jamsesso.jsonlogic.ast.JsonLogicVariable;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicEvaluationException;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicEvaluator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Replaces every {@code var} read of a compile-time constant with the value of the constant, so the compilers can
 * inline it. A constant behaves like a key of the data that is known up front, and it shadows a data key of the
 * same name.
 *
 * <p>Only {@code var} reads with a literal string key are bound: {@code {"var":"limit"}} reads the constant
 * {@code limit}, and {@code {"var":"config.limit"}} reads the {@code limit} entry of the constant {@code config}
 * (a constant whose name is the whole dotted key takes precedence). Inside the body of a {@code reduce},
 * {@code current} and {@code accumulator} always refer to the iteration, never to a constant.
 */
final class ConstantBinder {
  private static final String CURRENT = "current";
  private static final String ACCUMULATOR = "accumulator";
  /** Marks a path that does not exist in a constant, so the {@code var} default applies. */
  private static final Object MISSING = new Object();
  private static final JsonLogicEvaluator PATH_RESOLVER = JsonLogicEvaluator.defaults();

  private final Map<String, ?> constants;

  private ConstantBinder(Map<String, ?> constants) {
    this.constants = constants;
  }

  /** Returns {@code ast} with the constants bound; nodes without a constant read are returned unchanged. */
  static JsonLogicNode bind(JsonLogicNode ast, Map<String, ?> constants) {
    if (constants.isEmpty()) {
      return ast;
    }
    return new ConstantBinder(constants).bind(ast, false);
  }

  private JsonLogicNode bind(JsonLogicNode node, boolean inReduceBody) {
    if (node instanceof JsonLogicVariable) {
      return bindVariable((JsonLogicVariable) node, inReduceBody);
    }
    if (node instanceof JsonLogicOperation) {
      final JsonLogicOperation operation = (JsonLogicOperation) node;
      final boolean reduce = "reduce".equals(operation.getOperator());
      final JsonLogicArray args = operation.getArguments();
      final List<JsonLogicNode> bound = new ArrayList<>(args.size());
      boolean changed = false;
      for (int i = 0; i < args.size(); i++) {
        final JsonLogicNode arg = args.get(i);
        final JsonLogicNode boundArg = bind(arg, inReduceBody || (reduce && i == 1));
        changed |= boundArg != arg;
        bound.add(boundArg);
      }
      return changed ? new JsonLogicOperation(operation.getOperator(), new JsonLogicArray(bound)) : node;
    }
    if (node instanceof JsonLogicArray) {
      final JsonLogicArray array = (JsonLogicArray) node;
      final List<JsonLogicNode> bound = new ArrayList<>(array.size());
      boolean changed = false;
      for (JsonLogicNode element : array) {
        final JsonLogicNode boundElement = bind(element, inReduceBody);
        changed |= boundElement != element;
        bound.add(boundElement);
      }
      return changed ? new JsonLogicArray(bound) : node;
    }
    if (node instanceof JsonLogicObject) {
      final Map<String, JsonLogicNode> entries = ((JsonLogicObject) node).getEntries();
      final Map<String, JsonLogicNode> bound = new LinkedHashMap<>();
      boolean changed = false;
      for (Map.Entry<String, JsonLogicNode> entry : entries.entrySet()) {
        final JsonLogicNode boundValue = bind(entry.getValue(), inReduceBody);
        changed |= boundValue != entry.getValue();
        bound.put(entry.getKey(), boundValue);
      }
      return changed ? new JsonLogicObject(bound) : node;
    }
    return node;
  }

  private JsonLogicNode bindVariable(JsonLogicVariable variable, boolean inReduceBody) {
    final JsonLogicNode defaultValue = bind(variable.getDefaultValue(), inReduceBody);
    if (!(variable.getKey() instanceof JsonLogicString)) {
      final JsonLogicNode key = bind(variable.getKey(), inReduceBody);
      return key == variable.getKey() && defaultValue == variable.getDefaultValue()
          ? variable
          : new JsonLogicVariable(key, defaultValue);
    }
    final String name = ((JsonLogicString) variable.getKey()).getValue();
    if (!name.isEmpty() && !(inReduceBody && isReduceScoped(name))) {
      if (constants.containsKey(name)) {
        return literal(JsonLogicEvaluator.transform(constants.get(name)));
      }
      for (int dot = name.lastIndexOf('.'); dot > 0; dot = name.lastIndexOf('.', dot - 1)) {
        final String constantName = name.substring(0, dot);
        if (constants.containsKey(constantName)) {
          final Object value = resolvePath(name, constantName, name.substring(dot + 1));
          return value == MISSING ? defaultValue : literal(value);
        }
      }
    }
    return defaultValue == variable.getDefaultValue() ? variable : new JsonLogicVariable(variable.getKey(), defaultValue);
  }

  /** Resolves {@code path} inside the constant like the interpreter resolves it inside the data. */
  private Object resolvePath(String name, String constantName, String path) {
    final Object constant = constants.get(constantName);
    if (constant == null) {
      return null; // the interpreter stops at a null on the way and yields null, not the default
    }
    try {
      return PATH_RESOLVER.evaluate(
          new JsonLogicVariable(new JsonLogicString(path), new JsonLogicConstant(MISSING)), constant);
    } catch (JsonLogicEvaluationException e) {
      throw new JsonLogicCompilationException(
          "Cannot resolve '" + name + "' in the constant '" + constantName + "'", e);
    }
  }

  private static boolean isReduceScoped(String name) {
    return CURRENT.equals(name) || ACCUMULATOR.equals(name)
        || name.startsWith(CURRENT + ".") || name.startsWith(ACCUMULATOR + ".");
  }

  private static JsonLogicNode literal(Object value) {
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
    return new JsonLogicConstant(value);
  }
}
