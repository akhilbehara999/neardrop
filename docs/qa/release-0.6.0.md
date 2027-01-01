# NearDrop 0.6.0 release checklist

Use both preview clients on a trusted LAN. Keep previous app data until private files are exported. Windows Setup is unsigned. Save test results separately from the release packages.

## Device tests

| Direction | Required checks | Status |
|---|---|---|
| Android to Windows | Scan or import sender QR, deny then accept, reconnect, Explorer destination | Pending |
| Windows to Android | Scan sender QR, six digits, phone locked, notification controls | Pending |
| Android to Android | Share sheet, Quick Settings, hotspot, battery saver, rotation | Pending |
| Windows to Windows | Tray, Explorer, multi-monitor scaling, background transfer | Pending |

Repeat with Android 9 through current supported versions and Windows 10 and 11. Include multiple manufacturers, a low-memory phone and a low-end PC. Exercise 2.4, 5 and 6 GHz where supported, hotspot, offline LAN, guest isolation, blocked discovery and network changes. On IP change expect rediscovery for new invitations. Re-pair and resume pending files if an existing connection cannot recover.

1. Verify discovery, saved identity, revocation and explicit approval on every new batch. Confirm hidden mode stops automatic advertising. Verify QR fallback and reject an incorrect code.
2. Transfer 1, 10 and 50 GiB files and mixed small files. Compare source and destination hashes. Try Skip, Replace and Rename. Disconnect Wi-Fi mid-file, pause, restart both apps and retry. No unverified file may appear as complete. Check free-space errors and verify existing files are preserved.
3. Approve foreground clipboard sync, send plain text, a link and a screenshot both ways. Test sensitive flags, a sample code and a link with a token. Check disconnect, five idle minutes and Android backgrounding. Confirm no history by default, pins survive 12 subsequent items while enabled, and clearing, disabling and exit remove entries.
4. Inspect motion and accessibility with screen readers, reduced motion, 200% scaling, narrow screens, keyboard shortcuts and Hindi or Telugu primary navigation. Test camera denial and low light.
5. Run repeated transfers for an extended session. Include expiry boundaries. Record battery, peak memory, CPU, crashes and disconnect recovery. Test updates from previous versions with the same signing identity.

## Performance and reliability targets

Use cold launches and discovery from 30 trials per device. Record median and 95th percentile with device, OS, radio and build. Target cold start under 2 s and discovery under 3 s. Compare verified payload throughput with a local network baseline under the same conditions. Target at least 80% utilization. Report preparation and verification separately. Inspect frame times against 16.7 ms at 60 Hz or 8.3 ms at 120 Hz. Measure crash-free sessions with a consented test cohort. Target at least 99.9%, no confirmed corruption, successful recovery for every supported interruption and zero unresolved critical security defects.

## Repeatable host checks

Run `bash tests/regression.sh` after restoring pinned dependencies and FlatLaf. Host JNI parity needs the host JNI libraries. Run `bash tests/soak.sh bulk` for 100 approved batches of 100. The queue is limited to 100 files per approval. Use `bash tests/soak.sh 1GiB`, `10GiB` or `50GiB` on a test volume with space for two copies plus headroom. Set TMPDIR to the test volume. Loopback throughput is specific to this host.

## Publication gates

- Verify the original Android application ID and trusted permanent release certificate, keep keys outside source control and verify upgrade and rollback behavior. Preview signing is separate.
- Run the Windows signing script with the publisher certificate and SignTool. Inspect the valid timestamp and test on a clean PC. Generate checksums after signing.
- Review third-party notices, application distribution license and privacy disclosures. Commission independent security and protocol review. Run the hosted workflow on a clean checkout and retain its test report.
- Publish only after the physical matrix, performance, security and signing gates pass.
