package io.github.jamsesso.jsonlogic;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.fasterxml.jackson.databind.JsonNode;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class JsonLogicConformanceTests {
  private static final List<ConformanceFixture> FIXTURES = FixtureTests.readFixtures("jsonlogic-tests.json", ConformanceFixture::fromArray);

  @ParameterizedTest(name = "{0}")
  @MethodSource("io.github.jamsesso.jsonlogic.JsonLogicTestEngines#engines")
  public void testAllConformanceFixtures(String label, JsonLogic jsonLogic) {
    List<ConformanceTestResult> failures = new ArrayList<>();

    for (ConformanceFixture fixture : FIXTURES) {
      try {
        Object result = jsonLogic.apply(fixture.getJson(), fixture.getData());

        if (!Objects.equals(result, fixture.getExpectedValue())) {
          failures.add(new ConformanceTestResult(fixture, result));
        }
      }
      catch (JsonLogicException e) {
        failures.add(new ConformanceTestResult(fixture, e));
      }
    }

    for (ConformanceTestResult testResult : failures) {
      Object actual = testResult.getResult();
      ConformanceFixture fixture = testResult.getFixture();

      System.out.println(String.format("FAIL [%s]: %s\n\t%s\n\tExpected: %s Got: %s\n",
        label, fixture.getJson(), fixture.getData(),
        fixture.getExpectedValue(), actual instanceof Exception ? ((Exception) actual).getMessage() : actual));
    }

    assertEquals(0, failures.size(),
        String.format("[%s] %d/%d conformance test failures!", label, failures.size(), FIXTURES.size()));
  }

  private static class ConformanceFixture {
    public static ConformanceFixture fromArray(JsonNode array) {
      return new ConformanceFixture(array.get(0).toString(), array.get(1), array.get(2));
    }

    private final String json;
    private final Object data;
    private final Object expectedValue;

    private ConformanceFixture(String json, JsonNode data, JsonNode expectedValue) {
      this.json = json;
      this.data = FixtureTests.toJava(data);
      this.expectedValue = FixtureTests.toJava(expectedValue);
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
  }

  private static class ConformanceTestResult {
    private final ConformanceFixture fixture;
    private final Object result;

    private ConformanceTestResult(ConformanceFixture fixture, Object result) {
      this.fixture = fixture;
      this.result = result;
    }

    ConformanceFixture getFixture() {
      return fixture;
    }

    Object getResult() {
      return result;
    }
  }
}
