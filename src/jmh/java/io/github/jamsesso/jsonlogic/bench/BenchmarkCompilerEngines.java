package io.github.jamsesso.jsonlogic.bench;

import io.github.jamsesso.jsonlogic.JsonLogic;
import io.github.jamsesso.jsonlogic.compiler.JavacJsonLogicCompilerProvider;
import io.github.jamsesso.jsonlogic.compiler.JsonLogicCompiler;
import io.github.jamsesso.jsonlogic.compiler.classfile.ClassFileJsonLogicCompilerProvider;

final class BenchmarkCompilerEngines {

  private BenchmarkCompilerEngines() {}

  static JsonLogic jsonLogicFor(String engine) {
    if ("interpreter".equals(engine)) {
      return new JsonLogic(false);
    }
    return new JsonLogic(compilerFor(engine));
  }

  static JsonLogicCompiler compilerFor(String compilerEngine) {
    return builderFor(compilerEngine).build();
  }

  /** An unbuilt compiler configuration for {@code engine}, for benchmarks that register operations or extensions. */
  static JsonLogicCompiler.Builder builderFor(String engine) {
    switch (engine) {
      case "interpreter":
        return JsonLogicCompiler.builder().compilation(false);
      case "javac":
        return JsonLogicCompiler.builder().provider(new JavacJsonLogicCompilerProvider()).strict(true);
      case "jep484":
        return JsonLogicCompiler.builder()
            .provider(new ClassFileJsonLogicCompilerProvider())
            .strict(true)
            .fallbackEnabled(false);
      default:
        throw new IllegalArgumentException("Unknown compiler engine: " + engine);
    }
  }
}
