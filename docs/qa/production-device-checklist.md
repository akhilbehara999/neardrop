# NearDrop v0.4 — physical-device acceptance checklist

This release is a preview. Automated host results do not certify Windows or Android hardware behavior.

1. Verify release SHA-256, install over 0.3 with the original Android certificate, install/uninstall on Windows 10/11 and verify Explorer context menu.
2. Test Android 9 through current supported versions, low-memory and modern Android; test ARM64 and other supported ABIs where hardware exists. Rotate screen, change font/scale, dark mode, permissions denied, back navigation.
3. Transfer phone↔phone, phone↔Windows and Windows↔Windows on Wi-Fi and hotspot without internet. Verify SHA-256 for tiny, empty, 1 GB+ and mixed folders (100-file limit). Test wrong QR, denied pairing, wrong trusted certificate.
4. Pause, disconnect Wi-Fi, kill/restart, rotate, lock Android screen; re-pair and verify resumed bytes and no corruption. Test device battery restrictions and low storage. Never skip receiver consent.
5. Test same filename with identical vs different content, recipient Rename/Skip/Replace, nested folder, unsafe names and read-only destination. Verify only explicit Replace replaces data. Try multiple recipients (including one rejection); inspect outcomes.
6. Test manually shared text, preview/copy, forget trusted device, selected destination and local network diagnostics. Confirm no unsolicited internet traffic; manually test the optional update flow using a verified release.
7. Cast Android→Windows: grant MediaProjection permission only for this session; check the request code, accept, observe screen motion, stop via app/notification, revoke permission, test rotation and lock. Sensitive/secure windows may remain black by OS design.
8. Cast Windows→Android: select an intended monitor only, approve the session, test viewer disconnect and stop, screen layout change, CPU/battery and measured latency. No audio or input control.
9. For second display, follow Cast → Extended monitor activation guide. Windows must already recognize a real independent secondary display. Choose Extend, verify independent monitor, cast only it, move a window onto it and verify the primary screen remains private. Unplug/clone display while casting and verify it stops. If no secondary display exists, don't bypass driver signing.
10. Run longer soak transfers and casts; check resource cleanup, storage permissions, logs, battery and thermal behavior. Update issue report with device/OS, operation, observed result, reproduction steps, no secret pairing codes or personal content.

Only mark stable after all relevant device checks and an independent security review. Do not disable OS protections for installation or display drivers.
