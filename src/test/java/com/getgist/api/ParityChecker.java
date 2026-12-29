package com.getgist.api;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Test-only parity checker for the Java SDK. Reads the pinned manifest, the contract when given,
 * the compiled SDK classes and target/executed-cases.json produced by ExecutedCaseTracker.
 */
final class ParityChecker {
  static final int OPERATION_COUNT = 189;
  static final int CASE_COUNT = 560;
  private static final List<CaseSlice> CASE_SLICES = Collections.unmodifiableList(Arrays.asList(
      new CaseSlice("CORE", 1, 132),
      new CaseSlice("RES", 1, 310),
      new CaseSlice("RES", 311, 320),
      new CaseSlice("RES", 321, 328),
      new CaseSlice("RES", 329, 338),
      new CaseSlice("RES", 339, 340),
      new CaseSlice("RES", 341, 346),
      new CaseSlice("RES", 347, 354),
      new CaseSlice("RES", 355, 362),
      new CaseSlice("RES", 363, 374),
      new CaseSlice("RES", 375, 380),
      new CaseSlice("RES", 381, 388),
      new CaseSlice("RES", 389, 396),
      new CaseSlice("RES", 397, 400),
      new CaseSlice("RES", 401, 408),
      new CaseSlice("RES", 409, 416),
      new CaseSlice("RES", 417, 426),
      new CaseSlice("RES", 427, 428)));
  private static final String GIST_CLIENT = "com/getgist/api/GistClient";
  private static final String ECOMMERCE = "com/getgist/api/Ecommerce";
  private static final String RESOURCE = "com/getgist/api/Resource";
  private static final String SDK_PACKAGE = "com/getgist/api/";
  private static final Set<String> OBJECT_HELPERS =
      new HashSet<>(Arrays.asList("toString", "hashCode", "equals"));
  private static final Set<String> CLIENT_HELPERS =
      new HashSet<>(Arrays.asList("builder", "baseUrl", "close", "toString", "hashCode", "equals"));
  private static final String COMPLETABLE_FUTURE =
      "Ljava/util/concurrent/CompletableFuture;";
  private static final Pattern CASE_ID = Pattern.compile("^(?:CORE|RES)-\\d{3}$");
  private static final Pattern OPERATION =
      Pattern.compile("^[a-z][a-z0-9_]*(?:\\.[a-z][a-z0-9_]*)+$");
  private static final Pattern CLASS_IN_ID = Pattern.compile("\\[class:([^\\]]+)\\]");
  private static final Pattern METHOD_IN_ID = Pattern.compile("\\[method:([^\\(\\[]+)");

  private ParityChecker() {
  }

  public static void main(String[] args) {
    if (args.length < 1 || args.length > 2) {
      System.err.println("usage: scripts/parity [path-to-contract.md]");
      System.exit(2);
    }
    Path root = Paths.get(args[0]).toAbsolutePath().normalize();
    Path contract = args.length == 2 ? Paths.get(args[1]) : null;
    Result result = checkProject(root, contract);
    if (result.ok) {
      System.out.print(result.render());
    } else {
      System.err.print(result.render());
      System.exit(1);
    }
  }

  static Result checkProject(Path root, Path contractPath) {
    return check(
        root,
        root.resolve("target").resolve("classes"),
        root.resolve("scripts").resolve("parity-manifest.json"),
        root.resolve("target").resolve("executed-cases.json"),
        contractPath);
  }

  static Result check(
      Path root,
      Path classesDir,
      Path manifestPath,
      Path executedPath,
      Path contractPath) {
    LinkedHashSet<String> errors = new LinkedHashSet<>();
    Manifest manifest = null;
    try {
      manifest = Manifest.load(manifestPath);
      errors.addAll(validateManifestCompleteness(manifest));
    } catch (ParityException e) {
      errors.add(e.getMessage());
    }

    if (contractPath != null) {
      try {
        Contract contract = Contract.load(contractPath);
        if (manifest != null) {
          errors.addAll(compareContract(manifest, contract));
        }
      } catch (ParityException e) {
        errors.add(e.getMessage());
      }
    }

    DiscoveryResult discovery = new DiscoveryResult();
    ExecutedReport executed = null;
    if (manifest != null) {
      discovery = discoverOperations(classesDir, manifest.operations);
      errors.addAll(discovery.errors);
      try {
        executed = ExecutedReport.load(executedPath);
        errors.addAll(analyzeExecuted(manifest, executed));
      } catch (ParityException e) {
        errors.add("cannot read executed cases report " + executedPath + ": " + e.getMessage());
      }
    }

    Result result = new Result();
    result.ok = errors.isEmpty();
    result.errors = new ArrayList<>(errors);
    result.manifest = manifest;
    result.discovery = discovery;
    result.executed = executed;
    return result;
  }

  static List<String> expectedCases() {
    List<String> expected = new ArrayList<>(CASE_COUNT);
    for (CaseSlice slice : CASE_SLICES) {
      for (int i = slice.first; i <= slice.last; i++) {
        expected.add(String.format("%s-%03d", slice.prefix, i));
      }
    }
    return expected;
  }

  private static String describeCaseSlices() {
    List<String> parts = new ArrayList<>();
    for (CaseSlice slice : CASE_SLICES) {
      parts.add(String.format(
          "%s-%03d..%s-%03d", slice.prefix, slice.first, slice.prefix, slice.last));
    }
    return String.join(" then ", parts);
  }

  private static List<String> validateManifestCompleteness(Manifest manifest) {
    List<String> errors = new ArrayList<>();
    if (manifest.operations.size() != OPERATION_COUNT) {
      errors.add(
          "invalid manifest: expected " + OPERATION_COUNT + " operations, found "
              + manifest.operations.size());
    }
    if (manifest.cases.size() != CASE_COUNT) {
      errors.add(
          "invalid manifest: expected " + CASE_COUNT + " cases, found " + manifest.cases.size());
    }
    List<String> expected = expectedCases();
    Set<String> expectedSet = new LinkedHashSet<>(expected);
    Set<String> actualSet = new LinkedHashSet<>(manifest.cases);
    List<String> missing = new ArrayList<>();
    for (String caseId : expected) {
      if (!actualSet.contains(caseId)) {
        missing.add(caseId);
      }
    }
    List<String> extra = new ArrayList<>();
    for (String caseId : manifest.cases) {
      if (!expectedSet.contains(caseId)) {
        extra.add(caseId);
      }
    }
    if (!missing.isEmpty()) {
      errors.add("invalid manifest: missing cases: " + String.join(", ", missing));
    }
    if (!extra.isEmpty()) {
      errors.add("invalid manifest: unexpected cases: " + String.join(", ", extra));
    }
    if (missing.isEmpty() && extra.isEmpty() && !manifest.cases.equals(expected)) {
      errors.add("invalid manifest: case order differs from " + describeCaseSlices());
    }
    return errors;
  }

  private static final class CaseSlice {
    final String prefix;
    final int first;
    final int last;

    CaseSlice(String prefix, int first, int last) {
      this.prefix = prefix;
      this.first = first;
      this.last = last;
    }
  }

  static List<String> compareContract(Manifest manifest, Contract contract) {
    List<String> errors = new ArrayList<>();
    Set<String> contractOps = new LinkedHashSet<>(contract.operations);
    Set<String> manifestOps = new LinkedHashSet<>(manifest.operations);
    List<String> missingOps = new ArrayList<>();
    for (String op : contract.operations) {
      if (!manifestOps.contains(op)) {
        missingOps.add(op);
      }
    }
    List<String> staleOps = new ArrayList<>();
    for (String op : manifest.operations) {
      if (!contractOps.contains(op)) {
        staleOps.add(op);
      }
    }
    if (!missingOps.isEmpty()) {
      errors.add("contract drift: operations missing from manifest: " + String.join(", ", missingOps));
    }
    if (!staleOps.isEmpty()) {
      errors.add(
          "contract drift: stale manifest operations not in contract: " + String.join(", ", staleOps));
    }
    if (missingOps.isEmpty() && staleOps.isEmpty() && !manifest.operations.equals(contract.operations)) {
      errors.add("contract drift: operation order differs from manifest");
    }

    Set<String> contractCases = new LinkedHashSet<>(contract.cases);
    Set<String> manifestCases = new LinkedHashSet<>(manifest.cases);
    List<String> missingCases = new ArrayList<>();
    for (String caseId : contract.cases) {
      if (!manifestCases.contains(caseId)) {
        missingCases.add(caseId);
      }
    }
    List<String> staleCases = new ArrayList<>();
    for (String caseId : manifest.cases) {
      if (!contractCases.contains(caseId)) {
        staleCases.add(caseId);
      }
    }
    if (!missingCases.isEmpty()) {
      errors.add("contract drift: cases missing from manifest: " + String.join(", ", missingCases));
    }
    if (!staleCases.isEmpty()) {
      errors.add(
          "contract drift: stale manifest case IDs not in contract: " + String.join(", ", staleCases));
    }
    if (missingCases.isEmpty() && staleCases.isEmpty() && !manifest.cases.equals(contract.cases)) {
      errors.add("contract drift: case order differs from manifest");
    }
    if (!manifest.contractSha256.equals(contract.sha256)) {
      errors.add(
          "contract drift: manifest contract_sha256 is stale; contract sha256 is "
              + contract.sha256 + ", manifest has " + manifest.contractSha256);
    }
    return errors;
  }

  static DiscoveryResult discoverOperations(Path classesDir, List<String> operations) {
    DiscoveryResult result = new DiscoveryResult();
    Map<String, ClassInfo> cache = new HashMap<>();
    for (String operation : operations) {
      List<String> problems = new ArrayList<>();
      try {
        OperationInfo info = inspectOperation(classesDir, operation, cache, problems);
        if (problems.isEmpty() && info != null) {
          result.operations.put(operation, info);
        } else {
          for (String problem : problems) {
            result.errors.add("operation " + operation + ": " + problem);
          }
        }
      } catch (ParityException e) {
        result.errors.add("operation " + operation + ": " + e.getMessage());
      }
    }
    try {
      validateReverseInventory(classesDir, operations, cache, result.errors);
    } catch (ParityException e) {
      result.errors.add("reverse inventory: " + e.getMessage());
    }
    return result;
  }

  private static void validateReverseInventory(
      Path classesDir,
      List<String> operations,
      Map<String, ClassInfo> cache,
      List<String> errors) {
    Set<String> expectedOperations = new LinkedHashSet<>(operations);
    Map<String, Set<String>> expectedReaders = new LinkedHashMap<>();
    for (String operation : operations) {
      if (!OPERATION.matcher(operation).matches()) {
        continue;
      }
      String[] parts = operation.split("\\.");
      if ("client".equals(parts[0])) {
        continue;
      }
      if ("ecommerce".equals(parts[0])) {
        if (parts.length != 3) {
          continue;
        }
        addExpectedReader(expectedReaders, GIST_CLIENT, camel(parts[0]));
        addExpectedReader(expectedReaders, ECOMMERCE, camel(parts[1]));
      } else if (parts.length == 2) {
        addExpectedReader(expectedReaders, GIST_CLIENT, camel(parts[0]));
      }
    }
    Set<String> namespaceTrail = new LinkedHashSet<>();
    reverseNamespace(
        classesDir,
        GIST_CLIENT,
        "",
        true,
        expectedOperations,
        expectedReaders,
        namespaceTrail,
        cache,
        errors);
  }

  private static void addExpectedReader(
      Map<String, Set<String>> expectedReaders, String ownerInternal, String methodName) {
    expectedReaders
        .computeIfAbsent(ownerInternal, ignored -> new LinkedHashSet<>())
        .add(methodName);
  }

  private static void reverseNamespace(
      Path classesDir,
      String ownerInternal,
      String prefix,
      boolean root,
      Set<String> expectedOperations,
      Map<String, Set<String>> expectedReaders,
      Set<String> namespaceTrail,
      Map<String, ClassInfo> cache,
      List<String> errors) {
    ClassInfo owner = loadClass(classesDir, ownerInternal, cache);
    if (owner == null) {
      return;
    }
    Map<String, Set<String>> operationMethods = new LinkedHashMap<>();
    for (MethodInfo method : publicMethodsInHierarchy(classesDir, ownerInternal, cache)) {
      Set<String> helpers = root ? CLIENT_HELPERS : OBJECT_HELPERS;
      if (helpers.contains(method.name)) {
        continue;
      }
      String targetInternal = null;
      if (!Modifier.isStatic(method.access) && parameterTypes(method.descriptor).isEmpty()) {
        targetInternal = readerTargetInternal(classesDir, method.descriptor, cache);
      }
      if (targetInternal != null) {
        String ownerDotted = dotted(ownerInternal);
        Set<String> expectedForOwner =
            expectedReaders.getOrDefault(ownerInternal, Collections.emptySet());
        if (!expectedForOwner.contains(method.name)) {
          errors.add(
              "unexpected resource reader: " + ownerDotted + "." + method.name + "() -> "
                  + dotted(targetInternal));
        }
        String nextPrefix =
            prefix.isEmpty()
                ? camelToSnake(method.name)
                : prefix + "." + camelToSnake(method.name);
        if (!isResourceSubclass(classesDir, targetInternal, cache)
            && isNamespace(classesDir, targetInternal, cache)) {
          if (!namespaceTrail.add(targetInternal)) {
            errors.add(
                "unexpected resource reader cycle: " + ownerDotted + "." + method.name
                    + "() -> " + dotted(targetInternal));
          } else {
            reverseNamespace(
                classesDir,
                targetInternal,
                nextPrefix,
                false,
                expectedOperations,
                expectedReaders,
                namespaceTrail,
                cache,
                errors);
            namespaceTrail.remove(targetInternal);
          }
        } else {
          reverseResource(classesDir, targetInternal, nextPrefix, expectedOperations, cache, errors);
        }
      } else if (root) {
        String base = stripAsync(method.name);
        operationMethods
            .computeIfAbsent(base, ignored -> new LinkedHashSet<>())
            .add(method.name);
      } else {
        errors.add(
            "unexpected public method on namespace " + dotted(ownerInternal) + ": " + method.name);
      }
    }
    if (root) {
      for (Map.Entry<String, Set<String>> entry : operationMethods.entrySet()) {
        String operation = "client." + camelToSnake(entry.getKey());
        if (!expectedOperations.contains(operation)) {
          errors.add(
              "unexpected operation: " + operation + " (public methods: "
                  + String.join(", ", entry.getValue()) + ")");
        }
      }
    }
  }

  private static void reverseResource(
      Path classesDir,
      String resourceInternal,
      String prefix,
      Set<String> expectedOperations,
      Map<String, ClassInfo> cache,
      List<String> errors) {
    if (loadClass(classesDir, resourceInternal, cache) == null) {
      return;
    }
    Map<String, Set<String>> operationMethods = new LinkedHashMap<>();
    for (MethodInfo method : publicMethodsInHierarchy(classesDir, resourceInternal, cache)) {
      if (OBJECT_HELPERS.contains(method.name)) {
        continue;
      }
      String base = stripAsync(method.name);
      operationMethods
          .computeIfAbsent(base, ignored -> new LinkedHashSet<>())
          .add(method.name);
    }
    for (Map.Entry<String, Set<String>> entry : operationMethods.entrySet()) {
      String operation = prefix + "." + camelToSnake(entry.getKey());
      if (!expectedOperations.contains(operation)) {
        errors.add(
            "unexpected operation: " + operation + " (public methods: "
                + String.join(", ", entry.getValue()) + ")");
      }
    }
  }

  private static List<MethodInfo> publicMethodsInHierarchy(
      Path classesDir, String internalName, Map<String, ClassInfo> cache) {
    List<MethodInfo> methods = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    String current = internalName;
    while (current != null && seen.add(current)) {
      ClassInfo info = loadClass(classesDir, current, cache);
      if (info == null) {
        break;
      }
      for (MethodInfo method : info.methods) {
        if (!Modifier.isPublic(method.access)) {
          continue;
        }
        if ((method.access & (0x1000 | 0x0040)) != 0) {
          continue;
        }
        if (method.name.startsWith("<")) {
          continue;
        }
        methods.add(method);
      }
      current = info.superName;
    }
    return methods;
  }

  private static String readerTargetInternal(
      Path classesDir, String descriptor, Map<String, ClassInfo> cache) {
    if (!parameterTypes(descriptor).isEmpty()) {
      return null;
    }
    String target = internalReturnType(descriptor);
    if (target == null || !target.startsWith(SDK_PACKAGE)) {
      return null;
    }
    if (loadClass(classesDir, target, cache) == null) {
      return null;
    }
    return target;
  }

  private static String internalReturnType(String descriptor) {
    String returned = returnType(descriptor);
    if (!returned.startsWith("L") || !returned.endsWith(";")) {
      return null;
    }
    return returned.substring(1, returned.length() - 1);
  }

  private static boolean isResourceSubclass(
      Path classesDir, String internalName, Map<String, ClassInfo> cache) {
    Set<String> seen = new HashSet<>();
    String current = internalName;
    while (current != null && seen.add(current)) {
      if (RESOURCE.equals(current)) {
        return true;
      }
      ClassInfo info = loadClass(classesDir, current, cache);
      if (info == null) {
        return false;
      }
      current = info.superName;
    }
    return false;
  }

  private static boolean isNamespace(
      Path classesDir, String internalName, Map<String, ClassInfo> cache) {
    if (isResourceSubclass(classesDir, internalName, cache)) {
      return false;
    }
    ClassInfo info = loadClass(classesDir, internalName, cache);
    if (info == null) {
      return false;
    }
    for (MethodInfo method : info.methods) {
      if (!Modifier.isPublic(method.access) || Modifier.isStatic(method.access)) {
        continue;
      }
      if ((method.access & (0x1000 | 0x0040)) != 0 || method.name.startsWith("<")) {
        continue;
      }
      if (!parameterTypes(method.descriptor).isEmpty()) {
        continue;
      }
      String target = internalReturnType(method.descriptor);
      if (target == null || target.equals(internalName)) {
        continue;
      }
      if (!target.startsWith(SDK_PACKAGE)) {
        continue;
      }
      if (loadClass(classesDir, target, cache) != null) {
        return true;
      }
    }
    return false;
  }

  private static String stripAsync(String methodName) {
    if (methodName.endsWith("Async") && methodName.length() > "Async".length()) {
      return methodName.substring(0, methodName.length() - "Async".length());
    }
    return methodName;
  }

  static String camelToSnake(String camel) {
    StringBuilder builder = new StringBuilder();
    for (int i = 0; i < camel.length(); i++) {
      char c = camel.charAt(i);
      if (Character.isUpperCase(c)) {
        if (builder.length() > 0) {
          builder.append('_');
        }
        builder.append(Character.toLowerCase(c));
      } else {
        builder.append(c);
      }
    }
    return builder.toString();
  }

  private static OperationInfo inspectOperation(
      Path classesDir,
      String operation,
      Map<String, ClassInfo> cache,
      List<String> problems) {
    if (!OPERATION.matcher(operation).matches()) {
      problems.add("malformed operation name");
      return null;
    }
    String[] parts = operation.split("\\.");
    String targetInternal;
    String methodName;
    List<String> readers = new ArrayList<>();
    if ("client".equals(parts[0])) {
      if (parts.length != 2) {
        problems.add("unsupported client operation shape");
        return null;
      }
      targetInternal = GIST_CLIENT;
      methodName = camel(parts[1]);
    } else if ("ecommerce".equals(parts[0])) {
      if (parts.length != 3) {
        problems.add("unsupported ecommerce operation shape");
        return null;
      }
      readers.add("ecommerce");
      readers.add(parts[1]);
      methodName = camel(parts[2]);
      targetInternal = GIST_CLIENT;
    } else {
      if (parts.length != 2) {
        problems.add("unsupported operation shape");
        return null;
      }
      readers.add(parts[0]);
      methodName = camel(parts[1]);
      targetInternal = GIST_CLIENT;
    }

    for (String reader : readers) {
      ClassInfo owner = loadClass(classesDir, targetInternal, cache);
      if (owner == null) {
        problems.add("missing class " + dotted(targetInternal));
        return null;
      }
      String readerName = camel(reader);
      List<MethodInfo> named = owner.publicMethodsNamed(readerName);
      MethodInfo zeroArg = null;
      for (MethodInfo method : named) {
        if (parameterTypes(method.descriptor).isEmpty()) {
          zeroArg = method;
          break;
        }
      }
      if (zeroArg == null) {
        if (named.isEmpty()) {
          problems.add(
              "missing namespace reader method " + dotted(targetInternal) + "." + readerName + "()");
        } else {
          problems.add(
              "missing zero-argument namespace reader method " + dotted(targetInternal) + "."
                  + readerName + "()");
        }
        return null;
      }
      if (Modifier.isStatic(zeroArg.access)) {
        problems.add(
            "namespace reader method " + dotted(targetInternal) + "." + readerName
                + "() must be an instance method");
        return null;
      }
      String returned = returnType(zeroArg.descriptor);
      if (!returned.startsWith("L") || !returned.endsWith(";")) {
        problems.add(
            "namespace reader method " + dotted(targetInternal) + "." + readerName
                + "() does not return a resource type");
        return null;
      }
      targetInternal = returned.substring(1, returned.length() - 1);
    }

    ClassInfo target = loadClass(classesDir, targetInternal, cache);
    if (target == null) {
      problems.add("missing class " + dotted(targetInternal));
      return null;
    }
    String className = dotted(targetInternal);
    String asyncName = methodName + "Async";
    List<MethodInfo> syncMethods = new ArrayList<>();
    List<MethodInfo> asyncMethods = new ArrayList<>();
    for (MethodInfo method : target.methods) {
      if (!Modifier.isPublic(method.access)) {
        continue;
      }
      if (method.name.equals(methodName)) {
        if (Modifier.isStatic(method.access)) {
          problems.add("public method " + className + "." + methodName + " is static");
        } else {
          syncMethods.add(method);
        }
      } else if (method.name.equals(asyncName)) {
        if (Modifier.isStatic(method.access)) {
          problems.add("public method " + className + "." + asyncName + " is static");
        } else {
          asyncMethods.add(method);
        }
      }
    }
    if (syncMethods.isEmpty()) {
      problems.add("missing sync method " + className + "." + methodName);
    }
    if (asyncMethods.isEmpty()) {
      problems.add("missing async method " + className + "." + asyncName);
    }

    Set<String> syncSignatures = new LinkedHashSet<>();
    for (MethodInfo method : syncMethods) {
      syncSignatures.add(parameterSignature(method.descriptor));
      if (COMPLETABLE_FUTURE.equals(returnType(method.descriptor))) {
        problems.add("sync method " + className + "." + methodName + " must not return CompletableFuture");
      }
    }
    Set<String> asyncSignatures = new LinkedHashSet<>();
    for (MethodInfo method : asyncMethods) {
      asyncSignatures.add(parameterSignature(method.descriptor));
      if (!COMPLETABLE_FUTURE.equals(returnType(method.descriptor))) {
        problems.add("async method " + className + "." + asyncName + " must return CompletableFuture");
      }
    }
    if (!syncMethods.isEmpty() && !asyncMethods.isEmpty()) {
      for (String signature : syncSignatures) {
        if (!asyncSignatures.contains(signature)) {
          problems.add(
              "overload parity mismatch: " + className + "." + methodName + signature
                  + " has no matching " + asyncName + " overload");
        }
      }
      for (String signature : asyncSignatures) {
        if (!syncSignatures.contains(signature)) {
          problems.add(
              "overload parity mismatch: " + className + "." + asyncName + signature
                  + " has no matching " + methodName + " overload");
        }
      }
    }
    if (!problems.isEmpty()) {
      return null;
    }
    return new OperationInfo(
        operation, className, methodName, asyncName, syncMethods.size(), syncSignatures);
  }

  private static ClassInfo loadClass(
      Path classesDir, String internalName, Map<String, ClassInfo> cache) {
    if (cache.containsKey(internalName)) {
      return cache.get(internalName);
    }
    Path file = classesDir.resolve(internalName + ".class");
    if (!Files.isRegularFile(file)) {
      cache.put(internalName, null);
      return null;
    }
    try {
      ClassInfo info = ClassFile.parse(file);
      cache.put(internalName, info);
      return info;
    } catch (IOException | ParityException e) {
      throw new ParityException("cannot read compiled class " + file + ": " + e.getMessage());
    }
  }

  private static List<String> analyzeExecuted(Manifest manifest, ExecutedReport report) {
    List<String> errors = new ArrayList<>();
    if (report.tests.isEmpty()) {
      errors.add("executed test report has no tests");
    }
    Set<String> manifestCases = new LinkedHashSet<>(manifest.cases);
    Set<String> successfulTaggedCases = new LinkedHashSet<>();
    for (TestRecord record : report.tests) {
      if (!"SUCCESSFUL".equals(record.status)) {
        String kind;
        if ("FAILED".equals(record.status)) {
          kind = "failed test";
        } else if ("SKIPPED".equals(record.status)) {
          kind = "skipped test";
        } else if ("ABORTED".equals(record.status)) {
          kind = "aborted test";
        } else {
          kind = "unknown test status " + record.status + ":";
        }
        errors.add(kind + ": " + record.display());
      }
      for (String tag : record.tags) {
        if (!manifestCases.contains(tag)) {
          errors.add("stale case mapping: " + tag + " on test " + record.display());
        } else if ("SUCCESSFUL".equals(record.status)) {
          successfulTaggedCases.add(tag);
        }
      }
    }

    for (String caseId : report.cases.keySet()) {
      if (!manifestCases.contains(caseId)) {
        errors.add("stale case mapping: " + caseId);
      }
    }
    for (String caseId : manifest.cases) {
      List<String> names = report.cases.get(caseId);
      if (names == null || names.isEmpty()) {
        errors.add("missing executed case: " + caseId);
      } else if (!successfulTaggedCases.contains(caseId)) {
        errors.add("stale case mapping: " + caseId + " has no successful tagged test");
      }
    }
    for (String caseId : successfulTaggedCases) {
      List<String> names = report.cases.get(caseId);
      if (names == null || names.isEmpty()) {
        errors.add("missing executed case mapping: " + caseId + " in cases map");
      }
    }

    Set<String> manifestOperations = new LinkedHashSet<>(manifest.operations);
    Map<String, String> canonicalTestOwners = new LinkedHashMap<>();
    for (String mappedOperation : manifest.operationTests.keySet()) {
      if (!manifestOperations.contains(mappedOperation)) {
        errors.add(
            "stale operation mapping: operation_tests maps unknown operation \""
                + mappedOperation + "\"");
      }
    }
    for (String operation : manifest.operations) {
      List<String> references = manifest.operationTests.get(operation);
      if (references == null || references.isEmpty()) {
        errors.add("untested operation mapping: " + operation + " has no mapped test");
        continue;
      }
      boolean covered = false;
      Set<String> seenReferences = new HashSet<>();
      for (String reference : references) {
        if (!seenReferences.add(reference)) {
          errors.add("duplicate operation test mapping: " + operation + " -> " + reference);
          continue;
        }
        List<TestRecord> matches = resolveReference(reference, report);
        if (matches.isEmpty()) {
          errors.add(
              "stale operation mapping: " + operation + " -> " + reference
                  + " (test not executed)");
          continue;
        }
        if (matches.size() > 1) {
          errors.add(
              "ambiguous operation mapping: " + operation + " -> " + reference
                  + " matches " + matches.size() + " executed tests");
          continue;
        }
        TestRecord record = matches.get(0);
        String existingOwner = canonicalTestOwners.get(record.id);
        if (existingOwner != null && !existingOwner.equals(operation)) {
          errors.add(
              "duplicate operation test mapping: " + existingOwner + " and " + operation
                  + " both map to canonical test " + record.display());
        } else if (existingOwner != null) {
          errors.add(
              "duplicate operation test mapping: " + operation + " maps canonical test "
                  + record.display() + " more than once");
        } else {
          canonicalTestOwners.put(record.id, operation);
        }
        if (!"SUCCESSFUL".equals(record.status)) {
          errors.add(
              "untested operation mapping: " + operation + " -> " + reference
                  + " (status " + record.status + ")");
          continue;
        }
        covered = true;
      }
      if (!covered) {
        errors.add("untested operation mapping: " + operation + " has no successful mapped test");
      }
    }
    return errors;
  }

  private static List<TestRecord> resolveReference(String reference, ExecutedReport report) {
    List<TestRecord> matches = new ArrayList<>();
    if (reference == null || reference.trim().isEmpty()) {
      return matches;
    }
    String trimmed = reference.trim();
    if (trimmed.startsWith("[")) {
      for (TestRecord record : report.tests) {
        if (record.id.equals(trimmed)) {
          matches.add(record);
        }
      }
      return matches;
    }
    int separator = trimmed.indexOf("::");
    if (separator < 0) {
      separator = trimmed.indexOf('#');
    }
    if (separator <= 0 || separator >= trimmed.length() - 1) {
      return matches;
    }
    String classPart = trimmed.substring(0, separator).trim();
    String methodPart = trimmed.substring(separator + (trimmed.charAt(separator) == ':' ? 2 : 1))
        .trim();
    if (methodPart.endsWith("()")) {
      methodPart = methodPart.substring(0, methodPart.length() - 2);
    }
    for (TestRecord record : report.tests) {
      boolean classMatches = record.className.equals(classPart)
          || record.simpleClass.equals(classPart)
          || record.className.endsWith("." + classPart);
      if (classMatches && record.methodName.equals(methodPart)) {
        matches.add(record);
      }
    }
    return matches;
  }

  static String camel(String snake) {
    String[] parts = snake.split("_");
    StringBuilder builder = new StringBuilder(parts[0]);
    for (int i = 1; i < parts.length; i++) {
      if (parts[i].isEmpty()) {
        continue;
      }
      builder.append(Character.toUpperCase(parts[i].charAt(0)));
      builder.append(parts[i], 1, parts[i].length());
    }
    return builder.toString();
  }

  static String dotted(String internalName) {
    return internalName.replace('/', '.');
  }

  static String parameterSignature(String descriptor) {
    int close = descriptor.indexOf(')');
    if (!descriptor.startsWith("(") || close < 0) {
      throw new ParityException("invalid method descriptor: " + descriptor);
    }
    return descriptor.substring(0, close + 1);
  }

  static String returnType(String descriptor) {
    int close = descriptor.indexOf(')');
    if (close < 0 || close + 1 >= descriptor.length()) {
      throw new ParityException("invalid method descriptor: " + descriptor);
    }
    return descriptor.substring(close + 1);
  }

  static List<String> parameterTypes(String descriptor) {
    int close = descriptor.indexOf(')');
    if (!descriptor.startsWith("(") || close < 0) {
      throw new ParityException("invalid method descriptor: " + descriptor);
    }
    List<String> types = new ArrayList<>();
    int index = 1;
    while (index < close) {
      int next = skipType(descriptor, index, close);
      types.add(descriptor.substring(index, next));
      index = next;
    }
    return types;
  }

  private static int skipType(String descriptor, int index, int limit) {
    if (index >= limit) {
      throw new ParityException("invalid method descriptor: " + descriptor);
    }
    char c = descriptor.charAt(index);
    if (c == '[') {
      return skipType(descriptor, index + 1, limit);
    }
    if (c == 'L') {
      int semicolon = descriptor.indexOf(';', index);
      if (semicolon < 0 || semicolon >= limit) {
        throw new ParityException("invalid method descriptor: " + descriptor);
      }
      return semicolon + 1;
    }
    if ("BCDFIJSZ".indexOf(c) >= 0) {
      return index + 1;
    }
    throw new ParityException("invalid method descriptor: " + descriptor);
  }

  static String sha256Hex(byte[] bytes) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
      StringBuilder builder = new StringBuilder(digest.length * 2);
      for (byte b : digest) {
        builder.append(Character.forDigit((b >>> 4) & 0xf, 16));
        builder.append(Character.forDigit(b & 0xf, 16));
      }
      return builder.toString();
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 unavailable", e);
    }
  }

  static List<String> readLines(Path path) {
    try {
      String text = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
      return Arrays.asList(text.split("\\r?\\n", -1));
    } catch (IOException e) {
      throw new ParityException("cannot read " + path + ": " + e.getMessage());
    }
  }

  static final class ParityException extends RuntimeException {
    ParityException(String message) {
      super(message);
    }
  }

  static final class Result {
    boolean ok;
    List<String> errors = Collections.emptyList();
    Manifest manifest;
    DiscoveryResult discovery = new DiscoveryResult();
    ExecutedReport executed;

    String render() {
      if (!ok) {
        StringBuilder builder = new StringBuilder("PARITY FAILED:\n");
        for (String error : errors) {
          builder.append("  - ").append(error).append('\n');
        }
        return builder.toString();
      }
      StringBuilder builder = new StringBuilder();
      builder.append("OPERATION PARITY\n");
      for (String operation : manifest.operations) {
        OperationInfo info = discovery.operations.get(operation);
        List<String> tests = manifest.operationTests.get(operation);
        builder.append(operation)
            .append(" | class=").append(info.className)
            .append(" | sync=").append(info.syncName)
            .append("(").append(info.overloadCount).append(" overload")
            .append(info.overloadCount == 1 ? "" : "s").append(")")
            .append(" | async=").append(info.asyncName)
            .append("(").append(info.overloadCount).append(" overload")
            .append(info.overloadCount == 1 ? "" : "s").append(")")
            .append(" | tests=").append(String.join(",", tests))
            .append('\n');
      }
      builder.append("CASE PARITY\n");
      for (String caseId : manifest.cases) {
        List<String> names = executed.cases.get(caseId);
        builder.append(caseId)
            .append(" | tests=").append(names == null ? "" : String.join(",", names))
            .append('\n');
      }
      builder.append("SUMMARY: operations=")
          .append(discovery.operations.size()).append("/").append(manifest.operations.size())
          .append(" sync, ")
          .append(discovery.operations.size()).append("/").append(manifest.operations.size())
          .append(" async; cases=")
          .append(countCoveredCases()).append("/").append(manifest.cases.size())
          .append("; executed_tests=").append(executed.tests.size())
          .append('\n');
      builder.append("PARITY OK\n");
      return builder.toString();
    }

    private int countCoveredCases() {
      int covered = 0;
      for (String caseId : manifest.cases) {
        List<String> names = executed.cases.get(caseId);
        if (names != null && !names.isEmpty()) {
          covered++;
        }
      }
      return covered;
    }
  }

  static final class DiscoveryResult {
    final Map<String, OperationInfo> operations = new LinkedHashMap<>();
    final List<String> errors = new ArrayList<>();

    String render() {
      return String.join("\n", errors);
    }
  }

  static final class OperationInfo {
    final String operation;
    final String className;
    final String syncName;
    final String asyncName;
    final int overloadCount;
    final Set<String> parameterSignatures;

    OperationInfo(
        String operation,
        String className,
        String syncName,
        String asyncName,
        int overloadCount,
        Set<String> parameterSignatures) {
      this.operation = operation;
      this.className = className;
      this.syncName = syncName;
      this.asyncName = asyncName;
      this.overloadCount = overloadCount;
      this.parameterSignatures = parameterSignatures;
    }
  }

  static final class Manifest {
    String contractSha256;
    List<String> operations;
    List<String> cases;
    Map<String, List<String>> operationTests;

    static Manifest load(Path path) {
      String text;
      try {
        text = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
      } catch (IOException e) {
        throw new ParityException("cannot read manifest " + path + ": " + e.getMessage());
      }
      Object parsed;
      try {
        parsed = Json.parse(text);
      } catch (ParityException e) {
        throw new ParityException("invalid JSON in manifest " + path + ": " + e.getMessage());
      }
      if (!(parsed instanceof Map)) {
        throw new ParityException("invalid manifest " + path + ": expected an object");
      }
      Map<?, ?> map = (Map<?, ?>) parsed;
      Object hash = map.get("contract_sha256");
      if (!(hash instanceof String)) {
        throw new ParityException("invalid manifest: contract_sha256 must be a string");
      }
      if (((String) hash).trim().isEmpty()) {
        throw new ParityException("invalid manifest: contract_sha256 must not be empty");
      }
      List<String> operations = parseStringList(map.get("operations"), "operations");
      rejectDuplicates(operations, "operations");
      List<String> cases = parseStringList(map.get("cases"), "cases");
      rejectDuplicates(cases, "cases");
      Map<String, List<String>> operationTests = new LinkedHashMap<>();
      Object mappings = map.get("operation_tests");
      if (mappings != null) {
        if (!(mappings instanceof Map)) {
          throw new ParityException("invalid manifest: operation_tests must be an object");
        }
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) mappings).entrySet()) {
          if (!(entry.getKey() instanceof String) || ((String) entry.getKey()).trim().isEmpty()) {
            throw new ParityException("invalid manifest: operation_tests keys must be non-empty strings");
          }
          String operation = (String) entry.getKey();
          List<String> references =
              parseStringList(entry.getValue(), "operation_tests[" + operation + "]");
          operationTests.put(operation, references);
        }
      }
      rejectDuplicateOperationTests(operationTests);
      Manifest manifest = new Manifest();
      manifest.contractSha256 = (String) hash;
      manifest.operations = operations;
      manifest.cases = cases;
      manifest.operationTests = operationTests;
      return manifest;
    }

    private static void rejectDuplicateOperationTests(
        Map<String, List<String>> operationTests) {
      Map<String, String> owners = new LinkedHashMap<>();
      for (Map.Entry<String, List<String>> entry : operationTests.entrySet()) {
        String operation = entry.getKey();
        for (String reference : entry.getValue()) {
          String canonical = canonicalTest(reference);
          String existing = owners.get(canonical);
          if (existing != null && !existing.equals(operation)) {
            throw new ParityException(
                "invalid manifest: duplicate operation test mapping: " + existing + " and "
                    + operation + " both map to canonical test " + canonical);
          }
          if (existing != null) {
            throw new ParityException(
                "invalid manifest: duplicate operation test mapping: " + operation
                    + " maps canonical test " + canonical + " more than once");
          }
          owners.put(canonical, operation);
        }
      }
    }

    private static String canonicalTest(String reference) {
      String trimmed = reference.trim();
      if (trimmed.startsWith("[")) {
        return trimmed;
      }
      int separator = trimmed.indexOf("::");
      int skip = 2;
      if (separator < 0) {
        separator = trimmed.indexOf('#');
        skip = 1;
      }
      if (separator <= 0 || separator >= trimmed.length() - skip) {
        return trimmed;
      }
      String classPart = trimmed.substring(0, separator).trim();
      String methodPart = trimmed.substring(separator + skip).trim();
      if (methodPart.endsWith("()")) {
        methodPart = methodPart.substring(0, methodPart.length() - 2);
      }
      int lastDot = classPart.lastIndexOf('.');
      String simpleClass = lastDot >= 0 ? classPart.substring(lastDot + 1) : classPart;
      return simpleClass + "::" + methodPart;
    }

    private static List<String> parseStringList(Object value, String label) {
      if (!(value instanceof List)) {
        throw new ParityException("invalid manifest: " + label + " must be an array of strings");
      }
      List<String> result = new ArrayList<>();
      for (Object item : (List<?>) value) {
        if (!(item instanceof String) || ((String) item).trim().isEmpty()) {
          throw new ParityException(
              "invalid manifest: " + label + " must contain only non-empty strings");
        }
        result.add((String) item);
      }
      return result;
    }

    private static void rejectDuplicates(List<String> values, String label) {
      Set<String> seen = new HashSet<>();
      List<String> duplicates = new ArrayList<>();
      for (String value : values) {
        if (!seen.add(value) && !duplicates.contains(value)) {
          duplicates.add(value);
        }
      }
      if (!duplicates.isEmpty()) {
        throw new ParityException(
            "invalid manifest: duplicate " + label + ": " + String.join(", ", duplicates));
      }
    }
  }

  static final class Contract {
    List<String> operations;
    List<String> cases;
    String sha256;

    static Contract load(Path path) {
      byte[] bytes;
      try {
        bytes = Files.readAllBytes(path);
      } catch (IOException e) {
        throw new ParityException("cannot read contract " + path + ": " + e.getMessage());
      }
      String text = new String(bytes, StandardCharsets.UTF_8);
      List<String> lines = Arrays.asList(text.split("\\r?\\n", -1));
      int operationStart = -1;
      for (int i = 0; i < lines.size(); i++) {
        if (lines.get(i).trim().equals("## Operation inventory")) {
          operationStart = i;
          break;
        }
      }
      if (operationStart < 0) {
        throw new ParityException("contract is missing the '## Operation inventory' section");
      }
      List<String> operations = new ArrayList<>();
      for (int i = operationStart + 1; i < lines.size(); i++) {
        String line = lines.get(i);
        if (line.startsWith("## ")) {
          break;
        }
        if (!line.startsWith("|")) {
          continue;
        }
        String first = firstCell(line);
        if (first.isEmpty() || first.equals("Operation") || onlyTableMarkup(first)) {
          continue;
        }
        if (!OPERATION.matcher(first).matches()) {
          continue;
        }
        operations.add(first);
      }
      if (operations.isEmpty()) {
        throw new ParityException("contract operation inventory has no entries");
      }
      List<String> duplicateOperations = duplicates(operations);
      if (!duplicateOperations.isEmpty()) {
        throw new ParityException(
            "duplicate contract operations: " + String.join(", ", duplicateOperations));
      }

      int casesStart = -1;
      for (int i = 0; i < lines.size(); i++) {
        if (lines.get(i).trim().equals("## Named behavioural cases")) {
          casesStart = i;
          break;
        }
      }
      if (casesStart < 0) {
        throw new ParityException("contract is missing the '## Named behavioural cases' section");
      }
      List<String> cases = new ArrayList<>();
      for (int i = casesStart + 1; i < lines.size(); i++) {
        String line = lines.get(i);
        if (line.startsWith("## ")) {
          String heading = line.substring(3).trim();
          if (heading.equals("Shared client cases") || heading.equals("Resource cases")) {
            continue;
          }
          break;
        }
        if (!line.startsWith("|")) {
          continue;
        }
        String first = firstCell(line);
        if (!first.startsWith("CORE-") && !first.startsWith("RES-")) {
          continue;
        }
        if (!CASE_ID.matcher(first).matches()) {
          throw new ParityException("invalid contract case ID: \"" + first + "\"");
        }
        cases.add(first);
      }
      if (cases.isEmpty()) {
        throw new ParityException("contract named behavioural cases have no entries");
      }
      List<String> duplicateCases = duplicates(cases);
      if (!duplicateCases.isEmpty()) {
        throw new ParityException(
            "duplicate contract cases: " + String.join(", ", duplicateCases));
      }
      Contract contract = new Contract();
      contract.operations = operations;
      contract.cases = cases;
      contract.sha256 = sha256Hex(bytes);
      return contract;
    }

    private static String firstCell(String line) {
      String[] cells = line.split("\\|", -1);
      return cells.length < 2 ? "" : cells[1].trim();
    }

    private static boolean onlyTableMarkup(String value) {
      for (int i = 0; i < value.length(); i++) {
        char c = value.charAt(i);
        if (c != '-' && c != ':' && c != ' ') {
          return false;
        }
      }
      return true;
    }

    private static List<String> duplicates(List<String> values) {
      Set<String> seen = new HashSet<>();
      List<String> duplicates = new ArrayList<>();
      for (String value : values) {
        if (!seen.add(value) && !duplicates.contains(value)) {
          duplicates.add(value);
        }
      }
      return duplicates;
    }
  }

  static final class ExecutedReport {
    final List<TestRecord> tests;
    final Map<String, List<String>> cases;

    private ExecutedReport(List<TestRecord> tests, Map<String, List<String>> cases) {
      this.tests = tests;
      this.cases = cases;
    }

    static ExecutedReport load(Path path) {
      String text;
      try {
        text = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
      } catch (IOException e) {
        throw new ParityException(
            "cannot read " + path + " (run the full test suite first): " + e.getMessage());
      }
      Object parsed;
      try {
        parsed = Json.parse(text);
      } catch (ParityException e) {
        throw new ParityException("invalid JSON: " + e.getMessage());
      }
      if (!(parsed instanceof Map)) {
        throw new ParityException("expected a JSON object");
      }
      Map<?, ?> root = (Map<?, ?>) parsed;
      Object testsValue = root.get("tests");
      if (!(testsValue instanceof List)) {
        throw new ParityException("tests must be an array");
      }
      List<TestRecord> tests = new ArrayList<>();
      for (Object item : (List<?>) testsValue) {
        if (!(item instanceof Map)) {
          throw new ParityException("every test entry must be an object");
        }
        Map<?, ?> test = (Map<?, ?>) item;
        String id = requireString(test, "id");
        String name = requireString(test, "name");
        String status = requireString(test, "status");
        Object rawTags = test.get("tags");
        if (!(rawTags instanceof List)) {
          throw new ParityException("test " + id + " tags must be an array");
        }
        List<String> tags = new ArrayList<>();
        for (Object tag : (List<?>) rawTags) {
          if (!(tag instanceof String)) {
            throw new ParityException("test " + id + " tags must contain strings");
          }
          tags.add((String) tag);
        }
        String className = matchOrNull(CLASS_IN_ID, id);
        if (className == null) {
          throw new ParityException("test id has no class: " + id);
        }
        String methodName = matchOrNull(METHOD_IN_ID, id);
        if (methodName == null) {
          methodName = name.endsWith("()") ? name.substring(0, name.length() - 2) : name;
        }
        int lastDot = className.lastIndexOf('.');
        String simpleClass = lastDot >= 0 ? className.substring(lastDot + 1) : className;
        tests.add(new TestRecord(id, name, className, simpleClass, methodName, status, tags));
      }

      Object casesValue = root.get("cases");
      if (!(casesValue instanceof Map)) {
        throw new ParityException("cases must be an object");
      }
      Map<String, List<String>> cases = new LinkedHashMap<>();
      for (Map.Entry<?, ?> entry : ((Map<?, ?>) casesValue).entrySet()) {
        if (!(entry.getKey() instanceof String)) {
          throw new ParityException("cases keys must be strings");
        }
        if (!(entry.getValue() instanceof List)) {
          throw new ParityException("cases[" + entry.getKey() + "] must be an array");
        }
        List<String> names = new ArrayList<>();
        for (Object value : (List<?>) entry.getValue()) {
          if (!(value instanceof String)) {
            throw new ParityException("cases[" + entry.getKey() + "] must contain strings");
          }
          names.add((String) value);
        }
        cases.put((String) entry.getKey(), names);
      }
      return new ExecutedReport(tests, cases);
    }

    private static String requireString(Map<?, ?> map, String key) {
      Object value = map.get(key);
      if (!(value instanceof String)) {
        throw new ParityException("test " + key + " must be a string");
      }
      return (String) value;
    }

    private static String matchOrNull(Pattern pattern, String value) {
      Matcher matcher = pattern.matcher(value);
      return matcher.find() ? matcher.group(1) : null;
    }
  }

  static final class TestRecord {
    final String id;
    final String name;
    final String className;
    final String simpleClass;
    final String methodName;
    final String status;
    final List<String> tags;

    TestRecord(
        String id,
        String name,
        String className,
        String simpleClass,
        String methodName,
        String status,
        List<String> tags) {
      this.id = id;
      this.name = name;
      this.className = className;
      this.simpleClass = simpleClass;
      this.methodName = methodName;
      this.status = status;
      this.tags = tags;
    }

    String display() {
      return simpleClass + "::" + methodName;
    }
  }

  static final class ClassInfo {
    final String internalName;
    final String superName;
    final List<MethodInfo> methods;

    ClassInfo(String internalName, String superName, List<MethodInfo> methods) {
      this.internalName = internalName;
      this.superName = superName;
      this.methods = methods;
    }

    List<MethodInfo> publicMethodsNamed(String name) {
      List<MethodInfo> result = new ArrayList<>();
      for (MethodInfo method : methods) {
        if (Modifier.isPublic(method.access) && method.name.equals(name)) {
          result.add(method);
        }
      }
      return result;
    }
  }

  static final class MethodInfo {
    final int access;
    final String name;
    final String descriptor;

    MethodInfo(int access, String name, String descriptor) {
      this.access = access;
      this.name = name;
      this.descriptor = descriptor;
    }
  }

  static final class ClassFile {
    static ClassInfo parse(Path path) throws IOException {
      byte[] bytes = Files.readAllBytes(path);
      DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
      try {
        if (in.readInt() != 0xCAFEBABE) {
          throw new ParityException("invalid class file magic");
        }
        in.readUnsignedShort();
        in.readUnsignedShort();
        int constantPoolCount = in.readUnsignedShort();
        String[] utf8 = new String[constantPoolCount];
        int[] classNameIndexes = new int[constantPoolCount];
        for (int i = 1; i < constantPoolCount; i++) {
          int tag = in.readUnsignedByte();
          switch (tag) {
            case 1:
              utf8[i] = in.readUTF();
              break;
            case 3:
            case 4:
              skipFully(in, 4);
              break;
            case 5:
            case 6:
              skipFully(in, 8);
              i++;
              break;
            case 7:
              classNameIndexes[i] = in.readUnsignedShort();
              break;
            case 8:
              skipFully(in, 2);
              break;
            case 9:
            case 10:
            case 11:
            case 12:
            case 17:
            case 18:
              skipFully(in, 4);
              break;
            case 15:
              skipFully(in, 3);
              break;
            case 16:
            case 19:
            case 20:
              skipFully(in, 2);
              break;
            default:
              throw new ParityException("unsupported constant pool tag " + tag);
          }
        }
        skipFully(in, 2);
        int thisClass = in.readUnsignedShort();
        int superClass = in.readUnsignedShort();
        if (thisClass <= 0 || thisClass >= constantPoolCount
            || classNameIndexes[thisClass] <= 0
            || classNameIndexes[thisClass] >= constantPoolCount
            || utf8[classNameIndexes[thisClass]] == null) {
          throw new ParityException("invalid this_class constant pool entry");
        }
        String internalName = utf8[classNameIndexes[thisClass]];
        String superName = null;
        if (superClass > 0) {
          if (superClass >= constantPoolCount
              || classNameIndexes[superClass] <= 0
              || classNameIndexes[superClass] >= constantPoolCount
              || utf8[classNameIndexes[superClass]] == null) {
            throw new ParityException("invalid super_class constant pool entry");
          }
          superName = utf8[classNameIndexes[superClass]];
        }
        int interfaceCount = in.readUnsignedShort();
        skipFully(in, 2L * interfaceCount);
        int fieldCount = in.readUnsignedShort();
        for (int i = 0; i < fieldCount; i++) {
          skipFully(in, 6);
          skipAttributes(in);
        }
        int methodCount = in.readUnsignedShort();
        List<MethodInfo> methods = new ArrayList<>();
        for (int i = 0; i < methodCount; i++) {
          int access = in.readUnsignedShort();
          int nameIndex = in.readUnsignedShort();
          int descriptorIndex = in.readUnsignedShort();
          skipAttributes(in);
          if (nameIndex <= 0 || nameIndex >= constantPoolCount
              || descriptorIndex <= 0 || descriptorIndex >= constantPoolCount
              || utf8[nameIndex] == null || utf8[descriptorIndex] == null) {
            throw new ParityException("invalid method constant pool entry");
          }
          methods.add(new MethodInfo(access, utf8[nameIndex], utf8[descriptorIndex]));
        }
        return new ClassInfo(internalName, superName, methods);
      } catch (EOFException e) {
        throw new ParityException("truncated class file");
      }
    }

    private static void skipAttributes(DataInputStream in) throws IOException {
      int attributeCount = in.readUnsignedShort();
      for (int i = 0; i < attributeCount; i++) {
        in.readUnsignedShort();
        int length = in.readInt();
        if (length < 0) {
          throw new ParityException("negative attribute length");
        }
        skipFully(in, length);
      }
    }

    private static void skipFully(DataInputStream in, long count) throws IOException {
      long remaining = count;
      while (remaining > 0) {
        long skipped = in.skip(remaining);
        if (skipped <= 0) {
          if (in.read() < 0) {
            throw new EOFException();
          }
          skipped = 1;
        }
        remaining -= skipped;
      }
    }
  }

  static final class Json {
    private final String text;
    private int position;

    private Json(String text) {
      this.text = text;
    }

    static Object parse(String text) {
      Json parser = new Json(text);
      parser.skipWhitespace();
      Object value = parser.parseValue();
      parser.skipWhitespace();
      if (parser.position != text.length()) {
        throw parser.error("trailing data");
      }
      return value;
    }

    private Object parseValue() {
      if (position >= text.length()) {
        throw error("unexpected end of input");
      }
      char c = text.charAt(position);
      if (c == '{') {
        return parseObject();
      }
      if (c == '[') {
        return parseArray();
      }
      if (c == '"') {
        return parseString();
      }
      if (c == 't') {
        expectLiteral("true");
        return Boolean.TRUE;
      }
      if (c == 'f') {
        expectLiteral("false");
        return Boolean.FALSE;
      }
      if (c == 'n') {
        expectLiteral("null");
        return null;
      }
      if (c == '-' || (c >= '0' && c <= '9')) {
        return parseNumber();
      }
      throw error("unexpected character '" + c + "'");
    }

    private Map<String, Object> parseObject() {
      Map<String, Object> object = new LinkedHashMap<>();
      position++;
      skipWhitespace();
      if (position < text.length() && text.charAt(position) == '}') {
        position++;
        return object;
      }
      while (true) {
        skipWhitespace();
        if (position >= text.length() || text.charAt(position) != '"') {
          throw error("expected object key");
        }
        String key = parseString();
        skipWhitespace();
        if (position >= text.length() || text.charAt(position) != ':') {
          throw error("expected ':'");
        }
        position++;
        skipWhitespace();
        Object value = parseValue();
        if (object.containsKey(key)) {
          throw error("duplicate object key \"" + key + "\"");
        }
        object.put(key, value);
        skipWhitespace();
        if (position >= text.length()) {
          throw error("unterminated object");
        }
        char c = text.charAt(position++);
        if (c == '}') {
          return object;
        }
        if (c != ',') {
          throw error("expected ',' or '}'");
        }
      }
    }

    private List<Object> parseArray() {
      List<Object> array = new ArrayList<>();
      position++;
      skipWhitespace();
      if (position < text.length() && text.charAt(position) == ']') {
        position++;
        return array;
      }
      while (true) {
        skipWhitespace();
        array.add(parseValue());
        skipWhitespace();
        if (position >= text.length()) {
          throw error("unterminated array");
        }
        char c = text.charAt(position++);
        if (c == ']') {
          return array;
        }
        if (c != ',') {
          throw error("expected ',' or ']'");
        }
      }
    }

    private String parseString() {
      position++;
      StringBuilder builder = new StringBuilder();
      while (position < text.length()) {
        char c = text.charAt(position++);
        if (c == '"') {
          return builder.toString();
        }
        if (c == '\\') {
          if (position >= text.length()) {
            throw error("unterminated escape");
          }
          char escape = text.charAt(position++);
          switch (escape) {
            case '"':
            case '\\':
            case '/':
              builder.append(escape);
              break;
            case 'b':
              builder.append('\b');
              break;
            case 'f':
              builder.append('\f');
              break;
            case 'n':
              builder.append('\n');
              break;
            case 'r':
              builder.append('\r');
              break;
            case 't':
              builder.append('\t');
              break;
            case 'u':
              if (position + 4 > text.length()) {
                throw error("invalid unicode escape");
              }
              String hex = text.substring(position, position + 4);
              try {
                builder.append((char) Integer.parseInt(hex, 16));
              } catch (NumberFormatException e) {
                throw error("invalid unicode escape");
              }
              position += 4;
              break;
            default:
              throw error("invalid escape \\" + escape);
          }
        } else {
          if (c < 0x20) {
            throw error("control character in string");
          }
          builder.append(c);
        }
      }
      throw error("unterminated string");
    }

    private Object parseNumber() {
      int start = position;
      if (text.charAt(position) == '-') {
        position++;
      }
      while (position < text.length() && Character.isDigit(text.charAt(position))) {
        position++;
      }
      if (position < text.length() && text.charAt(position) == '.') {
        position++;
        while (position < text.length() && Character.isDigit(text.charAt(position))) {
          position++;
        }
      }
      if (position < text.length()
          && (text.charAt(position) == 'e' || text.charAt(position) == 'E')) {
        position++;
        if (position < text.length()
            && (text.charAt(position) == '+' || text.charAt(position) == '-')) {
          position++;
        }
        while (position < text.length() && Character.isDigit(text.charAt(position))) {
          position++;
        }
      }
      String number = text.substring(start, position);
      try {
        return Double.valueOf(number);
      } catch (NumberFormatException e) {
        throw error("invalid number");
      }
    }

    private void expectLiteral(String literal) {
      if (!text.startsWith(literal, position)) {
        throw error("invalid literal");
      }
      position += literal.length();
    }

    private void skipWhitespace() {
      while (position < text.length()) {
        char c = text.charAt(position);
        if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
          position++;
        } else {
          break;
        }
      }
    }

    private ParityException error(String message) {
      return new ParityException(message + " at offset " + position);
    }
  }
}
