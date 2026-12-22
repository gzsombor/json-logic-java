package io.github.jamsesso.jsonlogic.compiler.classfile;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.jamsesso.jsonlogic.ast.JsonLogicParser;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicEvaluator;
import java.lang.constant.ClassDesc;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The class generated for a rule specialized for a data class calls the accessors of the class. */
public class SpecializedBytecodeTest {
  public record Customer(String name, Address address) {}

  public record Address(String city) {}

  private static String constantPool(String rule, Class<?> dataType) throws Exception {
    final ClassDesc generated = ClassDesc.of(
        ClassFileJsonLogicCompiler.GENERATED_PACKAGE, ClassFileJsonLogicCompiler.classNameFor(rule));
    final JsonLogicEvaluator evaluator = JsonLogicEvaluator.withOperations(List.of(), Set.of());
    final byte[] bytes = new ClassFileJsonLogicCompiler(evaluator, true, false)
        .generateClass(generated, JsonLogicParser.parse(rule), dataType);
    return new String(bytes, StandardCharsets.ISO_8859_1);
  }

  @Test
  public void referencesTheAccessors() throws Exception {
    final String pool = constantPool("{\"var\":\"address.city\"}", Customer.class);
    assertTrue(pool.contains("read$0"), pool);
    assertTrue(pool.contains("address"), pool);
    assertTrue(pool.contains("city"), pool);
    assertTrue(pool.contains(Customer.class.getName().replace('.', '/')), pool);
  }

  @Test
  public void unspecializedRuleHasNoReaders() throws Exception {
    assertFalse(constantPool("{\"var\":\"address.city\"}", Object.class).contains("read$"));
    assertFalse(constantPool("{\"var\":\"nothing\"}", Customer.class).contains("read$"));
  }
}
