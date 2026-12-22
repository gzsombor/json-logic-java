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
    final Object var_address_country_code_1 = read$0(data, null);
    Object result_0 = var_address_country_code_1;
    return result_0;
  }

  private static Object read$0(Object data, Object defaultValue) throws JsonLogicEvaluationException {
    if (!(data instanceof io.github.jamsesso.jsonlogic.compiler.model.Customer)) {
      return resolveVarChecked(data, "address.country.code", defaultValue);
    }
    final io.github.jamsesso.jsonlogic.compiler.model.Address value0 = ((io.github.jamsesso.jsonlogic.compiler.model.Customer) data).getAddress();
    if (value0 == null) {
      return null;
    }
    final io.github.jamsesso.jsonlogic.compiler.model.Country value1 = value0.getCountry();
    if (value1 == null) {
      return null;
    }
    return value1.getCode();
  }
}
