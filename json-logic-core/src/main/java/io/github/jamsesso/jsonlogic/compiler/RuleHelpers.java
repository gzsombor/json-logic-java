package io.github.jamsesso.jsonlogic.compiler;

import io.github.jamsesso.jsonlogic.JsonLogic;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicEvaluationException;
import io.github.jamsesso.jsonlogic.utils.ArrayLike;
import io.github.jamsesso.jsonlogic.utils.MapHelpers;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Static helper methods shared by all compiled rule classes.
 *
 * <p>Generated rule classes import these via
 * {@code import static io.github.jamsesso.jsonlogic.compiler.RuleHelpers.*}
 * so the call sites in generated code are unqualified (e.g. {@code looseEq(a, b)}).
 *
 * <p>Keeping the helpers here instead of inlining them into every generated class:
 * <ul>
 *   <li>Reduces the amount of bytecode generated per rule.</li>
 *   <li>Allows the helpers to be unit-tested directly.</li>
 * </ul>
 */
public final class RuleHelpers {

  private RuleHelpers() {}

  public static <T> T fail(String message, String path) throws JsonLogicEvaluationException {
    throw new JsonLogicEvaluationException(message, path);
  }

  // ---- equality ----

  public static boolean looseEq(Object left, Object right) {
    if (left == null && right == null) {
      return true;
    }
    if (left == null || right == null) {
      return false;
    }
    if (left instanceof Number && right instanceof Number) {
      return Double.valueOf(((Number) left).doubleValue()).equals(((Number) right).doubleValue());
    }
    if (left instanceof Number && right instanceof String) {
      return numEqStr((Number) left, (String) right);
    }
    if (left instanceof Number && right instanceof Boolean) {
      return numEqBool((Number) left, (Boolean) right);
    }
    if (left instanceof String && right instanceof String) {
      return left.equals(right);
    }
    if (left instanceof String && right instanceof Number) {
      return numEqStr((Number) right, (String) left);
    }
    if (left instanceof String && right instanceof Boolean) {
      return strEqBool((String) left, (Boolean) right);
    }
    if (left instanceof Boolean && right instanceof Boolean) {
      return ((Boolean) left).booleanValue() == ((Boolean) right).booleanValue();
    }
    if (left instanceof Boolean && right instanceof Number) {
      return numEqBool((Number) right, (Boolean) left);
    }
    if (left instanceof Boolean && right instanceof String) {
      return strEqBool((String) right, (Boolean) left);
    }
    return !JsonLogic.truthy(left) && !JsonLogic.truthy(right);
  }

  public static boolean strictEq(Object left, Object right) {
    if (left instanceof Number && right instanceof Number) {
      return ((Number) left).doubleValue() == ((Number) right).doubleValue();
    }
    if (left == null && right == null) {
      return true;
    }
    if (left == null || right == null) {
      return false;
    }
    return left.equals(right);
  }

  private static boolean numEqStr(Number num, String str) {
    try {
      final String trimmed = str.trim().isEmpty() ? "0" : str.trim();
      return Double.parseDouble(trimmed) == num.doubleValue();
    } catch (NumberFormatException ex) {
      return false;
    }
  }

  private static boolean numEqBool(Number num, Boolean bool) {
    return bool ? num.doubleValue() == 1.0 : num.doubleValue() == 0.0;
  }

  private static boolean strEqBool(String str, Boolean bool) {
    return JsonLogic.truthy(str) == bool;
  }

  // ---- numeric coercion ----

  public static double toDouble(Object value) {
    if (value instanceof Number) {
      return ((Number) value).doubleValue();
    }
    if (value instanceof String) {
      try {
        return Double.parseDouble((String) value);
      } catch (NumberFormatException ex) {
        return Double.NaN;
      }
    }
    if (value instanceof Boolean) {
      return (Boolean) value ? 1.0 : 0.0;
    }
    return Double.NaN;
  }

  public static double toComparableDouble(Object value) {
    if (value == null) {
      return 0.0;
    }
    if (value instanceof Boolean) {
      return (Boolean) value ? 1.0 : 0.0;
    }
    return toDouble(value);
  }

  /**
   * Returns true when {@code value} can be coerced to a numeric double by {@link #toDouble}.
   * Mirrors {@code toDouble}'s coercion rules: {@link Number}, numeric {@link String}, and
   * {@link Boolean} (coerced to 1.0 / 0.0) are all accepted.
   */
  public static boolean isNumeric(Object value) {
    if (value instanceof Number) {
      return true;
    }
    if (value instanceof Boolean) {
      return true;
    }
    if (value instanceof String) {
      try {
        Double.parseDouble((String) value);
        return true;
      } catch (NumberFormatException ex) {
        return false;
      }
    }
    return false;
  }

  /** Returns {@code null} for non-numeric / empty-array inputs (mirrors {@code MathExpression}). */
  public static Double toDoubleNullable(Object value) {
    if (value == null) {
      return null;
    }
    if (value instanceof Number) {
      return ((Number) value).doubleValue();
    }
    if (value instanceof String) {
      try {
        return Double.parseDouble((String) value);
      } catch (NumberFormatException ex) {
        return null;
      }
    }
    return null;
  }

  // ---- math ----

  /** Unwraps nested single-element arrays, mirroring {@code MathExpression}'s behaviour for {@code +} and {@code *}. */
  public static Object unwrapArrayArg(Object value) {
    while (ArrayLike.isEligible(value)) {
      final List<Object> list = ArrayLike.toList(value);
      if (list.isEmpty()) {
        return null;
      }
      value = list.get(0);
    }
    return value;
  }

  /**
   * Mirrors {@code MathExpression.evaluate()} for {@code +} and {@code *}: handles
   * single-array-argument unwrapping and per-element array unwrapping.
   */
  public static Object mathReduce(String op, List<Object> args) {
    final List<Object> effective = args.size() == 1 && ArrayLike.isEligible(args.get(0))
        ? ArrayLike.toList(args.get(0))
        : args;
    Double acc = null;
    for (final Object raw : effective) {
      final Double num = toDoubleNullable(unwrapArrayArg(raw));
      if (num == null) {
        return null;
      }
      if (acc == null) {
        acc = num;
        continue;
      }
      if ("+".equals(op)) {
        acc = acc + num;
      } else {
        acc = acc * num;
      }
    }
    return acc;
  }

  public static Object mathSingle(String op, Object arg) {
    if (ArrayLike.isEligible(arg)) {
      return mathReduce(op, ArrayLike.toList(arg));
    }
    return mathReduce(op, List.of(arg));
  }

  public static boolean compare(String op, List<Object> args) {
    final int n = Math.min(args.size(), 3);
    if (n < 2) {
      throw new IllegalArgumentException("'" + op + "' requires at least 2 arguments");
    }

    final double[] values = new double[n];
    for (int i = 0; i < n; i++) {
      values[i] = toComparableDouble(args.get(i));
      if (Double.isNaN(values[i])) {
        return false;
      }
    }

    if (args.size() >= 3) {
      return comparePair(op, values[0], values[1]) && comparePair(op, values[1], values[2]);
    }
    return comparePair(op, values[0], values[1]);
  }

  private static boolean comparePair(String op, double left, double right) {
    switch (op) {
      case "<":
        return left < right;
      case "<=":
        return left <= right;
      case ">":
        return left > right;
      case ">=":
        return left >= right;
      default:
        throw new IllegalArgumentException("Unsupported comparison operator: " + op);
    }
  }

  // ---- string ----

  public static String catStr(Object value) {
    if (value == null) {
      return "null";
    }
    if (value instanceof Double) {
      final Double dbl = (Double) value;
      if (dbl == Math.floor(dbl) && !Double.isInfinite(dbl)) {
        return String.valueOf(dbl.longValue());
      }
    }
    return String.valueOf(value);
  }

  public static String cat(List<Object> values) {
    final StringBuilder result = new StringBuilder();
    for (Object value : values) {
      result.append(catStr(value));
    }
    return result.toString();
  }

  public static boolean in(Object needle, Object haystack) {
    if (haystack instanceof String) {
      return needle != null && ((String) haystack).contains(needle.toString());
    }
    if (ArrayLike.isEligible(haystack)) {
      return ArrayLike.toList(haystack).contains(needle);
    }
    return false;
  }

  public static List<Object> merge(List<Object> values) {
    final List<Object> result = new ArrayList<>();
    for (Object value : values) {
      if (ArrayLike.isEligible(value)) {
        result.addAll(ArrayLike.toList(value));
      } else {
        result.add(value);
      }
    }
    return result;
  }

  public static Object log(Object value) {
    System.out.println("JsonLogic: " + value);
    return value;
  }

  public static String substr(Object strArg, Object startArg, Object lengthArg, String jsonPath)
      throws JsonLogicEvaluationException {
    if (!(startArg instanceof Double)) {
      throw new JsonLogicEvaluationException("second argument to substr must be a number", jsonPath + "[1]");
    }
    final String value = String.valueOf(strArg == null ? "" : strArg);
    final int len = value.length();
    int start = ((Double) startArg).intValue();
    if (start < 0) {
      start = len + start;
    }
    if (lengthArg == null) {
      // 2-arg form: start to end
      return start < 0 ? "" : value.substring(Math.min(start, len));
    }
    if (!(lengthArg instanceof Double)) {
      throw new JsonLogicEvaluationException("third argument to substr must be an integer", jsonPath + "[2]");
    }
    int end = ((Double) lengthArg).intValue();
    if (end < 0) {
      end = len + end;
    } else {
      end = start + end;
    }
    if (start > end || end > len || start < 0) {
      return "";
    }
    return value.substring(start, end);
  }

  public static String substr(Object strArg, int startArg, int lengthArg) {
    final String value = String.valueOf(strArg == null ? "" : strArg);
    final int len = value.length();
    int start = startArg;
    if (start < 0) {
      start = len + start;
    }
    int end = lengthArg;
    if (end < 0) {
      end = len + end;
    } else {
      end = start + end;
    }
    if (start > end || end > len || start < 0) {
      return "";
    }
    return value.substring(start, end);
  }

  public static String substr(Object strArg, int startArg) {
    final String value = String.valueOf(strArg == null ? "" : strArg);
    final int len = value.length();
    int start = startArg;
    if (start < 0) {
      start = len + start;
    }
    return start < 0 ? "" : value.substring(Math.min(start, len));
  }

  // ---- missing ----

  public static List<Object> missing(List<?> keys, Object data) {
    if (keys.size() == 1 && ArrayLike.isEligible(keys.get(0))) {
      keys = ArrayLike.toList(keys.get(0));
    }

    Map<?, ?> map = MapHelpers.toMap(data);

    if (map == null) {
      return new ArrayList<>(keys);
    }

    return MapHelpers.missingKeys(keys, map);
  }

  public static List<?> missingSome(double requiredCount, List<?> keys, Object data) {
    Map<?, ?> map = MapHelpers.toMap(data);

    if (map == null) {
      if ((int) requiredCount <= 0) {
        return List.of();
      }

      return keys;
    }

    List<Object> missingKeys = MapHelpers.missingKeys(keys, map);

    if (keys.size() - missingKeys.size() >= (int) requiredCount) {
      return List.of();
    }

    return missingKeys;
  }

  public static List<?> missingSomeChecked(Object requiredCount, Object keys, Object data)
      throws JsonLogicEvaluationException {
    if (!(requiredCount instanceof Double) || !ArrayLike.isEligible(keys)) {
      throw new JsonLogicEvaluationException(
          "missing_some expects first argument to be an integer and the second argument to be an array");
    }
    return missingSome(((Double) requiredCount).doubleValue(), ArrayLike.toList(keys), data);
  }

  // ---- variable resolution ----

  /** Marks a cached variable local of generated code that has not been resolved yet (null is a valid value). */
  public static final Object UNRESOLVED = new Object();

  public static Object resolveVar(Object data, Object key, Object defaultValue) throws JsonLogicEvaluationException {
    if (data == null) {
      return defaultValue;
    }
    if (key == null) {
      return (data instanceof Number) ? ((Number) data).doubleValue() : data;
    }
    if (key instanceof Number) {
      final int idx = ((Number) key).intValue();
      if (ArrayLike.isEligible(data)) {
        final List<Object> list = ArrayLike.toList(data);
        return (idx >= 0 && idx < list.size()) ? list.get(idx) : defaultValue;
      }
      return defaultValue;
    }
    if (key instanceof String) {
      final String strKey = (String) key;
      if (strKey.isEmpty()) {
        return data;
      }
      return resolveVarPath(data, splitVarPath(strKey), defaultValue);
    }
    throw new JsonLogicEvaluationException("var first argument must be null, number, or string", "[0]");
  }

  // Splits a dotted variable key. Generated code calls this one time for each literal key.
  public static String[] splitVarPath(String key) {
    return key.split("\\.", -1);
  }

  // Resolves a variable from a key that splitVarPath split before. The path must not be empty.
  public static Object resolveVarPath(Object data, String[] path, Object defaultValue)
      throws JsonLogicEvaluationException {
    if (data == null) {
      return defaultValue;
    }
    Object cur = data;
    for (final String part : path) {
      if (cur == null) {
        return null;
      }
      if (ArrayLike.isEligible(cur)) {
        try {
          final List<Object> list = ArrayLike.toList(cur);
          final int idx = Integer.parseInt(part);
          if (idx < 0 || idx >= list.size()) {
            return defaultValue;
          }
          cur = list.get(idx);
        } catch (NumberFormatException ex) {
          throw new JsonLogicEvaluationException(ex, "[0]");
        }
      } else if (cur instanceof Map) {
        final Map<?, ?> map = (Map<?, ?>) cur;
        if (!map.containsKey(part)) {
          return defaultValue;
        }
        final Object raw = map.get(part);
        cur = (raw instanceof Number) ? ((Number) raw).doubleValue() : raw;
      } else {
        return null;
      }
    }
    return cur;
  }

  // The resolveVarPath variant for generated code. It adds ".var" to the error path, as resolveVarChecked does.
  public static Object resolveVarPathChecked(Object data, String[] path, Object defaultValue)
      throws JsonLogicEvaluationException {
    try {
      return resolveVarPath(data, path, defaultValue);
    } catch (JsonLogicEvaluationException e) {
      e.prependPartialJsonPath(".var");
      throw e;
    }
  }

  /**
   * Variant of {@link #resolveVar} used in generated preamble code for hoisted var locals.
   * Catches any {@link JsonLogicEvaluationException} and prepends {@code ".var"} to the path,
   * matching the path that the tree-walking evaluator produces for {@code var} errors.
   */
  public static Object resolveVarChecked(Object data, Object key, Object defaultValue)
      throws JsonLogicEvaluationException {
    try {
      return resolveVar(data, key, defaultValue);
    } catch (JsonLogicEvaluationException e) {
      e.prependPartialJsonPath(".var");
      throw e;
    }
  }
}
