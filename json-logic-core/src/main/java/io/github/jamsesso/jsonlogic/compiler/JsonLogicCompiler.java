package io.github.jamsesso.jsonlogic.compiler;

import io.github.jamsesso.jsonlogic.ast.JsonLogicArray;
import io.github.jamsesso.jsonlogic.ast.JsonLogicNode;
import io.github.jamsesso.jsonlogic.ast.JsonLogicObject;
import io.github.jamsesso.jsonlogic.ast.JsonLogicOperation;
import io.github.jamsesso.jsonlogic.ast.JsonLogicVariable;
import io.github.jamsesso.jsonlogic.ast.JsonLogicParseException;
import io.github.jamsesso.jsonlogic.ast.JsonLogicParser;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicEvaluator;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicExpression;
import io.github.jamsesso.jsonlogic.evaluator.expressions.PreEvaluatedArgumentsExpression;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.function.Function;
import java.util.logging.Logger;

/**
 * Turns JSON Logic rules into {@link JsonLogicRule}s, using the best compiler implementation available on the
 * classpath, or the tree-walking interpreter when compilation is disabled or unavailable.
 *
 * <pre>{@code
 * JsonLogicCompiler compiler = JsonLogicCompiler.builder()
 *     .addOperation("greet", args -> "Hello, " + args[0] + "!")
 *     .build();
 * JsonLogicRule<Object> rule = compiler.compile("{\"greet\": [{\"var\": \"name\"}]}", Map.of("name", "Sam"));
 * rule.evaluate(null); // "Hello, Sam!"
 * }</pre>
 *
 * <p>Instances are immutable and thread safe. The operations are fixed when the compiler is built; registering an
 * operation under the name of a built-in one (for example {@code "+"}) replaces the built-in in the interpreter and in
 * the compiled code.
 */
public final class JsonLogicCompiler {
  private static final Logger LOG = Logger.getLogger(JsonLogicCompiler.class.getName());

  private final JsonLogicEvaluator evaluator;
  /** {@code null} when rules are evaluated by the interpreter. */
  private final JsonLogicCompilerImplementation implementation;

  private JsonLogicCompiler(JsonLogicEvaluator evaluator, JsonLogicCompilerImplementation implementation) {
    this.evaluator = evaluator;
    this.implementation = implementation;
  }

  public static Builder builder() {
    return new Builder();
  }

  /** Returns {@code true} if a rule that cannot be compiled fails instead of falling back to the interpreter. */
  public boolean isStrictMode() {
    return implementation != null && implementation.isStrictMode();
  }

  /** Returns {@code true} if rules are compiled, {@code false} if they are evaluated by the interpreter. */
  public boolean isCompilationEnabled() {
    return implementation != null;
  }

  /** Compiles a rule that uses no constants. */
  public JsonLogicRule<Object> compile(String json) throws JsonLogicParseException {
    return compile(json, Collections.emptyMap());
  }

  /**
   * Compiles a rule, binding {@code constants} into it.
   *
   * <p>A constant is read like a data key, with {@code {"var": "name"}}, and shadows a data key of the same name. A
   * dotted key reads inside a constant: {@code {"var": "config.limit"}} reads the {@code limit} entry of the
   * constant {@code config}. Strings, numbers, booleans and {@code null} are inlined into the compiled code; any
   * other value is passed to the rule as is. The parts of the rule that no longer depend on the data are evaluated
   * at compile time, see {@link #parse(String, Map)}. Only {@code var} reads with a literal key are bound, so a dynamic key
   * ({@code {"var": {"cat": [...]}}}) or {@code missing} still look at the data only.
   *
   * @throws JsonLogicParseException if {@code json} is not a valid rule
   * @throws JsonLogicCompilationException if the rule cannot be compiled in strict mode, or a dotted key cannot be
   *     resolved inside its constant
   */
  public JsonLogicRule<Object> compile(String json, Map<String, ?> constants) throws JsonLogicParseException {
    return compile(json, constants, Object.class);
  }

  /**
   * Compiles a rule for data of a given class, see {@link #compile(String, Map)}.
   *
   * <p>The data of the rule is an instance of {@code specialize}, a class with accessor methods instead of a map: a
   * variable {@code xyz} is read with the accessor of the record component {@code xyz}, else, in any other class,
   * with {@code getXyz()} or (for a {@code boolean}) {@code isXyz()}, and a dotted key like {@code address.city} continues with the accessors of the
   * type returned. The compiled code calls these accessors directly. They are resolved when the rule is compiled,
   * from the declared types: the rule cannot name any other method, and nothing is looked up by reflection at run
   * time. No other method is called: the methods of {@code Object} and of JDK classes are never accessors.
   *
   * <p>Everything else is read like the data of any other rule, which means maps and lists only, and is {@code null}
   * (or the default) for any other object: a key with no accessor, the elements of a collection that are not
   * maps, the data of {@code map}/{@code filter} over such elements, and a computed key. A map is still accepted
   * as data and read as usual. Because the interpreter cannot read the accessors, the rule must be compiled, and
   * must not use custom operations or replaced built-ins, which the interpreter evaluates.
   *
   * @throws JsonLogicParseException if {@code json} is not a valid rule
   * @throws JsonLogicCompilationException if compilation is disabled or unavailable, if the rule cannot be compiled
   *     or uses an operation of the interpreter, or a dotted key cannot be resolved inside its constant
   */
  public <X> JsonLogicRule<X> compile(String json, Map<String, ?> constants, Class<X> specialize)
      throws JsonLogicParseException {
    Objects.requireNonNull(specialize, "specialize");
    if (implementation == null && specialize != Object.class) {
      throw new JsonLogicCompilationException(
          "A rule for " + specialize.getName() + " needs a compiler: compilation is disabled or unavailable");
    }
    final JsonLogicNode ast = parse(json, constants);
    if (specialize != Object.class) {
      final String interpreted = findInterpretedOperation(ast);
      if (interpreted != null) {
        // The interpreter cannot read the accessors of the data class, so its operations would see no variables.
        throw new JsonLogicCompilationException("A rule for " + specialize.getName() + " cannot use the operation '"
            + interpreted + "', which is evaluated by the interpreter: " + json);
      }
    }
    final CompiledRule compiledRule = implementation != null
        ? implementation.compile(json, ast, specialize)
        : data -> evaluator.evaluate(ast, data);
    return new JsonLogicRule<>(json, compiledRule);
  }

  /** Returns the name of an operation in {@code node} that is evaluated by the interpreter, or {@code null}. */
  private String findInterpretedOperation(JsonLogicNode node) {
    if (node instanceof JsonLogicOperation) {
      final JsonLogicOperation operation = (JsonLogicOperation) node;
      if (!evaluator.isNative(operation.getOperator())) {
        return operation.getOperator();
      }
      return findInterpretedOperation(operation.getArguments());
    }
    if (node instanceof JsonLogicArray) {
      for (JsonLogicNode element : (JsonLogicArray) node) {
        final String found = findInterpretedOperation(element);
        if (found != null) {
          return found;
        }
      }
    } else if (node instanceof JsonLogicObject) {
      for (JsonLogicNode value : ((JsonLogicObject) node).getEntries().values()) {
        final String found = findInterpretedOperation(value);
        if (found != null) {
          return found;
        }
      }
    } else if (node instanceof JsonLogicVariable) {
      final JsonLogicVariable variable = (JsonLogicVariable) node;
      final String found = findInterpretedOperation(variable.getKey());
      return found != null ? found : findInterpretedOperation(variable.getDefaultValue());
    }
    return null;
  }

  /**
   * Returns the tree that {@link #compile(String, Map)} hands to the compiler implementation: the parsed rule with
   * {@code constants} bound, and every part that does not depend on the data evaluated (constant folding). With
   * {@code {"environment": "prod"}}, {@code {"if": [{"==": [{"var": "environment"}, "prod"]}, "a", "b"]}} becomes
   * the literal {@code "a"}. Built-in operations replaced by a custom one, {@code log} and the {@code missing}
   * operations are never folded.
   *
   * @throws JsonLogicParseException if {@code json} is not a valid rule
   * @throws JsonLogicCompilationException if a dotted key cannot be resolved inside its constant
   */
  public JsonLogicNode parse(String json, Map<String, ?> constants) throws JsonLogicParseException {
    Objects.requireNonNull(constants, "constants");
    return ConstantFolder.fold(ConstantBinder.bind(JsonLogicParser.parse(json), constants), evaluator);
  }

  /**
   * Finds every {@link JsonLogicCompilerProvider} registered on the classpath. Providers that cannot be loaded, for
   * example because they are compiled for a newer JVM, are skipped.
   */
  public static List<JsonLogicCompilerProvider> discoverProviders() {
    List<JsonLogicCompilerProvider> result = new ArrayList<>();
    Iterator<JsonLogicCompilerProvider> it =
        ServiceLoader.load(JsonLogicCompilerProvider.class).iterator();
    while (true) {
      try {
        if (!it.hasNext()) {
          return result;
        }
        result.add(it.next());
      } catch (LinkageError | ServiceConfigurationError e) {
        //
      }
    }
  }

  /** Returns the available provider with the highest priority, if there is any. */
  public static Optional<JsonLogicCompilerProvider> selectProvider(
      List<JsonLogicCompilerProvider> providers) {
    return providers.stream()
        .filter(JsonLogicCompilerProvider::isAvailable)
        .max(Comparator.comparingInt(JsonLogicCompilerProvider::priority));
  }

  /** Configures a {@link JsonLogicCompiler}. A builder can be reused; each {@link #build()} returns a new compiler. */
  public static final class Builder {
    private final List<JsonLogicExpression> operations = new ArrayList<>();
    private final Set<Extension> extensions = EnumSet.noneOf(Extension.class);
    private boolean compilation = true;
    private boolean strict;
    private boolean fallbackEnabled = true;
    private JsonLogicCompilerProvider provider;

    private Builder() {}

    /**
     * Registers an operation. An operation registered under the name of a built-in one replaces it, and of two
     * operations with the same name the one registered last wins.
     *
     * @throws IllegalArgumentException if the operation is named {@code var}, which is handled by the parser
     */
    public Builder addOperation(JsonLogicExpression expression) {
      Objects.requireNonNull(expression, "expression");
      if ("var".equals(expression.key())) {
        throw new IllegalArgumentException("The 'var' operation cannot be replaced");
      }
      operations.add(expression);
      return this;
    }

    /**
     * Enables a built-in {@link Extension}. Operations registered with {@code addOperation} take precedence over
     * the operations of an extension of the same name.
     */
    public Builder enableExtension(Extension extension) {
      extensions.add(Objects.requireNonNull(extension, "extension"));
      return this;
    }

    /** Registers an operation that receives its arguments already evaluated. */
    public Builder addOperation(String name, Function<Object[], Object> function) {
      Objects.requireNonNull(name, "name");
      Objects.requireNonNull(function, "function");
      return addOperation(new PreEvaluatedArgumentsExpression() {
        @Override
        public Object evaluate(List arguments, Object data, String jsonPath) {
          return function.apply(arguments.toArray());
        }

        @Override
        public String key() {
          return name;
        }
      });
    }

    /**
     * Enables (default) or disables compilation. When disabled, or when no compiler implementation is available,
     * rules are evaluated by the tree-walking interpreter.
     */
    public Builder compilation(boolean enabled) {
      this.compilation = enabled;
      return this;
    }

    /**
     * In strict mode a rule that cannot be compiled fails with a {@link JsonLogicCompilationException} instead of
     * being evaluated by the interpreter. Disabled by default.
     */
    public Builder strict(boolean strict) {
      this.strict = strict;
      return this;
    }

    /**
     * Allows (default) the compiled code to hand the parts of a rule it cannot compile natively to the interpreter.
     * Implementations that compile every operation may ignore it.
     */
    public Builder fallbackEnabled(boolean fallbackEnabled) {
      this.fallbackEnabled = fallbackEnabled;
      return this;
    }

    /**
     * Uses {@code provider} instead of the highest priority provider found on the classpath. Its failures are not
     * caught.
     */
    public Builder provider(JsonLogicCompilerProvider provider) {
      this.provider = Objects.requireNonNull(provider, "provider");
      return this;
    }

    public JsonLogicCompiler build() {
      final JsonLogicEvaluator evaluator = JsonLogicEvaluator.withOperations(operations, extensions);
      if (!compilation) {
        return new JsonLogicCompiler(evaluator, null);
      }
      if (provider != null) {
        return new JsonLogicCompiler(evaluator, provider.create(evaluator, strict, fallbackEnabled));
      }
      return new JsonLogicCompiler(evaluator, discoverImplementation(evaluator));
    }

    private JsonLogicCompilerImplementation discoverImplementation(JsonLogicEvaluator evaluator) {
      final String problem;
      final Optional<JsonLogicCompilerProvider> selected = selectProvider(discoverProviders());
      if (selected.isPresent()) {
        try {
          return selected.get().create(evaluator, strict, fallbackEnabled);
        } catch (IllegalStateException e) {
          problem = e.getMessage();
        }
      } else {
        problem = "No JSON Logic compiler implementation is available on the classpath.";
      }
      LOG.warning("Compilation is unavailable. Rules will be evaluated by the interpreter. "
          + "To suppress this warning, disable compilation (" + problem + ')');
      return null;
    }
  }
}
