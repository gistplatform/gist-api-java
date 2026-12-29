# Releasing gist-api-java

Releases publish `com.getgist:gist-api` to Maven Central through the Central Portal. Tags are publishing actions: create and push `v<version>` only with owner authorization and only after the release commit is on `main`.

## Prerequisites

- The `gistplatform/gist-api-java` repository is public on `main` with MIT `LICENSE`, `README.md`, and `CHANGELOG.md`.
- Central Portal namespace ownership for `com.getgist` is verified.
- A Central Portal user token exists (generate it at <https://central.sonatype.com/usertoken>).
- A release GPG key exists, its public key is distributed to a Central keyserver (`keyserver.ubuntu.com`, `keys.openpgp.org`, or `pgp.mit.edu`), the private key is ASCII-armored, and the primary key is the signing key. The key has not expired.
- A protected GitHub Actions environment named `release` exists. Restrict deployments to `v*` tags. Before adding any secrets, require the owner as an environment reviewer or enforce an owner-only release tag ruleset. Block release until one of these controls is verified. Add these environment secrets:

| Secret | Value |
| --- | --- |
| `CENTRAL_PORTAL_USERNAME` | Central Portal user token username |
| `CENTRAL_PORTAL_PASSWORD` | Central Portal user token password |
| `MAVEN_GPG_PRIVATE_KEY` | ASCII-armored private key (`gpg --armor --export-secret-keys KEY_ID`) |
| `MAVEN_GPG_PASSPHRASE` | GPG key passphrase |

The workflow references these secrets only in the `publish` job. Pull requests, ordinary pushes, verification jobs, and local builds receive no signing or Central credentials. The `release` Maven profile is activated only by the publish job (`-Prelease`); ordinary `mvn verify`, `mvn install`, and `mvn package` never sign or deploy.

## Local checks before tagging

Run from the repository root with a JDK (17 is used for the verified path) and Maven. No live API calls or secrets are needed.

```bash
mvn --batch-mode --no-transfer-progress clean verify
scripts/verify-consumer
```

`mvn clean verify` runs JUnit 5 and parity checks (189 operations in each sync and async mode, 560 named cases), then attaches the sources and Javadoc JARs. `scripts/verify-consumer` installs into a fresh temporary Maven repository, checks the installed POM metadata, main JAR, sources JAR and Javadoc JAR contents, then compiles and runs a clean Java 11 consumer against loopback. The consumer checks `contacts().find(123)` and `findAsync(123)` expose numeric id `123` directly, checks ticket type, state and ticket reads plus ticket search, writes, private notes/assignment/status and ticket linking/sharing/deletion, idea reads, writes and reviewed status changes, idea issue discovery, search, linking, creation, sync, refresh, status events and unlinking, insights list, find, create, update, extract and extraction, boards and roadmap list and find, posts list, find, create, update, preview, publish, unpublish, status preview and status change, and news items shipping preview in sync and async modes, and checks two-page list iteration fetches page two only during `autoPagingIterable()`, exactly once.

When a workspace checkout of `docs/sdk/contract.md` is available, also check the parity manifest against the contract. Adjust the path to the contract for the checkout location:

```bash
scripts/parity ../docs/sdk/contract.md
```

`scripts/parity` reads the classes and executed-case report produced by `mvn clean verify`. Expected output ends with `PARITY OK` and `operations=189/189 sync, 189/189 async; cases=560/560`.

Inspect the three JARs before release if needed:

```bash
jar tf target/gist-api-1.0.0.jar
jar tf target/gist-api-1.0.0-sources.jar
jar tf target/gist-api-1.0.0-javadoc.jar
```

The main JAR contains only `com/getgist/api` classes and the version resource plus `META-INF` metadata and documentation copies; it contains no tests, fixtures, smoke/parity runners, scripts, or shaded dependencies.

## Release steps

1. Bump `<version>` in `pom.xml` and add exactly one dated section for that version to `CHANGELOG.md`:

   ```markdown
   ## 1.0.0 (YYYY-MM-DD)

   Release notes...
   ```

   `src/main/resources/com/getgist/api/version.properties` stays `version=${project.version}` so the built `User-Agent` derives the SDK version from the POM. Update the version in the README examples and the User-Agent expectations in GistClientTest and TransportRequestTest. Keep `LICENSE` present and non-empty. Merge the release commit to `main` and require green CI on Java 11, 17, 21, and 25 plus the clean consumer job.

2. Confirm the tag would match the guard locally:

   ```bash
   version="$(python3 -c 'import xml.etree.ElementTree as ET; print(ET.parse("pom.xml").getroot().find("{http://maven.apache.org/POM/4.0.0}version").text.strip())')"
   echo "v${version}"
   grep -En "^## ${version} \([0-9]{4}-[0-9]{2}-[0-9]{2}\)$" CHANGELOG.md
   ```

3. After explicit owner authorization, create and push the exact tag on the `main` commit:

   ```bash
   git tag "v${version}"
   git push origin "refs/tags/v${version}"
   ```

4. The `Release` workflow runs on `v*` tags:

   - `guard`: requires the tag commit to be on `main`; parses `pom.xml` directly and requires coordinates `com.getgist:gist-api`, a stable semantic version, and tag exactly `v<version>`; requires `version.properties` placeholder, non-empty `LICENSE` and `README.md`; requires exactly one `## <version> (YYYY-MM-DD)` section in `CHANGELOG.md` with a valid date and non-empty body; writes the section to the release-notes artifact.
   - `verify`: runs `mvn --batch-mode --no-transfer-progress clean verify` on Java 11, 17, 21, and 25. Tests, parity and packaging must pass on every JDK.
   - `consumer`: runs `scripts/verify-consumer` on Java 11 and 17.
   - `publish`: requires all previous jobs and uses the protected `release` environment. It imports the GPG key, generates Maven `settings.xml` credentials for server id `central`, then runs `mvn --batch-mode --no-transfer-progress -Prelease -Dmaven.test.skip=true deploy`. The `release` profile binds `maven-gpg-plugin` 3.2.8 at `verify` to sign the POM, main JAR, sources JAR and Javadoc JAR, then `central-publishing-maven-plugin` 0.12.0 uploads a checksummed bundle to the Central Portal with `autoPublish=true` and `waitUntil=published` and waits for validation and publication. The commit has already passed the test matrix and both clean consumers. The publish job rebuilds on JDK 17 and skips tests and parity to keep credentials out of test processes.
   - `github-release`: after successful publication, creates the GitHub release from the changelog notes.

   Ordinary builds and pull requests never trigger deployment; only a `v*` tag reaches the `publish` job.

## After publication

Wait for Central publication to finish, then resolve `com.getgist:gist-api:<version>` from Maven Central in a fresh consumer project (not the isolated local repository) and repeat the sync/async and two-page checks. Verify the POM, main JAR, `-sources.jar`, `-javadoc.jar`, checksums, and `.asc` signatures appear under <https://repo1.maven.org/maven2/com/getgist/gist-api/> and the artifact is visible on Central. Published coordinates and versions are immutable on Maven Central; if a release is wrong after publication, fix forward with a new version rather than moving or reusing the tag.

If Central has already published the version but the GitHub release job failed, verify the published artifacts first. With owner approval, create only the missing GitHub release from the existing tag and changelog. Do not redeploy the same version.
