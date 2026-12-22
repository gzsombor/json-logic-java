package io.github.jamsesso.jsonlogic.compiler;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.jamsesso.jsonlogic.ast.JsonLogicParseException;
import io.github.jamsesso.jsonlogic.ast.JsonLogicParser;
import io.github.jamsesso.jsonlogic.ast.JsonLogicNode;
import io.github.jamsesso.jsonlogic.evaluator.JsonLogicEvaluator;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Parametrized golden-file test: for every *.json scenario under
 * src/test/resources/scenarios/ (and its error/ subdirectory) the generator
 * output must exactly match the sibling *.java file.
 *
 * <p>The scenarios under scenarios/extensions/ are generated with every {@link Extension} enabled.
 *
 * <p>The scenarios under scenarios/constants/ show the constant folding: each one is a
 * {@code {"rule": ..., "constants": {...}}} object, and the rule is compiled with the constants bound.
 *
 * <p>The scenarios under scenarios/specialized/ show the accessor calls: each one is a
 * {@code {"rule": ..., "type": "<class name>"}} object, and the rule is generated for data of that class.
 */
public class RuleSourceGeneratorScenarioTest {

  static Stream<Object[]> scenarios() throws IOException {
    List<Object[]> params = new ArrayList<>();
    addScenariosFrom("scenarios", params);
    addScenariosFrom("scenarios/error", params);
    addScenariosFrom("scenarios/constants", params);
    addScenariosFrom("scenarios/extensions", params);
    addScenariosFrom("scenarios/specialized", params);
    return params.stream();
  }

  private static void addScenariosFrom(String resource, List<Object[]> params) throws IOException {
    URL dir = RuleSourceGeneratorScenarioTest.class.getClassLoader().getResource(resource);
    if (dir == null) return;
    Path scenariosDir = Paths.get(dir.getPath());
    Files.list(scenariosDir)
        .filter(p -> p.toString().endsWith(".json"))
        .sorted()
        .forEach(jsonPath -> {
          String base = jsonPath.getFileName().toString().replace(".json", "");
          Path javaPath = jsonPath.resolveSibling(base + ".java");
          params.add(new Object[]{base, jsonPath, javaPath});
        });
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("scenarios")
  public void generatedSourceMatchesFixture(String scenarioName, Path jsonPath, Path javaPath) throws Exception {
    String json = new String(Files.readAllBytes(jsonPath), StandardCharsets.UTF_8).trim();
    final String scenarioType = jsonPath.getParent().getFileName().toString();
    Class<?> dataType = Object.class;
    JsonLogicNode node;
    if ("constants".equals(scenarioType)) {
      node = parseWithConstants(json);
    } else if ("specialized".equals(scenarioType)) {
      final JsonNode scenario = new ObjectMapper().readTree(json);
      dataType = Class.forName(scenario.get("type").asText());
      node = JsonLogicParser.parse(scenario.get("rule").toString());
    } else {
      node = JsonLogicParser.parse(json);
    }
    RuleSourceGenerator generator = "extensions".equals(jsonPath.getParent().getFileName().toString())
        ? new RuleSourceGenerator(JsonLogicEvaluator.withOperations(List.of(), EnumSet.allOf(Extension.class))::isOverridden)
        : new RuleSourceGenerator();
    String actualSource = generator.generate(node, "TestRule", dataType);

    if (!Files.exists(javaPath)) {
      Path sourcePath = toSourcePath(javaPath);
      Files.writeString(sourcePath, actualSource, StandardCharsets.UTF_8);
      fail("Created missing fixture (re-run to verify): " + sourcePath);
    }

    String expectedSource = new String(Files.readAllBytes(javaPath), StandardCharsets.UTF_8);
    assertEquals(
        expectedSource.stripTrailing(),
        actualSource.stripTrailing(),
        "Generated source mismatch for scenario: " + scenarioName);
  }

  private static JsonLogicNode parseWithConstants(String scenarioJson) throws JsonLogicParseException, IOException {
    final ObjectMapper mapper = new ObjectMapper();
    final JsonNode scenario = mapper.readTree(scenarioJson);
    final Map<String, Object> constants = mapper.convertValue(
        scenario.get("constants"), new TypeReference<Map<String, Object>>() {});
    return JsonLogicCompiler.builder().compilation(false).build()
        .parse(scenario.get("rule").toString(), constants);
  }

  private static Path toSourcePath(Path buildPath) {
    return Paths.get(buildPath.toString()
        .replace("/build/resources/test/", "/src/test/resources/"));
  }
}
