package io.github.jamsesso.jsonlogic;

import io.github.jamsesso.jsonlogic.compiler.JavacJsonLogicCompilerProvider;
import io.github.jamsesso.jsonlogic.compiler.JsonLogicCompiler;
import io.github.jamsesso.jsonlogic.compiler.classfile.ClassFileJsonLogicCompilerProvider;
import java.util.stream.Stream;

public final class JsonLogicTestEngines {
  private static final String INTERPRETER = "interpreter";
  private static final String JAVAC = "javac";
  private static final String JEP484 = "jep484";

  private JsonLogicTestEngines() {}

  public static Stream<Object[]> engines() {
    return Stream.of(
        new Object[]{INTERPRETER, interpreter()},
        new Object[]{JAVAC, javac()},
        new Object[]{JEP484, jep484()});
  }

  /** One unbuilt compiler configuration per engine, for tests that register their own operations. */
  public static Stream<Object[]> builders() {
    return Stream.of(
        new Object[]{INTERPRETER, builder(INTERPRETER)},
        new Object[]{JAVAC, builder(JAVAC)},
        new Object[]{JEP484, builder(JEP484)});
  }

  public static JsonLogic interpreter() {
    return new JsonLogic(builder(INTERPRETER).build());
  }

  public static JsonLogic compiled() {
    return javac();
  }

  public static JsonLogic javac() {
    return new JsonLogic(builder(JAVAC).build());
  }

  public static JsonLogic jep484() {
    return new JsonLogic(builder(JEP484).build());
  }

  /** Compilers are strict, and jep484 may not fall back, so a rule that is not compiled fails the test. */
  public static JsonLogicCompiler.Builder builder(String engine) {
    switch (engine) {
      case INTERPRETER:
        return JsonLogicCompiler.builder().compilation(false);
      case JAVAC:
        return JsonLogicCompiler.builder().provider(new JavacJsonLogicCompilerProvider()).strict(true);
      case JEP484:
        return JsonLogicCompiler.builder()
            .provider(new ClassFileJsonLogicCompilerProvider())
            .strict(true)
            .fallbackEnabled(false);
      default:
        throw new IllegalArgumentException("Unknown engine: " + engine);
    }
  }
}
