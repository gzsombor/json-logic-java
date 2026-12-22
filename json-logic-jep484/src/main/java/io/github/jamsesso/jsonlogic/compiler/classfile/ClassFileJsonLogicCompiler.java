package io.github.jamsesso.jsonlogic.compiler.classfile;

import static java.lang.constant.ConstantDescs.CD_Object;
import static java.lang.constant.ConstantDescs.CD_String;
import static java.lang.constant.ConstantDescs.CD_boolean;
import static java.lang.constant.ConstantDescs.CD_void;
import static java.lang.constant.ConstantDescs.INIT_NAME;
import static java.lang.constant.ConstantDescs.MTD_void;
import static java.lang.constant.ConstantDescs.ofCallsiteBootstrap;

import io.github.jamsesso.jsonlogic.JsonLogic;
import io.github.jamsesso.jsonlogic.ast.JsonLogicArray;
import io.github.jamsesso.jsonlogic.ast.JsonLogicBoolean;
import io.github.jamsesso.jsonlogic.ast.JsonLogicConstant;
import io.github.jamsesso.jsonlogic.ast.JsonLogicNode;
import io.github.jamsesso.jsonlogic.ast.JsonLogicNull;
import io.github.jamsesso.jsonlogic.ast.JsonLogicNumber;
import io.github.jamsesso.jsonlogic.ast.JsonLogicObject;
import io.github.jamsesso.jsonlogic.ast.JsonLogicOperation;
import io.github.jamsesso.jsonlogic.ast.JsonLogicString;
import io.github.jamsesso.jsonlogic.ast.JsonLogicVariable;
import io.github.jamsesso.jsonlogic.compiler.CompiledRule;
import io.github.jamsesso.jsonlogic.compiler.JsonLogicCompilationException;
import io.github.jamsesso.jsonlogic.compiler.JsonLogicCompilerImplementation;
import io.github.jamsesso.jsonlogic.compiler.RuleHelpers;
import io.github.jamsesso.jsonlogic.compiler.VariablePath;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicEvaluationException;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicEvaluator;
import io.github.jamsesso.jsonlogic.utils.ArrayLike;
import io.github.jamsesso.jsonlogic.utils.MapHelpers;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassBuilder;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.Label;
import java.lang.classfile.attribute.ExceptionsAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.DynamicCallSiteDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.Constructor;
import java.lang.invoke.MethodType;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Iterator;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class ClassFileJsonLogicCompiler implements JsonLogicCompilerImplementation {
  private static final Logger LOG = Logger.getLogger(ClassFileJsonLogicCompiler.class.getName());
  static final String GENERATED_PACKAGE = "io.github.jamsesso.jsonlogic.compiler.classfile.gen";
  private static final ClassDesc CD_CALL_SITE = ClassDesc.of("java.lang.invoke.CallSite");
  private static final ClassDesc CD_BOOLEAN = ClassDesc.of(Boolean.class.getName());
  private static final ClassDesc CD_ARRAY_LIST = ClassDesc.of(ArrayList.class.getName());
  private static final ClassDesc CD_COMPILED_RULE = ClassDesc.of(CompiledRule.class.getName());
  private static final ClassDesc CD_DOUBLE = ClassDesc.of(Double.class.getName());
  private static final ClassDesc CD_ARRAY_LIKE = ClassDesc.of(ArrayLike.class.getName());
  private static final ClassDesc CD_EVALUATION_EXCEPTION = ClassDesc.of(JsonLogicEvaluationException.class.getName());
  private static final ClassDesc CD_JSON_LOGIC = ClassDesc.of(JsonLogic.class.getName());
  private static final ClassDesc CD_JSON_LOGIC_EVALUATOR = ClassDesc.of(JsonLogicEvaluator.class.getName());
  private static final ClassDesc CD_JSON_LOGIC_NODE = ClassDesc.of(JsonLogicNode.class.getName());
  private static final ClassDesc CD_JSON_LOGIC_OPERATION = ClassDesc.of(JsonLogicOperation.class.getName());
  private static final ClassDesc CD_ITERATOR = ClassDesc.of(Iterator.class.getName());
  private static final ClassDesc CD_HASH_SET = ClassDesc.of(HashSet.class.getName());
  private static final ClassDesc CD_LINKED_HASH_MAP = ClassDesc.of(LinkedHashMap.class.getName());
  private static final ClassDesc CD_LIST = ClassDesc.of(List.class.getName());
  private static final ClassDesc CD_MAP = ClassDesc.of(Map.class.getName());
  private static final ClassDesc CD_MAP_HELPERS = ClassDesc.of(MapHelpers.class.getName());
  private static final ClassDesc CD_RULE_HELPERS = ClassDesc.of(RuleHelpers.class.getName());
  private static final ClassDesc CD_SET = ClassDesc.of(Set.class.getName());
  private static final ClassDesc CD_STRING_CONCAT_FACTORY = ClassDesc.of("java.lang.invoke.StringConcatFactory");
    private static final ClassDesc CD_OBJECT_ARRAY = CD_Object.arrayType();
  /** Dispatch name of an operation that is evaluated by the fallback interpreter; matches no built-in. */
  private static final String INTERPRETED_OPERATOR = "";

  private final JsonLogicEvaluator fallbackEvaluator;
  private final boolean fallbackEnabled;
  private final boolean strictMode;
  private ClassDesc currentGeneratedClass;
  private String currentPath;
  private Map<String, BodyMethod> bodyMethodsByPath;
  private Map<String, StaticSetField> staticSetFieldsByKey;
  // Index of each constant node in the generated class's 'constants' array.
  private Map<JsonLogicConstant, Integer> constantIndexes;
  private int nextLocalSlot;
  // Local variable slots of 'accumulator' and 'current' while a reduce body method is being emitted, else null.
  private Map<String, Integer> reduceVariableSlots;
  // Per generated method: variable key -> {value slot, resolved-flag slot} for variables read more than once.
  private Map<String, int[]> variableCacheSlots;
  private static final int NO_RESOLVED_FLAG = -1;
  // The class of the data the rule is specialized for; Object for a rule that reads maps.
  private Class<?> dataType = Object.class;
  // True while the method being emitted holds the rule's own data in local slot 1 (not an element of a collection).
  private boolean rootData;
  // Variable key -> reader method of the generated class that reads it with accessor calls; null if there is none.
  private Map<String, VariableReader> variableReaders;

  public ClassFileJsonLogicCompiler(JsonLogicEvaluator fallbackEvaluator, boolean strictMode) {
    this(fallbackEvaluator, strictMode, true);
  }

  public ClassFileJsonLogicCompiler(
      JsonLogicEvaluator fallbackEvaluator, boolean strictMode, boolean fallbackEnabled) {
    this.fallbackEvaluator = fallbackEvaluator;
    this.strictMode = strictMode;
    this.fallbackEnabled = fallbackEnabled;
  }

  @Override
  public boolean isStrictMode() {
    return strictMode;
  }

  @Override
  public CompiledRule compile(String ruleJson, JsonLogicNode ast) throws JsonLogicCompilationException {
    return compile(ruleJson, ast, Object.class);
  }

  @Override
  public CompiledRule compile(String ruleJson, JsonLogicNode ast, Class<?> dataType)
      throws JsonLogicCompilationException {
    final boolean specialized = dataType != Object.class;
    if (!fallbackEnabled && !isSupported(ast)) {
      throw new JsonLogicCompilationException(
          "JEP 484 compiler does not yet support rule without fallback: " + ruleJson);
    }
    final String className = classNameFor(ruleJson);
    final String qualifiedName = GENERATED_PACKAGE + "." + className;
    final ClassDesc generatedClass = ClassDesc.of(GENERATED_PACKAGE, className);

    try {
      final byte[] classBytes = generateClass(generatedClass, ast, dataType);
      final var loader = new ByteArrayClassLoader(
          Thread.currentThread().getContextClassLoader(), Map.of(qualifiedName, classBytes));
      final Class<?> clazz = loader.loadClass(qualifiedName);
      final Constructor<?> constructor = clazz.getConstructor(
          JsonLogicEvaluator.class, JsonLogicNode.class, String.class, Object[].class);
      final Object[] constants = collectConstants(ast).stream().map(JsonLogicConstant::getValue).toArray();
      return (CompiledRule) constructor.newInstance(fallbackEvaluator, ast, ruleJson, constants);
    } catch (InvocationTargetException e) {
      return handleFailure(ruleJson, ast, e.getCause(), specialized);
    } catch (Exception e) {
      return handleFailure(ruleJson, ast, e, specialized);
    }
  }

  /** Returns generated Class-File API class bytes keyed by binary class name for inspection tooling. */
  public Map<String, byte[]> generateClassBytes(String ruleJson, JsonLogicNode ast) {
    return generateClassBytes(ruleJson, ast, Object.class);
  }

  /** Like {@link #generateClassBytes(String, JsonLogicNode)}, for a rule specialized for {@code dataType}. */
  public Map<String, byte[]> generateClassBytes(String ruleJson, JsonLogicNode ast, Class<?> dataType) {
    final String className = classNameFor(ruleJson);
    final String qualifiedName = GENERATED_PACKAGE + "." + className;
    final ClassDesc generatedClass = ClassDesc.of(GENERATED_PACKAGE, className);
    return Map.of(qualifiedName, generateClass(generatedClass, ast, dataType));
  }

  synchronized byte[] generateClass(ClassDesc generatedClass, JsonLogicNode ast) {
    return generateClass(generatedClass, ast, Object.class);
  }

  // Code generation keeps its state in fields, so compilations of different rules must not overlap.
  synchronized byte[] generateClass(ClassDesc generatedClass, JsonLogicNode ast, Class<?> dataType) {
    this.dataType = dataType;
    variableReaders = new LinkedHashMap<>();
    final List<BodyMethod> bodyMethods = collectBodyMethods(ast);
    final List<StaticSetField> staticSetFields = collectStaticSetFields(ast);
    constantIndexes = new IdentityHashMap<>();
    for (JsonLogicConstant constant : collectConstants(ast)) {
      constantIndexes.put(constant, constantIndexes.size());
    }
    bodyMethodsByPath = new HashMap<>();
    for (BodyMethod bodyMethod : bodyMethods) {
      bodyMethodsByPath.put(bodyMethod.path, bodyMethod);
    }
    staticSetFieldsByKey = new HashMap<>();
    for (StaticSetField staticSetField : staticSetFields) {
      staticSetFieldsByKey.put(staticSetField.key, staticSetField);
    }
    return ClassFile.of().build(generatedClass, classBuilder -> {
      classBuilder
          .withFlags(Modifier.PUBLIC | Modifier.FINAL)
          .withInterfaceSymbols(CD_COMPILED_RULE)
          .withField("fallback", CD_JSON_LOGIC_EVALUATOR, Modifier.PRIVATE | Modifier.FINAL)
          .withField("ast", CD_JSON_LOGIC_NODE, Modifier.PRIVATE | Modifier.FINAL)
          .withField("ruleJson", CD_String, Modifier.PRIVATE | Modifier.FINAL)
          .withField("constants", CD_OBJECT_ARRAY, Modifier.PRIVATE | Modifier.FINAL)
          .withMethodBody(
            INIT_NAME,
            MethodTypeDesc.of(CD_void, CD_JSON_LOGIC_EVALUATOR, CD_JSON_LOGIC_NODE, CD_String, CD_OBJECT_ARRAY),
            Modifier.PUBLIC,
            codeBuilder -> codeBuilder
                .aload(0)
                .invokespecial(CD_Object, INIT_NAME, MTD_void)
                .aload(0)
                .aload(1)
                .putfield(generatedClass, "fallback", CD_JSON_LOGIC_EVALUATOR)
                .aload(0)
                .aload(2)
                .putfield(generatedClass, "ast", CD_JSON_LOGIC_NODE)
                .aload(0)
                .aload(3)
                .putfield(generatedClass, "ruleJson", CD_String)
                .aload(0)
                .aload(4)
                .putfield(generatedClass, "constants", CD_OBJECT_ARRAY)
                .return_())
          .withMethod(
            "apply",
            MethodTypeDesc.of(CD_Object, CD_Object),
            Modifier.PUBLIC,
            methodBuilder -> methodBuilder
                .with(ExceptionsAttribute.ofSymbols(CD_EVALUATION_EXCEPTION))
                .withCode(codeBuilder -> emitApplyBody(codeBuilder, generatedClass, ast)))
          .withMethodBody(
            "toString",
            MethodTypeDesc.of(CD_String),
            Modifier.PUBLIC,
            codeBuilder -> codeBuilder
                .aload(0)
                .getfield(generatedClass, "ruleJson", CD_String)
                .invokedynamic(DynamicCallSiteDesc.of(
                    ofCallsiteBootstrap(
                        CD_STRING_CONCAT_FACTORY,
                        "makeConcatWithConstants",
                        CD_CALL_SITE,
                        CD_String),
                    "makeConcatWithConstants",
                    MethodTypeDesc.of(CD_String, CD_String),
                    "CompiledRule(\u0001)"))
                .areturn());
      for (StaticSetField staticSetField : staticSetFields) {
        classBuilder.withField(staticSetField.name, CD_SET, Modifier.PRIVATE | Modifier.STATIC | Modifier.FINAL);
      }
      if (!staticSetFields.isEmpty()) {
        emitStaticInitializer(classBuilder, generatedClass, staticSetFields);
      }
      for (BodyMethod bodyMethod : bodyMethods) {
        emitBodyMethod(classBuilder, generatedClass, bodyMethod);
      }
      // The code of the methods above has been emitted by now, so every reader they call is known.
      for (Map.Entry<String, VariableReader> reader : variableReaders.entrySet()) {
        if (reader.getValue() != null) {
          emitVariableReader(classBuilder, reader.getKey(), reader.getValue());
        }
      }
    });
  }

  private void emitStaticInitializer(
      ClassBuilder classBuilder, ClassDesc generatedClass, List<StaticSetField> staticSetFields) {
    classBuilder.withMethodBody("<clinit>", MTD_void, Modifier.STATIC, codeBuilder -> {
      for (StaticSetField staticSetField : staticSetFields) {
        codeBuilder
            .new_(CD_HASH_SET)
            .dup()
            .invokespecial(CD_HASH_SET, INIT_NAME, MTD_void)
            .putstatic(generatedClass, staticSetField.name, CD_SET);
        for (JsonLogicNode element : staticSetField.elements) {
          codeBuilder.getstatic(generatedClass, staticSetField.name, CD_SET);
          emitPrimitiveLiteral(codeBuilder, element);
          codeBuilder.invokeinterface(CD_SET, "add", MethodTypeDesc.of(CD_boolean, CD_Object)).pop();
        }
      }
      codeBuilder.return_();
    });
  }

  private void emitPrimitiveLiteral(CodeBuilder codeBuilder, JsonLogicNode node) {
    if (node instanceof JsonLogicNull) {
      codeBuilder.aconst_null();
      return;
    }
    if (node instanceof JsonLogicBoolean) {
      final JsonLogicBoolean bool = (JsonLogicBoolean) node;
      codeBuilder.getstatic(CD_BOOLEAN, bool.getValue() ? "TRUE" : "FALSE", CD_BOOLEAN);
      return;
    }
    if (node instanceof JsonLogicNumber) {
      final JsonLogicNumber number = (JsonLogicNumber) node;
      codeBuilder
          .ldc(number.getValue())
          .invokestatic(CD_DOUBLE, "valueOf", MethodTypeDesc.of(CD_DOUBLE, ClassDesc.ofDescriptor("D")));
      return;
    }
    final JsonLogicString string = (JsonLogicString) node;
    codeBuilder.ldc(string.getValue());
  }

  private void emitApplyBody(CodeBuilder codeBuilder, ClassDesc generatedClass, JsonLogicNode ast) {
    currentGeneratedClass = generatedClass;
    currentPath = "";
    nextLocalSlot = 2;
    rootData = true;
    if (isSupported(ast)) {
      prepareVariableCache(codeBuilder, ast);
    }
    if (emitSupportedNode(codeBuilder, ast)) {
      codeBuilder.areturn();
      return;
    }

    if (!fallbackEnabled) {
      throw new IllegalStateException("Unsupported JEP 484 node reached code generation");
    }

    codeBuilder
        .aload(0)
        .getfield(generatedClass, "fallback", CD_JSON_LOGIC_EVALUATOR)
        .aload(0)
        .getfield(generatedClass, "ast", CD_JSON_LOGIC_NODE)
        .aload(1)
        .invokevirtual(
            CD_JSON_LOGIC_EVALUATOR,
            "evaluate",
            MethodTypeDesc.of(CD_Object, CD_JSON_LOGIC_NODE, CD_Object))
        .areturn();
  }

  private void emitBodyMethod(ClassBuilder classBuilder, ClassDesc generatedClass, BodyMethod bodyMethod) {
    final MethodTypeDesc desc = bodyMethod.reduce
        ? MethodTypeDesc.of(CD_Object, CD_Object, CD_Object, CD_Object)
        : bodyMethod.predicate
            ? MethodTypeDesc.of(CD_boolean, CD_Object)
            : MethodTypeDesc.of(CD_Object, CD_Object);
    classBuilder.withMethod(
        bodyMethod.name,
        desc,
        Modifier.PRIVATE | Modifier.FINAL,
        methodBuilder -> methodBuilder
            .with(ExceptionsAttribute.ofSymbols(CD_EVALUATION_EXCEPTION))
            .withCode(codeBuilder -> {
              currentGeneratedClass = generatedClass;
              currentPath = bodyMethod.path;
              nextLocalSlot = bodyMethod.reduce ? 4 : 2;
              rootData = bodyMethod.reduce;
              if (bodyMethod.reduce) {
                // (this, data, accumulator, current): data is the rule's own data, not a per-iteration context map.
                reduceVariableSlots = Map.of("accumulator", 2, "current", 3);
              }
              try {
                prepareVariableCache(codeBuilder, bodyMethod.node);
                if (bodyMethod.predicate) {
                  if (!emitPrimitiveBoolean(codeBuilder, bodyMethod.node, "")) {
                    emitRequiredNode(codeBuilder, bodyMethod.node);
                    codeBuilder.invokestatic(CD_JSON_LOGIC, "truthy", MethodTypeDesc.of(CD_boolean, CD_Object));
                  }
                  codeBuilder.ireturn();
                } else {
                  emitRequiredNode(codeBuilder, bodyMethod.node);
                  codeBuilder.areturn();
                }
              } finally {
                reduceVariableSlots = null;
                variableCacheSlots = null;
              }
            }));
  }

  private List<BodyMethod> collectBodyMethods(JsonLogicNode ast) {
    final List<BodyMethod> bodyMethods = new ArrayList<>();
    collectBodyMethods(ast, "", bodyMethods);
    return bodyMethods;
  }

  private void collectBodyMethods(JsonLogicNode node, String path, List<BodyMethod> bodyMethods) {
    if (node instanceof JsonLogicOperation) {
      final JsonLogicOperation operation = (JsonLogicOperation) node;
      final JsonLogicArray args = operation.getArguments();
      final String operator = operation.getOperator();
      final String dispatched = operatorOf(operation);
      if (("some".equals(dispatched) || "none".equals(dispatched) || "filter".equals(dispatched) || "all".equals(dispatched))
          && args.size() == 2) {
        final long filterCount = bodyMethods.stream().filter(b -> b.predicate).count();
        bodyMethods.add(new BodyMethod("filter$" + filterCount, path + "." + operator + "[1]", args.get(1), true));
      } else if ("map".equals(dispatched) && args.size() == 2 && isSupported(args.get(1))) {
        final long mapCount = bodyMethods.stream().filter(b -> !b.predicate && !b.reduce).count();
        bodyMethods.add(new BodyMethod("collectionBody$" + mapCount, path + ".map[1]", args.get(1), false));
      } else if ("reduce".equals(dispatched) && args.size() == 3 && allSupported(args) && isInlinableReduceBody(args.get(1))) {
        final long reduceCount = bodyMethods.stream().filter(b -> b.reduce).count();
        bodyMethods.add(new BodyMethod("reduceBody$" + reduceCount, path + ".reduce[1]", args.get(1), false, true));
      }
      for (int i = 0; i < args.size(); i++) {
        collectBodyMethods(args.get(i), path + "." + operator + "[" + i + "]", bodyMethods);
      }
      return;
    }
    if (node instanceof JsonLogicArray) {
      final JsonLogicArray array = (JsonLogicArray) node;
      for (int i = 0; i < array.size(); i++) {
        collectBodyMethods(array.get(i), path + "[" + i + "]", bodyMethods);
      }
      return;
    }
    if (node instanceof JsonLogicObject) {
      final JsonLogicObject object = (JsonLogicObject) node;
      for (JsonLogicNode value : object.getEntries().values()) {
        collectBodyMethods(value, path, bodyMethods);
      }
    }
  }

  /** Returns the constant nodes of {@code ast} in a fixed order, which is the order of the 'constants' array. */
  private static List<JsonLogicConstant> collectConstants(JsonLogicNode ast) {
    final List<JsonLogicConstant> constants = new ArrayList<>();
    collectConstants(ast, constants);
    return constants;
  }

  private static void collectConstants(JsonLogicNode node, List<JsonLogicConstant> constants) {
    if (node instanceof JsonLogicConstant) {
      constants.add((JsonLogicConstant) node);
    } else if (node instanceof JsonLogicOperation) {
      collectConstants(((JsonLogicOperation) node).getArguments(), constants);
    } else if (node instanceof JsonLogicArray) {
      for (JsonLogicNode element : (JsonLogicArray) node) {
        collectConstants(element, constants);
      }
    } else if (node instanceof JsonLogicObject) {
      for (JsonLogicNode value : ((JsonLogicObject) node).getEntries().values()) {
        collectConstants(value, constants);
      }
    } else if (node instanceof JsonLogicVariable) {
      collectConstants(((JsonLogicVariable) node).getKey(), constants);
      collectConstants(((JsonLogicVariable) node).getDefaultValue(), constants);
    }
  }

  private List<StaticSetField> collectStaticSetFields(JsonLogicNode ast) {
    final Map<String, StaticSetField> fieldsByKey = new LinkedHashMap<>();
    collectStaticSetFields(ast, fieldsByKey);
    return new ArrayList<>(fieldsByKey.values());
  }

  private void collectStaticSetFields(JsonLogicNode node, Map<String, StaticSetField> fieldsByKey) {
    if (node instanceof JsonLogicOperation) {
      final JsonLogicOperation operation = (JsonLogicOperation) node;
      final JsonLogicArray args = operation.getArguments();
      if ("in".equals(operatorOf(operation)) && args.size() == 2 && isPrimitiveLiteralArray(args.get(1))) {
        final JsonLogicArray haystack = (JsonLogicArray) args.get(1);
        final String key = staticSetKey(haystack);
        if (!fieldsByKey.containsKey(key)) {
          fieldsByKey.put(key, new StaticSetField("SET$" + fieldsByKey.size(), key, haystack));
        }
      }
      for (JsonLogicNode arg : args) {
        collectStaticSetFields(arg, fieldsByKey);
      }
      return;
    }
    if (node instanceof JsonLogicArray) {
      for (JsonLogicNode element : (JsonLogicArray) node) {
        collectStaticSetFields(element, fieldsByKey);
      }
      return;
    }
    if (node instanceof JsonLogicObject) {
      final JsonLogicObject object = (JsonLogicObject) node;
      for (JsonLogicNode value : object.getEntries().values()) {
        collectStaticSetFields(value, fieldsByKey);
      }
    }
  }

  private static boolean isPrimitiveLiteralArray(JsonLogicNode node) {
    if (!(node instanceof JsonLogicArray)) {
      return false;
    }
    for (JsonLogicNode element : (JsonLogicArray) node) {
      if (!(element instanceof JsonLogicNull
          || element instanceof JsonLogicBoolean
          || element instanceof JsonLogicNumber
          || element instanceof JsonLogicString)) {
        return false;
      }
    }
    return true;
  }

  private static String staticSetKey(JsonLogicArray haystack) {
    final StringBuilder key = new StringBuilder();
    for (JsonLogicNode element : haystack) {
      if (key.length() > 0) {
        key.append('|');
      }
      if (element instanceof JsonLogicNull) {
        key.append("null:");
      } else if (element instanceof JsonLogicBoolean) {
        key.append("boolean:").append(((JsonLogicBoolean) element).getValue());
      } else if (element instanceof JsonLogicNumber) {
        key.append("number:").append(((JsonLogicNumber) element).getValue());
      } else {
        key.append("string:").append(((JsonLogicString) element).getValue());
      }
    }
    return key.toString();
  }

  private boolean emitSupportedNode(CodeBuilder codeBuilder, JsonLogicNode ast) {
    if (ast instanceof JsonLogicNull) {
      codeBuilder.aconst_null();
      return true;
    }
    if (ast instanceof JsonLogicBoolean) {
      final JsonLogicBoolean bool = (JsonLogicBoolean) ast;
      codeBuilder.getstatic(CD_BOOLEAN, bool.getValue() ? "TRUE" : "FALSE", CD_BOOLEAN);
      return true;
    }
    if (ast instanceof JsonLogicNumber) {
      final JsonLogicNumber number = (JsonLogicNumber) ast;
      codeBuilder
          .ldc(number.getValue())
          .invokestatic(CD_DOUBLE, "valueOf", MethodTypeDesc.of(CD_DOUBLE, ClassDesc.ofDescriptor("D")));
      return true;
    }
    if (ast instanceof JsonLogicString) {
      final JsonLogicString string = (JsonLogicString) ast;
      codeBuilder.ldc(string.getValue());
      return true;
    }
    if (ast instanceof JsonLogicArray) {
      return emitArray(codeBuilder, (JsonLogicArray) ast);
    }
    if (ast instanceof JsonLogicObject) {
      return emitObject(codeBuilder, (JsonLogicObject) ast);
    }
    if (ast instanceof JsonLogicVariable) {
      return emitVariable(codeBuilder, (JsonLogicVariable) ast);
    }
    if (ast instanceof JsonLogicOperation) {
      return emitOperation(codeBuilder, (JsonLogicOperation) ast);
    }
    if (ast instanceof JsonLogicConstant) {
      codeBuilder
          .aload(0)
          .getfield(currentGeneratedClass, "constants", CD_OBJECT_ARRAY)
          .ldc(constantIndexes.get(ast))
          .aaload();
      return true;
    }
    return false;
  }

  private static final Set<String> FLOW_OPERATORS = Set.of("if", "?:", "and", "or");
  private static final Set<String> COLLECTION_OPERATORS = Set.of("map", "filter", "all", "some", "none", "reduce");
  private static final Set<String> BUILTIN_OPERATORS = Stream.of(
          FLOW_OPERATORS.stream(), COLLECTION_OPERATORS.stream(), Stream.of(
              "==", "!=", "===", "!==", "!", "!!", ">", ">=", "<", "<=", "+", "*", "-", "/", "%", "min", "max",
              "cat", "substr", "in", "missing", "missing_some", "merge", "log"))
      .flatMap(stream -> stream)
      .collect(Collectors.toUnmodifiableSet());

  /**
   * Allocates a cache local for every variable that the current method reads more than once, so repeated lookups
   * of the same key resolve the data only once per evaluation.
   *
   * <p>A variable whose first read happens before any conditionally evaluated operand is always evaluated, so it
   * is resolved right here in the method prologue. Any other variable gets a "resolved" flag and is resolved on its
   * first read, so a lookup that is only reached in a branch that is not taken never runs (and cannot fail).
   */
  private void prepareVariableCache(CodeBuilder codeBuilder, JsonLogicNode root) {
    final Map<String, Integer> counts = new LinkedHashMap<>();
    final Set<String> alwaysEvaluated = new HashSet<>();
    countVariableReads(root, counts, alwaysEvaluated, new boolean[1]);
    variableCacheSlots = null;
    for (Map.Entry<String, Integer> entry : counts.entrySet()) {
      if (entry.getValue() < 2) {
        continue;
      }
      if (variableCacheSlots == null) {
        variableCacheSlots = new HashMap<>();
      }
      final String key = entry.getKey();
      final int valueSlot = allocateLocalSlot(1);
      if (alwaysEvaluated.contains(key)) {
        emitPlainVariableRead(codeBuilder, key);
        codeBuilder.astore(valueSlot);
        variableCacheSlots.put(key, new int[] {valueSlot, NO_RESOLVED_FLAG});
      } else {
        final int flagSlot = allocateLocalSlot(1);
        codeBuilder.aconst_null().astore(valueSlot).iconst_0().istore(flagSlot);
        variableCacheSlots.put(key, new int[] {valueSlot, flagSlot});
      }
    }
  }

  /**
   * Counts reads of plain variable keys in evaluation order. {@code alwaysEvaluated} receives the keys whose first
   * read is not preceded by any conditionally evaluated code; {@code flowSeen[0]} tracks whether such code was passed.
   */
  private void countVariableReads(
      JsonLogicNode node, Map<String, Integer> counts, Set<String> alwaysEvaluated, boolean[] flowSeen) {
    if (node instanceof JsonLogicVariable) {
      final JsonLogicVariable variable = (JsonLogicVariable) node;
      if (variable.getKey() instanceof JsonLogicString && variable.getDefaultValue() instanceof JsonLogicNull) {
        final String key = ((JsonLogicString) variable.getKey()).getValue();
        if (!key.isEmpty() && (reduceVariableSlots == null || !reduceVariableSlots.containsKey(key))) {
          if (!counts.containsKey(key) && !flowSeen[0]) {
            alwaysEvaluated.add(key);
          }
          counts.merge(key, 1, Integer::sum);
        }
      } else {
        countVariableReads(variable.getKey(), counts, alwaysEvaluated, flowSeen);
        countVariableReads(variable.getDefaultValue(), counts, alwaysEvaluated, flowSeen);
      }
    } else if (node instanceof JsonLogicOperation) {
      final JsonLogicOperation operation = (JsonLogicOperation) node;
      final String operator = operatorOf(operation);
      if (!BUILTIN_OPERATORS.contains(operator)) {
        return; // custom and overridden operations are evaluated by the interpreter, not by the generated code
      }
      final JsonLogicArray args = operation.getArguments();
      final boolean flowOperator = FLOW_OPERATORS.contains(operator);
      final boolean collectionOperator = COLLECTION_OPERATORS.contains(operator);
      for (int i = 0; i < args.size(); i++) {
        // The body of a collection operator runs in its own method or in the interpreter, never inline.
        if (collectionOperator && i == 1) {
          continue;
        }
        if (flowOperator && i == 1) {
          flowSeen[0] = true; // only the first operand of if/and/or is always evaluated
        }
        countVariableReads(args.get(i), counts, alwaysEvaluated, flowSeen);
      }
      if (collectionOperator) {
        flowSeen[0] = true; // the loop may run zero times or exit early
      }
    } else if (node instanceof JsonLogicArray) {
      for (JsonLogicNode element : (JsonLogicArray) node) {
        countVariableReads(element, counts, alwaysEvaluated, flowSeen);
      }
    } else if (node instanceof JsonLogicObject) {
      for (JsonLogicNode value : ((JsonLogicObject) node).getEntries().values()) {
        countVariableReads(value, counts, alwaysEvaluated, flowSeen);
      }
    }
  }

  private boolean emitVariable(CodeBuilder codeBuilder, JsonLogicVariable variable) {
    if (!isSupported(variable.getKey()) || !isSupported(variable.getDefaultValue())) {
      return false;
    }
    if (reduceVariableSlots != null && variable.getKey() instanceof JsonLogicString) {
      final Integer slot = reduceVariableSlots.get(((JsonLogicString) variable.getKey()).getValue());
      if (slot != null) {
        codeBuilder.aload(slot);
        return true;
      }
    }
    if (variable.getKey() instanceof JsonLogicString
        && "".equals(((JsonLogicString) variable.getKey()).getValue())
        && variable.getDefaultValue() instanceof JsonLogicNull) {
      codeBuilder.aload(1);
      return true;
    }
    if (variableCacheSlots != null && variable.getKey() instanceof JsonLogicString
        && variable.getDefaultValue() instanceof JsonLogicNull) {
      final String key = ((JsonLogicString) variable.getKey()).getValue();
      final int[] slots = variableCacheSlots.get(key);
      if (slots != null && slots[1] == NO_RESOLVED_FLAG) {
        codeBuilder.aload(slots[0]); // resolved in the method prologue
        return true;
      }
      if (slots != null) {
        // Resolve lazily on first use so evaluation order and error behaviour match the uncached code.
        final Label resolvedLabel = codeBuilder.newLabel();
        codeBuilder.iload(slots[1]).ifne(resolvedLabel);
        emitPlainVariableRead(codeBuilder, key);
        codeBuilder.astore(slots[0]).iconst_1().istore(slots[1]);
        codeBuilder.labelBinding(resolvedLabel).aload(slots[0]);
        return true;
      }
    }
    if (variable.getKey() instanceof JsonLogicString) {
      final String key = ((JsonLogicString) variable.getKey()).getValue();
      final VariableReader reader = rootData ? variableReaderFor(key) : null;
      if (reader != null) {
        codeBuilder.aload(1);
        emitRequiredNode(codeBuilder, variable.getDefaultValue());
        codeBuilder.invokestatic(
            currentGeneratedClass, reader.name, MethodTypeDesc.of(CD_Object, CD_Object, CD_Object));
        return true;
      }
    }
    codeBuilder
        .aload(1);
    emitRequiredNode(codeBuilder, variable.getKey());
    emitRequiredNode(codeBuilder, variable.getDefaultValue());
    codeBuilder
        .invokestatic(
            CD_RULE_HELPERS,
            "resolveVarChecked",
            MethodTypeDesc.of(CD_Object, CD_Object, CD_Object, CD_Object));
    return true;
  }

  /**
   * Pushes the value of the plain variable {@code key} (no default) of the data in local slot 1: a call of the reader
   * method generated for it when the data is the rule's own data and the data type has accessors for the key, else
   * {@code resolveVarChecked}.
   */
  private void emitPlainVariableRead(CodeBuilder codeBuilder, String key) {
    codeBuilder.aload(1);
    final VariableReader reader = rootData ? variableReaderFor(key) : null;
    if (reader != null) {
      codeBuilder.aconst_null()
          .invokestatic(currentGeneratedClass, reader.name, MethodTypeDesc.of(CD_Object, CD_Object, CD_Object));
      return;
    }
    codeBuilder.ldc(key).aconst_null().invokestatic(
        CD_RULE_HELPERS,
        "resolveVarChecked",
        MethodTypeDesc.of(CD_Object, CD_Object, CD_Object, CD_Object));
  }

  private VariableReader variableReaderFor(String key) {
    if (dataType == Object.class || key.isEmpty()) {
      return null;
    }
    if (!variableReaders.containsKey(key)) {
      final VariablePath path = VariablePath.resolve(dataType, key);
      variableReaders.put(key, path == null ? null : new VariableReader("read$" + variableReaders.size(), path));
    }
    return variableReaders.get(key);
  }

  /**
   * Emits {@code static Object read$N(Object data, Object defaultValue)}: calls the accessors of the data type along the variable path,
   * returns {@code null} as soon as one returns {@code null}, and resolves the rest of the key that has no accessor,
   * and any data that is not an instance of the data type, with {@code resolveVarChecked}.
   */
  private void emitVariableReader(ClassBuilder classBuilder, String key, VariableReader reader) {
    final MethodTypeDesc resolveDesc = MethodTypeDesc.of(CD_Object, CD_Object, CD_Object, CD_Object);
    final ClassDesc dataDesc = ClassDesc.ofDescriptor(dataType.descriptorString());
    classBuilder.withMethod(
        reader.name,
        MethodTypeDesc.of(CD_Object, CD_Object, CD_Object),
        Modifier.PRIVATE | Modifier.STATIC,
        methodBuilder -> methodBuilder
            .with(ExceptionsAttribute.ofSymbols(CD_EVALUATION_EXCEPTION))
            .withCode(codeBuilder -> {
              final Label accessible = codeBuilder.newLabel();
              codeBuilder.aload(0).instanceOf(dataDesc).ifne(accessible);
              codeBuilder.aload(0).ldc(key).aload(1)
                  .invokestatic(CD_RULE_HELPERS, "resolveVarChecked", resolveDesc)
                  .areturn();
              codeBuilder.labelBinding(accessible);
              codeBuilder.aload(0).checkcast(dataDesc);
              final List<VariablePath.Step> steps = reader.path.steps();
              for (int i = 0; i < steps.size(); i++) {
                final VariablePath.Step step = steps.get(i);
                final ClassDesc receiver = ClassDesc.ofDescriptor(step.receiver().descriptorString());
                final MethodTypeDesc accessor =
                    MethodTypeDesc.of(ClassDesc.ofDescriptor(step.returnType().descriptorString()));
                if (step.receiver().isInterface()) {
                  codeBuilder.invokeinterface(receiver, step.method().getName(), accessor);
                } else {
                  codeBuilder.invokevirtual(receiver, step.method().getName(), accessor);
                }
                if (i < steps.size() - 1 || !reader.path.isComplete()) {
                  final Label present = codeBuilder.newLabel();
                  codeBuilder.dup().ifnonnull(present).pop().aconst_null().areturn();
                  codeBuilder.labelBinding(present);
                }
              }
              if (!reader.path.isComplete()) {
                codeBuilder.ldc(reader.path.remainder()).aload(1)
                    .invokestatic(CD_RULE_HELPERS, "resolveVarChecked", resolveDesc);
              } else {
                final Class<?> type = steps.get(steps.size() - 1).returnType();
                if (type.isPrimitive()) {
                  final ClassDesc wrapper =
                      ClassDesc.ofDescriptor(MethodType.methodType(type).wrap().returnType().descriptorString());
                  codeBuilder.invokestatic(
                      wrapper, "valueOf", MethodTypeDesc.of(wrapper, ClassDesc.ofDescriptor(type.descriptorString())));
                }
                if (reader.path.isNumeric()) {
                  codeBuilder.invokestatic(
                      CD_JSON_LOGIC_EVALUATOR, "transform", MethodTypeDesc.of(CD_Object, CD_Object));
                }
              }
              codeBuilder.areturn();
            }));
  }

  private static final class VariableReader {
    private final String name;
    private final VariablePath path;

    private VariableReader(String name, VariablePath path) {
      this.name = name;
      this.path = path;
    }
  }

  private boolean emitArray(CodeBuilder codeBuilder, JsonLogicArray array) {
    if (!allSupported(array)) {
      return false;
    }
    codeBuilder
        .new_(CD_ARRAY_LIST)
        .dup()
        .ldc(array.size())
        .invokespecial(CD_ARRAY_LIST, INIT_NAME, MethodTypeDesc.ofDescriptor("(I)V"));
    for (JsonLogicNode element : array) {
      codeBuilder.dup();
      emitRequiredNode(codeBuilder, element);
      codeBuilder
          .invokeinterface(CD_LIST, "add", MethodTypeDesc.of(CD_boolean, CD_Object))
          .pop();
    }
    return true;
  }

  private boolean emitObject(CodeBuilder codeBuilder, JsonLogicObject object) {
    for (JsonLogicNode value : object.getEntries().values()) {
      if (!isSupported(value)) {
        return false;
      }
    }
    codeBuilder
        .new_(CD_LINKED_HASH_MAP)
        .dup()
        .invokespecial(CD_LINKED_HASH_MAP, INIT_NAME, MTD_void);
    for (Map.Entry<String, JsonLogicNode> entry : object.getEntries().entrySet()) {
      codeBuilder
          .dup()
          .ldc(entry.getKey());
      emitRequiredNode(codeBuilder, entry.getValue());
      codeBuilder
          .invokeinterface(CD_MAP, "put", MethodTypeDesc.of(CD_Object, CD_Object, CD_Object))
          .pop();
    }
    return true;
  }

  /**
   * Returns the operator to dispatch on when generating code for {@code operation}: its name, or
   * {@link #INTERPRETED_OPERATOR} when a custom expression replaced the built-in, which sends it to the fallback.
   */
  private String operatorOf(JsonLogicOperation operation) {
    return fallbackEvaluator.isOverridden(operation.getOperator()) ? INTERPRETED_OPERATOR : operation.getOperator();
  }

  private boolean emitOperation(CodeBuilder codeBuilder, JsonLogicOperation operation) {
    final JsonLogicArray args = operation.getArguments();
    switch (operatorOf(operation)) {
      case "==":
      case "!=":
      case "===":
      case "!==":
        return emitEquality(codeBuilder, operation.getOperator(), args);
      case "!":
      case "!!":
        return emitNot(codeBuilder, operation.getOperator(), args);
      case ">":
      case ">=":
      case "<":
      case "<=":
        return emitComparison(codeBuilder, operation.getOperator(), args);
      case "+":
      case "*":
      case "-":
      case "/":
      case "%":
      case "min":
      case "max":
        return emitMath(codeBuilder, operation.getOperator(), args);
      case "if":
      case "?:":
        return emitIf(codeBuilder, args);
      case "and":
        return emitAnd(codeBuilder, args);
      case "or":
        return emitOr(codeBuilder, args);
      case "cat":
        return emitCat(codeBuilder, args);
      case "substr":
        return emitSubstr(codeBuilder, args);
      case "in":
        return emitIn(codeBuilder, args);
      case "starts_with":
      case "ends_with":
        return emitStringExtension(codeBuilder, operation);
      case "missing":
        return emitMissing(codeBuilder, args);
      case "missing_some":
        return emitMissingSome(codeBuilder, args);
      case "merge":
        return emitMerge(codeBuilder, args);
      case "log":
        return emitLog(codeBuilder, args);
      case "all":
        return emitAll(codeBuilder, args);
      case "map":
        return emitMap(codeBuilder, args);
      case "filter":
        return emitFilter(codeBuilder, args);
      case "some":
        return emitSomeNone(codeBuilder, "some", args);
      case "none":
        return emitSomeNone(codeBuilder, "none", args);
      case "reduce":
        return emitReduceErrors(codeBuilder, args);
      default:
        if (fallbackEvaluator.hasOperation(operation.getOperator())) {
          return emitFallbackOperation(codeBuilder, operation);
        }
        return false;
    }
  }

  private boolean emitFallbackOperation(CodeBuilder codeBuilder, JsonLogicOperation operation) {
    codeBuilder.aload(0).getfield(currentGeneratedClass, "fallback", CD_JSON_LOGIC_EVALUATOR);
    emitCurrentNode(codeBuilder);
    codeBuilder
        .aload(1)
        .ldc(currentPath)
        .invokevirtual(
            CD_JSON_LOGIC_EVALUATOR,
            "evaluate",
            MethodTypeDesc.of(CD_Object, CD_JSON_LOGIC_NODE, CD_Object, CD_String));
    return true;
  }

  private boolean emitReduceErrors(CodeBuilder codeBuilder, JsonLogicArray args) {
    if (args.size() != 3) {
      emitFailure(codeBuilder, "reduce expects exactly 3 arguments", ".reduce");
      return true;
    }
    if (allSupported(args)) {
      emitReduce(codeBuilder, args);
      return true;
    }
    return false;
  }

  private static final Set<String> INLINABLE_REDUCE_OPERATORS = Set.of(
      "==", "!=", "===", "!==", "!", "!!", ">", ">=", "<", "<=", "+", "*", "-", "/", "%", "min", "max",
      "if", "?:", "and", "or", "cat", "substr", "in", "merge");

  /**
   * A reduce body can be compiled into its own method when every variable it reads is either 'accumulator',
   * 'current' or a plain key of the rule's data, and it only uses operators that read their data through variables.
   * Anything that would observe the interpreter's per-iteration context map (empty or dotted-into-current keys,
   * nested collection operators, missing, custom operations) keeps using the interpreter for the body.
   */
  private boolean isInlinableReduceBody(JsonLogicNode node) {
    if (node instanceof JsonLogicNull || node instanceof JsonLogicBoolean
        || node instanceof JsonLogicNumber || node instanceof JsonLogicString || node instanceof JsonLogicConstant) {
      return true;
    }
    if (node instanceof JsonLogicArray) {
      for (JsonLogicNode element : (JsonLogicArray) node) {
        if (!isInlinableReduceBody(element)) {
          return false;
        }
      }
      return true;
    }
    if (node instanceof JsonLogicObject) {
      for (JsonLogicNode value : ((JsonLogicObject) node).getEntries().values()) {
        if (!isInlinableReduceBody(value)) {
          return false;
        }
      }
      return true;
    }
    if (node instanceof JsonLogicVariable) {
      final JsonLogicVariable variable = (JsonLogicVariable) node;
      if (!(variable.getKey() instanceof JsonLogicString)) {
        return false;
      }
      final String key = ((JsonLogicString) variable.getKey()).getValue();
      if (key.isEmpty() || key.startsWith("current.") || key.startsWith("accumulator.")) {
        return false;
      }
      if (("current".equals(key) || "accumulator".equals(key)) && !(variable.getDefaultValue() instanceof JsonLogicNull)) {
        return false;
      }
      return isInlinableReduceBody(variable.getDefaultValue());
    }
    if (node instanceof JsonLogicOperation) {
      final JsonLogicOperation operation = (JsonLogicOperation) node;
      return INLINABLE_REDUCE_OPERATORS.contains(operatorOf(operation))
          && allInlinableReduceBody(operation.getArguments());
    }
    return false;
  }

  private boolean allInlinableReduceBody(JsonLogicArray args) {
    for (JsonLogicNode arg : args) {
      if (!isInlinableReduceBody(arg)) {
        return false;
      }
    }
    return true;
  }

  private void emitReduce(CodeBuilder codeBuilder, JsonLogicArray args) {
    final int maybeArraySlot = allocateLocalSlot(1);
    final int accumulatorSlot = allocateLocalSlot(1);
    final int contextSlot = allocateLocalSlot(1);
    final int iteratorSlot = allocateLocalSlot(1);
    final Label endLabel = codeBuilder.newLabel();
    final Label loopLabel = codeBuilder.newLabel();
    final BodyMethod bodyMethod = bodyMethodsByPath.get(currentPath + ".reduce[1]");

    emitRequiredNode(codeBuilder, args.get(0), ".reduce[0]");
    codeBuilder.astore(maybeArraySlot);
    emitRequiredNode(codeBuilder, args.get(2), ".reduce[2]");
    codeBuilder.astore(accumulatorSlot);
    codeBuilder.aload(maybeArraySlot).invokestatic(CD_ARRAY_LIKE, "isEligible", MethodTypeDesc.of(CD_boolean, CD_Object));
    codeBuilder.ifeq(endLabel);
    if (bodyMethod != null) {
      // Compiled body: accumulator and current are passed as arguments, no per-item context map or interpreter.
      codeBuilder.aload(maybeArraySlot).invokestatic(CD_ARRAY_LIKE, "iterator", MethodTypeDesc.of(CD_ITERATOR, CD_Object)).astore(iteratorSlot);
      codeBuilder.labelBinding(loopLabel);
      codeBuilder.aload(iteratorSlot).invokeinterface(CD_ITERATOR, "hasNext", MethodTypeDesc.of(CD_boolean)).ifeq(endLabel);
      codeBuilder.aload(0).aload(1).aload(accumulatorSlot);
      codeBuilder.aload(iteratorSlot).invokeinterface(CD_ITERATOR, "next", MethodTypeDesc.of(CD_Object));
      codeBuilder.invokevirtual(currentGeneratedClass, bodyMethod.name, MethodTypeDesc.of(CD_Object, CD_Object, CD_Object, CD_Object));
      codeBuilder.astore(accumulatorSlot).goto_(loopLabel);
      codeBuilder.labelBinding(endLabel).aload(accumulatorSlot);
      return;
    }
    codeBuilder.aload(1).aload(accumulatorSlot).invokestatic(
        CD_MAP_HELPERS, "reduceContext", MethodTypeDesc.of(CD_MAP, CD_Object, CD_Object));
    codeBuilder.astore(contextSlot);
    codeBuilder.aload(maybeArraySlot).invokestatic(CD_ARRAY_LIKE, "iterator", MethodTypeDesc.of(CD_ITERATOR, CD_Object)).astore(iteratorSlot);
    codeBuilder.labelBinding(loopLabel);
    codeBuilder.aload(iteratorSlot).invokeinterface(CD_ITERATOR, "hasNext", MethodTypeDesc.of(CD_boolean)).ifeq(endLabel);
    codeBuilder.aload(contextSlot).ldc("current").aload(iteratorSlot).invokeinterface(
        CD_ITERATOR, "next", MethodTypeDesc.of(CD_Object));
    codeBuilder.invokeinterface(CD_MAP, "put", MethodTypeDesc.of(CD_Object, CD_Object, CD_Object)).pop();
    codeBuilder.aload(contextSlot).ldc("accumulator");
    emitEvaluateOperationArgumentWithData(codeBuilder, 1, contextSlot, ".reduce[1]");
    codeBuilder.dup().astore(accumulatorSlot);
    codeBuilder.invokeinterface(CD_MAP, "put", MethodTypeDesc.of(CD_Object, CD_Object, CD_Object)).pop().goto_(loopLabel);
    codeBuilder.labelBinding(endLabel).aload(accumulatorSlot);
  }

  private boolean emitCat(CodeBuilder codeBuilder, JsonLogicArray args) {
    if (!allSupported(args)) {
      return false;
    }
    if (args.isEmpty()) {
      codeBuilder.ldc("");
      return true;
    }
    if (args.size() == 1) {
      emitCatArgument(codeBuilder, args.get(0), ".cat[0]");
      return true;
    }
    final ClassDesc[] parameterTypes = new ClassDesc[args.size()];
    for (int i = 0; i < args.size(); i++) {
      emitCatArgument(codeBuilder, args.get(i), ".cat[" + i + "]");
      parameterTypes[i] = CD_String;
    }
    codeBuilder.invokedynamic(DynamicCallSiteDesc.of(
        ofCallsiteBootstrap(CD_STRING_CONCAT_FACTORY, "makeConcat", CD_CALL_SITE),
        "makeConcat",
        MethodTypeDesc.of(CD_String, parameterTypes)));
    return true;
  }

  private void emitCatArgument(CodeBuilder codeBuilder, JsonLogicNode node, String path) {
    if (node instanceof JsonLogicString) {
      codeBuilder.ldc(((JsonLogicString) node).getValue());
      return;
    }
    if (node instanceof JsonLogicNumber) {
      final double value = ((JsonLogicNumber) node).getValue();
      if (value == Math.floor(value) && !Double.isInfinite(value) && !Double.isNaN(value)) {
        codeBuilder.ldc(String.valueOf((long) value));
      } else {
        codeBuilder.ldc(Double.toString(value));
      }
      return;
    }
    if (node instanceof JsonLogicNull) {
      codeBuilder.ldc("null");
      return;
    }
    if (node instanceof JsonLogicBoolean) {
      codeBuilder.ldc(((JsonLogicBoolean) node).getValue() ? "true" : "false");
      return;
    }
    emitRequiredNode(codeBuilder, node, path);
    codeBuilder.invokestatic(CD_RULE_HELPERS, "catStr", MethodTypeDesc.of(CD_String, CD_Object));
  }

  private boolean emitSubstr(CodeBuilder codeBuilder, JsonLogicArray args) {
    if (args.size() < 2 || args.size() > 3) {
      emitFailure(codeBuilder, "substr expects 2 or 3 arguments", ".substr");
      return true;
    }
    if (!allSupported(args)) {
      return false;
    }
    emitRequiredNode(codeBuilder, args.get(0), ".substr[0]");
    emitRequiredNode(codeBuilder, args.get(1), ".substr[1]");
    if (args.size() == 3) {
      emitRequiredNode(codeBuilder, args.get(2), ".substr[2]");
    } else {
      codeBuilder.aconst_null();
    }
    codeBuilder.ldc(".substr");
    codeBuilder.invokestatic(
        CD_RULE_HELPERS,
        "substr",
        MethodTypeDesc.of(CD_String, CD_Object, CD_Object, CD_Object, CD_String));
    return true;
  }

  private void emitFailure(CodeBuilder codeBuilder, String message, String path) {
    codeBuilder
        .ldc(message)
        .ldc(currentPath + path)
        .invokestatic(CD_RULE_HELPERS, "fail", MethodTypeDesc.of(CD_Object, CD_String, CD_String));
  }

  private void emitRequiredNode(CodeBuilder codeBuilder, JsonLogicNode node) {
    if (!emitSupportedNode(codeBuilder, node)) {
      throw new IllegalStateException("Expected supported JEP 484 node was not emitted: " + node.getType());
    }
  }

  private void emitRequiredNode(CodeBuilder codeBuilder, JsonLogicNode node, String path) {
    final String previousPath = currentPath;
    currentPath = previousPath + path;
    try {
      emitRequiredNode(codeBuilder, node);
    } finally {
      currentPath = previousPath;
    }
  }

  /** Compiles a two argument extension operation; any other argument count is left to the interpreter. */
  private boolean emitStringExtension(CodeBuilder codeBuilder, JsonLogicOperation operation) {
    final JsonLogicArray args = operation.getArguments();
    if (args.size() != 2) {
      return emitFallbackOperation(codeBuilder, operation);
    }
    if (!allSupported(args)) {
      return false;
    }
    final String operator = operation.getOperator();
    emitRequiredNode(codeBuilder, args.get(0), "." + operator + "[0]");
    emitRequiredNode(codeBuilder, args.get(1), "." + operator + "[1]");
    codeBuilder.invokestatic(
        CD_RULE_HELPERS,
        "starts_with".equals(operator) ? "startsWith" : "endsWith",
        MethodTypeDesc.of(CD_BOOLEAN, CD_Object, CD_Object));
    return true;
  }

  private boolean emitIn(CodeBuilder codeBuilder, JsonLogicArray args) {
    if (args.size() < 2) {
      codeBuilder.getstatic(CD_BOOLEAN, "FALSE", CD_BOOLEAN);
      return true;
    }
    if (!isSupported(args.get(0)) || !isSupported(args.get(1))) {
      return false;
    }
    if (args.size() == 2 && isPrimitiveLiteralArray(args.get(1))) {
      emitRequiredNode(codeBuilder, args.get(0), ".in[0]");
      final StaticSetField staticSetField = staticSetFieldsByKey.get(staticSetKey((JsonLogicArray) args.get(1)));
      codeBuilder
          .getstatic(currentGeneratedClass, staticSetField.name, CD_SET)
          .swap()
          .invokeinterface(CD_SET, "contains", MethodTypeDesc.of(CD_boolean, CD_Object));
      boxBoolean(codeBuilder);
      return true;
    }
    emitRequiredNode(codeBuilder, args.get(0), ".in[0]");
    emitRequiredNode(codeBuilder, args.get(1), ".in[1]");
    codeBuilder.invokestatic(CD_RULE_HELPERS, "in", MethodTypeDesc.of(CD_boolean, CD_Object, CD_Object));
    boxBoolean(codeBuilder);
    return true;
  }

  private boolean emitMissing(CodeBuilder codeBuilder, JsonLogicArray args) {
    if (!allSupported(args)) {
      return false;
    }
    emitArrayWithPaths(codeBuilder, args, ".missing");
    codeBuilder
        .aload(1)
        .invokestatic(CD_RULE_HELPERS, "missing", MethodTypeDesc.of(CD_LIST, CD_LIST, CD_Object));
    return true;
  }

  private boolean emitMissingSome(CodeBuilder codeBuilder, JsonLogicArray args) {
    if (args.size() < 2 || (args.size() >= 2 && args.get(0) instanceof JsonLogicNumber && !(args.get(1) instanceof JsonLogicArray))) {
      emitFailure(
          codeBuilder,
          "missing_some expects first argument to be an integer and the second argument to be an array",
          ".missing_some");
      return true;
    }
    if (!isSupported(args.get(0)) || !isSupported(args.get(1))) {
      return false;
    }
    emitEvaluateOperationArgument(codeBuilder, 0, ".missing_some[0]");
    emitRequiredNode(codeBuilder, args.get(1), ".missing_some[1]");
    codeBuilder
        .aload(1)
        .invokestatic(CD_RULE_HELPERS, "missingSomeChecked", MethodTypeDesc.of(CD_LIST, CD_Object, CD_Object, CD_Object));
    return true;
  }

  private boolean emitMerge(CodeBuilder codeBuilder, JsonLogicArray args) {
    if (!allSupported(args)) {
      return false;
    }
    emitArrayWithPaths(codeBuilder, args, ".merge");
    codeBuilder.invokestatic(CD_RULE_HELPERS, "merge", MethodTypeDesc.of(CD_LIST, CD_LIST));
    return true;
  }

  private boolean emitLog(CodeBuilder codeBuilder, JsonLogicArray args) {
    if (args.isEmpty()) {
      emitFailure(codeBuilder, "log operator requires exactly 1 argument", ".log");
      return true;
    }
    if (!isSupported(args.get(0))) {
      return false;
    }
    emitEvaluateOperationArgument(codeBuilder, 0, ".log[0]");
    codeBuilder.invokestatic(CD_RULE_HELPERS, "log", MethodTypeDesc.of(CD_Object, CD_Object));
    return true;
  }

  private boolean emitAll(CodeBuilder codeBuilder, JsonLogicArray args) {
    if (args.size() != 2) {
      emitFailure(codeBuilder, "all expects exactly 2 arguments", ".all");
      return true;
    }
    if (!isSupported(args.get(0))) {
      return false;
    }

    final int maybeArraySlot = allocateLocalSlot(1);
    final int iteratorSlot = allocateLocalSlot(1);
    final Label falseLabel = codeBuilder.newLabel();
    final Label loopLabel = codeBuilder.newLabel();
    final Label trueLabel = codeBuilder.newLabel();
    final Label endLabel = codeBuilder.newLabel();

    final BodyMethod bodyMethod = bodyMethodsByPath.get(currentPath + ".all[1]");

    emitRequiredNode(codeBuilder, args.get(0), ".all[0]");
    codeBuilder.astore(maybeArraySlot);
    codeBuilder.aload(maybeArraySlot).ifnull(falseLabel);
    codeBuilder.aload(maybeArraySlot).invokestatic(CD_ARRAY_LIKE, "isEligible", MethodTypeDesc.of(CD_boolean, CD_Object));
    codeBuilder.ifeq(falseLabel);
    codeBuilder.aload(maybeArraySlot).invokestatic(CD_ARRAY_LIKE, "isEmpty", MethodTypeDesc.of(CD_boolean, CD_Object)).ifne(falseLabel);
    codeBuilder.aload(maybeArraySlot).invokestatic(CD_ARRAY_LIKE, "iterator", MethodTypeDesc.of(CD_ITERATOR, CD_Object)).astore(iteratorSlot);
    codeBuilder.labelBinding(loopLabel);
    codeBuilder.aload(iteratorSlot).invokeinterface(CD_ITERATOR, "hasNext", MethodTypeDesc.of(CD_boolean)).ifeq(trueLabel);
    if (bodyMethod != null) {
      codeBuilder.aload(0);
      codeBuilder.aload(iteratorSlot).invokeinterface(CD_ITERATOR, "next", MethodTypeDesc.of(CD_Object));
      codeBuilder.invokevirtual(currentGeneratedClass, bodyMethod.name, MethodTypeDesc.of(CD_boolean, CD_Object));
    } else {
      codeBuilder.aload(iteratorSlot).invokeinterface(CD_ITERATOR, "next", MethodTypeDesc.of(CD_Object));
      emitEvaluateCollectionBody(codeBuilder, args.get(1), ".all[1]");
      codeBuilder.invokestatic(CD_JSON_LOGIC, "truthy", MethodTypeDesc.of(CD_boolean, CD_Object));
    }
    codeBuilder.ifeq(falseLabel).goto_(loopLabel);
    codeBuilder.labelBinding(falseLabel).getstatic(CD_BOOLEAN, "FALSE", CD_BOOLEAN).goto_(endLabel);
    codeBuilder.labelBinding(trueLabel).getstatic(CD_BOOLEAN, "TRUE", CD_BOOLEAN).labelBinding(endLabel);
    return true;
  }

  private boolean emitMap(CodeBuilder codeBuilder, JsonLogicArray args) {
    if (args.size() != 2) {
      emitFailure(codeBuilder, "map expects exactly 2 arguments", ".map");
      return true;
    }
    if (!isSupported(args.get(0))) {
      return false;
    }
    final int maybeArraySlot = allocateLocalSlot(1);
    final int resultSlot = allocateLocalSlot(1);
    final int iteratorSlot = allocateLocalSlot(1);
    final Label emptyLabel = codeBuilder.newLabel();
    final Label loopLabel = codeBuilder.newLabel();
    final Label endLabel = codeBuilder.newLabel();

    final BodyMethod bodyMethod = bodyMethodsByPath.get(currentPath + ".map[1]");

    emitRequiredNode(codeBuilder, args.get(0), ".map[0]");
    codeBuilder.astore(maybeArraySlot);
    codeBuilder.aload(maybeArraySlot).invokestatic(CD_ARRAY_LIKE, "isEligible", MethodTypeDesc.of(CD_boolean, CD_Object));
    codeBuilder.ifeq(emptyLabel);
    emitNewArrayList(codeBuilder);
    codeBuilder.astore(resultSlot);
    codeBuilder.aload(maybeArraySlot).invokestatic(CD_ARRAY_LIKE, "iterator", MethodTypeDesc.of(CD_ITERATOR, CD_Object)).astore(iteratorSlot);
    codeBuilder.labelBinding(loopLabel);
    codeBuilder.aload(iteratorSlot).invokeinterface(CD_ITERATOR, "hasNext", MethodTypeDesc.of(CD_boolean)).ifeq(endLabel);
    codeBuilder.aload(resultSlot);
    if (bodyMethod != null) {
      codeBuilder.aload(0);
      codeBuilder.aload(iteratorSlot).invokeinterface(CD_ITERATOR, "next", MethodTypeDesc.of(CD_Object));
      codeBuilder.invokevirtual(currentGeneratedClass, bodyMethod.name, MethodTypeDesc.of(CD_Object, CD_Object));
    } else {
      codeBuilder.aload(iteratorSlot).invokeinterface(CD_ITERATOR, "next", MethodTypeDesc.of(CD_Object));
      emitEvaluateCollectionBody(codeBuilder, args.get(1), ".map[1]");
    }
    codeBuilder.invokeinterface(CD_LIST, "add", MethodTypeDesc.of(CD_boolean, CD_Object)).pop().goto_(loopLabel);
    codeBuilder.labelBinding(emptyLabel);
    emitNewArrayList(codeBuilder);
    codeBuilder.astore(resultSlot);
    codeBuilder.labelBinding(endLabel).aload(resultSlot);
    return true;
  }

  private boolean emitFilter(CodeBuilder codeBuilder, JsonLogicArray args) {
    if (args.size() != 2) {
      emitFailure(codeBuilder, "filter expects exactly 2 arguments", ".filter");
      return true;
    }
    if (!isSupported(args.get(0))) {
      return false;
    }

    final int maybeArraySlot = allocateLocalSlot(1);
    final int resultSlot = allocateLocalSlot(1);
    final int iteratorSlot = allocateLocalSlot(1);
    final int itemSlot = allocateLocalSlot(1);
    final Label failLabel = codeBuilder.newLabel();
    final Label loopLabel = codeBuilder.newLabel();
    final Label skipLabel = codeBuilder.newLabel();
    final Label endLabel = codeBuilder.newLabel();

    final BodyMethod bodyMethod = bodyMethodsByPath.get(currentPath + ".filter[1]");

    emitRequiredNode(codeBuilder, args.get(0), ".filter[0]");
    codeBuilder.astore(maybeArraySlot);
    codeBuilder.aload(maybeArraySlot).invokestatic(CD_ARRAY_LIKE, "isEligible", MethodTypeDesc.of(CD_boolean, CD_Object));
    codeBuilder.ifeq(failLabel);
    emitNewArrayList(codeBuilder);
    codeBuilder.astore(resultSlot);
    codeBuilder.aload(maybeArraySlot).invokestatic(CD_ARRAY_LIKE, "iterator", MethodTypeDesc.of(CD_ITERATOR, CD_Object)).astore(iteratorSlot);
    codeBuilder.labelBinding(loopLabel);
    codeBuilder.aload(iteratorSlot).invokeinterface(CD_ITERATOR, "hasNext", MethodTypeDesc.of(CD_boolean)).ifeq(endLabel);
    codeBuilder.aload(iteratorSlot).invokeinterface(CD_ITERATOR, "next", MethodTypeDesc.of(CD_Object)).astore(itemSlot);
    if (bodyMethod != null) {
      codeBuilder.aload(0).aload(itemSlot);
      codeBuilder.invokevirtual(currentGeneratedClass, bodyMethod.name, MethodTypeDesc.of(CD_boolean, CD_Object));
    } else {
      codeBuilder.aload(itemSlot);
      emitEvaluateCollectionBody(codeBuilder, args.get(1), ".filter[1]");
      codeBuilder.invokestatic(CD_JSON_LOGIC, "truthy", MethodTypeDesc.of(CD_boolean, CD_Object));
    }
    codeBuilder.ifeq(skipLabel);
    codeBuilder.aload(resultSlot).aload(itemSlot).invokeinterface(CD_LIST, "add", MethodTypeDesc.of(CD_boolean, CD_Object)).pop();
    codeBuilder.labelBinding(skipLabel).goto_(loopLabel);
    codeBuilder.labelBinding(failLabel);
    emitFailure(codeBuilder, "first argument to filter must be a valid array", ".filter[0]");
    codeBuilder.areturn();
    codeBuilder.labelBinding(endLabel).aload(resultSlot);
    return true;
  }

  private boolean emitSomeNone(CodeBuilder codeBuilder, String operator, JsonLogicArray args) {
    if (args.size() != 2) {
      emitFailure(codeBuilder, operator + " expects exactly 2 arguments", "." + operator);
      return true;
    }
    if (!isSupported(args.get(0))) {
      return false;
    }
    if (args.size() != 2) {
      codeBuilder.getstatic(CD_BOOLEAN, "none".equals(operator) ? "TRUE" : "FALSE", CD_BOOLEAN);
      return true;
    }

    final BodyMethod bodyMethod = bodyMethodsByPath.get(currentPath + "." + operator + "[1]");
    final int maybeArraySlot = allocateLocalSlot(1);
    final int iteratorSlot = allocateLocalSlot(1);
    final Label nullLabel = codeBuilder.newLabel();
    final Label failLabel = codeBuilder.newLabel();
    final Label foundLabel = codeBuilder.newLabel();
    final Label emptyLabel = codeBuilder.newLabel();
    final Label loopLabel = codeBuilder.newLabel();
    final Label endLabel = codeBuilder.newLabel();

    emitRequiredNode(codeBuilder, args.get(0), "." + operator + "[0]");
    codeBuilder.astore(maybeArraySlot);
    codeBuilder.aload(maybeArraySlot).ifnull(nullLabel);
    codeBuilder.aload(maybeArraySlot).invokestatic(CD_ARRAY_LIKE, "isEligible", MethodTypeDesc.of(CD_boolean, CD_Object));
    codeBuilder.ifeq(failLabel);
    codeBuilder.aload(maybeArraySlot).invokestatic(CD_ARRAY_LIKE, "iterator", MethodTypeDesc.of(CD_ITERATOR, CD_Object)).astore(iteratorSlot);
    codeBuilder.labelBinding(loopLabel);
    codeBuilder.aload(iteratorSlot).invokeinterface(CD_ITERATOR, "hasNext", MethodTypeDesc.of(CD_boolean)).ifeq(emptyLabel);
    codeBuilder.aload(0).aload(iteratorSlot).invokeinterface(CD_ITERATOR, "next", MethodTypeDesc.of(CD_Object));
    codeBuilder.invokevirtual(currentGeneratedClass, bodyMethod.name, MethodTypeDesc.of(CD_boolean, CD_Object));
    codeBuilder.ifne(foundLabel).goto_(loopLabel);

    codeBuilder.labelBinding(nullLabel);
    codeBuilder.getstatic(CD_BOOLEAN, "none".equals(operator) ? "TRUE" : "FALSE", CD_BOOLEAN).goto_(endLabel);
    codeBuilder.labelBinding(foundLabel);
    codeBuilder.getstatic(CD_BOOLEAN, "some".equals(operator) ? "TRUE" : "FALSE", CD_BOOLEAN).goto_(endLabel);
    codeBuilder.labelBinding(emptyLabel);
    codeBuilder.getstatic(CD_BOOLEAN, "none".equals(operator) ? "TRUE" : "FALSE", CD_BOOLEAN).goto_(endLabel);
    codeBuilder.labelBinding(failLabel);
    emitFailure(codeBuilder, "first argument to " + operator + " must be a valid array", "." + operator + "[0]");
    codeBuilder.labelBinding(endLabel);
    return true;
  }

  private void emitEvaluateCollectionBody(CodeBuilder codeBuilder, JsonLogicNode body, String path) {
    final int dataSlot = allocateLocalSlot(1);
    codeBuilder
        .astore(dataSlot)
        .aload(0)
        .getfield(currentGeneratedClass, "fallback", CD_JSON_LOGIC_EVALUATOR);
    emitOperationArgument(codeBuilder, 1);
    codeBuilder.aload(dataSlot);
    codeBuilder.ldc(currentPath + path);
    codeBuilder.invokevirtual(
        CD_JSON_LOGIC_EVALUATOR,
        "evaluate",
        MethodTypeDesc.of(CD_Object, CD_JSON_LOGIC_NODE, CD_Object, CD_String));
  }

  private void emitEvaluateOperationArgument(CodeBuilder codeBuilder, int index, String path) {
    codeBuilder
        .aload(0)
        .getfield(currentGeneratedClass, "fallback", CD_JSON_LOGIC_EVALUATOR);
    emitOperationArgument(codeBuilder, index);
    codeBuilder
        .aload(1)
        .ldc(path)
        .invokevirtual(
            CD_JSON_LOGIC_EVALUATOR,
            "evaluate",
            MethodTypeDesc.of(CD_Object, CD_JSON_LOGIC_NODE, CD_Object, CD_String));
  }

  private void emitEvaluateOperationArgumentWithData(CodeBuilder codeBuilder, int index, int dataSlot, String path) {
    codeBuilder
        .aload(0)
        .getfield(currentGeneratedClass, "fallback", CD_JSON_LOGIC_EVALUATOR);
    emitOperationArgument(codeBuilder, index);
    codeBuilder
        .aload(dataSlot)
        .ldc(currentPath + path)
        .invokevirtual(
            CD_JSON_LOGIC_EVALUATOR,
            "evaluate",
            MethodTypeDesc.of(CD_Object, CD_JSON_LOGIC_NODE, CD_Object, CD_String));
  }

  private void emitOperationArgument(CodeBuilder codeBuilder, int index) {
    emitCurrentNode(codeBuilder);
    codeBuilder.checkcast(CD_JSON_LOGIC_OPERATION);
    codeBuilder.invokevirtual(CD_JSON_LOGIC_OPERATION, "getArguments", MethodTypeDesc.of(ClassDesc.of(JsonLogicArray.class.getName())));
    codeBuilder.ldc(index).invokeinterface(CD_LIST, "get", MethodTypeDesc.of(CD_Object, ClassDesc.ofDescriptor("I"))).checkcast(CD_JSON_LOGIC_NODE);
  }

  private void emitCurrentNode(CodeBuilder codeBuilder) {
    codeBuilder.aload(0).getfield(currentGeneratedClass, "ast", CD_JSON_LOGIC_NODE);
    emitDescendCurrentPath(codeBuilder);
  }

  private void emitDescendCurrentPath(CodeBuilder codeBuilder) {
    int offset = 0;
    while (offset < currentPath.length()) {
      final int start = currentPath.indexOf('[', offset);
      if (start < 0) {
        return;
      }
      final int end = currentPath.indexOf(']', start);
      final int index = Integer.parseInt(currentPath.substring(start + 1, end));
      codeBuilder
          .checkcast(CD_JSON_LOGIC_OPERATION)
          .invokevirtual(CD_JSON_LOGIC_OPERATION, "getArguments", MethodTypeDesc.of(ClassDesc.of(JsonLogicArray.class.getName())))
          .ldc(index)
          .invokeinterface(CD_LIST, "get", MethodTypeDesc.of(CD_Object, ClassDesc.ofDescriptor("I")))
          .checkcast(CD_JSON_LOGIC_NODE);
      offset = end + 1;
    }
  }

  private void emitArrayWithPaths(CodeBuilder codeBuilder, JsonLogicArray args, String path) {
    codeBuilder
        .new_(CD_ARRAY_LIST)
        .dup()
        .ldc(args.size())
        .invokespecial(CD_ARRAY_LIST, INIT_NAME, MethodTypeDesc.ofDescriptor("(I)V"));
    for (int i = 0; i < args.size(); i++) {
      codeBuilder.dup();
      emitRequiredNode(codeBuilder, args.get(i), path + "[" + i + "]");
      codeBuilder
          .invokeinterface(CD_LIST, "add", MethodTypeDesc.of(CD_boolean, CD_Object))
          .pop();
    }
  }

  private static void emitNewArrayList(CodeBuilder codeBuilder) {
    codeBuilder.new_(CD_ARRAY_LIST).dup().invokespecial(CD_ARRAY_LIST, INIT_NAME, MTD_void);
  }

  private boolean emitUnsupportedCollectionOperation(
      CodeBuilder codeBuilder, String operator, JsonLogicArray args) {
    if (args.size() != 2) {
      emitFailure(codeBuilder, operator + " expects exactly 2 arguments", "." + operator);
      return true;
    }
    return false;
  }

  private boolean emitIf(CodeBuilder codeBuilder, JsonLogicArray args) {
    if (!allSupported(args)) {
      return false;
    }
    if (args.isEmpty()) {
      codeBuilder.aconst_null();
      return true;
    }
    if (args.size() == 1) {
      emitRequiredNode(codeBuilder, args.get(0));
      return true;
    }
    final Label endLabel = codeBuilder.newLabel();
    for (int i = 0; i < args.size() - 1; i += 2) {
      final Label nextLabel = codeBuilder.newLabel();
      if (!emitPrimitiveBoolean(codeBuilder, args.get(i), ".if[" + i + "]")) {
        emitRequiredNode(codeBuilder, args.get(i), ".if[" + i + "]");
        codeBuilder.invokestatic(CD_JSON_LOGIC, "truthy", MethodTypeDesc.of(CD_boolean, CD_Object));
      }
      codeBuilder.ifeq(nextLabel);
      emitRequiredNode(codeBuilder, args.get(i + 1), ".if[" + (i + 1) + "]");
      codeBuilder
          .goto_(endLabel)
          .labelBinding(nextLabel);
    }
    if ((args.size() & 1) == 0) {
      codeBuilder.aconst_null();
    } else {
      emitRequiredNode(codeBuilder, args.get(args.size() - 1), ".if[" + (args.size() - 1) + "]");
    }
    codeBuilder.labelBinding(endLabel);
    return true;
  }

  private boolean emitAnd(CodeBuilder codeBuilder, JsonLogicArray args) {
    if (args.isEmpty()) {
      emitFailure(codeBuilder, "and operator expects at least 1 argument", ".and");
      return true;
    }
    if (!allSupported(args)) {
      return false;
    }
    final Label endLabel = codeBuilder.newLabel();
    for (int i = 0; i < args.size(); i++) {
      emitRequiredNode(codeBuilder, args.get(i), ".and[" + i + "]");
      if (i < args.size() - 1) {
        codeBuilder
            .dup()
            .invokestatic(CD_JSON_LOGIC, "truthy", MethodTypeDesc.of(CD_boolean, CD_Object))
            .ifeq(endLabel)
            .pop();
      }
    }
    codeBuilder.labelBinding(endLabel);
    return true;
  }

  private boolean emitOr(CodeBuilder codeBuilder, JsonLogicArray args) {
    if (args.isEmpty()) {
      emitFailure(codeBuilder, "or operator expects at least 1 argument", ".or");
      return true;
    }
    if (!allSupported(args)) {
      return false;
    }
    final Label endLabel = codeBuilder.newLabel();
    for (int i = 0; i < args.size(); i++) {
      emitRequiredNode(codeBuilder, args.get(i), ".or[" + i + "]");
      if (i < args.size() - 1) {
        codeBuilder
            .dup()
            .invokestatic(CD_JSON_LOGIC, "truthy", MethodTypeDesc.of(CD_boolean, CD_Object))
            .ifne(endLabel)
            .pop();
      }
    }
    codeBuilder.labelBinding(endLabel);
    return true;
  }

  private boolean emitEquality(CodeBuilder codeBuilder, String operator, JsonLogicArray args) {
    if (args.size() != 2) {
      emitFailure(codeBuilder, "equality expressions expect exactly 2 arguments", "." + operator);
      return true;
    }
    if (!isSupported(args.get(0)) || !isSupported(args.get(1))) {
      return false;
    }
    emitEqualityPrimitive(codeBuilder, operator, args, "." + operator);
    boxBoolean(codeBuilder);
    return true;
  }

  private boolean emitComparison(CodeBuilder codeBuilder, String operator, JsonLogicArray args) {
    if (args.size() < 2) {
      emitFailure(codeBuilder, "'" + operator + "' requires at least 2 arguments", "." + operator);
      return true;
    }
    if (!allComparable(args)) {
      return false;
    }
    emitComparisonPrimitive(codeBuilder, operator, args, "." + operator);
    boxBoolean(codeBuilder);
    return true;
  }

  private boolean emitPrimitiveBoolean(CodeBuilder codeBuilder, JsonLogicNode node, String path) {
    if (!(node instanceof JsonLogicOperation)) {
      return false;
    }
    final JsonLogicOperation operation = (JsonLogicOperation) node;
    final JsonLogicArray args = operation.getArguments();
    final String previousPath = currentPath;
    currentPath = previousPath + path;
    try {
      switch (operatorOf(operation)) {
        case "==":
        case "!=":
        case "===":
        case "!==":
          if (args.size() != 2 || !isSupported(args.get(0)) || !isSupported(args.get(1))) {
            return false;
          }
          emitEqualityPrimitive(codeBuilder, operation.getOperator(), args, "." + operation.getOperator());
          return true;
        case ">":
        case ">=":
        case "<":
        case "<=":
          if (args.size() < 2 || !allComparable(args)) {
            return false;
          }
          emitComparisonPrimitive(codeBuilder, operation.getOperator(), args, "." + operation.getOperator());
          return true;
        case "!":
        case "!!":
          if (args.isEmpty() || !isSupported(args.get(0))) {
            return false;
          }
          emitRequiredNode(codeBuilder, args.get(0), "." + operation.getOperator() + "[0]");
          codeBuilder.invokestatic(CD_JSON_LOGIC, "truthy", MethodTypeDesc.of(CD_boolean, CD_Object));
          emitBooleanNot(codeBuilder);
          if ("!!".equals(operation.getOperator())) {
            emitBooleanNot(codeBuilder);
          }
          return true;
        case "in":
          if (args.size() < 2 || !isSupported(args.get(0)) || !isSupported(args.get(1))) {
            return false;
          }
          emitInPrimitive(codeBuilder, args, ".in");
          return true;
        default:
          return false;
      }
    } finally {
      currentPath = previousPath;
    }
  }

  private void emitEqualityPrimitive(CodeBuilder codeBuilder, String operator, JsonLogicArray args, String path) {
    emitRequiredNode(codeBuilder, args.get(0), path + "[0]");
    emitRequiredNode(codeBuilder, args.get(1), path + "[1]");
    codeBuilder.invokestatic(
        CD_RULE_HELPERS,
        "===".equals(operator) || "!==".equals(operator) ? "strictEq" : "looseEq",
        MethodTypeDesc.of(CD_boolean, CD_Object, CD_Object));
    if ("!=".equals(operator) || "!==".equals(operator)) {
      emitBooleanNot(codeBuilder);
    }
  }

  private void emitComparisonPrimitive(CodeBuilder codeBuilder, String operator, JsonLogicArray args, String path) {
    emitComparePair(codeBuilder, operator, args.get(0), args.get(1), path + "[0]", path + "[1]");
    if (args.size() > 3) {
      emitEvaluateOperationArgument(codeBuilder, args.size() - 1, path + "[" + (args.size() - 1) + "]");
      codeBuilder.pop();
    }
    if (args.size() >= 3) {
      emitComparePair(codeBuilder, operator, args.get(1), args.get(2), path + "[1]", path + "[2]");
      codeBuilder.iand();
    }
  }

  private void emitInPrimitive(CodeBuilder codeBuilder, JsonLogicArray args, String path) {
    emitRequiredNode(codeBuilder, args.get(0), path + "[0]");
    if (args.size() == 2 && isPrimitiveLiteralArray(args.get(1))) {
      final StaticSetField staticSetField = staticSetFieldsByKey.get(staticSetKey((JsonLogicArray) args.get(1)));
      codeBuilder
          .getstatic(currentGeneratedClass, staticSetField.name, CD_SET)
          .swap()
          .invokeinterface(CD_SET, "contains", MethodTypeDesc.of(CD_boolean, CD_Object));
      return;
    }
    emitRequiredNode(codeBuilder, args.get(1), path + "[1]");
    codeBuilder.invokestatic(CD_RULE_HELPERS, "in", MethodTypeDesc.of(CD_boolean, CD_Object, CD_Object));
  }

  private void emitComparePair(CodeBuilder codeBuilder, String operator, JsonLogicNode left, JsonLogicNode right) {
    emitComparePair(codeBuilder, operator, left, right, "", "");
  }

  private void emitComparePair(
      CodeBuilder codeBuilder, String operator, JsonLogicNode left, JsonLogicNode right, String leftPath, String rightPath) {
    final int leftSlot = allocateLocalSlot(2);
    final int rightSlot = allocateLocalSlot(2);
    final Label falseLabel = codeBuilder.newLabel();
    final Label trueLabel = codeBuilder.newLabel();
    final Label endLabel = codeBuilder.newLabel();

    emitDouble(codeBuilder, left, leftPath);
    codeBuilder.dstore(leftSlot);
    emitDouble(codeBuilder, right, rightPath);
    codeBuilder.dstore(rightSlot);

    codeBuilder
        .dload(leftSlot)
        .invokestatic(CD_DOUBLE, "isNaN", MethodTypeDesc.of(CD_boolean, ClassDesc.ofDescriptor("D")))
        .ifne(falseLabel)
        .dload(rightSlot)
        .invokestatic(CD_DOUBLE, "isNaN", MethodTypeDesc.of(CD_boolean, ClassDesc.ofDescriptor("D")))
        .ifne(falseLabel)
        .dload(leftSlot)
        .dload(rightSlot)
        .dcmpl();
    switch (operator) {
      case ">":
        codeBuilder.ifgt(trueLabel);
        break;
      case ">=":
        codeBuilder.ifge(trueLabel);
        break;
      case "<":
        codeBuilder.iflt(trueLabel);
        break;
      case "<=":
        codeBuilder.ifle(trueLabel);
        break;
      default:
        throw new IllegalArgumentException("Unsupported comparison operator: " + operator);
    }
    codeBuilder
        .labelBinding(falseLabel)
        .iconst_0()
        .goto_(endLabel)
        .labelBinding(trueLabel)
        .iconst_1()
        .labelBinding(endLabel);
  }

  private boolean emitMath(CodeBuilder codeBuilder, String operator, JsonLogicArray args) {
    if (!allSupported(args)) {
      return false;
    }

    if (args.isEmpty()) {
      codeBuilder.aconst_null();
      return true;
    }
    if (("+".equals(operator) || "*".equals(operator)) && args.size() == 1 && !(args.get(0) instanceof JsonLogicArray)) {
      emitRequiredNode(codeBuilder, args.get(0), "." + operator + "[0]");
      codeBuilder.ldc(operator);
      codeBuilder.swap();
      codeBuilder.invokestatic(CD_RULE_HELPERS, "mathSingle", MethodTypeDesc.of(CD_Object, CD_String, CD_Object));
      return true;
    }
    final JsonLogicArray effectiveArgs = effectiveMathArgs(operator, args, true);
    if (effectiveArgs == null || effectiveArgs.isEmpty()) {
      codeBuilder.aconst_null();
      return true;
    }
    if (("/".equals(operator) || "%".equals(operator)) && args.size() == 1) {
      codeBuilder.aconst_null();
      return true;
    }

    // A number literal is always numeric: it needs neither a local, nor a check, nor a conversion.
    final int[] objectSlots = new int[effectiveArgs.size()];
    for (int i = 0; i < effectiveArgs.size(); i++) {
      if (effectiveArgs.get(i) instanceof JsonLogicNumber) {
        objectSlots[i] = -1;
        continue;
      }
      objectSlots[i] = allocateLocalSlot(1);
      emitRequiredNode(codeBuilder, effectiveArgs.get(i), "." + operator + "[" + i + "]");
      codeBuilder.astore(objectSlots[i]);
    }

    final Label nullLabel = codeBuilder.newLabel();
    final Label endLabel = codeBuilder.newLabel();
    for (int objectSlot : objectSlots) {
      if (objectSlot < 0) {
        continue;
      }
      codeBuilder.aload(objectSlot).ifnull(nullLabel);
      codeBuilder.aload(objectSlot).invokestatic(CD_RULE_HELPERS, "isNumeric", MethodTypeDesc.of(CD_boolean, CD_Object));
      codeBuilder.ifeq(nullLabel);
    }

    for (int i = 0; i < objectSlots.length; i++) {
      if (objectSlots[i] < 0) {
        codeBuilder.ldc(((JsonLogicNumber) effectiveArgs.get(i)).getValue());
      } else {
        codeBuilder.aload(objectSlots[i]);
        codeBuilder.invokestatic(CD_RULE_HELPERS, "toDouble", MethodTypeDesc.of(ClassDesc.ofDescriptor("D"), CD_Object));
      }
      if (i == 0 && "-".equals(operator) && effectiveArgs.size() == 1) {
        codeBuilder.dneg();
        break;
      }
      if (i == 0) {
        continue;
      }
      switch (operator) {
        case "+":
          codeBuilder.dadd();
          break;
        case "*":
          codeBuilder.dmul();
          break;
        case "-":
          codeBuilder.dsub();
          break;
        case "/":
          codeBuilder.ddiv();
          break;
        case "%":
          codeBuilder.drem();
          break;
        case "min":
          codeBuilder.invokestatic(CD_DOUBLE, "min", MethodTypeDesc.ofDescriptor("(DD)D"));
          break;
        case "max":
          codeBuilder.invokestatic(CD_DOUBLE, "max", MethodTypeDesc.ofDescriptor("(DD)D"));
          break;
        default:
          return false;
      }
    }
    boxDouble(codeBuilder);
    codeBuilder
        .goto_(endLabel)
        .labelBinding(nullLabel)
        .aconst_null()
        .labelBinding(endLabel);
    return true;
  }

  private int allocateLocalSlot(int width) {
    final int slot = nextLocalSlot;
    nextLocalSlot += width;
    return slot;
  }

  private static boolean containsArrayArgument(JsonLogicArray args) {
    for (JsonLogicNode arg : args) {
      if (arg instanceof JsonLogicArray) {
        return true;
      }
    }
    return false;
  }

  private static JsonLogicArray effectiveMathArgs(String operator, JsonLogicArray args, boolean staticOnly) {
    if (("+".equals(operator) || "*".equals(operator)) && args.size() == 1 && args.get(0) instanceof JsonLogicArray) {
      return flattenMathArray((JsonLogicArray) args.get(0));
    }
    if (("+".equals(operator) || "*".equals(operator)) && args.size() == 1 && !staticOnly) {
      return flattenMathArray(args);
    }
    if ("+".equals(operator) || "*".equals(operator)) {
      return flattenMathArray(args);
    }
    return args;
  }

  private static JsonLogicArray flattenMathArray(JsonLogicArray args) {
    final List<JsonLogicNode> flattened = new ArrayList<>();
    for (JsonLogicNode arg : args) {
      JsonLogicNode current = arg;
      while (current instanceof JsonLogicArray) {
        final JsonLogicArray array = (JsonLogicArray) current;
        if (array.isEmpty()) {
          return null;
        }
        current = array.get(0);
      }
      flattened.add(current);
    }
    return new JsonLogicArray(flattened);
  }

  private void emitDouble(CodeBuilder codeBuilder, JsonLogicNode node) {
    emitRequiredNode(codeBuilder, node);
    codeBuilder.invokestatic(CD_RULE_HELPERS, "toComparableDouble", MethodTypeDesc.of(ClassDesc.ofDescriptor("D"), CD_Object));
  }

  private void emitDouble(CodeBuilder codeBuilder, JsonLogicNode node, String path) {
    emitRequiredNode(codeBuilder, node, path);
    codeBuilder.invokestatic(CD_RULE_HELPERS, "toComparableDouble", MethodTypeDesc.of(ClassDesc.ofDescriptor("D"), CD_Object));
  }

  private static void boxDouble(CodeBuilder codeBuilder) {
    codeBuilder.invokestatic(CD_DOUBLE, "valueOf", MethodTypeDesc.of(CD_DOUBLE, ClassDesc.ofDescriptor("D")));
  }

  private boolean allSupported(JsonLogicArray args) {
    for (JsonLogicNode arg : args) {
      if (!isSupported(arg)) {
        return false;
      }
    }
    return true;
  }

  private boolean allComparable(JsonLogicArray args) {
    for (JsonLogicNode arg : args) {
      if (!isComparable(arg)) {
        return false;
      }
    }
    return true;
  }

  private boolean allMathNumeric(JsonLogicArray args) {
    for (JsonLogicNode arg : args) {
      if (!isMathNumeric(arg)) {
        return false;
      }
    }
    return true;
  }

  private boolean isComparable(JsonLogicNode node) {
    if (node instanceof JsonLogicNull
        || node instanceof JsonLogicNumber
        || node instanceof JsonLogicBoolean
        || node instanceof JsonLogicString
        || node instanceof JsonLogicVariable
        || node instanceof JsonLogicArray
        || node instanceof JsonLogicConstant) {
      return true;
    }
    if (node instanceof JsonLogicOperation) {
      return isSupported(node);
    }
    return false;
  }

  private boolean isMathNumeric(JsonLogicNode node) {
    if (node instanceof JsonLogicNumber || node instanceof JsonLogicString) {
      return true;
    }
    if (node instanceof JsonLogicConstant) {
      return true;
    }
    if (node instanceof JsonLogicVariable || node instanceof JsonLogicArray || node instanceof JsonLogicOperation) {
      return isSupported(node);
    }
    if (node instanceof JsonLogicNull || node instanceof JsonLogicBoolean || node instanceof JsonLogicString) {
      return true;
    }
    if (node instanceof JsonLogicArray) {
      return isSupported(node);
    }
    return false;
  }

  private static boolean isNumericString(String value) {
    try {
      Double.parseDouble(value);
      return true;
    } catch (NumberFormatException e) {
      return false;
    }
  }

  private boolean emitNot(CodeBuilder codeBuilder, String operator, JsonLogicArray args) {
    if (args.isEmpty()) {
      codeBuilder.getstatic(CD_BOOLEAN, "!".equals(operator) ? "TRUE" : "FALSE", CD_BOOLEAN);
      return true;
    }
    if (!isSupported(args.get(0))) {
      return false;
    }
    if (args.size() > 1) {
      emitEvaluateOperationArgument(codeBuilder, args.size() - 1, "." + operator + "[" + (args.size() - 1) + "]");
      codeBuilder.pop();
    }
    emitRequiredNode(codeBuilder, args.get(0), "." + operator + "[0]");
    codeBuilder.invokestatic(CD_JSON_LOGIC, "truthy", MethodTypeDesc.of(CD_boolean, CD_Object));
    emitBooleanNot(codeBuilder);
    if ("!!".equals(operator)) {
      emitBooleanNot(codeBuilder);
    }
    boxBoolean(codeBuilder);
    return true;
  }

  private static void emitBooleanNot(CodeBuilder codeBuilder) {
    final Label falseLabel = codeBuilder.newLabel();
    final Label endLabel = codeBuilder.newLabel();
    codeBuilder
        .ifeq(falseLabel)
        .iconst_0()
        .goto_(endLabel)
        .labelBinding(falseLabel)
        .iconst_1()
        .labelBinding(endLabel);
  }

  private static void boxBoolean(CodeBuilder codeBuilder) {
    codeBuilder.invokestatic(CD_BOOLEAN, "valueOf", MethodTypeDesc.of(CD_BOOLEAN, CD_boolean));
  }

  private boolean isSupported(JsonLogicNode ast) {
    if (ast instanceof JsonLogicNull
        || ast instanceof JsonLogicBoolean
        || ast instanceof JsonLogicNumber
        || ast instanceof JsonLogicString
        || ast instanceof JsonLogicConstant) {
      return true;
    }
    if (ast instanceof JsonLogicArray) {
      return allSupported((JsonLogicArray) ast);
    }
    if (ast instanceof JsonLogicObject) {
      final JsonLogicObject object = (JsonLogicObject) ast;
      for (JsonLogicNode value : object.getEntries().values()) {
        if (!isSupported(value)) {
          return false;
        }
      }
      return true;
    }
    if (ast instanceof JsonLogicVariable) {
      final JsonLogicVariable variable = (JsonLogicVariable) ast;
      return isSupported(variable.getKey()) && isSupported(variable.getDefaultValue());
    }
    if (ast instanceof JsonLogicOperation) {
      final JsonLogicOperation operation = (JsonLogicOperation) ast;
      final JsonLogicArray args = operation.getArguments();
      switch (operatorOf(operation)) {
        case "==":
        case "!=":
        case "===":
        case "!==":
          return args.size() != 2 || (isSupported(args.get(0)) && isSupported(args.get(1)));
        case "!":
        case "!!":
          return args.isEmpty() || isSupported(args.get(0));
        case ">":
        case ">=":
        case "<":
        case "<=":
          return args.size() < 2 || allComparable(args);
        case "+":
        case "*":
          return allMathNumeric(args);
        case "-":
          return (args.size() == 1 || args.size() == 2) && allMathNumeric(args);
        case "/":
        case "%":
        case "min":
        case "max":
          return allSupported(args);
        case "if":
        case "?:":
          return allSupported(args);
        case "and":
        case "or":
          return args.isEmpty() || allSupported(args);
        case "cat":
          return allSupported(args);
        case "substr":
          return args.size() < 2 || args.size() > 3 || allSupported(args);
        case "in":
          return args.size() < 2 || (isSupported(args.get(0)) && isSupported(args.get(1)));
        case "starts_with":
        case "ends_with":
          return args.size() != 2 || allSupported(args);
        case "missing":
          return allSupported(args);
        case "missing_some":
          return args.size() < 2 || (isSupported(args.get(0)) && isSupported(args.get(1)));
        case "merge":
          return allSupported(args);
        case "log":
          return args.isEmpty() || isSupported(args.get(0));
        case "all":
        case "map":
        case "filter":
        case "some":
        case "none":
          return true;
        case "reduce":
          return args.size() != 3 || allSupported(args);
        default:
          return fallbackEvaluator.hasOperation(operation.getOperator());
      }
    }
    return false;
  }

  private CompiledRule handleFailure(String ruleJson, JsonLogicNode ast, Throwable failure, boolean specialized) {
    if (strictMode || !fallbackEnabled || specialized) {
      throw new JsonLogicCompilationException("Class-File API compilation failed for rule: " + ruleJson, failure);
    }
    LOG.log(Level.WARNING, "Class-File API compilation failed, falling back to interpreter. Rule: " + ruleJson, failure);
    return data -> fallbackEvaluator.evaluate(ast, data);
  }

  public static String classNameFor(String ruleJson) {
    long hash = 0xcbf29ce484222325L;
    for (int i = 0; i < ruleJson.length(); i++) {
      hash ^= ruleJson.charAt(i);
      hash *= 0x100000001b3L;
    }
    return "Rule_" + Long.toUnsignedString(hash, 16);
  }

  private static final class BodyMethod {
    private final String name;
    private final String path;
    private final JsonLogicNode node;
    private final boolean predicate;
    private final boolean reduce;

    private BodyMethod(String name, String path, JsonLogicNode node, boolean predicate) {
      this(name, path, node, predicate, false);
    }

    private BodyMethod(String name, String path, JsonLogicNode node, boolean predicate, boolean reduce) {
      this.name = name;
      this.path = path;
      this.node = node;
      this.predicate = predicate;
      this.reduce = reduce;
    }
  }

  private static final class StaticSetField {
    private final String name;
    private final String key;
    private final JsonLogicArray elements;

    private StaticSetField(String name, String key, JsonLogicArray elements) {
      this.name = name;
      this.key = key;
      this.elements = elements;
    }
  }
}
