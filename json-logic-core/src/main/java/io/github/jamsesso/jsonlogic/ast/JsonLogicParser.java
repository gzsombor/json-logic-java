package io.github.jamsesso.jsonlogic.ast;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the AST directly from the token stream, without an intermediate JSON tree.
 */
public final class JsonLogicParser {
  private static final JsonFactory FACTORY = new JsonFactory();
  // most json-logic arrays have 1-3 elements; keeps cached asts from retaining unused slots
  private static final int ARRAY_CAPACITY = 2;

  private JsonLogicParser() {
    // Utility class has no public constructor.
  }

  public static JsonLogicNode parse(String json) throws JsonLogicParseException {
    try (JsonParser parser = FACTORY.createParser(json)) {
      // blank input parses to null
      if (parser.nextToken() == null) {
        return JsonLogicNull.NULL;
      }
      JsonLogicNode node = parse(parser, false);
      if (parser.nextToken() != null) {
        throw new JsonLogicParseException("unexpected trailing content");
      }
      return node;
    } catch (JsonLogicParseException e) {
      e.prependPartialJsonPath("$");
      throw e;
    } catch (IOException e) {
      throw new JsonLogicParseException(e, "$");
    }
  }

  // parses the value at the parser's current token, leaving the parser on its last token
  private static JsonLogicNode parse(JsonParser parser, boolean allowObjectLiteral)
      throws IOException, JsonLogicParseException {
    switch (parser.currentToken()) {
      case VALUE_NULL:
        return JsonLogicNull.NULL;
      case VALUE_STRING:
        return new JsonLogicString(parser.getText());
      case VALUE_NUMBER_INT: {
        double value = parser.getDoubleValue();
        // integer -0 parses to 0; text is only read in that rare case
        return new JsonLogicNumber(value == 0 && parser.getTextCharacters()[parser.getTextOffset()] == '-' ? -0.0 : value);
      }
      case VALUE_NUMBER_FLOAT:
        return new JsonLogicNumber(parser.getDoubleValue());
      case VALUE_TRUE:
        return JsonLogicBoolean.TRUE;
      case VALUE_FALSE:
        return JsonLogicBoolean.FALSE;
      case START_ARRAY:
        return parseArray(parser, false);
      case START_OBJECT:
        return parseObject(parser, allowObjectLiteral);
      default:
        throw new JsonLogicParseException("unexpected token " + parser.currentToken());
    }
  }

  private static JsonLogicArray parseArray(JsonParser parser, boolean allowObjectLiterals)
      throws IOException, JsonLogicParseException {
    List<JsonLogicNode> elements = new ArrayList<>(ARRAY_CAPACITY);
    int index = 0;

    while (parser.nextToken() != JsonToken.END_ARRAY) {
      try {
        elements.add(parse(parser, allowObjectLiterals));
      } catch (JsonLogicParseException e) {
        e.prependPartialJsonPath("[" + index + "]");
        throw e;
      }
      index++;
    }

    return new JsonLogicArray(elements);
  }

  private static JsonLogicNode parseObject(JsonParser parser, boolean allowObjectLiteral)
      throws IOException, JsonLogicParseException {
    if (parser.nextToken() == JsonToken.END_OBJECT) {
      throw keyCountError(0, "");
    }

    String key = parser.currentName();
    parser.nextToken();

    // operation vs object literal is only known after the first value; parse it permissively, then validate
    boolean ifArguments = ("if".equals(key) || "?:".equals(key)) && parser.currentToken() == JsonToken.START_ARRAY;
    JsonLogicNode first;
    try {
      first = ifArguments ? parseArray(parser, true) : parse(parser, allowObjectLiteral);
    } catch (JsonLogicParseException e) {
      e.prependPartialJsonPath("." + key);
      throw e;
    }

    boolean operation = parser.nextToken() == JsonToken.END_OBJECT;
    if (!operation && !allowObjectLiteral) {
      int keys = 1;
      do {
        keys++;
        parser.nextToken();
        parser.skipChildren();
      } while (parser.nextToken() != JsonToken.END_OBJECT);
      throw keyCountError(keys, "");
    }

    if (ifArguments) {
      rejectObjectLiterals((JsonLogicArray) first, operation, key);
    } else if (operation && first instanceof JsonLogicObject) {
      throw keyCountError(((JsonLogicObject) first).getEntries().size(), "." + key);
    }

    if (operation) {
      return toOperation(key, first);
    }

    Map<String, JsonLogicNode> entries = new LinkedHashMap<>();
    entries.put(key, first);
    do {
      String objectKey = parser.currentName();
      parser.nextToken();
      try {
        entries.put(objectKey, parse(parser, true));
      } catch (JsonLogicParseException e) {
        e.prependPartialJsonPath("." + objectKey);
        throw e;
      }
    } while (parser.nextToken() != JsonToken.END_OBJECT);

    return new JsonLogicObject(entries);
  }

  // if/?: operations allow object literals in result positions and a trailing else; other arrays don't
  private static void rejectObjectLiterals(JsonLogicArray array, boolean ifOperation, String key)
      throws JsonLogicParseException {
    int size = array.size();
    for (int i = 0; i < size; i++) {
      boolean allowed = ifOperation && (i % 2 == 1 || (i > 0 && i == size - 1 && size % 2 == 1));
      if (!allowed && array.get(i) instanceof JsonLogicObject) {
        throw keyCountError(((JsonLogicObject) array.get(i)).getEntries().size(), "." + key + "[" + i + "]");
      }
    }
  }

  private static JsonLogicParseException keyCountError(int keys, String jsonPath) {
    return new JsonLogicParseException("objects must have exactly 1 key defined, found " + keys, jsonPath);
  }

  private static JsonLogicNode toOperation(String key, JsonLogicNode argumentNode) {
    // Always coerce single-argument operations into a JsonLogicArray with a single element.
    JsonLogicArray arguments = argumentNode instanceof JsonLogicArray
        ? (JsonLogicArray) argumentNode
        : new JsonLogicArray(Collections.singletonList(argumentNode));

    // Special case for variable handling
    if ("var".equals(key)) {
      JsonLogicNode defaultValue = arguments.size() > 1 ? arguments.get(1) : JsonLogicNull.NULL;
      return new JsonLogicVariable(arguments.size() < 1 ? JsonLogicNull.NULL : arguments.get(0), defaultValue);
    }

    // Handle regular operations
    return new JsonLogicOperation(key, arguments);
  }
}
