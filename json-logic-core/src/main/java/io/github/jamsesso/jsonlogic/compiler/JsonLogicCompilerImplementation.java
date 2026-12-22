package io.github.jamsesso.jsonlogic.compiler;

import io.github.jamsesso.jsonlogic.ast.JsonLogicNode;

public interface JsonLogicCompilerImplementation {
  boolean isStrictMode();

  CompiledRule compile(String ruleJson, JsonLogicNode ast) throws JsonLogicCompilationException;

  /**
   * Compiles a rule that is evaluated against instances of {@code dataType}. The compiled code may read the
   * variables of the rule with direct calls of the accessor methods of {@code dataType} (see {@link VariablePath}),
   * but it must still evaluate any other kind of data like {@link #compile(String, JsonLogicNode)} does. An
   * implementation that cannot specialize ignores {@code dataType}. An implementation that specializes must fail
   * with a {@link JsonLogicCompilationException} instead of falling back to the interpreter, which cannot read the
   * accessors.
   */
  default CompiledRule compile(String ruleJson, JsonLogicNode ast, Class<?> dataType)
      throws JsonLogicCompilationException {
    return compile(ruleJson, ast);
  }
}
