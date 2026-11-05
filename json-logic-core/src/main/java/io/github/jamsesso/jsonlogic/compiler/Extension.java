package io.github.jamsesso.jsonlogic.compiler;

import io.github.jamsesso.jsonlogic.evaluator.JsonLogicExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.PreEvaluatedArgumentsExpression;
import java.util.List;
import java.util.function.BinaryOperator;

/**
 * Optional operations that are not part of the JSON Logic specification. Enable them with
 * {@link JsonLogicCompiler.Builder#enableExtension(Extension)}. The interpreter and the compilers behave the same,
 * and the compilers turn them into native code, unlike operations added with
 * {@link JsonLogicCompiler.Builder#addOperation(String, java.util.function.Function)}.
 */
public enum Extension {
  /** {@code {"starts_with": ["foobar", "foo"]}} is {@code true}; {@code null} unless both arguments are strings. */
  STARTS_WITH("starts_with", RuleHelpers::startsWith),
  /** {@code {"ends_with": ["foobar", "bar"]}} is {@code true}; {@code null} unless both arguments are strings. */
  ENDS_WITH("ends_with", RuleHelpers::endsWith);

  private final String operator;
  private final JsonLogicExpression operation;

  Extension(String operator, BinaryOperator<Object> function) {
    this.operator = operator;
    this.operation = new PreEvaluatedArgumentsExpression() {
      @Override
      public Object evaluate(List arguments, Object data, String jsonPath) {
        return arguments.size() == 2 ? function.apply(arguments.get(0), arguments.get(1)) : null;
      }

      @Override
      public String key() {
        return operator;
      }
    };
  }

  /** The interpreter implementation of the operation of this extension. */
  public JsonLogicExpression operation() {
    return operation;
  }

  /** Returns the extension that defines {@code operator}, enabled or not, or {@code null} if there is none. */
  public static Extension forOperator(String operator) {
    for (Extension extension : values()) {
      if (extension.operator.equals(operator)) {
        return extension;
      }
    }
    return null;
  }
}
