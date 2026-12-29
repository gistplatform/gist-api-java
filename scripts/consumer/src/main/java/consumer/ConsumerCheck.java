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
    AtomicInteger articleRedirectLists = new AtomicInteger();
    AtomicInteger articleRedirectFinds = new AtomicInteger();
    AtomicInteger articleRedirectCreates = new AtomicInteger();
    AtomicInteger articleRedirectUpdates = new AtomicInteger();
    AtomicInteger articleRedirectDeletes = new AtomicInteger();
    AtomicInteger collectionContentsReads = new AtomicInteger();
    AtomicInteger collectionContentsUpdates = new AtomicInteger();
    AtomicInteger helpCenterContentsReads = new AtomicInteger();
    AtomicInteger helpCenterContentsUpdates = new AtomicInteger();
    AtomicInteger ticketSearches = new AtomicInteger();
    AtomicInteger ticketCreates = new AtomicInteger();
    AtomicInteger ticketUpdates = new AtomicInteger();
    AtomicInteger ticketConversions = new AtomicInteger();
    AtomicInteger ticketMessages = new AtomicInteger();
    AtomicInteger ticketNotes = new AtomicInteger();
    AtomicInteger ticketAssignments = new AtomicInteger();
    AtomicInteger ticketStatusChanges = new AtomicInteger();
    AtomicInteger ticketLinks = new AtomicInteger();
    AtomicInteger ticketUnlinks = new AtomicInteger();
    AtomicInteger ticketShares = new AtomicInteger();
    AtomicInteger ticketDeletes = new AtomicInteger();
    AtomicInteger ideaLists = new AtomicInteger();
    AtomicInteger ideaFinds = new AtomicInteger();
    AtomicInteger ideaCreates = new AtomicInteger();
    AtomicInteger ideaUpdates = new AtomicInteger();
    AtomicInteger ideaPreviews = new AtomicInteger();
    AtomicInteger ideaChanges = new AtomicInteger();
    AtomicInteger ideaIssueLists = new AtomicInteger();
    AtomicInteger ideaIssueSearches = new AtomicInteger();
    AtomicInteger ideaIssueCreates = new AtomicInteger();
    AtomicInteger ideaIssueUpdates = new AtomicInteger();
    AtomicInteger ideaIssueRefreshes = new AtomicInteger();
    AtomicInteger ideaIssueStatusEvents = new AtomicInteger();
    AtomicInteger ideaIssueUnlinks = new AtomicInteger();
    AtomicInteger insightLists = new AtomicInteger();
    AtomicInteger insightFinds = new AtomicInteger();
    AtomicInteger insightCreates = new AtomicInteger();
    AtomicInteger insightUpdates = new AtomicInteger();
    AtomicInteger insightExtractions = new AtomicInteger();
    AtomicInteger insightExtractionFetches = new AtomicInteger();
    AtomicInteger boardLists = new AtomicInteger();
    AtomicInteger boardFinds = new AtomicInteger();
    AtomicInteger roadmapLists = new AtomicInteger();
    AtomicInteger roadmapFinds = new AtomicInteger();
    AtomicInteger postLists = new AtomicInteger();
    AtomicInteger postFinds = new AtomicInteger();
    AtomicInteger postCreates = new AtomicInteger();
    AtomicInteger postUpdates = new AtomicInteger();
    AtomicInteger postPreviews = new AtomicInteger();
    AtomicInteger postPublishes = new AtomicInteger();
    AtomicInteger postUnpublishes = new AtomicInteger();
    AtomicInteger postStatusPreviews = new AtomicInteger();
    AtomicInteger postStatusChanges = new AtomicInteger();
    AtomicInteger newsItemShippingPreviews = new AtomicInteger();
    String boardResponse = "{\"board\":{\"id\":3,\"name\":\"Feature requests\"}}";
    String roadmapPostResponse =
        "{\"post\":{\"id\":7,\"title\":\"Export filtered reports\","
            + "\"body_html\":\"<p>Download the selected rows.</p>\","
            + "\"board_id\":3,\"status\":\"planned\",\"votes\":12,"
            + "\"published_at\":\"2026-12-20T10:00:00.000Z\"}}";
    String draftPost =
        "{\"id\":7,\"idea_id\":42,\"state\":\"draft\",\"version\":2,"
            + "\"status\":\"planned\","
            + "\"draft\":{\"title\":\"Export filtered report\","
            + "\"body_html\":\"<p>Download the selected rows.</p>\","
            + "\"board_id\":3,\"assignee_id\":5},"
            + "\"live\":null,\"votes\":12}";
    String updatedPost =
        "{\"id\":7,\"idea_id\":42,\"state\":\"draft\",\"version\":3,"
            + "\"status\":\"planned\","
            + "\"draft\":{\"title\":\"Export filtered reports\","
            + "\"body_html\":\"<p>Download the selected rows.</p>\","
            + "\"board_id\":null,\"assignee_id\":null},"
            + "\"live\":null,\"votes\":12}";
    String postPreview =
        "{\"post\":" + draftPost + ",\"status\":\"planned\",\"idea_status\":\"open\","
            + "\"audience\":{\"news_center_id\":null,\"ideas_on\":true,\"roadmap_on\":true,"
            + "\"show_considering\":false,\"site_live\":false},"
            + "\"names\":[],\"image_alts\":[],\"links\":[],\"images\":0,"
            + "\"review\":\"post-review-token-7\"}";
    String publishedPost =
        "{\"id\":7,\"idea_id\":42,\"state\":\"published\",\"version\":3,"
            + "\"status\":\"planned\","
            + "\"draft\":{\"title\":\"Export filtered report\","
            + "\"body_html\":\"<p>Download the selected rows.</p>\","
            + "\"board_id\":3,\"assignee_id\":5},"
            + "\"live\":{\"title\":\"Export filtered report\","
            + "\"body_html\":\"<p>Download the selected rows.</p>\","
            + "\"board_id\":3,\"assignee_id\":5},"
            + "\"votes\":12}";
    String unpublishedPost =
        "{\"id\":8,\"idea_id\":57,\"state\":\"unpublished\",\"version\":5,"
            + "\"status\":\"in_progress\","
            + "\"draft\":{\"title\":\"Scheduled exports\","
            + "\"body_html\":\"<p>Run exports on a schedule.</p>\","
            + "\"board_id\":3,\"assignee_id\":null},"
            + "\"live\":{\"title\":\"Scheduled exports\","
            + "\"body_html\":\"<p>Run exports on a schedule.</p>\","
            + "\"board_id\":3,\"assignee_id\":null},"
            + "\"votes\":8}";
    String statusPreview =
        "{\"topic_id\":57,\"idea\":\"planned\",\"next_idea\":\"planned\","
            + "\"post\":\"in_progress\",\"next_post\":\"planned\","
            + "\"state\":\"published\",\"live_title\":\"Scheduled exports\","
            + "\"can_update_both\":true,\"notification\":\"followers\","
            + "\"review\":\"status-review-token-8\",\"stops_release\":false,"
            + "\"shared_release\":false}";
    String changedStatusPost =
        "{\"id\":8,\"idea_id\":57,\"state\":\"published\",\"version\":5,"
            + "\"status\":\"planned\","
            + "\"draft\":{\"title\":\"Scheduled exports\","
            + "\"body_html\":\"<p>Run exports on a schedule.</p>\","
            + "\"board_id\":3,\"assignee_id\":null},"
            + "\"live\":{\"title\":\"Scheduled exports\","
            + "\"body_html\":\"<p>Run exports on a schedule.</p>\","
            + "\"board_id\":3,\"assignee_id\":null},"
            + "\"votes\":8}";
    String newsShippingPreview =
        "{\"review\":\"shipping-review-token-3\","
            + "\"changes\":["
            + "{\"topic_id\":42,\"idea\":\"open\",\"next_idea\":\"shipped\","
            + "\"post\":\"planned\",\"next_post\":\"planned\",\"state\":\"published\","
            + "\"live_title\":\"Export reports\",\"can_update_both\":true,"
            + "\"notification\":\"followers\",\"stops_release\":false,"
            + "\"shared_release\":false,\"server_note\":\"kept\"},"
            + "{\"topic_id\":57,\"idea\":\"planned\",\"next_idea\":\"shipped\","
            + "\"post\":null,\"next_post\":null,\"state\":null,"
            + "\"live_title\":null,\"can_update_both\":false,"
            + "\"notification\":\"none\",\"stops_release\":false,"
            + "\"shared_release\":false,\"server_note\":\"kept-57\"}],"
            + "\"server_extra\":\"kept\"}";
    String insightResponse =
        "{\"insight\":{\"id\":42,\"origin\":\"external\",\"quote\":\"Export all results\","
            + "\"kind\":\"asked\",\"said_at\":\"2026-12-01T09:00:00.000Z\","
            + "\"source_name\":\"Requests\","
            + "\"source_url\":\"https://example.org/cases/12\","
            + "\"external_id\":\"case-12\",\"conversation_id\":null,"
            + "\"message_id\":null,\"quote_start\":null,\"quote_length\":null,"
            + "\"idea_id\":7,\"contact_id\":9,\"found_by_ai\":false}}";
    String clearedInsightResponse =
        "{\"insight\":{\"id\":42,\"origin\":\"external\",\"quote\":\"Export all results\","
            + "\"kind\":\"asked\",\"said_at\":\"2026-12-01T09:00:00.000Z\","
            + "\"source_name\":\"Requests\",\"source_url\":null,"
            + "\"external_id\":\"case-12\",\"conversation_id\":null,"
            + "\"message_id\":null,\"quote_start\":null,\"quote_length\":null,"
            + "\"idea_id\":null,\"contact_id\":9,\"found_by_ai\":false}}";
    String extractionResponse = "{\"extraction\":{\"status\":\"queued\"}}";
    String completedExtractionResponse =
        "{\"extraction\":{\"status\":\"completed\","
            + "\"candidates\":[{\"quote\":\"Need a calendar\"}]}}";
    String updatedIssuesResponse =
        "{\"issues\":[{\"id\":7,\"provider\":\"linear\",\"identifier\":\"ENG-7\","
            + "\"title\":\"Export reports\","
            + "\"url\":\"https://linear.app/acme/issue/ENG-7\","
            + "\"state\":\"In Progress\",\"state_type\":\"started\",\"sync\":false,"
            + "\"updated_at\":\"2026-12-01T09:00:00.000Z\"}],"
            + "\"providers\":[{\"provider\":\"app-27\",\"name\":\"Acme Issues\","
            + "\"revision\":\"r1\",\"states\":[\"open\",\"started\"],\"enabled\":true,"
            + "\"mapping\":{}}],"
            + "\"github_destination\":{\"repository\":\"acme/widgets\","
            + "\"repository_id\":\"33\",\"visibility\":\"private\"},"
            + "\"jira_destination\":{\"revision\":\"jira-r1\",\"required_fields\":[]},"
            + "\"extra\":\"kept\"}";

    HttpServer server = HttpServer.create(
        new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/article_redirects", exchange -> {
      String method = exchange.getRequestMethod();
      String path = exchange.getRequestURI().getPath();
      String query = exchange.getRequestURI().getRawQuery();
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("GET".equals(method) && "/article_redirects".equals(path)
          && "page=2&per_page=10".equals(query)) {
        articleRedirectLists.incrementAndGet();
        respond(exchange, 200,
            "{\"redirects\":[{\"id\":8,\"source_id\":42}],\"total_count\":1,"
                + "\"page\":{}}");
      } else if ("GET".equals(method) && "/article_redirects/8".equals(path)
          && query == null) {
        articleRedirectFinds.incrementAndGet();
        respond(exchange, 200,
            "{\"redirect\":{\"id\":8,\"source_id\":42,\"target_type\":\"article\","
                + "\"target_id\":71}}");
      } else if ("POST".equals(method) && "/article_redirects".equals(path)
          && query == null
          && ("{\"from_url\":\"/article/42-old.md?ref=email\",\"locale\":\"en\","
              + "\"target_type\":\"article\",\"target_id\":71,"
              + "\"anchor\":\"#tags\"}").equals(body)) {
        articleRedirectCreates.incrementAndGet();
        respond(exchange, 200,
            "{\"redirect\":{\"id\":8,\"source_id\":42,\"target_type\":\"article\","
                + "\"target_id\":71,\"anchor\":\"#tags\"}}");
      } else if ("PATCH".equals(method) && "/article_redirects/8".equals(path)
          && query == null
          && "{\"target_type\":\"collection\",\"target_id\":99}".equals(body)) {
        articleRedirectUpdates.incrementAndGet();
        respond(exchange, 200,
            "{\"redirect\":{\"id\":8,\"target_type\":\"collection\","
                + "\"target_id\":99,\"anchor\":null}}");
      } else if ("DELETE".equals(method) && "/article_redirects/8".equals(path)
          && query == null && body.isEmpty()
          && exchange.getRequestHeaders().getFirst("Content-Type") == null) {
        articleRedirectDeletes.incrementAndGet();
        respond(exchange, 200, "{\"id\":8,\"deleted\":true}");
      } else {
        respond(exchange, 404,
            "{\"errors\":[\"unexpected article redirect request\"]}");
      }
    });
    server.createContext("/collections/42/contents", exchange -> {
      String method = exchange.getRequestMethod();
      String path = exchange.getRequestURI().getPath();
      String query = exchange.getRequestURI().getRawQuery();
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("GET".equals(method) && "/collections/42/contents".equals(path)
          && "language=en&page=1&per_page=20".equals(query)) {
        collectionContentsReads.incrementAndGet();
        respond(exchange, 200,
            "{\"items\":[{\"type\":\"article\",\"id\":7,\"title\":\"Reset\","
                + "\"language\":\"en\",\"status\":\"published\",\"position\":1},"
                + "{\"type\":\"collection\",\"id\":8,\"name\":\"Guides\","
                + "\"position\":2}],\"page\":{}}");
      } else if ("PATCH".equals(method) && "/collections/42/contents".equals(path)
          && query == null
          && ("{\"move\":[\"article_7\",{\"type\":\"collection\",\"id\":8}],"
              + "\"position\":1}").equals(body)) {
        collectionContentsUpdates.incrementAndGet();
        respond(exchange, 200, "{\"success\":true}");
      } else {
        respond(exchange, 404,
            "{\"errors\":[\"unexpected collection contents request\"]}");
      }
    });
    server.createContext("/help_center/contents", exchange -> {
      String method = exchange.getRequestMethod();
      String query = exchange.getRequestURI().getRawQuery();
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("GET".equals(method)
          && "language=en&page=1&per_page=20".equals(query)) {
        helpCenterContentsReads.incrementAndGet();
        respond(exchange, 200,
            "{\"items\":[{\"type\":\"collection\",\"id\":42,\"name\":\"Guides\","
                + "\"position\":1}],\"page\":{}}");
      } else if ("PATCH".equals(method) && query == null
          && "{\"order\":[\"collection_42\",\"collection_57\"]}".equals(body)) {
        helpCenterContentsUpdates.incrementAndGet();
        respond(exchange, 200, "{\"success\":true}");
      } else {
        respond(exchange, 404,
            "{\"errors\":[\"unexpected help center contents request\"]}");
      }
    });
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
    server.createContext("/tickets/7/messages", exchange -> {
      String method = exchange.getRequestMethod();
      String query = exchange.getRequestURI().getRawQuery();
      if ("POST".equals(method)) {
        String body = new String(
            exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        if ("{\"teammate_id\":5,\"body\":\"Consumer note\",\"message_type\":\"note\"}"
            .equals(body)) {
          ticketNotes.incrementAndGet();
          respond(exchange, 200,
              "{\"message\":{\"id\":21,\"ticket_id\":7,\"message_type\":\"note\","
                  + "\"author\":{\"type\":\"teammate\",\"id\":5},"
                  + "\"body\":\"Consumer note\"}}");
        } else {
          respond(exchange, 404, "{\"errors\":[\"unexpected ticket note\"]}");
        }
      } else if (query == null) {
        ticketMessages.incrementAndGet();
        respond(exchange, 200,
            "{\"messages\":[{\"id\":21,\"ticket_id\":7,\"body\":\"Stock checked\"}],"
                + "\"pages\":{}}");
      } else if ("per_page=1".equals(query)) {
        ticketMessages.incrementAndGet();
        respond(exchange, 200,
            "{\"messages\":[{\"id\":21,\"ticket_id\":7}],"
                + "\"pages\":{\"next\":\"/tickets/7/messages?per_page=1"
                + "&starting_after=cursor\",\"starting_after\":\"cursor\"}}");
      } else if ("per_page=1&starting_after=cursor".equals(query)) {
        ticketMessages.incrementAndGet();
        respond(exchange, 200, "{\"messages\":[],\"pages\":{}}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected ticket messages query\"]}");
      }
    });
    server.createContext("/tickets/7/assign", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("PATCH".equals(exchange.getRequestMethod())
          && "{\"assignee_id\":9,\"assignee_type\":\"team\"}".equals(body)) {
        ticketAssignments.incrementAndGet();
        respond(exchange, 200,
            "{\"ticket\":{\"id\":7,\"team_assigned_id\":9,\"teammate_assigned_id\":null}}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected ticket assignment\"]}");
      }
    });
    server.createContext("/tickets/7/status", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("PATCH".equals(exchange.getRequestMethod())
          && "{\"state\":\"snoozed\",\"snooze_until\":1800000000}".equals(body)) {
        ticketStatusChanges.incrementAndGet();
        respond(exchange, 200,
            "{\"ticket\":{\"id\":7,\"state\":\"snoozed\",\"snoozed_until\":1800000000}}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected ticket status\"]}");
      }
    });
    server.createContext("/tickets/7/link", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("POST".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && "{\"conversation_id\":42,\"from\":{\"type\":\"bot\"}}".equals(body)) {
        ticketLinks.incrementAndGet();
        respond(exchange, 200,
            "{\"ticket\":{\"id\":7,\"linked_conversation_id\":42}}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected ticket link\"]}");
      }
    });
    server.createContext("/tickets/8/link", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("DELETE".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && "{\"conversation_id\":42,\"teammate_id\":5}".equals(body)) {
        ticketUnlinks.incrementAndGet();
        respond(exchange, 200,
            "{\"ticket\":{\"id\":8,\"linked_conversation_id\":null}}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected ticket unlink\"]}");
      }
    });
    server.createContext("/tickets/9/share", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("POST".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && "{}".equals(body)) {
        ticketShares.incrementAndGet();
        respond(exchange, 200, "{\"ticket\":{\"id\":9,\"shared\":true}}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected ticket share\"]}");
      }
    });
    server.createContext("/tickets/10", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("DELETE".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && body.isEmpty()
          && exchange.getRequestHeaders().getFirst("Content-Type") == null) {
        ticketDeletes.incrementAndGet();
        respond(exchange, 200, "{\"ticket\":{\"id\":10,\"title\":\"Deleted\"}}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected ticket delete\"]}");
      }
    });
    server.createContext("/ideas/42/status_preview", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("POST".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && "{\"status\":\"planned\",\"update_both\":false}".equals(body)) {
        ideaPreviews.incrementAndGet();
        respond(exchange, 200,
            "{\"preview\":{\"topic_id\":42,\"idea\":\"open\",\"next_idea\":\"planned\","
                + "\"review\":\"consumer-review-42\",\"can_update_both\":true}}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected idea status preview\"]}");
      }
    });
    server.createContext("/ideas/42/change_status", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("POST".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && ("{\"status\":\"planned\",\"update_both\":false,"
              + "\"review\":\"consumer-review-42\"}").equals(body)) {
        ideaChanges.incrementAndGet();
        respond(exchange, 200,
            "{\"idea\":{\"id\":42,\"status\":\"planned\",\"description\":null}}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected idea status change\"]}");
      }
    });
    server.createContext("/ideas/42", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("PATCH".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && "{\"description\":null}".equals(body)) {
        ideaUpdates.incrementAndGet();
        respond(exchange, 200,
            "{\"idea\":{\"id\":42,\"title\":\"Export reports as CSV\","
                + "\"description\":null,\"status\":\"open\"}}");
      } else if ("GET".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null) {
        ideaFinds.incrementAndGet();
        respond(exchange, 200,
            "{\"idea\":{\"id\":42,\"title\":\"Export reports as CSV\","
                + "\"description\":\"Download the filtered report.\",\"status\":\"open\"}}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected idea request\"]}");
      }
    });
    server.createContext("/ideas", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("POST".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && "{\"title\":\"Roadmap\"}".equals(body)) {
        ideaCreates.incrementAndGet();
        respond(exchange, 200,
            "{\"idea\":{\"id\":42,\"title\":\"Roadmap\",\"description\":null}}");
      } else if ("GET".equals(exchange.getRequestMethod())
          && "q=export+report&status=open".equals(exchange.getRequestURI().getRawQuery())) {
        ideaLists.incrementAndGet();
        respond(exchange, 200,
            "{\"ideas\":[{\"id\":42,\"title\":\"Export reports as CSV\","
                + "\"description\":\"Download the filtered report.\",\"status\":\"open\"}],"
                + "\"total_count\":1,\"pages\":{}}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected ideas request\"]}");
      }
    });
    server.createContext("/ideas/42/issues/7/refresh", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("POST".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && body.isEmpty()
          && exchange.getRequestHeaders().getFirst("Content-Type") == null) {
        ideaIssueRefreshes.incrementAndGet();
        respond(exchange, 200, updatedIssuesResponse);
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected idea issue refresh\"]}");
      }
    });
    server.createContext("/ideas/42/issues/7/status", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("POST".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && ("{\"delivery_id\":\"123e4567-e89b-12d3-a456-426614174000\","
              + "\"timestamp\":1800000000,\"external_id\":\"ext-7\","
              + "\"state_type\":\"completed\"}").equals(body)) {
        ideaIssueStatusEvents.incrementAndGet();
        respond(exchange, 200, "{\"accepted\":true,\"detail\":\"kept\"}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected idea issue status event\"]}");
      }
    });
    server.createContext("/ideas/42/issues/7", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("PATCH".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && "{\"sync\":false,\"confirm\":true}".equals(body)) {
        ideaIssueUpdates.incrementAndGet();
        respond(exchange, 200, updatedIssuesResponse);
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected idea issue update\"]}");
      }
    });
    server.createContext("/ideas/42/issues/8", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("DELETE".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && "{\"confirm\":true}".equals(body)) {
        ideaIssueUnlinks.incrementAndGet();
        respond(exchange, 200, updatedIssuesResponse);
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected idea issue unlink\"]}");
      }
    });
    server.createContext("/ideas/42/issues/search", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("POST".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && "{\"provider\":\"app-27\",\"query\":\"Export\"}".equals(body)) {
        ideaIssueSearches.incrementAndGet();
        respond(exchange, 200,
            "{\"issues\":[{\"external_id\":\"ext-7\",\"identifier\":\"ENG-7\","
                + "\"title\":\"Export\",\"url\":\"https://issues.example/E-7\","
                + "\"state\":\"Open\",\"state_type\":\"open\"}]}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected idea issue search\"]}");
      }
    });
    server.createContext("/ideas/42/issues", exchange -> {
      String method = exchange.getRequestMethod();
      String query = exchange.getRequestURI().getRawQuery();
      if ("GET".equals(method) && query == null) {
        ideaIssueLists.incrementAndGet();
        respond(exchange, 200,
            "{\"issues\":[{\"id\":7,\"provider\":\"linear\",\"identifier\":\"ENG-7\","
                + "\"title\":\"Export reports\","
                + "\"url\":\"https://linear.app/acme/issue/ENG-7\","
                + "\"state\":\"In Progress\",\"state_type\":\"started\",\"sync\":false,"
                + "\"updated_at\":\"2026-12-01T09:00:00.000Z\"}],"
                + "\"providers\":[{\"provider\":\"app-27\",\"name\":\"Acme Issues\","
                + "\"revision\":\"r1\",\"states\":[\"open\",\"started\"],\"enabled\":true,"
                + "\"mapping\":{}}],"
                + "\"github_destination\":{\"repository\":\"acme/widgets\","
                + "\"repository_id\":\"33\",\"visibility\":\"private\"},"
                + "\"jira_destination\":{\"revision\":\"jira-r1\",\"required_fields\":[]},"
                + "\"extra\":\"kept\"}");
      } else if ("POST".equals(method) && query == null) {
        String body = new String(
            exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        if ("{\"identifier\":\"ENG-7\"}".equals(body)) {
          ideaIssueCreates.incrementAndGet();
          respond(exchange, 200,
              "{\"issues\":[{\"id\":7,\"provider\":\"linear\",\"identifier\":\"ENG-7\","
                  + "\"title\":\"Export reports\","
                  + "\"url\":\"https://linear.app/acme/issue/ENG-7\","
                  + "\"state\":\"In Progress\",\"state_type\":\"started\",\"sync\":false,"
                  + "\"updated_at\":\"2026-12-01T09:00:00.000Z\"}],"
                  + "\"jira_destination\":{\"revision\":\"jira-r1\",\"required_fields\":[]}}");
        } else {
          respond(exchange, 404, "{\"errors\":[\"unexpected idea issue create\"]}");
        }
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected idea issue request\"]}");
      }
    });
    server.createContext("/insights/42", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("PATCH".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && "{\"idea_id\":null,\"source_url\":null}".equals(body)) {
        insightUpdates.incrementAndGet();
        respond(exchange, 200, clearedInsightResponse);
      } else if ("GET".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null) {
        insightFinds.incrementAndGet();
        respond(exchange, 200, insightResponse);
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected insight request\"]}");
      }
    });
    server.createContext("/insights", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("POST".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && ("{\"origin\":\"external\",\"kind\":\"asked\","
              + "\"quote\":\"Export all results\","
              + "\"said_at\":\"2026-12-01T09:00:00Z\","
              + "\"source_name\":\"Requests\","
              + "\"source_url\":\"https://example.org/cases/12\","
              + "\"external_id\":\"case-12\",\"idea_id\":7,"
              + "\"contact_id\":9,\"request_id\":\"case-12\"}").equals(body)) {
        insightCreates.incrementAndGet();
        respond(exchange, 200, insightResponse);
      } else if ("GET".equals(exchange.getRequestMethod())
          && ("q=Export+report&origin=external&page=2&per_page=20")
              .equals(exchange.getRequestURI().getRawQuery())) {
        insightLists.incrementAndGet();
        respond(exchange, 200,
            "{\"insights\":[{\"id\":42,\"origin\":\"external\","
                + "\"quote\":\"Export all results\",\"kind\":\"asked\","
                + "\"said_at\":\"2026-12-01T09:00:00.000Z\","
                + "\"source_name\":\"Requests\","
                + "\"source_url\":\"https://example.org/cases/12\","
                + "\"external_id\":\"case-12\",\"conversation_id\":null,"
                + "\"message_id\":null,\"quote_start\":null,\"quote_length\":null,"
                + "\"idea_id\":7,\"contact_id\":9,\"found_by_ai\":false}],"
                + "\"total_count\":1,\"pages\":{}}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected insights request\"]}");
      }
    });
    server.createContext("/insights/extractions/interview-42", exchange -> {
      if ("GET".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null) {
        insightExtractionFetches.incrementAndGet();
        respond(exchange, 200, completedExtractionResponse);
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected extraction request\"]}");
      }
    });
    server.createContext("/insights/extractions", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      String expected =
          "{\"request_id\":\"interview-42\",\"confirm\":true,\"messages\":["
              + "{\"from\":\"teammate\",\"text\":\"We export every Friday.\"},"
              + "{\"from\":\"customer\",\"text\":\"Need a calendar.\"}]}";
      if ("POST".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && expected.equals(body)) {
        insightExtractions.incrementAndGet();
        respond(exchange, 200, extractionResponse);
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected extraction submit\"]}");
      }
    });
    server.createContext("/boards/3", exchange -> {
      if ("GET".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null) {
        boardFinds.incrementAndGet();
        respond(exchange, 200, boardResponse);
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected board request\"]}");
      }
    });
    server.createContext("/boards", exchange -> {
      if ("GET".equals(exchange.getRequestMethod())
          && "page=2&per_page=20".equals(exchange.getRequestURI().getRawQuery())) {
        boardLists.incrementAndGet();
        respond(exchange, 200,
            "{\"boards\":[{\"id\":3,\"name\":\"Feature requests\"}],"
                + "\"total_count\":1,\"pages\":{}}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected boards request\"]}");
      }
    });
    server.createContext("/roadmap/7", exchange -> {
      if ("GET".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null) {
        roadmapFinds.incrementAndGet();
        respond(exchange, 200, roadmapPostResponse);
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected roadmap post request\"]}");
      }
    });
    server.createContext("/roadmap", exchange -> {
      if ("GET".equals(exchange.getRequestMethod())
          && "board_id=3&status=planned&page=2&per_page=20".equals(
              exchange.getRequestURI().getRawQuery())) {
        roadmapLists.incrementAndGet();
        respond(exchange, 200,
            "{\"roadmap\":[{\"id\":7,\"title\":\"Export filtered reports\","
                + "\"body_html\":\"<p>Download the selected rows.</p>\","
                + "\"board_id\":3,\"status\":\"planned\",\"votes\":12,"
                + "\"published_at\":\"2026-12-20T10:00:00.000Z\"}],"
                + "\"total_count\":1,\"pages\":{}}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected roadmap request\"]}");
      }
    });
    server.createContext("/posts/7", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      String expectedUpdate =
          "{\"title\":\"Export filtered reports\","
              + "\"body_html\":\"<p>Download the selected rows.</p>\","
              + "\"board_id\":null,\"assignee_id\":null,\"version\":2}";
      if ("GET".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null) {
        postFinds.incrementAndGet();
        respond(exchange, 200, "{\"post\":" + draftPost + "}");
      } else if ("PATCH".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && expectedUpdate.equals(body)) {
        postUpdates.incrementAndGet();
        respond(exchange, 200, "{\"post\":" + updatedPost + "}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected post request\"]}");
      }
    });
    server.createContext("/posts/7/preview", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("POST".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && "{\"version\":2,\"status\":\"planned\"}".equals(body)) {
        postPreviews.incrementAndGet();
        respond(exchange, 200, "{\"preview\":" + postPreview + "}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected post preview request\"]}");
      }
    });
    server.createContext("/posts/7/publish", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("POST".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && ("{\"version\":2,\"status\":\"planned\","
              + "\"review\":\"post-review-token-7\"}").equals(body)) {
        postPublishes.incrementAndGet();
        respond(exchange, 200, "{\"post\":" + publishedPost + "}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected post publish request\"]}");
      }
    });
    server.createContext("/posts/8", exchange -> {
      String path = exchange.getRequestURI().getPath();
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("POST".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && "/posts/8/unpublish".equals(path)
          && "{\"version\":4}".equals(body)) {
        postUnpublishes.incrementAndGet();
        respond(exchange, 200, "{\"post\":" + unpublishedPost + "}");
      } else if ("POST".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && "/posts/8/status_preview".equals(path)
          && "{\"version\":4,\"status\":\"planned\",\"update_both\":false}".equals(body)) {
        postStatusPreviews.incrementAndGet();
        respond(exchange, 200, "{\"preview\":" + statusPreview + "}");
      } else if ("POST".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && "/posts/8/change_status".equals(path)
          && ("{\"version\":4,\"status\":\"planned\",\"update_both\":false,"
              + "\"review\":\"status-review-token-8\"}").equals(body)) {
        postStatusChanges.incrementAndGet();
        respond(exchange, 200, "{\"post\":" + changedStatusPost + "}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected post action request\"]}");
      }
    });
    server.createContext("/posts", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("GET".equals(exchange.getRequestMethod())
          && "state=draft&idea_id=42&page=2&per_page=20".equals(
              exchange.getRequestURI().getRawQuery())) {
        postLists.incrementAndGet();
        respond(exchange, 200,
            "{\"posts\":[" + draftPost + "],\"total_count\":1,\"pages\":{}}");
      } else if ("POST".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && "{\"idea_id\":42}".equals(body)) {
        postCreates.incrementAndGet();
        respond(exchange, 200, "{\"post\":" + draftPost + "}");
      } else {
        respond(exchange, 404, "{\"errors\":[\"unexpected posts request\"]}");
      }
    });
    server.createContext("/news_centers/3/news_items/shipping_preview", exchange -> {
      String body = new String(
          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if ("POST".equals(exchange.getRequestMethod())
          && exchange.getRequestURI().getRawQuery() == null
          && "{\"idea_ids\":[42,57],\"ship_posts_on_publish\":false}".equals(body)) {
        newsItemShippingPreviews.incrementAndGet();
        respond(exchange, 200,
            "{\"preview\":" + newsShippingPreview + ",\"outer\":\"ignored\"}");
      } else {
        respond(exchange, 404,
            "{\"errors\":[\"unexpected news shipping preview request\"]}");
      }
    });
    server.start();
    try {
      String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
      check(baseUrl.startsWith("http://127.0.0.1:"),
          "consumer must use the loopback stub: " + baseUrl);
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

        Map<String, Object> redirectQuery = new LinkedHashMap<>();
        redirectQuery.put("page", 2);
        redirectQuery.put("per_page", 10);
        Page redirects = client.articleRedirects().list(redirectQuery);
        check(redirects.size() == 1
                && redirects.get(0).path("id").asInt() == 8
                && redirects.get(0).path("source_id").asInt() == 42,
            "articleRedirects.list returned " + redirects.records());
        Page redirectsAsync = client.articleRedirects().listAsync(redirectQuery)
            .get(5, TimeUnit.SECONDS);
        check(redirectsAsync.size() == 1
                && redirectsAsync.get(0).path("id").asInt() == 8
                && redirectsAsync.get(0).path("source_id").asInt() == 42,
            "articleRedirects.listAsync returned " + redirectsAsync.records());
        check(articleRedirectLists.get() == 2,
            "expected two GET /article_redirects requests, got "
                + articleRedirectLists.get());
        JsonNode redirect = client.articleRedirects().find(8);
        check(redirect.path("id").asInt() == 8
                && "article".equals(redirect.path("target_type").asText())
                && redirect.path("target_id").asInt() == 71
                && !redirect.has("redirect"),
            "articleRedirects.find returned " + redirect);
        JsonNode redirectAsync = client.articleRedirects().findAsync(8)
            .get(5, TimeUnit.SECONDS);
        check(redirectAsync.path("id").asInt() == 8
                && "article".equals(redirectAsync.path("target_type").asText())
                && !redirectAsync.has("redirect"),
            "articleRedirects.findAsync returned " + redirectAsync);
        check(articleRedirectFinds.get() == 2,
            "expected two GET /article_redirects/8 requests, got "
                + articleRedirectFinds.get());
        Map<String, Object> redirectCreate = new LinkedHashMap<>();
        redirectCreate.put("from_url", "/article/42-old.md?ref=email");
        redirectCreate.put("locale", "en");
        redirectCreate.put("target_type", "article");
        redirectCreate.put("target_id", 71);
        redirectCreate.put("anchor", "#tags");
        JsonNode createdRedirect = client.articleRedirects().create(redirectCreate);
        check(createdRedirect.path("id").asInt() == 8
                && createdRedirect.path("target_id").asInt() == 71
                && !createdRedirect.has("redirect"),
            "articleRedirects.create returned " + createdRedirect);
        JsonNode createdRedirectAsync = client.articleRedirects().createAsync(redirectCreate)
            .get(5, TimeUnit.SECONDS);
        check(createdRedirectAsync.path("id").asInt() == 8
                && createdRedirectAsync.path("target_id").asInt() == 71
                && !createdRedirectAsync.has("redirect"),
            "articleRedirects.createAsync returned " + createdRedirectAsync);
        check(articleRedirectCreates.get() == 2,
            "expected two POST /article_redirects requests, got "
                + articleRedirectCreates.get());
        Map<String, Object> redirectUpdate = new LinkedHashMap<>();
        redirectUpdate.put("target_type", "collection");
        redirectUpdate.put("target_id", 99);
        JsonNode updatedRedirect = client.articleRedirects().update(8, redirectUpdate);
        check(updatedRedirect.path("id").asInt() == 8
                && "collection".equals(updatedRedirect.path("target_type").asText())
                && updatedRedirect.path("target_id").asInt() == 99
                && updatedRedirect.get("anchor").isNull(),
            "articleRedirects.update returned " + updatedRedirect);
        JsonNode updatedRedirectAsync = client.articleRedirects().updateAsync(8, redirectUpdate)
            .get(5, TimeUnit.SECONDS);
        check(updatedRedirectAsync.path("id").asInt() == 8
                && "collection".equals(updatedRedirectAsync.path("target_type").asText())
                && updatedRedirectAsync.get("anchor").isNull(),
            "articleRedirects.updateAsync returned " + updatedRedirectAsync);
        check(articleRedirectUpdates.get() == 2,
            "expected two PATCH /article_redirects/8 requests, got "
                + articleRedirectUpdates.get());
        JsonNode deletedRedirect = client.articleRedirects().delete(8);
        check(deletedRedirect.path("id").asInt() == 8
                && deletedRedirect.path("deleted").asBoolean()
                && deletedRedirect.size() == 2,
            "articleRedirects.delete returned " + deletedRedirect);
        JsonNode deletedRedirectAsync = client.articleRedirects().deleteAsync(8)
            .get(5, TimeUnit.SECONDS);
        check(deletedRedirectAsync.path("id").asInt() == 8
                && deletedRedirectAsync.path("deleted").asBoolean()
                && deletedRedirectAsync.size() == 2,
            "articleRedirects.deleteAsync returned " + deletedRedirectAsync);
        check(articleRedirectDeletes.get() == 2,
            "expected two DELETE /article_redirects/8 requests, got "
                + articleRedirectDeletes.get());

        Map<String, Object> contentsQuery = new LinkedHashMap<>();
        contentsQuery.put("language", "en");
        contentsQuery.put("page", 1);
        contentsQuery.put("per_page", 20);
        Page collectionContents = client.collections().contents("42", contentsQuery);
        check(collectionContents.size() == 2
                && collectionContents.get(0).path("id").asInt() == 7
                && "article".equals(collectionContents.get(0).path("type").asText())
                && collectionContents.get(1).path("id").asInt() == 8
                && !collectionContents.hasNextPage(),
            "collections.contents returned " + collectionContents.records());
        Page collectionContentsAsync = client.collections().contentsAsync("42", contentsQuery)
            .get(5, TimeUnit.SECONDS);
        check(collectionContentsAsync.size() == 2
                && collectionContentsAsync.get(0).path("id").asInt() == 7
                && collectionContentsAsync.get(1).path("id").asInt() == 8,
            "collections.contentsAsync returned " + collectionContentsAsync.records());
        check(collectionContentsReads.get() == 2,
            "expected two GET /collections/42/contents requests, got "
                + collectionContentsReads.get());
        Map<String, Object> movedCollection = new LinkedHashMap<>();
        movedCollection.put("type", "collection");
        movedCollection.put("id", 8);
        Map<String, Object> collectionUpdate = new LinkedHashMap<>();
        collectionUpdate.put("move", List.of("article_7", movedCollection));
        collectionUpdate.put("position", 1);
        JsonNode updatedCollectionContents =
            client.collections().updateContents("42", collectionUpdate);
        check(updatedCollectionContents.path("success").asBoolean()
                && updatedCollectionContents.size() == 1,
            "collections.updateContents returned " + updatedCollectionContents);
        JsonNode updatedCollectionContentsAsync =
            client.collections().updateContentsAsync("42", collectionUpdate)
                .get(5, TimeUnit.SECONDS);
        check(updatedCollectionContentsAsync.path("success").asBoolean()
                && updatedCollectionContentsAsync.size() == 1,
            "collections.updateContentsAsync returned " + updatedCollectionContentsAsync);
        check(collectionContentsUpdates.get() == 2,
            "expected two PATCH /collections/42/contents requests, got "
                + collectionContentsUpdates.get());

        Page homeContents = client.helpCenter().contents(contentsQuery);
        check(homeContents.size() == 1
                && homeContents.get(0).path("id").asInt() == 42
                && "collection".equals(homeContents.get(0).path("type").asText()),
            "helpCenter.contents returned " + homeContents.records());
        Page homeContentsAsync = client.helpCenter().contentsAsync(contentsQuery)
            .get(5, TimeUnit.SECONDS);
        check(homeContentsAsync.size() == 1
                && homeContentsAsync.get(0).path("id").asInt() == 42
                && "collection".equals(homeContentsAsync.get(0).path("type").asText()),
            "helpCenter.contentsAsync returned " + homeContentsAsync.records());
        check(helpCenterContentsReads.get() == 2,
            "expected two GET /help_center/contents requests, got "
                + helpCenterContentsReads.get());
        Map<String, Object> homeOrder = new LinkedHashMap<>();
        homeOrder.put("order", List.of("collection_42", "collection_57"));
        JsonNode orderedHome = client.helpCenter().updateContents(homeOrder);
        check(orderedHome.path("success").asBoolean() && orderedHome.size() == 1,
            "helpCenter.updateContents returned " + orderedHome);
        JsonNode orderedHomeAsync = client.helpCenter().updateContentsAsync(homeOrder)
            .get(5, TimeUnit.SECONDS);
        check(orderedHomeAsync.path("success").asBoolean()
                && orderedHomeAsync.size() == 1,
            "helpCenter.updateContentsAsync returned " + orderedHomeAsync);
        check(helpCenterContentsUpdates.get() == 2,
            "expected two PATCH /help_center/contents requests, got "
                + helpCenterContentsUpdates.get());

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
        Page messages = client.tickets().messages(7);
        check(messages.size() == 1
                && messages.get(0).get("ticket_id").asInt() == 7,
            "tickets.messages returned " + messages.records());
        Page messagesAsync = client.tickets().messagesAsync(7).get(5, TimeUnit.SECONDS);
        check(messagesAsync.size() == 1
                && messagesAsync.get(0).get("ticket_id").asInt() == 7,
            "tickets.messagesAsync returned " + messagesAsync.records());
        Page filteredMessages = client.tickets().messages(7, Map.of("per_page", 1));
        check(filteredMessages.hasNextPage()
                && "cursor".equals(
                    filteredMessages.pages().path("starting_after").asText()),
            "tickets.messages per_page=1 returned " + filteredMessages.pages());
        Page emptyMessages = filteredMessages.nextPage();
        check(emptyMessages != null && emptyMessages.isEmpty()
                && !emptyMessages.hasNextPage(),
            "tickets.messages nextPage returned " + emptyMessages);
        check(ticketMessages.get() == 4,
            "expected four GET /tickets/7/messages requests, got " + ticketMessages.get());
        Map<String, Object> noteAttrs = new LinkedHashMap<>();
        noteAttrs.put("teammate_id", 5);
        noteAttrs.put("body", "Consumer note");
        noteAttrs.put("message_type", "note");
        JsonNode note = client.tickets().addNote(7, noteAttrs);
        check(note.get("id").asInt() == 21
                && "note".equals(note.path("message_type").asText()),
            "tickets.addNote returned " + note);
        JsonNode noteAsync = client.tickets().addNoteAsync(7, noteAttrs)
            .get(5, TimeUnit.SECONDS);
        check(noteAsync.get("id").asInt() == 21
                && "Consumer note".equals(noteAsync.path("body").asText()),
            "tickets.addNoteAsync returned " + noteAsync);
        check(ticketNotes.get() == 2,
            "expected two POST /tickets/7/messages requests, got " + ticketNotes.get());
        Map<String, Object> assignAttrs = new LinkedHashMap<>();
        assignAttrs.put("assignee_id", 9);
        assignAttrs.put("assignee_type", "team");
        JsonNode assigned = client.tickets().assign(7, assignAttrs);
        check(assigned.get("team_assigned_id").asInt() == 9,
            "tickets.assign returned " + assigned);
        JsonNode assignedAsync = client.tickets().assignAsync(7, assignAttrs)
            .get(5, TimeUnit.SECONDS);
        check(assignedAsync.get("team_assigned_id").asInt() == 9,
            "tickets.assignAsync returned " + assignedAsync);
        check(ticketAssignments.get() == 2,
            "expected two PATCH /tickets/7/assign requests, got " + ticketAssignments.get());
        Map<String, Object> statusAttrs = new LinkedHashMap<>();
        statusAttrs.put("state", "snoozed");
        statusAttrs.put("snooze_until", 1800000000L);
        JsonNode status = client.tickets().changeStatus(7, statusAttrs);
        check("snoozed".equals(status.get("state").asText())
                && status.get("snoozed_until").asLong() == 1800000000L,
            "tickets.changeStatus returned " + status);
        JsonNode statusAsync = client.tickets().changeStatusAsync(7, statusAttrs)
            .get(5, TimeUnit.SECONDS);
        check("snoozed".equals(statusAsync.get("state").asText())
                && statusAsync.get("snoozed_until").asLong() == 1800000000L,
            "tickets.changeStatusAsync returned " + statusAsync);
        check(ticketStatusChanges.get() == 2,
            "expected two PATCH /tickets/7/status requests, got "
                + ticketStatusChanges.get());
        Map<String, Object> linkAttrs = new LinkedHashMap<>();
        linkAttrs.put("conversation_id", 42);
        linkAttrs.put("from", Map.of("type", "bot"));
        JsonNode linked = client.tickets().link(7, linkAttrs);
        check(linked.get("id").asInt() == 7
                && linked.get("linked_conversation_id").asInt() == 42,
            "tickets.link returned " + linked);
        JsonNode linkedAsync = client.tickets().linkAsync(7, linkAttrs)
            .get(5, TimeUnit.SECONDS);
        check(linkedAsync.get("id").asInt() == 7
                && linkedAsync.get("linked_conversation_id").asInt() == 42,
            "tickets.linkAsync returned " + linkedAsync);
        check(ticketLinks.get() == 2,
            "expected two POST /tickets/7/link requests, got " + ticketLinks.get());
        Map<String, Object> unlinkAttrs = new LinkedHashMap<>();
        unlinkAttrs.put("conversation_id", 42);
        unlinkAttrs.put("teammate_id", 5);
        JsonNode unlinked = client.tickets().unlink(8, unlinkAttrs);
        check(unlinked.get("id").asInt() == 8
                && unlinked.get("linked_conversation_id").isNull(),
            "tickets.unlink returned " + unlinked);
        JsonNode unlinkedAsync = client.tickets().unlinkAsync(8, unlinkAttrs)
            .get(5, TimeUnit.SECONDS);
        check(unlinkedAsync.get("id").asInt() == 8
                && unlinkedAsync.get("linked_conversation_id").isNull(),
            "tickets.unlinkAsync returned " + unlinkedAsync);
        check(ticketUnlinks.get() == 2,
            "expected two DELETE /tickets/8/link requests, got " + ticketUnlinks.get());
        // Ticket 9 is a distinct, pre-linked ticket for sharing after the unlink above.
        JsonNode shared = client.tickets().share(9);
        check(shared.get("id").asInt() == 9 && shared.get("shared").asBoolean(),
            "tickets.share returned " + shared);
        JsonNode sharedAsync = client.tickets().shareAsync(9).get(5, TimeUnit.SECONDS);
        check(sharedAsync.get("id").asInt() == 9 && sharedAsync.get("shared").asBoolean(),
            "tickets.shareAsync returned " + sharedAsync);
        check(ticketShares.get() == 2,
            "expected two POST /tickets/9/share requests, got " + ticketShares.get());
        JsonNode deleted = client.tickets().delete(10);
        check(deleted.get("id").asInt() == 10
                && "Deleted".equals(deleted.path("title").asText()),
            "tickets.delete returned " + deleted);
        JsonNode deletedAsync = client.tickets().deleteAsync(10)
            .get(5, TimeUnit.SECONDS);
        check(deletedAsync.get("id").asInt() == 10
                && "Deleted".equals(deletedAsync.path("title").asText()),
            "tickets.deleteAsync returned " + deletedAsync);
        check(ticketDeletes.get() == 2,
            "expected two DELETE /tickets/10 requests, got " + ticketDeletes.get());
        Map<String, Object> ideaQuery = new LinkedHashMap<>();
        ideaQuery.put("q", "export report");
        ideaQuery.put("status", "open");
        Page ideas = client.ideas().list(ideaQuery);
        check(ideas.size() == 1 && ideas.get(0).get("id").asInt() == 42,
            "ideas.list returned " + ideas.records());
        Page ideasAsync = client.ideas().listAsync(ideaQuery).get(5, TimeUnit.SECONDS);
        check(ideasAsync.size() == 1 && ideasAsync.get(0).get("id").asInt() == 42,
            "ideas.listAsync returned " + ideasAsync.records());
        check(ideaLists.get() == 2,
            "expected two GET /ideas requests, got " + ideaLists.get());
        JsonNode foundIdea = client.ideas().find(42);
        check(foundIdea.get("id").asInt() == 42
                && "open".equals(foundIdea.path("status").asText()),
            "ideas.find returned " + foundIdea);
        JsonNode foundIdeaAsync = client.ideas().findAsync(42).get(5, TimeUnit.SECONDS);
        check(foundIdeaAsync.get("id").asInt() == 42
                && "Download the filtered report.".equals(
                    foundIdeaAsync.path("description").asText()),
            "ideas.findAsync returned " + foundIdeaAsync);
        check(ideaFinds.get() == 2,
            "expected two GET /ideas/42 requests, got " + ideaFinds.get());
        Map<String, Object> createIdea = new LinkedHashMap<>();
        createIdea.put("title", "Roadmap");
        JsonNode createdIdea = client.ideas().create(createIdea);
        check(createdIdea.get("id").asInt() == 42
                && "Roadmap".equals(createdIdea.path("title").asText()),
            "ideas.create returned " + createdIdea);
        JsonNode createdIdeaAsync = client.ideas().createAsync(createIdea)
            .get(5, TimeUnit.SECONDS);
        check(createdIdeaAsync.get("id").asInt() == 42
                && "Roadmap".equals(createdIdeaAsync.path("title").asText()),
            "ideas.createAsync returned " + createdIdeaAsync);
        check(ideaCreates.get() == 2,
            "expected two POST /ideas requests, got " + ideaCreates.get());
        Map<String, Object> clearDescription = new LinkedHashMap<>();
        clearDescription.put("description", null);
        JsonNode clearedIdea = client.ideas().update(42, clearDescription);
        check(clearedIdea.get("id").asInt() == 42
                && clearedIdea.get("description").isNull(),
            "ideas.update returned " + clearedIdea);
        JsonNode clearedIdeaAsync = client.ideas().updateAsync(42, clearDescription)
            .get(5, TimeUnit.SECONDS);
        check(clearedIdeaAsync.get("id").asInt() == 42
                && clearedIdeaAsync.get("description").isNull(),
            "ideas.updateAsync returned " + clearedIdeaAsync);
        check(ideaUpdates.get() == 2,
            "expected two PATCH /ideas/42 requests, got " + ideaUpdates.get());
        Map<String, Object> previewAttrs = new LinkedHashMap<>();
        previewAttrs.put("status", "planned");
        previewAttrs.put("update_both", false);
        JsonNode preview = client.ideas().statusPreview(42, previewAttrs);
        check("consumer-review-42".equals(preview.path("review").asText())
                && "planned".equals(preview.path("next_idea").asText()),
            "ideas.statusPreview returned " + preview);
        JsonNode previewAsync = client.ideas().statusPreviewAsync(42, previewAttrs)
            .get(5, TimeUnit.SECONDS);
        check("consumer-review-42".equals(previewAsync.path("review").asText())
                && previewAsync.path("can_update_both").asBoolean(),
            "ideas.statusPreviewAsync returned " + previewAsync);
        check(ideaPreviews.get() == 2,
            "expected two POST /ideas/42/status_preview requests, got "
                + ideaPreviews.get());
        Map<String, Object> changeAttrs = new LinkedHashMap<>();
        changeAttrs.put("status", preview.path("next_idea").asText());
        changeAttrs.put("update_both", false);
        changeAttrs.put("review", preview.path("review").asText());
        JsonNode changedIdea = client.ideas().changeStatus(42, changeAttrs);
        check("planned".equals(changedIdea.path("status").asText()),
            "ideas.changeStatus returned " + changedIdea);
        JsonNode changedIdeaAsync = client.ideas().changeStatusAsync(42, changeAttrs)
            .get(5, TimeUnit.SECONDS);
        check("planned".equals(changedIdeaAsync.path("status").asText()),
            "ideas.changeStatusAsync returned " + changedIdeaAsync);
        check(ideaChanges.get() == 2,
            "expected two POST /ideas/42/change_status requests, got "
                + ideaChanges.get());
        JsonNode issues = client.ideaIssues().list(42);
        check(issues.path("issues").size() == 1
                && "ENG-7".equals(issues.path("issues").get(0).path("identifier").asText())
                && "acme/widgets".equals(
                    issues.path("github_destination").path("repository").asText())
                && "jira-r1".equals(
                    issues.path("jira_destination").path("revision").asText())
                && "kept".equals(issues.path("extra").asText()),
            "ideaIssues.list returned " + issues);
        JsonNode issuesAsync = client.ideaIssues().listAsync(42).get(5, TimeUnit.SECONDS);
        check(issuesAsync.path("issues").size() == 1
                && "acme/widgets".equals(
                    issuesAsync.path("github_destination").path("repository").asText())
                && "kept".equals(issuesAsync.path("extra").asText()),
            "ideaIssues.listAsync returned " + issuesAsync);
        check(ideaIssueLists.get() == 2,
            "expected two GET /ideas/42/issues requests, got " + ideaIssueLists.get());
        Map<String, Object> issueSearch = new LinkedHashMap<>();
        issueSearch.put("provider", "app-27");
        issueSearch.put("query", "Export");
        JsonNode searchedIssues = client.ideaIssues().search(42, issueSearch);
        check(searchedIssues.path("issues").size() == 1
                && "ext-7".equals(
                    searchedIssues.path("issues").get(0).path("external_id").asText()),
            "ideaIssues.search returned " + searchedIssues);
        JsonNode searchedIssuesAsync = client.ideaIssues().searchAsync(42, issueSearch)
            .get(5, TimeUnit.SECONDS);
        check(searchedIssuesAsync.path("issues").size() == 1
                && "ENG-7".equals(
                    searchedIssuesAsync.path("issues").get(0).path("identifier").asText()),
            "ideaIssues.searchAsync returned " + searchedIssuesAsync);
        check(ideaIssueSearches.get() == 2,
            "expected two POST /ideas/42/issues/search requests, got "
                + ideaIssueSearches.get());
        Map<String, Object> issueLink = new LinkedHashMap<>();
        issueLink.put("identifier", "ENG-7");
        JsonNode linkedIssue = client.ideaIssues().create(42, issueLink);
        check(linkedIssue.path("issues").size() == 1
                && "jira-r1".equals(
                    linkedIssue.path("jira_destination").path("revision").asText()),
            "ideaIssues.create returned " + linkedIssue);
        JsonNode linkedIssueAsync = client.ideaIssues().createAsync(42, issueLink)
            .get(5, TimeUnit.SECONDS);
        check(linkedIssueAsync.path("issues").size() == 1
                && "jira-r1".equals(
                    linkedIssueAsync.path("jira_destination").path("revision").asText()),
            "ideaIssues.createAsync returned " + linkedIssueAsync);
        check(ideaIssueCreates.get() == 2,
            "expected two POST /ideas/42/issues requests, got " + ideaIssueCreates.get());
        Map<String, Object> issueUpdate = new LinkedHashMap<>();
        issueUpdate.put("sync", false);
        issueUpdate.put("confirm", true);
        JsonNode updatedIssue = client.ideaIssues().update(42, 7, issueUpdate);
        check(updatedIssue.path("issues").size() == 1
                && "ENG-7".equals(
                    updatedIssue.path("issues").get(0).path("identifier").asText())
                && "acme/widgets".equals(
                    updatedIssue.path("github_destination").path("repository").asText())
                && "kept".equals(updatedIssue.path("extra").asText()),
            "ideaIssues.update returned " + updatedIssue);
        JsonNode updatedIssueAsync = client.ideaIssues().updateAsync(42, 7, issueUpdate)
            .get(5, TimeUnit.SECONDS);
        check(updatedIssueAsync.path("issues").size() == 1
                && "app-27".equals(
                    updatedIssueAsync.path("providers").get(0).path("provider").asText())
                && "kept".equals(updatedIssueAsync.path("extra").asText()),
            "ideaIssues.updateAsync returned " + updatedIssueAsync);
        check(ideaIssueUpdates.get() == 2,
            "expected two PATCH /ideas/42/issues/7 requests, got "
                + ideaIssueUpdates.get());
        JsonNode refreshedIssue = client.ideaIssues().refresh(42, 7);
        check(refreshedIssue.path("issues").size() == 1
                && "jira-r1".equals(
                    refreshedIssue.path("jira_destination").path("revision").asText())
                && "kept".equals(refreshedIssue.path("extra").asText()),
            "ideaIssues.refresh returned " + refreshedIssue);
        JsonNode refreshedIssueAsync = client.ideaIssues().refreshAsync(42, 7)
            .get(5, TimeUnit.SECONDS);
        check(refreshedIssueAsync.path("issues").size() == 1
                && "acme/widgets".equals(
                    refreshedIssueAsync.path("github_destination").path("repository").asText())
                && "kept".equals(refreshedIssueAsync.path("extra").asText()),
            "ideaIssues.refreshAsync returned " + refreshedIssueAsync);
        check(ideaIssueRefreshes.get() == 2,
            "expected two POST /ideas/42/issues/7/refresh requests, got "
                + ideaIssueRefreshes.get());
        Map<String, Object> issueEvent = new LinkedHashMap<>();
        issueEvent.put("delivery_id", "123e4567-e89b-12d3-a456-426614174000");
        issueEvent.put("timestamp", 1_800_000_000);
        issueEvent.put("external_id", "ext-7");
        issueEvent.put("state_type", "completed");
        JsonNode eventAccepted = client.ideaIssues().statusEvent(42, 7, issueEvent);
        check(eventAccepted.path("accepted").asBoolean()
                && "kept".equals(eventAccepted.path("detail").asText()),
            "ideaIssues.statusEvent returned " + eventAccepted);
        JsonNode eventAcceptedAsync = client.ideaIssues().statusEventAsync(42, 7, issueEvent)
            .get(5, TimeUnit.SECONDS);
        check(eventAcceptedAsync.path("accepted").asBoolean()
                && "kept".equals(eventAcceptedAsync.path("detail").asText()),
            "ideaIssues.statusEventAsync returned " + eventAcceptedAsync);
        check(ideaIssueStatusEvents.get() == 2,
            "expected two POST /ideas/42/issues/7/status requests, got "
                + ideaIssueStatusEvents.get());
        Map<String, Object> issueUnlink = new LinkedHashMap<>();
        issueUnlink.put("confirm", true);
        JsonNode unlinkedIssue = client.ideaIssues().unlink(42, 8, issueUnlink);
        check(unlinkedIssue.path("issues").size() == 1
                && "ENG-7".equals(
                    unlinkedIssue.path("issues").get(0).path("identifier").asText())
                && "kept".equals(unlinkedIssue.path("extra").asText()),
            "ideaIssues.unlink returned " + unlinkedIssue);
        JsonNode unlinkedIssueAsync = client.ideaIssues().unlinkAsync(42, 8, issueUnlink)
            .get(5, TimeUnit.SECONDS);
        check(unlinkedIssueAsync.path("issues").size() == 1
                && "jira-r1".equals(
                    unlinkedIssueAsync.path("jira_destination").path("revision").asText())
                && "kept".equals(unlinkedIssueAsync.path("extra").asText()),
            "ideaIssues.unlinkAsync returned " + unlinkedIssueAsync);
        check(ideaIssueUnlinks.get() == 2,
            "expected two DELETE /ideas/42/issues/8 requests, got "
                + ideaIssueUnlinks.get());
        Map<String, Object> insightQuery = new LinkedHashMap<>();
        insightQuery.put("q", "Export report");
        insightQuery.put("origin", "external");
        insightQuery.put("page", 2);
        insightQuery.put("per_page", 20);
        Page insights = client.insights().list(insightQuery);
        check(insights.size() == 1 && insights.get(0).path("id").asInt() == 42
                && "external".equals(insights.get(0).path("origin").asText()),
            "insights.list returned " + insights.records());
        Page insightsAsync = client.insights().listAsync(insightQuery)
            .get(5, TimeUnit.SECONDS);
        check(insightsAsync.size() == 1 && insightsAsync.get(0).path("id").asInt() == 42,
            "insights.listAsync returned " + insightsAsync.records());
        check(insightLists.get() == 2,
            "expected two GET /insights requests, got " + insightLists.get());
        JsonNode foundInsight = client.insights().find(42);
        check(foundInsight.path("id").asInt() == 42
                && foundInsight.path("idea_id").asInt() == 7
                && foundInsight.path("contact_id").asInt() == 9
                && !foundInsight.path("found_by_ai").asBoolean(),
            "insights.find returned " + foundInsight);
        JsonNode foundInsightAsync = client.insights().findAsync(42)
            .get(5, TimeUnit.SECONDS);
        check(foundInsightAsync.path("id").asInt() == 42
                && !foundInsightAsync.has("insight"),
            "insights.findAsync returned " + foundInsightAsync);
        check(insightFinds.get() == 2,
            "expected two GET /insights/42 requests, got " + insightFinds.get());
        Map<String, Object> createInsight = new LinkedHashMap<>();
        createInsight.put("origin", "external");
        createInsight.put("kind", "asked");
        createInsight.put("quote", "Export all results");
        createInsight.put("said_at", "2026-12-01T09:00:00Z");
        createInsight.put("source_name", "Requests");
        createInsight.put("source_url", "https://example.org/cases/12");
        createInsight.put("external_id", "case-12");
        createInsight.put("idea_id", 7);
        createInsight.put("contact_id", 9);
        createInsight.put("request_id", "case-12");
        JsonNode createdInsight = client.insights().create(createInsight);
        check(createdInsight.path("id").asInt() == 42
                && "Export all results".equals(createdInsight.path("quote").asText()),
            "insights.create returned " + createdInsight);
        JsonNode createdInsightAsync = client.insights().createAsync(createInsight)
            .get(5, TimeUnit.SECONDS);
        check(createdInsightAsync.path("id").asInt() == 42
                && "external".equals(createdInsightAsync.path("origin").asText()),
            "insights.createAsync returned " + createdInsightAsync);
        check(insightCreates.get() == 2,
            "expected two POST /insights requests, got " + insightCreates.get());
        Map<String, Object> clearInsight = new LinkedHashMap<>();
        clearInsight.put("idea_id", null);
        clearInsight.put("source_url", null);
        JsonNode correctedInsight = client.insights().update(42, clearInsight);
        check(correctedInsight.get("idea_id").isNull()
                && correctedInsight.get("source_url").isNull(),
            "insights.update returned " + correctedInsight);
        JsonNode correctedInsightAsync = client.insights().updateAsync(42, clearInsight)
            .get(5, TimeUnit.SECONDS);
        check(correctedInsightAsync.get("idea_id").isNull()
                && correctedInsightAsync.get("source_url").isNull(),
            "insights.updateAsync returned " + correctedInsightAsync);
        check(insightUpdates.get() == 2,
            "expected two PATCH /insights/42 requests, got " + insightUpdates.get());
        Map<String, Object> firstMessage = new LinkedHashMap<>();
        firstMessage.put("from", "teammate");
        firstMessage.put("text", "We export every Friday.");
        Map<String, Object> secondMessage = new LinkedHashMap<>();
        secondMessage.put("from", "customer");
        secondMessage.put("text", "Need a calendar.");
        Map<String, Object> extractInsight = new LinkedHashMap<>();
        extractInsight.put("request_id", "interview-42");
        extractInsight.put("confirm", true);
        extractInsight.put("messages", List.of(firstMessage, secondMessage));
        JsonNode extractedInsight = client.insights().extract(extractInsight);
        check("queued".equals(extractedInsight.path("status").asText())
                && !extractedInsight.has("extraction"),
            "insights.extract returned an unexpected extraction");
        JsonNode extractedInsightAsync = client.insights().extractAsync(extractInsight)
            .get(5, TimeUnit.SECONDS);
        check("queued".equals(extractedInsightAsync.path("status").asText())
                && !extractedInsightAsync.has("extraction"),
            "insights.extractAsync returned an unexpected extraction");
        check(insightExtractions.get() == 2,
            "expected two POST /insights/extractions requests, got " + insightExtractions.get());
        JsonNode fetchedExtraction = client.insights().extraction("interview-42");
        check("completed".equals(fetchedExtraction.path("status").asText())
                && fetchedExtraction.path("candidates").size() == 1
                && !fetchedExtraction.has("extraction"),
            "insights.extraction returned an unexpected extraction");
        JsonNode fetchedExtractionAsync = client.insights().extractionAsync("interview-42")
            .get(5, TimeUnit.SECONDS);
        check("completed".equals(fetchedExtractionAsync.path("status").asText())
                && fetchedExtractionAsync.path("candidates").size() == 1
                && !fetchedExtractionAsync.has("extraction"),
            "insights.extractionAsync returned an unexpected extraction");
        check(insightExtractionFetches.get() == 2,
            "expected two GET /insights/extractions/interview-42 requests, got "
                + insightExtractionFetches.get());
        Map<String, Object> boardQuery = new LinkedHashMap<>();
        boardQuery.put("page", 2);
        boardQuery.put("per_page", 20);
        Page boards = client.boards().list(boardQuery);
        check(boards.size() == 1 && boards.get(0).path("id").asInt() == 3
                && "Feature requests".equals(boards.get(0).path("name").asText()),
            "boards.list returned " + boards.records());
        Page boardsAsync = client.boards().listAsync(boardQuery)
            .get(5, TimeUnit.SECONDS);
        check(boardsAsync.size() == 1 && boardsAsync.get(0).path("id").asInt() == 3,
            "boards.listAsync returned " + boardsAsync.records());
        check(boardLists.get() == 2,
            "expected two GET /boards requests, got " + boardLists.get());
        JsonNode board = client.boards().find(3);
        check(board.path("id").asInt() == 3
                && "Feature requests".equals(board.path("name").asText())
                && !board.has("board"),
            "boards.find returned " + board);
        JsonNode boardAsync = client.boards().findAsync(3).get(5, TimeUnit.SECONDS);
        check(boardAsync.path("id").asInt() == 3 && !boardAsync.has("board"),
            "boards.findAsync returned " + boardAsync);
        check(boardFinds.get() == 2,
            "expected two GET /boards/3 requests, got " + boardFinds.get());
        Map<String, Object> roadmapQuery = new LinkedHashMap<>();
        roadmapQuery.put("board_id", 3);
        roadmapQuery.put("status", "planned");
        roadmapQuery.put("page", 2);
        roadmapQuery.put("per_page", 20);
        Page roadmap = client.roadmap().list(roadmapQuery);
        check(roadmap.size() == 1 && roadmap.get(0).path("id").asInt() == 7
                && "planned".equals(roadmap.get(0).path("status").asText()),
            "roadmap.list returned " + roadmap.records());
        Page roadmapAsync = client.roadmap().listAsync(roadmapQuery)
            .get(5, TimeUnit.SECONDS);
        check(roadmapAsync.size() == 1 && roadmapAsync.get(0).path("id").asInt() == 7,
            "roadmap.listAsync returned " + roadmapAsync.records());
        check(roadmapLists.get() == 2,
            "expected two GET /roadmap requests, got " + roadmapLists.get());
        JsonNode roadmapPost = client.roadmap().find(7);
        check(roadmapPost.path("id").asInt() == 7
                && "Export filtered reports".equals(roadmapPost.path("title").asText())
                && !roadmapPost.has("post"),
            "roadmap.find returned " + roadmapPost);
        JsonNode roadmapPostAsync = client.roadmap().findAsync(7)
            .get(5, TimeUnit.SECONDS);
        check(roadmapPostAsync.path("id").asInt() == 7 && !roadmapPostAsync.has("post"),
            "roadmap.findAsync returned " + roadmapPostAsync);
        check(roadmapFinds.get() == 2,
            "expected two GET /roadmap/7 requests, got " + roadmapFinds.get());
        Map<String, Object> postQuery = new LinkedHashMap<>();
        postQuery.put("state", "draft");
        postQuery.put("idea_id", 42);
        postQuery.put("page", 2);
        postQuery.put("per_page", 20);
        Page posts = client.posts().list(postQuery);
        check(posts.size() == 1 && posts.get(0).path("id").asInt() == 7
                && "draft".equals(posts.get(0).path("state").asText()),
            "posts.list returned " + posts.records());
        Page postsAsync = client.posts().listAsync(postQuery)
            .get(5, TimeUnit.SECONDS);
        check(postsAsync.size() == 1 && postsAsync.get(0).path("id").asInt() == 7,
            "posts.listAsync returned " + postsAsync.records());
        check(postLists.get() == 2,
            "expected two GET /posts requests, got " + postLists.get());
        JsonNode post = client.posts().find(7);
        check(post.path("id").asInt() == 7
                && "draft".equals(post.path("state").asText())
                && post.path("live").isNull()
                && !post.has("post"),
            "posts.find returned " + post);
        JsonNode postAsync = client.posts().findAsync(7).get(5, TimeUnit.SECONDS);
        check(postAsync.path("id").asInt() == 7 && !postAsync.has("post"),
            "posts.findAsync returned " + postAsync);
        check(postFinds.get() == 2,
            "expected two GET /posts/7 requests, got " + postFinds.get());
        Map<String, Object> ideaAttrs = new LinkedHashMap<>();
        ideaAttrs.put("idea_id", 42);
        JsonNode createdPost = client.posts().create(ideaAttrs);
        check(createdPost.path("id").asInt() == 7
                && "draft".equals(createdPost.path("state").asText())
                && !createdPost.has("post"),
            "posts.create returned " + createdPost);
        JsonNode createdPostAsync = client.posts().createAsync(ideaAttrs)
            .get(5, TimeUnit.SECONDS);
        check(createdPostAsync.path("id").asInt() == 7 && !createdPostAsync.has("post"),
            "posts.createAsync returned " + createdPostAsync);
        check(postCreates.get() == 2,
            "expected two POST /posts requests, got " + postCreates.get());
        Map<String, Object> draftAttrs = new LinkedHashMap<>();
        draftAttrs.put("title", "Export filtered reports");
        draftAttrs.put("body_html", "<p>Download the selected rows.</p>");
        draftAttrs.put("board_id", null);
        draftAttrs.put("assignee_id", null);
        draftAttrs.put("version", 2);
        JsonNode updated = client.posts().update(7, draftAttrs);
        check(updated.path("version").asInt() == 3
                && updated.path("draft").path("board_id").isNull()
                && updated.path("draft").path("assignee_id").isNull()
                && !updated.has("post"),
            "posts.update returned " + updated);
        JsonNode updatedAsync = client.posts().updateAsync(7, draftAttrs)
            .get(5, TimeUnit.SECONDS);
        check(updatedAsync.path("version").asInt() == 3
                && updatedAsync.path("draft").path("assignee_id").isNull()
                && !updatedAsync.has("post"),
            "posts.updateAsync returned " + updatedAsync);
        check(postUpdates.get() == 2,
            "expected two PATCH /posts/7 requests, got " + postUpdates.get());
        Map<String, Object> postPreviewAttrs = new LinkedHashMap<>();
        postPreviewAttrs.put("version", 2);
        postPreviewAttrs.put("status", "planned");
        JsonNode postPreviewResult = client.posts().preview(7, postPreviewAttrs);
        check("post-review-token-7".equals(postPreviewResult.path("review").asText())
                && "planned".equals(postPreviewResult.path("status").asText())
                && "open".equals(postPreviewResult.path("idea_status").asText())
                && "draft".equals(postPreviewResult.path("post").path("state").asText())
                && !postPreviewResult.has("preview"),
            "posts.preview returned " + postPreviewResult);
        JsonNode postPreviewAsyncResult = client.posts().previewAsync(7, postPreviewAttrs)
            .get(5, TimeUnit.SECONDS);
        check("post-review-token-7".equals(postPreviewAsyncResult.path("review").asText())
                && !postPreviewAsyncResult.has("preview"),
            "posts.previewAsync returned " + postPreviewAsyncResult);
        check(postPreviews.get() == 2,
            "expected two POST /posts/7/preview requests, got " + postPreviews.get());
        Map<String, Object> publishAttrs = new LinkedHashMap<>(postPreviewAttrs);
        publishAttrs.put("review", postPreviewResult.get("review").asText());
        JsonNode published = client.posts().publish(7, publishAttrs);
        check("published".equals(published.path("state").asText())
                && published.path("version").asInt() == 3
                && "Export filtered report".equals(
                    published.path("live").path("title").asText())
                && !published.has("post"),
            "posts.publish returned " + published);
        JsonNode publishedAsync = client.posts().publishAsync(7, publishAttrs)
            .get(5, TimeUnit.SECONDS);
        check("published".equals(publishedAsync.path("state").asText())
                && publishedAsync.path("version").asInt() == 3
                && !publishedAsync.has("post"),
            "posts.publishAsync returned " + publishedAsync);
        check(postPublishes.get() == 2,
            "expected two POST /posts/7/publish requests, got " + postPublishes.get());
        Map<String, Object> unpublishAttrs = new LinkedHashMap<>();
        unpublishAttrs.put("version", 4);
        JsonNode unpublished = client.posts().unpublish(8, unpublishAttrs);
        check("unpublished".equals(unpublished.path("state").asText())
                && unpublished.path("version").asInt() == 5
                && "in_progress".equals(unpublished.path("status").asText())
                && !unpublished.has("post"),
            "posts.unpublish returned " + unpublished);
        JsonNode unpublishedAsync = client.posts().unpublishAsync(8, unpublishAttrs)
            .get(5, TimeUnit.SECONDS);
        check("unpublished".equals(unpublishedAsync.path("state").asText())
                && unpublishedAsync.path("version").asInt() == 5
                && !unpublishedAsync.has("post"),
            "posts.unpublishAsync returned " + unpublishedAsync);
        check(postUnpublishes.get() == 2,
            "expected two POST /posts/8/unpublish requests, got " + postUnpublishes.get());
        Map<String, Object> statusPreviewAttrs = new LinkedHashMap<>();
        statusPreviewAttrs.put("version", 4);
        statusPreviewAttrs.put("status", "planned");
        statusPreviewAttrs.put("update_both", false);
        JsonNode statusPreviewResult = client.posts().statusPreview(8, statusPreviewAttrs);
        check("status-review-token-8".equals(statusPreviewResult.path("review").asText())
                && "planned".equals(statusPreviewResult.path("next_post").asText())
                && "published".equals(statusPreviewResult.path("state").asText())
                && statusPreviewResult.path("can_update_both").asBoolean()
                && !statusPreviewResult.has("preview"),
            "posts.statusPreview returned " + statusPreviewResult);
        JsonNode statusPreviewAsyncResult = client.posts().statusPreviewAsync(8, statusPreviewAttrs)
            .get(5, TimeUnit.SECONDS);
        check("status-review-token-8".equals(statusPreviewAsyncResult.path("review").asText())
                && !statusPreviewAsyncResult.has("preview"),
            "posts.statusPreviewAsync returned " + statusPreviewAsyncResult);
        check(postStatusPreviews.get() == 2,
            "expected two POST /posts/8/status_preview requests, got "
                + postStatusPreviews.get());
        Map<String, Object> postChangeAttrs = new LinkedHashMap<>(statusPreviewAttrs);
        postChangeAttrs.put("review", statusPreviewResult.get("review").asText());
        JsonNode changedStatus = client.posts().changeStatus(8, postChangeAttrs);
        check("planned".equals(changedStatus.path("status").asText())
                && changedStatus.path("version").asInt() == 5
                && "published".equals(changedStatus.path("state").asText())
                && !changedStatus.has("post"),
            "posts.changeStatus returned " + changedStatus);
        JsonNode changedStatusAsync = client.posts().changeStatusAsync(8, postChangeAttrs)
            .get(5, TimeUnit.SECONDS);
        check("planned".equals(changedStatusAsync.path("status").asText())
                && changedStatusAsync.path("version").asInt() == 5
                && !changedStatusAsync.has("post"),
            "posts.changeStatusAsync returned " + changedStatusAsync);
        check(postStatusChanges.get() == 2,
            "expected two POST /posts/8/change_status requests, got "
                + postStatusChanges.get());
        Map<String, Object> shippingAttrs = new LinkedHashMap<>();
        shippingAttrs.put("idea_ids", List.of(42, 57));
        shippingAttrs.put("ship_posts_on_publish", false);
        JsonNode shippingPreview = client.newsItems().shippingPreview(3, shippingAttrs);
        check("shipping-review-token-3".equals(shippingPreview.path("review").asText())
                && shippingPreview.path("changes").size() == 2
                && shippingPreview.path("changes").get(0).path("topic_id").asInt() == 42
                && shippingPreview.path("changes").get(1).path("topic_id").asInt() == 57
                && "kept".equals(
                    shippingPreview.path("changes").get(0).path("server_note").asText())
                && "kept".equals(shippingPreview.path("server_extra").asText())
                && !shippingPreview.has("preview")
                && !shippingPreview.has("outer"),
            "newsItems.shippingPreview returned " + shippingPreview);
        JsonNode shippingPreviewAsync =
            client.newsItems().shippingPreviewAsync(3, shippingAttrs)
                .get(5, TimeUnit.SECONDS);
        check("shipping-review-token-3".equals(shippingPreviewAsync.path("review").asText())
                && shippingPreviewAsync.path("changes").size() == 2
                && shippingPreviewAsync.path("changes").get(1).path("topic_id").asInt() == 57
                && !shippingPreviewAsync.has("preview"),
            "newsItems.shippingPreviewAsync returned " + shippingPreviewAsync);
        check(newsItemShippingPreviews.get() == 2,
            "expected two POST /news_centers/3/news_items/shipping_preview requests, got "
                + newsItemShippingPreviews.get());
      }
      System.out.println("CONSUMER CHECK OK: id=123 sync/async, article redirects, "
          + "collection and Help Center contents sync/async, ticket reads, search, writes, "
          + "activity, linking and deletion, ideas reads, writes and reviewed status changes, "
          + "idea issue discovery, search, linking, creation, sync, refresh, status events "
          + "and unlinking sync/async, insights list, find, create, update, extract and "
          + "extraction sync/async, boards list and find sync/async, roadmap list and find "
          + "sync/async, posts list, find, create, update, preview, publish, unpublish, "
          + "status preview and status change sync/async, news items shipping preview "
          + "sync/async, lazy page two "
          + "fetched once, java=" + System.getProperty("java.version"));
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
