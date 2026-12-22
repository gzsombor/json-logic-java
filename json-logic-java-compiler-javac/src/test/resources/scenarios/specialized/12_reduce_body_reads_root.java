package io.github.jamsesso.jsonlogic.compiler.gen;

import io.github.jamsesso.jsonlogic.JsonLogic;
import io.github.jamsesso.jsonlogic.ast.JsonLogicNode;
import io.github.jamsesso.jsonlogic.compiler.CompiledRule;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicEvaluationException;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicEvaluator;
import io.github.jamsesso.jsonlogic.utils.ArrayLike;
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
    final Object var_tags_5 = read$0(data, null);
    Object reduceArray_1 = var_tags_5;
    Object reduceAccumulator_2 = "";
    Object result_0 = reduceAccumulator_2;
    if (ArrayLike.isEligible(reduceArray_1)) {
      Object var_name_6 = UNRESOLVED;
      for (Object reduceItem_3 : ArrayLike.iterable(reduceArray_1)) {
        Object reduceBody_4 = (catStr(reduceAccumulator_2) + catStr((var_name_6 != UNRESOLVED ? var_name_6 : (var_name_6 = read$1(data, null)))));
        reduceAccumulator_2 = reduceBody_4;
      }
      result_0 = reduceAccumulator_2;
    }
    return result_0;
  }

  private static Object read$0(Object data, Object defaultValue) throws JsonLogicEvaluationException {
    if (!(data instanceof io.github.jamsesso.jsonlogic.compiler.model.Customer)) {
      return resolveVarChecked(data, "tags", defaultValue);
    }
    return ((io.github.jamsesso.jsonlogic.compiler.model.Customer) data).getTags();
  }

  private static Object read$1(Object data, Object defaultValue) throws JsonLogicEvaluationException {
    if (!(data instanceof io.github.jamsesso.jsonlogic.compiler.model.Customer)) {
      return resolveVarChecked(data, "name", defaultValue);
    }
    return ((io.github.jamsesso.jsonlogic.compiler.model.Customer) data).getName();
  }
}
