# gist-api-java

A Java 11+ client for the [Gist API](https://developers.getgist.com/): contacts, conversations, companies, notes, deals and pipelines, events, tags, subscription types, segments, forms, campaigns, teams and teammates, help center articles, collections, help center contents, article redirects, ticket types, ticket states, tickets, ticket writes, private ticket activity and ticket linking, sharing and deletion, ideas and reviewed idea status changes, idea issue discovery, linking, creation, sync, refresh, status events and unlinking, insight listing, capture and edits, transcript extraction and retrieval, feedback boards, public roadmap, private posts with reviewed publishing and status changes, news with shipping previews, file uploads and ecommerce.

Resource methods return Jackson `JsonNode` values: the API's JSON with its outer wrapper removed where the resource method identifies one. List methods return a `Page` (see [Pagination](#pagination)). Every synchronous operation has a `CompletableFuture` counterpart with an `Async` suffix. Attributes and filters are passed as `Map<String, ?>` with literal API field names; caller input is never mutated.

## Installation

The coordinates for 1.1.0 are `com.getgist:gist-api:1.1.0` (package `com.getgist.api`). If this version is unavailable on Maven Central, build and install it from a checkout:

```sh
mvn clean install
```

After the local install, consumers can resolve `1.1.0` from the local Maven repository. Publication steps are in [RELEASING.md](RELEASING.md).

Maven:

```xml
<dependency>
  <groupId>com.getgist</groupId>
  <artifactId>gist-api</artifactId>
  <version>1.1.0</version>
</dependency>
```

Gradle:

```groovy
implementation("com.getgist:gist-api:1.1.0")
```

Java 11 or later is required. The two direct runtime dependencies are Apache HttpClient 5 (`httpclient5`) and Jackson 2 Databind; Maven and Gradle resolve them transitively.

## Quick start

Use a test workspace. The quick start creates or updates a contact. Later examples show independent operations, including deletes. Replace the sample IDs with your own test records before running them.

```java
import com.fasterxml.jackson.databind.JsonNode;
import com.getgist.api.GistClient;
import java.util.Map;

try (GistClient client = GistClient.builder()
    .accessToken(System.getenv("GIST_API_KEY"))
    .build()) {
  JsonNode contact = client.contacts().create(Map.of(
      "email", "ada@example.com",
      "name", "Ada Lovelace"));
  long id = contact.get("id").asLong();

  for (JsonNode record : client.contacts().list(Map.of("per_page", 50))) {
    System.out.println(record.path("email").asText());
  }
}
```

The examples below assume `Map`, `List`, `LinkedHashMap`, `Duration`, `Page`, `CompletableFuture`, `JsonNode` and the SDK classes are imported.

### Maps, IDs and JsonNode results

Attribute and query methods take `Map<String, ?>`. Top-level keys are sent literally; nested maps and lists pass through unchanged, including unknown keys. The SDK never mutates the maps or lists you pass in; forced fields are applied to copies. Query entries whose value is `null` are omitted, while `false` and `0` are kept. JSON bodies preserve explicit `null` values; use a mutable map such as `LinkedHashMap` when a body needs a `null` value, because `Map.of` rejects nulls.

```java
Map<String, Object> attrs = new LinkedHashMap<>();
attrs.put("email", "ada@example.com");
attrs.put("name", "Ada");
attrs.put("company_id", null); // explicit JSON null in the request body
client.contacts().create(attrs);
```

Single-record methods unwrap the envelope named by that method and return the record as `JsonNode`. Whole-body methods return the complete response body. List methods wrap the records and pagination metadata in a `Page`; records are `JsonNode` values. Unknown response keys are preserved, empty 2xx bodies return `null` from single/whole-body methods (or an empty `Page` from list methods), and a non-empty 2xx invalid JSON body raises `ApiError`.

IDs in JSON results are `JsonNode` values, not Java strings or numbers. Convert them before passing them as positional IDs: `contact.get("id").asLong()`, `tag.get("id").asLong()` or `article.get("slug_id").asText()`. Positional IDs accept a non-null, non-blank string or integer, reject `.` and `..` locally before I/O, and reject a `JsonNode` passed directly. Parent IDs are validated before child IDs.

### Synchronous and CompletableFuture calls

Every resource method has an async counterpart named with an `Async` suffix that returns `CompletableFuture<T>`. Both forms share request construction, input validation, parsing and retry rules. Input validation failures complete an async future exceptionally with the same `IllegalArgumentException` the synchronous method throws.

```java
CompletableFuture<JsonNode> future = client.contacts().findAsync(42);
future.thenAccept(contact ->
    System.out.println(contact.path("email").asText()));
```

`get()` throws `ExecutionException` whose `getCause()` is the SDK exception; `join()` wraps it in `CompletionException`. See [Errors](#errors) for an example. `Page.nextPageAsync()` lets you fetch subsequent pages on demand.

### Client lifetime

`GistClient` owns the transport, its connection pool, its scheduler and one cached instance of each resource reader (`client.contacts() == client.contacts()`). Create one client per configuration, share it across threads, and close it when finished with try-with-resources or `close()`. Closing is idempotent, cancels active operations, and makes later requests fail with `IllegalStateException`. Do not close a client while requests are still in flight. `toString()` shows the class and base URL only, and there is no public accessor for the access token.

## Configuration

`GistClient.builder()` accepts:

| Builder method | Default | Description |
| --- | --- | --- |
| `accessToken(String)` | required | API key or OAuth access token. Raw tokens and `"Bearer <token>"` are both accepted; the client always sends one `Authorization: Bearer <token>` header. |
| `baseUrl(String)` | `"https://api.getgist.com"` | API base URL. Trailing slashes are stripped; credentials, query strings and fragments are rejected. The path prefix is preserved once on every request and pagination link. |
| `openTimeout(Duration)` | `5s` | Connection open timeout. |
| `readTimeout(Duration)` | `30s` | Response read timeout. |
| `maxRetries(int)` | `2` | Extra attempts for retryable failures. Set to `0` to disable retries. |

```java
try (GistClient client = GistClient.builder()
    .accessToken(System.getenv("GIST_API_KEY"))
    .baseUrl("https://api.getgist.com")
    .openTimeout(Duration.ofSeconds(5))
    .readTimeout(Duration.ofSeconds(30))
    .maxRetries(2)
    .build()) {
  System.out.println(client.baseUrl());
}
```

Invalid options fail before any I/O with `IllegalArgumentException`:

- The token is trimmed and one leading case-insensitive `Bearer` token plus separating whitespace is removed; it must then be non-empty printable ASCII (`U+0021` through `U+007E`) with no spaces or control characters. Invalid tokens are never echoed in the error message.
- `baseUrl` must be an absolute `http` or `https` URL with a non-empty host and optional port; credentials, query strings, fragments and malformed URLs are rejected. HTTP redirects are not followed; a 3xx response raises plain `ApiError`.
- Both timeouts must be positive and non-null. The transport caps both at `Duration.ofNanos(Long.MAX_VALUE)` (about 292 years) to prevent deadline overflow. `openTimeout` applies to connection establishment. System DNS resolution can block the calling thread outside this timeout, including on async calls. `readTimeout` applies to reading the response, including a stalled response body. `maxRetries` must be a non-negative integer.

The HTTP client does not follow redirects or perform hidden transport retries; the SDK owns the whole attempt budget. See [Retries](#retries).

## Authentication

Use an API key from the Gist dashboard: [Settings → API key](https://app.getgist.com/projects/_/settings/api-key). Full API keys work on every endpoint except `ideaIssues.statusEvent`, which requires a token issued to the linked provider application's Gist OAuth grant (see the table below). Read-only API keys allow GET requests (except `posts.list`, `posts.find` and `insights.extraction`, which they deny with `403`) and the allowlisted POST searches `conversations.search`, `tickets.search` and `ideaIssues.search`; POST, PATCH and DELETE calls outside the server allowlist (including `contacts.batchCreate`, `assets.upload`, `insights.extract`, `posts.create`, `posts.update`, `posts.preview`, `posts.publish`, `posts.unpublish`, `posts.statusPreview`, `posts.changeStatus`, `newsItems.shippingPreview`, tag writes and `conversations.untag`) return `403` (`PermissionError`).

OAuth access tokens work only on the resources an app's scopes cover; elsewhere the API returns `401` (`AuthenticationError`). The SDK only sends the bearer token; OAuth grants and token refresh are outside the SDK.

| Resource or operation | OAuth token |
| --- | --- |
| `contacts.find`, `list`, `findBy`, `create`, `delete`, `deleteBy`, `batchCreate` | Yes |
| `contacts.batchStatus`, `contacts.companies`, `contacts.addCompany`, `contacts.removeCompany` | No: API key only |
| `conversations` (including `search`) | Yes |
| `events.list` | Yes |
| `events.track` | No: API key only |
| `tags` | Yes |
| `teams`, `teammates` | Yes |
| `ticketTypes`, `ticketStates`, `tickets.list`, `tickets.find`, `tickets.search`, `tickets.messages` | Yes with `read_tickets` scope |
| `tickets.create`, `tickets.update`, `tickets.addNote`, `tickets.assign`, `tickets.changeStatus`, `tickets.link`, `tickets.unlink`, `tickets.share`, `tickets.delete`, `conversations.convertToTicket` | Yes with `write_tickets`; customer creation and conversion also need `write_conversations` |
| `ideas.list`, `ideas.find` | Yes with `read_ideas` scope |
| `ideas.create`, `ideas.update` | Yes with `write_ideas` scope |
| `ideas.statusPreview`, `ideas.changeStatus` | Yes with `publish_feedback` scope |
| `ideaIssues.list`, `ideaIssues.search` | Yes with `read_ideas` scope |
| `ideaIssues.create`, `ideaIssues.refresh`, `ideaIssues.unlink` | Yes with `write_ideas` scope; controlling links also need `publish_feedback` for refresh and unlink |
| `ideaIssues.update` | Yes with `publish_feedback` scope |
| `ideaIssues.statusEvent` | Yes with `write_ideas` scope on a token issued to the linked provider application's Gist OAuth grant; controlling links also need `publish_feedback` |
| `insights.list`, `insights.find` | Yes with `read_insights` scope |
| `insights.create`, `insights.update` | Yes with `write_insights` scope |
| `insights.extract`, `insights.extraction` | No: API key only (full workspace key; read-only keys get 403) |
| `boards.list`, `boards.find`, `roadmap.list`, `roadmap.find` | Yes with `read_ideas` scope |
| `posts.list`, `posts.find`, `posts.create`, `posts.update`, `posts.preview`, `posts.publish`, `posts.unpublish`, `posts.statusPreview`, `posts.changeStatus` | Yes with `publish_feedback` scope; full workspace API keys only (read-only keys get 403 even on GET) |
| `client.tokenInfo` | Yes, with any valid token |
| Subscription types, segments, forms, campaigns, companies, company properties, notes, pipelines, stages, deals, articles, collections, help center contents, article redirects, assets, news and ecommerce | No: API key only |

The API rate limit is 100 requests per 10 seconds per workspace. Requests over the limit return `429` (`RateLimitError`); the client retries them as described under [Retries](#retries).

## Contacts

```java
// List contacts (query params include page, per_page, order, order_by and filters)
Page contacts = client.contacts().list(Map.of("per_page", 50, "page", 1));
contacts.forEach(contact -> System.out.println(contact.path("email").asText()));

// Find by id, email or user_id
JsonNode byId = client.contacts().find(42);
JsonNode byEmail = client.contacts().findBy(Map.of("email", "ada@example.com"));
JsonNode byUserId = client.contacts().findBy(Map.of("user_id", "user-123"));

// Create or update (upsert) by id, email or user_id
JsonNode created = client.contacts().create(Map.of(
    "email", "ada@example.com", "name", "Ada Lovelace"));
JsonNode updated = client.contacts().create(Map.of("id", 42, "name", "Ada Byron"));
JsonNode identified = client.contacts().create(Map.of(
    "user_id", "user-123", "email", "ada@example.com"));

// Delete by id, email or user_id
client.contacts().delete(42);
client.contacts().deleteBy(Map.of("email", "ada@example.com"));
client.contacts().deleteBy(Map.of("user_id", "user-123"));

// Batch create and check import status
JsonNode batch = client.contacts().batchCreate(Map.of(
    "contacts", List.of(
        Map.of("email", "ada@example.com"),
        Map.of("email", "grace@example.com"))));
JsonNode batchStatus = client.contacts().batchStatus(batch.get("batch_id").asText());
```

`findBy` and `deleteBy` take exactly one non-blank `"email"` or `"user_id"` and raise `IllegalArgumentException` otherwise; `find`, `delete` and `batchStatus` reject missing, blank or dot IDs locally. `create` is an upsert matched by `id`, then `user_id`, then `email`. Attribute fields use literal API names such as `email`, `user_id`, `name`, `custom_properties`, `tags` and `company_id`.

Deletes run in the background: `find` can still return the contact for a few seconds after `delete`/`deleteBy`. `batchCreate` requires a `contacts` array locally and returns the whole body (including `batch_id` and `status`); the import runs asynchronously. `batchStatus` returns the whole body, including any `errors` entries once an import completes.

Do not pass `email` or `user_id` to `contacts.list`: the server treats them as a single-contact lookup branch, leaving the page empty. Use `findBy` instead. The server enforces filter combination rules and maps invalid filters to `BadRequestError`.

Companies a contact belongs to:

```java
Page companies = client.contacts().companies(42);
JsonNode added = client.contacts().addCompany(42, Map.of("id", 7));
client.contacts().addCompany(42, Map.of("external_id", "acme-1"));
client.contacts().removeCompany(42, 7);
```

`contacts.companies` returns a page with at most one company and empty pagination metadata. `addCompany` links one company by `id` or `external_id`, replacing any existing link; `removeCompany` removes that link.

## Conversations

```java
// List conversations (page, per_page up to 150, status, order, order_by,
// updated_since, created_since, starting_after)
Page conversations = client.conversations().list(
    Map.of("status", "open", "per_page", 20, "page", 1));
Page ordered = client.conversations().list(Map.of(
    "order", "asc", "order_by", "updated_at", "updated_since", 1_700_000_000));
Page cursor = client.conversations().list(Map.of("starting_after", "opaque-cursor"));

// Find, create and delete
long conversationId = 101;
JsonNode conversation = client.conversations().find(conversationId);
JsonNode newConversation = client.conversations().create(Map.of(
    "from", Map.of("email", "ada@example.com"),
    "body", "Hello"));
client.conversations().delete(conversationId);

// Close, snooze and reopen
client.conversations().update(conversationId, Map.of(
    "state", "closed", "teammate_id", 9));
client.conversations().update(conversationId, Map.of(
    "state", "snoozed", "snooze_until", 1_800_000_000, "teammate_id", 9));
client.conversations().update(conversationId, Map.of(
    "state", "open", "teammate_id", 9));

// Messages and replies (message_type "reply" or "note")
Page messages = client.conversations().messages(conversationId, Map.of("per_page", 50));
Page messagesWithNotes = client.conversations().messages(
    conversationId, Map.of("with_notes", true));
client.conversations().reply(conversationId, Map.of(
    "message_type", "reply",
    "from", Map.of("type", "teammate", "teammate_id", 9),
    "body", "Hi Ada!"));
client.conversations().reply(conversationId, Map.of(
    "message_type", "note",
    "from", Map.of("type", "teammate", "teammate_id", 9),
    "body", "Follow up next week"));

// Assignment and priority
client.conversations().assign(conversationId, Map.of(
    "teammate_id", 9, "assignee_id", 9, "assignee_type", "teammate"));
client.conversations().unassign(conversationId, Map.of("teammate_id", 9));
client.conversations().prioritize(conversationId, Map.of(
    "teammate_id", 9, "priority", "priority"));

// Conversation counts
JsonNode counts = client.conversations().counts();
JsonNode teamCounts = client.conversations().teamCounts();
JsonNode teammateCounts = client.conversations().teammateCounts();

// Tag and untag a message
client.conversations().tag(conversationId, Map.of(
    "message_id", 500, "tags", "vip, trial"));
// Conversation tags are separate from contact tags: take tag_id from the
// conversation's "tags", not from tags.list.
client.conversations().untag(conversationId, Map.of("message_id", 500, "tag_id", 12));
```

`conversations.create` requires `from` (a contact sender map with `id`, `user_id` or `email`) and `body`; `message_type: "note"` creates a note. `conversations.update` accepts `state`/`status`, `snooze_until`, `title`, `custom_properties` and actor fields such as `teammate_id`; state changes require an active teammate or bot actor server-side, and snoozed conversations require a future `snooze_until`. `messages` includes notes only when `with_notes` is literal `true`.

`reply` requires `message_type`, `body` and `from`; the Java map uses the literal key `"from"`. Replying to a non-open conversation reopens it server-side. `assign` and `prioritize` require an actor (for example `teammate_id` or `email`); `unassign` forces `assignee_id: null` on a copy of the attributes, overriding any caller value without mutating the caller's map. `counts`, `teamCounts` and `teammateCounts` unwrap `conversation_count`.

`tag` takes a comma-separated `tags` string and an optional `message_id`; server-side at most 5 tags can be applied to one message. Conversation tags are separate from contact tags, so take `tag_id` from the conversation's `"tags"` rather than `tags.list`. `untag` sends a JSON body on DELETE. `conversations.delete` soft-deletes the conversation.

### Search

```java
List<Map<String, Object>> filter = List.of(
    Map.of("criteria", List.of(
        Map.of("key", "state", "operator", "=", "value", "open"))));

Page results = client.conversations().search(filter, Map.of("per_page", 50));
Page next = results.nextPage(); // re-POSTs the same filter_query body
```

`search()` and `search(Map<String, ?> params)` send an empty `filter_query: []` with the map as query options (`page`, `per_page`, `order`, `order_by`/`sort`, `status`, `updated_since`, `created_since`, `starting_after`). To send filter blocks, pass a `List` of block maps as the first argument to `search(Object filterQuery, Map<String, ?> params)`; `search(Map)` is the query-options overload, not a filter block. The search is always `POST /conversations/search` with `{"filter_query": ...}` in the JSON body. `nextPage()` and `autoPagingIterable()` re-POST the snapshotted original body to the link's path and query, never GET, and a POST 503 is not retried. See the API reference for the [`filter_query` schema](https://developers.getgist.com/api/#search-conversations); invalid filters return `BadRequestError`.

## Events

```java
// List events; event_type "all" includes built-in events
client.events().list(Map.of("event_type", "all", "per_page", 50));

// Track an event
client.events().track(Map.of(
    "event_name", "Clicked Signup Button",
    "email", "ada@example.com",
    "properties", Map.of("plan", "pro")));
```

`events.track` takes `event_name`, one contact identifier (`id`, `user_id` or `email`) and optional unrestricted `properties` and `occurred_at`. OAuth tokens can call `events.list`; `events.track` is API-key only.

## Tags

```java
// List, create and rename tags
client.tags().list(Map.of("per_page", 50));
JsonNode tag = client.tags().create(Map.of("name", "VIP"));
long tagId = tag.get("id").asLong();
client.tags().update(tagId, Map.of("name", "VIP customers"));

// Tag contacts (creates the tag if needed); pass id for an existing tag
client.tags().tagContacts(Map.of(
    "name", "VIP", "contacts", List.of(Map.of("email", "ada@example.com"))));
client.tags().tagContacts(Map.of(
    "id", 727, "name", "VIP",
    "contacts", List.of(Map.of("id", 42), Map.of("user_id", "user-123"))));

// Remove a tag from contacts
client.tags().untagContacts(Map.of(
    "name", "VIP", "contacts", List.of(Map.of("email", "ada@example.com"))));
client.tags().untagContacts(Map.of(
    "id", 727, "name", "VIP", "contacts", List.of(Map.of("id", 42))));

client.tags().delete(tagId);
```

`create` sends only `name`; `update` posts `id` and `name` (the server uses POST, not PATCH, for tag updates). `tagContacts` and `untagContacts` require a non-blank `name`, a non-empty `contacts` array of maps, and optional `id`; a null `id` is omitted. `untagContacts` copies each contact map with string keys and forces `untag: true`, leaving caller maps unchanged. Each contact map resolves by `id`, `user_id` or `email`.

## Subscription types

```java
client.subscriptionTypes().list();
client.subscriptionTypes().find(43);

// Subscribe or unsubscribe a contact by email, user_id or contact_id
client.subscriptionTypes().subscribe(43, Map.of("email", "ada@example.com"));
client.subscriptionTypes().subscribe(43, Map.of("user_id", "user-123"));
client.subscriptionTypes().subscribe(43, Map.of("contact_id", 42));
client.subscriptionTypes().unsubscribe(43, Map.of("email", "ada@example.com"));
```

Subscription type operations are API-key only and are not paginated; list metadata is empty. `subscribe` forces `subscribed_status: true` and `unsubscribe` forces `subscribed_status: false`, overriding caller values on a copy. Provide one of `email`, `user_id` or `contact_id`; both methods return the whole response body rather than an envelope.

## Segments

```java
client.segments().list(Map.of("page", 1, "per_page", 20, "include_count", true));
client.segments().find(7, Map.of("include_count", true));
```

Segments are API-key only. `list` returns a `Page`; `find` accepts optional `include_count` and unwraps `segment`.

## Forms

```java
client.forms().list(Map.of("page", 1, "per_page", 20));
JsonNode form = client.forms().find(42161287);
Page submissions = client.forms().submissions(42161287, Map.of(
    "page", 1, "per_page", 50, "subscription_state", "active"));
JsonNode subscribed = client.forms().subscribe(42161287, Map.of(
    "fields", Map.of("name", "Ada", "email", "ada@example.com")));
```

`forms.find` sends `form_id` as a query parameter rather than a path segment. `submissions` returns a `Page` of `form_subscriptions` records. `subscribe` takes a `fields` map (with an `email` plus any configured required fields) and returns the whole flat acknowledgement/redirect body, including `confirmation_pending`; it has no envelope or error marker. All forms operations are API-key only; `list` and `submissions` use at most 60 items per page.

## Campaigns

```java
client.campaigns().list(Map.of("page", 1, "per_page", 20));
client.campaigns().find(39);
client.campaigns().subscribe(39, Map.of("email", "ada@example.com"));
client.campaigns().subscribe(39, Map.of("user_id", "user-123"));
client.campaigns().unsubscribe(3, Map.of("email", "jane@example.com"));
```

`campaigns.subscribe` forces `id` from the positional argument over caller attributes; `campaigns.unsubscribe` forces both `id` and `unsubscribed: true`. Both return the whole response body, which includes the server's `"campaign"` wrapper. Campaigns are API-key only.

## Teams

```java
client.teams().list();
client.teams().find(814865);
```

`teams.list` returns a `Page` for the single active teams response; it is not paginated, so its pagination metadata is empty. Teams allow OAuth tokens with `read_teams`.

## Teammates

```java
client.teammates().list();
client.teammates().find(9539);
client.teammates().findBy(Map.of("email", "agent@example.com"));
```

`teammates.list` is not paginated and its metadata is empty. `findBy` requires a non-blank `"email"`. **Until the API is fixed**, when no active teammate matches, `teammates.find` and `teammates.findBy` raise `ServerError` (the API answers HTTP 500 instead of 404; defect #111). If the server returns 404, the client raises `NotFoundError` as usual. Teammates allow OAuth tokens with `read_teammates`.

## Companies

```java
// List companies (external_id and domain are not filters: use findBy)
client.companies().list(Map.of("page", 1, "per_page", 20));

// Find by id, external_id or domain
JsonNode company = client.companies().find(7);
client.companies().findBy(Map.of("external_id", "acme-1"));
client.companies().findBy(Map.of("domain", "acme.com"));

// Create or update: matches an existing company by external_id, then domain
client.companies().create(Map.of(
    "external_id", "acme-1", "name", "Acme", "domain", "acme.com"));
client.companies().update(7, Map.of("name", "Acme Inc"));
client.companies().delete(7);

// List a company's contacts
client.companies().contacts(7);

// Company properties (custom fields)
client.companyProperties().list();
client.companyProperties().create(Map.of(
    "name", "Monthly Spend",
    "data_type", "number",
    "description", "MRR in USD"));
```

`companies.list` rejects `external_id` and `domain` locally with an `IllegalArgumentException` naming the field and pointing to `companies.findBy`; `findBy` requires exactly one non-blank `external_id` or `domain`. Conflicts such as duplicate `external_id`/`domain` return HTTP 409 and raise plain `ApiError`. `companies.contacts` returns a `Page`. `companyProperties.list` is not paginated and `create` takes `name`, `data_type` (`string`, `number`, `boolean` or `date`) and optional `description`. Companies and company properties are API-key only.

## Notes

```java
// Notes on a contact
client.contactNotes().list(42);
JsonNode note = client.contactNotes().create(42, Map.of(
    "content", "Called about renewal", "author_id", 9));
long noteId = note.get("id").asLong();
client.contactNotes().find(42, noteId);
client.contactNotes().update(42, noteId, Map.of("content", "Updated note"));
client.contactNotes().delete(42, noteId);

// Company notes use the same methods with a company id
client.companyNotes().list(7);
client.companyNotes().create(7, Map.of(
    "content", "Renewal note", "author_id", 9));
```

`contactNotes()` and `companyNotes()` are separate `Notes` instances bound to the contacts and companies paths; every method takes the parent id first and the note id second for `find`, `update` and `delete`. `content` and `author_id` are required on create; `author_id` must identify an active teammate server-side, and update accepts optional `updated_by_id`. Notes are API-key only.

## Pipelines and stages

```java
// Pipelines
client.pipelines().list();
client.pipelines().find(3);
client.pipelines().create(Map.of(
    "name", "Sales",
    "stages", List.of(
        Map.of("name", "Lead", "probability", 10),
        Map.of("name", "Won", "probability", 100))));
client.pipelines().update(3, Map.of("name", "Sales"));
// Deleting a pipeline that still has deals raises plain ApiError with status 409.
client.pipelines().delete(3);

// Stages belong to a pipeline
client.stages().list(3);
client.stages().find(3, 11);
client.stages().create(3, Map.of("name", "Demo", "probability", 50));
client.stages().update(3, 11, Map.of("name", "Demo booked"));
client.stages().delete(3, 11);
```

Pipelines and stages are not paginated, so list pages have empty metadata. `stages` methods take `pipelineId` before the stage id. Omitting `stages` on create uses the server's default stages; supplied stages need a non-blank `name` and `probability`. Won/lost stages reject `probability` and `position` changes on update and cannot be deleted. A pipeline or stage holding deals returns HTTP 409 and raises plain `ApiError` (not `ServerError`). Both resources are API-key only.

## Deals

```java
// List deals (external_id is not a filter: use findBy)
client.deals().list(Map.of("pipeline_id", 3, "status", "open"));
client.deals().find(21);
client.deals().findBy(Map.of("external_id", "crm-21"));

// Create or update: matches an existing deal by external_id
client.deals().create(Map.of(
    "external_id", "crm-21",
    "name", "Acme renewal",
    "stage_id", 11,
    "amount", 4990));
client.deals().update(21, Map.of("amount", 5000));
client.deals().delete(21);
```

`deals.list` rejects `external_id` locally and points to `deals.findBy`; `findBy` requires a non-blank `external_id`. `deals.create` is an upsert matched by `external_id`; new deals need `name` and `stage_id`. Duplicate `external_id` values return HTTP 409 plain `ApiError`. Deals are API-key only.

## Articles and collections

```java
// Ids are the slug_id from API responses
client.articles().list(Map.of("status", "published"));
client.articles().find("how-to-reset");
client.articles().search(Map.of("search_text", "refund"));
client.articles().settings();

// Create, update and delete articles; parent_id is a collection slug_id
client.articles().create(Map.of(
    "parent_id", "getting-started",
    "translations", Map.of("en", Map.of(
        "title", "Refunds",
        "description", "How refunds work",
        "html_text", "<p>Refunds</p>",
        "status", "draft",
        "author_id", 9))));
client.articles().update("how-to-reset", Map.of(
    "translations", Map.of("en", Map.of(
        "title", "Refund policy",
        "html_text", "<p>Refunds</p>",
        "status", "published",
        "author_id", 9))));
JsonNode deletedArticle = client.articles().delete("how-to-reset"); // whole body: message

// Collections
client.collections().list();
client.collections().find("getting-started");
client.collections().create(Map.of(
    "translations", Map.of("en", Map.of("name", "Billing")),
    "parent_collection_id", "getting-started"));
client.collections().update("getting-started", Map.of(
    "translations", Map.of("en", Map.of("name", "Getting started"))));
JsonNode deletedCollection = client.collections().delete("getting-started"); // message

// Collection and Help Center home contents (filters: language, page, per_page up to 60)
Page collectionContents = client.collections().contents("42", Map.of(
    "language", "en", "page", 1, "per_page", 50));
Page homeContents = client.helpCenter().contents(Map.of("language", "en"));

// Updates send only a JSON object with one of order, move or remove
client.collections().updateContents("42", Map.of(
    "order", List.of("article_7", "collection_8")));
client.collections().updateContents("42", Map.of(
    "move", List.of("article_7", Map.of("type", "collection", "id", 8)),
    "position", 1));
JsonNode updatedHome = client.helpCenter().updateContents(Map.of(
    "order", List.of("collection_42", "collection_57")));
client.helpCenter().updateContents(Map.of("remove", List.of("collection_57")));
```

Article and collection IDs are their `slug_id` strings. Article write bodies use a `translations` map keyed by locale, with each translation carrying `title`, `html_text`, optional `description`, `status` (`draft` or `published`) and `author_id`; `parent_id` is the primary collection's slug id and `secondary_ids` lists additional collection slug ids. Collection write bodies use locale-keyed `translations` values with `name`, optional `description`/`icon`, and `parent_collection_id` for nesting. Deletes return the whole `{"message": ...}` body. Articles and collections are API-key only; article list/search responses use the `page` metadata key, which `Page` reads via its fallback.

Contents reads return `items` with a `page` metadata object. Contents updates accept exactly one of `order`, `move` or `remove`; `position` is allowed only with `move`, `order` must list every slot, `move`/`remove` take 1–100 unique entries, and home or `remove` accepts collections only. Entries are `article_N`/`collection_N` strings or `Map.of("type", "article" | "collection", "id", N)` objects and are sent unchanged. Updates return the whole `{"success": true}` body or raise `UnprocessableEntityError` for invalid combinations. The contents endpoints require a workspace API key; read-only keys can read contents but receive `403` (`PermissionError`) on updates.

**Until the API is fixed:**

- The page links of `articles.search` drop `search_text` and other unlisted filters, so `nextPage()` and `autoPagingIterable()` return unfiltered results. Pass `page` yourself on each `articles.search` call together with the original `search_text` (for example `Map.of("search_text", "refund", "page", 2)`).
- `collections.update` currently returns HTTP 500 (`ServerError`) until convertfox-external-api#97 is fixed; the smoke script skips it.

## Article redirects

```java
// List redirects (filters: locale, q, page, per_page up to 100)
Page redirects = client.articleRedirects().list(Map.of(
    "locale", "en", "q", "old", "page", 1, "per_page", 25));
redirects.forEach(redirect -> System.out.println(redirect.path("from_url").asText()));

// Find, create, update and delete
client.articleRedirects().find(8);
client.articleRedirects().create(Map.of(
    "from_url", "/article/42-old.md?ref=email",
    "locale", "en",
    "target_type", "article",
    "target_id", 71,
    "anchor", "#tags"));
// PATCH replaces the destination; omitting anchor clears it
client.articleRedirects().update(8, Map.of(
    "target_type", "collection",
    "target_id", 99));
JsonNode deletedRedirect = client.articleRedirects().delete(8); // whole body: {id, deleted}
```

These endpoints require a workspace API key; OAuth tokens are rejected. Read-only keys can list and find redirects but cannot create, update or delete them. `update` accepts only destination fields (`target_type`, `target_id`, `anchor`), and `delete` returns the whole `{"id", "deleted"}` body rather than a wrapped redirect. Every call has an `Async` counterpart returning `CompletableFuture`.

## Tickets

```java
// Ticket types: single page, active by default; archived=true selects archived only
Page ticketTypes = client.ticketTypes().list();
Page archivedTypes = client.ticketTypes().list(Map.of("archived", true));
JsonNode ticketType = client.ticketTypes().find(7);
JsonNode archivedType = client.ticketTypes().find(7, Map.of("archived", true));

// Ticket states: single page and includes archived states
Page ticketStates = client.ticketStates().list();

// Tickets: kind, page/per_page (max 150), sort or order_by, order, starting_after
Page tickets = client.tickets().list(Map.of(
    "kind", "internal", "page", 2, "per_page", 50,
    "order_by", "updated_at", "order", "desc"));
Page cursorTickets = client.tickets().list(Map.of(
    "kind", "internal",
    "order_by", "updated_at",
    "order", "asc",
    "starting_after", "opaque-cursor.1735000001000000"));
JsonNode ticket = client.tickets().find(7);

// Ticket search: nested filter_query blocks in the JSON body, paging and time filters in query
List<Map<String, Object>> ticketFilter = List.of(
    Map.of("criteria", List.of(
        Map.of("key", "kind", "operator", "=", "value", "internal"),
        Map.of("key", "title", "operator", "~", "value", "refund"))));
Page searchedTickets = client.tickets().search(ticketFilter, Map.of(
    "page", 2, "per_page", 10, "order_by", "created_at", "order", "asc",
    "created_since", 1735000000L, "updated_since", 1735000100L));
Page nextSearchedTickets = searchedTickets.nextPage(); // re-POSTs the same filter_query body

// Customer ticket with contact, first message, actor and custom fields
Map<String, Object> customerAttrs = new LinkedHashMap<>();
customerAttrs.put("ticket_type_id", 9);
customerAttrs.put("title", "Refund");
customerAttrs.put("contact", Map.of("email", "ada@example.com"));
customerAttrs.put("message", Map.of(
    "body", "I was charged twice", "from", Map.of("type", "contact")));
customerAttrs.put("fields", Map.of("14", "Size", "15", true));
customerAttrs.put("skip_notifications", false);
customerAttrs.put("teammate_id", 5);
JsonNode customerTicket = client.tickets().create(customerAttrs);

// Internal ticket: omitted team_assigned_id uses the type default; explicit null keeps no team
Map<String, Object> internalAttrs = new LinkedHashMap<>();
internalAttrs.put("ticket_type_id", 10);
internalAttrs.put("title", "Stock");
internalAttrs.put("contact", Map.of("id", 42));
internalAttrs.put("team_assigned_id", null);
JsonNode internalTicket = client.tickets().create(internalAttrs);

// Convert a conversation and update a ticket
JsonNode converted = client.conversations().convertToTicket(42, Map.of(
    "ticket_type_id", 9, "title", "Charged twice", "skip_notifications", false));
JsonNode updatedTicket = client.tickets().update(7, Map.of(
    "title", "Recount", "fields", Map.of("14", "Billing", "17", false),
    "skip_notifications", false));

// Private activity on internal tickets: notes, assignment and status
Page notes = client.tickets().messages(7, Map.of(
    "per_page", 50, "order_by", "created_at", "order", "desc"));
Page nextNotes = notes.nextPage(); // follows pages.next with the cursor preserved
JsonNode note = client.tickets().addNote(7, Map.of(
    "teammate_id", 5, "body", "Stock checked", "message_type", "note"));
JsonNode assignedTeam = client.tickets().assign(7, Map.of(
    "assignee_id", 9, "assignee_type", "team"));
Map<String, Object> clearAssignee = new LinkedHashMap<>();
clearAssignee.put("assignee_id", null); // explicit null clears teammate and team assignment
JsonNode clearedTicket = client.tickets().assign(7, clearAssignee);
JsonNode snoozedTicket = client.tickets().changeStatus(7, Map.of(
    "state", "snoozed", "snooze_until", java.time.Instant.now().plusSeconds(3600).getEpochSecond(), "email", "ada@example.com"));

// Link, unlink, share and delete internal tickets
JsonNode linkedTicket = client.tickets().link(7, Map.of(
    "conversation_id", 42, "from", Map.of("type", "bot")));
JsonNode unlinkedTicket = client.tickets().unlink(8, Map.of(
    "conversation_id", 42, "teammate_id", 5));
JsonNode sharedTicket = client.tickets().share(9); // ticket 9 is a distinct, pre-linked shareable ticket
JsonNode deletedTicket = client.tickets().delete(10, Map.of("from", Map.of("type", "bot")));
```

`ticketTypes.list` and `ticketStates.list` return a `Page` for one response with empty metadata and no next page; `ticketStates.list` includes archived states. `archived` is sent literally, so only `archived: true` selects archived ticket types; an archived type returns `404` on `find(7)` unless `archived: true` is passed. `tickets.list` reads `tickets` records and `pages` metadata; an empty `{"tickets":{}}` result is an empty `Page`, and invalid paging or filters are server errors (`BadRequestError`). `nextPage()`/`nextPageAsync()` and `autoPagingIterable()` follow the server's `next` link preserving filters, sort and the opaque `starting_after` cursor, including the ascending `updated_at` `.bound` suffix. `tickets.find` unwraps the `ticket` envelope and preserves unknown fields; unavailable ticket workspaces or missing tickets raise `NotFoundError`. Ticket reads allow OAuth tokens with the `read_tickets` scope as well as API keys. Every call has an `Async` counterpart returning `CompletableFuture`.

`tickets.search` always sends `POST /tickets/search` with `{"filter_query": ...}` in the JSON body (defaulting to `[]` when omitted) and sends `page`, `per_page` (max 150), `order`, `order_by`/`sort`, `starting_after`, `created_since` and `updated_since` (Unix seconds) in the query string. `search()`, `search(Object filterQuery)`, `search(Map<String, ?> params)` and `search(Object filterQuery, Map<String, ?> params)` mirror `conversations.search`; `search(Map)` is the query-options overload. `nextPage()`, `nextPageAsync()` and `autoPagingIterable()` re-POST the snapshotted original body, never GET, stop on a repeated next link and end at an empty `{"tickets":{}}` object; a POST 503 is not retried. Ticket search allows OAuth `read_tickets` tokens, full API keys and read-only API keys through the server's POST allowlist. See the API reference for the [`filter_query` schema](https://developers.getgist.com/api/#search-tickets).

`tickets.create` sends `POST /tickets`, `conversations.convertToTicket(conversationId, attrs)` sends `POST /conversations/{conversation_id}/convert` and `tickets.update(id, attrs)` sends `PATCH /tickets/{id}`; each unwraps the `ticket` envelope and preserves unknown fields. Customer creation takes `ticket_type_id`, `title`, exactly one of `contact.id`/`user_id`/`email`, a `message` with `body` and `from`, plus actor fields (`teammate_id`, `email` or `from`). Internal creation takes `conversation_id`, `team_assigned_id` and `teammate_assigned_id`: omitting `team_assigned_id` inherits the type default while explicit JSON `null` keeps no team. Conversion uses the conversation ID in the path and `ticket_type_id` in the body; a duplicate conversion raises plain `ApiError` with status `409` whose body retains the existing `ticket`, and the SDK never replays it. `tickets.update` sends only the supplied attributes, preserves explicit `null` descriptions and `false` `skip_notifications`, and passes nested `fields` unchanged. Ticket writes require `write_tickets` (plus `write_conversations` for customer creation and conversion), reject read-only keys with `403`, and are never retried after an uncertain response, read timeout or 5xx. Every call has an `Async` counterpart returning `CompletableFuture`.

`tickets.messages(ticketId, filters)` sends `GET /tickets/{ticket_id}/messages` and returns a `Page` of private notes with `pages` metadata (`messages` records, `next` cursor, `starting_after`) and cursor following through `nextPage()`, `nextPageAsync()` or `autoPagingIterable()`; an empty result returns `{"messages":[],"pages":{}}`. `tickets.addNote(ticketId, attrs)` sends `POST /tickets/{ticket_id}/messages` and unwraps the `message` envelope while preserving the actor, body and `message_type`; a non-note `message_type` such as `reply` surfaces `UnprocessableEntityError` with code `internal_ticket_notes_only`. `tickets.assign(ticketId, attrs)` patches `/tickets/{ticket_id}/assign` and `tickets.changeStatus(ticketId, attrs)` patches `/tickets/{ticket_id}/status`, each unwrapping `ticket`: `assignee_type: "team"` assigns a team, an explicit JSON `assignee_id: null` clears both assignments, and `changeStatus` preserves `snooze_until` when snoozing. These routes act on internal tickets only; customer tickets surface `UnprocessableEntityError` with code `use_conversation` and never trigger a conversation request. `tickets.messages` requires `read_tickets` or a read-only API key; `addNote`, `assign` and `changeStatus` require `write_tickets` (full API key or OAuth), reject read-only keys with `403`, and are never retried after an uncertain response, read timeout or 5xx (429 retries still apply). The SDK only validates `ticket_id` locally before I/O and passes attributes through literally. Every call has an `Async` counterpart returning `CompletableFuture`.

`tickets.link(ticketId, attrs)` sends `POST /tickets/{ticket_id}/link` with `conversation_id` and optional actor fields in the JSON body, and `tickets.unlink(ticketId, attrs)` sends `DELETE /tickets/{ticket_id}/link` with `conversation_id` and optional actor fields in the JSON body, never in the query string. Both unwrap the `ticket` envelope: `link` returns the ticket with `linked_conversation_id` set and `unlink` returns it cleared. `tickets.share(ticketId)` and `tickets.share(ticketId, attrs)` send `POST /tickets/{ticket_id}/share`, sending an empty JSON object `{}` when attributes are omitted, and return the ticket with `shared: true`; sharing requires a paid plan and a linked, shareable ticket. `tickets.delete(id)` sends `DELETE /tickets/{id}` with no body or `Content-Type`; `tickets.delete(id, attrs)` sends the optional actor as a JSON body. All four act on internal tickets, unwrap the `ticket` envelope (including the deleted record returned by `delete` with HTTP 200), preserve optional actor shapes (`teammate_id`, `email`, or `from` with bot or teammate type) literally, and surface server refusals such as `other_contact`, `shared`, `already_shared` and `use_conversation` as typed errors. They require `write_tickets` (full API key or OAuth), reject read-only keys with `403`, validate the ticket ID locally before I/O, and are never retried after an uncertain response, read timeout or 5xx (429 retries still apply). Every call has an `Async` counterpart returning `CompletableFuture`.

## Ideas

```java
// List ideas (filters: q, status, page, per_page up to 60)
Page ideas = client.ideas().list(Map.of(
    "q", "export report", "status", "open", "page", 1, "per_page", 20));
ideas.forEach(idea -> System.out.println(idea.path("title").asText()));
Page nextIdeas = ideas.nextPage(); // follows pages.next with the filters preserved

// Find, create and edit (flat attributes only; description null clears, omission preserves)
JsonNode idea = client.ideas().find(42);
JsonNode created = client.ideas().create(Map.of(
    "title", "Export reports as CSV",
    "description", "Download the filtered report."));
Map<String, Object> clearDescription = new LinkedHashMap<>();
clearDescription.put("description", null);
JsonNode updated = client.ideas().update(42, clearDescription);
JsonNode renamed = client.ideas().update(42, Map.of("title", "Export filtered reports"));

// Preview the proposed changes without displaying the review token.
Map<String, Object> previewAttrs = Map.of("status", "in_progress", "update_both", false);
JsonNode preview = client.ideas().statusPreview(42, previewAttrs);
preview.fieldNames().forEachRemaining(key -> {
  if (!key.equals("review")) {
    System.out.println(key + " = " + preview.get(key));
  }
});
System.out.print("Apply this status change? [y/N] ");
java.util.Scanner input = new java.util.Scanner(System.in);
if (input.hasNextLine() && input.nextLine().trim().equalsIgnoreCase("y")) {
  Map<String, Object> changeAttrs = new LinkedHashMap<>(previewAttrs);
  changeAttrs.put("review", preview.get("review").asText());
  JsonNode changed = client.ideas().changeStatus(42, changeAttrs);
}
```

`ideas.list` returns a `Page` of `ideas` records with `pages` metadata; `q` and `status` filters stay on `nextPage()`/`nextPageAsync()`/`autoPagingIterable()` links, and an empty `{"ideas":[],"pages":{}}` result gives an empty page. `ideas.find` uses the idea ID (not a linked post ID) and unwraps `idea`; missing, hidden, foreign or merged ideas raise `NotFoundError`. `ideas.create` sends `POST /ideas` and `ideas.update` sends `PATCH /ideas/{id}` with flat `title`/`description` attributes, unwrapping `idea`; explicit JSON `null` clears a description while omitting it preserves the existing one, and neither call injects a post version or publishes a post.

`ideas.statusPreview(id, attrs)` sends `status` and optional `update_both` (no `version` or `review`) to `/ideas/{id}/status_preview` and unwraps `preview`; it makes no write. `ideas.changeStatus(id, attrs)` repeats `status` and optional `update_both` plus a caller-supplied `review` from that preview and unwraps the updated `idea`. An explicit `update_both: false` stays false in both calls. A stale or mismatched review, or an unsupported `update_both: true`, raises plain `ApiError` with status `409` and code `not_valid`; the SDK never refreshes the review, auto-applies a preview or resubmits a stale change. Callers must preview again and approve explicitly. Status calls also require portal availability with posts ready; otherwise they raise `NotFoundError`. Ideas reads require `read_ideas`, writes `write_ideas`, and status preview/change `publish_feedback` (or API keys; read-only keys can only read). Writes are never retried after an uncertain response, read timeout, reset or 5xx; 429 retries still apply. Every call has an `Async` counterpart returning `CompletableFuture`.

## Idea issues

```java
// List linked issues with provider and destination metadata (whole response, no paging)
JsonNode issues = client.ideaIssues().list(42);

// Search one external provider (read-only POST, no paging)
JsonNode found = client.ideaIssues().search(42, Map.of(
    "provider", "app-27", "query", "Export report"));

// Alternative: link an existing Linear issue
JsonNode linkedLinear = client.ideaIssues().create(42, Map.of("identifier", "ENG-7"));

// Alternative: link an existing GitHub issue, optionally with the current connection revision
JsonNode linkedGithub = client.ideaIssues().create(42, Map.of(
    "provider", "github", "identifier", "acme/widgets#8", "github_revision", "gh-r1"));

// Alternative: link a Jira issue with explicit caller confirmation and current revision
JsonNode linkedJira = client.ideaIssues().create(42, Map.of(
    "provider", "jira", "identifier", "ENG-7",
    "jira_revision", "jira-r1", "confirm", true));

// Alternative: link an external provider issue with explicit caller confirmation
JsonNode linkedExternal = client.ideaIssues().create(42, Map.of(
    "provider", "app-27", "provider_revision", "r1",
    "identifier", "stable-id", "confirm", true));

// Alternative: create a Linear issue with a caller-owned request_id and confirmation
Map<String, Object> linearCreate = new LinkedHashMap<>();
linearCreate.put("title", "Export reports");
linearCreate.put("request_id", "create-1");
linearCreate.put("confirm", true);
linearCreate.put("destination", "linear-destination-v1");
linearCreate.put("projects_developer_app_id", 9);
JsonNode createdLinear = client.ideaIssues().create(42, linearCreate);

// Alternative: create a GitHub issue using strings from the returned github_destination
JsonNode githubDestination = issues.path("github_destination");
if (githubDestination.path("repository").isTextual()
    && githubDestination.path("repository_id").isTextual()
    && githubDestination.path("visibility").isTextual()) {
  Map<String, Object> githubCreate = new LinkedHashMap<>();
  githubCreate.put("provider", "github");
  githubCreate.put("title", "Export reports");
  githubCreate.put("request_id", "gh-1");
  githubCreate.put("confirm", true);
  githubCreate.put("repository", githubDestination.get("repository").asText());
  githubCreate.put("repository_id", githubDestination.get("repository_id").asText());
  githubCreate.put("visibility", githubDestination.get("visibility").asText());
  JsonNode createdGithub = client.ideaIssues().create(42, githubCreate);
}

// Alternative: create a Jira issue with scalar string and numeric fields
Map<String, Object> jiraFields = new LinkedHashMap<>();
jiraFields.put("priority", "3");
jiraFields.put("customfield_1", 2.5);
Map<String, Object> jiraCreate = new LinkedHashMap<>();
jiraCreate.put("provider", "jira");
jiraCreate.put("title", "Export reports");
jiraCreate.put("request_id", "jira-1");
jiraCreate.put("confirm", true);
jiraCreate.put("jira_revision", "jira-r1");
jiraCreate.put("fields", jiraFields);
JsonNode createdJira = client.ideaIssues().create(42, jiraCreate);

// Alternative: create an external provider issue with explicit confirmation and revision
Map<String, Object> externalCreate = new LinkedHashMap<>();
externalCreate.put("provider", "app-27");
externalCreate.put("provider_revision", "r1");
externalCreate.put("title", "Export reports");
externalCreate.put("request_id", "app-1");
externalCreate.put("confirm", true);
JsonNode createdExternal = client.ideaIssues().create(42, externalCreate);

// Disable sync on a link with explicit caller confirmation
JsonNode syncedOff = client.ideaIssues().update(42, 7, Map.of(
    "sync", false, "confirm", true));

// Refresh one link from its provider (no attributes, body or Content-Type)
JsonNode refreshed = client.ideaIssues().refresh(42, 7);

// Alternative: submit a provider status event with a matching provider OAuth client
Map<String, Object> statusEvent = new LinkedHashMap<>();
statusEvent.put("delivery_id", java.util.UUID.randomUUID().toString());
statusEvent.put("timestamp", System.currentTimeMillis() / 1000);
statusEvent.put("external_id", "ext-7");
statusEvent.put("state_type", "completed");
try (GistClient providerClient = GistClient.builder()
    .accessToken(System.getenv("GIST_PROVIDER_OAUTH_TOKEN"))
    .build()) {
  JsonNode accepted = providerClient.ideaIssues().statusEvent(42, 7, statusEvent);
}

// Unlink an issue with explicit confirmation in the DELETE JSON body
JsonNode unlinked = client.ideaIssues().unlink(42, 8, Map.of("confirm", true));
```

`ideaIssues.list(ideaId)` sends `GET /ideas/{idea_id}/issues` and `ideaIssues.search(ideaId, attrs)` sends `POST /ideas/{idea_id}/issues/search`; both use `read_ideas` or an API key, and read-only keys may call both because the server allowlists the search POST. `search` takes only `provider` (external `app-N`) and `query`; it is a read-only POST with no paging. Issue-specific methods validate `idea_id` then `issue_id` before any request and percent-encode each path segment once. All issue-returning methods validate the `issues` marker and return the complete response object unchanged, preserving `issues`, `providers`, `github_destination`, `jira_destination` and unknown keys; there is no list wrapper or `next_page()`.

`ideaIssues.create(ideaId, attrs)` sends one `POST /ideas/{idea_id}/issues` for either linking an existing issue or creating a new one and requires `write_ideas` (full API key or OAuth; read-only keys get `403`). Linking uses `identifier` (plus `confirm: true` and the current revision for Jira `jira_revision` or external `provider_revision`; GitHub may send `github_revision`); creation uses `title`, a caller-owned `request_id` and explicit `confirm: true` with provider-specific fields (`destination` for Linear, `repository`/`repository_id`/`visibility` from the returned `github_destination` for GitHub, `jira_revision` and scalar `fields` for Jira, or `provider_revision` for external providers), and optional `projects_developer_app_id`. The SDK adds no defaults, confirmations or request IDs and never chains a second action. Stale revisions or destinations, changed connections and reused request IDs with a different payload raise plain `ApiError` with status `409` and code `not_valid`; missing or hidden workspaces, providers or ideas raise `NotFoundError`, permission failures raise `PermissionError`, validation failures raise `UnprocessableEntityError`, and provider outages raise `ServerError` with status `503`. Writes and search POSTs are never retried after an uncertain response, read timeout or 5xx (429 retries still apply); `list` follows the normal GET retry rules.

`ideaIssues.update(ideaId, issueId, attrs)` sends one `PATCH /ideas/{idea_id}/issues/{issue_id}` with literal flat `sync` and `confirm` attributes (for example `sync: false`, explicit `confirm: true`) and requires `publish_feedback` or a full API key; read-only keys get `403`. The SDK never infers `sync` or `confirm` and performs no local business validation beyond IDs and request construction. `ideaIssues.refresh(ideaId, issueId)` sends a bodyless `POST /ideas/{idea_id}/issues/{issue_id}/refresh` with no attributes, query, body or `Content-Type` and requires `write_ideas` (or a full API key); a controlling link also needs `publish_feedback`. `ideaIssues.statusEvent(ideaId, issueId, attrs)` sends the flat event (`delivery_id`, Unix-second `timestamp` within 300 seconds, `external_id`, `state_type`) to `POST /ideas/{idea_id}/issues/{issue_id}/status`, returns the complete accepted object with `accepted: true` unchanged (including duplicate completed deliveries), and requires an OAuth token issued to the linked provider application's Gist OAuth grant with `write_ideas`; workspace API keys and other OAuth applications get `403`, and controlling links also need `publish_feedback`. Reuse the same delivery ID and timestamp on any explicit retry; the SDK never generates a fresh event or confirmation. `ideaIssues.unlink(ideaId, issueId, attrs)` sends `DELETE /ideas/{idea_id}/issues/{issue_id}` with `confirm` in the JSON body, never in the query string, and requires `write_ideas` plus `publish_feedback` for controlling links. Update, refresh and unlink return the complete issues response unchanged; status events validate the `accepted` marker. These four operations are never retried after an uncertain response, read timeout, reset or 5xx; 429 retries still apply with the same body. Every call has an `Async` counterpart returning `CompletableFuture`.

## Insights

```java
// List Feedback insights with filters and paging; total_count stays on the wire
Page insights = client.insights().list(Map.of(
    "q", "Export report",
    "origin", "external",
    "source_name", "Support call",
    "kind", "asked",
    "idea_id", 7,
    "from", "2026-01-01",
    "to", "2026-02-01",
    "page", 1,
    "per_page", 20));
insights.forEach(insight -> System.out.println(insight.path("quote").asText()));
Page nextInsights = insights.nextPage(); // preserves filters and omits access_token

// Find one insight (unwraps the insight envelope)
JsonNode insight = client.insights().find(42);

// Capture external evidence with a caller-owned request_id
Map<String, Object> external = new LinkedHashMap<>();
external.put("origin", "external");
external.put("kind", "asked");
external.put("quote", "Export all results");
external.put("said_at", "2026-12-01T09:00:00Z");
external.put("source_name", "Requests");
external.put("source_url", "https://example.org/cases/12");
external.put("external_id", "case-12");
external.put("idea_id", 7);
external.put("contact_id", 9);
external.put("request_id", "case-12");
JsonNode captured = client.insights().create(external);

// Capture a Gist conversation quote at exact zero-based offsets
Map<String, Object> nativeQuote = new LinkedHashMap<>();
nativeQuote.put("origin", "gist");
nativeQuote.put("conversation_id", 42);
nativeQuote.put("message_id", 7);
nativeQuote.put("quote", "Export");
nativeQuote.put("quote_start", 0);
nativeQuote.put("quote_length", 6);
nativeQuote.put("kind", "asked");
nativeQuote.put("idea_id", 7);
nativeQuote.put("request_id", "gist-1");
JsonNode gistInsight = client.insights().create(nativeQuote);

// Correct external evidence; omitted fields stay unchanged
JsonNode updated = client.insights().update(42, Map.of(
    "kind", "struggled",
    "quote", "Export all rows",
    "said_at", "2026-12-02T10:00:00Z",
    "source_name", "Support call",
    "source_url", "https://example.org/cases/13",
    "external_id", "case-13",
    "contact_id", 9,
    "idea_id", 8));

// Clear the idea link and source URL with explicit JSON nulls
Map<String, Object> clearInsight = new LinkedHashMap<>();
clearInsight.put("idea_id", null);
clearInsight.put("source_url", null);
JsonNode cleared = client.insights().update(42, clearInsight);

// Submit a confirmed transcript for extraction; request_id and confirm are caller-owned
Map<String, Object> transcript = new LinkedHashMap<>();
transcript.put("request_id", "interview-42");
transcript.put("confirm", true);
transcript.put("messages", List.of(
    Map.of("from", "teammate", "text", "We export every Friday."),
    Map.of("from", "customer", "text", "Need a calendar.")));
JsonNode submitted = client.insights().extract(transcript);

// Retrieve the extraction explicitly with the same request_id and full key
JsonNode extraction = client.insights().extraction("interview-42");
```

`insights.list` sends `GET /insights` and returns a `Page` of `insights` records with `pages` metadata. Filters `q`, `origin` (`gist`/`external`), `source_name`, `kind` (`asked`/`struggled`), `idea_id`, inclusive workspace-date `from`/`to` (`YYYY-MM-DD`), `page` and `per_page` (max 60) stay on `nextPage()`/`nextPageAsync()`/`autoPagingIterable()` links; `total_count` stays on the wire outside the page wrapper. `nextPage()` never prefetches, follows links on the configured base URL only (foreign hosts resolve to `base_url`, unsupported schemes raise `Error` before another request), and `autoPagingIterable()` stops when a next link repeats.

`insights.find(id)` sends `GET /insights/{id}` and unwraps `insight`, preserving every field including explicit `null`s, `idea_id`, `contact_id` and `found_by_ai`. Path IDs are validated locally and percent-encoded once.

`insights.create(attrs)` sends one `POST /insights` with the literal flat attributes and unwraps `insight`. External evidence sends `origin: "external"`, `kind`, `quote`, `said_at` (RFC 3339) plus nullable `source_name`, `source_url`, `external_id`, `contact_id` and optional `idea_id`; Gist evidence sends `origin: "gist"`, `conversation_id`, `message_id`, exact `quote`, integer `quote_start` (including `0`) and `quote_length` with optional `idea_id`. `request_id` is a caller-owned idempotency key sent verbatim and never generated; reuse it with the same payload to replay safely. External capture is disabled by default, and validation failures, disabled capture, missing or hidden targets and payload conflicts surface as typed server errors without local business validation.

`insights.update(id, attrs)` sends one `PATCH /insights/{id}` with a flat subset of `kind`, `quote`, `said_at`, `contact_id`, `source_name`, `source_url`, `external_id` and `idea_id` (no `origin`, `request_id` or native keys) and unwraps `insight`. An explicit JSON `null` for `idea_id` clears the link and, for external insights, `null` `source_url`, `source_name`, `external_id` or `contact_id` clear those fields; omitting a field preserves it. Use a mutable map such as `LinkedHashMap` when a body needs a `null` value because `Map.of` rejects nulls; Gist-origin insights accept only `kind` and `idea_id`.

`insights.extract(attrs)` sends one `POST /insights/extractions` with literal flat `request_id`, explicit `confirm: true` and ordered `messages` (each `from` and `text`), and unwraps `extraction`. The SDK never generates a request ID or confirmation, never polls or automatically fetches the result, and performs no transcript business validation. The same full key, request ID and ordered messages replay the existing extraction; the same request ID with different messages raises plain `ApiError` with status `409`, code `not_unique`, field `request_id` and message `Request already used`. POST writes are never retried after an uncertain response, read timeout, reset or 5xx; 429 and pre-connection retries apply.

`insights.extraction(requestId)` sends one `GET /insights/extractions/{request_id}` with local non-blank, non-`.`/`..` validation and the opaque ID percent-encoded once as one path segment, unwraps `extraction` in any state (`queued`, `running`, `completed` or `failed`), preserves server fields, and never polls or resubmits. Extraction results are kept for one hour from storage or the last state replacement; after expiry the lookup returns `404` (`NotFoundError` `Couldn't find Insight_extraction`) and resubmitting the same request ID may enqueue new work. Results are scoped to the same full workspace key: another full key gets `404` (`NotFoundError` `Couldn't find Insight_extraction`), read-only keys get `403` (`PermissionError`), OAuth tokens get `401` (`AuthenticationError`) and invalid IDs get `422` (`UnprocessableEntityError`). GET follows the shared GET retry rules. Transcript text and credentials never appear in client or error diagnostics.

Lists and finds require `read_insights` (or a workspace API key; read-only keys may read) and follow the shared GET retry rules. Creates and updates require `write_insights` and a full API key or OAuth token; read-only keys, tokens without the scope or teammates without Feedback permission get `403` (`PermissionError`), invalid credentials get `401` (`AuthenticationError`), missing, foreign or hidden insights and disabled external capture get `404` (`NotFoundError` `Couldn't find Insight`), validation failures get `422` (`UnprocessableEntityError`), and reusing a `request_id` with a different payload or a different key on the same Gist span gets plain `ApiError` with status `409`, code `not_unique`, field `request_id` and message `Request already used`. Writes are never retried after an uncertain response, read timeout, reset or 5xx; 429 and pre-connection retries apply. Transcript extraction and retrieval require a full workspace API key for the same workspace: read-only keys get `403`, OAuth tokens get `401`, and another full key gets `404` for an existing request ID. Every call has an `Async` counterpart returning `CompletableFuture`.

## Boards and public roadmap

```java
// List Feedback boards with paging only; total_count stays on the wire
Page boards = client.boards().list(Map.of("page", 2, "per_page", 20));
boards.forEach(board -> System.out.println(board.path("name").asText()));
Page nextBoards = boards.nextPage(); // lazy; no prefetch

// Find one board (unwraps the board envelope)
JsonNode board = client.boards().find(3);

// List live public roadmap rows filtered by board and status
Page roadmap = client.roadmap().list(Map.of(
    "board_id", 3,
    "status", "planned",
    "page", 1,
    "per_page", 20));
roadmap.forEach(post -> System.out.println(post.path("title").asText()));
Page nextRoadmap = roadmap.nextPage(); // preserves board_id, status and paging

// Find one live post by public post ID (not the idea ID; unwraps the post envelope)
JsonNode post = client.roadmap().find(7);
```

`boards.list` sends `GET /boards` and returns a `Page` of `boards` records with `pages` metadata. It accepts paging only (`page`, `per_page` max 60); `total_count` stays on the wire outside the page wrapper. Filters such as `q` or `board_id` are sent unchanged and rejected by the server with `422` (`UnprocessableEntityError` `invalid_record` `Invalid Feedback parameters`) rather than checked locally. `boards.find(id)` sends `GET /boards/{id}` and unwraps the `board` envelope with its `id` and `name`.

`roadmap.list` sends `GET /roadmap` and returns a `Page` of `roadmap` records with `pages` metadata. Optional `board_id` (positive integer) and `status` (`open`, `considering`, `planned`, `in_progress`, `shipped` or `not_planned`) filters and `page`/`per_page` stay on `nextPage()`/`nextPageAsync()`/`autoPagingIterable()` links; `total_count` stays on the wire. Rows are live published posts with public `id`, `title`, `body_html`, `board_id`, `status`, `votes` and `published_at`; unknown response fields are preserved. `roadmap.find(postId)` sends `GET /roadmap/{post_id}` and unwraps the `post` envelope by public post ID only. Missing or unpublished posts get `404` (`NotFoundError` `Couldn't find Public_roadmap`) without any draft lookup or fallback to private posts. Path IDs reject missing, blank, `.` and `..` locally before I/O and are percent-encoded once; no query or body is sent by find.

All four calls require `read_ideas` (or a workspace API key; read-only keys may read), follow the shared GET retry rules, never prefetch pages, follow next links on the configured base URL only (foreign hosts resolve to `base_url`, unsupported schemes raise `Error` before any request) and stop `autoPagingIterable()` when a next link repeats. Invalid credentials get `401` (`AuthenticationError`), missing OAuth scope or permission denial gets `403` (`PermissionError` `action_forbidden` `Feedback access denied`), missing boards, unpublished posts and unavailable or hidden portals get `404`, and server validation failures get `422`. Every call has an `Async` counterpart returning `CompletableFuture`.

## Private posts

```java
// List private posts with optional state ("draft", "published" or "unpublished"),
// idea_id and paging (default per_page 50, maximum 60); total_count stays on the wire
Page posts = client.posts().list(Map.of(
    "state", "draft",
    "idea_id", 42,
    "page", 1,
    "per_page", 20));
posts.forEach(post -> System.out.println(post.path("draft").path("title").asText()));
Page nextPosts = posts.nextPage(); // lazy; state, idea_id and paging preserved

// Retrieve one private post; draft and live payloads are separate fields (live is null until published)
JsonNode post = client.posts().find(7);

// Create a draft from an idea (idea_id only; a duplicate raises 409 and never updates the post)
JsonNode created = client.posts().create(Map.of("idea_id", 42));

// Replace the complete versioned draft; use a mutable map to send explicit nulls
Map<String, Object> draft = new LinkedHashMap<>();
draft.put("title", "Export filtered reports");
draft.put("body_html", "<p>Download the selected rows.</p>");
draft.put("board_id", null);
draft.put("assignee_id", null);
draft.put("version", 1);
JsonNode updated = client.posts().update(7, draft);

// Preview version 2, inspect the proposed publication and require explicit human approval first.
Map<String, Object> previewAttrs = new LinkedHashMap<>();
previewAttrs.put("version", 2);
previewAttrs.put("status", "planned");
JsonNode publicationPreview = client.posts().preview(7, previewAttrs);
publicationPreview.fieldNames().forEachRemaining(key -> {
  if (!key.equals("review")) {
    System.out.println(key + " = " + publicationPreview.get(key));
  }
});
java.util.Scanner input = new java.util.Scanner(System.in);
System.out.print("Publish this version? [y/N] ");
if (input.hasNextLine() && input.nextLine().trim().equalsIgnoreCase("y")) {
  Map<String, Object> publishAttrs = new LinkedHashMap<>(previewAttrs);
  publishAttrs.put("review", publicationPreview.get("review").asText());
  JsonNode publishedPost = client.posts().publish(7, publishAttrs);
}

// Unpublish an explicitly versioned post independently; get explicit approval first.
System.out.print("Unpublish post 9 at version 4? [y/N] ");
if (input.hasNextLine() && input.nextLine().trim().equalsIgnoreCase("y")) {
  JsonNode unpublishedPost = client.posts().unpublish(9, Map.of("version", 4));
}

// Preview a status change with update_both false, inspect it, then get separate approval.
Map<String, Object> statusPreviewAttrs = new LinkedHashMap<>();
statusPreviewAttrs.put("version", 4);
statusPreviewAttrs.put("status", "planned");
statusPreviewAttrs.put("update_both", false);
JsonNode statusPreview = client.posts().statusPreview(8, statusPreviewAttrs);
statusPreview.fieldNames().forEachRemaining(key -> {
  if (!key.equals("review")) {
    System.out.println(key + " = " + statusPreview.get(key));
  }
});
System.out.print("Change this status? [y/N] ");
if (input.hasNextLine() && input.nextLine().trim().equalsIgnoreCase("y")) {
  Map<String, Object> changeAttrs = new LinkedHashMap<>(statusPreviewAttrs);
  changeAttrs.put("review", statusPreview.get("review").asText());
  JsonNode changedStatusPost = client.posts().changeStatus(8, changeAttrs);
}
```

`posts.list` sends `GET /posts` and returns a `Page` of `posts` records with `pages` metadata. Optional `state` (`draft`, `published` or `unpublished`), `idea_id` and `page`/`per_page` filters stay on `nextPage()`/`nextPageAsync()`/`autoPagingIterable()` links; `total_count` stays on the wire. Posts contain `id`, `idea_id`, `state`, integer `version`, `status`, separate `draft` and `live` objects (`title`, `body_html`, `board_id`, `assignee_id`; `live` is null until published) and `votes`; unknown response fields are preserved. `posts.find(id)` sends `GET /posts/{id}` and unwraps the `post` envelope for draft or published posts. `posts.create(attrs)` sends one `POST /posts` with the literal flat attributes and unwraps `post`; callers send only `idea_id` to create a draft. A second create for the same idea gets plain `ApiError` with status `409`, code `not_valid`, field `post` and message `Feedback changed or already exists`, and never updates the existing post. `posts.update(id, attrs)` sends one `PATCH /posts/{id}` with the complete flat draft (`title`, `body_html`, `board_id`, `assignee_id`, integer `version`) and unwraps `post`; explicit JSON `null` clears `board_id` or `assignee_id`, and a stale version gets the same `409` conflict. Use a mutable map such as `LinkedHashMap` when a body needs a `null` value because `Map.of` rejects nulls.

`posts.preview(id, attrs)` sends `POST /posts/{id}/preview` with flat integer `version` and `status` and unwraps `preview`; it performs no write and returns the draft snapshot, status, audience, warning fields and caller-owned `review`. Inspect the preview and obtain separate explicit human approval for that exact version, status and review before calling `posts.publish(id, attrs)`, which sends the same `version` and `status` plus the caller-supplied `review` and unwraps `post`; a stale or mismatched review or version gets plain `ApiError` `409` and never publishes. `posts.unpublish(id, attrs)` is independent of preview: require explicit approval, send `POST /posts/{id}/unpublish` with `version` only and unwrap `post`; never replay it after a timeout or uncertain response. `posts.statusPreview(id, attrs)` sends `POST /posts/{id}/status_preview` with `version`, `status` and optional strict boolean `update_both` and unwraps `preview` without writing; explicit `update_both: false` is preserved and never omitted, and `update_both: true` needs a live post with sync disabled. `posts.changeStatus(id, attrs)` repeats the same `version`, `status` and `update_both` plus the caller-supplied `review` from that approved preview and unwraps the updated `post`; a stale or mismatched review or version gets `409` without refreshing the preview or writing. The SDK never infers approval, review, version, status or `update_both`, and never chains preview to publish or change status.

All nine calls require `publish_feedback` or a full workspace API key; read-only keys are denied even on GET (`403` `PermissionError` `Feedback access denied`, while writes blocked by the read-only guard use `This API key is read only`). The server enforces `state`, `idea_id`, `version` and draft validation (`422` `UnprocessableEntityError`), malformed path IDs (`422`), missing, hidden or unavailable posts and portals (`404` `NotFoundError` `Couldn't find Post`), `409` conflicts, and missing credentials (`401` `AuthenticationError`). Callers' attributes pass through literally with no local business validation; local path IDs reject missing, blank, `.` and `..` before I/O and are percent-encoded once. Reads follow the shared GET retry rules; all writes retry only `429` and pre-connection failures, never after an uncertain response, read timeout, reset or `5xx`, and no write is replayed. Page links follow the configured base URL only, never prefetch, and stop `autoPagingIterable()` when a link repeats. Every call has an `Async` counterpart returning `CompletableFuture`.

## Assets

```java
// Upload a file by path; the result has url, content_type and size
JsonNode asset = client.assets().upload("cover.png");

// Or pass an InputStream (File and Path are also accepted) with explicit metadata
try (InputStream file = Files.newInputStream(Path.of("cover.png"))) {
  JsonNode uploaded = client.assets().upload(file, "cover.png", "image/png");
}
```

`upload` accepts a path string, `Path`, `File` or readable `InputStream`; other values raise `IllegalArgumentException` before I/O. Paths are read once in binary mode and closed by the SDK. A caller stream is read once to the end and left open (not closed or rewound). Overloads are `upload(file)`, `upload(file, filename)`, `upload(file, filename, contentType)` and their `Async` forms.

Both upload forms read the file on the calling thread. With `uploadAsync`, the HTTP request runs asynchronously after buffering. File read failures surface as `UncheckedIOException`, through the future for async calls.

The default filename is the path basename or `upload` for a stream; the default content type is `application/octet-stream`. The SDK buffers the payload in memory and sends a single `multipart/form-data` part named `file` with a random `GistAPI-<32 hex>` boundary, exact `Content-Length`, and the correct multipart content type (never JSON). Filenames have CR/LF removed and `"`/`\` replaced with `%22`/`%5C`; CR/LF are stripped from the content type. The API accepts JPEG, PNG, GIF and WebP files up to 5 MB and sniffs the content server-side. Uploads are POSTs, so a 503 or ambiguous failure is not retried; 429 and pre-connect failures still follow [Retries](#retries). Assets are API-key only.

## News

```java
// News centers
client.newsCenters().list();
client.newsCenters().find(1);

// News items in a news center
client.newsItems().list(1, Map.of("status", "live"));
client.newsItems().find(1, 4);
// cover_image_url can be an assets.upload url
client.newsItems().create(1, Map.of(
    "author_id", 9,
    "status", "draft",
    "translations", Map.of("en", Map.of(
        "title", "New reports",
        "content", "<p>New reports</p>"))));
client.newsItems().update(1, 4, Map.of(
    "translations", Map.of("en", Map.of("title", "Updated reports"))));
client.newsItems().delete(1, 4); // whole body: message

// Preview shipping ordered ideas into news center 3 without publishing.
Map<String, Object> shippingAttrs = new LinkedHashMap<>();
shippingAttrs.put("idea_ids", List.of(42, 57));
shippingAttrs.put("ship_posts_on_publish", false);
JsonNode shippingPreview = client.newsItems().shippingPreview(3, shippingAttrs);
shippingPreview.get("changes").forEach(change ->
    System.out.println(change.get("topic_id").asInt() + " -> " + change.get("next_idea").asText()));
// Inspect changes without logging the caller-owned review; nothing is created or published.
```

News centers are not paginated and both news resources are API-key only. News items take the news center id first, then the item id. `list` accepts filters such as `status` (`draft`, `scheduled`, `live`, `paused` or `expired`), `label`, `order_by` and `order`; `create` requires `author_id` and locale-keyed `translations` with a title, while status defaults to draft. `cover_image_url` must be a URL returned by `assets.upload` for an uploaded JPEG, PNG or GIF. `newsItems.delete` returns the whole `{"message": ...}` body.

`newsItems.shippingPreview(newsCenterId, attrs)` sends one `POST /news_centers/{news_center_id}/news_items/shipping_preview` with no query parameters or news item id and unwraps `preview`, preserving the caller-owned `review`, ordered `changes` and unknown server fields. `idea_ids` is an ordered array of 1–20 distinct positive ids (integers or decimal strings) and optional strict boolean `ship_posts_on_publish`; explicit `false` is preserved and omission stays omitted. The SDK performs no local business validation, so duplicate, empty or malformed ids and non-boolean values are sent unchanged and rejected by the server with `422` `UnprocessableEntityError` (`invalid_record`, `Invalid News shipping parameters`). `shipping_review` is rejected locally with `IllegalArgumentException` (`shipping_review is not accepted`) before I/O without mutating caller maps or lists, and is never sent. Only a full workspace API key with publish access is accepted: OAuth tokens get `401` `AuthenticationError`, and read-only keys get `403` `PermissionError` (`This API key is read only`). The call previews shipping only: it creates or publishes no news item, performs no write or follow-up request, and never infers approval or a review value; inspect `changes` without logging `review`. Local path ids reject missing, blank, `.` and `..` and are percent-encoded once. POST retries only `429` and pre-connection failures, and is never replayed after a timeout, reset or `5xx`. Every call has an `Async` counterpart returning `CompletableFuture`.

## Ecommerce

```java
// client.ecommerce() groups seven cached resources. Stores have a store_id;
// customers, products, variants, categories and orders use caller-supplied ids.
// Only stores can be listed, and only carts can be deleted.
JsonNode store = client.ecommerce().stores().create(Map.of(
    "name", "Acme Store",
    "domain", "https://shop.acme.com",
    "currency_code", "USD"));
String storeId = store.get("store_id").asText();
client.ecommerce().stores().list();
client.ecommerce().stores().find(storeId);
client.ecommerce().stores().update(storeId, Map.of("name", "Acme"));

client.ecommerce().customers().create(storeId, Map.of(
    "customer_id", "c1",
    "email_address", "ada@example.com",
    "first_name", "Ada"));
client.ecommerce().customers().find(storeId, "c1");
client.ecommerce().customers().update(storeId, "c1", Map.of("last_name", "Lovelace"));

client.ecommerce().categories().create(storeId, Map.of(
    "category_id", "cat1", "name", "Widgets"));
client.ecommerce().categories().find(storeId, "cat1");
client.ecommerce().categories().update(storeId, "cat1", Map.of("name", "Widgets and gadgets"));

client.ecommerce().products().create(storeId, Map.of(
    "product_id", "p1", "title", "Widget", "price", 1000));
client.ecommerce().products().find(storeId, "p1");
client.ecommerce().products().update(storeId, "p1", Map.of("price", 1200));

client.ecommerce().variants().create(storeId, "p1", Map.of(
    "product_variant_id", "v1", "title", "Large widget", "price", 1200));
client.ecommerce().variants().find(storeId, "p1", "v1");
client.ecommerce().variants().update(storeId, "p1", "v1", Map.of("price", 1300));

List<Map<String, Object>> lineItems = List.of(Map.of(
    "product_id", "p1",
    "product_variant_id", "v1",
    "quantity", 1,
    "price", 1200));

// Create or replace the customer's active cart, then remove it
client.ecommerce().carts().create(storeId, "c1", Map.of(
    "currency_code", "USD",
    "order_total", 1200,
    "line_items", lineItems,
    "checkout_url", "https://shop.acme.com/cart"));
client.ecommerce().carts().delete(storeId, "c1");

// Orders need processed_at; updates must send line_items too
client.ecommerce().orders().create(storeId, Map.of(
    "order_id", "o1",
    "customer_id", "c1",
    "currency_code", "USD",
    "order_total", 1200,
    "financial_status", "pending",
    "processed_at", "2026-12-18T10:00:00",
    "line_items", lineItems));
client.ecommerce().orders().update(storeId, "o1", Map.of(
    "financial_status", "paid",
    "line_items", lineItems));
```

`stores.list` returns only custom stores as a `Page`; it is not paginated. `stores.create` also updates an existing custom store that matches the domain host. Seven cached resources hang off `client.ecommerce()`: `stores()`, `customers()`, `orders()`, `products()`, `variants()`, `categories()` and `carts()`. Store records include generated `store_id`; customer, category, product, variant and order IDs are the strings passed on create. `carts.create` upserts the customer's active cart and needs a non-empty `line_items` array plus `order_total`; `carts.delete` removes the cart. Creating an order requires `processed_at` (an ISO 8601 date-time string), and order updates still require a non-empty `line_items` array. Ecommerce is API-key only.

## Workspace

```java
JsonNode info = client.tokenInfo();
String workspaceId = info.get("workspace_id").asText();
```

`tokenInfo` (and `tokenInfoAsync`) returns the whole token-info object, not an unwrapped record; it expects `workspace_id` and raises `UnprocessableEntityError` with the actual status if a 2xx body omits `workspace_id` and carries errors. Any valid token, including OAuth and read-only API keys, can call it. Alongside `workspace_id`, the server returns token metadata such as `token_type` and `expires_in` (0); OAuth tokens can add app and scope fields.

## Pagination

List methods return a `Page`, which wraps the records from **one page** and implements `Iterable<JsonNode>`. It exposes `size()`, `isEmpty()`, `get(int)` (returns `null` when out of range), `records()` (a copy of the record list), `pages()` (a copy of the pagination metadata), `iterator()`, `hasNextPage()`, `nextPage()`, `nextPageAsync()` and `autoPagingIterable()`.

```java
Page page = client.contacts().list(Map.of("per_page", 2));

for (JsonNode contact : page) { // iterating this page performs no I/O
  System.out.println(contact.path("email").asText());
}
page.size();
page.isEmpty();
page.get(0);
page.hasNextPage();

Page nextPage = page.nextPage(); // another Page, or null when there is no next page
CompletableFuture<Page> asyncNext = page.nextPageAsync();

// Iterate every page lazily: the next page is fetched only when iteration reaches it
for (JsonNode contact : page.autoPagingIterable()) {
  System.out.println(contact.path("email").asText());
}
```

`size`, `isEmpty`, `get`, `records`, `pages`, `hasNextPage`, ordinary iteration and stopping early never perform network I/O. Records are read from the method's record key; a missing key or non-array value (including `{}` for conversations) yields an empty page. Pagination metadata is the object in `pages`, falling back to an object in `page`, or `{}` if neither exists; `hasNextPage()` is true only when `next` is a non-empty string. List endpoints that are not paginated still return a `Page` with empty metadata and `hasNextPage()` false.

`nextPage()` and `nextPageAsync()` fetch exactly one page through the link, returning `null` (or a completed `null` future) at the end and applying the same retry, error, marker and parsing rules to that page. `autoPagingIterable()` starts with the current page's records and stops when there is no next link or a link repeats in the chain. If fetching a page fails, further calls on that iterator rethrow the failure without sending another request. For asynchronous traversal, call `nextPageAsync()` only when you need the next page; the SDK never prefetches:

```java
Page current = client.contacts().listAsync().get();
while (true) {
  for (JsonNode contact : current) {
    System.out.println(contact.path("email").asText());
  }
  if (!current.hasNextPage()) {
    break;
  }
  current = current.nextPageAsync().get();
}
```

Link following accepts relative links and absolute `http`/`https` links. Only the link's path and query are used, against the configured `baseUrl` scheme, host and port, so a token is never sent to a foreign host. Unparseable links and unsupported/opaque schemes raise base `Error` before any request. If a link path already starts with the configured base path prefix, that prefix is stripped before the path is resolved against `baseUrl`, so prefixes are not duplicated. Pagination calls on conversation search and ticket search re-POST the original JSON body and never use GET.

### Conversations cursor

`conversations.list` accepts `starting_after` for cursor pagination. Send the same `order`, `order_by` and filters on every request; cursors only work with `order_by` set to `updated_at` or `created_at`. When more rows exist, `pages` contains `starting_after` (and a `next` link):

```java
Map<String, Object> params = new LinkedHashMap<>();
params.put("order", "asc");
params.put("order_by", "updated_at");
params.put("updated_since", 1_700_000_000);
while (true) {
  Page conversations = client.conversations().list(params);
  for (JsonNode conversation : conversations) {
    System.out.println(conversation.get("id").asInt());
  }
  JsonNode cursor = conversations.pages().get("starting_after");
  if (cursor == null || !cursor.isTextual() || cursor.asText().isEmpty()) {
    break;
  }
  params.put("starting_after", cursor.asText());
}
```

The server's cursor is opaque; the SDK preserves it in links and queries. `nextPage()` and `autoPagingIterable()` also work for conversations because the `pages.next` link already carries the cursor.

## Errors

All SDK errors inherit from `com.getgist.api.Error`, which extends `RuntimeException`. Local misuse raises `IllegalArgumentException` (not an SDK `Error`). Async methods complete their future exceptionally with the same exception the synchronous form raises; `get()` exposes it as `ExecutionException.getCause()` and `join()` as `CompletionException.getCause()`.

| Class | Source | Notes |
| --- | --- | --- |
| `Error` | Base class | Parent of every SDK error. |
| `ConnectionError` | Network/transport failure | Wraps the original exception as `getCause()`; message includes the underlying exception class and message, never credentials. |
| `ApiError` | Any non-2xx response, invalid 2xx JSON, or 2xx error body | Base API error. Exposes `getStatus()` (`Integer`), `getHeaders()` (lowercase-key `Map<String, List<String>>`), `getBody()` (raw body string), `getErrors()` (only object entries from the body's `errors` array as `JsonNode`), `getCode()` (first structured error's `code`, or `null`) and `getMessage()`. |
| `BadRequestError` | 400 | |
| `AuthenticationError` | 401 | Invalid token, or an OAuth token on a resource it cannot access. |
| `PermissionError` | 403 | Includes a read-only API key attempting a write. |
| `NotFoundError` | 404 | |
| `UnprocessableEntityError` | 422, or any 2xx error body | HTTP 200/other 2xx with `errors` and no expected marker retains the actual status (usually 200). |
| `RateLimitError` | 429 | Adds `getLimit()` (`Long`, from `x-ratelimit-limit`) and `getResetAt()` (`Instant`, from `x-ratelimit-reset` epoch seconds); both `null` when absent or invalid. |
| `ServerError` | Any 5xx | |
| plain `ApiError` | Other statuses | Includes 409, 413 and 3xx (redirects are not followed). |

Error message extraction uses the first object entry in `errors` (its `code` and non-empty `message`); only when the `errors` array contains no objects does it use the first non-empty string entry in that array. It then falls back to a top-level `errors` string, `message`, or `error`, and finally to `HTTP <status>` or `The API returned errors with HTTP <status>` for a 2xx error body. Empty/blank strings and non-object error entries are ignored for messages; invalid UTF-8 is replaced so error text is valid UTF-8. Non-JSON error bodies are preserved in `getBody()` with the status fallback message, and headers are keyed in lowercase.

Some API failures come back as HTTP 2xx with a body such as `{"errors":["Something went wrong. Please try again later."]}`. When a method expects a record or list and the body lacks that expected key/marker but has a non-blank `errors` string, non-empty `errors` array or non-empty `errors` object, the SDK raises `UnprocessableEntityError` with the actual status before unwrapping. An empty `errors` array/object or blank/scalar `errors` does not trigger, and a present marker wins. Whole-body operations without a marker — `contacts.batchStatus`, `subscriptionTypes.subscribe`/`unsubscribe`, `forms.subscribe`, `campaigns.subscribe`/`unsubscribe` — return such a body unchanged; `contacts.batchStatus` legitimately surfaces import `errors`. Missing envelopes otherwise return the whole parsed body, non-object JSON is returned unchanged by single-record methods (and yields an empty `Page` for lists), and a 2xx invalid JSON body raises plain `ApiError` with message `Invalid JSON in response (HTTP <status>)`. A 2xx invalid JSON or error body is never retried.

```java
try {
  JsonNode contact = client.contacts().find(42);
} catch (NotFoundError e) {
  System.out.println("Contact not found (HTTP " + e.getStatus() + "): " + e.getMessage());
} catch (RateLimitError e) {
  System.out.println("Rate limited; limit=" + e.getLimit() + " reset_at=" + e.getResetAt());
} catch (ApiError e) {
  System.out.println("API error (HTTP " + e.getStatus() + "): " + e.getMessage()
      + " code=" + e.getCode());
} catch (ConnectionError e) {
  System.out.println("Could not reach Gist: " + e.getMessage()
      + " (caused by " + (e.getCause() == null ? "unknown" : e.getCause().getClass().getName()) + ")");
}
```

Async failures expose the same cause:

```java
CompletableFuture<JsonNode> future = client.contacts().findAsync(42);
try {
  JsonNode contact = future.get();
} catch (ExecutionException e) {
  Throwable error = e.getCause();
  if (error instanceof NotFoundError) {
    System.out.println("Contact not found: " + error.getMessage());
  } else if (error instanceof ApiError) {
    ApiError apiError = (ApiError) error;
    System.out.println("API error (HTTP " + apiError.getStatus() + "): " + apiError.getMessage());
  }
} catch (InterruptedException e) {
  Thread.currentThread().interrupt();
}
```

## Retries

The client makes at most `maxRetries` extra attempts per call (default `2`, so at most 3 total); one shared budget covers all retry reasons in that call, and `0` disables retries. Automatic transport retries and redirect following are disabled. After the last allowed attempt, the final `ApiError` subclass or `ConnectionError` (wrapping the last transport cause) is raised.

| Failure | GET | POST, PATCH, DELETE | Delay |
| --- | --- | --- | --- |
| HTTP 429 | Retry | Retry | If `X-RateLimit-Reset` is in the future, wait until then capped at 10 seconds; otherwise fallback 1, 2, 4, 8, 10 seconds (capped at 10). |
| Pre-connection failure (DNS failure, refused/unreachable connection, open/connect timeout before the request is sent) | Retry | Retry | `0.5 s × 2^attempt` plus 0–25% positive jitter, capped at 10 s (attempt 0: 0.5–0.625 s, attempt 1: 1–1.25 s, ...). |
| TLS handshake/certificate verification failure while connecting | Never | Never | — |
| Post-connect transport failure (read timeout, connection reset/closed without a valid response, truncated/malformed response, TLS or network error after connect) | Retry | Never | Same 0.5 s base plus 0–25% jitter, capped at 10 s. |
| HTTP 502, 503, 504 | Retry | Never | Same backoff with jitter. |
| HTTP 500, other 5xx except 502–504, and other 4xx except 429 | Never | Never | — |
| 2xx invalid JSON or error body, or 3xx redirect | Never | Never | — |

A write that may have reached the server is never replayed: read timeouts, resets, lost responses and 502/503/504 on POST, PATCH or DELETE raise immediately (a POST receiving 503 makes exactly one request). 429 is safe to retry on every verb because rate-limited requests do not execute in the app. 429 delay uses the rate-limit reset timestamp until it is capped at 10 seconds; absent, invalid or past reset headers use the 1, 2, 4, 8, 10-second fallback. All delays are capped at 10 seconds.

## Thread safety

Cancelling or timing out the future returned by an SDK method stops pending retries and attempts to cancel in-flight work. A timeout cannot undo a write the server already received. Check its outcome before resubmitting. A timeout on a separate dependent stage does not cancel the original future.

One `GistClient` can be shared across threads. Resource readers are cached and hold no per-request mutable state, requests use the client's Apache HttpClient 5 pool independently, and token/configuration state is isolated per client. Caller maps, lists and nested values are never mutated; bodies and next-page requests snapshot their input so later caller changes cannot affect retries or pagination. Each `Page` is a snapshot of one response; closing a client cancels active operations, so keep the client open until all futures/pages have finished using it.

## Java versions

Requires Java 11 or later. The build compiles with Maven's `maven.compiler.release=11`; the SDK sends `User-Agent: gist-api-java/1.1.0 java/<runtime version>` (version injected from the build). Response parsing uses Jackson’s default stream constraints, including its limit of 20 million characters per JSON string in the declared dependency version. Runtime dependencies are Jackson 2 Databind 2.17.2 and Apache HttpClient 5.7.

## Development

From the SDK checkout, with a JDK 11+ and Maven on `PATH`:

```sh
mvn clean verify
```

This compiles and runs the JUnit 5 and WireMock tests offline (no live API), records executed case IDs, and runs the parity check. `scripts/parity` discovers all callable resource operations and compares the checked-in manifest with the executed tests: 189 operations in both synchronous and `Async` form and 560 named contract cases. After `mvn test` or `mvn verify` (so the compiled classes and `target/executed-cases.json` exist), run it directly; pass an optional contract path to also check for drift against the contract:

```sh
scripts/parity
scripts/parity ../docs/sdk/contract.md
```

The second command applies when the SDK is checked out beside the Gist workspace docs; otherwise pass the path to `docs/sdk/contract.md`. `scripts/verify-consumer` verifies the built artifact from a clean consumer before release; see [RELEASING.md](RELEASING.md).

### Smoke test

`scripts/smoke` is a manual live smoke test and is **never run in CI**. It makes live writes, creates, updates and deletes records across the API, uploads a PNG and adds ecommerce records; some ecommerce and uploaded records cannot be deleted by the API, so demo records may remain. It calls the production API. Use only the designated demo workspace. Set its key in the environment through your secret manager, then run the command below.

```sh
scripts/smoke
```

The script refuses arguments and a missing or blank `GIST_API_KEY`. It always uses `https://api.getgist.com` (no base URL override) and, before any write, calls `GET /token/info` and requires `workspace_id` to be exactly `4uowcpnl`; any failure, malformed response or mismatch aborts before writes. Invalid client configuration aborts without leaking the key. Do not paste a real key into shared shell history, logs or committed files; pass the demo key through the environment. The runner prints counts and step names or skip reasons (not response bodies or credentials), skips `collections.update` while the API returns 500 (convertfox-external-api#97), and exits non-zero on any failure.

## Releasing

Verification never publishes. Publication is a separate, authorized release action: Maven Central setup, GPG signing, tag creation and Central publishing are described in [RELEASING.md](RELEASING.md). Before publishing, `scripts/verify-consumer` checks the binary, sources, Javadoc and POM from a clean consumer.

## License

MIT. See [LICENSE](LICENSE). Release notes are in [CHANGELOG.md](CHANGELOG.md).
