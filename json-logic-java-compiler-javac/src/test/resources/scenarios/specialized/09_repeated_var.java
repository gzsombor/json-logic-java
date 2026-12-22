package io.github.jamsesso.jsonlogic.compiler.gen;

import io.github.jamsesso.jsonlogic.JsonLogic;
import io.github.jamsesso.jsonlogic.ast.JsonLogicNode;
import io.github.jamsesso.jsonlogic.compiler.CompiledRule;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicEvaluationException;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicEvaluator;
import static io.github.jamsesso.jsonlogic.compiler.RuleHelpers.*;
import java.util.*;

public final class TestRule implements CompiledRule {

  private final JsonLogicEvaluator fallback;
  private final JsonLogicNode[] fallbackNodes;
  private final String ruleJson;

  public TestRule(JsonLogicEvaluator fallback, JsonLogicNode[] fallbackNodes, String ruleJson) {
    this.fallback = fallback;
    this.fallbackNodes = fallbackNodes;
    this.ruleJson = ruleJson;
  }

  @Override
  public String toString() {
    return "CompiledRule(" + ruleJson + ")";
  }

  @Override
  public Object apply(Object data) throws JsonLogicEvaluationException {
    final Object var_age_1 = read$0(data, null);
    Object arith_3;
    if (var_age_1 == null || !isNumeric(var_age_1)) {
      arith_3 = null;
    } else {
      double _d_2 = toDouble(var_age_1);
      arith_3 = (_d_2 + (_d_2 * 2.0));
    }
    Object result_0 = arith_3;
    return result_0;
  }

  private static Object read$0(Object data, Object defaultValue) throws JsonLogicEvaluationException {
    if (!(data instanceof io.github.jamsesso.jsonlogic.compiler.model.Customer)) {
      return resolveVarChecked(data, "age", defaultValue);
    }
    return JsonLogicEvaluator.transform(((io.github.jamsesso.jsonlogic.compiler.model.Customer) data).getAge());
  }
}
