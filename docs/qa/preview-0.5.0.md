# NearDrop 0.5.0 preview checks

Install the preview on both devices. Windows Setup is unsigned. Keep older Android installs until you have exported their private files.

## Automated results

- Twelve host suites passed, including discovery, invitations, large transfers, clipboard and reconnect. ReconnectSmoke interrupted a 24 MiB transfer and verified the resumed bytes and single approval. LiveSmoke used clipboard adapters for consent, bidirectional updates, filtering and concurrent transfer previews.
- Two Robolectric tests passed. Android screens were rendered at 320 and 384 dp. Desktop layouts were checked at six widths.
- Four Android APKs passed certificate, version, archive and alignment checks. The Windows installer payload matched the staged files. The portable archive contained the expected JAR. Package checks found no Cast components.

## Physical checks still needed

1. Use the same Wi-Fi or hotspot. Open Send on Windows and scan its QR from Receive on Android. Reverse the direction using radar and six digits. Compare both confirmation screens. Try declining once.
2. Hold a queued selection and choose a receiver. Verify names, sizes and destination. Enable previews only for non-sensitive test files and check what appears before approval.
3. Compare the same batch of several large files with parallel transfers on and off. Record elapsed time, verify the files and repeat after a brief Wi-Fi interruption. A single file uses one stream.
4. Approve clipboard sync on both devices. Copy sample text, a link and a small photo in both directions. Leave the Android page and verify updates stop. Repeat after five idle minutes. Avoid private data because sensitive-content detection is imperfect.
5. Check Windows Explorer, tray controls, backdrop, resizing and animation during transfer. Test Android Share, Quick Settings, notifications, haptics and camera permissions.
