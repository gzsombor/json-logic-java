package io.github.jamsesso.jsonlogic.compiler;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The part of a {@code var} path ({@code "address.city"}) that a compiler can resolve at compile time against the
 * class of the data, as a chain of accessor method calls. Used by the compiler implementations to emit direct calls
 * instead of looking the variable up at run time.
 *
 * <p>Resolution stops at the first part that is not a property of the type reached so far, or when that type cannot
 * be named from the generated code (not public, or not visible to the class loader of the caller); {@link
 * #remainder()} is the rest of the path, which the generated code resolves at run time like the path of any other
 * rule: it reads maps and lists only.
 *
 * <p>Accessors are found only here, from the declared types, and only called by generated code. Nothing reads the
 * class of the data at run time, and the rule cannot name a method: the key is matched against the accessors of the
 * type, and the methods of {@link Object} ({@code getClass}, {@code wait}, {@code hashCode}...) never match.
 */
public final class VariablePath {
  /** One accessor call: {@code receiver.method()}. */
  public static final class Step {
    private final Class<?> receiver;
    private final Method method;

    private Step(Class<?> receiver, Method method) {
      this.receiver = receiver;
      this.method = method;
    }

    /** The type the method is called on, as the generated code knows it. */
    public Class<?> receiver() {
      return receiver;
    }

    public Method method() {
      return method;
    }

    public Class<?> returnType() {
      return method.getReturnType();
    }
  }

  private final List<Step> steps;
  private final String remainder;

  private VariablePath(List<Step> steps, String remainder) {
    this.steps = Collections.unmodifiableList(steps);
    this.remainder = remainder;
  }

  /**
   * Resolves as much of {@code path} as possible against {@code dataType}.
   *
   * @return the resolved part, or {@code null} if not even the first part of the path can be resolved
   */
  public static VariablePath resolve(Class<?> dataType, String path) {
    final String[] parts = path.split("\\.", -1);
    final List<Step> steps = new ArrayList<>();
    Class<?> type = dataType;
    for (String part : parts) {
      if (!isNameable(type)) {
        break;
      }
      final Method method = findAccessor(type, part);
      if (method == null) {
        break;
      }
      steps.add(new Step(type, method));
      type = method.getReturnType();
    }
    if (steps.isEmpty()) {
      return null;
    }
    final String remainder = steps.size() == parts.length
        ? null
        : String.join(".", List.of(parts).subList(steps.size(), parts.length));
    return new VariablePath(steps, remainder);
  }

  private static final Set<String> OBJECT_METHODS =
      Set.of("hashCode", "toString", "getClass", "notify", "notifyAll", "wait");
  private static final String[] JDK_PACKAGES = {"java.", "javax.", "jdk.", "sun.", "com.sun."};

  /** The accessor calls, in the order they are made; never empty. */
  public List<Step> steps() {
    return steps;
  }

  /** The unresolved rest of the path, to be resolved at run time on the value of the last step, or {@code null}. */
  public String remainder() {
    return remainder;
  }

  /** Returns {@code true} if the value of the last step is the value of the variable (it is not read any further). */
  public boolean isComplete() {
    return remainder == null;
  }

  /** Returns {@code true} if the value of the variable is a number, which rules read as a {@code double}. */
  public boolean isNumeric() {
    if (!isComplete()) {
      return false;
    }
    final Class<?> type = steps.get(steps.size() - 1).returnType();
    return type == byte.class || type == short.class || type == int.class || type == long.class
        || type == float.class || type == double.class || Number.class.isAssignableFrom(type);
  }

  /** Returns {@code true} if generated code, loaded by the context class loader, can refer to {@code type}. */
  private static boolean isNameable(Class<?> type) {
    for (Class<?> c = type; c != null; c = c.getEnclosingClass()) {
      if (!Modifier.isPublic(c.getModifiers())) {
        return false;
      }
    }
    if (type.getCanonicalName() == null || !type.getModule().isExported(type.getPackageName())) {
      return false;
    }
    try {
      return Class.forName(type.getName(), false, Thread.currentThread().getContextClassLoader()) == type;
    } catch (ClassNotFoundException | LinkageError e) {
      return false;
    }
  }

  /** Returns {@code true} if properties are read from instances of {@code type}: not a JDK class, a map or a list. */
  private static boolean isBean(Class<?> type) {
    if (type.isPrimitive() || type.isArray() || type.isEnum() || type == Object.class
        || Map.class.isAssignableFrom(type) || Iterable.class.isAssignableFrom(type)
        || Number.class.isAssignableFrom(type) || CharSequence.class.isAssignableFrom(type)) {
      return false;
    }
    return !isJdkClass(type);
  }

  private static boolean isJdkClass(Class<?> type) {
    for (String jdkPackage : JDK_PACKAGES) {
      if (type.getName().startsWith(jdkPackage)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the public method that reads the property {@code name} of {@code type}, or {@code null}. Only two kinds of
   * methods are accessors, so that a rule cannot call an arbitrary method by naming it:
   * <ul>
   *   <li>the accessor of a component of a record, which has the name of the component ({@code int age()});
   *   <li>{@code getName()}, or {@code isName()} for a boolean property, of any other class.
   * </ul>
   * A method declared by a JDK class (inherited from a JDK superclass or interface) is never an accessor. The method
   * is only looked up, never invoked.
   */
  private static Method findAccessor(Class<?> type, String name) {
    if (name.isEmpty() || !isBean(type)) {
      return null;
    }
    final Method method = isRecord(type) ? findRecordAccessor(type, name) : findBeanAccessor(type, name);
    if (method == null || method.getParameterCount() != 0 || Modifier.isStatic(method.getModifiers())
        || method.getReturnType() == void.class || isJdkClass(method.getDeclaringClass())
        || OBJECT_METHODS.contains(method.getName())) {
      return null;
    }
    return method;
  }

  /** Core is built for Java 11, which has no record API: a record is a direct subclass of {@code java.lang.Record}. */
  private static boolean isRecord(Class<?> type) {
    final Class<?> superclass = type.getSuperclass();
    return superclass != null && superclass.getName().equals("java.lang.Record");
  }

  /**
   * A record has one private field per component and cannot declare any other instance field, so a component is
   * a field of that name; its accessor is the public method of the same name.
   */
  private static Method findRecordAccessor(Class<?> type, String name) {
    final Field component;
    try {
      component = type.getDeclaredField(name);
    } catch (NoSuchFieldException e) {
      return null;
    }
    if (Modifier.isStatic(component.getModifiers())) {
      return null;
    }
    try {
      final Method accessor = type.getMethod(name);
      return accessor.getDeclaringClass() == type && accessor.getReturnType() == component.getType() ? accessor : null;
    } catch (NoSuchMethodException e) {
      return null;
    }
  }

  private static Method findBeanAccessor(Class<?> type, String name) {
    final String capitalized = Character.toUpperCase(name.charAt(0)) + name.substring(1);
    for (String candidate : new String[] {"get" + capitalized, "is" + capitalized}) {
      final Method method;
      try {
        method = type.getMethod(candidate);
      } catch (NoSuchMethodException e) {
        continue;
      }
      final Class<?> returnType = method.getReturnType();
      final boolean booleanProperty = returnType == boolean.class || returnType == Boolean.class;
      if (candidate.startsWith("is") && !booleanProperty) {
        continue;
      }
      return method;
    }
    return null;
  }
}
