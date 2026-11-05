package io.github.jamsesso.jsonlogic.bench;

import static io.github.jamsesso.jsonlogic.bench.BenchmarkCompilerEngines.builderFor;

import io.github.jamsesso.jsonlogic.JsonLogic;
import io.github.jamsesso.jsonlogic.JsonLogicException;
import io.github.jamsesso.jsonlogic.compiler.Extension;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Compares the built-in {@code starts_with} and {@code ends_with} extensions, which the compilers turn into native
 * code, with custom operations of the same behaviour, which the compiled code hands to the interpreter.
 */
@State(Scope.Thread)
@Warmup(iterations = 3, time = 2, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 3, time = 2, timeUnit = TimeUnit.SECONDS)
@Fork(1)
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
public class JmhExtensionBenchmark {

  @Param({"interpreter", "javac", "jep484"})
  private String engine;

  private JsonLogic extension;
  private JsonLogic customOperation;

  private final String single = "{\"starts_with\":[{\"var\":\"url\"},\"https://\"]}";
  private final String both =
      "{\"and\":[{\"starts_with\":[{\"var\":\"url\"},\"https://\"]},{\"ends_with\":[{\"var\":\"url\"},\".json\"]}]}";
  private final Map<String, Object> hit = Map.of("url", "https://example.com/data.json");
  private final Map<String, Object> miss = Map.of("url", "ftp://example.com/data.json");

  @Setup
  public void setup() {
    extension = new JsonLogic(builderFor(engine)
        .enableExtension(Extension.STARTS_WITH)
        .enableExtension(Extension.ENDS_WITH)
        .build());
    customOperation = new JsonLogic(builderFor(engine)
        .addOperation("starts_with", args ->
            args.length == 2 && args[0] instanceof String && args[1] instanceof String
                ? (Object) ((String) args[0]).startsWith((String) args[1])
                : null)
        .addOperation("ends_with", args ->
            args.length == 2 && args[0] instanceof String && args[1] instanceof String
                ? (Object) ((String) args[0]).endsWith((String) args[1])
                : null)
        .build());
  }

  @Benchmark
  public Object singleExtension() throws JsonLogicException {
    return extension.apply(single, hit);
  }

  @Benchmark
  public Object singleCustomOperation() throws JsonLogicException {
    return customOperation.apply(single, hit);
  }

  @Benchmark
  public Object bothHitExtension() throws JsonLogicException {
    return extension.apply(both, hit);
  }

  @Benchmark
  public Object bothHitCustomOperation() throws JsonLogicException {
    return customOperation.apply(both, hit);
  }

  @Benchmark
  public Object bothMissExtension() throws JsonLogicException {
    return extension.apply(both, miss);
  }

  @Benchmark
  public Object bothMissCustomOperation() throws JsonLogicException {
    return customOperation.apply(both, miss);
  }
}
