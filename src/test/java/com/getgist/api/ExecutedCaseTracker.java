package com.getgist.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.TestWatcher;

/**
 * JUnit Jupiter watcher that maps successful contract-case tags to executed test records in
 * target/executed-cases.json. Failed, skipped and aborted tests never add case coverage.
 */
public final class ExecutedCaseTracker implements TestWatcher {
  private static final Pattern CASE_ID = Pattern.compile("^(CORE|RES)-\\d{3}$");
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final Map<String, Set<String>> CASES = new TreeMap<>();
  private static final List<Map<String, Object>> TESTS = new ArrayList<>();

  private static synchronized void record(
      ExtensionContext context, String status, boolean includeCases) {
    List<String> tags = new ArrayList<>();
    Set<String> matched = new TreeSet<>();
    for (String tag : context.getTags()) {
      if (CASE_ID.matcher(tag).matches()) {
        tags.add(tag);
        matched.add(tag);
      }
    }
    Collections.sort(tags);
    Map<String, Object> record = new LinkedHashMap<>();
    record.put("id", context.getUniqueId());
    record.put("name", context.getDisplayName());
    record.put("status", status);
    record.put("tags", tags);
    TESTS.add(record);
    if (includeCases) {
      for (String caseId : matched) {
        CASES.computeIfAbsent(caseId, ignored -> new LinkedHashSet<>())
            .add(context.getDisplayName());
      }
    }
    write();
  }

  private static void write() {
    Path target = Paths.get("target", "executed-cases.json");
    try {
      Files.createDirectories(target.getParent());
      ObjectNode root = MAPPER.createObjectNode();
      ObjectNode caseMap = root.putObject("cases");
      for (Map.Entry<String, Set<String>> entry : CASES.entrySet()) {
        ArrayNode names = caseMap.putArray(entry.getKey());
        List<String> sorted = new ArrayList<>(entry.getValue());
        Collections.sort(sorted);
        for (String name : sorted) {
          names.add(name);
        }
      }
      ArrayNode testArray = root.putArray("tests");
      for (Map<String, Object> record : TESTS) {
        ObjectNode item = testArray.addObject();
        item.put("id", String.valueOf(record.get("id")));
        item.put("name", String.valueOf(record.get("name")));
        item.put("status", String.valueOf(record.get("status")));
        ArrayNode tagArray = item.putArray("tags");
        @SuppressWarnings("unchecked")
        List<String> tags = (List<String>) record.get("tags");
        for (String tag : tags) {
          tagArray.add(tag);
        }
      }
      Path temp = target.resolveSibling("executed-cases.json.tmp");
      MAPPER.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), root);
      Files.move(temp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    } catch (IOException e) {
      throw new IllegalStateException("Unable to write " + target, e);
    }
  }

  @Override
  public void testSuccessful(ExtensionContext context) {
    record(context, "SUCCESSFUL", true);
  }

  @Override
  public void testFailed(ExtensionContext context, Throwable cause) {
    record(context, "FAILED", false);
  }

  @Override
  public void testAborted(ExtensionContext context, Throwable cause) {
    record(context, "ABORTED", false);
  }

  @Override
  public void testDisabled(ExtensionContext context, java.util.Optional<String> reason) {
    record(context, "SKIPPED", false);
  }
}
