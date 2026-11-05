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
    final Object var_id_2 = resolveVarChecked(data, "id", null);
    Object result_0;
    Object ifCond_1 = startsWith(var_id_2, "usr_");
    if (JsonLogic.truthy(ifCond_1)) {
    Object ifCons_3 = "user";
      result_0 = ifCons_3;
    } else {
    Object ifCond_4 = endsWith(var_id_2, "_svc");
    if (JsonLogic.truthy(ifCond_4)) {
    Object ifCons_5 = "service";
      result_0 = ifCons_5;
    } else {
    Object ifElse_6 = "other";
    result_0 = ifElse_6;
    }
    }
    return result_0;
  }
}
