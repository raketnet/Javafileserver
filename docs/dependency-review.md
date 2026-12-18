# Dependency review — phase 6

AWS SDK v2 2.31.78 is isolated in riddler-storage-s3. It is included
transitively in the executable server even when the filesystem profile is
selected. SeaweedFS 4.57 is a separate test/development container, not bundled
in the Java artifact. Both upstream projects use Apache-2.0 licensing;
this does not establish licensing of all transitive components.

The dependency-review workflow generates a CycloneDX aggregate SBOM excluding
test scope, the resolved server runtime Maven tree (including conflicts),
and separate vulnerability reports for Maven components and the SeaweedFS
image. It records the image digest resolved by the runner. Scanner findings
are report-only, not silently waived; successful CI is not evidence of zero
vulnerabilities. Review actual reports, prioritize reachable high/critical
issues, and document fixes or explicit accepted risks before production.

Check the final shaded artifact separately for duplicate classes/resources
and differences from the Maven runtime tree. An aggregate SBOM is not a
byte-for-byte inventory of the shaded JAR. Verify licenses and notices,
including runtime transitive dependencies and container packages.
Pin reviewed image digest before deployment; a tag alone is mutable.
Scanner and CI action tags also require supply-chain review before production.

References:
- https://cyclonedx.github.io/cyclonedx-maven-plugin/
- https://github.com/aquasecurity/trivy-action
- https://github.com/aws/aws-sdk-java-v2
- https://github.com/seaweedfs/seaweedfs

Status: review workflow configured; scan results and license assessment pending.

## First scan execution

Run 49656553274 completed successfully; artifact 16934408335 contains raw
reports. The image pull recorded digest
sha256:ac75168c58bd25cb9a01ae7e41647373c53a20894ed5696f3aa2d17f12a29e6f.
Trivy logged unsupported SBOM hash algorithms and an unknown Alpine EOL
status. Scanner coverage is not absolute. Raw report contents have not yet
been reviewed. A follow-up workflow prints deduplicated CVE/package/version
findings and declared licenses to CI logs for auditable review.

## Detailed scan — run 49658472677

maven unique findings 73 {'HIGH': 34, 'MEDIUM': 36, 'LOW': 2, 'CRITICAL': 1}
seaweedfs unique findings 33 {'MEDIUM': 12, 'LOW': 12, 'UNKNOWN': 9}
License declarations: {'UNKNOWN': 10, 'EPL-2.0': 16, 'Apache-2.0': 87, 'BSD-2-Clause': 2, 'MIT': 4, 'MIT-0': 1, 'CC0-1.0': 2, 'EPL-1.0': 1}

Scanner flags critical Netty, high PostgreSQL JDBC, Jackson and Jetty findings.
Aggregate SBOM includes module-level resolved versions; confirm the executable
server runtime tree before treating every finding as reachable. Do not waive
critical/high findings based solely on a successful build. Prioritize aligned
Netty/Jackson versions and JDBC patch update, then Jetty/Javalin compatibility.
Jetty 11 findings without a reported 11.x fix require explicit migration review.
SeaweedFS image has medium/low/unknown findings; unknown is not a clean result.
Ten unknown license declarations require manual review. No production approval.

Raw scanner summary (as reported, not independent exploitability assessment):

```text
maven CVE-2024-6763 org.eclipse.jetty:jetty-http 11.0.25 MEDIUM fixed: 12.0.12
maven CVE-2025-11143 org.eclipse.jetty:jetty-http 11.0.25 LOW fixed: 12.0.31, 12.1.5
maven CVE-2025-55163 io.netty:netty-codec-http2 4.1.118.Final HIGH fixed: 4.2.4.Final, 4.1.124.Final
maven CVE-2025-58056 io.netty:netty-codec-http 4.1.118.Final LOW fixed: 4.1.125.Final, 4.2.5.Final
maven CVE-2025-58057 io.netty:netty-codec 4.1.118.Final MEDIUM fixed: 4.1.125.Final
maven CVE-2025-67735 io.netty:netty-codec-http 4.1.118.Final MEDIUM fixed: 4.2.8.Final, 4.1.129.Final
maven CVE-2026-10050 org.eclipse.jetty:jetty-security 11.0.25 HIGH fixed: 9.4.63, 10.0.31, 11.0.31, 12.0.36, 12.1.10
maven CVE-2026-18401 com.fasterxml.jackson.core:jackson-core 2.15.2 MEDIUM fixed: 2.21.1, 2.18.6
maven CVE-2026-18401 com.fasterxml.jackson.core:jackson-core 2.18.3 MEDIUM fixed: 2.21.1, 2.18.6
maven CVE-2026-19032 com.fasterxml.jackson.core:jackson-databind 2.15.2 MEDIUM fixed: 2.18.10, 2.21.6, 2.22.2
maven CVE-2026-19032 com.fasterxml.jackson.core:jackson-databind 2.18.3 MEDIUM fixed: 2.18.10, 2.21.6, 2.22.2
maven CVE-2026-2332 org.eclipse.jetty:jetty-http 11.0.25 HIGH fixed: 12.1.7, 12.0.33, 11.0.29, 10.0.28, 9.4.60
maven CVE-2026-33870 io.netty:netty-codec-http 4.1.118.Final HIGH fixed: 4.1.132.Final, 4.2.10.Final
maven CVE-2026-33871 io.netty:netty-codec-http2 4.1.118.Final HIGH fixed: 4.1.132.Final, 4.2.11.Final
maven CVE-2026-41417 io.netty:netty-codec-http 4.1.118.Final MEDIUM fixed: 4.1.133.Final, 4.2.13.Final
maven CVE-2026-42198 org.postgresql:postgresql 42.7.7 HIGH fixed: 42.7.11
maven CVE-2026-42580 io.netty:netty-codec-http 4.1.118.Final MEDIUM fixed: 4.2.13.Final, 4.1.133.Final
maven CVE-2026-42581 io.netty:netty-codec-http 4.1.118.Final MEDIUM fixed: 4.2.13.Final, 4.1.133.Final
maven CVE-2026-42583 io.netty:netty-codec 4.1.118.Final HIGH fixed: 4.1.133.Final
maven CVE-2026-42584 io.netty:netty-codec-http 4.1.118.Final HIGH fixed: 4.2.13.Final, 4.1.133.Final
maven CVE-2026-42585 io.netty:netty-codec-http 4.1.118.Final MEDIUM fixed: 4.2.13.Final, 4.1.133.Final
maven CVE-2026-42587 io.netty:netty-codec-http 4.1.118.Final HIGH fixed: 4.2.13.Final, 4.1.133.Final
maven CVE-2026-42587 io.netty:netty-codec-http2 4.1.118.Final HIGH fixed: 4.2.13.Final, 4.1.133.Final
maven CVE-2026-44249 io.netty:netty-handler 4.1.118.Final HIGH fixed: 4.2.15.Final, 4.1.135.Final
maven CVE-2026-45416 io.netty:netty-handler 4.1.118.Final HIGH fixed: 4.2.15.Final, 4.1.135.Final
maven CVE-2026-47244 io.netty:netty-codec-http2 4.1.118.Final MEDIUM fixed: 4.2.15.Final, 4.1.135.Final
maven CVE-2026-48043 io.netty:netty-codec-http2 4.1.118.Final MEDIUM fixed: 4.1.135.Final, 4.2.15.Final
maven CVE-2026-50010 io.netty:netty-handler 4.1.118.Final HIGH fixed: 4.2.15.Final, 4.1.135.Final
maven CVE-2026-50020 io.netty:netty-codec-http 4.1.118.Final MEDIUM fixed: 4.2.15.Final, 4.1.135.Final
maven CVE-2026-50560 io.netty:netty-codec-http2 4.1.118.Final MEDIUM fixed: 4.2.15.Final, 4.1.135.Final
maven CVE-2026-54291 org.postgresql:postgresql 42.7.7 HIGH fixed: 42.7.12
maven CVE-2026-54512 com.fasterxml.jackson.core:jackson-databind 2.15.2 HIGH fixed: 2.18.8, 3.1.4, 2.21.4
maven CVE-2026-54512 com.fasterxml.jackson.core:jackson-databind 2.18.3 HIGH fixed: 2.18.8, 3.1.4, 2.21.4
maven CVE-2026-54513 com.fasterxml.jackson.core:jackson-databind 2.15.2 HIGH fixed: 2.18.8, 2.21.4, 3.1.4
maven CVE-2026-54513 com.fasterxml.jackson.core:jackson-databind 2.18.3 HIGH fixed: 2.18.8, 2.21.4, 3.1.4
maven CVE-2026-54514 com.fasterxml.jackson.core:jackson-databind 2.15.2 MEDIUM fixed: 2.18.8, 2.21.4
maven CVE-2026-54514 com.fasterxml.jackson.core:jackson-databind 2.18.3 MEDIUM fixed: 2.18.8, 2.21.4
maven CVE-2026-54515 com.fasterxml.jackson.core:jackson-databind 2.15.2 MEDIUM fixed: 3.1.4, 2.18.9, 2.21.5, 2.22.1
maven CVE-2026-54515 com.fasterxml.jackson.core:jackson-databind 2.18.3 MEDIUM fixed: 3.1.4, 2.18.9, 2.21.5, 2.22.1
maven CVE-2026-55831 io.netty:netty-codec-http 4.1.118.Final HIGH fixed: 4.2.16.Final, 4.1.136.Final
maven CVE-2026-55833 io.netty:netty-codec-http 4.1.118.Final HIGH fixed: 4.2.16.Final, 4.1.136.Final
maven CVE-2026-56745 io.netty:netty-codec-http 4.1.118.Final HIGH fixed: 4.2.16.Final, 4.1.136.Final
maven CVE-2026-56746 io.netty:netty-codec-http 4.1.118.Final MEDIUM fixed: 4.2.16.Final, 4.1.136.Final
maven CVE-2026-56819 io.netty:netty-codec-http2 4.1.118.Final HIGH fixed: 4.2.16.Final, 4.1.136.Final
maven CVE-2026-59888 com.fasterxml.jackson.core:jackson-databind 2.15.2 MEDIUM fixed: 2.18.8, 2.21.4
maven CVE-2026-59888 com.fasterxml.jackson.core:jackson-databind 2.18.3 MEDIUM fixed: 2.18.8, 2.21.4
maven CVE-2026-59889 com.fasterxml.jackson.core:jackson-databind 2.15.2 MEDIUM fixed: 2.21.5, 2.18.9, 2.22.1
maven CVE-2026-59889 com.fasterxml.jackson.core:jackson-databind 2.18.3 MEDIUM fixed: 2.21.5, 2.18.9, 2.22.1
maven CVE-2026-59898 io.netty:netty-codec-http 4.1.118.Final MEDIUM fixed: 4.2.16.Final, 4.1.136.Final
maven CVE-2026-59899 io.netty:netty-codec-http 4.1.118.Final MEDIUM fixed: 4.2.16.Final, 4.1.136.Final
maven CVE-2026-59900 io.netty:netty-codec-http2 4.1.118.Final MEDIUM fixed: 4.2.16.Final, 4.1.136.Final
maven CVE-2026-59901 io.netty:netty-codec 4.1.118.Final HIGH fixed: 4.1.136.Final
maven CVE-2026-59903 io.netty:netty-codec-http 4.1.118.Final MEDIUM fixed: 4.2.17.Final, 4.1.137.Final
maven CVE-2026-59921 io.netty:netty-codec-http 4.1.118.Final MEDIUM fixed: 4.2.16.Final, 4.1.136.Final
maven CVE-2026-6790 org.eclipse.jetty:jetty-server 11.0.25 MEDIUM fixed: 12.0.35, 12.1.9
maven CVE-2026-68494 com.fasterxml.jackson.core:jackson-core 2.15.2 HIGH fixed: 2.18.8, 2.21.4
maven CVE-2026-68494 com.fasterxml.jackson.core:jackson-core 2.18.3 HIGH fixed: 2.18.8, 2.21.4
maven CVE-2026-68497 com.fasterxml.jackson.core:jackson-databind 2.15.2 HIGH fixed: 2.18.10, 2.21.6, 2.22.2
maven CVE-2026-68497 com.fasterxml.jackson.core:jackson-databind 2.18.3 HIGH fixed: 2.18.10, 2.21.6, 2.22.2
maven CVE-2026-75595 io.netty:netty-handler 4.1.118.Final CRITICAL fixed: 4.2.17.Final, 4.1.137.Final
maven CVE-2026-75596 io.netty:netty-handler 4.1.118.Final MEDIUM fixed: 4.2.17.Final, 4.1.137.Final
maven CVE-2026-77310 com.fasterxml.jackson.core:jackson-databind 2.15.2 MEDIUM fixed: 2.18.9, 2.21.5, 2.22.1
maven CVE-2026-77310 com.fasterxml.jackson.core:jackson-databind 2.18.3 MEDIUM fixed: 2.18.9, 2.21.5, 2.22.1
maven CVE-2026-83557 com.fasterxml.jackson.core:jackson-databind 2.15.2 MEDIUM fixed: 2.18.10, 2.21.6, 2.22.2
maven CVE-2026-83557 com.fasterxml.jackson.core:jackson-databind 2.18.3 MEDIUM fixed: 2.18.10, 2.21.6, 2.22.2
maven CVE-2026-89407 com.fasterxml.jackson.core:jackson-core 2.18.3 HIGH fixed: 2.18.11, 2.21.7, 2.22.3
maven CVE-2026-89425 com.fasterxml.jackson.core:jackson-core 2.15.2 HIGH fixed: 2.21.7, 2.22.3, 2.18.11
maven CVE-2026-89425 com.fasterxml.jackson.core:jackson-core 2.18.3 HIGH fixed: 2.21.7, 2.22.3, 2.18.11
maven CVE-2026-91776 com.fasterxml.jackson.core:jackson-databind 2.15.2 HIGH fixed: 2.18.11, 2.21.7, 2.22.3
maven CVE-2026-91776 com.fasterxml.jackson.core:jackson-databind 2.18.3 HIGH fixed: 2.18.11, 2.21.7, 2.22.3
maven CVE-2026-91777 com.fasterxml.jackson.core:jackson-databind 2.15.2 HIGH fixed: 2.21.7, 2.18.11, 2.22.3
maven CVE-2026-91777 com.fasterxml.jackson.core:jackson-databind 2.18.3 HIGH fixed: 2.21.7, 2.18.11, 2.22.3
maven GHSA-mhm7-754m-9p8w com.fasterxml.jackson.core:jackson-databind 2.18.3 MEDIUM fixed: 2.18.9, 2.21.5
seaweedfs CVE-2026-111480 curl 8.23.0-r0 MEDIUM fixed: 8.24.0-r0
seaweedfs CVE-2026-111480 libcurl 8.23.0-r0 MEDIUM fixed: 8.24.0-r0
seaweedfs CVE-2026-111481 curl 8.23.0-r0 LOW fixed: 8.24.0-r0
seaweedfs CVE-2026-111481 libcurl 8.23.0-r0 LOW fixed: 8.24.0-r0
seaweedfs CVE-2026-111484 curl 8.23.0-r0 MEDIUM fixed: 8.24.0-r0
seaweedfs CVE-2026-111484 libcurl 8.23.0-r0 MEDIUM fixed: 8.24.0-r0
seaweedfs CVE-2026-111878 curl 8.23.0-r0 MEDIUM fixed: 8.24.0-r0
seaweedfs CVE-2026-111878 libcurl 8.23.0-r0 MEDIUM fixed: 8.24.0-r0
seaweedfs CVE-2026-111950 curl 8.23.0-r0 LOW fixed: 8.24.0-r0
seaweedfs CVE-2026-111950 libcurl 8.23.0-r0 LOW fixed: 8.24.0-r0
seaweedfs CVE-2026-111951 curl 8.23.0-r0 LOW fixed: 8.24.0-r0
seaweedfs CVE-2026-111951 libcurl 8.23.0-r0 LOW fixed: 8.24.0-r0
seaweedfs CVE-2026-111952 curl 8.23.0-r0 MEDIUM fixed: 8.24.0-r0
seaweedfs CVE-2026-111952 libcurl 8.23.0-r0 MEDIUM fixed: 8.24.0-r0
seaweedfs CVE-2026-111954 curl 8.23.0-r0 MEDIUM fixed: 8.24.0-r0
seaweedfs CVE-2026-111954 libcurl 8.23.0-r0 MEDIUM fixed: 8.24.0-r0
seaweedfs CVE-2026-124333 curl 8.23.0-r0 LOW fixed: 8.24.0-r0
seaweedfs CVE-2026-124333 libcurl 8.23.0-r0 LOW fixed: 8.24.0-r0
seaweedfs CVE-2026-124334 curl 8.23.0-r0 LOW fixed: 8.24.0-r0
seaweedfs CVE-2026-124334 libcurl 8.23.0-r0 LOW fixed: 8.24.0-r0
seaweedfs CVE-2026-125700 curl 8.23.0-r0 MEDIUM fixed: 8.24.0-r0
seaweedfs CVE-2026-125700 libcurl 8.23.0-r0 MEDIUM fixed: 8.24.0-r0
seaweedfs CVE-2026-125701 curl 8.23.0-r0 LOW fixed: 8.24.0-r0
seaweedfs CVE-2026-125701 libcurl 8.23.0-r0 LOW fixed: 8.24.0-r0
seaweedfs CVE-2026-97044 golang.org/x/net v0.62.0 UNKNOWN fixed: 0.64.0
seaweedfs CVE-2026-97044 stdlib v1.27.4 UNKNOWN fixed: 1.26.12, 1.27.5
seaweedfs CVE-2026-97047 golang.org/x/net v0.62.0 UNKNOWN fixed: 0.64.0
seaweedfs CVE-2026-97047 stdlib v1.27.4 UNKNOWN fixed: 1.26.12, 1.27.5
seaweedfs CVE-2026-97048 stdlib v1.27.4 UNKNOWN fixed: 1.26.12, 1.27.5
seaweedfs CVE-2026-97049 stdlib v1.27.4 UNKNOWN fixed: 1.26.12, 1.27.5
seaweedfs CVE-2026-97050 stdlib v1.27.4 UNKNOWN fixed: 1.27.5
seaweedfs CVE-2026-97053 stdlib v1.27.4 UNKNOWN fixed: 1.26.12, 1.27.5
```

## First remediation batch

Parent dependency management imports Netty 4.1.137.Final and Jackson 2.18.11
BOMs and manages PostgreSQL JDBC 42.7.12, based on fixed versions reported in
run 49658472677. Removed direct conflicting versions in server and postgres.
These are candidate updates pending resolution, full CI and rescanning.
Jetty/Javalin migration is separate; no claim that all findings are resolved.
The ten UNKNOWN license declarations were all first-party dk.dc.riddler
modules, not unidentified third-party licenses; project licensing still needs
an explicit owner decision. No license selected on the owner's behalf.

## HTTP stack remediation

Run 49660637064 reports five remaining Maven findings (two high, two medium,
one low), all Jetty 11.0.25. Netty/Jackson/JDBC alignment passed full CI #103
and reduced reported findings from 73 to 5; no remaining critical finding.
Upgrade Javalin 6.7.0 to 7.3.0, using its managed Jetty 12 line rather than
forcing incompatible Jetty 12 binaries into Javalin 6. Route and exception
registration now occurs within Javalin.create configuration. Java 21 and
existing HTTP API paths are unchanged. Retain the existing parent Jackson
BOM for now; verify JSON serialization compatibility and runtime resolution.
Full CI and rescanning must pass before declaring the remaining findings fixed.
See https://javalin.io/migration-guide-javalin-6-to-7 .

## Verified remediation results

CI #104 passed full Maven verify and executable JAR smoke test after Javalin
7.3.0 migration. Scan run 49731300244 reports zero Maven findings, compared
with 73 initially and five after the first remediation batch. This is the
scanner result for the resolved aggregate SBOM, not a proof of absence of
vulnerabilities. SeaweedFS 4.57 still reports 33 findings (12 medium, 12 low,
9 unknown); development/test use only pending image remediation and review.
First-party licensing, shaded artifact inventory and production supply-chain
qualification remain separate gates.

## Release readiness — static checkpoint

The parent POM on the release-readiness-offline branch retains Java 21,
Netty 4.1.137.Final, Jackson 2.18.11, PostgreSQL JDBC 42.7.12 and
SLF4J 2.0.20; the server declares Javalin 7.3.0. These are declared versions,
not a newly resolved transitive inventory. No speculative dependency upgrades
are made while builds are suspended. The existing dependency-review workflow
already generates aggregate CycloneDX, runtime dependency tree and scanner
reports; do not run it until compute is available.

Release acceptance requires review of the exact artifact, including shaded
resources, container base digest, all runtime licenses and notices, and
current vulnerability results. First-party license selection remains an
owner decision. SeaweedFS is not a production-approved distribution image.
Use the artifact inventory helper for a local, prebuilt JAR; it does not
replace a resolved SBOM or a vulnerability scan.
