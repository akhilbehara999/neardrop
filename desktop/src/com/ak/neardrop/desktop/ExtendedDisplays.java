package com.ak.neardrop.desktop;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.Desktop;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/**
 * Genuine extension capture, not a virtual monitor driver. An independently
 * extended display must already be connected (including a trusted virtual
 * display recognized by Windows), and the user explicitly selects it.
 * Never deploy a driver, modify display settings, or change the Windows topology.
 */
public final class ExtendedDisplays {
    private ExtendedDisplays() {}

    static final class Screen {
        final String id;
        final Rectangle bounds;
        Screen(String id, Rectangle bounds) {
            this.id = id;
            this.bounds = new Rectangle(bounds);
        }
    }

    private static boolean windows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
    }

    /** Show this guide whenever the user first selects "Extended monitor". */
    public static void showSetupGuide(Component parent) {
        Window owner = parent instanceof Window ? (Window) parent : SwingUtilities.getWindowAncestor(parent);
        JDialog dialog = new JDialog(owner, "NearDrop | Second display", Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel body = guidePanel();
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        actions.setOpaque(false);
        JButton settings = Design.button("Open Windows Display settings", "settings", true);
        JButton verify = Design.button("Refresh & verify", "laptop", false);
        JButton done = Design.button("Done", "close", false);
        JTextArea status = new JTextArea("No check yet. Set up your display, then verify.", 2, 40);
        status.setFont(Design.font(13, false));
        status.setForeground(Design.MUTED);
        status.setOpaque(false);
        status.setEditable(false);
        status.setFocusable(false);
        status.setWrapStyleWord(true);
        status.setLineWrap(true);
        settings.addActionListener(event -> {
            try { openWindowsDisplaySettings(); status.setText("Windows Display settings opened."); }
            catch (IOException e) { status.setText("Open Settings > System > Display manually."); }
        });
        verify.addActionListener(event -> {
            verify.setEnabled(false);
            status.setText("Checking active Windows display topology...");
            new SwingWorker<String, Void>() {
                @Override protected String doInBackground() {
                    if (!windows() || GraphicsEnvironment.isHeadless())
                        return "Windows display topology is unavailable in this environment.";
                    GraphicsEnvironment env = GraphicsEnvironment.getLocalGraphicsEnvironment();
                    for (GraphicsDevice device : env.getScreenDevices()) {
                        if (device.getIDstring().equals(env.getDefaultScreenDevice().getIDstring())) continue;
                        try {
                            if (isDedicatedExtension(device))
                                return "Independent secondary display detected. Ready to select.";
                        } catch (IOException e) { return e.getMessage(); }
                    }
                    return "No secondary display detected. Read step 2.";
                }
                @Override protected void done() {
                    if (!dialog.isDisplayable()) return;
                    verify.setEnabled(true);
                    try { status.setText(get()); }
                    catch (Exception e) { status.setText("Display check failed. Review Windows settings."); }
                }
            }.execute();
        });
        done.addActionListener(event -> dialog.dispose());
        actions.add(settings);
        actions.add(verify);
        actions.add(done);
        JPanel footer = Design.stack();
        status.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        footer.add(status);
        footer.add(Box.createVerticalStrut(8));
        footer.add(actions);
        JPanel root = new JPanel(new BorderLayout(12, 12));
        root.setBackground(Design.CREAM);
        root.setBorder(new EmptyBorder(20,20,20,20));
        JScrollPane scroll = new JScrollPane(body);
        scroll.setBorder(null);
        scroll.getViewport().setBackground(Design.CREAM);
        scroll.getVerticalScrollBar().setUnitIncrement(20);
        root.add(scroll, BorderLayout.CENTER);
        root.add(footer, BorderLayout.SOUTH);
        dialog.setContentPane(root);
        dialog.setMinimumSize(new Dimension(570, 410));
        dialog.setSize(740, 615);
        dialog.setLocationRelativeTo(parent);
        dialog.setVisible(true);
    }

    static JPanel guidePanel() {
        JPanel panel = Design.stack();
        panel.add(Design.label("Use your phone as a second display", 27, true));
        panel.add(Box.createVerticalStrut(6));
        panel.add(Design.label("Windows setup • Separate workspace, not a mirrored screen", 15, false));
        panel.add(Box.createVerticalStrut(16));
        String[][] steps = {
            {"1", "Open Windows Display settings", "Click Open Windows Display settings below. Use System > Display."},
            {"2", "Detect an additional monitor", "Windows must already recognize a second display. If it sees only one, use an installed trusted signed virtual-display driver or a GPU-compatible HDMI display emulator. NearDrop does not install a driver."},
            {"3", "Extend, don't duplicate", "Choose Extend these displays under Multiple displays. Apply and confirm. Select Identify to check which monitor is separate. Arrange the display positions."},
            {"4", "Verify and select the extra screen", "Return here and choose Refresh & verify. Press Done, refresh the display list if necessary, and select the non-primary monitor for casting."},
            {"5", "Connect the phone and start", "Join the same Wi-Fi or hotspot, open Cast > Receive on the phone, and pair privately. Confirm the selected display on Windows. Drag a window onto the second display to verify genuine extension."}
        };
        for (String[] step : steps) {
            JPanel card = Design.card(13);
            JPanel row = new JPanel(new BorderLayout(12, 4));
            row.setOpaque(false);
            JLabel badge = new JLabel(step[0], SwingConstants.CENTER);
            badge.setFont(Design.font(20, true));
            badge.setOpaque(true);
            badge.setBackground(Design.MINT);
            badge.setForeground(Design.TEAL);
            badge.setPreferredSize(new Dimension(44,44));
            JPanel copy = Design.stack();
            copy.add(Design.label(step[1], 16, true));
            JTextArea caption = new JTextArea(step[2]);
            caption.setFont(Design.font(13, false));
            caption.setForeground(Design.MUTED);
            caption.setOpaque(false);
            caption.setEditable(false);
            caption.setFocusable(false);
            caption.setLineWrap(true);
            caption.setWrapStyleWord(true);
            caption.setMinimumSize(new Dimension(260, 32));
            caption.setRows(step[0].equals("2") || step[0].equals("5") ? 4 : 3);
            copy.add(Box.createVerticalStrut(4));
            copy.add(caption);
            row.add(badge, BorderLayout.WEST);
            row.add(copy, BorderLayout.CENTER);
            card.add(row);
            card.setMaximumSize(new Dimension(Integer.MAX_VALUE,step[0].equals("2") || step[0].equals("5") ? 135 : 110));
            panel.add(card);
            panel.add(Box.createVerticalStrut(9));
        }
        return panel;
    }

    /** Read-only system settings shortcut; selection is performed by the user. */
    public static void openWindowsDisplaySettings() throws IOException {
        if (!windows()) throw new IOException("Extended display mode requires Windows.");
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create("ms-settings:display"));
                return;
            }
        } catch (IOException | RuntimeException ignored) {
            // Fixed, trusted URI only; no user-supplied command arguments.
        }
        new ProcessBuilder("cmd.exe", "/d", "/c", "start", "", "ms-settings:display").start();
    }

    /** Start-session check. Call off the Swing EDT: native query can take several seconds. */
    public static boolean isDedicatedExtension(GraphicsDevice selected) throws IOException {
        assertStillDedicated(selected);
        int[] counts = queryWindowsTopology();
        GraphicsDevice[] screens = GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices();
        validateTopology(counts[0], counts[1], screens.length);
        // Recheck after native query in case a display was removed in the interim.
        assertStillDedicated(selected);
        return true;
    }

    /**
     * Lightweight geometry guard for each captured frame. A retained device
     * object is not proof of an active display; re-enumerate active devices.
     * If capture is interrupted or layout changes, close the cast and let the
     * user reselect. Never fall back to capturing the primary desktop.
     */
    public static void assertStillDedicated(GraphicsDevice selected) throws IOException {
        if (!windows()) throw new IOException("Extended display mode requires Windows.");
        if (selected == null || GraphicsEnvironment.isHeadless())
            throw new IOException("No desktop display is available.");
        GraphicsEnvironment env = GraphicsEnvironment.getLocalGraphicsEnvironment();
        GraphicsDevice[] devices = env.getScreenDevices();
        List<Screen> screens = new ArrayList<>();
        boolean sameDevice = false;
        for (GraphicsDevice device : devices) {
            screens.add(new Screen(device.getIDstring(), device.getDefaultConfiguration().getBounds()));
            if (device == selected) sameDevice = true;
        }
        if (!sameDevice) throw new IOException("Selected monitor was removed or reconfigured. Refresh the display list.");
        validateLayout(screens, env.getDefaultScreenDevice().getIDstring(),
                selected.getIDstring(), selected.getDefaultConfiguration().getBounds());
    }

    static void validateTopology(int paths, int sources, int awtScreens) throws IOException {
        // Multiple active target paths using one source represent clone/mirror.
        // Reject ambiguous configurations rather than call a clone an extension.
        if (paths < 2 || sources < 2 || paths != sources || sources != awtScreens)
            throw new IOException("Select Extend these displays in Windows Settings; cloned, missing or ambiguous displays cannot be used as a separate monitor.");
    }

    static void validateLayout(List<Screen> screens, String primary, String chosen,
                               Rectangle selectedBounds) throws IOException {
        if (screens.size() < 2 || chosen.equals(primary))
            throw new IOException("Choose a non-primary display after enabling Extend these displays.");
        Screen selected = null;
        boolean primaryPresent = false;
        for (Screen s : screens) {
            if (s.id.equals(primary)) primaryPresent = true;
            if (s.id.equals(chosen)) {
                if (selected != null) throw new IOException("Duplicate display identity; refresh the display list.");
                selected = s;
            }
        }
        if (!primaryPresent || selected == null || !selected.bounds.equals(selectedBounds)
                || selected.bounds.isEmpty())
            throw new IOException("Selected monitor changed. Stop casting and refresh the display list.");
        for (Screen s : screens)
            if (s != selected && (s.bounds.isEmpty() || selected.bounds.intersects(s.bounds)))
                throw new IOException("Monitor bounds overlap or are invalid. Enable Extend and check display scaling.");
    }

    /**
     * QueryDisplayConfig(QDC_ONLY_ACTIVE_PATHS) is a read-only Win32 API.
     * Use built-in Windows PowerShell/.NET with in-process P/Invoke rather
     * than shipping a privileged executable or relying on WMI monitor names.
     * The fixed-size native structs below are sequential and used only to
     * obtain unique active source LUID+ID pairs; target data is not disclosed.
     */
    private static final String QUERY = """
        $ErrorActionPreference='Stop'
        Add-Type -TypeDefinition @'
        using System;
        using System.Collections.Generic;
        using System.Runtime.InteropServices;
        public static class NearDropDisplayTopology {
          [StructLayout(LayoutKind.Sequential)]
          struct LUID { public uint LowPart; public int HighPart; }
          [StructLayout(LayoutKind.Sequential)]
          struct Source { public LUID Adapter; public uint Id; public uint Mode; public uint Status; }
          [StructLayout(LayoutKind.Sequential)]
          struct Rational { public uint Numerator; public uint Denominator; }
          [StructLayout(LayoutKind.Sequential)]
          struct Target {
            public LUID Adapter; public uint Id; public uint Mode;
            public uint OutputTechnology; public uint Rotation; public uint Scaling;
            public Rational RefreshRate; public uint ScanLineOrdering;
            public int Available; public uint Status;
          }
          [StructLayout(LayoutKind.Sequential)]
          struct PathInfo { public Source SourceInfo; public Target TargetInfo; public uint Flags; }
          [DllImport("user32.dll")]
          static extern int GetDisplayConfigBufferSizes(uint flags, out uint paths, out uint modes);
          [DllImport("user32.dll")]
          static extern int QueryDisplayConfig(uint flags, ref uint paths, IntPtr pathInfo,
            ref uint modes, IntPtr modeInfo, IntPtr topology);
          public static string Read() {
            const uint ACTIVE = 2;
            const int INSUFFICIENT_BUFFER = 122;
            int pathSize = Marshal.SizeOf(typeof(PathInfo));
            if (pathSize != 72) throw new InvalidOperationException("Display path ABI mismatch");
            for (int retry = 0; retry < 3; retry++) {
              uint p, m;
              int result = GetDisplayConfigBufferSizes(ACTIVE, out p, out m);
              if (result != 0) throw new InvalidOperationException("Display configuration unavailable: "+result);
              if (p == 0 || p > 128 || m > 1024) throw new InvalidOperationException("Unexpected display count");
              IntPtr paths = IntPtr.Zero, modes = IntPtr.Zero;
              try {
                paths = Marshal.AllocHGlobal(checked((int)p * pathSize));
                modes = Marshal.AllocHGlobal(checked((int)Math.Max(m,1u) * 64));
                result = QueryDisplayConfig(ACTIVE, ref p, paths, ref m, modes, IntPtr.Zero);
                if (result == INSUFFICIENT_BUFFER) continue;
                if (result != 0) throw new InvalidOperationException("Display topology unavailable: "+result);
                var sources = new HashSet<string>();
                for (int i=0; i<(int)p; i++) {
                  var path = (PathInfo)Marshal.PtrToStructure(IntPtr.Add(paths,i*pathSize),typeof(PathInfo));
                  if ((path.Flags & 1u)==0u) throw new InvalidOperationException("Inactive display in query");
                  var s=path.SourceInfo;
                  sources.Add(s.Adapter.HighPart+":"+s.Adapter.LowPart+":"+s.Id);
                }
                return "NEARDROP_DISPLAY_TOPOLOGY:"+p+":"+sources.Count;
              } finally {
                if (paths!=IntPtr.Zero) Marshal.FreeHGlobal(paths);
                if (modes!=IntPtr.Zero) Marshal.FreeHGlobal(modes);
              }
            }
            throw new InvalidOperationException("Display configuration is changing");
          }
        }
        '@
        [NearDropDisplayTopology]::Read()
        """;

    private static int[] queryWindowsTopology() throws IOException {
        String root = System.getenv("SystemRoot");
        if (root == null) throw new IOException("Windows display query unavailable.");
        Path ps = Path.of(root, "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
        if (!Files.isRegularFile(ps)) throw new IOException("Windows display query unavailable.");
        Process process = new ProcessBuilder(ps.toString(), "-NoLogo", "-NoProfile", "-NonInteractive",
                "-Command", QUERY).redirectErrorStream(true).start();
        AtomicReference<String> output = new AtomicReference<>("");
        AtomicReference<IOException> readError = new AtomicReference<>();
        Thread reader = new Thread(() -> {
            try (InputStream stream = process.getInputStream()) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] buffer = new byte[1024];
                int n;
                while ((n = stream.read(buffer)) != -1) {
                    if (bytes.size() + n > 65536) throw new IOException("Display topology output too large.");
                    bytes.write(buffer, 0, n);
                }
                output.set(bytes.toString(StandardCharsets.UTF_8));
            } catch (IOException e) { readError.set(e); }
        }, "nd-display-query");
        reader.setDaemon(true);
        reader.start();
        try {
            if (!process.waitFor(10, TimeUnit.SECONDS)) throw new IOException("Windows display query timed out.");
            reader.join(1000);
            if (reader.isAlive() || process.exitValue() != 0 || readError.get() != null)
                throw new IOException("Windows could not verify the active display topology.");
            return parseTopology(output.get());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Display query interrupted.", e);
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    static int[] parseTopology(String raw) throws IOException {
        // Fixed protocol, no display names, paths, or other private OS details.
        String prefix = "NEARDROP_DISPLAY_TOPOLOGY:";
        int[] result = null;
        for (String line : raw.split("\\R")) {
            if (!line.strip().startsWith(prefix)) continue;
            if (result != null) throw new IOException("Ambiguous display topology output.");
            String[] fields = line.strip().substring(prefix.length()).split(":", -1);
            if (fields.length != 2 || !fields[0].matches("[0-9]{1,3}") || !fields[1].matches("[0-9]{1,3}"))
                throw new IOException("Malformed display topology output.");
            result = new int[]{ Integer.parseInt(fields[0]), Integer.parseInt(fields[1]) };
            if (result[0] > 128 || result[1] > result[0])
                throw new IOException("Invalid display topology.");
        }
        if (result == null) throw new IOException("Missing verified display topology.");
        return result;
    }
}
