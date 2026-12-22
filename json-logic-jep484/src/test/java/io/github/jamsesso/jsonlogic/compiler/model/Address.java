package io.github.jamsesso.jsonlogic.compiler.model;

/** Data class of the specialization scenarios: a class reads its properties with getters. */
public class Address {
  public String getCity() {
    return "Budapest";
  }

  public Country getCountry() {
    return () -> "HU";
  }

  public boolean isDomestic() {
    return true;
  }
}
