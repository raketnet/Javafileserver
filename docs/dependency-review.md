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
