package com.getgist.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ParityCheckerTest {
  private static final ObjectMapper MAPPER = new ObjectMapper();

  @TempDir
  Path tempDir;

  @Test
  void pinnedManifestMatchesContractWhenPresent() {
    Path root = projectRoot();
    ParityChecker.Manifest manifest =
        ParityChecker.Manifest.load(root.resolve("scripts").resolve("parity-manifest.json"));

    assertEquals(ParityChecker.OPERATION_COUNT, manifest.operations.size());
    assertEquals(ParityChecker.CASE_COUNT, manifest.cases.size());
    assertEquals(ParityChecker.expectedCases(), manifest.cases);
    assertTrue(manifest.contractSha256.matches("[0-9a-f]{64}"));
    assertEquals(ParityChecker.OPERATION_COUNT, manifest.operationTests.size());

    Path contract = root.resolve("..").resolve("docs").resolve("sdk").resolve("contract.md");
    if (Files.isRegularFile(contract)) {
      ParityChecker.Contract parsed = ParityChecker.Contract.load(contract);
      assertEquals(parsed.operations, manifest.operations);
      assertEquals(parsed.cases, manifest.cases);
      assertEquals(parsed.sha256, manifest.contractSha256);
      assertTrue(
          ParityChecker.compareContract(manifest, parsed).isEmpty(),
          String.join("\n", ParityChecker.compareContract(manifest, parsed)));
    }
  }

  @Test
  void discoversRealOperationsNamespacesAndOverloads() {
    Path root = projectRoot();
    ParityChecker.Manifest manifest =
        ParityChecker.Manifest.load(root.resolve("scripts").resolve("parity-manifest.json"));
    ParityChecker.DiscoveryResult discovery =
        ParityChecker.discoverOperations(root.resolve("target").resolve("classes"), manifest.operations);

    assertTrue(discovery.errors.isEmpty(), String.join("\n", discovery.errors));
    assertEquals(ParityChecker.OPERATION_COUNT, discovery.operations.size());
    assertOperation(discovery, "client.token_info", "com.getgist.api.GistClient", "tokenInfo", 1);
    assertOperation(discovery, "contacts.list", "com.getgist.api.Contacts", "list", 2);
    assertOperation(discovery, "conversations.search", "com.getgist.api.Conversations", "search", 4);
    assertOperation(discovery, "assets.upload", "com.getgist.api.Assets", "upload", 3);
    assertOperation(
        discovery, "article_redirects.list", "com.getgist.api.ArticleRedirects", "list", 2);
    assertOperation(
        discovery, "article_redirects.delete", "com.getgist.api.ArticleRedirects", "delete", 1);
    assertOperation(
        discovery, "collections.contents", "com.getgist.api.Collections", "contents", 2);
    assertOperation(
        discovery, "collections.update_contents", "com.getgist.api.Collections",
        "updateContents", 1);
    assertOperation(discovery, "help_center.contents", "com.getgist.api.HelpCenter", "contents", 2);
    assertOperation(
        discovery, "help_center.update_contents", "com.getgist.api.HelpCenter",
        "updateContents", 1);
    assertOperation(discovery, "ticket_types.list", "com.getgist.api.TicketTypes", "list", 2);
    assertOperation(discovery, "ticket_types.find", "com.getgist.api.TicketTypes", "find", 2);
    assertOperation(discovery, "ticket_states.list", "com.getgist.api.TicketStates", "list", 1);
    assertOperation(discovery, "tickets.list", "com.getgist.api.Tickets", "list", 2);
    assertOperation(discovery, "tickets.find", "com.getgist.api.Tickets", "find", 1);
    assertOperation(discovery, "tickets.search", "com.getgist.api.Tickets", "search", 4);
    assertOperation(discovery, "tickets.create", "com.getgist.api.Tickets", "create", 1);
    assertOperation(discovery, "tickets.update", "com.getgist.api.Tickets", "update", 1);
    assertOperation(discovery, "tickets.messages", "com.getgist.api.Tickets", "messages", 2);
    assertOperation(discovery, "tickets.add_note", "com.getgist.api.Tickets", "addNote", 1);
    assertOperation(discovery, "tickets.assign", "com.getgist.api.Tickets", "assign", 1);
    assertOperation(
        discovery, "tickets.change_status", "com.getgist.api.Tickets", "changeStatus", 1);
    assertOperation(discovery, "tickets.link", "com.getgist.api.Tickets", "link", 1);
    assertOperation(discovery, "tickets.unlink", "com.getgist.api.Tickets", "unlink", 1);
    assertOperation(discovery, "tickets.share", "com.getgist.api.Tickets", "share", 2);
    assertOperation(discovery, "tickets.delete", "com.getgist.api.Tickets", "delete", 2);
    assertOperation(discovery, "ideas.list", "com.getgist.api.Ideas", "list", 2);
    assertOperation(discovery, "ideas.find", "com.getgist.api.Ideas", "find", 1);
    assertOperation(discovery, "ideas.create", "com.getgist.api.Ideas", "create", 1);
    assertOperation(discovery, "ideas.update", "com.getgist.api.Ideas", "update", 1);
    assertOperation(
        discovery, "ideas.status_preview", "com.getgist.api.Ideas", "statusPreview", 1);
    assertOperation(
        discovery, "ideas.change_status", "com.getgist.api.Ideas", "changeStatus", 1);
    assertOperation(
        discovery, "idea_issues.list", "com.getgist.api.IdeaIssues", "list", 1);
    assertOperation(
        discovery, "idea_issues.search", "com.getgist.api.IdeaIssues", "search", 1);
    assertOperation(
        discovery, "idea_issues.create", "com.getgist.api.IdeaIssues", "create", 1);
    assertOperation(
        discovery, "idea_issues.update", "com.getgist.api.IdeaIssues", "update", 1);
    assertOperation(
        discovery, "idea_issues.refresh", "com.getgist.api.IdeaIssues", "refresh", 1);
    assertOperation(
        discovery, "idea_issues.status_event", "com.getgist.api.IdeaIssues", "statusEvent", 1);
    assertOperation(
        discovery, "idea_issues.unlink", "com.getgist.api.IdeaIssues", "unlink", 1);
    assertOperation(discovery, "insights.list", "com.getgist.api.Insights", "list", 2);
    assertOperation(discovery, "insights.find", "com.getgist.api.Insights", "find", 1);
    assertOperation(discovery, "insights.create", "com.getgist.api.Insights", "create", 1);
    assertOperation(discovery, "insights.update", "com.getgist.api.Insights", "update", 1);
    assertOperation(discovery, "insights.extract", "com.getgist.api.Insights", "extract", 1);
    assertOperation(
        discovery, "insights.extraction", "com.getgist.api.Insights", "extraction", 1);
    assertOperation(discovery, "boards.list", "com.getgist.api.Boards", "list", 2);
    assertOperation(discovery, "boards.find", "com.getgist.api.Boards", "find", 1);
    assertOperation(discovery, "roadmap.list", "com.getgist.api.Roadmap", "list", 2);
    assertOperation(discovery, "roadmap.find", "com.getgist.api.Roadmap", "find", 1);
    assertOperation(discovery, "posts.list", "com.getgist.api.Posts", "list", 2);
    assertOperation(discovery, "posts.find", "com.getgist.api.Posts", "find", 1);
    assertOperation(discovery, "posts.create", "com.getgist.api.Posts", "create", 1);
    assertOperation(discovery, "posts.update", "com.getgist.api.Posts", "update", 1);
    assertOperation(discovery, "posts.preview", "com.getgist.api.Posts", "preview", 1);
    assertOperation(discovery, "posts.publish", "com.getgist.api.Posts", "publish", 1);
    assertOperation(discovery, "posts.unpublish", "com.getgist.api.Posts", "unpublish", 1);
    assertOperation(
        discovery, "posts.status_preview", "com.getgist.api.Posts", "statusPreview", 1);
    assertOperation(
        discovery, "posts.change_status", "com.getgist.api.Posts", "changeStatus", 1);
    assertOperation(
        discovery, "news_items.shipping_preview", "com.getgist.api.NewsItems",
        "shippingPreview", 1);
    assertOperation(
        discovery, "conversations.convert_to_ticket", "com.getgist.api.Conversations",
        "convertToTicket", 1);
    assertOperation(discovery, "contact_notes.list", "com.getgist.api.Notes", "list", 2);
    assertOperation(discovery, "company_notes.list", "com.getgist.api.Notes", "list", 2);
    assertOperation(
        discovery, "ecommerce.stores.list", "com.getgist.api.EcommerceStores", "list", 1);
    assertOperation(
        discovery, "ecommerce.carts.delete", "com.getgist.api.EcommerceCarts", "delete", 1);
  }

  @Test
  void passingFixtureAndSyntheticExecutedReportPasses() throws Exception {
    ObjectNode manifest = loadManifestNode();
    Path executed = tempDir.resolve("executed-cases.json");
    writeJson(executed, validExecuted(manifest));

    ParityChecker.Result result =
        ParityChecker.check(
            projectRoot(),
            projectRoot().resolve("target").resolve("classes"),
            projectRoot().resolve("scripts").resolve("parity-manifest.json"),
            executed,
            null);

    assertTrue(result.ok, result.render());
    String report = result.render();
    assertTrue(report.contains("PARITY OK"), report);
    assertTrue(
        report.contains("SUMMARY: operations=189/189 sync, 189/189 async; cases=560/560"),
        report);
    assertTrue(report.contains("contacts.list | class=com.getgist.api.Contacts"), report);
    assertTrue(report.contains("CORE-001 | tests=case_CORE_001()"), report);
  }

  @Test
  void incompleteMappingFailsAndIdentifiesMissingId() throws Exception {
    ObjectNode manifest = loadManifestNode();
    ObjectNode executed = validExecuted(manifest);
    ((ObjectNode) executed.get("cases")).remove("RES-001");
    ArrayNode tests = (ArrayNode) executed.get("tests");
    for (int i = tests.size() - 1; i >= 0; i--) {
      JsonNode tags = tests.get(i).get("tags");
      if (tags != null && tags.isArray() && tags.toString().contains("RES-001")) {
        tests.remove(i);
      }
    }
    Path executedPath = tempDir.resolve("missing-case-executed.json");
    writeJson(executedPath, executed);

    ParityChecker.Result missingCase =
        ParityChecker.check(
            projectRoot(),
            projectRoot().resolve("target").resolve("classes"),
            projectRoot().resolve("scripts").resolve("parity-manifest.json"),
            executedPath,
            null);
    assertFalse(missingCase.ok, missingCase.render());
    assertTrue(
        missingCase.render().contains("missing executed case: RES-001"), missingCase.render());

    ObjectNode missingOperation = loadManifestNode();
    ObjectNode mappings = (ObjectNode) missingOperation.get("operation_tests");
    mappings.remove("contacts.list");
    Path operationManifest = tempDir.resolve("missing-operation-manifest.json");
    Path operationExecuted = tempDir.resolve("missing-operation-executed.json");
    writeJson(operationManifest, missingOperation);
    writeJson(operationExecuted, validExecuted(missingOperation));

    ParityChecker.Result untestedOperation =
        ParityChecker.check(
            projectRoot(),
            projectRoot().resolve("target").resolve("classes"),
            operationManifest,
            operationExecuted,
            null);
    assertTrue(
        untestedOperation.render().contains("untested operation mapping: contacts.list"),
        untestedOperation.render());

    ObjectNode missingExtractionMapping = loadManifestNode();
    ((ObjectNode) missingExtractionMapping.get("operation_tests")).remove("insights.extraction");
    Path extractionManifest = tempDir.resolve("missing-extraction-mapping-manifest.json");
    Path extractionExecuted = tempDir.resolve("missing-extraction-mapping-executed.json");
    writeJson(extractionManifest, missingExtractionMapping);
    writeJson(extractionExecuted, validExecuted(missingExtractionMapping));
    ParityChecker.Result untestedExtraction =
        ParityChecker.check(
            projectRoot(),
            projectRoot().resolve("target").resolve("classes"),
            extractionManifest,
            extractionExecuted,
            null);
    assertTrue(
        untestedExtraction.render().contains("untested operation mapping: insights.extraction"),
        untestedExtraction.render());

    ObjectNode missingRoadmapMapping = loadManifestNode();
    ((ObjectNode) missingRoadmapMapping.get("operation_tests")).remove("roadmap.find");
    Path roadmapManifest = tempDir.resolve("missing-roadmap-mapping-manifest.json");
    Path roadmapExecuted = tempDir.resolve("missing-roadmap-mapping-executed.json");
    writeJson(roadmapManifest, missingRoadmapMapping);
    writeJson(roadmapExecuted, validExecuted(missingRoadmapMapping));
    ParityChecker.Result untestedRoadmap =
        ParityChecker.check(
            projectRoot(),
            projectRoot().resolve("target").resolve("classes"),
            roadmapManifest,
            roadmapExecuted,
            null);
    assertTrue(
        untestedRoadmap.render().contains("untested operation mapping: roadmap.find"),
        untestedRoadmap.render());

    ObjectNode missingBoardsMapping = loadManifestNode();
    ((ObjectNode) missingBoardsMapping.get("operation_tests")).remove("boards.list");
    Path boardsManifest = tempDir.resolve("missing-boards-mapping-manifest.json");
    Path boardsExecuted = tempDir.resolve("missing-boards-mapping-executed.json");
    writeJson(boardsManifest, missingBoardsMapping);
    writeJson(boardsExecuted, validExecuted(missingBoardsMapping));
    ParityChecker.Result untestedBoards =
        ParityChecker.check(
            projectRoot(),
            projectRoot().resolve("target").resolve("classes"),
            boardsManifest,
            boardsExecuted,
            null);
    assertTrue(
        untestedBoards.render().contains("untested operation mapping: boards.list"),
        untestedBoards.render());

    ObjectNode missingPostsMapping = loadManifestNode();
    ((ObjectNode) missingPostsMapping.get("operation_tests")).remove("posts.update");
    Path postsManifest = tempDir.resolve("missing-posts-mapping-manifest.json");
    Path postsExecuted = tempDir.resolve("missing-posts-mapping-executed.json");
    writeJson(postsManifest, missingPostsMapping);
    writeJson(postsExecuted, validExecuted(missingPostsMapping));
    ParityChecker.Result untestedPosts =
        ParityChecker.check(
            projectRoot(),
            projectRoot().resolve("target").resolve("classes"),
            postsManifest,
            postsExecuted,
            null);
    assertTrue(
        untestedPosts.render().contains("untested operation mapping: posts.update"),
        untestedPosts.render());

    ObjectNode missingPublicationMapping = loadManifestNode();
    ((ObjectNode) missingPublicationMapping.get("operation_tests")).remove("posts.change_status");
    Path publicationManifest = tempDir.resolve("missing-publication-mapping-manifest.json");
    Path publicationExecuted = tempDir.resolve("missing-publication-mapping-executed.json");
    writeJson(publicationManifest, missingPublicationMapping);
    writeJson(publicationExecuted, validExecuted(missingPublicationMapping));
    ParityChecker.Result untestedPublication =
        ParityChecker.check(
            projectRoot(),
            projectRoot().resolve("target").resolve("classes"),
            publicationManifest,
            publicationExecuted,
            null);
    assertTrue(
        untestedPublication.render().contains(
            "untested operation mapping: posts.change_status"),
        untestedPublication.render());

    ObjectNode missingShippingPreviewMapping = loadManifestNode();
    ((ObjectNode) missingShippingPreviewMapping.get("operation_tests"))
        .remove("news_items.shipping_preview");
    Path shippingPreviewManifest =
        tempDir.resolve("missing-shipping-preview-mapping-manifest.json");
    Path shippingPreviewExecuted =
        tempDir.resolve("missing-shipping-preview-mapping-executed.json");
    writeJson(shippingPreviewManifest, missingShippingPreviewMapping);
    writeJson(shippingPreviewExecuted, validExecuted(missingShippingPreviewMapping));
    ParityChecker.Result untestedShippingPreview =
        ParityChecker.check(
            projectRoot(),
            projectRoot().resolve("target").resolve("classes"),
            shippingPreviewManifest,
            shippingPreviewExecuted,
            null);
    assertTrue(
        untestedShippingPreview.render().contains(
            "untested operation mapping: news_items.shipping_preview"),
        untestedShippingPreview.render());

    ObjectNode incompleteManifest = loadManifestNode();
    ArrayNode cases = (ArrayNode) incompleteManifest.get("cases");
    for (int i = cases.size() - 1; i >= 0; i--) {
      if ("RES-310".equals(cases.get(i).asText())) {
        cases.remove(i);
      }
    }
    Path incompleteManifestPath = tempDir.resolve("incomplete-manifest.json");
    Path incompleteExecuted = tempDir.resolve("incomplete-executed.json");
    writeJson(incompleteManifestPath, incompleteManifest);
    writeJson(incompleteExecuted, validExecuted(incompleteManifest));

    ParityChecker.Result missingManifestCase =
        ParityChecker.check(
            projectRoot(),
            projectRoot().resolve("target").resolve("classes"),
            incompleteManifestPath,
            incompleteExecuted,
            null);
    assertTrue(missingManifestCase.render().contains("RES-310"), missingManifestCase.render());
  }

  @Test
  void explicitCaseInventoryRejectsMissingNewSliceAndArbitraryReplacement() throws Exception {
    for (String missingCase :
        new String[] {
          "RES-320", "RES-328", "RES-338", "RES-340", "RES-346", "RES-354", "RES-362",
          "RES-374", "RES-380", "RES-388", "RES-396", "RES-400", "RES-402", "RES-404",
          "RES-406", "RES-408", "RES-410", "RES-412", "RES-414", "RES-416",
          "RES-418", "RES-420", "RES-422", "RES-424", "RES-426", "RES-428"
        }) {
      ObjectNode manifest = loadManifestNode();
      ArrayNode cases = (ArrayNode) manifest.get("cases");
      for (int i = cases.size() - 1; i >= 0; i--) {
        if (missingCase.equals(cases.get(i).asText())) {
          cases.remove(i);
        }
      }
      Path missingSliceManifest = tempDir.resolve("missing-" + missingCase + "-manifest.json");
      Path missingSliceExecuted = tempDir.resolve("missing-" + missingCase + "-executed.json");
      writeJson(missingSliceManifest, manifest);
      writeJson(missingSliceExecuted, validExecuted(manifest));
      ParityChecker.Result missingSlice =
          ParityChecker.check(
              projectRoot(),
              projectRoot().resolve("target").resolve("classes"),
              missingSliceManifest,
              missingSliceExecuted,
              null);
      assertFalse(missingSlice.ok, missingSlice.render());
      assertTrue(
          missingSlice.render().contains("missing cases: " + missingCase),
          missingSlice.render());
    }

    ObjectNode replaced = loadManifestNode();
    ArrayNode replacedCases = (ArrayNode) replaced.get("cases");
    for (int i = replacedCases.size() - 1; i >= 0; i--) {
      if ("RES-320".equals(replacedCases.get(i).asText())) {
        replacedCases.set(i, "RES-429");
      }
    }
    Path replacedManifest = tempDir.resolve("replaced-slice-manifest.json");
    Path replacedExecuted = tempDir.resolve("replaced-slice-executed.json");
    writeJson(replacedManifest, replaced);
    writeJson(replacedExecuted, validExecuted(replaced));
    ParityChecker.Result replacedResult =
        ParityChecker.check(
            projectRoot(),
            projectRoot().resolve("target").resolve("classes"),
            replacedManifest,
            replacedExecuted,
            null);
    assertFalse(replacedResult.ok, replacedResult.render());
    assertTrue(replacedResult.render().contains("RES-320"), replacedResult.render());
    assertTrue(replacedResult.render().contains("unexpected cases: RES-429"), replacedResult.render());
  }

  @Test
  void failedAndSkippedTestsFail() throws Exception {
    ObjectNode manifest = loadManifestNode();
    for (String status : new String[] {"FAILED", "SKIPPED", "ABORTED"}) {
      ObjectNode executed = validExecuted(manifest);
      ((ObjectNode) ((ArrayNode) executed.get("tests")).get(0)).put("status", status);
      Path executedPath = tempDir.resolve("status-" + status + ".json");
      writeJson(executedPath, executed);
      ParityChecker.Result result =
          ParityChecker.check(
              projectRoot(),
              projectRoot().resolve("target").resolve("classes"),
              projectRoot().resolve("scripts").resolve("parity-manifest.json"),
              executedPath,
              null);
      String expected =
          "FAILED".equals(status)
              ? "failed test: "
              : "SKIPPED".equals(status) ? "skipped test: " : "aborted test: ";
      assertTrue(result.render().contains(expected), result.render());
    }
  }

  @Test
  void staleOperationAndCaseMappingsFail() throws Exception {
    ObjectNode original = loadManifestNode();
    ObjectNode executed = validExecuted(original);
    ObjectNode staleManifest = loadManifestNode();
    ((ObjectNode) staleManifest.get("operation_tests"))
        .putArray("contacts.list")
        .add("ContactsTest::notExecuted");
    Path manifestPath = tempDir.resolve("stale-operation-manifest.json");
    Path executedPath = tempDir.resolve("stale-operation-executed.json");
    writeJson(manifestPath, staleManifest);
    writeJson(executedPath, executed);

    ParityChecker.Result staleOperation =
        ParityChecker.check(
            projectRoot(),
            projectRoot().resolve("target").resolve("classes"),
            manifestPath,
            executedPath,
            null);
    assertTrue(
        staleOperation.render().contains(
            "stale operation mapping: contacts.list -> ContactsTest::notExecuted"),
        staleOperation.render());

    ObjectNode staleCasesExecuted = validExecuted(original);
    ArrayNode tests = (ArrayNode) staleCasesExecuted.get("tests");
    ((ArrayNode) tests.get(0).get("tags")).add("RES-999");
    ((ObjectNode) staleCasesExecuted.get("cases")).putArray("RES-999").add("case_RES_999()");
    Path staleCasesPath = tempDir.resolve("stale-cases-executed.json");
    writeJson(staleCasesPath, staleCasesExecuted);
    ParityChecker.Result staleCase =
        ParityChecker.check(
            projectRoot(),
            projectRoot().resolve("target").resolve("classes"),
            projectRoot().resolve("scripts").resolve("parity-manifest.json"),
            staleCasesPath,
            null);
    assertTrue(staleCase.render().contains("stale case mapping: RES-999"), staleCase.render());
  }

  @Test
  void contractDriftFailsAndIdentifiesOperationAndCase() throws Exception {
    ObjectNode manifest = loadManifestNode();
    String contractText = contractMarkdown(manifest);
    Path baseContract = tempDir.resolve("base-contract.md");
    Files.write(baseContract, contractText.getBytes(StandardCharsets.UTF_8));
    ObjectNode tunedManifest = manifest.deepCopy();
    tunedManifest.put(
        "contract_sha256",
        ParityChecker.sha256Hex(contractText.getBytes(StandardCharsets.UTF_8)));
    Path manifestPath = tempDir.resolve("tuned-manifest.json");
    Path executedPath = tempDir.resolve("tuned-executed.json");
    writeJson(manifestPath, tunedManifest);
    writeJson(executedPath, validExecuted(tunedManifest));

    ParityChecker.Result matching =
        ParityChecker.check(
            projectRoot(),
            projectRoot().resolve("target").resolve("classes"),
            manifestPath,
            executedPath,
            baseContract);
    assertTrue(matching.ok, matching.render());

    String driftedText =
        contractText
            .replace("| contacts.list | GET |\n", "")
            .replace("| RES-001 | synthetic |\n", "");
    assertFalse(driftedText.equals(contractText));
    Path driftedContract = tempDir.resolve("drifted-contract.md");
    Files.write(driftedContract, driftedText.getBytes(StandardCharsets.UTF_8));
    ParityChecker.Result drifted =
        ParityChecker.check(
            projectRoot(),
            projectRoot().resolve("target").resolve("classes"),
            manifestPath,
            executedPath,
            driftedContract);
    assertFalse(drifted.ok, drifted.render());
    assertTrue(drifted.render().contains("contract drift"), drifted.render());
    assertTrue(drifted.render().contains("contacts.list"), drifted.render());
    assertTrue(drifted.render().contains("RES-001"), drifted.render());
  }

  @Test
  void missingMethodsAndOverloadMismatchesFail() throws Exception {
    String gistClient =
        "package com.getgist.api; public class GistClient {"
            + " public Contacts contacts() { return null; } }";
    String validContacts =
        "package com.getgist.api; public class Contacts {"
            + " public Object list() { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> listAsync() { return null; } }";
    Path validClasses =
        compileFixture(
            tempDir.resolve("valid"),
            mapOf("GistClient", gistClient, "Contacts", validContacts));
    ParityChecker.DiscoveryResult valid =
        ParityChecker.discoverOperations(validClasses, Collections.singletonList("contacts.list"));
    assertTrue(valid.errors.isEmpty(), String.join("\n", valid.errors));
    assertOperation(valid, "contacts.list", "com.getgist.api.Contacts", "list", 1);

    String missingAsyncContacts =
        "package com.getgist.api; public class Contacts {"
            + " public Object list() { return null; } }";
    Path missingAsyncClasses =
        compileFixture(
            tempDir.resolve("missing-async"),
            mapOf("GistClient", gistClient, "Contacts", missingAsyncContacts));
    ParityChecker.DiscoveryResult missingAsync =
        ParityChecker.discoverOperations(
            missingAsyncClasses, Collections.singletonList("contacts.list"));
    assertTrue(missingAsync.render().contains("contacts.list"), missingAsync.render());
    assertTrue(missingAsync.render().contains("listAsync"), missingAsync.render());

    String mismatchContacts =
        "package com.getgist.api; public class Contacts {"
            + " public Object list() { return null; }"
            + " public Object list(java.util.Map<String, ?> query) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> listAsync() { return null; } }";
    Path mismatchClasses =
        compileFixture(
            tempDir.resolve("mismatch"),
            mapOf("GistClient", gistClient, "Contacts", mismatchContacts));
    ParityChecker.DiscoveryResult mismatch =
        ParityChecker.discoverOperations(
            mismatchClasses, Collections.singletonList("contacts.list"));
    assertTrue(mismatch.render().contains("contacts.list"), mismatch.render());
    assertTrue(mismatch.render().contains("overload parity mismatch"), mismatch.render());

    String redirectsClient =
        "package com.getgist.api; public class GistClient {"
            + " public ArticleRedirects articleRedirects() { return null; } }";
    String syncOnlyRedirects =
        "package com.getgist.api; public class ArticleRedirects {"
            + " public Object list() { return null; } }";
    Path redirectClasses =
        compileFixture(
            tempDir.resolve("missing-redirect-async"),
            mapOf(
                "GistClient", redirectsClient,
                "ArticleRedirects", syncOnlyRedirects));
    ParityChecker.DiscoveryResult missingRedirectAsync =
        ParityChecker.discoverOperations(
            redirectClasses, Collections.singletonList("article_redirects.list"));
    assertTrue(
        missingRedirectAsync.render().contains("article_redirects.list"),
        missingRedirectAsync.render());
    assertTrue(
        missingRedirectAsync.render().contains("listAsync"), missingRedirectAsync.render());

    String helpCenterClient =
        "package com.getgist.api; public class GistClient {"
            + " public HelpCenter helpCenter() { return null; } }";
    String syncOnlyHelpCenter =
        "package com.getgist.api; public class HelpCenter {"
            + " public Object contents() { return null; } }";
    Path helpCenterClasses =
        compileFixture(
            tempDir.resolve("missing-help-center-async"),
            mapOf("GistClient", helpCenterClient, "HelpCenter", syncOnlyHelpCenter));
    ParityChecker.DiscoveryResult missingHelpCenterAsync =
        ParityChecker.discoverOperations(
            helpCenterClasses, Collections.singletonList("help_center.contents"));
    assertTrue(
        missingHelpCenterAsync.render().contains("help_center.contents"),
        missingHelpCenterAsync.render());
    assertTrue(
        missingHelpCenterAsync.render().contains("contentsAsync"),
        missingHelpCenterAsync.render());

    String collectionsClient =
        "package com.getgist.api; public class GistClient {"
            + " public Collections collections() { return null; } }";
    String mismatchedCollections =
        "package com.getgist.api; public class Collections {"
            + " public Object contents(Object collectionId) { return null; }"
            + " public Object contents(Object collectionId, java.util.Map<String, ?> query) {"
            + " return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> contentsAsync("
            + "Object collectionId) { return null; } }";
    Path collectionsClasses =
        compileFixture(
            tempDir.resolve("mismatched-collection-contents"),
            mapOf("GistClient", collectionsClient, "Collections", mismatchedCollections));
    ParityChecker.DiscoveryResult mismatchedContents =
        ParityChecker.discoverOperations(
            collectionsClasses, Collections.singletonList("collections.contents"));
    assertTrue(
        mismatchedContents.render().contains("collections.contents"),
        mismatchedContents.render());
    assertTrue(
        mismatchedContents.render().contains("overload parity mismatch"),
        mismatchedContents.render());

    String ticketTypesClient =
        "package com.getgist.api; public class GistClient {"
            + " public TicketTypes ticketTypes() { return null; } }";
    String syncOnlyTicketTypes =
        "package com.getgist.api; public class TicketTypes {"
            + " public Object list() { return null; } }";
    Path ticketTypesClasses =
        compileFixture(
            tempDir.resolve("missing-ticket-types-async"),
            mapOf("GistClient", ticketTypesClient, "TicketTypes", syncOnlyTicketTypes));
    ParityChecker.DiscoveryResult missingTicketTypesAsync =
        ParityChecker.discoverOperations(
            ticketTypesClasses, Collections.singletonList("ticket_types.list"));
    assertTrue(
        missingTicketTypesAsync.render().contains("ticket_types.list"),
        missingTicketTypesAsync.render());
    assertTrue(
        missingTicketTypesAsync.render().contains("listAsync"),
        missingTicketTypesAsync.render());

    String mismatchedTicketTypes =
        "package com.getgist.api; public class TicketTypes {"
            + " public Object find(Object id) { return null; }"
            + " public Object find(Object id, java.util.Map<String, ?> query) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> findAsync("
            + "Object id) { return null; } }";
    Path ticketTypesMismatchClasses =
        compileFixture(
            tempDir.resolve("mismatched-ticket-types-find"),
            mapOf("GistClient", ticketTypesClient, "TicketTypes", mismatchedTicketTypes));
    ParityChecker.DiscoveryResult mismatchedTicketTypesFind =
        ParityChecker.discoverOperations(
            ticketTypesMismatchClasses, Collections.singletonList("ticket_types.find"));
    assertTrue(
        mismatchedTicketTypesFind.render().contains("ticket_types.find"),
        mismatchedTicketTypesFind.render());
    assertTrue(
        mismatchedTicketTypesFind.render().contains("overload parity mismatch"),
        mismatchedTicketTypesFind.render());

    String ticketsClient =
        "package com.getgist.api; public class GistClient {"
            + " public Tickets tickets() { return null; } }";
    String syncOnlyTicketsSearch =
        "package com.getgist.api; public class Tickets {"
            + " public Object search() { return null; } }";
    Path ticketsClasses =
        compileFixture(
            tempDir.resolve("missing-tickets-search-async"),
            mapOf("GistClient", ticketsClient, "Tickets", syncOnlyTicketsSearch));
    ParityChecker.DiscoveryResult missingTicketsSearchAsync =
        ParityChecker.discoverOperations(
            ticketsClasses, Collections.singletonList("tickets.search"));
    assertTrue(
        missingTicketsSearchAsync.render().contains("tickets.search"),
        missingTicketsSearchAsync.render());
    assertTrue(
        missingTicketsSearchAsync.render().contains("searchAsync"),
        missingTicketsSearchAsync.render());

    String mismatchedTicketsSearch =
        "package com.getgist.api; public class Tickets {"
            + " public Object search() { return null; }"
            + " public Object search(Object filterQuery) { return null; }"
            + " public Object search(java.util.Map<String, ?> params) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> searchAsync() {"
            + " return null; } }";
    Path ticketsSearchMismatchClasses =
        compileFixture(
            tempDir.resolve("mismatched-tickets-search"),
            mapOf("GistClient", ticketsClient, "Tickets", mismatchedTicketsSearch));
    ParityChecker.DiscoveryResult mismatchedTicketsSearchResult =
        ParityChecker.discoverOperations(
            ticketsSearchMismatchClasses, Collections.singletonList("tickets.search"));
    assertTrue(
        mismatchedTicketsSearchResult.render().contains("tickets.search"),
        mismatchedTicketsSearchResult.render());
    assertTrue(
        mismatchedTicketsSearchResult.render().contains("overload parity mismatch"),
        mismatchedTicketsSearchResult.render());

    String conversationsClient =
        "package com.getgist.api; public class GistClient {"
            + " public Conversations conversations() { return null; } }";
    String syncOnlyConvert =
        "package com.getgist.api; public class Conversations {"
            + " public Object convertToTicket(Object conversationId, java.util.Map<String, ?> attrs) {"
            + " return null; } }";
    Path convertClasses =
        compileFixture(
            tempDir.resolve("missing-convert-ticket-async"),
            mapOf("GistClient", conversationsClient, "Conversations", syncOnlyConvert));
    ParityChecker.DiscoveryResult missingConvertAsync =
        ParityChecker.discoverOperations(
            convertClasses, Collections.singletonList("conversations.convert_to_ticket"));
    assertTrue(
        missingConvertAsync.render().contains("conversations.convert_to_ticket"),
        missingConvertAsync.render());
    assertTrue(
        missingConvertAsync.render().contains("convertToTicketAsync"),
        missingConvertAsync.render());

    String mismatchedTicketsWrite =
        "package com.getgist.api; public class Tickets {"
            + " public Object create(java.util.Map<String, ?> attrs) { return null; }"
            + " public Object update(Object id, java.util.Map<String, ?> attrs) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> createAsync() {"
            + " return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> updateAsync("
            + "Object id) { return null; } }";
    Path ticketsWriteMismatchClasses =
        compileFixture(
            tempDir.resolve("mismatched-tickets-writes"),
            mapOf("GistClient", ticketsClient, "Tickets", mismatchedTicketsWrite));
    ParityChecker.DiscoveryResult mismatchedTicketCreate =
        ParityChecker.discoverOperations(
            ticketsWriteMismatchClasses, List.of("tickets.create", "tickets.update"));
    assertTrue(
        mismatchedTicketCreate.render().contains("tickets.create"),
        mismatchedTicketCreate.render());
    assertTrue(
        mismatchedTicketCreate.render().contains("tickets.update"),
        mismatchedTicketCreate.render());
    assertTrue(
        mismatchedTicketCreate.render().contains("overload parity mismatch"),
        mismatchedTicketCreate.render());

    String syncOnlyTicketsActivity =
        "package com.getgist.api; public class Tickets {"
            + " public Object messages(Object ticketId) { return null; }"
            + " public Object addNote(Object ticketId, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public Object assign(Object ticketId, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public Object changeStatus(Object ticketId, java.util.Map<String, ?> attrs) {"
            + " return null; } }";
    Path ticketsActivityClasses =
        compileFixture(
            tempDir.resolve("missing-tickets-activity-async"),
            mapOf("GistClient", ticketsClient, "Tickets", syncOnlyTicketsActivity));
    ParityChecker.DiscoveryResult missingTicketActivityAsync =
        ParityChecker.discoverOperations(
            ticketsActivityClasses,
            List.of(
                "tickets.messages",
                "tickets.add_note",
                "tickets.assign",
                "tickets.change_status"));
    String missingActivityReport = missingTicketActivityAsync.render();
    assertTrue(missingActivityReport.contains("tickets.messages"), missingActivityReport);
    assertTrue(missingActivityReport.contains("messagesAsync"), missingActivityReport);
    assertTrue(missingActivityReport.contains("tickets.add_note"), missingActivityReport);
    assertTrue(missingActivityReport.contains("addNoteAsync"), missingActivityReport);
    assertTrue(missingActivityReport.contains("tickets.assign"), missingActivityReport);
    assertTrue(missingActivityReport.contains("assignAsync"), missingActivityReport);
    assertTrue(missingActivityReport.contains("tickets.change_status"), missingActivityReport);
    assertTrue(missingActivityReport.contains("changeStatusAsync"), missingActivityReport);

    String mismatchedTicketsActivity =
        "package com.getgist.api; public class Tickets {"
            + " public Object messages(Object ticketId) { return null; }"
            + " public Object messages(Object ticketId, java.util.Map<String, ?> query) {"
            + " return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> messagesAsync("
            + "Object ticketId) { return null; }"
            + " public Object addNote(Object ticketId, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> addNoteAsync("
            + "Object ticketId) { return null; }"
            + " public Object assign(Object ticketId, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> assignAsync("
            + "Object ticketId) { return null; }"
            + " public Object changeStatus(Object ticketId, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> changeStatusAsync("
            + "Object ticketId) { return null; } }";
    Path ticketsActivityMismatchClasses =
        compileFixture(
            tempDir.resolve("mismatched-tickets-activity"),
            mapOf("GistClient", ticketsClient, "Tickets", mismatchedTicketsActivity));
    ParityChecker.DiscoveryResult mismatchedTicketActivity =
        ParityChecker.discoverOperations(
            ticketsActivityMismatchClasses,
            List.of(
                "tickets.messages",
                "tickets.add_note",
                "tickets.assign",
                "tickets.change_status"));
    String mismatchedActivityReport = mismatchedTicketActivity.render();
    assertTrue(mismatchedActivityReport.contains("tickets.messages"), mismatchedActivityReport);
    assertTrue(mismatchedActivityReport.contains("tickets.add_note"), mismatchedActivityReport);
    assertTrue(mismatchedActivityReport.contains("tickets.assign"), mismatchedActivityReport);
    assertTrue(
        mismatchedActivityReport.contains("tickets.change_status"), mismatchedActivityReport);
    assertTrue(
        mismatchedActivityReport.contains("overload parity mismatch"),
        mismatchedActivityReport);

    String syncOnlyTicketsLinking =
        "package com.getgist.api; public class Tickets {"
            + " public Object link(Object ticketId, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public Object unlink(Object ticketId, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public Object share(Object ticketId) { return null; }"
            + " public Object share(Object ticketId, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public Object delete(Object id) { return null; }"
            + " public Object delete(Object id, java.util.Map<String, ?> attrs) {"
            + " return null; } }";
    Path ticketsLinkingClasses =
        compileFixture(
            tempDir.resolve("missing-tickets-linking-async"),
            mapOf("GistClient", ticketsClient, "Tickets", syncOnlyTicketsLinking));
    ParityChecker.DiscoveryResult missingTicketLinkingAsync =
        ParityChecker.discoverOperations(
            ticketsLinkingClasses,
            List.of("tickets.link", "tickets.unlink", "tickets.share", "tickets.delete"));
    String missingLinkingReport = missingTicketLinkingAsync.render();
    assertTrue(missingLinkingReport.contains("tickets.link"), missingLinkingReport);
    assertTrue(missingLinkingReport.contains("linkAsync"), missingLinkingReport);
    assertTrue(missingLinkingReport.contains("tickets.unlink"), missingLinkingReport);
    assertTrue(missingLinkingReport.contains("unlinkAsync"), missingLinkingReport);
    assertTrue(missingLinkingReport.contains("tickets.share"), missingLinkingReport);
    assertTrue(missingLinkingReport.contains("shareAsync"), missingLinkingReport);
    assertTrue(missingLinkingReport.contains("tickets.delete"), missingLinkingReport);
    assertTrue(missingLinkingReport.contains("deleteAsync"), missingLinkingReport);

    String mismatchedTicketsLinking =
        "package com.getgist.api; public class Tickets {"
            + " public Object link(Object ticketId, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> linkAsync("
            + "Object ticketId) { return null; }"
            + " public Object unlink(Object ticketId, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> unlinkAsync("
            + "Object ticketId) { return null; }"
            + " public Object share(Object ticketId) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> shareAsync("
            + "Object ticketId, java.util.Map<String, ?> attrs) { return null; }"
            + " public Object delete(Object id) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> deleteAsync() {"
            + " return null; } }";
    Path ticketsLinkingMismatchClasses =
        compileFixture(
            tempDir.resolve("mismatched-tickets-linking"),
            mapOf("GistClient", ticketsClient, "Tickets", mismatchedTicketsLinking));
    ParityChecker.DiscoveryResult mismatchedTicketLinking =
        ParityChecker.discoverOperations(
            ticketsLinkingMismatchClasses,
            List.of("tickets.link", "tickets.unlink", "tickets.share", "tickets.delete"));
    String mismatchedLinkingReport = mismatchedTicketLinking.render();
    assertTrue(mismatchedLinkingReport.contains("tickets.link"), mismatchedLinkingReport);
    assertTrue(mismatchedLinkingReport.contains("tickets.unlink"), mismatchedLinkingReport);
    assertTrue(mismatchedLinkingReport.contains("tickets.share"), mismatchedLinkingReport);
    assertTrue(mismatchedLinkingReport.contains("tickets.delete"), mismatchedLinkingReport);
    assertTrue(
        mismatchedLinkingReport.contains("overload parity mismatch"), mismatchedLinkingReport);

    String ideasClient =
        "package com.getgist.api; public class GistClient {"
            + " public Ideas ideas() { return null; } }";
    String syncOnlyIdeas =
        "package com.getgist.api; public class Ideas {"
            + " public Object list() { return null; }"
            + " public Object find(Object id) { return null; }"
            + " public Object create(java.util.Map<String, ?> attrs) { return null; }"
            + " public Object update(Object id, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public Object statusPreview(Object id, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public Object changeStatus(Object id, java.util.Map<String, ?> attrs) {"
            + " return null; } }";
    Path ideasClasses =
        compileFixture(
            tempDir.resolve("missing-ideas-async"),
            mapOf("GistClient", ideasClient, "Ideas", syncOnlyIdeas));
    List<String> ideasOperations = List.of(
        "ideas.list", "ideas.find", "ideas.create", "ideas.update",
        "ideas.status_preview", "ideas.change_status");
    ParityChecker.DiscoveryResult missingIdeasAsync =
        ParityChecker.discoverOperations(ideasClasses, ideasOperations);
    String missingIdeasReport = missingIdeasAsync.render();
    assertTrue(missingIdeasReport.contains("ideas.list"), missingIdeasReport);
    assertTrue(missingIdeasReport.contains("listAsync"), missingIdeasReport);
    assertTrue(missingIdeasReport.contains("ideas.find"), missingIdeasReport);
    assertTrue(missingIdeasReport.contains("findAsync"), missingIdeasReport);
    assertTrue(missingIdeasReport.contains("ideas.create"), missingIdeasReport);
    assertTrue(missingIdeasReport.contains("createAsync"), missingIdeasReport);
    assertTrue(missingIdeasReport.contains("ideas.update"), missingIdeasReport);
    assertTrue(missingIdeasReport.contains("updateAsync"), missingIdeasReport);
    assertTrue(missingIdeasReport.contains("ideas.status_preview"), missingIdeasReport);
    assertTrue(missingIdeasReport.contains("statusPreviewAsync"), missingIdeasReport);
    assertTrue(missingIdeasReport.contains("ideas.change_status"), missingIdeasReport);
    assertTrue(missingIdeasReport.contains("changeStatusAsync"), missingIdeasReport);

    String mismatchedIdeas =
        "package com.getgist.api; public class Ideas {"
            + " public Object list() { return null; }"
            + " public Object list(java.util.Map<String, ?> query) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> listAsync() {"
            + " return null; }"
            + " public Object find(Object id) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> findAsync() {"
            + " return null; }"
            + " public Object create(java.util.Map<String, ?> attrs) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> createAsync("
            + "Object attrs) { return null; }"
            + " public Object update(Object id, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> updateAsync("
            + "Object id) { return null; }"
            + " public Object statusPreview(Object id, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> statusPreviewAsync("
            + "Object id) { return null; }"
            + " public Object changeStatus(Object id, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> changeStatusAsync("
            + "java.util.Map<String, ?> attrs) { return null; } }";
    Path ideasMismatchClasses =
        compileFixture(
            tempDir.resolve("mismatched-ideas"),
            mapOf("GistClient", ideasClient, "Ideas", mismatchedIdeas));
    ParityChecker.DiscoveryResult mismatchedIdeasResult =
        ParityChecker.discoverOperations(ideasMismatchClasses, ideasOperations);
    String mismatchedIdeasReport = mismatchedIdeasResult.render();
    assertTrue(mismatchedIdeasReport.contains("ideas.list"), mismatchedIdeasReport);
    assertTrue(mismatchedIdeasReport.contains("ideas.find"), mismatchedIdeasReport);
    assertTrue(mismatchedIdeasReport.contains("ideas.create"), mismatchedIdeasReport);
    assertTrue(mismatchedIdeasReport.contains("ideas.update"), mismatchedIdeasReport);
    assertTrue(mismatchedIdeasReport.contains("ideas.status_preview"), mismatchedIdeasReport);
    assertTrue(mismatchedIdeasReport.contains("ideas.change_status"), mismatchedIdeasReport);
    assertTrue(
        mismatchedIdeasReport.contains("overload parity mismatch"), mismatchedIdeasReport);

    String ideaIssuesClient =
        "package com.getgist.api; public class GistClient {"
            + " public IdeaIssues ideaIssues() { return null; } }";
    String syncOnlyIdeaIssues =
        "package com.getgist.api; public class IdeaIssues {"
            + " public Object list(Object ideaId) { return null; }"
            + " public Object search(Object ideaId, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public Object create(Object ideaId, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public Object update(Object ideaId, Object issueId,"
            + " java.util.Map<String, ?> attrs) { return null; }"
            + " public Object refresh(Object ideaId, Object issueId) { return null; }"
            + " public Object statusEvent(Object ideaId, Object issueId,"
            + " java.util.Map<String, ?> attrs) { return null; }"
            + " public Object unlink(Object ideaId, Object issueId,"
            + " java.util.Map<String, ?> attrs) { return null; } }";
    Path ideaIssuesClasses =
        compileFixture(
            tempDir.resolve("missing-idea-issues-async"),
            mapOf("GistClient", ideaIssuesClient, "IdeaIssues", syncOnlyIdeaIssues));
    List<String> ideaIssuesOperations = List.of(
        "idea_issues.list", "idea_issues.search", "idea_issues.create",
        "idea_issues.update", "idea_issues.refresh", "idea_issues.status_event",
        "idea_issues.unlink");
    ParityChecker.DiscoveryResult missingIdeaIssuesAsync =
        ParityChecker.discoverOperations(ideaIssuesClasses, ideaIssuesOperations);
    String missingIdeaIssuesReport = missingIdeaIssuesAsync.render();
    assertTrue(missingIdeaIssuesReport.contains("idea_issues.list"), missingIdeaIssuesReport);
    assertTrue(missingIdeaIssuesReport.contains("listAsync"), missingIdeaIssuesReport);
    assertTrue(missingIdeaIssuesReport.contains("idea_issues.search"), missingIdeaIssuesReport);
    assertTrue(missingIdeaIssuesReport.contains("searchAsync"), missingIdeaIssuesReport);
    assertTrue(missingIdeaIssuesReport.contains("idea_issues.create"), missingIdeaIssuesReport);
    assertTrue(missingIdeaIssuesReport.contains("createAsync"), missingIdeaIssuesReport);
    assertTrue(missingIdeaIssuesReport.contains("idea_issues.update"), missingIdeaIssuesReport);
    assertTrue(missingIdeaIssuesReport.contains("updateAsync"), missingIdeaIssuesReport);
    assertTrue(missingIdeaIssuesReport.contains("idea_issues.refresh"), missingIdeaIssuesReport);
    assertTrue(missingIdeaIssuesReport.contains("refreshAsync"), missingIdeaIssuesReport);
    assertTrue(
        missingIdeaIssuesReport.contains("idea_issues.status_event"),
        missingIdeaIssuesReport);
    assertTrue(missingIdeaIssuesReport.contains("statusEventAsync"), missingIdeaIssuesReport);
    assertTrue(missingIdeaIssuesReport.contains("idea_issues.unlink"), missingIdeaIssuesReport);
    assertTrue(missingIdeaIssuesReport.contains("unlinkAsync"), missingIdeaIssuesReport);

    String mismatchedIdeaIssues =
        "package com.getgist.api; public class IdeaIssues {"
            + " public Object list(Object ideaId) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> listAsync() {"
            + " return null; }"
            + " public Object search(Object ideaId, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> searchAsync("
            + "Object ideaId) { return null; }"
            + " public Object create(Object ideaId, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> createAsync("
            + "java.util.Map<String, ?> attrs) { return null; }"
            + " public Object update(Object ideaId, Object issueId,"
            + " java.util.Map<String, ?> attrs) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> updateAsync("
            + "Object ideaId) { return null; }"
            + " public Object refresh(Object ideaId, Object issueId) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> refreshAsync("
            + "Object ideaId) { return null; }"
            + " public Object statusEvent(Object ideaId, Object issueId,"
            + " java.util.Map<String, ?> attrs) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> statusEventAsync("
            + "Object ideaId, Object issueId) { return null; }"
            + " public Object unlink(Object ideaId, Object issueId,"
            + " java.util.Map<String, ?> attrs) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> unlinkAsync("
            + "Object ideaId) { return null; } }";
    Path ideaIssuesMismatchClasses =
        compileFixture(
            tempDir.resolve("mismatched-idea-issues"),
            mapOf("GistClient", ideaIssuesClient, "IdeaIssues", mismatchedIdeaIssues));
    ParityChecker.DiscoveryResult mismatchedIdeaIssuesResult =
        ParityChecker.discoverOperations(ideaIssuesMismatchClasses, ideaIssuesOperations);
    String mismatchedIdeaIssuesReport = mismatchedIdeaIssuesResult.render();
    assertTrue(mismatchedIdeaIssuesReport.contains("idea_issues.list"), mismatchedIdeaIssuesReport);
    assertTrue(
        mismatchedIdeaIssuesReport.contains("idea_issues.search"), mismatchedIdeaIssuesReport);
    assertTrue(
        mismatchedIdeaIssuesReport.contains("idea_issues.create"), mismatchedIdeaIssuesReport);
    assertTrue(
        mismatchedIdeaIssuesReport.contains("idea_issues.update"), mismatchedIdeaIssuesReport);
    assertTrue(
        mismatchedIdeaIssuesReport.contains("idea_issues.refresh"), mismatchedIdeaIssuesReport);
    assertTrue(
        mismatchedIdeaIssuesReport.contains("idea_issues.status_event"),
        mismatchedIdeaIssuesReport);
    assertTrue(
        mismatchedIdeaIssuesReport.contains("idea_issues.unlink"), mismatchedIdeaIssuesReport);
    assertTrue(
        mismatchedIdeaIssuesReport.contains("overload parity mismatch"),
        mismatchedIdeaIssuesReport);

    String insightsClient =
        "package com.getgist.api; public class GistClient {"
            + " public Insights insights() { return null; } }";
    String syncOnlyInsights =
        "package com.getgist.api; public class Insights {"
            + " public Object list() { return null; }"
            + " public Object list(java.util.Map<String, ?> query) { return null; }"
            + " public Object find(Object id) { return null; }"
            + " public Object create(java.util.Map<String, ?> attrs) { return null; }"
            + " public Object update(Object id, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public Object extract(java.util.Map<String, ?> attrs) { return null; }"
            + " public Object extraction(Object requestId) { return null; } }";
    Path insightsClasses =
        compileFixture(
            tempDir.resolve("missing-insights-async"),
            mapOf("GistClient", insightsClient, "Insights", syncOnlyInsights));
    List<String> insightsOperations = List.of(
        "insights.list", "insights.find", "insights.create", "insights.update",
        "insights.extract", "insights.extraction");
    ParityChecker.DiscoveryResult missingInsightsAsync =
        ParityChecker.discoverOperations(insightsClasses, insightsOperations);
    String missingInsightsReport = missingInsightsAsync.render();
    assertTrue(missingInsightsReport.contains("insights.list"), missingInsightsReport);
    assertTrue(missingInsightsReport.contains("listAsync"), missingInsightsReport);
    assertTrue(missingInsightsReport.contains("insights.find"), missingInsightsReport);
    assertTrue(missingInsightsReport.contains("findAsync"), missingInsightsReport);
    assertTrue(missingInsightsReport.contains("insights.create"), missingInsightsReport);
    assertTrue(missingInsightsReport.contains("createAsync"), missingInsightsReport);
    assertTrue(missingInsightsReport.contains("insights.update"), missingInsightsReport);
    assertTrue(missingInsightsReport.contains("updateAsync"), missingInsightsReport);
    assertTrue(missingInsightsReport.contains("insights.extract"), missingInsightsReport);
    assertTrue(missingInsightsReport.contains("extractAsync"), missingInsightsReport);
    assertTrue(missingInsightsReport.contains("insights.extraction"), missingInsightsReport);
    assertTrue(missingInsightsReport.contains("extractionAsync"), missingInsightsReport);

    String mismatchedInsights =
        "package com.getgist.api; public class Insights {"
            + " public Object list() { return null; }"
            + " public Object list(java.util.Map<String, ?> query) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> listAsync() {"
            + " return null; }"
            + " public Object find(Object id) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> findAsync() {"
            + " return null; }"
            + " public Object create(java.util.Map<String, ?> attrs) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> createAsync("
            + "Object attrs) { return null; }"
            + " public Object update(Object id, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> updateAsync("
            + "Object id) { return null; }"
            + " public Object extract(java.util.Map<String, ?> attrs) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> extractAsync("
            + "Object attrs) { return null; }"
            + " public Object extraction(Object requestId) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> extractionAsync() {"
            + " return null; } }";
    Path insightsMismatchClasses =
        compileFixture(
            tempDir.resolve("mismatched-insights"),
            mapOf("GistClient", insightsClient, "Insights", mismatchedInsights));
    ParityChecker.DiscoveryResult mismatchedInsightsResult =
        ParityChecker.discoverOperations(insightsMismatchClasses, insightsOperations);
    String mismatchedInsightsReport = mismatchedInsightsResult.render();
    assertTrue(mismatchedInsightsReport.contains("insights.list"), mismatchedInsightsReport);
    assertTrue(mismatchedInsightsReport.contains("insights.find"), mismatchedInsightsReport);
    assertTrue(mismatchedInsightsReport.contains("insights.create"), mismatchedInsightsReport);
    assertTrue(mismatchedInsightsReport.contains("insights.update"), mismatchedInsightsReport);
    assertTrue(mismatchedInsightsReport.contains("insights.extract"), mismatchedInsightsReport);
    assertTrue(mismatchedInsightsReport.contains("insights.extraction"), mismatchedInsightsReport);
    assertTrue(
        mismatchedInsightsReport.contains("overload parity mismatch"),
        mismatchedInsightsReport);

    String boardsClient =
        "package com.getgist.api; public class GistClient {"
            + " public Boards boards() { return null; } }";
    String syncOnlyBoards =
        "package com.getgist.api; public class Boards {"
            + " public Object list() { return null; }"
            + " public Object list(java.util.Map<String, ?> query) { return null; }"
            + " public Object find(Object id) { return null; } }";
    Path boardsClasses =
        compileFixture(
            tempDir.resolve("missing-boards-async"),
            mapOf("GistClient", boardsClient, "Boards", syncOnlyBoards));
    List<String> boardsOperations = List.of("boards.list", "boards.find");
    ParityChecker.DiscoveryResult missingBoardsAsync =
        ParityChecker.discoverOperations(boardsClasses, boardsOperations);
    String missingBoardsReport = missingBoardsAsync.render();
    assertTrue(missingBoardsReport.contains("boards.list"), missingBoardsReport);
    assertTrue(missingBoardsReport.contains("listAsync"), missingBoardsReport);
    assertTrue(missingBoardsReport.contains("boards.find"), missingBoardsReport);
    assertTrue(missingBoardsReport.contains("findAsync"), missingBoardsReport);

    String mismatchedBoards =
        "package com.getgist.api; public class Boards {"
            + " public Object list() { return null; }"
            + " public Object list(java.util.Map<String, ?> query) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> listAsync() {"
            + " return null; }"
            + " public Object find(Object id) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> findAsync() {"
            + " return null; } }";
    Path boardsMismatchClasses =
        compileFixture(
            tempDir.resolve("mismatched-boards"),
            mapOf("GistClient", boardsClient, "Boards", mismatchedBoards));
    ParityChecker.DiscoveryResult mismatchedBoardsResult =
        ParityChecker.discoverOperations(boardsMismatchClasses, boardsOperations);
    String mismatchedBoardsReport = mismatchedBoardsResult.render();
    assertTrue(mismatchedBoardsReport.contains("boards.list"), mismatchedBoardsReport);
    assertTrue(mismatchedBoardsReport.contains("boards.find"), mismatchedBoardsReport);
    assertTrue(
        mismatchedBoardsReport.contains("overload parity mismatch"),
        mismatchedBoardsReport);

    String roadmapClient =
        "package com.getgist.api; public class GistClient {"
            + " public Roadmap roadmap() { return null; } }";
    String syncOnlyRoadmap =
        "package com.getgist.api; public class Roadmap {"
            + " public Object list() { return null; }"
            + " public Object list(java.util.Map<String, ?> query) { return null; }"
            + " public Object find(Object postId) { return null; } }";
    Path roadmapClasses =
        compileFixture(
            tempDir.resolve("missing-roadmap-async"),
            mapOf("GistClient", roadmapClient, "Roadmap", syncOnlyRoadmap));
    List<String> roadmapOperations = List.of("roadmap.list", "roadmap.find");
    ParityChecker.DiscoveryResult missingRoadmapAsync =
        ParityChecker.discoverOperations(roadmapClasses, roadmapOperations);
    String missingRoadmapReport = missingRoadmapAsync.render();
    assertTrue(missingRoadmapReport.contains("roadmap.list"), missingRoadmapReport);
    assertTrue(missingRoadmapReport.contains("listAsync"), missingRoadmapReport);
    assertTrue(missingRoadmapReport.contains("roadmap.find"), missingRoadmapReport);
    assertTrue(missingRoadmapReport.contains("findAsync"), missingRoadmapReport);

    String mismatchedRoadmap =
        "package com.getgist.api; public class Roadmap {"
            + " public Object list() { return null; }"
            + " public Object list(java.util.Map<String, ?> query) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> listAsync() {"
            + " return null; }"
            + " public Object find(Object postId) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> findAsync() {"
            + " return null; } }";
    Path roadmapMismatchClasses =
        compileFixture(
            tempDir.resolve("mismatched-roadmap"),
            mapOf("GistClient", roadmapClient, "Roadmap", mismatchedRoadmap));
    ParityChecker.DiscoveryResult mismatchedRoadmapResult =
        ParityChecker.discoverOperations(roadmapMismatchClasses, roadmapOperations);
    String mismatchedRoadmapReport = mismatchedRoadmapResult.render();
    assertTrue(mismatchedRoadmapReport.contains("roadmap.list"), mismatchedRoadmapReport);
    assertTrue(mismatchedRoadmapReport.contains("roadmap.find"), mismatchedRoadmapReport);
    assertTrue(
        mismatchedRoadmapReport.contains("overload parity mismatch"),
        mismatchedRoadmapReport);

    String postsClient =
        "package com.getgist.api; public class GistClient {"
            + " public Posts posts() { return null; } }";
    String syncOnlyPosts =
        "package com.getgist.api; public class Posts {"
            + " public Object list() { return null; }"
            + " public Object list(java.util.Map<String, ?> query) { return null; }"
            + " public Object find(Object id) { return null; }"
            + " public Object create(java.util.Map<String, ?> attrs) { return null; }"
            + " public Object update(Object id, java.util.Map<String, ?> attrs) { return null; } }";
    Path postsClasses =
        compileFixture(
            tempDir.resolve("missing-posts-async"),
            mapOf("GistClient", postsClient, "Posts", syncOnlyPosts));
    List<String> postsOperations =
        List.of("posts.list", "posts.find", "posts.create", "posts.update");
    ParityChecker.DiscoveryResult missingPostsAsync =
        ParityChecker.discoverOperations(postsClasses, postsOperations);
    String missingPostsReport = missingPostsAsync.render();
    assertTrue(missingPostsReport.contains("posts.list"), missingPostsReport);
    assertTrue(missingPostsReport.contains("listAsync"), missingPostsReport);
    assertTrue(missingPostsReport.contains("posts.find"), missingPostsReport);
    assertTrue(missingPostsReport.contains("findAsync"), missingPostsReport);
    assertTrue(missingPostsReport.contains("posts.create"), missingPostsReport);
    assertTrue(missingPostsReport.contains("createAsync"), missingPostsReport);
    assertTrue(missingPostsReport.contains("posts.update"), missingPostsReport);
    assertTrue(missingPostsReport.contains("updateAsync"), missingPostsReport);

    String mismatchedPosts =
        "package com.getgist.api; public class Posts {"
            + " public Object list() { return null; }"
            + " public Object list(java.util.Map<String, ?> query) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> listAsync() {"
            + " return null; }"
            + " public Object find(Object id) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> findAsync() {"
            + " return null; }"
            + " public Object create(java.util.Map<String, ?> attrs) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> createAsync() {"
            + " return null; }"
            + " public Object update(Object id, java.util.Map<String, ?> attrs) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> updateAsync("
            + " Object id) { return null; } }";
    Path postsMismatchClasses =
        compileFixture(
            tempDir.resolve("mismatched-posts"),
            mapOf("GistClient", postsClient, "Posts", mismatchedPosts));
    ParityChecker.DiscoveryResult mismatchedPostsResult =
        ParityChecker.discoverOperations(postsMismatchClasses, postsOperations);
    String mismatchedPostsReport = mismatchedPostsResult.render();
    assertTrue(mismatchedPostsReport.contains("posts.list"), mismatchedPostsReport);
    assertTrue(mismatchedPostsReport.contains("posts.find"), mismatchedPostsReport);
    assertTrue(mismatchedPostsReport.contains("posts.create"), mismatchedPostsReport);
    assertTrue(mismatchedPostsReport.contains("posts.update"), mismatchedPostsReport);
    assertTrue(
        mismatchedPostsReport.contains("overload parity mismatch"),
        mismatchedPostsReport);

    String syncOnlyPublications =
        "package com.getgist.api; public class Posts {"
            + " public Object preview(Object id, java.util.Map<String, ?> attrs) { return null; }"
            + " public Object publish(Object id, java.util.Map<String, ?> attrs) { return null; }"
            + " public Object unpublish(Object id, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public Object statusPreview(Object id, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public Object changeStatus(Object id, java.util.Map<String, ?> attrs) {"
            + " return null; } }";
    Path publicationClasses =
        compileFixture(
            tempDir.resolve("missing-publication-async"),
            mapOf("GistClient", postsClient, "Posts", syncOnlyPublications));
    List<String> publicationOperations =
        List.of(
            "posts.preview",
            "posts.publish",
            "posts.unpublish",
            "posts.status_preview",
            "posts.change_status");
    ParityChecker.DiscoveryResult missingPublicationAsync =
        ParityChecker.discoverOperations(publicationClasses, publicationOperations);
    String missingPublicationReport = missingPublicationAsync.render();
    assertTrue(missingPublicationReport.contains("posts.preview"), missingPublicationReport);
    assertTrue(missingPublicationReport.contains("previewAsync"), missingPublicationReport);
    assertTrue(missingPublicationReport.contains("posts.publish"), missingPublicationReport);
    assertTrue(missingPublicationReport.contains("publishAsync"), missingPublicationReport);
    assertTrue(missingPublicationReport.contains("posts.unpublish"), missingPublicationReport);
    assertTrue(missingPublicationReport.contains("unpublishAsync"), missingPublicationReport);
    assertTrue(
        missingPublicationReport.contains("posts.status_preview"), missingPublicationReport);
    assertTrue(missingPublicationReport.contains("statusPreviewAsync"), missingPublicationReport);
    assertTrue(missingPublicationReport.contains("posts.change_status"), missingPublicationReport);
    assertTrue(missingPublicationReport.contains("changeStatusAsync"), missingPublicationReport);

    String mismatchedAsync =
        " public java.util.concurrent.CompletableFuture<Object> previewAsync("
            + " Object id) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> publishAsync("
            + " Object id) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> unpublishAsync("
            + " Object id) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> statusPreviewAsync("
            + " Object id) { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> changeStatusAsync("
            + " Object id) { return null; }";
    String mismatchedPublications =
        "package com.getgist.api; public class Posts {"
            + " public Object preview(Object id, java.util.Map<String, ?> attrs) { return null; }"
            + " public Object publish(Object id, java.util.Map<String, ?> attrs) { return null; }"
            + " public Object unpublish(Object id, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public Object statusPreview(Object id, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public Object changeStatus(Object id, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + mismatchedAsync
            + " }";
    Path publicationMismatchClasses =
        compileFixture(
            tempDir.resolve("mismatched-publications"),
            mapOf("GistClient", postsClient, "Posts", mismatchedPublications));
    ParityChecker.DiscoveryResult mismatchedPublicationsResult =
        ParityChecker.discoverOperations(publicationMismatchClasses, publicationOperations);
    String mismatchedPublicationsReport = mismatchedPublicationsResult.render();
    for (String operation : publicationOperations) {
      assertTrue(mismatchedPublicationsReport.contains(operation), mismatchedPublicationsReport);
    }
    assertTrue(
        mismatchedPublicationsReport.contains("overload parity mismatch"),
        mismatchedPublicationsReport);

    String newsItemsClient =
        "package com.getgist.api; public class GistClient {"
            + " public NewsItems newsItems() { return null; } }";
    String syncOnlyShippingPreview =
        "package com.getgist.api; public class NewsItems {"
            + " public Object shippingPreview(Object newsCenterId, java.util.Map<String, ?> attrs) {"
            + " return null; } }";
    Path shippingPreviewClasses =
        compileFixture(
            tempDir.resolve("missing-shipping-preview-async"),
            mapOf("GistClient", newsItemsClient, "NewsItems", syncOnlyShippingPreview));
    ParityChecker.DiscoveryResult missingShippingPreviewAsync =
        ParityChecker.discoverOperations(
            shippingPreviewClasses, List.of("news_items.shipping_preview"));
    String missingShippingPreviewReport = missingShippingPreviewAsync.render();
    assertTrue(
        missingShippingPreviewReport.contains("news_items.shipping_preview"),
        missingShippingPreviewReport);
    assertTrue(
        missingShippingPreviewReport.contains("shippingPreviewAsync"),
        missingShippingPreviewReport);

    String mismatchedShippingPreview =
        "package com.getgist.api; public class NewsItems {"
            + " public Object shippingPreview(Object newsCenterId, java.util.Map<String, ?> attrs) {"
            + " return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> shippingPreviewAsync("
            + " Object newsCenterId) { return null; } }";
    Path shippingPreviewMismatchClasses =
        compileFixture(
            tempDir.resolve("mismatched-shipping-preview"),
            mapOf("GistClient", newsItemsClient, "NewsItems", mismatchedShippingPreview));
    ParityChecker.DiscoveryResult mismatchedShippingPreviewResult =
        ParityChecker.discoverOperations(
            shippingPreviewMismatchClasses, List.of("news_items.shipping_preview"));
    String mismatchedShippingPreviewReport = mismatchedShippingPreviewResult.render();
    assertTrue(
        mismatchedShippingPreviewReport.contains("news_items.shipping_preview"),
        mismatchedShippingPreviewReport);
    assertTrue(
        mismatchedShippingPreviewReport.contains("overload parity mismatch"),
        mismatchedShippingPreviewReport);
  }

  @Test
  void namespaceReaderMissingFailsForNestedOperation() throws Exception {
    String gistClient =
        "package com.getgist.api; public class GistClient {"
            + " public Ecommerce ecommerce() { return null; } }";
    String ecommerce =
        "package com.getgist.api; public class Ecommerce {"
            + " public EcommerceStores stores() { return null; } }";
    String stores =
        "package com.getgist.api; public class EcommerceStores {"
            + " public Object list() { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> listAsync() { return null; } }";
    Path validClasses =
        compileFixture(
            tempDir.resolve("namespace-valid"),
            mapOf("GistClient", gistClient, "Ecommerce", ecommerce, "EcommerceStores", stores));
    ParityChecker.DiscoveryResult valid =
        ParityChecker.discoverOperations(
            validClasses, Collections.singletonList("ecommerce.stores.list"));
    assertTrue(valid.errors.isEmpty(), String.join("\n", valid.errors));

    String missingReader = "package com.getgist.api; public class Ecommerce { }";
    Path missingReaderClasses =
        compileFixture(
            tempDir.resolve("namespace-missing"),
            mapOf(
                "GistClient",
                gistClient,
                "Ecommerce",
                missingReader,
                "EcommerceStores",
                stores));
    ParityChecker.DiscoveryResult missing =
        ParityChecker.discoverOperations(
            missingReaderClasses, Collections.singletonList("ecommerce.stores.list"));
    assertTrue(missing.render().contains("ecommerce.stores.list"), missing.render());
    assertTrue(missing.render().contains("stores"), missing.render());
  }

  @Test
  void helpersRemainAllowedInReverseInventory() throws Exception {
    String gistClient =
        "package com.getgist.api; public class GistClient {"
            + " public static Builder builder() { return null; }"
            + " public static final class Builder { public GistClient build() { return null; } }"
            + " public String baseUrl() { return \"https://api.getgist.com\"; }"
            + " public void close() {}"
            + " public String toString() { return \"client\"; }"
            + " public Contacts contacts() { return null; } }";
    String contacts =
        "package com.getgist.api; public class Contacts {"
            + " public Object list() { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> listAsync() { return null; }"
            + " public String toString() { return \"contacts\"; } }";
    Path classes =
        compileFixture(
            tempDir.resolve("helpers"),
            mapOf("GistClient", gistClient, "Contacts", contacts));
    ParityChecker.DiscoveryResult result =
        ParityChecker.discoverOperations(classes, Collections.singletonList("contacts.list"));
    assertTrue(result.errors.isEmpty(), String.join("\n", result.errors));
  }

  @Test
  void extraPublicOperationsFailReverseInventoryIncludingAsyncAndSync() throws Exception {
    String gistClient =
        "package com.getgist.api; public class GistClient {"
            + " public Contacts contacts() { return null; } }";
    String contactsWithExtras =
        "package com.getgist.api; public class Contacts {"
            + " public Object list() { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> listAsync() { return null; }"
            + " public Object extra() { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> extraAsync() { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> backgroundAsync() { return null; } }";
    Path classes =
        compileFixture(
            tempDir.resolve("extra-operations"),
            mapOf("GistClient", gistClient, "Contacts", contactsWithExtras));
    ParityChecker.DiscoveryResult result =
        ParityChecker.discoverOperations(classes, Collections.singletonList("contacts.list"));
    assertFalse(result.errors.isEmpty(), result.render());
    String errors = result.render();
    assertTrue(errors.contains("unexpected operation: contacts.extra"), errors);
    assertTrue(errors.contains("unexpected operation: contacts.background"), errors);

    String syncOnlyContacts =
        "package com.getgist.api; public class Contacts {"
            + " public Object list() { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> listAsync() { return null; }"
            + " public Object onlySync() { return null; } }";
    Path syncOnlyClasses =
        compileFixture(
            tempDir.resolve("extra-sync-operation"),
            mapOf("GistClient", gistClient, "Contacts", syncOnlyContacts));
    ParityChecker.DiscoveryResult syncOnly =
        ParityChecker.discoverOperations(
            syncOnlyClasses, Collections.singletonList("contacts.list"));
    assertTrue(
        syncOnly.render().contains("unexpected operation: contacts.only_sync"), syncOnly.render());
  }

  @Test
  void extraResourceReaderFailsReverseInventoryEvenWithoutOperations() throws Exception {
    String gistClient =
        "package com.getgist.api; public class GistClient {"
            + " public Contacts contacts() { return null; }"
            + " public Extra extra() { return null; } }";
    String contacts =
        "package com.getgist.api; public class Contacts {"
            + " public Object list() { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> listAsync() { return null; } }";
    String extra = "package com.getgist.api; public final class Extra { }";
    Path classes =
        compileFixture(
            tempDir.resolve("extra-reader"),
            mapOf("GistClient", gistClient, "Contacts", contacts, "Extra", extra));
    ParityChecker.DiscoveryResult result =
        ParityChecker.discoverOperations(classes, Collections.singletonList("contacts.list"));
    assertFalse(result.errors.isEmpty(), result.render());
    assertTrue(result.render().contains("unexpected resource reader"), result.render());
    assertTrue(result.render().contains("GistClient.extra()"), result.render());
  }

  @Test
  void extraEcommerceReadersAndOperationsFailReverseInventory() throws Exception {
    String gistClient =
        "package com.getgist.api; public class GistClient {"
            + " public Ecommerce ecommerce() { return null; } }";
    String ecommerce =
        "package com.getgist.api; public class Ecommerce {"
            + " public EcommerceStores stores() { return null; }"
            + " public EcommerceDiscounts discounts() { return null; }"
            + " public String toString() { return \"ecommerce\"; } }";
    String stores =
        "package com.getgist.api; public class EcommerceStores {"
            + " public Object list() { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> listAsync() { return null; }"
            + " public Object refund() { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> refundAsync() { return null; } }";
    String discounts =
        "package com.getgist.api; public class EcommerceDiscounts {"
            + " public Object list() { return null; }"
            + " public java.util.concurrent.CompletableFuture<Object> listAsync() { return null; } }";
    Path classes =
        compileFixture(
            tempDir.resolve("extra-ecommerce"),
            mapOf(
                "GistClient", gistClient,
                "Ecommerce", ecommerce,
                "EcommerceStores", stores,
                "EcommerceDiscounts", discounts));
    ParityChecker.DiscoveryResult result =
        ParityChecker.discoverOperations(
            classes, Collections.singletonList("ecommerce.stores.list"));
    assertFalse(result.errors.isEmpty(), result.render());
    String errors = result.render();
    assertTrue(errors.contains("unexpected resource reader"), errors);
    assertTrue(errors.contains("Ecommerce.discounts()"), errors);
    assertTrue(errors.contains("unexpected operation: ecommerce.discounts.list"), errors);
    assertTrue(errors.contains("unexpected operation: ecommerce.stores.refund"), errors);
  }

  @Test
  void multipleOperationsMappedToSameCanonicalTestFail() throws Exception {
    ObjectNode manifest = loadManifestNode();
    String sharedReference =
        ((ArrayNode) ((ObjectNode) manifest.get("operation_tests")).get("contacts.list"))
            .get(0).asText();
    ((ObjectNode) manifest.get("operation_tests"))
        .putArray("contacts.find")
        .add(sharedReference);
    Path manifestPath = tempDir.resolve("duplicate-operation-test-manifest.json");
    Path executedPath = tempDir.resolve("duplicate-operation-test-executed.json");
    writeJson(manifestPath, manifest);
    writeJson(executedPath, validExecuted(manifest));

    ParityChecker.Result result =
        ParityChecker.check(
            projectRoot(),
            projectRoot().resolve("target").resolve("classes"),
            manifestPath,
            executedPath,
            null);
    assertFalse(result.ok, result.render());
    String errors = result.render();
    assertTrue(errors.contains("duplicate operation test mapping"), errors);
    assertTrue(errors.contains("contacts.list"), errors);
    assertTrue(errors.contains("contacts.find"), errors);
  }

  @Test
  void duplicateJsonKeysFailInManifestAndExecutedReport() throws Exception {
    ObjectNode manifest = loadManifestNode();
    String duplicateKeyManifest =
        "{\n"
            + "  \"contract_sha256\": \"abc\",\n"
            + "  \"contract_sha256\": \"def\",\n"
            + "  \"operations\": [],\n"
            + "  \"cases\": [],\n"
            + "  \"operation_tests\": {}\n"
            + "}\n";
    Path manifestPath = tempDir.resolve("duplicate-key-manifest.json");
    Files.write(manifestPath, duplicateKeyManifest.getBytes(StandardCharsets.UTF_8));
    Path validExecutedPath = tempDir.resolve("duplicate-key-manifest-executed.json");
    writeJson(validExecutedPath, validExecuted(manifest));
    ParityChecker.Result manifestResult =
        ParityChecker.check(
            projectRoot(),
            projectRoot().resolve("target").resolve("classes"),
            manifestPath,
            validExecutedPath,
            null);
    assertFalse(manifestResult.ok, manifestResult.render());
    assertTrue(
        manifestResult.render().contains("duplicate object key \"contract_sha256\""),
        manifestResult.render());

    String executedText = MAPPER.writeValueAsString(validExecuted(manifest));
    String duplicateKeyExecuted =
        executedText.replaceFirst(
            "\"status\":\"SUCCESSFUL\"",
            "\"status\":\"SUCCESSFUL\",\"status\":\"SUCCESSFUL\"");
    assertTrue(duplicateKeyExecuted.length() > executedText.length());
    Path executedPath = tempDir.resolve("duplicate-key-executed.json");
    Files.write(executedPath, duplicateKeyExecuted.getBytes(StandardCharsets.UTF_8));
    ParityChecker.Result executedResult =
        ParityChecker.check(
            projectRoot(),
            projectRoot().resolve("target").resolve("classes"),
            projectRoot().resolve("scripts").resolve("parity-manifest.json"),
            executedPath,
            null);
    assertFalse(executedResult.ok, executedResult.render());
    assertTrue(
        executedResult.render().contains("duplicate object key \"status\""),
        executedResult.render());
  }

  private static void assertOperation(
      ParityChecker.DiscoveryResult discovery,
      String operation,
      String className,
      String syncName,
      int overloadCount) {
    ParityChecker.OperationInfo info = discovery.operations.get(operation);
    assertNotNull(info, "missing discovered operation " + operation);
    assertEquals(className, info.className, operation);
    assertEquals(syncName, info.syncName, operation);
    assertEquals(syncName + "Async", info.asyncName, operation);
    assertEquals(overloadCount, info.overloadCount, operation);
  }

  private static Path projectRoot() {
    String basedir = System.getProperty("basedir");
    if (basedir != null && !basedir.trim().isEmpty()) {
      Path path = Paths.get(basedir).toAbsolutePath().normalize();
      if (Files.isDirectory(path.resolve("scripts"))) {
        return path;
      }
    }
    Path current = Paths.get("").toAbsolutePath().normalize();
    if (Files.isDirectory(current.resolve("scripts"))) {
      return current;
    }
    throw new IllegalStateException("cannot locate Java SDK project root");
  }

  private static ObjectNode loadManifestNode() throws IOException {
    return (ObjectNode)
        MAPPER.readTree(projectRoot().resolve("scripts").resolve("parity-manifest.json").toFile());
  }

  private static void writeJson(Path path, JsonNode node) throws IOException {
    Files.write(path, MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(node));
  }

  private static ObjectNode validExecuted(ObjectNode manifest) {
    ObjectNode root = MAPPER.createObjectNode();
    ObjectNode cases = root.putObject("cases");
    ArrayNode tests = root.putArray("tests");

    Set<String> references = new TreeSet<>();
    Iterator<JsonNode> mapped = manifest.get("operation_tests").elements();
    while (mapped.hasNext()) {
      JsonNode refs = mapped.next();
      for (JsonNode reference : refs) {
        references.add(reference.asText());
      }
    }
    for (String reference : references) {
      String[] parts = reference.split("::", 2);
      String simpleClass = parts[0];
      String className = simpleClass.contains(".")
          ? simpleClass
          : "com.getgist.api." + simpleClass;
      String method = parts[1].endsWith("()")
          ? parts[1].substring(0, parts[1].length() - 2)
          : parts[1];
      addTest(tests, className, method, "SUCCESSFUL", Collections.emptyList());
    }

    for (JsonNode caseNode : manifest.get("cases")) {
      String caseId = caseNode.asText();
      String method = "case_" + caseId.replace('-', '_');
      addTest(
          tests,
          "com.getgist.api.ContractCaseTest",
          method,
          "SUCCESSFUL",
          Collections.singletonList(caseId));
      cases.putArray(caseId).add(method + "()");
    }
    return root;
  }

  private static void addTest(
      ArrayNode tests,
      String className,
      String methodName,
      String status,
      List<String> tags) {
    ObjectNode test = tests.addObject();
    test.put(
        "id",
        "[engine:junit-jupiter]/[class:" + className + "]/[method:" + methodName + "()]");
    test.put("name", methodName + "()");
    test.put("status", status);
    ArrayNode tagArray = test.putArray("tags");
    for (String tag : tags) {
      tagArray.add(tag);
    }
  }

  private static String contractMarkdown(ObjectNode manifest) {
    StringBuilder builder = new StringBuilder();
    builder.append("# Synthetic contract\n\n## Operation inventory\n\n");
    builder.append("| Operation | Verb |\n| --- | --- |\n");
    for (JsonNode operation : manifest.get("operations")) {
      builder.append("| ").append(operation.asText()).append(" | GET |\n");
    }
    builder.append("\n## Named behavioural cases\n\n");
    builder.append("| Case ID | Behaviour |\n| --- | --- |\n");
    for (JsonNode caseNode : manifest.get("cases")) {
      builder.append("| ").append(caseNode.asText()).append(" | synthetic |\n");
    }
    return builder.toString();
  }

  private static Map<String, String> mapOf(String... entries) {
    Map<String, String> result = new LinkedHashMap<>();
    for (int i = 0; i < entries.length; i += 2) {
      result.put(entries[i], entries[i + 1]);
    }
    return result;
  }

  private static Path compileFixture(Path directory, Map<String, String> sources)
      throws Exception {
    Path sourceRoot = directory.resolve("src");
    Path classes = directory.resolve("classes");
    Files.createDirectories(classes);
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertNotNull(compiler, "tests require a JDK with javac");
    List<String> arguments = new ArrayList<>();
    arguments.add("-d");
    arguments.add(classes.toString());
    for (Map.Entry<String, String> entry : sources.entrySet()) {
      Path source = sourceRoot.resolve("com/getgist/api").resolve(entry.getKey() + ".java");
      Files.createDirectories(source.getParent());
      Files.write(source, entry.getValue().getBytes(StandardCharsets.UTF_8));
      arguments.add(source.toString());
    }
    int exit = compiler.run(null, null, null, arguments.toArray(new String[0]));
    assertEquals(0, exit, "fixture compilation failed");
    return classes;
  }
}
