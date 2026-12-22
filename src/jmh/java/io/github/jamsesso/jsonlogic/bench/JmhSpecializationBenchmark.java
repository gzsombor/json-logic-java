package io.github.jamsesso.jsonlogic.bench;

import static io.github.jamsesso.jsonlogic.bench.BenchmarkCompilerEngines.builderFor;

import io.github.jamsesso.jsonlogic.compiler.JsonLogicCompiler;
import io.github.jamsesso.jsonlogic.compiler.JsonLogicRule;
import io.github.jamsesso.jsonlogic.JsonLogicException;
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
 * Each call evaluates the next of 64 different data objects. The pool defeats constant folding of the data by the JIT
 * and varies the outcome of the rule.
 *
 * <p>Measures rules compiled for a data class ({@code compile(json, constants, Customer.class)}), whose variables are
 * read by direct accessor calls, against the same rule reading a map, and against the interpreter.
 *
 * <ul>
 *   <li>{@code interpreterMap}: the interpreter on a map, the baseline.
 *   <li>{@code genericMap}: a generic compiled rule on a map.
 *   <li>{@code specializedPojo}: a rule compiled for {@link Customer}, on a {@link Customer}.
 *   <li>{@code specializedMap}: the same rule on a map, which takes the generic path of the specialized rule.
 * </ul>
 */
@State(Scope.Thread)
@Warmup(iterations = 3, time = 2, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 3, time = 2, timeUnit = TimeUnit.SECONDS)
@Fork(1)
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
public class JmhSpecializationBenchmark {

  public record Address(String city) {}

  public record Customer(String name, int age, boolean member, Address address) {}

  private static final String SIMPLE = "{\">=\":[{\"var\":\"age\"},18]}";
  private static final String NESTED =
      "{\"and\":[{\">=\":[{\"var\":\"age\"},18]},{\"==\":[{\"var\":\"address.city\"},\"Budapest\"]},{\"var\":\"member\"}]}";

  @Param({"javac", "jep484"})
  private String engine;

  @Param({"simple", "nested"})
  private String rule;

  private JsonLogicRule<Object> interpreted;
  private JsonLogicRule<Object> generic;
  private JsonLogicRule<Customer> specialized;
  // Every call reads the next element of a pool, so that the JIT cannot fold the data into the compiled rule.
  private static final int POOL = 64;
  private Customer[] customers;
  private Map<String, Object>[] maps;
  private int next;

  @Setup
  @SuppressWarnings("unchecked")
  public void setup() throws JsonLogicException {
    customers = new Customer[POOL];
    maps = new Map[POOL];
    for (int i = 0; i < POOL; i++) {
      final int age = 10 + i % 30;
      final String city = i % 3 == 0 ? "Budapest" : "Vienna";
      customers[i] = new Customer("Sam" + i, age, i % 2 == 0, new Address(city));
      maps[i] = Map.of("name", "Sam" + i, "age", (double) age, "member", i % 2 == 0, "address", Map.of("city", city));
    }
    final String json = "simple".equals(rule) ? SIMPLE : NESTED;
    final JsonLogicCompiler compiler = builderFor(engine).build();
    interpreted = builderFor("interpreter").build().compile(json);
    generic = compiler.compile(json);
    specialized = compiler.compile(json, Map.of(), Customer.class);
  }

  private int index() {
    next = (next + 1) & (POOL - 1);
    return next;
  }

  @Benchmark
  public Object interpreterMap() throws JsonLogicException {
    return interpreted.evaluate(maps[index()]);
  }

  @Benchmark
  public Object genericMap() throws JsonLogicException {
    return generic.evaluate(maps[index()]);
  }

  @Benchmark
  public Object specializedPojo() throws JsonLogicException {
    return specialized.evaluate(customers[index()]);
  }

  @Benchmark
  public Object specializedMap() throws JsonLogicException {
    @SuppressWarnings({"unchecked", "rawtypes"})
    final JsonLogicRule<Object> asObject = (JsonLogicRule) specialized;
    return asObject.evaluate(maps[index()]);
  }
}
