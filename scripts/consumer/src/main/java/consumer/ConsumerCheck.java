package consumer;

import com.fasterxml.jackson.databind.JsonNode;
import com.getgist.api.GistClient;
import com.getgist.api.Page;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Clean Java 11 consumer exercising sync/async calls and lazy pagination over loopback. */
public final class ConsumerCheck {
  private ConsumerCheck() {
  }

  public static void main(String[] args) throws Exception {
    String expectedAgent = "gist-api-java/" + System.getProperty("gist.version")
        + " java/" + System.getProperty("java.version");
    AtomicInteger matchingAgents = new AtomicInteger();
    AtomicInteger contactGets = new AtomicInteger();
    AtomicInteger pageOneGets = new AtomicInteger();
    AtomicInteger pageTwoGets = new AtomicInteger();
    AtomicInteger ticketSearches = new AtomicInteger();
    AtomicInteger ticketCreates = new AtomicInteger();
    AtomicInteger ticketUpdates = new AtomicInteger();
    AtomicInteger ticketConversions = new AtomicInteger();

    HttpServer server = HttpServer.create(
        new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/contacts/123", exchange -> {
      contactGets.incrementAndGet();
      if (expectedAgent.equals(exchange.getRequestHeaders().getFirst("User-Agent"))) {
        matchingAgents.incrementAndGet();
      }
      respond(exchange, 200,
          "{\"contact\":{\"id\":123,\"email\":\"loopback@example.com\"}}");
    });
    server.createContext("/contacts", exchange -> {
      String query = exchange.getRequestURI().getRawQuery();
      if (query == null || query.isEmpty()) {
        pageOneGets.incrementAndGet();
        respond(exchange, 200,
            "{\"contacts\":[{\"id\":1},{\"id\":2}],\"pages\":{\"next\":\"/contacts?page=2\"}}");
      } else if ("page=2".equals(query)) {
        pageTwoGets.incrementAndGet();
        respond(exchange, 200,
            "{\"contacts\":[{\"id\":3}],\"pages\":{}}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected query\"]}");
      }
    });
    server.createContext("/ticket_types", exchange -> respond(exchange, 200,
        "{\"ticket_types\":[{\"id\":7,\"name\":\"Refund request\"}]}"));
    server.createContext("/ticket_states", exchange -> respond(exchange, 200,
        "{\"ticket_states\":[{\"id\":3,\"category\":\"submitted\"}]}"));
    server.createContext("/tickets/7", exchange -> {
      if ("PATCH".equals(exchange.getRequestMethod())) {
        String body = new String(
            exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        if ("{\"title\":\"Updated\"}".equals(body)) {
          ticketUpdates.incrementAndGet();
          respond(exchange, 200, "{\"ticket\":{\"id\":7,\"title\":\"Updated\"}}");
        } else {
          respond(exchange, 404, "{\"errors\":[\"unexpected ticket update\"]}");
        }
      } else {
        respond(exchange, 200, "{\"ticket\":{\"id\":7,\"number\":42}}");
      }
    });
    server.createContext("/tickets/search", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("POST".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && "{\"filter_query\":[]}".equals(body)) {
        ticketSearches.incrementAndGet();
        respond(exchange, 200, "{\"tickets\":[{\"id\":7,\"number\":42}],\"pages\":{}}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected ticket search\"]}");
      }
    });
    server.createContext("/tickets", exchange -> {
      if ("POST".equals(exchange.getRequestMethod())) {
        String body = new String(
            exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        if ("{\"ticket_type_id\":10,\"title\":\"Internal\",\"contact\":{\"id\":42}}".equals(body)) {
          ticketCreates.incrementAndGet();
          respond(exchange, 201, "{\"ticket\":{\"id\":11}}");
        } else {
          respond(exchange, 404, "{\"errors\":[\"unexpected ticket create\"]}");
        }
      } else {
        respond(exchange, 200, "{\"tickets\":[{\"id\":7}],\"pages\":{}}");
      }
    });
    server.createContext("/conversations/42/convert", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("POST".equals(exchange.getRequestMethod())
          && "{\"ticket_type_id\":9}".equals(body)) {
        ticketConversions.incrementAndGet();
        respond(exchange, 201, "{\"ticket\":{\"id\":12}}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected ticket conversion\"]}");
      }
    });
    server.start();
    try {
      String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
      try (GistClient client = GistClient.builder()
          .accessToken("consumer-token")
          .baseUrl(baseUrl)
          .openTimeout(Duration.ofSeconds(5))
          .readTimeout(Duration.ofSeconds(5))
          .maxRetries(0)
          .build()) {
        requireContactId(client.contacts().find(123), "find");
        requireContactId(
            client.contacts().findAsync(123).get(5, TimeUnit.SECONDS), "findAsync");
        check(matchingAgents.get() == 2, "expected both requests to send " + expectedAgent);
        check(contactGets.get() == 2,
            "expected two GET /contacts/123 requests, got " + contactGets.get());

        Page first = client.contacts().list();
        List<Integer> ordinaryIds = new ArrayList<>();
        for (JsonNode record : first) {
          ordinaryIds.add(record.get("id").asInt());
        }
        check(ordinaryIds.equals(Arrays.asList(1, 2)),
            "ordinary page iteration returned " + ordinaryIds);
        check(pageOneGets.get() == 1,
            "expected one GET /contacts request, got " + pageOneGets.get());
        check(pageTwoGets.get() == 0,
            "ordinary iteration fetched page two " + pageTwoGets.get() + " times");

        List<Integer> lazyIds = new ArrayList<>();
        for (JsonNode record : first.autoPagingIterable()) {
          lazyIds.add(record.get("id").asInt());
        }
        check(lazyIds.equals(Arrays.asList(1, 2, 3)),
            "lazy traversal returned " + lazyIds);
        check(pageTwoGets.get() == 1,
            "lazy traversal fetched page two " + pageTwoGets.get() + " times, expected once");

        Page ticketTypes = client.ticketTypes().list();
        check(ticketTypes.size() == 1 && ticketTypes.get(0).get("id").asInt() == 7,
            "ticketTypes.list returned " + ticketTypes.records());
        Page ticketTypesAsync = client.ticketTypes().listAsync().get(5, TimeUnit.SECONDS);
        check(ticketTypesAsync.size() == 1 && ticketTypesAsync.get(0).get("id").asInt() == 7,
            "ticketTypes.listAsync returned " + ticketTypesAsync.records());
        Page ticketStates = client.ticketStates().list();
        check(ticketStates.size() == 1 && ticketStates.get(0).get("id").asInt() == 3,
            "ticketStates.list returned " + ticketStates.records());
        JsonNode ticket = client.tickets().find(7);
        check(ticket.get("id").asInt() == 7 && ticket.get("number").asInt() == 42,
            "tickets.find returned " + ticket);
        JsonNode ticketAsync = client.tickets().findAsync(7).get(5, TimeUnit.SECONDS);
        check(ticketAsync.get("id").asInt() == 7 && ticketAsync.get("number").asInt() == 42,
            "tickets.findAsync returned " + ticketAsync);
        Page tickets = client.tickets().list();
        check(tickets.size() == 1 && tickets.get(0).get("id").asInt() == 7,
            "tickets.list returned " + tickets.records());
        Page searchedTickets = client.tickets().search();
        check(searchedTickets.size() == 1
                && searchedTickets.get(0).get("id").asInt() == 7,
            "tickets.search returned " + searchedTickets.records());
        Page searchedTicketsAsync = client.tickets().searchAsync().get(5, TimeUnit.SECONDS);
        check(searchedTicketsAsync.size() == 1
                && searchedTicketsAsync.get(0).get("id").asInt() == 7,
            "tickets.searchAsync returned " + searchedTicketsAsync.records());
        check(ticketSearches.get() == 2,
            "expected two POST /tickets/search requests, got " + ticketSearches.get());
        Map<String, Object> internal = new LinkedHashMap<>();
        internal.put("ticket_type_id", 10);
        internal.put("title", "Internal");
        internal.put("contact", Map.of("id", 42));
        JsonNode createdTicket = client.tickets().create(internal);
        check(createdTicket.get("id").asInt() == 11,
            "tickets.create returned " + createdTicket);
        JsonNode createdTicketAsync = client.tickets()
            .createAsync(internal).get(5, TimeUnit.SECONDS);
        check(createdTicketAsync.get("id").asInt() == 11,
            "tickets.createAsync returned " + createdTicketAsync);
        check(ticketCreates.get() == 2,
            "expected two POST /tickets requests, got " + ticketCreates.get());
        JsonNode convertedTicket = client.conversations()
            .convertToTicket(42, Map.of("ticket_type_id", 9));
        check(convertedTicket.get("id").asInt() == 12,
            "conversations.convertToTicket returned " + convertedTicket);
        JsonNode convertedTicketAsync = client.conversations()
            .convertToTicketAsync(42, Map.of("ticket_type_id", 9))
            .get(5, TimeUnit.SECONDS);
        check(convertedTicketAsync.get("id").asInt() == 12,
            "conversations.convertToTicketAsync returned " + convertedTicketAsync);
        check(ticketConversions.get() == 2,
            "expected two POST /conversations/42/convert requests, got "
                + ticketConversions.get());
        JsonNode updatedTicket = client.tickets().update(7, Map.of("title", "Updated"));
        check(updatedTicket.get("id").asInt() == 7
                && "Updated".equals(updatedTicket.path("title").asText()),
            "tickets.update returned " + updatedTicket);
        JsonNode updatedTicketAsync = client.tickets()
            .updateAsync(7, Map.of("title", "Updated")).get(5, TimeUnit.SECONDS);
        check(updatedTicketAsync.get("id").asInt() == 7
                && "Updated".equals(updatedTicketAsync.path("title").asText()),
            "tickets.updateAsync returned " + updatedTicketAsync);
        check(ticketUpdates.get() == 2,
            "expected two PATCH /tickets/7 requests, got " + ticketUpdates.get());
      }
      System.out.println("CONSUMER CHECK OK: id=123 sync/async, ticket reads, search and writes "
          + "sync/async, lazy page two fetched once, java=" + System.getProperty("java.version"));
    } finally {
      server.stop(0);
    }
  }

  private static void requireContactId(JsonNode contact, String label) {
    if (contact == null || !contact.isObject()) {
      throw new AssertionError(label + " did not return a JSON object: " + contact);
    }
    JsonNode id = contact.get("id");
    if (id == null || !id.isNumber() || id.asInt() != 123) {
      throw new AssertionError(label + " did not expose numeric id 123 directly: " + contact);
    }
  }

  private static void check(boolean condition, String message) {
    if (!condition) {
      throw new AssertionError(message);
    }
  }

  private static void respond(HttpExchange exchange, int status, String body) throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    try (OutputStream output = exchange.getResponseBody()) {
      output.write(bytes);
    }
  }
}
