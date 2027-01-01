NearDrop 0.4.1 • Windows x64
============================
Private local file transfer for Windows and Android. No account or Internet needed.

1. Extract this entire ZIP into one folder. Double-click NearDrop.cmd.
2. Connect both devices to the same Wi-Fi or phone/PC hotspot. No Internet needed.
   Windows Firewall may request Java access; allow Private networks only if trusted.
   Open Settings > Network setup guide for operating system shortcuts.
3. Receiver: pick a local IPv4 address and destination; click Start receiving.
   Scan QR on Android, copy a private pairing code, or Find devices on sender.
   Nearby discovery: type the receiver's displayed 12-digit hexadecimal code on
   the sender; receiver must match the sender's 8-digit request code and approve.
4. Sender: choose/drop files, pair, then Start transfer. Receiver approves the
   exact file manifest. SHA-256 verifies each chunk and the final file.
5. Pause or interrupt a transfer as needed. Pending queue is saved locally.
   Pair again after a restart and retry unchanged files; receiver keeps verified
   partial data for up to 7 days. Different final files require an explicit Replace choice. A source that
   changed or moved must be selected again.
6. Transfers shows verified receipts; select to open a file or folder.
   Settings includes dark appearance and opt-in adaptive parallel sending.
   Parallel mode can use multiple streams for separate large files; speed varies
   according to actual network and storage. It is off by default.

NearDrop communicates locally only. Temporary pairing codes hold credentials;
never publish them. No pairing credentials are saved in transfer history or queue.
Host protocol and desktop UI tests passed; actual Windows/Android devices,
Wi-Fi/hotspot interoperability and network-specific performance remain untested.
Bundled Windows x64 Temurin Java runtime licenses are in its runtime/ directory.
