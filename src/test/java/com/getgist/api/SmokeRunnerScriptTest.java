package com.getgist.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs scripts/smoke with fake Maven and Java commands to verify its classpath contract. */
class SmokeRunnerScriptTest {
  @Test
  void smokeScriptPinsDependencyPluginAndBuildsRuntimeClasspathWithoutTestDependencies(
      @TempDir Path temp) throws Exception {
    Path script = Paths.get("scripts/smoke").toAbsolutePath();
    assertTrue(Files.isExecutable(script), "scripts/smoke must be executable");

    Path mvnLog = temp.resolve("mvn.log");
    Path javaLog = temp.resolve("java.log");
    Path fakeMvn = temp.resolve("mvn");
    Files.write(
        fakeMvn,
        ("#!/usr/bin/env bash\n"
                + "set -euo pipefail\n"
                + "{\n"
                + "  for arg in \"$@\"; do printf '%s|' \"$arg\"; done\n"
                + "  printf 'ENV:%s\\n' \"${GIST_API_KEY:+LEAK}\"\n"
                + "} >> \"$MVN_LOG\"\n"
                + "for arg in \"$@\"; do\n"
                + "  case \"$arg\" in\n"
                + "    -Dmdep.outputFile=*)\n"
                + "      out=\"${arg#-Dmdep.outputFile=}\"\n"
                + "      printf '%s' '/fake/runtime/jackson.jar:/fake/runtime/httpclient5.jar' > \"$out\"\n"
                + "      ;;\n"
                + "  esac\n"
                + "done\n")
            .getBytes(StandardCharsets.UTF_8));
    Files.setPosixFilePermissions(fakeMvn, PosixFilePermissions.fromString("rwx------"));

    Path javaHome = temp.resolve("jdk");
    Path fakeJava = javaHome.resolve("bin/java");
    Files.createDirectories(fakeJava.getParent());
    Files.write(
        fakeJava,
        ("#!/usr/bin/env bash\n"
                + "set -euo pipefail\n"
                + "{\n"
                + "  for arg in \"$@\"; do printf '%s|' \"$arg\"; done\n"
                + "  printf '\\n'\n"
                + "} >> \"$JAVA_LOG\"\n")
            .getBytes(StandardCharsets.UTF_8));
    Files.setPosixFilePermissions(fakeJava, PosixFilePermissions.fromString("rwx------"));

    ProcessBuilder process = new ProcessBuilder("bash", script.toString());
    process.redirectErrorStream(true);
    process.environment().put("MVN", fakeMvn.toString());
    process.environment().put("JAVA_HOME", javaHome.toString());
    process.environment().put("GIST_API_KEY", "test-token-not-live");
    process.environment().put("MVN_LOG", mvnLog.toString());
    process.environment().put("JAVA_LOG", javaLog.toString());
    Process running = process.start();
    String output =
        new String(running.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    int code = running.waitFor();
    assertEquals(0, code, output);

    List<String> mvnCalls = Files.readAllLines(mvnLog);
    assertEquals(2, mvnCalls.size(), String.join("\n", mvnCalls));
    assertTrue(mvnCalls.get(0).contains("-DskipTests|"), mvnCalls.get(0));
    assertTrue(mvnCalls.get(0).contains("test-compile|"), mvnCalls.get(0));

    String classpathCall = mvnCalls.get(1);
    assertTrue(
        classpathCall.contains(
            "org.apache.maven.plugins:maven-dependency-plugin:3.7.0:build-classpath|"),
        classpathCall);
    assertTrue(classpathCall.contains("-DincludeScope=runtime|"), classpathCall);
    assertTrue(classpathCall.contains("-Dmdep.outputFile="), classpathCall);
    assertTrue(classpathCall.contains("target/smoke-classpath.txt|"), classpathCall);
    for (String call : mvnCalls) {
      assertFalse(call.contains("ENV:LEAK"), "GIST_API_KEY leaked to Maven: " + call);
    }

    List<String> javaCalls = Files.readAllLines(javaLog);
    assertEquals(1, javaCalls.size(), String.join("\n", javaCalls));
    String javaCall = javaCalls.get(0);
    assertTrue(javaCall.contains("-cp|"), javaCall);
    assertTrue(javaCall.contains("target/test-classes"), javaCall);
    assertTrue(javaCall.contains("target/classes"), javaCall);
    assertTrue(javaCall.contains("/fake/runtime/jackson.jar"), javaCall);
    assertTrue(javaCall.contains("/fake/runtime/httpclient5.jar"), javaCall);
    assertTrue(javaCall.contains("com.getgist.api.SmokeRunner"), javaCall);
    assertFalse(javaCall.toLowerCase().contains("wiremock"), javaCall);
    assertFalse(javaCall.toLowerCase().contains("junit"), javaCall);
  }
}
