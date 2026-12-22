package io.github.jamsesso.jsonlogic;

import io.github.jamsesso.jsonlogic.compiler.JsonLogicCompiler;
import io.github.jamsesso.jsonlogic.compiler.JsonLogicRule;

import java.lang.reflect.Array;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Evaluates JSON Logic rules given as strings, compiling each distinct rule once and caching it. Thread safe.
 *
 * <p>To register custom operations, or to replace built-in ones, configure a {@link JsonLogicCompiler} and pass it
 * to {@link #JsonLogic(JsonLogicCompiler)}.
 */
public final class JsonLogic {
  private final Map<String, JsonLogicRule<Object>> ruleCache = new ConcurrentHashMap<>();
  private final JsonLogicCompiler compiler;

  public JsonLogic() {
    this(true);
  }

  public JsonLogic(boolean enableCompilation) {
    this(enableCompilation, false);
  }

  public JsonLogic(boolean enableCompilation, boolean strictCompilation) {
    this(JsonLogicCompiler.builder().compilation(enableCompilation).strict(strictCompilation).build());
  }

  public JsonLogic(JsonLogicCompiler compiler) {
    this.compiler = Objects.requireNonNull(compiler, "compiler");
  }

  /** Returns {@code true} if strict compilation mode is enabled. */
  public boolean isStrictCompilation() {
    return compiler.isStrictMode();
  }

  public static boolean truthy(Object value) {
    if (value == null) {
      return false;
    }

    if (value instanceof Boolean) {
      return (boolean) value;
    }

    if (value instanceof Number) {
      if (value instanceof Double) {
        Double d = (Double) value;

        if (d.isNaN()) {
          return false;
        } else if (d.isInfinite()) {
          return true;
        }
      }

      if (value instanceof Float) {
        Float f = (Float) value;

        if (f.isNaN()) {
          return false;
        } else if (f.isInfinite()) {
          return true;
        }
      }

      return ((Number) value).doubleValue() != 0.0;
    }

    if (value instanceof String) {
      return !((String) value).isEmpty();
    }

    if (value instanceof Collection) {
      return !((Collection<?>) value).isEmpty();
    }

    if (value.getClass().isArray()) {
      return Array.getLength(value) > 0;
    }

    return true;
  }

  /** Returns {@code true} if compilation is enabled. */
  public boolean isCompilationEnabled() {
    return compiler.isCompilationEnabled();
  }

  /** Returns the compiler that turns the rules passed to {@link #apply} into {@link JsonLogicRule}s. */
  public JsonLogicCompiler getCompiler() {
    return compiler;
  }

  public Object apply(String json, Object data) throws JsonLogicException {
    JsonLogicRule<Object> rule;
    try {
      rule = ruleCache.computeIfAbsent(json, k -> {
        try {
          return compiler.compile(k);
        } catch (JsonLogicException e) {
          throw new RuntimeException(e);
        }
      });
    } catch (RuntimeException e) {
      if (e.getCause() instanceof JsonLogicException) throw (JsonLogicException) e.getCause();
      throw e;
    }

    return rule.evaluate(data);
  }
}
