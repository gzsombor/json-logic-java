package io.github.jamsesso.jsonlogic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.jamsesso.jsonlogic.compiler.Extension;
import io.github.jamsesso.jsonlogic.compiler.JsonLogicCompiler;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

public class ExtensionTests {
  private static final String ENGINES = "io.github.jamsesso.jsonlogic.JsonLogicTestEngines#builders";

  private static JsonLogic withExtensions(JsonLogicCompiler.Builder builder) {
    return new JsonLogic(builder.enableExtension(Extension.STARTS_WITH).enableExtension(Extension.ENDS_WITH).build());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void startsWith(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = withExtensions(builder);
    final String rule = "{\"starts_with\":[{\"var\":\"a\"},{\"var\":\"b\"}]}";
    assertEquals(true, jsonLogic.apply(rule, Map.of("a", "foobar", "b", "foo")));
    assertEquals(false, jsonLogic.apply(rule, Map.of("a", "foobar", "b", "bar")));
    assertNull(jsonLogic.apply(rule, Map.of("a", "foobar", "b", 1.0)));
    assertNull(jsonLogic.apply(rule, Map.of("a", "foobar")));
    assertNull(jsonLogic.apply("{\"starts_with\":[\"foobar\"]}", null));
    assertEquals(true, jsonLogic.apply("{\"starts_with\":[\"foobar\",\"foo\"]}", null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void endsWith(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = withExtensions(builder);
    final String rule = "{\"ends_with\":[{\"var\":\"a\"},{\"var\":\"b\"}]}";
    assertEquals(true, jsonLogic.apply(rule, Map.of("a", "foobar", "b", "bar")));
    assertEquals(false, jsonLogic.apply(rule, Map.of("a", "foobar", "b", "foo")));
    assertNull(jsonLogic.apply(rule, Map.of("a", 1.0, "b", "bar")));
    assertNull(jsonLogic.apply("{\"ends_with\":[\"a\",\"b\",\"c\"]}", null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void disabledByDefault(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = new JsonLogic(builder.enableExtension(Extension.ENDS_WITH).build());
    assertEquals(true, jsonLogic.apply("{\"ends_with\":[\"foobar\",\"bar\"]}", null));
    assertThrows(Exception.class, () -> jsonLogic.apply("{\"starts_with\":[\"foobar\",\"foo\"]}", null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void singleArrayArgumentIsUnpacked(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = withExtensions(builder);
    assertEquals(true, jsonLogic.apply("{\"starts_with\":{\"var\":\"pair\"}}", Map.of("pair", List.of("foobar", "foo"))));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void customOperationReplacesExtension(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = new JsonLogic(builder
        .enableExtension(Extension.STARTS_WITH)
        .addOperation("starts_with", args -> "custom")
        .build());
    assertEquals("custom", jsonLogic.apply("{\"starts_with\":[\"foobar\",\"foo\"]}", null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(ENGINES)
  public void customOperationWithoutExtension(String name, JsonLogicCompiler.Builder builder) throws JsonLogicException {
    JsonLogic jsonLogic = new JsonLogic(builder.addOperation("ends_with", args -> "custom").build());
    assertEquals("custom", jsonLogic.apply("{\"ends_with\":[\"foobar\",\"bar\"]}", null));
  }
}
