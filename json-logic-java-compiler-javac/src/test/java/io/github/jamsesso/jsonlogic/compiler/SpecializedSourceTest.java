package io.github.jamsesso.jsonlogic.compiler;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.jamsesso.jsonlogic.ast.JsonLogicParser;
import org.junit.jupiter.api.Test;

/** The source generated for a rule specialized for a data class calls the accessors of the class. */
public class SpecializedSourceTest {
  public static class Customer {
    public String getName() {
      return "Sam";
    }

    public int getAge() {
      return 30;
    }

    public Address getAddress() {
      return new Address();
    }
  }

  public static class Address {
    public String getCity() {
      return "Budapest";
    }
  }

  private static String generate(String rule, Class<?> dataType) throws Exception {
    return new RuleSourceGenerator().generate(JsonLogicParser.parse(rule), "TestRule", dataType);
  }

  @Test
  public void callsTheAccessorsAlongThePath() throws Exception {
    final String source = generate("{\"var\":\"address.city\"}", Customer.class);
    final String customer = Customer.class.getCanonicalName();
    final String address = Address.class.getCanonicalName();
    assertTrue(source.contains("((" + customer + ") data).getAddress()"), source);
    assertTrue(source.contains("return value0.getCity();"), source);
    assertTrue(source.contains("final " + address + " value0"), source);
  }

  @Test
  public void numbersAreReadAsDoubles() throws Exception {
    final String source = generate("{\"var\":\"age\"}", Customer.class);
    assertTrue(source.contains("JsonLogicEvaluator.transform(((" + Customer.class.getCanonicalName()
        + ") data).getAge())"), source);
  }

  @Test
  public void restOfThePathIsResolvedAtRunTime() throws Exception {
    final String source = generate("{\"var\":\"address.zip.code\"}", Customer.class);
    assertTrue(source.contains("resolveVarChecked(value0, \"zip.code\", defaultValue)"), source);
  }

  @Test
  public void unspecializedRuleReadsGenerically() throws Exception {
    final String source = generate("{\"var\":\"address.city\"}", Object.class);
    assertFalse(source.contains(".getAddress()"), source);
    assertTrue(source.contains("resolveVarChecked(data, \"address.city\", null)"), source);
  }

  @Test
  public void unknownKeysStayGeneric() throws Exception {
    final String source = generate("{\"var\":\"nothing\"}", Customer.class);
    assertTrue(source.contains("resolveVarChecked(data, \"nothing\", null)"), source);
    assertFalse(source.contains("read$"), source);
  }
}
