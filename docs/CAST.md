# NearDrop Cast — local preview

Use Cast on both devices, connected to the same Wi-Fi or local hotspot. Choose Watch on the receiving device; enter the six digits on the sharing device, scan the viewer QR on Android, or import a QR image. On the sender choose Share; compare its six-digit request code on both devices and approve at the viewer. Android additionally requires the Android system's explicit screen-sharing permission for every session. Stop at either end terminates the cast. No reuse or automatic reconnection.

The stream is video only: bounded JPEG frames (1280px maximum edge, up to ~12 fps, one frame acknowledged before the next), pinned TLS 1.2+/1.3, random 256-bit session capability, receiver and sender must be on the selected local subnet, one-use code, 5-minute pairing expiry and maximum two-hour session. No cloud, audio capture, remote control, file recording or screen capture before receiver approval. Android screen capture uses MediaProjection and a foreground service with stop notification; stopping projection, dismissing task or screen lock ends the session. Android viewer is foreground-only; full-screen mode supports landscape rotation. Windows uses AWT Robot to capture the selected monitor.

Extended mode requires Windows ALREADY to expose a genuine separate extended display (e.g., a separately installed, trusted signed display driver or physical display emulator). NearDrop guides setup and verifies independent topology; it does not install a driver or create a monitor. Mirroring does not count as extension. No fallback from an invalid selected secondary screen to the primary display.

This is not a low-latency production codec or a physically tested release. MediaProjection/notifications, camera scan, different screen aspect ratios, Windows AWT capture and extended topology, Wi-Fi/hotspot packet behavior, compatibility, throughput and long sessions require real-device tests. Source compilation and synthetic TLS JPEG loopback/desktop panel rendering were tested.

Official API references:
- https://developer.android.com/media/grow/media-projection
- https://docs.oracle.com/en/java/javase/24/docs/api/java.desktop/java/awt/Robot.html
