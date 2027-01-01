# v0.4 dependency security check (2027-01-01)

The OSV API query for the previous pinned Maven dependencies reported seven advisories across Bouncy Castle provider and PKIX 1.81 (including GHSA-cggx-vw4r-j93f, GHSA-qp49-qgx5-5m26 and GHSA-9pwp-9qqc-pr26). We replaced the three original Bouncy Castle artifacts with 1.87 from Maven Central and verified their repository SHA-256 sidecars. The final repeated OSV query returned no advisories for the six exact Maven coordinates/versions in `osv-maven-results.json`. This is an advisory database snapshot, not a security audit; other components, OS/device trust, future advisories, and physical behavior still require review. The build checks pinned hashes and refuses unexpected extra dependency jars.

Scan endpoints: https://api.osv.dev/v1/querybatch and https://repo.maven.apache.org/maven2/org/bouncycastle/ .
