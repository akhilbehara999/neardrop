# Phone as a genuine extended Windows display (preview)

NearDrop can cast a **separate Windows display that is already active** to the Android viewer on the same local network. It is not duplicating your primary desktop when Extended monitor mode succeeds. Windows must first recognize an independently extended secondary display; NearDrop itself does not currently add a virtual monitor.

## Activation guide

1. Open Cast on Windows and select Extended monitor. The built-in five-step guide opens.
2. Open **Settings > System > Display**. Under Multiple displays, detect the extra monitor if necessary. If Windows only recognizes one display, connect an additional physical display / GPU-compatible HDMI display emulator, or independently obtain and install a trusted, appropriately signed virtual-display driver. NearDrop does not download, bundle, install or enable one.
3. Choose **Extend these displays**, apply and confirm. Use Identify to distinguish the screens, and arrange positions.
4. Return to the NearDrop guide and press **Refresh & verify**. Close the guide, refresh the cast display list if needed, then select the non-primary screen.
5. Connect both devices over Wi-Fi or hotspot, start the phone's Cast receiver, pair privately and approve the cast. Drag a window to the additional desktop while leaving a different window visible on the laptop's primary screen. The phone must show the additional desktop only.
6. Stop the cast explicitly after use. Change display topology in Windows only after stopping.

Do not disable Secure Boot, driver signature enforcement, or endpoint security to install a display driver. Obtain any separate driver directly from a publisher you trust, verify its Windows signature, OS/GPU compatibility and recovery instructions, and review any admin prompt yourself. The optional HDMI display emulator needs no NearDrop-specific driver.

## What the implementation verifies

- Native `QueryDisplayConfig(QDC_ONLY_ACTIVE_PATHS)` verifies at least two unique active desktop sources, with one active target per source and consistent AWT device count. A clone/mirror source is rejected, not renamed "extended".
- AWT checks a non-primary, current device with nonempty, disjoint geometry. The cast sender must use that device with `Robot(GraphicsDevice)`, capture its own bounds and stop on disappearance/reconfiguration rather than falling back to the primary display.
- Mixed-DPI overlaps, ambiguous multi-monitor layouts, non-console sessions, unavailable APIs, disabled Windows PowerShell or blocked local P/Invoke can cause conservative rejection. Try regular Windows desktop mode with non-overlapping screen arrangement and matching display scaling. Normal mirroring remains a separately labeled feature.
- The read-only Windows query uses the built-in Windows PowerShell executable and a fixed C# P/Invoke routine for User32 APIs. It has a bounded output, timeout, retries only the documented buffer-race condition, and does not call a display mutation API. No credentials, target names, device paths or frame contents are output by the topology check.
- Nothing in the guide changes system display settings, installs a driver, remotely controls Windows, or enables capture without explicit user action.

## Production blocker: creating a software-only monitor

The Microsoft Indirect Display Driver (IddCx/UMDF) model is the supported driver framework for virtual monitors. A native NearDrop-branded IddCx driver, tested against the intended Windows/GPU versions, could make a single-monitor system create a second display without accessories. Its complete PnP package, WDK build, appropriate driver signing, installation and removal with administrator approval, and Secure Boot / memory integrity compatibility must be validated on Windows. The official IddCx sample alone is not a certified or production-ready driver; it does not implement a finished network display product. This release does **not** ship a working auto-created virtual display driver.

Official Microsoft references:
- [Indirect display driver model overview](https://learn.microsoft.com/en-us/windows-hardware/drivers/display/indirect-display-driver-model-overview)
- [IddCx official sample](https://learn.microsoft.com/en-us/samples/microsoft/windows-driver-samples/indirect-display-driver-sample/)
- [Driver signing requirements](https://learn.microsoft.com/en-us/windows-hardware/drivers/dashboard/code-signing-reqs)
- [Signing options including HLK, attestation and preproduction](https://learn.microsoft.com/en-us/windows-hardware/drivers/dashboard/driver-signing-offerings)
- [QueryDisplayConfig](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-querydisplayconfig)
- [Display topology and clone examples](https://learn.microsoft.com/en-us/windows-hardware/drivers/display/ccd-example-code)

## Testing

`tests/ExtendedDisplaySmoke.java` (package com.ak.neardrop.desktop) exercises independent and negative-position monitor selections, primary/clone/overlap/missing/empty/reconfigured monitor rejection, duplicate ID rejection, topology count mismatches, malformed/ambiguous native outputs, non-Windows fail-closed, and renders the actual guide panel headlessly. 25 assertions passed in Linux with Java source/target 17.

Pending real Windows / Android QA:
- Single monitor only: guide explains missing display and casting as an extension is refused.
- Connect/activate a second source (physical/dummy or independently trusted signed virtual display). Verify and cast its different application window; primary display remains unchanged.
- Clone/Duplicate mode: refuse extension.
- Remove/reconfigure selected display during cast: stop, never silently switch to primary; repeat with a freshly paired receiver.
- Test Windows 10 and 11, mixed DPI, display to left of primary, portrait phone viewer, lock-screen behavior, stop buttons, network failure, latency and disconnected peer.
- The native Windows PowerShell/User32 API, actual extended output, hardware capture, Android display and driver installation have not been executed in this Linux test environment.
