# NearDrop v0.4 — physical-device acceptance checklist

This release is a preview. Automated host results do not certify Windows or Android hardware behavior.

1. Verify release SHA-256, install over 0.3 with the original Android certificate, install/uninstall on Windows 10/11 and verify Explorer context menu.
2. Test Android 9 through current supported versions, low-memory and modern Android; test ARM64 and other supported ABIs where hardware exists. Rotate screen, change font/scale, dark mode, permissions denied, back navigation.
3. Transfer phone↔phone, phone↔Windows and Windows↔Windows on Wi-Fi and hotspot without internet. Verify SHA-256 for tiny, empty, 1 GB+ and mixed folders (100-file limit). Test wrong QR, denied pairing, wrong trusted certificate.
4. Pause, disconnect Wi-Fi, kill/restart, rotate, lock Android screen; re-pair and verify resumed bytes and no corruption. Test device battery restrictions and low storage. Never skip receiver consent.
5. Test same filename with identical vs different content, recipient Rename/Skip/Replace, nested folder, unsafe names and read-only destination. Verify only explicit Replace replaces data. Try multiple recipients (including one rejection); inspect outcomes.
6. Test manually shared text, preview/copy, forget trusted device, selected destination and local network diagnostics. Confirm no unsolicited internet traffic; manually test the optional update flow using a verified release.
7. Scan the sender QR on Android and import it on Windows. Check radar selection, blocked discovery, five incorrect codes, and old invitations after leaving Send.
8. Hold one file in a multi-file selection, choose a receiver and verify the exact list before sending. Check cancellation and retry.
9. Send and request clipboard text, decline each operation, test a locked phone, and verify that background clipboard changes never cross automatically.
10. Run longer soak transfers; check resource cleanup, storage permissions, logs, battery and thermal behavior. Update issue report with device/OS, operation, observed result, reproduction steps, no secret pairing codes or personal content.

Only mark stable after all relevant device checks and an independent security review. Do not disable OS protections for installation.
