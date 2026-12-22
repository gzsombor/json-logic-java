package io.github.jamsesso.jsonlogic.compiler.model;

import java.util.List;
import java.util.Map;

/** Data record of the specialization scenarios: its components are read with the record accessors. */
public record Customer(
    String name, int age, boolean member, Address address, Map<String, Object> attributes, List<String> tags) {}
