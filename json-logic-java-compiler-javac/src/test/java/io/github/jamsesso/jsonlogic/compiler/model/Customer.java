package io.github.jamsesso.jsonlogic.compiler.model;

import java.util.List;
import java.util.Map;

/** Data class of the specialization scenarios: a class reads its properties with getters (records: see jep484). */
public class Customer {
  public String getName() {
    return "Sam";
  }

  public int getAge() {
    return 30;
  }

  public boolean isMember() {
    return true;
  }

  public Address getAddress() {
    return new Address();
  }

  public Map<String, Object> getAttributes() {
    return Map.of("color", "red");
  }

  public List<String> getTags() {
    return List.of("a", "b");
  }
}
