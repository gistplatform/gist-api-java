package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayInputStream;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Manual live smoke runner ported from the Ruby and Python smoke scripts. It lives in test
 * sources so it is excluded from the runtime artifact and is not a JUnit test class.
 */
public final class SmokeRunner {
  static final String BASE_URL = "https://api.getgist.com";
  static final String WORKSPACE_ID = "4uowcpnl";

  private static final String USAGE = "usage: GIST_API_KEY=<demo api key> scripts/smoke";
  private static final String COLLECTIONS_UPDATE_SKIP =
      "the API returns 500 until convertfox-external-api#97 is fixed";
  private static final byte[] PNG = Base64.getDecoder().decode(
      "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==");
  private static final DateTimeFormatter PROCESSED_AT =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss").withZone(ZoneOffset.UTC);

  interface ClientFactory {
    GistClient create(String accessToken, String baseUrl);
  }

  private interface Action<T> {
    T run() throws Exception;
  }

  private interface Sleeper {
    void sleep(long millis) throws InterruptedException;
  }

  private static final class SkipException extends RuntimeException {
    SkipException(String reason) {
      super(reason);
    }
  }

  private static final class StepFailure extends RuntimeException {
    StepFailure() {
      super(null, null, false, false);
    }
  }

  private final GistClient client;
  private final PrintStream out;
  private final Sleeper sleeper;
  private final String runId;
  private final String email;
  private final List<String> failedSteps = new ArrayList<>();
  private final List<String> skips = new ArrayList<>();
  private final Set<String> skippedSteps = new HashSet<>();

  private int passed;
  private int failures;
  private Object teammateId;
  private String teammateEmail;
  private boolean teammatesListOk;
  private boolean teammatesEmpty;
  private Object contactId;
  private Object conversationId;
  private Object messageId;
  private Object smokeTagId;
  private Object conversationTagId;
  private Object companyId;
  private Object pipelineId;
  private boolean campaignForUnsubscribeOk;
  private boolean campaignForUnsubscribeEmpty;

  public static void main(String[] args) {
    int code = runCli(
        System.getenv(),
        args,
        System.out,
        System.err,
        (token, baseUrl) -> GistClient.builder()
            .accessToken(token)
            .baseUrl(baseUrl)
            .build());
    if (code != 0) {
      System.exit(code);
    }
  }

  static int runCli(
      Map<String, String> env,
      String[] args,
      PrintStream out,
      PrintStream err,
      ClientFactory factory) {
    if (args != null && args.length > 0) {
      err.println(USAGE);
      return 2;
    }
    String apiKey = env == null ? null : env.get("GIST_API_KEY");
    if (apiKey == null || apiKey.trim().isEmpty()) {
      err.println(USAGE);
      return 2;
    }
    GistClient client;
    try {
      client = factory.create(apiKey, BASE_URL);
    } catch (RuntimeException e) {
      err.println("abort: invalid configuration");
      return 2;
    }
    try (GistClient owned = client) {
      JsonNode info;
      try {
        info = owned.tokenInfo();
      } catch (RuntimeException e) {
        err.println("abort: token_info failed");
        return 1;
      }
      JsonNode workspace = info != null && info.isObject() ? info.get("workspace_id") : null;
      if (workspace == null
          || !workspace.isTextual()
          || !WORKSPACE_ID.equals(workspace.textValue())) {
        err.println("abort: workspace identity mismatch");
        return 1;
      }
      SmokeRunner runner = new SmokeRunner(owned, out);
      try {
        runner.run();
      } catch (RuntimeException e) {
        err.println("abort: smoke failed");
        return 1;
      }
      out.print(runner.report());
      return runner.failures == 0 ? 0 : 1;
    }
  }

  SmokeRunner(GistClient client, PrintStream out) {
    this(client, out, SmokeRunner::sleep);
  }

  SmokeRunner(GistClient client, PrintStream out, Sleeper sleeper) {
    this.client = client;
    this.out = out;
    this.sleeper = sleeper;
    this.runId =
        Long.toHexString(System.currentTimeMillis())
            + "-"
            + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    this.email = "t3test-java-" + runId + "@example.com";
  }

  void run() {
    checkTeams();
    checkResources();
    checkContacts();
    checkPagination();
    checkEvent();
    checkConversations();
    checkMore();
    checkTags();
    checkContactDelete();
    checkErrors();
  }

  String report() {
    StringBuilder builder = new StringBuilder();
    builder.append("counts: passed=")
        .append(passed)
        .append(" failed=")
        .append(failures)
        .append(" skipped=")
        .append(skips.size())
        .append('\n');
    for (String name : failedSteps) {
      builder.append("failed: ").append(name).append('\n');
    }
    for (String skip : skips) {
      builder.append("skip: ").append(skip).append('\n');
    }
    return builder.toString();
  }

  private String name(String label) {
    return "t3test-java-" + runId + "-" + label;
  }

  private void checkTeams() {
    Page teammatesPage = step("teammates.list", () -> client.teammates().list());
    teammatesListOk = teammatesPage != null;
    List<JsonNode> teammates = records(teammatesPage);
    teammatesEmpty = teammates != null && teammates.isEmpty();
    Page teamsPage = step("teams.list", () -> client.teams().list());
    teammateId = findFirst("teammates", teammates, id -> client.teammates().find(id));
    if (teammates != null && !teammates.isEmpty()) {
      teammateEmail = text(teammates.get(0), "email");
    }
    findFirst("teams", records(teamsPage), id -> client.teams().find(id));
  }

  private void checkResources() {
    listAndFind("segments", () -> client.segments().list(), id -> client.segments().find(id));
    listAndFind("forms", () -> client.forms().list(), id -> client.forms().find(id));
    listAndFind("campaigns", () -> client.campaigns().list(), id -> client.campaigns().find(id));
    listAndFind(
        "subscription_types",
        () -> client.subscriptionTypes().list(),
        id -> client.subscriptionTypes().find(id));
    step("events.list", () -> client.events().list(map("event_type", "all")).records());
  }

  private void checkEvent() {
    step("events.track", () -> {
      need(contactId, "contact was not created");
      client.events().track(map("event_name", name("event"), "email", email));
      return null;
    });
  }

  private void checkContacts() {
    JsonNode contact = step(
        "contacts.create",
        () -> client.contacts().create(map("email", email, "name", name("contact"))));
    contactId = responseId(contact);

    step("contacts.find", () -> {
      Object id = need(contactId, "contact was not created");
      JsonNode found = client.contacts().find(id);
      if (!sameId(found, id)) {
        throw new StepFailure();
      }
      return found;
    });

    step("contacts.find_by", () -> {
      Object id = need(contactId, "contact was not created");
      JsonNode found = client.contacts().findBy(map("email", email));
      if (!sameId(found, id)) {
        throw new StepFailure();
      }
      return found;
    });

    String updatedName = name("contact-updated");
    step("contacts.create upsert", () -> {
      Object id = need(contactId, "contact was not created");
      JsonNode updated = client.contacts().create(
          map("id", id, "email", email, "name", updatedName));
      if (!sameId(updated, id)) {
        throw new StepFailure();
      }
      if (!updatedName.equals(text(updated, "name"))) {
        throw new StepFailure();
      }
      return updated;
    });

    step("contacts.find_by async after upsert", () -> {
      Object id = need(contactId, "contact was not created");
      JsonNode found = await(client.contacts().findByAsync(map("email", email)));
      if (!sameId(found, id)) {
        throw new StepFailure();
      }
      if (!updatedName.equals(text(found, "name"))) {
        throw new StepFailure();
      }
      return found;
    });
  }

  private void checkPagination() {
    Page page = step("contacts.list", () -> client.contacts().list(map("per_page", 2)));
    if (page == null) {
      recordFailure("contacts.list next_page", "prerequisite failed");
      return;
    }
    if (!page.hasNextPage()) {
      recordSkip("contacts.list next_page", "there is no next page");
      return;
    }
    step("contacts.list next_page", () -> {
      Page following = page.nextPage();
      if (following == null || following.size() == 0 || following.get(0) == null) {
        throw new StepFailure();
      }
      JsonNode first = page.get(0);
      if (first == null) {
        throw new StepFailure();
      }
      if (sameId(following.get(0), responseId(first))) {
        throw new StepFailure();
      }
      return following;
    });
  }

  private void checkConversations() {
    JsonNode conversation = step("conversations.create", () -> {
      need(contactId, "contact was not created");
      return client.conversations().create(
          map("from", map("email", email), "body", "Smoke test"));
    });
    conversationId = responseId(conversation);
    checkConversationActions();
    checkConversationMessages();
  }

  private void checkConversationActions() {
    step("conversations.reply", () -> {
      Object id = need(conversationId, "conversation was not created");
      Object tid = teammateIdRequired();
      client.conversations().reply(
          id,
          map(
              "message_type", "reply",
              "from", map("type", "teammate", "teammate_id", tid),
              "body", "Smoke reply"));
      return null;
    });

    step("conversations.note", () -> {
      Object id = need(conversationId, "conversation was not created");
      Object tid = teammateIdRequired();
      client.conversations().reply(
          id,
          map(
              "message_type", "note",
              "from", map("type", "teammate", "teammate_id", tid),
              "body", "Smoke note"));
      return null;
    });

    step("conversations.assign", () -> {
      Object id = need(conversationId, "conversation was not created");
      Object tid = teammateIdRequired();
      client.conversations().assign(
          id,
          map("teammate_id", tid, "assignee_id", tid, "assignee_type", "teammate"));
      return null;
    });

    step("conversations.unassign", () -> {
      Object id = need(conversationId, "conversation was not created");
      Object tid = teammateIdRequired();
      client.conversations().unassign(id, map("teammate_id", tid));
      return null;
    });

    step("conversations.update close", () -> {
      Object id = need(conversationId, "conversation was not created");
      Object tid = teammateIdRequired();
      client.conversations().update(id, map("state", "closed", "teammate_id", tid));
      return null;
    });
  }

  private void checkConversationMessages() {
    step("conversations.messages", () -> {
      Object id = need(conversationId, "conversation was not created");
      List<JsonNode> messages =
          client.conversations().messages(id, map("with_notes", true)).records();
      if (messages.size() < 3) {
        throw new StepFailure();
      }
      JsonNode first = messages.get(0);
      Object mid = responseId(first);
      if (mid == null) {
        throw new StepFailure();
      }
      messageId = mid;
      return messages;
    });

    step("conversations.tag", () -> {
      Object id = need(conversationId, "conversation was not created");
      Object mid = need(messageId, "no message is available");
      JsonNode conversation = client.conversations().tag(
          id, map("message_id", mid, "tags", "gist-api-smoke"));
      JsonNode tags = conversation == null ? null : conversation.get("tags");
      if (tags == null || !tags.isArray()) {
        throw new StepFailure();
      }
      JsonNode found = null;
      for (JsonNode record : tags) {
        if (record != null
            && record.isObject()
            && "gist-api-smoke".equals(text(record, "name"))) {
          found = record;
          break;
        }
      }
      if (found == null) {
        throw new StepFailure();
      }
      conversationTagId = responseId(found);
      return conversation;
    });

    step("conversations.untag", () -> {
      Object id = need(conversationId, "conversation was not created");
      Object mid = need(messageId, "no message is available");
      Object tagId = need(conversationTagId, "the conversation was not tagged");
      client.conversations().untag(id, map("message_id", mid, "tag_id", tagId));
      return null;
    });
  }

  private void checkMore() {
    checkWorkspace();
    checkCompanies();
    checkNotes();
    checkDeals();
    checkAssets();
    checkHelpCenter();
    checkNews();
    checkEcommerce();
    checkSearch();
    checkLookups();
  }

  private void checkWorkspace() {
    step("token_info", () -> {
      JsonNode info = client.tokenInfo();
      if (info == null || !info.isObject()) {
        throw new StepFailure();
      }
      JsonNode workspace = info.get("workspace_id");
      if (workspace == null
          || !workspace.isTextual()
          || workspace.textValue().isEmpty()
          || !WORKSPACE_ID.equals(workspace.textValue())) {
        throw new StepFailure();
      }
      return info;
    });
    step("company_properties.list", () -> client.companyProperties().list().records());
  }

  private void checkCompanies() {
    String externalId = name("company-external");
    String domain = name("company") + ".example.com";
    JsonNode company = step("companies.create", () -> client.companies().create(
        map("external_id", externalId, "name", name("company"), "domain", domain)));
    companyId = responseId(company);

    step("companies.find", () -> {
      Object id = need(companyId, "company was not created");
      return client.companies().find(id);
    });

    step("companies.find_by", () -> {
      Object id = need(companyId, "company was not created");
      JsonNode found = client.companies().findBy(map("external_id", externalId));
      if (!sameId(found, id)) {
        throw new StepFailure();
      }
      return found;
    });

    step("companies.update", () -> {
      Object id = need(companyId, "company was not created");
      String updatedName = name("company-updated");
      JsonNode updated = client.companies().update(id, map("name", updatedName));
      if (!updatedName.equals(text(updated, "name"))) {
        throw new StepFailure();
      }
      return updated;
    });

    step("companies.list", () -> client.companies().list(map("per_page", 5)).records());
    checkContactCompanies();
  }

  private void checkContactCompanies() {
    step("contacts.add_company", () -> {
      Object cid = need(contactId, "contact was not created");
      Object coid = need(companyId, "company was not created");
      client.contacts().addCompany(cid, map("id", coid));
      return null;
    });

    step("contacts.companies", () -> {
      Object cid = need(contactId, "contact was not created");
      Object coid = need(companyId, "company was not created");
      List<Object> ids = new ArrayList<>();
      for (JsonNode company : client.contacts().companies(cid).records()) {
        ids.add(responseId(company));
      }
      if (!ids.contains(coid)) {
        throw new StepFailure();
      }
      return null;
    });

    step("companies.contacts", () -> {
      Object coid = need(companyId, "company was not created");
      Object cid = need(contactId, "contact was not created");
      List<Object> ids = new ArrayList<>();
      for (JsonNode contact : client.companies().contacts(coid).records()) {
        ids.add(responseId(contact));
      }
      if (!ids.contains(cid)) {
        throw new StepFailure();
      }
      return null;
    });

    step("contacts.remove_company", () -> {
      Object cid = need(contactId, "contact was not created");
      Object coid = need(companyId, "company was not created");
      client.contacts().removeCompany(cid, coid);
      return null;
    });
  }

  private void checkNotes() {
    checkNotesOn(
        "contact_notes",
        client.contactNotes(),
        () -> need(contactId, "contact was not created"));
    checkNotesOn(
        "company_notes",
        client.companyNotes(),
        () -> need(companyId, "company was not created"));
  }

  private void checkNotesOn(String name, Notes notes, Supplier<Object> parentId) {
    String producer = name + ".create";
    JsonNode note = step(producer, () -> notes.create(
        parentId.get(),
        map("content", "Smoke note", "author_id", teammateIdRequired())));
    Object noteId = responseId(note);

    step(name + ".find", () -> {
      notes.find(parentId.get(), noteIdRequired(noteId, producer));
      return null;
    });
    step(name + ".update", () -> {
      notes.update(
          parentId.get(), noteIdRequired(noteId, producer), map("content", "Smoke note 2"));
      return null;
    });
    step(name + ".list", () -> notes.list(parentId.get()).records());
    step(name + ".delete", () -> {
      notes.delete(parentId.get(), noteIdRequired(noteId, producer));
      return null;
    });
  }

  private Object noteIdRequired(Object noteId, String producer) {
    return need(noteId, "note was not created", producer);
  }

  private void checkDeals() {
    JsonNode pipeline = step("pipelines.create", () -> client.pipelines().create(
        map(
            "name", name("pipeline"),
            "stages", List.of(map("name", name("pipeline-stage"), "probability", 10)))));
    pipelineId = responseId(pipeline);

    step("pipelines.find", () -> client.pipelines().find(
        need(pipelineId, "pipeline was not created")));
    step("pipelines.update", () -> {
      client.pipelines().update(
          need(pipelineId, "pipeline was not created"),
          map("name", name("pipeline-updated")));
      return null;
    });
    step("pipelines.list", () -> client.pipelines().list().records());

    Object stageId = checkStages(pipelineId);
    checkDealRecords(pipelineId, stageId);

    step("stages.delete", () -> {
      Object pid = need(pipelineId, "pipeline was not created");
      Object sid = need(stageId, "stage was not created");
      client.stages().delete(pid, sid);
      return null;
    });
    step("pipelines.delete", () -> {
      client.pipelines().delete(need(pipelineId, "pipeline was not created"));
      return null;
    });
  }

  private Object checkStages(Object pipelineId) {
    JsonNode stage = step("stages.create", () -> client.stages().create(
        need(pipelineId, "pipeline was not created"),
        map("name", name("stage"), "probability", 50)));
    Object stageId = responseId(stage);

    step("stages.find", () -> client.stages().find(
        need(pipelineId, "pipeline was not created"),
        need(stageId, "stage was not created")));
    step("stages.update", () -> {
      client.stages().update(
          need(pipelineId, "pipeline was not created"),
          need(stageId, "stage was not created"),
          map("name", name("stage-updated")));
      return null;
    });
    step("stages.list", () -> client.stages().list(
        need(pipelineId, "pipeline was not created")).records());
    return stageId;
  }

  private void checkDealRecords(Object pipelineId, Object stageId) {
    String externalId = name("deal-external");
    JsonNode deal = step("deals.create", () -> {
      need(pipelineId, "pipeline was not created");
      return client.deals().create(
          map(
              "external_id", externalId,
              "name", name("deal"),
              "stage_id", need(stageId, "no stage")));
    });
    Object dealId = responseId(deal);

    step("deals.find_by", () -> {
      Object id = need(dealId, "deal was not created");
      JsonNode found = client.deals().findBy(map("external_id", externalId));
      if (!sameId(found, id)) {
        throw new StepFailure();
      }
      return found;
    });
    step("deals.find", () -> client.deals().find(need(dealId, "deal was not created")));
    step("deals.update", () -> {
      client.deals().update(
          need(dealId, "deal was not created"), map("name", name("deal-updated")));
      return null;
    });
    step("deals.list", () -> client.deals().list(
        map("pipeline_id", pipelineId)).records());
    step("deals.delete", () -> {
      client.deals().delete(need(dealId, "deal was not created"));
      return null;
    });
  }

  private void checkAssets() {
    step("assets.upload", () -> {
      JsonNode asset = client.assets().upload(
          new ByteArrayInputStream(PNG), "smoke.png", "image/png");
      String url = text(asset, "url");
      if (url == null || !url.startsWith("https://")) {
        throw new StepFailure();
      }
      return asset;
    });
  }

  private void checkHelpCenter() {
    JsonNode collection = step("collections.create", () -> client.collections().create(
        map("translations", map("en", map("name", name("collection"))))));
    Object collectionId = responseId(collection);

    step("collections.find", () -> client.collections().find(
        need(collectionId, "collection was not created")));
    recordSkip("collections.update", COLLECTIONS_UPDATE_SKIP);
    step("collections.list", () -> client.collections().list().records());
    checkArticles(collectionId);
    step("collections.delete", () -> {
      client.collections().delete(need(collectionId, "collection was not created"));
      return null;
    });
  }

  private void checkArticles(Object collectionId) {
    String producer = "articles.create";
    JsonNode article = step(producer, () -> {
      Object parentId = need(collectionId, "collection was not created");
      return client.articles().create(
          map(
              "parent_id", parentId,
              "translations", map("en", articleTranslation(name("article")))));
    });
    Object articleId = responseId(article);

    step("articles.find", () -> client.articles().find(
        need(articleId, "article was not created", producer)));
    step("articles.update", () -> {
      Object id = need(articleId, "article was not created", producer);
      client.articles().update(
          id,
          map("translations", map("en", articleTranslation(name("article-updated")))));
      return null;
    });
    step("articles.list", () -> client.articles().list().records());
    step("articles.search", () -> client.articles().search(
        map("search_text", name("article"))).records());
    step("articles.settings", () -> client.articles().settings());
    step("articles.delete", () -> {
      client.articles().delete(need(articleId, "article was not created", producer));
      return null;
    });
  }

  private Map<String, Object> articleTranslation(String title) {
    return map(
        "title", title,
        "description", "Smoke",
        "html_text", "<p>Smoke test</p>",
        "status", "draft",
        "author_id", teammateIdRequired());
  }

  private void checkNews() {
    Page centersPage = step("news_centers.list", () -> client.newsCenters().list());
    if (centersPage == null) {
      recordFailure("news_items", "prerequisite failed");
      return;
    }
    List<JsonNode> centers = centersPage.records();
    if (centers.isEmpty()) {
      recordSkip("news_items", "there is no news center");
      return;
    }
    Object centerId = responseId(centers.get(0));
    step("news_centers.find", () -> client.newsCenters().find(centerId));

    String producer = "news_items.create";
    JsonNode item = step(producer, () -> client.newsItems().create(
        centerId,
        map(
            "author_id", teammateIdRequired(),
            "status", "draft",
            "translations", map(
                "en", map("title", name("news"), "content", "<p>Smoke</p>")))));
    Object itemId = responseId(item);

    step("news_items.find", () -> client.newsItems().find(
        centerId, need(itemId, "news item was not created", producer)));
    step("news_items.update", () -> {
      Object id = need(itemId, "news item was not created", producer);
      client.newsItems().update(
          centerId,
          id,
          map("translations", map(
              "en", map("title", name("news-updated"), "content", "<p>Smoke</p>"))));
      return null;
    });
    step("news_items.list", () -> client.newsItems().list(centerId).records());
    step("news_items.delete", () -> {
      client.newsItems().delete(
          centerId, need(itemId, "news item was not created", producer));
      return null;
    });
  }

  private void checkEcommerce() {
    Page storesPage = step("ecommerce.stores.list", () -> client.ecommerce().stores().list());
    if (storesPage == null) {
      recordFailure("ecommerce", "prerequisite failed");
      return;
    }
    String storeName = name("store");
    JsonNode created = step("ecommerce.stores.create", () -> client.ecommerce().stores().create(
        map(
            "name", storeName,
            "domain", "https://" + storeName + ".example.com",
            "currency_code", "USD")));
    Object storeId = responseFieldId(created, "store_id");
    if (storeId == null || (storeId instanceof String && ((String) storeId).trim().isEmpty())) {
      recordFailure("ecommerce", "prerequisite failed");
      return;
    }

    step("ecommerce.stores.find", () -> client.ecommerce().stores().find(storeId));
    step("ecommerce.stores.update", () -> {
      client.ecommerce().stores().update(storeId, map("name", storeName));
      return null;
    });

    String customerId = name("customer");
    // The API validates ecommerce customer email deliverability via validate_email_dns;
    // example.com is rejected for this resource, so only ecommerce uses Mailinator as in Node.
    String customerEmail = customerId + "@mailinator.com";
    step("ecommerce.customers.create", () -> client.ecommerce().customers().create(
        storeId,
        map(
            "customer_id", customerId,
            "email_address", customerEmail,
            "first_name", name("customer-first"))));
    step("ecommerce.customers.find", () -> client.ecommerce().customers().find(
        storeId, customerId));
    step("ecommerce.customers.update", () -> {
      client.ecommerce().customers().update(
          storeId, customerId, map("last_name", name("customer-last")));
      return null;
    });

    String categoryId = name("category");
    step("ecommerce.categories.create", () -> client.ecommerce().categories().create(
        storeId, map("category_id", categoryId, "name", name("category"))));
    step("ecommerce.categories.find", () -> client.ecommerce().categories().find(
        storeId, categoryId));
    step("ecommerce.categories.update", () -> {
      client.ecommerce().categories().update(
          storeId, categoryId, map("name", name("category-updated")));
      return null;
    });

    String productId = name("product");
    step("ecommerce.products.create", () -> client.ecommerce().products().create(
        storeId,
        map("product_id", productId, "title", name("product"), "price", 1000)));
    step("ecommerce.products.find", () -> client.ecommerce().products().find(
        storeId, productId));
    step("ecommerce.products.update", () -> {
      client.ecommerce().products().update(
          storeId, productId, map("title", name("product-updated")));
      return null;
    });

    String variantId = name("variant");
    step("ecommerce.variants.create", () -> client.ecommerce().variants().create(
        storeId,
        productId,
        map("product_variant_id", variantId, "title", name("variant"), "price", 1000)));
    step("ecommerce.variants.find", () -> client.ecommerce().variants().find(
        storeId, productId, variantId));
    step("ecommerce.variants.update", () -> {
      client.ecommerce().variants().update(
          storeId, productId, variantId, map("title", name("variant-updated")));
      return null;
    });

    List<Map<String, Object>> lineItems = List.of(map(
        "product_id", productId,
        "product_variant_id", variantId,
        "quantity", 1,
        "price", 1000));
    step("ecommerce.carts.create", () -> client.ecommerce().carts().create(
        storeId,
        customerId,
        map(
            "currency_code", "USD",
            "order_total", 1000,
            "line_items", lineItems,
            "checkout_url", "https://" + name("checkout") + ".example.com/cart")));
    step("ecommerce.carts.delete", () -> {
      client.ecommerce().carts().delete(storeId, customerId);
      return null;
    });

    String orderId = name("order");
    String processedAt = PROCESSED_AT.format(Instant.now());
    step("ecommerce.orders.create", () -> client.ecommerce().orders().create(
        storeId,
        map(
            "order_id", orderId,
            "customer_id", customerId,
            "currency_code", "USD",
            "order_total", 1000,
            "financial_status", "pending",
            "line_items", lineItems,
            "processed_at", processedAt)));
    step("ecommerce.orders.update", () -> {
      client.ecommerce().orders().update(
          storeId, orderId, map("financial_status", "paid", "line_items", lineItems));
      return null;
    });
  }

  private void checkSearch() {
    List<Map<String, Object>> filter = List.of(map(
        "criteria", List.of(map(
            "key", "state", "operator", "IN", "value", List.of("open", "closed")))));
    Page first = step("conversations.search", () -> client.conversations().search(
        filter, map("per_page", 1)));
    if (first == null) {
      recordFailure("conversations.search next_page", "prerequisite failed");
      return;
    }
    if (!first.hasNextPage()) {
      recordSkip("conversations.search next_page", "there is no next page");
      return;
    }
    step("conversations.search next_page", () -> {
      Page following = first.nextPage();
      if (following == null || following.size() == 0 || following.get(0) == null) {
        throw new StepFailure();
      }
      JsonNode firstRecord = first.get(0);
      if (firstRecord == null) {
        throw new StepFailure();
      }
      if (sameId(following.get(0), responseId(firstRecord))) {
        throw new StepFailure();
      }
      return following;
    });
  }

  private void checkLookups() {
    step("teammates.find_by", () -> {
      String value = teammateEmail;
      if (value == null || value.trim().isEmpty()) {
        if (teammatesListOk) {
          throw new SkipException("no teammate email");
        }
        throw new StepFailure();
      }
      Object tid = teammateIdRequired();
      JsonNode found = client.teammates().findBy(map("email", value));
      if (!sameId(found, tid)) {
        throw new StepFailure();
      }
      return found;
    });

    JsonNode campaign = step("campaigns.list for unsubscribe", () -> {
      Page page = client.campaigns().list();
      List<JsonNode> campaignRecords = page.records();
      campaignForUnsubscribeOk = true;
      campaignForUnsubscribeEmpty = campaignRecords.isEmpty();
      return campaignRecords.isEmpty() ? null : campaignRecords.get(0);
    });
    step("campaigns.subscribe", () -> {
      client.campaigns().subscribe(campaignIdRequired(campaign), map("email", email));
      return null;
    });
    step("campaigns.unsubscribe", () -> {
      client.campaigns().unsubscribe(campaignIdRequired(campaign), map("email", email));
      return null;
    });
  }

  private Object campaignIdRequired(JsonNode campaign) {
    if (campaign == null) {
      if (campaignForUnsubscribeOk && campaignForUnsubscribeEmpty) {
        throw new SkipException("no campaign");
      }
      throw new StepFailure();
    }
    Object id = responseId(campaign);
    if (id == null) {
      throw new StepFailure();
    }
    return id;
  }

  private void checkTags() {
    String tagName = name("tag");
    JsonNode tag = step("tags.create", () -> client.tags().create(map("name", tagName)));
    smokeTagId = responseId(tag);
    Map<String, Object> params = map(
        "name", tagName, "contacts", List.of(map("email", email)));

    step("tags.tag_contacts", () -> {
      need(contactId, "contact was not created");
      need(smokeTagId, "tag was not created");
      client.tags().tagContacts(params);
      return null;
    });
    step("tags.untag_contacts", () -> {
      need(contactId, "contact was not created");
      need(smokeTagId, "tag was not created");
      client.tags().untagContacts(params);
      return null;
    });
    step("tags.delete", () -> {
      client.tags().delete(need(smokeTagId, "tag was not created"));
      return null;
    });
  }

  private void checkContactDelete() {
    JsonNode deleted = step("contacts.delete", () -> client.contacts().delete(
        need(contactId, "contact was not created")));
    if (deleted == null) {
      recordFailure("contacts.find after delete", "prerequisite failed");
      return;
    }
    expectError("contacts.find after delete", NotFoundError.class, () -> {
      Object id = need(contactId, "contact was not created");
      for (int i = 0; i < 10; i++) {
        client.contacts().find(id);
        sleeper.sleep(2000L);
      }
      return null;
    });
  }

  private void checkErrors() {
    expectError("bad access token", AuthenticationError.class, () -> {
      try (GistClient bad = GistClient.builder()
          .accessToken("bad")
          .baseUrl(client.baseUrl())
          .build()) {
        bad.teammates().list();
      }
      return null;
    });

    expectError("unreachable base_url", ConnectionError.class, () -> {
      int port;
      try (ServerSocket reserved = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
        port = reserved.getLocalPort();
      }
      String url = "https://127.0.0.1:" + port;
      try (GistClient unreachable = GistClient.builder()
          .accessToken("x")
          .baseUrl(url)
          .openTimeout(Duration.ofSeconds(1))
          .build()) {
        unreachable.teammates().list();
      }
      return null;
    });
  }

  private Object teammateIdRequired() {
    if (teammateId != null) {
      return teammateId;
    }
    if (teammatesEmpty) {
      throw new SkipException("no teammate is available");
    }
    throw new StepFailure();
  }

  private <T> T step(String name, Action<T> action) {
    try {
      T result = action.run();
      passed++;
      return result;
    } catch (SkipException e) {
      recordSkip(name, e.getMessage());
      return null;
    } catch (Exception e) {
      recordFailure(name, safeFailureReason(e));
      return null;
    }
  }

  private void expectError(
      String name, Class<? extends Throwable> errorType, Action<Void> action) {
    step(name, () -> {
      try {
        action.run();
      } catch (SkipException e) {
        throw e;
      } catch (Exception error) {
        if (errorType.isInstance(error)) {
          return null;
        }
        throw new StepFailure();
      }
      throw new StepFailure();
    });
  }

  private <T> T need(T value, String reason) {
    return need(value, reason, null);
  }

  private <T> T need(T value, String reason, String producer) {
    boolean missing =
        value == null || (value instanceof String && ((String) value).trim().isEmpty());
    if (!missing) {
      return value;
    }
    if (producer != null && skippedSteps.contains(producer)) {
      throw new SkipException(reason);
    }
    throw new StepFailure();
  }

  private <T> Object findFirst(
      String name, List<JsonNode> records, Function<Object, T> finder) {
    if (records == null) {
      recordFailure(name + ".find", "prerequisite failed");
      return null;
    }
    if (records.isEmpty()) {
      recordSkip(name + ".find", "the list is empty");
      return null;
    }
    Object id = responseId(records.get(0));
    if (id == null) {
      recordFailure(name + ".find", "unexpected response");
      return null;
    }
    step(name + ".find", () -> {
      finder.apply(id);
      return null;
    });
    return id;
  }

  private void listAndFind(String name, Supplier<Page> lister, Function<Object, ?> finder) {
    Page page = step(name + ".list", lister::get);
    findFirst(name, records(page), finder);
  }

  private void recordFailure(String name, String safeReason) {
    failures++;
    failedSteps.add(name + ": " + safeReason);
  }

  static String safeFailureReason(Throwable error) {
    if (error == null) {
      return "operation failed";
    }
    if (error instanceof AuthenticationError) {
      return apiFailure("authentication failed", (ApiError) error);
    }
    if (error instanceof PermissionError) {
      return apiFailure("permission denied", (ApiError) error);
    }
    if (error instanceof BadRequestError) {
      return apiFailure("bad request", (ApiError) error);
    }
    if (error instanceof NotFoundError) {
      return apiFailure("not found", (ApiError) error);
    }
    if (error instanceof UnprocessableEntityError) {
      return apiFailure("unprocessable entity", (ApiError) error);
    }
    if (error instanceof RateLimitError) {
      return apiFailure("rate limited", (ApiError) error);
    }
    if (error instanceof ServerError) {
      return apiFailure("server error", (ApiError) error);
    }
    if (error instanceof ApiError) {
      return apiFailure("api error", (ApiError) error);
    }
    if (error instanceof ConnectionError) {
      return "connection failed";
    }
    if (error instanceof StepFailure) {
      return "unexpected response";
    }
    if (error instanceof IllegalArgumentException) {
      return "invalid argument";
    }
    if (error instanceof Error) {
      return "sdk error";
    }
    return "operation failed";
  }

  private static String apiFailure(String category, ApiError error) {
    Integer status = error.getStatus();
    return status == null ? category : category + " (HTTP " + status + ")";
  }

  private void recordSkip(String name, String reason) {
    skips.add(name + ": " + reason);
    skippedSteps.add(name);
  }

  private static List<JsonNode> records(Page page) {
    return page == null ? null : page.records();
  }

  private static Object responseId(JsonNode response) {
    if (response == null || !response.isObject()) {
      return null;
    }
    return idValue(response.get("id"));
  }

  private static Object responseFieldId(JsonNode response, String field) {
    if (response == null || !response.isObject()) {
      return null;
    }
    return idValue(response.get(field));
  }

  private static Object idValue(JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (node.isTextual()) {
      return node.textValue();
    }
    if (node.isIntegralNumber()) {
      return node.longValue();
    }
    return null;
  }

  private static boolean sameId(JsonNode response, Object id) {
    return id != null && Objects.equals(responseId(response), id);
  }

  private static String text(JsonNode node, String field) {
    if (node == null || !node.isObject()) {
      return null;
    }
    JsonNode value = node.get(field);
    return value != null && value.isTextual() ? value.textValue() : null;
  }

  private static Map<String, Object> map(Object... keyValues) {
    Map<String, Object> result = new LinkedHashMap<>();
    for (int i = 0; i < keyValues.length; i += 2) {
      result.put((String) keyValues[i], keyValues[i + 1]);
    }
    return result;
  }

  private static <T> T await(CompletableFuture<T> future) {
    try {
      return future.get(30, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new ConnectionError(e);
    } catch (ExecutionException e) {
      Throwable cause = e.getCause();
      if (cause instanceof RuntimeException) {
        throw (RuntimeException) cause;
      }
      if (cause instanceof Error) {
        throw (Error) cause;
      }
      throw new ConnectionError(cause);
    } catch (java.util.concurrent.TimeoutException e) {
      future.cancel(true);
      throw new ConnectionError(e);
    }
  }

  private static void sleep(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new StepFailure();
    }
  }
}
