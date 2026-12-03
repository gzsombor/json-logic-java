package io.github.jamsesso.jsonlogic.compiler.classfile;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.jamsesso.jsonlogic.JsonLogic;
import io.github.jamsesso.jsonlogic.ast.JsonLogicParser;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicEvaluator;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

public class ClassFileVarPathTest {

  // Each rule reads a dotted key through a different emit path: plain, default, list index, lazy cache, and
  // the prologue cache.
  private static final String[] RULES = {
      "{\"var\":\"env.host\"}",
      "{\"var\":[\"env.missing\",\"fallback\"]}",
      "{\"var\":\"env.ids.1\"}",
      "{\"if\":[{\"var\":\"flag\"},{\"var\":\"env.host\"},{\"cat\":[{\"var\":\"env.ids.0\"},{\"var\":\"env.ids.0\"}]}]}",
      "{\"cat\":[{\"var\":\"env.host\"},{\"var\":\"env.host\"}]}",
  };

  @Test
  public void dottedVarKeysEvaluateLikeTheInterpreter() throws Exception {
    final var env = new HashMap<String, Object>();
    env.put("host", "a");
    env.put("ids", Arrays.asList("x", "y"));
    final Map<String, Object> data = new HashMap<>();
    data.put("env", env);
    final var compiler = new ClassFileJsonLogicCompiler(new JsonLogicEvaluator(), true, true);
    for (String rule : RULES) {
      final Object expected = new JsonLogic(false).apply(rule, data);
      assertEquals(expected, compiler.compile(rule, JsonLogicParser.parse(rule)).apply(data), rule);
    }
  }
}
