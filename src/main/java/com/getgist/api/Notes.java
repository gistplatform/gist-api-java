package com.getgist.api;

/** Shared notes resource bound to the contacts or companies parent path. */
public final class Notes extends Resource {
  private final String parent;

  Notes(Transport transport, String parent) {
    super(transport);
    if (!"contacts".equals(parent) && !"companies".equals(parent)) {
      throw new IllegalArgumentException("parent must be contacts or companies");
    }
    this.parent = parent;
  }

  String parent() {
    return parent;
  }

  String parentName() {
    return "contacts".equals(parent) ? "contact_id" : "company_id";
  }
}
