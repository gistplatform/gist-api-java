# Changelog

## 1.1.0 (2026-12-29)

- Native coverage for all 59 remaining public API operations across article redirects, collection and Help Center contents, tickets, ideas, idea issues, insights, boards, roadmap, posts and news shipping previews. Preview, review, confirmation and versioned calls require explicit caller-supplied values; the client never infers approval, chains follow-up actions or polls, and writes are not replayed after an uncertain delivery.
- Manage article redirects with synchronous and asynchronous list, find, create, update and delete methods.
- Read and update collection and Help Center home contents with synchronous and asynchronous methods.
- Discover ticket types and states and retrieve tickets with synchronous and asynchronous methods.
- Search tickets with nested filter criteria, time filters and cursor pagination in synchronous and asynchronous methods.
- Create customer and internal tickets, convert conversations and update tickets with synchronous and asynchronous methods.
- Read private ticket notes and add notes, assign or clear assignment, and change status on internal tickets with synchronous and asynchronous methods.
- Link and unlink internal tickets, share a linked ticket and delete a ticket with synchronous and asynchronous methods.
- List, find, create and update ideas and preview or apply caller-approved status changes with synchronous and asynchronous methods.
- List, search, link and create idea issues across Linear, GitHub, Jira and external providers with synchronous and asynchronous methods.
- Toggle idea issue sync, refresh links, submit provider status events and unlink issues with synchronous and asynchronous methods.
- List, find, capture and correct insights with synchronous and asynchronous methods.
- Submit confirmed transcripts for extraction and retrieve extractions with synchronous and asynchronous methods.
- List Feedback boards and live public roadmap entries and retrieve a board or live post by ID with synchronous and asynchronous methods.
- List, find, create and update private Feedback posts and preview, publish, unpublish or change their status with synchronous and asynchronous methods.
- Preview shipping ideas into a news center without publishing with synchronous and asynchronous methods.

## 1.0.0 (2026-12-19)

Initial release of the Gist API Java client (`com.getgist:gist-api:1.0.0`, package `com.getgist.api`).

### Added

- Thread-safe `GistClient` for Java 11+ with a builder, access token validation and redaction, configurable base URL, independent open and read timeouts, and a shared retry budget.
- Synchronous and `CompletableFuture` (`Async`) methods for all 130 Gist API operations, using literal `Map<String, ?>` attributes and query maps and returning Jackson `JsonNode` results.
- Resources for contacts, conversations, events, tags, subscription types, segments, forms, campaigns, teams, teammates, companies, company properties, contact notes, company notes, pipelines, stages, deals, articles, collections, assets, news centers, news items and all seven ecommerce resources, plus workspace token info.
- Single-page `Page` iteration, pagination metadata fallback, safe link following, lazy `autoPagingIterable()` and demand-driven `nextPageAsync()`, including conversation-search re-POST pagination and conversation cursor support.
- Typed error hierarchy (`Error`, `ConnectionError`, `ApiError`, `BadRequestError`, `AuthenticationError`, `PermissionError`, `NotFoundError`, `UnprocessableEntityError`, `RateLimitError`, `ServerError`), HTTP 200 error-body handling and async failure parity.
- Retries for 429 responses on every verb, pre-connection failures on every verb, and GET-only post-connect transport failures and 502–504 responses, with reset-aware delays, jittered backoff and a 10-second cap; hidden transport retries and redirects are disabled.
- Multipart asset uploads with filename/content-type sanitization, exact `Content-Length` and caller-owned streams left open.
- Offline JUnit 5 and WireMock tests, operation/test parity checking (`scripts/parity`), clean-consumer verification (`scripts/verify-consumer`) and a demo workspace-guarded manual smoke runner (`scripts/smoke`).
- User documentation and Maven Central publication instructions (`README.md`, `RELEASING.md`).
