# json-logic-java

This parser accepts [JsonLogic](http://jsonlogic.com) rules and executes them in Java without Nashorn.

The JsonLogic format is designed to allow you to share rules (logic) between front-end and back-end code (regardless of language difference), even to store logic along with a record in a database.
JsonLogic is documented extensively at [JsonLogic.com](http://jsonlogic.com), including examples of every [supported operation](http://jsonlogic.com/operations.html) and a place to [try out rules in your browser](http://jsonlogic.com/play.html).

## Installation

```xml
<dependency>
  <groupId>io.github.gzsombor</groupId>
  <artifactId>json-logic-java</artifactId>
  <version>1.3.0</version>
</dependency>
```

## Performance

By default, the forked `JsonLogic` compiles each unique rule into a native Java method at first use (via `javax.tools` with the `javac` compiler, or directly as bytecode with the JDK 24 `jep484` compiler), then caches and reuses it - delivering roughly a **2–33× throughput improvement** over the tree-walking interpreter for fully-compiled rules (see [Benchmarks](#benchmarks) below). Rules that contain operators not yet supported by the compiler fall back to the interpreter for that sub-expression, so compilation adds no benefit in those cases. If no compiler is available a warning is logged and the interpreter is used as a fallback. To opt out of compilation entirely, pass `false` to the constructor:

```java
JsonLogic jsonLogic = new JsonLogic(false);
```

## Benchmarks

JMH benchmarks are in `src/jmh`. They compare three execution engines:

| Engine | Module | Description |
|---|---|---|
| `interpreter` | `json-logic-core` | Tree-walking evaluator (`new JsonLogic(false)`) |
| `javac` | `json-logic-java-compiler-javac` | Generates Java source and compiles it with `javax.tools` (runs on JDK 11+) |
| `jep484` | `json-logic-jep484` | Generates bytecode directly with the JDK 24 ClassFile API ([JEP 484](https://openjdk.org/jeps/484)) |

### Prerequisites

- JDK 11 (the default toolchain for the modules) **and** JDK 24 (needed to compile the `jep484` module and the benchmarks, and to run them). Gradle toolchains locate them automatically; if they are installed in a non-standard location, point Gradle at them in a local `gradle.properties`:

  ```properties
  org.gradle.java.installations.paths=/path/to/jdk-11,/path/to/jdk-24
  ```

- A full JDK (not just a JRE) is required for the `javac` engine, since it needs `javax.tools.JavaCompiler` at runtime.

### Running the benchmarks

Each benchmark has an `engine` parameter (`interpreter`, `javac`, `jep484`), so a plain run measures all three engines side by side:

```bash
gradle jmh
```

To run a specific benchmark, pass its name (or a regex/substring) via `jmhArgs`:

```bash
gradle jmh -PjmhArgs="JmhJsonLogicBenchmark"
```

To compare only some engines, restrict the `engine` parameter with JMH's `-p` option:

```bash
# interpreter vs. javac only
gradle jmh -PjmhArgs="JmhJsonLogicBenchmark -p engine=interpreter,javac"

# only the jep484 compiler
gradle jmh -PjmhArgs="JmhJsonLogicBenchmark -p engine=jep484"
```

Any other JMH command-line option can be passed the same way, e.g. a quick (less precise) smoke run with fewer iterations, or JSON output for later comparison:

```bash
gradle jmh -PjmhArgs="JmhJsonLogicBenchmark -wi 1 -i 2 -f 1"
gradle jmh -PjmhArgs="JmhJsonLogicBenchmark -rf json -rff /tmp/results.json"
```

Note that `jmhArgs` is split on whitespace, so it cannot contain quoted arguments with spaces. Run `gradle jmh -PjmhArgs="-h"` to list all JMH options.

For stable numbers, close other CPU-heavy applications and avoid running on a laptop on battery power.

### Compilation cost: `javac` vs. `jep484`

Compiled rules pay a one-time cost on first use. To measure it for both compilers (the interpreter has no compile step), run:

```bash
gradle jmh -PjmhArgs="CompilationBreakEven"
```

This benchmark is parameterized by `ruleShape` (`fiveClauses`, `twentyClauses`, `dispatchMiss`) and `compilerEngine` (`javac`, `jep484`); filter with `-p`, for example `-p compilerEngine=jep484`.

### Reading the results

JMH prints one row per benchmark and `engine` value. The score is throughput in ops/s (higher is better), so the speedup of a compiler over the interpreter is `score(compiler) / score(interpreter)` for the same benchmark method. Compare rows only from the same run on the same machine.

### Results

Throughput on an Intel i9-12950HX, JDK 24.0.2, 1 fork x 3 x 2 s warmup + 3 x 2 s measurement.
Higher is better (ops/s = rule evaluations per second). Speedups are relative to the interpreter.

| Scenario | Interpreter (ops/s) | javac (ops/s) | jep484 (ops/s) | javac speedup | jep484 speedup |
|---|--:|--:|--:|--:|--:|
| Arithmetic | 5,470,877 | 42,655,406 | 62,691,220 | **7.8x** | **11.5x** |
| Dispatch table hit | 5,450,589 | 53,895,526 | 45,551,842 | **9.9x** | **8.4x** |
| Dispatch table miss | 4,131,806 | 52,321,412 | 57,349,044 | **12.7x** | **13.9x** |
| Dynamic `in` check, hit | 6,990,167 | 11,211,125 | 14,021,162 | **1.6x** | **2.0x** |
| Five mixed operations | 1,934,878 | 18,926,295 | 19,683,142 | **9.8x** | **10.2x** |
| FizzBuzz conditional chain | 920,747 | 15,294,645 | 16,796,560 | **16.6x** | **18.2x** |
| Four string comparisons | 3,248,231 | 25,531,081 | 23,548,758 | **7.9x** | **7.2x** |
| In-set check, hit | 6,049,924 | 57,771,193 | 56,771,511 | **9.5x** | **9.4x** |
| In-set check, miss | 5,907,185 | 68,707,865 | 58,291,291 | **11.6x** | **9.9x** |
| Map double | 2,360,153 | 28,559,857 | 29,742,714 | **12.1x** | **12.6x** |
| Reduce count | 1,720,498 | 40,671,935 | 43,066,078 | **23.6x** | **25.0x** |
| Reduce sum | 1,271,763 | 39,206,721 | 41,604,940 | **30.8x** | **32.7x** |
| Repeated var lookup (same key used 3x) | 2,681,209 | 42,666,323 | 49,998,023 | **15.9x** | **18.6x** |
| String concatenation | 4,666,988 | 23,949,656 | 20,115,369 | **5.1x** | **4.3x** |
| Substring | 12,404,115 | 48,995,065 | 53,312,834 | **3.9x** | **4.3x** |
| Three string comparisons | 4,734,935 | 37,016,448 | 41,262,347 | **7.8x** | **8.7x** |
| Twenty-clause AND chain | 775,739 | 3,299,675 | 3,064,507 | **4.3x** | **4.0x** |
| Two string comparisons | 6,168,987 | 47,943,365 | 55,211,507 | **7.8x** | **8.9x** |

Key observations:

- **Both compilers beat the interpreter in every scenario**, by roughly 2x-33x. The interpreter pays a map lookup + virtual dispatch on every operator; the compilers emit direct code.
- **`javac` and `jep484` are on par.** Every scenario, including `map`, `reduce`, dispatch tables and repeated variable lookups, is within about 1.5x between the two compilers, and neither is consistently ahead.
- **Variables are resolved at most once per evaluation.** A `{"var":"x"}` read is cached in a local on first use, so repeated lookups of the same key cost one resolution. The lookup stays lazy, so a variable that is only read in a branch that is not taken is never resolved.
- **`in` against a literal set is compiled** to a single `HashSet.contains` on a set allocated once at class-load time.
- **Complex rules still benefit.** Even a twenty-clause AND chain sees a ~4x improvement.

The numbers vary between runs and machines; use them for relative comparison only.

### Rules for your own data classes

A rule compiled for a data class (`compile(json, constants, Customer.class)`) reads its variables with direct accessor calls instead of looking them up in a map. Each call below evaluates the next of 64 different data objects, so the JIT cannot fold the data into the rule. Throughput in rule evaluations per microsecond, on the same machine and settings as above (`JmhSpecializationBenchmark`):

| Rule, engine | Interpreter on map | Compiled on map | Specialized rule on map | Specialized rule on object | Object vs. compiled map |
|---|--:|--:|--:|--:|--:|
| simple (`age >= 18`), javac | 17.7 | 114.2 | 111.2 | 725.0 | **6x** |
| nested (three variables, one dotted), javac | 4.2 | 11.6 | 11.5 | 517.6 | **45x** |
| simple (`age >= 18`), jep484 | 17.0 | 100.3 | 93.1 | 622.2 | **6x** |
| nested (three variables, one dotted), jep484 | 4.5 | 12.6 | 11.6 | 498.4 | **40x** |

- A specialized rule is **6x-45x faster than the same compiled rule reading a map**, and the gain grows with the number of variables, because a map lookup per variable (and per dotted segment) becomes a getter call.
- A specialized rule that is given a map takes the generic path and runs at the speed of a generic compiled rule, so specializing costs nothing for map data.
- Run it with `gradle jmh -PjmhArgs="JmhSpecializationBenchmark"`.

### Compilation break-even

Compilation is a one-time cost paid on first use of a unique rule, then the compiled function is cached. The break-even estimate is `compile time / (interpreter eval time - compiled eval time)`.

Measured with JMH average-time mode on JDK 24.0.2:

| Scenario | Compiler | Compile time | Interpreter eval | Compiled eval | Break-even |
|---|---|--:|--:|--:|--:|
| Five mixed operations | javac | 13,126 us | 0.329 us | 0.056 us | ~48,085 evals |
| Five mixed operations | jep484 | 109 us | 0.345 us | 0.051 us | ~371 evals |
| Twenty-clause AND chain | javac | 15,728 us | 1.278 us | 0.344 us | ~16,851 evals |
| Twenty-clause AND chain | jep484 | 173 us | 1.337 us | 0.367 us | ~178 evals |
| Dispatch table miss | javac | 13,287 us | 0.230 us | 0.022 us | ~63,855 evals |
| Dispatch table miss | jep484 | 95 us | 0.226 us | 0.016 us | ~453 evals |

The `jep484` compiler generates bytecode directly instead of invoking `javac`, so compiling a rule is ~100x cheaper (about 0.1-0.2 ms vs. 15 ms) and pays off after a few hundred evaluations rather than tens of thousands. With `javac`, compilation pays off for rules evaluated tens of thousands of times; for one-off or rarely executed rules, use `new JsonLogic(false)` to avoid the cold compilation cost.

## Comparison operator compatibility

The numeric comparison operators (`>`, `>=`, `<`, `<=`) follow the official JavaScript JsonLogic implementation more closely for type coercion. In particular, `null` is coerced to `0` for comparisons, and booleans are coerced to `1` or `0`.

Examples:

| Rule | Result |
|---|---:|
| `{">": [1, null]}` | `true` |
| `{">": [null, 1]}` | `false` |
| `{">=": [null, null]}` | `true` |
| `{">": [true, false]}` | `true` |

This is a behavioural change from older json-logic-java releases that treated `null` as non-numeric and returned `false` for comparisons such as `{">": [1, null]}`.

## Examples

The public API for json-logic-java attempts to mimic the public API of the original Javascript implementation as close as possible.
For this reason, the API is loosely typed in many places.
This implementation relies on duck-typing for maps/dictionaries and arrays: if it looks and feels like an array, we treat it like an array.

```java
// Create a new JsonLogic instance. JsonLogic is thread safe.
JsonLogic jsonLogic = new JsonLogic();

// Set up some JSON and some data.
String expression = "{\"*\": [{\"var\": \"x\"}, 2]}";
Map<String, Integer> data = new HashMap<>();
data.put("x", 10);

// Evaluate the result.
double result = (double) jsonLogic.apply(expression, data);
assert result == 20.0;
```

Custom operations are registered on a `JsonLogicCompiler` builder, before the compiler is built:

```java
// Register an operation.
JsonLogicCompiler compiler = JsonLogicCompiler.builder()
    .addOperation("greet", (args) -> "Hello, " + args[0] + "!")
    .build();
JsonLogic jsonLogic = new JsonLogic(compiler);

// Evaluate the result.
String result = (String) jsonLogic.apply("{\"greet\": [\"Sam\"]}", null);
assert "Hello, Sam!".equals(result);
```

An operation registered under the name of a built-in one replaces it, in the interpreter and in the compiled code
alike. For example, this makes `+` concatenate strings:

```java
JsonLogicCompiler compiler = JsonLogicCompiler.builder()
    .addOperation("+", (args) -> String.valueOf(args[0]) + args[1])
    .build();
```

Only `var` cannot be replaced, since the parser handles it. For full control, implement `JsonLogicExpression`, which receives the unevaluated arguments, and register it with `addOperation(JsonLogicExpression)`.

The builder also configures compilation: `compilation(false)` uses the interpreter only, `strict(true)` makes a rule that cannot be compiled fail instead of falling back to the interpreter, and `provider(...)` picks a compiler implementation instead of the highest priority one on the classpath.

### Compiling rules directly

`JsonLogic` compiles and caches each rule string it is given. To manage compiled rules yourself, use the compiler directly; a `JsonLogicRule` is thread safe and can be evaluated any number of times:

```java
JsonLogicRule<Object> rule = compiler.compile("{\">\": [{\"var\": \"score\"}, 10]}");
assert rule.evaluate(Map.of("score", 42)).equals(true);
```

### Constants

Values that are known when the rule is compiled can be bound as constants. A rule reads a constant like a data key, with `var`, and the constant shadows any data key of the same name:

```java
JsonLogicRule<Object> rule = compiler.compile(
    "{\"cat\": [{\"var\": \"greeting\"}, \", \", {\"var\": \"name\"}]}",
    Map.of("greeting", "Hello"));
assert rule.evaluate(Map.of("name", "Sam")).equals("Hello, Sam");
```

Strings, numbers, booleans and `null` are inlined into the compiled code; any other value (a list, a map, any object) is passed to the rule as is. A dotted key reads inside a constant: with the constant `config` set to `Map.of("limit", 5)`, `{"var": "config.limit"}` is `5`. Only `var` reads with a literal key are bound: a computed key (`{"var": {"cat": [...]}}`) and `missing`/`missing_some` still only see the data. Inside the body of a `reduce`, `current` and `accumulator` always refer to the iteration.

The parts of a rule that no longer depend on the data are evaluated at compile time (constant folding). With the constant `environment` set to `"prod"`, `{"if": [{"==": [{"var": "environment"}, "prod"]}, "Hello World", "Hello Testers"]}` compiles to the literal `"Hello World"`. Custom operations, overridden built-ins and `log` are never folded. `compiler.parse(json, constants)` returns the folded rule, so you can inspect it.

### Rules for your own data classes

Rules do not have to run against maps. Compile a rule for a class, and `evaluate` takes an instance of it:

```java
public record Address(String city) {}
public record Customer(String name, int age, Address address) {}

JsonLogicRule<Customer> rule = compiler.compile(
    "{\"if\": [{\">=\": [{\"var\": \"age\"}, 18]}, {\"var\": \"address.city\"}, \"too young\"]}",
    Map.of(),
    Customer.class);
assert rule.evaluate(new Customer("Sam", 30, new Address("Budapest"))).equals("Budapest");
```

A variable `xyz` is read with the accessor of the record component `xyz` (`int xyz()`), else, in any other class,
with `getXyz()` or, for a `boolean`, `isXyz()`. Other public methods are never called, whatever their name. A dotted key continues with the accessors of the value returned, so `address.city` calls
`address()` and then `city()`; a `null` on the way makes the variable `null`. Numbers are read as `double`, like
everywhere else in a rule.

The accessors are resolved when the rule is compiled, from the declared types, and the compiled code calls them
directly. Nothing is looked up by reflection at run time, the class of the data is never inspected, and a rule cannot
name a method: its keys are only matched against the accessors of the declared types. The methods of `Object`
(`getClass`, `hashCode`, `wait`...) are never accessors, and neither is any method declared by a JDK class (also when
inherited by your class), or of maps, collections, arrays and enums. The accessors must be public, on a public class that the compiler's class loader can
see.

Everything the declared types do not resolve is read like the data of any other rule, which reads maps and lists
only: it is `null` for any other object. That includes a key with no accessor (the default of `var` is not applied
either), the objects inside a list (`previous.0.city`), the data of `map`/`filter` over such objects, and a computed
key. A map or list returned by an accessor is read as usual (`attributes.color`). A rule compiled for a class still
accepts a map as data.

A rule for a class must be compiled: with compilation disabled or unavailable, and if the rule cannot be compiled,
`compile` throws a `JsonLogicCompilationException` instead of evaluating the rule by the interpreter. The same goes
for a rule that uses a custom operation or a replaced built-in, which the interpreter evaluates. `missing` and
`missing_some` only look at maps.

There is a `truthy` static method that mimics the truthy-ness rules of Javascript:

```java
assert JsonLogic.truthy(0) == false;
assert JsonLogic.truthy(1) == true;
assert JsonLogic.truthy("") == false;
assert JsonLogic.truthy("Hello world!") == true;

// etc...
```
