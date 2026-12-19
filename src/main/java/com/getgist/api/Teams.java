package com.getgist.api;

import java.util.concurrent.CompletableFuture;

/** Teams resource; exposes the public GET list seam implemented by the core. */
public final class Teams extends Resource {
  Teams(Transport transport) {
    super(transport);
  }

  public Page list() {
    return listAt("/teams", null, "teams");
  }

  public CompletableFuture<Page> listAsync() {
    return listAtAsync("/teams", null, "teams");
  }
}
