# NearDrop 0.6.2 verification

## Automated checks

- Android 15 Robolectric in two sizes and themes. Checked the three Settings switches, picker intent, file review, sender QR decoding, receiver actions and retention of a clipboard link across Back.
- Windows Swing headless tests at six widths. Checked the three Home buttons, three Settings checkboxes, separate clipboard and file invitation states, progress, dark mode and navigation.
- The four APKs report the application label NearDrop, version 0.6.2 and version code 12. Verified signatures against the existing preview certificate, alignment and archive contents.
- Verified the portable JAR and compared the extracted Windows installer payload byte for byte with the staged files. Windows Setup is unsigned.
- Local network tests cover sender QR and PIN, approval and rejection, file delivery, clipboard text and PNG exchange, pause and resume. Loopback cannot predict Wi-Fi throughput.

## Physical checks still needed

1. Upgrade on a phone with the earlier preview. Verify the launcher reads NearDrop and saved files are available.
2. Install and uninstall Windows Setup on Windows 10 and 11. Check Explorer sharing, keyboard navigation, high DPI and reduced motion.
3. On the same Wi-Fi or hotspot, transfer files both ways. Test six digits, camera scanning and QR import. Decline one request. Compare hashes after resuming an interrupted transfer.
4. Choose Send → Sync clipboard on Windows, then on Android. Scan the PC QR, compare digits, and approve on both devices. Try text and photos in both directions.
5. Press Back, lock and unlock the phone, and switch apps. Verify clipboard access pauses without focus and that the latest copy can sync on return. Test Disconnect and the five-minute idle timeout.
6. Repeat with camera permission denied, firewall restrictions, Wi-Fi changes and multiple network adapters. Confirm QR codes and clipboard content stay out of shared diagnostics.
