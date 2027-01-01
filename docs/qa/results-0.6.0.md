# NearDrop 0.6.0 preview test results

**Release decision — preview only.** The checks below cover local builds and host simulations. The physical compatibility matrix remains open.

| Area | Evidence | Remaining work |
|---|---|---|
| Connection experience | Real UDP discovery, sender QR payload, PIN acceptance and denial, saved device identity, revocation and cancellation passed on a Linux host. Sender invitations refresh on network changes in the pairing view. | Test camera scanning, hotspot isolation and changes between physical networks. Receiver changes can require re-pairing. No automatic personal-device acceptance. |
| Transfer engine | 10,000 small files were sent and compared over loopback TLS in 100 approved batches. The run took 462 s under shared host load. New storage preflight and 8 MiB reserve boundary tests passed. | UI queue remains limited to 100 per approval. Validate actual disk exhaustion, single-file throughput and battery usage on hardware. |
| Interface | Desktop self-test passed six widths, navigation, dark appearance and progress. Two Android API 35 Robolectric tests passed at 320 and 384 dp, rendering 20 screens and dialogs in total. | Validate native motion, accessibility, high DPI and OS backdrops on devices. Hindi and Telugu cover primary navigation only. |
| Clipboard | Bidirectional changes, initial isolation, consent, basic formatting, PNG, sensitive samples, encrypted session history, pins and clearing passed. | Desktop and Android system clipboard interoperability needs device testing. The transport tests use adapters. Filtering is heuristic. |
| Security | Unsafe paths, symlinks, malformed update metadata, incorrect identity, stale approvals and integrity checks were exercised. Sharing diagnostics excludes personal names, addresses, file paths and tokens. | Independent protocol review, dependency review and credential protection review remain open. |
| Recovery | Forced mid-file disconnect resumed verified bytes with one approval. Receiver restart resumed at 5 MiB after fresh consent. Duplicate policies and saved queues passed. | Test crashes, phones locking, background limits, low storage and power loss. |
| Release | Four signed Android preview variants passed version, certificate, archive and alignment checks. Installer extraction matched its Windows payload. EXE and ZIP use the same application code. No Cast code or projection service was found. | Windows installer is unsigned. A signing script and CI workflow are included. Hosted CI, publisher signing, upgrade tests and licensing approval remain pending. |
| Performance | Tests verified adaptive concurrency, a real 80 MiB transfer, 50 GiB chunk planning and 6,114 native and Wasm planner cases. | Physical throughput, 10 and 50 GiB payloads, startup, discovery latency, frame pacing, crash rate and sustained performance remain unmeasured. |
| Compatibility | 14 host suites passed. The release checklist describes physical tests for all four platform directions. | No Windows PC or Android phone participated in this run. |

A 1 GiB transfer also passed in 20.19 s (50.7 MiB/s) including preparation and verification. The sparse source had random data at both ends. All bytes passed through loopback TLS, the receiver wrote a full copy and both SHA-256 hashes matched. This figure is specific to the test host.

## Reproducing the checks

Restore the pinned dependencies and FlatLaf, then run the following from the repository root with JDK 21 and Android SDK 35 installed as described by the verification workflow.

```bash
bash shared/native/test-wasm-compat.sh
bash tests/regression.sh
bash android/ui-tests/run.sh
bash tests/soak.sh bulk
bash tests/soak.sh sparse1GiB
```

Use `python3 tests/check-packages.py <release-directory>` after both builds. Check distribution hashes with `sha256sum -c SHA256SUMS.txt` in the release directory. Hashes detect changes to these files. Obtain signatures and checksums from a trusted channel before public distribution.
