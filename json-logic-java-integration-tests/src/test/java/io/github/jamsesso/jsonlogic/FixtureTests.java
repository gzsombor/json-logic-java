package io.github.jamsesso.jsonlogic;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.assertEquals;

public class FixtureTests {
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final List<Fixture> FIXTURES = readFixtures("fixtures.json", Fixture::fromArray);
  public static <F> List<F> readFixtures(String fileName, Function<JsonNode, F> makeFixture) {
    List<F> fixtures = new ArrayList<>();
    try (InputStream inputStream = FixtureTests.class.getClassLoader().getResourceAsStream(fileName)) {
      for (JsonNode element : MAPPER.readTree(inputStream)) {
        if (element.isArray()) {
          fixtures.add(makeFixture.apply(element));
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return fixtures;
  }

  // numbers become doubles, matching what the evaluator returns
  @SuppressWarnings("unchecked")
  public static Object toJava(Object value) {
    if (value instanceof JsonNode) {
      value = MAPPER.convertValue(value, Object.class);
    }
    if (value instanceof Number) {
      return ((Number) value).doubleValue();
    }
    if (value instanceof Map) {
      ((Map<String, Object>) value).replaceAll((k, v) -> toJava(v));
    }
    if (value instanceof List) {
      ((List<Object>) value).replaceAll(FixtureTests::toJava);
    }
    return value;
  }

  static Stream<Arguments> fixtures() {
    return JsonLogicTestEngines.engines()
        .flatMap(engine -> FIXTURES.stream()
            .map(fixture -> Arguments.of(engine[0], engine[1], fixture)));
  }

  @ParameterizedTest(name = "{0} {2}")
  @MethodSource("fixtures")
  public void testAllFixtures(String label, JsonLogic jsonLogic, Fixture fixture) throws JsonLogicException {
    Object result = jsonLogic.apply(fixture.getJson(), fixture.getData());
    assertEquals(fixture.getExpectedValue(), result,
        String.format("FAIL [%s]: %s\n\t%s", label, fixture.getJson(), fixture.getData()));
  }

  private static class Fixture {
    public static Fixture fromArray(JsonNode array) {
      return new Fixture(array.get(0).toString(), array.get(1), array.get(2));
    }

    private final String json;
    private final Object data;
    private final Object expectedValue;

    private Fixture(String json, JsonNode data, JsonNode expectedValue) {
      this.json = json;
      this.data = toJava(data);
      this.expectedValue = toJava(expectedValue);
    }

    String getJson() {
      return json;
    }

    Object getData() {
      return data;
    }

    Object getExpectedValue() {
      return expectedValue;
    }

    @Override
    public String toString() {
      return json;
    }
  }
}
