# Migrating to json-logic-java 2.0

Version 2.0 changes how a `JsonLogic` instance is configured. You set everything (custom operations, compilation
options, the compiler implementation) on a `JsonLogicCompiler` builder before anything is built. After that,
nothing can be changed.

If you only call `new JsonLogic()` and `apply(...)`, you don't have to change anything:

```java
JsonLogic jsonLogic = new JsonLogic();
Object result = jsonLogic.apply("{\"*\": [{\"var\": \"x\"}, 2]}", Map.of("x", 10));
```

`new JsonLogic(boolean enableCompilation)`, `new JsonLogic(boolean enableCompilation, boolean strictCompilation)`,
`JsonLogic.truthy(...)`, `isStrictCompilation()` and `isCompilationEnabled()` still work as before.

## At a glance

| 1.x | 2.0 |
|-----|-----|
| `jsonLogic.addOperation(name, function)` | `JsonLogicCompiler.builder().addOperation(name, function)` |
| `jsonLogic.addOperation(expression)` | `JsonLogicCompiler.builder().addOperation(expression)` |
| `JsonLogic.withCompiler(evaluator -> implementation)` | `JsonLogicCompiler.builder().provider(provider)` |
| `new JsonLogicCompiler(evaluator, strict, fallback)` | `JsonLogicCompiler.builder().strict(strict).fallbackEnabled(fallback).build()` |
| `compiler.compile(json, ast)` returning `CompiledRule` | `compiler.compile(json)` returning `JsonLogicRule` |
| `new JsonLogicEvaluator()` | `JsonLogicEvaluator.defaults()` |
| `new JsonLogicEvaluator(expressions)` | `JsonLogicEvaluator.withOperations(expressions)` (see the note below) |
| `evaluator.addOperation(expression)` | removed, pass the operations to `withOperations(...)` |
| — | new: constants, `compiler.compile(json, Map.of("name", value))` |
| — | new: `compiler.parse(json, constants)` returns the constant-folded rule |

## Custom operations

`JsonLogic.addOperation(...)` has been removed. Register operations on the builder, then pass the compiler you
build to `JsonLogic`:

```java
// 1.x
JsonLogic jsonLogic = new JsonLogic();
jsonLogic.addOperation("greet", args -> "Hello, " + args[0] + "!");

// 2.0
JsonLogic jsonLogic = new JsonLogic(JsonLogicCompiler.builder()
    .addOperation("greet", args -> "Hello, " + args[0] + "!")
    .build());
```

`addOperation(JsonLogicExpression)` moved to the builder in the same way.

A `JsonLogic` and a `JsonLogicCompiler` can't be changed once built. In 1.x, calling `addOperation` on a live
instance cleared its rule cache. In 2.0 you build a new compiler and a new `JsonLogic` instead. A builder can be
reused: every `build()` produces an independent compiler from the builder's current settings.

Registering an operation named `var` now throws `IllegalArgumentException`, because `var` is handled by the parser
and can't be replaced. In 1.x the registration was accepted but had no effect.

### Behaviour change: overriding built-in operations

In 1.x, an operation registered under the name of a built-in operation (for example `+` or `==`) was only used by
the interpreter. Compiled rules, which are the default, kept running the built-in logic, so the result depended on
whether a rule happened to be compiled.

In 2.0 the override applies everywhere: in the interpreter and in both compilers, inside `if`/`and`/`or`
conditions, inside the bodies of `map`, `filter`, `reduce` and so on.

```java
JsonLogicCompiler compiler = JsonLogicCompiler.builder()
    .addOperation("+", args -> String.valueOf(args[0]) + args[1])
    .build();
new JsonLogic(compiler).apply("{\"+\": [\"a\", \"b\"]}", null); // "ab", compiled or not
```

If your code registers an operation under a built-in name, check that the new behaviour is what you want.
Operations whose names don't clash with a built-in aren't affected.

## Compilation options

The compilation flags of the `JsonLogic` constructors are also available on the builder, together with options
that used to require constructing a `JsonLogicCompiler` yourself:

```java
JsonLogicCompiler compiler = JsonLogicCompiler.builder()
    .compilation(true)       // false: interpreter only (default: true)
    .strict(false)           // true: a rule that cannot be compiled fails instead of being interpreted (default: false)
    .fallbackEnabled(true)   // allow compiled code to hand unsupported parts to the interpreter (default: true)
    .build();
```

The 1.x behaviour is kept: when no compiler implementation is on the classpath, or none can be loaded, a warning
is logged and rules are interpreted.

### Choosing the compiler implementation

`JsonLogic.withCompiler(Function<JsonLogicEvaluator, JsonLogicCompilerImplementation>)` has been removed. Pass a
`JsonLogicCompilerProvider` to the builder instead. The builder then uses that provider rather than the highest
priority one found on the classpath, and failures to create it are not caught:

```java
// 1.x
JsonLogic jsonLogic = JsonLogic.withCompiler(evaluator -> new JavacJsonLogicCompiler(evaluator, true));

// 2.0
JsonLogic jsonLogic = new JsonLogic(JsonLogicCompiler.builder()
    .provider(new JavacJsonLogicCompilerProvider())
    .strict(true)
    .build());
```

The builder passes the evaluator, holding the registered operations, to
`JsonLogicCompilerProvider.create(evaluator, strict, fallbackEnabled)`, so a custom provider gets the custom
operations automatically.

## Using the compiler directly

`JsonLogicCompiler` is now a standalone entry point. Its public constructors and `compile(String, JsonLogicNode)`
have been removed. Use the builder, and `compile(String)`, which parses the rule itself:

```java
// 1.x
JsonLogicCompiler compiler = new JsonLogicCompiler(new JsonLogicEvaluator(), false);
CompiledRule compiled = compiler.compile(json, JsonLogicParser.parse(json));
Object result = compiled.apply(data);

// 2.0
JsonLogicCompiler compiler = JsonLogicCompiler.builder().build();
JsonLogicRule<Object> rule = compiler.compile(json);
Object result = rule.evaluate(data);
```

How `JsonLogicRule` differs from the old `CompiledRule`:

- It always works. If compilation is disabled or a rule falls back, it delegates to the interpreter. In 1.x you had
  to handle that case yourself.
- The JSON paths of evaluation errors start with `$`, exactly as with `JsonLogic.apply`.
- It is immutable and thread safe, and can be evaluated any number of times.
- `getJson()` returns the rule source. `getCompiledRule()` still gives access to the underlying `CompiledRule`.

`JsonLogic` uses the same compiler and caches one `JsonLogicRule` per rule string. `jsonLogic.getCompiler()`
returns its compiler.

## New: rules for your own data classes

`JsonLogicRule<X>` evaluates data of type `X`. `compile(json)` and `compile(json, constants)` return
`JsonLogicRule<Object>`; `compile(json, constants, Customer.class)` returns a `JsonLogicRule<Customer>` whose
variables are read with the accessors of the class (the components of a record, or `getName()` / `isName()`), called directly by
the compiled code. Accessors are resolved at compile time from the declared types; there is no reflection at run
time, and data of any other type is read as before (maps and lists only). See the README for the details.

## New: constants

Values that are known when a rule is compiled can be bound as constants. A rule reads a constant with `var`, like
a data key, and a constant takes precedence over a data key of the same name:

```java
JsonLogicRule<Object> rule = compiler.compile(
    "{\"in\": [{\"var\": \"role\"}, {\"var\": \"allowedRoles\"}]}",
    Map.of("allowedRoles", List.of("admin", "owner")));

rule.evaluate(Map.of("role", "owner")); // true
```

- Strings, numbers, booleans and `null` are inlined into the compiled code. Any other value (a list, a map or any
  other object) is passed to the rule as is.
- Numbers behave like numbers in rules: `{"var": "limit"}` with the constant `limit = 10` evaluates to `10.0`.
- A dotted key reads inside a constant. With `config = Map.of("limit", 5)`, `{"var": "config.limit"}` is `5.0`. A
  key that can't be resolved inside a constant fails with `JsonLogicCompilationException`.
- Only `var` with a literal key is bound. Computed keys (`{"var": {"cat": [...]}}`), `missing` and `missing_some`
  only see the data.
- Inside a `reduce` body, `current` and `accumulator` always refer to the iteration, never to a constant.

The same rule string can be compiled with different constants. Each call returns an independent `JsonLogicRule`.

### Constant folding

Every rule, with or without constants, is simplified at compile time: operations on literals are evaluated, and
`if`, `and` and `or` drop the branches a literal rules out. `{"if": [{"==": [{"var": "env"}, "prod"]}, "a", "b"]}`
with the constant `env = "prod"` compiles to `"a"`. Use `compiler.parse(json, constants)` to see the folded rule.

The results don't change, but the JSON path of an error refers to the folded rule: `{"if": [false, 1, {"filter": [1]}]}`
now fails at `$.filter` instead of `$.if[2].filter`.

## Low-level API: `JsonLogicEvaluator`

This section only matters if you use the interpreter directly, or implement a compiler provider.

The public constructors and `addOperation` have been removed. An evaluator is created through one of two static
factories and can't be changed afterwards:

```java
JsonLogicEvaluator evaluator = JsonLogicEvaluator.defaults();                    // built-in operations only
JsonLogicEvaluator custom = JsonLogicEvaluator.withOperations(myOp, otherOp);   // built-ins plus these
```

**Note:** `new JsonLogicEvaluator(Collection)` and `new JsonLogicEvaluator(Map)` used to define the *complete* set
of operations, so an empty collection gave an evaluator with no operations at all. `withOperations(...)` always
keeps the built-ins and adds the given operations on top, replacing built-ins of the same name.

The new `evaluator.isOverridden(operator)` tells a compiler implementation that a built-in has been replaced, so
the compiler can call the registered operation instead of emitting its native code.
