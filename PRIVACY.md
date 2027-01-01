# NearDrop privacy information for version 0.6.0

File transfers use the local network. No account is required. Nearby discovery reveals your network address, device label, pairing endpoint, identity fingerprint and battery level where available to local peers. Turn visibility off to hide from nearby lists. This does not disconnect existing sessions or disable a sender QR. Treat invitations and codes as private. Compare the displayed confirmation digits before approving.

The receiver sees the filenames and sizes before accepting. Optional previews share small thumbnails or text excerpts before acceptance. Previews are unverified. Received files can be unsafe to open, even if their contents match the sender's files.

NearDrop keeps local preferences, queued file references, verified transfer history and saved identities. Android stages outgoing content in app storage. Received files remain until deleted. Incomplete transfers use a hidden resume directory in the destination. Expired journal records are pruned when Receive opens. A user-selected destination can be accessible to other accounts or applications. Clear history, remove queued items and forget devices from the app as appropriate. Deleting history does not delete received files.

Live clipboard sync is opt-in on both ends. It reads changes, exchanges new items and replaces clipboard contents. The Android app must stay in front. Both ends can disconnect. Five idle minutes end the session. Sensitive content detection is imperfect. Stop syncing before copying secrets. Clipboard images may be cached and the operating system can retain its own history. Optional NearDrop text history holds up to 12 synced items in memory encrypted with a session key. Displaying or copying an item exposes its plaintext. History pins do not survive clearing, turning the feature off or exiting the app. Disconnecting alone does not clear history.

There is no automatic usage telemetry. The diagnostic export contains version, platform, local connection readiness, storage readiness and rounded free space. The on-screen diagnostics can also show local addresses. Share reports only with people you choose.

A manual release check or an optional startup check contacts GitHub. GitHub receives the request, network address and client information under its privacy terms. Startup checks are disabled by default and check for stable releases at most daily. Downloading an update requires another action. A matching GitHub digest confirms the downloaded bytes match the listed asset. Verify publisher signatures separately.
