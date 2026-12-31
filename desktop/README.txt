NearDrop 0.2.0 • Windows x64
=====================
Private local file transfer for Windows and Android.
No account, server or internet connection is required once installed.

1. Extract the entire ZIP to one folder (do not run inside the ZIP).
2. Double-click NearDrop.cmd. A bundled Windows x64 Java runtime is used when
   supplied; otherwise install Java 17+ and keep the lib folder beside the JAR.
3. Connect the devices to the same Wi-Fi network or phone/PC hotspot.
   Mobile data and internet can be off. Guest Wi-Fi isolation may prevent
   device-to-device traffic. Choose the Wi-Fi/hotspot IPv4 address in Receive.
4. Receiver: choose a folder, click Start receiving. Scan its QR from Android,
   copy the code to the sender manually, or export the QR as an image and import
   it on another Windows computer. Keep the code private. Pairings expire
   after one hour or when you stop Receive. Accept every new incoming file.
5. Sender: paste code (or import QR image), choose or drop files, then Start transfer.
   Progress is shown per file. If interrupted, retry using the same files and
   the same active receiver session. The receiver retains verified chunks
   until the session ends. Cancel on the sending device can be delayed while
   it is connecting or waiting for the receiver to respond; Stop receiving
   closes the connection. Completed files are never overwritten.
6. Windows Firewall may ask for Java local-network access. Allow Private
   networks only if you trust the network; do not expose NearDrop publicly.

NearDrop uses encrypted TLS with the QR's certificate fingerprint, an
ephemeral secret, and chunk and full-file integrity checks. The QR is a
temporary pairing credential. Never publish its text or screenshot.
Transfer speed depends on Wi-Fi hardware, network conditions and disk
performance. The bundled Temurin runtime licenses and notices are included
in its runtime/ directory; library JARs carry their original notices.

The Windows physical-device build has not yet been verified. The Java
application and protocol have been built/tested in the development environment.
