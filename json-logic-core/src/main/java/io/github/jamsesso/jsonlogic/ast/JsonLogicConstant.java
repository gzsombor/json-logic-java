package io.github.jamsesso.jsonlogic.ast;

/**
 * A value that is known when the rule is compiled but has no JSON literal form (a list, a map or any other object).
 * The parser never produces it: it replaces a {@code var} read of a compile-time constant, and evaluates to the
 * constant value itself.
 */
public final class JsonLogicConstant implements JsonLogicNode {
  private final Object value;

  public JsonLogicConstant(Object value) {
    this.value = value;
  }

  @Override
  public JsonLogicNodeType getType() {
    return JsonLogicNodeType.CONSTANT;
  }

  public Object getValue() {
    return value;
  }
}
