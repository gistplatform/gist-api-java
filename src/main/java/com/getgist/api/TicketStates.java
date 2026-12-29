package com.getgist.api;

import java.util.concurrent.CompletableFuture;

/** Ticket states resource: one single-page list including archived states. */
public final class TicketStates extends Resource {
  TicketStates(Transport transport) {
    super(transport);
  }

  public Page list() {
    return listAt("/ticket_states", null, "ticket_states");
  }

  public CompletableFuture<Page> listAsync() {
    return listAtAsync("/ticket_states", null, "ticket_states");
  }
}
