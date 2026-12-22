package io.github.jamsesso.jsonlogic.compiler;

import io.github.jamsesso.jsonlogic.evaluator.JsonLogicEvaluationException;

/**
 * A rule produced by {@link JsonLogicCompiler#compile(String, java.util.Map)}, ready to be evaluated against any
 * number of data objects. Instances are immutable and thread safe.
 *
 * @param <X> the type of the data the rule is evaluated against; {@code Object} unless the rule was compiled for a
 *     specific class with {@link JsonLogicCompiler#compile(String, java.util.Map, Class)}
 */
public final class JsonLogicRule<X> {
  private final String json;
  private final CompiledRule compiledRule;

  JsonLogicRule(String json, CompiledRule compiledRule) {
    this.json = json;
    this.compiledRule = compiledRule;
  }

  /**
   * Evaluates the rule against {@code data}.
   *
   * @throws JsonLogicEvaluationException if the rule cannot be evaluated; its JSON path starts with {@code $}
   */
  public Object evaluate(X data) throws JsonLogicEvaluationException {
    try {
      return compiledRule.apply(data);
    } catch (JsonLogicEvaluationException e) {
      e.prependPartialJsonPath("$");
      throw e;
    }
  }

  /** Returns the JSON source of the rule. */
  public String getJson() {
    return json;
  }

  /** Returns the code that evaluates the rule: a generated class, or a delegate to the interpreter. */
  public CompiledRule getCompiledRule() {
    return compiledRule;
  }

  @Override
  public String toString() {
    return "JsonLogicRule(" + json + ")";
  }
}
