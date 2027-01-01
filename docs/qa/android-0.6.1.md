# NearDrop 0.6.1 Android preview

The Windows client stays at 0.6.0. Use two devices on the same Wi-Fi or hotspot.

## Automated coverage

- Android 15 Robolectric tests at 320 dp and 384 dp check the file picker intent, selection, pairing, code entry, and Back with an active link. ZXing decodes the file and clipboard QR images from rendered screens with synthetic invitations.
- Local socket tests cover sender QR and PIN pairing, file delivery, two-way text and PNG exchange, consent, deferred clipboard updates, and concurrent offers.

## Physical checks still needed

1. Choose **Send → Browse files**, select two files, and tap **Send**. Check that the invitation appears only after Send. Try **Receive → Enter code** and repeat with **Receive → Scan QR**. Compare the verification code before approving. Verify the received files.
2. Test camera permission denial, flashlight, low light, and code entry from the scanner. Check the selected network on a phone with Wi-Fi and mobile data active.
3. Open **Send → Sync clipboard**. Scan the QR from the other phone and approve on both devices. Press Back to return home and check the linked status. Try copying text and sharing one photo through **Share → NearDrop → Copy and sync**.
4. With Windows 0.6.0, try starting the connection on Windows and scanning from Android. Verify clipboard changes in each direction, including after locking and unlocking the phone. Android clipboard access requires NearDrop to regain focus. Test disconnect and the five-minute idle timeout.
5. Interrupt the network and restart the app. Confirm that a lost connection requires fresh consent. Android may end the process while the app is in the background.
