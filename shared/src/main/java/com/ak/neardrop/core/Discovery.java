package com.ak.neardrop.core;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.charset.CodingErrorAction;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.*;

/**
 * Local-only, explicitly enabled Nearby discovery for NearDrop. Discovery datagrams
 * are UNTRUSTED hints, and never contain the transfer session token, the transfer
 * endpoint, PIN or pairing payload. Six-digit pairing authenticates the pinned TLS
 * endpoint with J-PAKE. Legacy fingerprint and saved identity checks remain separate.
 * The receiver then explicitly approves that individual sender request after
 * comparing the sender's fresh request code. Only that TLS channel may return a
 * temporary transfer pairing. QR pairing remains independent of discovery.
 *
 * Network: IPv4 UDP broadcast query / unicast reply plus a temporary TLS socket on
 * the selected private address. No DNS lookup of remote names or Internet services.
 */
public final class Discovery {
    public static final int UDP_PORT = 44837;
    private static final int MAX_PACKET = 512, MAX_DEVICES = 48, MAX_NAME_BYTES = 128;
    private static final int HANDSHAKE_MS = 6000, APPROVAL_MS = 30000;
    private static final long LIFETIME_NS = TimeUnit.HOURS.toNanos(1);
    private static final long REPLY_INTERVAL_NS = TimeUnit.MILLISECONDS.toNanos(500);
    private static final String QUERY = "ND-D1|FIND|", REPLY = "ND-D1|HERE|", MAGIC = "ND-D1-PAIR";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String PIN_MAGIC = "ND-D2-PIN";

    public static String sixDigits() {
        return String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1000000));
    }


    private Discovery() {}
    private static final int SEND_PORT=44839;
    private static final String JOIN="ND-JOIN-1", DIRECT="ND-SCAN-2";
    public static boolean directQR(String code){
        return code!=null&&(code.startsWith("NDS2|")||code.startsWith("NDC2|"));
    }
    public static Advertiser invite(InetAddress address,String name,Approval approval,
                                     java.util.function.Consumer<Pairing> connected)throws Exception{
        return new Advertiser(null,safeName(name),approval,null,address,Objects.requireNonNull(connected));
    }
    public static List<Nearby> senders(int timeout)throws IOException{
        return scan(timeout,null,SEND_PORT);
    }
    public static void join(Pairing receiver,String name,Nearby sender,String code,String request,AtomicBoolean cancel)throws Exception{
        boolean direct=directQR(code);
        if(direct||code!=null && code.startsWith("NDS1|")){
            if(code.length()>256)throw new IOException("Invalid QR");
            String[] fields=code.split("[|]",-1);
            if(fields.length!=5)throw new IOException("Invalid QR");
            sender=new Nearby("Sender",fields[1],Integer.parseInt(fields[2]),fields[3]);
            code=fields[4];
            if(direct&&!Pairing.hex64(code))throw new IOException("Invalid invitation");
        }
        if(code==null||!direct&&!code.matches("[0-9]{6}"))throw new IOException("Enter six digits");
        List<Nearby> choices=sender==null?senders(1350):Collections.singletonList(sender);
        int attempts=0;
        for(Nearby candidate:choices){
            if(cancelled(cancel)||++attempts>6)break;
            try{
                exchange(candidate,name,request,cancel,code,Objects.requireNonNull(receiver));
                return;
            }catch(IOException failure){if(sender!=null)throw failure;}
        }
        throw new IOException("Check the sender code and network.");
    }


    /** UI callback, invoked on a bounded worker, not the UI thread. Do not approve
     * based on a device name. Display requestCode (six digits, eight on older builds), have the receiver
     * compare it with the sender's screen, and require an explicit approval tap.
     * Return false on timeout, stop, denial or interruption. */
    public interface Approval {
        boolean approve(String senderName, String senderHost, String requestCode);
    }

    /** Unverified advertisement; only connect() with the out-of-band code can
     * establish the temporary trusted channel. Never display a derived verification
     * code from this object in the sender UI; prompt the user to type the receiver's. */
    public static final class Nearby {
        public final String name, host, fingerprint;
        public final int port;

        Nearby(String name, String host, int port, String fingerprint) {
            if (!Pairing.localIpv4(host) || port < 1024 || port > 65535 || !Pairing.hex64(fingerprint))
                throw new IllegalArgumentException("Invalid or non-local discovery endpoint");
            this.name = safeName(name);
            this.host = host;
            this.port = port;
            this.fingerprint = fingerprint.toLowerCase(Locale.ROOT);
        }

        @Override public String toString() { return name + " · " + host; }
    }

    /** Start discoverable mode only while the user has explicitly started Receive.
     * Close it together with the corresponding transfer receiver. Failure to bind the
     * nearby port leaves QR/manual Receive available. */
    public static Advertiser advertise(Pairing pairing, String visibleName, Approval approval) throws Exception {
        return new Advertiser(Objects.requireNonNull(pairing), safeName(visibleName), Objects.requireNonNull(approval), null);
    }

    /** Optional persistent device identity; never pass a public/shared folder. Still
     * explicitly starts Receive and requires both pairing and file-level consent. */
    public static Advertiser advertise(Pairing pairing,String visibleName,Approval approval,File privateIdentityDir)throws Exception{
        return new Advertiser(Objects.requireNonNull(pairing),safeName(visibleName),Objects.requireNonNull(approval),
                Objects.requireNonNull(privateIdentityDir));
    }

    public static final class Advertiser implements AutoCloseable {
        private final java.util.function.Consumer<Pairing> connected;
        // The QR carries an independent one-time secret, never advertised over UDP.
        private volatile String scanSecret;
        private volatile long scanDeadline;
        private final AtomicBoolean redeemed=new AtomicBoolean();
        public synchronized String directInvitation(boolean clipboard){
            if(connected==null||redeemed.get())throw new IllegalStateException();
            if(scanSecret==null){
                byte[] secret=new byte[32];RANDOM.nextBytes(secret);
                scanDeadline=System.nanoTime()+TimeUnit.MINUTES.toNanos(5);
                scanSecret=TransferEngine.hex(secret);
            }
            return (clipboard?"NDC2|":"NDS2|")+boundAddress.getHostAddress()+"|"+pairServer.getLocalPort()+"|"+fingerprint+"|"+scanSecret;
        }
        public String invitation(){
            if(connected==null)throw new IllegalStateException();
            return "NDS1|"+boundAddress.getHostAddress()+"|"+pairServer.getLocalPort()+"|"+fingerprint+"|"+pin;
        }
        private final Pairing pairing;
        private final String pin = nextPin();
        private static String previousPin;
        private static synchronized String nextPin(){
            String next;
            do{next=sixDigits();}while(next.equals(previousPin));
            previousPin=next;
            return next;
        }
        private int failures;
        public String pin() { return pin; }
        private final Approval approval;
        private final String fingerprint, deviceName;
        private final InetAddress boundAddress;
        private final int networkPrefix;
        private final SSLServerSocket pairServer;
        private final DatagramSocket udpListener, udpReply;
        private volatile boolean visible=true;
        public void visible(boolean on){visible=on;}
        private final AtomicBoolean closed = new AtomicBoolean(false);
        private final long expires = System.nanoTime() + LIFETIME_NS;
        // No unbounded approval queue: one task at a time, and no UI callback after close.
        private final ExecutorService approvalWorker = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                new SynchronousQueue<Runnable>(), daemonFactory("NearDrop pairing approval"));
        private final Thread udpThread, pairThread;
        private volatile SSLSocket activeSocket;
        private volatile Future<Boolean> activeApproval;

        private Advertiser(Pairing pairing, String name, Approval approval, File privateIdentityDir) throws Exception {
            this(pairing,name,approval,privateIdentityDir,InetAddress.getByName(pairing.host),null);
        }
        private Advertiser(Pairing pairing,String name,Approval approval,File privateIdentityDir,
                           InetAddress local,java.util.function.Consumer<Pairing> connected)throws Exception {
            this.connected=connected;
            this.pairing = pairing;
            this.approval = approval;
            this.deviceName = name;
            TlsIdentity identity = privateIdentityDir==null ? TlsIdentity.fresh() : TlsIdentity.stable(privateIdentityDir);
            fingerprint = identity.fingerprint;
            boundAddress = local;
            networkPrefix = selectedSubnet(local);
            SSLServerSocket tcp = null;
            DatagramSocket rx = null, tx = null;
            try {
                tcp = (SSLServerSocket) identity.context.getServerSocketFactory().createServerSocket();
                tcp.setReuseAddress(false);
                tcp.bind(new InetSocketAddress(local, 0), 4);
                tcp.setSoTimeout(500);
                TlsIdentity.tlsOnly(tcp);
                // Broadcast queries arrive on wildcard, but reply from the exact address
                // on which the temporary TLS and transfer endpoints are listening.
                rx = new DatagramSocket(null);
                rx.setReuseAddress(false);
                rx.bind(new InetSocketAddress(connected==null?UDP_PORT:SEND_PORT));
                rx.setSoTimeout(500);
                tx = new DatagramSocket(new InetSocketAddress(local, 0));
            } catch (Exception e) {
                if (tcp != null) try { tcp.close(); } catch (IOException ignored) {}
                if (rx != null) rx.close();
                if (tx != null) tx.close();
                approvalWorker.shutdownNow();
                throw e;
            }
            pairServer = tcp;
            udpListener = rx;
            udpReply = tx;
            udpThread = daemonFactory("NearDrop discovery responder").newThread(this::udpLoop);
            pairThread = daemonFactory("NearDrop pairing listener").newThread(this::pairLoop);
            udpThread.start();
            pairThread.start();
        }

        /** Show only on the receiver screen. 48-bit fingerprint prefix; type the
         * displayed value on the sender. Full fingerprint is always TLS-pinned. */
        public String verificationCode() {
            String s = fingerprint.substring(0, 12).toUpperCase(Locale.ROOT);
            return s.substring(0, 4) + "-" + s.substring(4, 8) + "-" + s.substring(8, 12);
        }

        public boolean isActive() { return !closed.get() && System.nanoTime() < expires && (scanSecret==null||System.nanoTime()<scanDeadline); }

        private void udpLoop() {
            // Strictly bounded local response rate and memory. Reject off-subnet,
            // public source addresses and oversized packets.
            LinkedHashMap<String, Long> lastReplies = new LinkedHashMap<>();
            long windowStart = System.nanoTime();
            int replies = 0;
            byte[] buf = new byte[MAX_PACKET + 1];
            try {
                while (isActive()) {
                    DatagramPacket packet = new DatagramPacket(buf, buf.length);
                    try {
                        udpListener.receive(packet);
                        if (!visible || packet.getLength() > MAX_PACKET || !sameSubnet(boundAddress, packet.getAddress(), networkPrefix)
                                || packet.getPort() < 1024) continue;
                        String query = new String(buf, 0, packet.getLength(), StandardCharsets.US_ASCII);
                        String nonce = queryNonce(query);
                        if (nonce == null) continue;
                        long now = System.nanoTime();
                        if (now - windowStart >= TimeUnit.SECONDS.toNanos(1)) {
                            replies = 0;
                            windowStart = now;
                        }
                        String host = packet.getAddress().getHostAddress();
                        Long last = lastReplies.get(host);
                        if (replies >= 24 || (last != null && now - last < REPLY_INTERVAL_NS)) continue;
                        if (lastReplies.size() >= 128 && last == null)
                            lastReplies.remove(lastReplies.keySet().iterator().next());
                        lastReplies.put(host, now);
                        replies++;
                        byte[] data = response(nonce, deviceName, pairServer.getLocalPort(), fingerprint)
                                .getBytes(StandardCharsets.US_ASCII);
                        udpReply.send(new DatagramPacket(data, data.length, packet.getAddress(), packet.getPort()));
                    } catch (SocketTimeoutException ignored) {} catch (IOException e) {
                        if (!isActive()) break;
                        // A transient network/address change must not silently disclose
                        // any data. Stop discovery; QR/manual fallback remains available.
                        break;
                    }
                }
            } finally { close(); }
        }

        private void pairLoop() {
            // Limit short unauthenticated TLS requests, even if other LAN clients
            // know the advertised fingerprint. Receiver approval remains mandatory.
            LinkedHashMap<String, Integer> attempts = new LinkedHashMap<>();
            long windowStart = System.nanoTime();
            int totalAttempts = 0;
            try {
                while (isActive()) {
                    try (SSLSocket socket = (SSLSocket) pairServer.accept()) {
                        activeSocket = socket;
                        if (!isActive() || !sameSubnet(boundAddress, socket.getInetAddress(), networkPrefix)) continue;
                        long now = System.nanoTime();
                        if (now - windowStart >= TimeUnit.MINUTES.toNanos(1)) {
                            failures=0;
                            attempts.clear();
                            totalAttempts = 0;
                            windowStart = now;
                        }
                        String host = socket.getInetAddress().getHostAddress();
                        Integer count = attempts.get(host);
                        if (totalAttempts >= 24 || (count != null && count >= 6)) continue;
                        totalAttempts++;
                        attempts.put(host, count == null ? 1 : count + 1);
                        try {
                            socket.setSoTimeout(HANDSHAKE_MS);
                            TlsIdentity.tlsOnly(socket);
                            socket.startHandshake();
                            handleRequest(socket, host);
                        } catch (IOException | RuntimeException ignored) {
                            // Never log credentials, raw requests or arbitrary peer data.
                        } finally { activeSocket = null; }
                    } catch (SocketTimeoutException ignored) {} catch (IOException e) {
                        // Socket closure / bind address invalidation ends discovery.
                        break;
                    } finally { activeSocket = null; }
                }
            } finally { close(); }
        }

        private void handleRequest(SSLSocket socket, String host) throws IOException {
            DataInputStream in = new DataInputStream(socket.getInputStream());
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            String protocol = readText(in, 24);
            boolean direct=DIRECT.equals(protocol);
            if ((!visible&&connected==null)||(connected!=null)!=(JOIN.equals(protocol)||direct))return;
            if(direct){
                if(scanSecret==null||redeemed.get()||!isActive())return;
                String secret=readText(in,64);
                if(!MessageDigest.isEqual(scanSecret.getBytes(StandardCharsets.US_ASCII),secret.getBytes(StandardCharsets.US_ASCII)))return;
            }else if (PIN_MAGIC.equals(protocol)||JOIN.equals(protocol)) {
                if (failures >= 5) return;
                failures++;
                PinExchange.verify(in,out,true,pin,fingerprint);
                failures=0;
            } else if (!MAGIC.equals(protocol)) return;
            String name = safeName(readText(in, MAX_NAME_BYTES));
            String requestCode = readText(in, 8);
            if (!validRequestCode(requestCode) || !isActive()) return;

            Pairing destination=connected==null?null:Pairing.parse(readText(in,MAX_PACKET));
            if(destination!=null&&!host.equals(destination.host))return;
            boolean allowed = direct;
            Future<Boolean> future = null;
            if(!direct)try {
                future = approvalWorker.submit(() -> isActive() && approval.approve(name, host, requestCode));
                activeApproval = future;
                allowed = Boolean.TRUE.equals(future.get(APPROVAL_MS, TimeUnit.MILLISECONDS));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException | TimeoutException | RejectedExecutionException ignored) {
                // Deny by default when the UI is unavailable, busy or times out.
            } finally {
                if (future != null && !future.isDone()) future.cancel(true);
                activeApproval = null;
            }
            if (!isActive() || !allowed || (scanSecret!=null&&!redeemed.compareAndSet(false,true))) {
                out.writeByte(0);
                out.flush();
                return;
            }
            // No secret was sent until the pinned TLS exchange and a fresh,
            // explicit approval. The actual transfer endpoint is returned here.
            out.writeByte(1);
            if(connected==null)writeText(out, pairing.encode(), MAX_PACKET);
            else { out.flush(); connected.accept(destination); }
            out.flush();
        }

        @Override public void close() {
            if (!closed.compareAndSet(false, true)) return;
            udpListener.close();
            udpReply.close();
            try { pairServer.close(); } catch (IOException ignored) {}
            SSLSocket active = activeSocket;
            if (active != null) try { active.close(); } catch (IOException ignored) {}
            Future<Boolean> pending = activeApproval;
            if (pending != null) pending.cancel(true);
            approvalWorker.shutdownNow();
            udpThread.interrupt();
            pairThread.interrupt();
        }
    }

    /** Bounded worker-thread discovery. Stops after timeout, cancellation or interrupt.
     * Existing nearby results expire immediately and must be scanned again as needed. */
    public static List<Nearby> scan(int timeoutMillis) throws IOException {
        return scan(timeoutMillis, null);
    }

    public static List<Nearby> scan(int timeoutMillis, AtomicBoolean cancelled) throws IOException {
        return scan(timeoutMillis,cancelled,UDP_PORT);
    }

    private static List<Nearby> scan(int timeoutMillis,AtomicBoolean cancelled,int port)throws IOException {
        if (timeoutMillis < 200 || timeoutMillis > 5000) throw new IllegalArgumentException("Discovery timeout must be 200–5000 ms");
        if (cancelled(cancelled)) return Collections.emptyList();
        byte[] nonceBytes = new byte[16];
        RANDOM.nextBytes(nonceBytes);
        String nonce = TransferEngine.hex(nonceBytes);
        byte[] query = (QUERY + nonce).getBytes(StandardCharsets.US_ASCII);
        Map<String, Nearby> results = new LinkedHashMap<>();
        Set<InetAddress> destinations = localBroadcasts();
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        long nextQuery = Long.MIN_VALUE;
        byte[] buf = new byte[MAX_PACKET + 1];
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            socket.setSoTimeout(120);
            while (!cancelled(cancelled) && System.nanoTime() < deadline && results.size() < MAX_DEVICES) {
                long now = System.nanoTime();
                if (nextQuery == Long.MIN_VALUE || now >= nextQuery) {
                    nextQuery = now + TimeUnit.MILLISECONDS.toNanos(650);
                    for (InetAddress dst : destinations) {
                        try { socket.send(new DatagramPacket(query, query.length, dst, port)); }
                        catch (IOException ignored) {} // another interface may still work
                    }
                }
                DatagramPacket packet = new DatagramPacket(buf, buf.length);
                try {
                    socket.receive(packet);
                    if (packet.getLength() > MAX_PACKET) continue;
                    Nearby near = parseResponse(new String(buf, 0, packet.getLength(), StandardCharsets.US_ASCII),
                            nonce, packet.getAddress());
                    if (near != null) results.put(near.host + ":" + near.port + ":" + near.fingerprint, near);
                } catch (SocketTimeoutException ignored) {}
            }
        }
        return new ArrayList<>(results.values());
    }

    /** Fresh sender request code. Display this on the sender while connect() waits
     * for the receiver to compare the same digits and approve. */
    public static String newRequestCode() {
        return String.format(Locale.ROOT, "%08d", RANDOM.nextInt(100000000));
    }

    /** Connect to a discovered candidate only after the user independently types the
     * receiver's 12-character code. Throws rather than falling back to an unpinned
     * connection. Blocking call: run on a worker thread. */
    public static Pairing connect(Nearby nearby, String typedReceiverCode, String senderName, String requestCode)
            throws Exception {
        return connect(nearby, typedReceiverCode, senderName, requestCode, null);
    }

    public static Pairing connect(Nearby nearby, String typedReceiverCode, String senderName, String requestCode,
                                  AtomicBoolean cancelled) throws Exception {
        return connectVerified(nearby,typedReceiverCode,senderName,requestCode,cancelled).pairing;
    }

    /** Proof object constructed only after full certificate pin verification and
     * recipient approval. Save this object only after the user explicitly consents. */
    public static final class VerifiedConnection {
        public final Pairing pairing;
        public final String name,fingerprint;
        private VerifiedConnection(Pairing pairing,Nearby nearby){
            this.pairing=pairing;name=nearby.name;fingerprint=nearby.fingerprint;
        }
    }

    public static VerifiedConnection connectVerified(Nearby nearby,String typedReceiverCode,String senderName,
            String requestCode,AtomicBoolean cancelled)throws Exception{
        Objects.requireNonNull(nearby, "nearby");
        // Code is obtained from the receiver's physical screen, never from UDP.
        String typed = typedReceiverCode == null ? "" :
                typedReceiverCode.toLowerCase(Locale.ROOT).replace("-", "").replace(" ", "");
        if (!typed.matches("[0-9a-f]{12}") || !MessageDigest.isEqual(
                typed.getBytes(StandardCharsets.US_ASCII),
                nearby.fingerprint.substring(0, 12).getBytes(StandardCharsets.US_ASCII)))
            throw new SecurityException("Receiver verification code does not match. Check the receiver screen or use QR.");
        return new VerifiedConnection(connectPinned(nearby,senderName,requestCode,cancelled),nearby);
    }

    /** Saved full fingerprint replaces retyping the verification code, but NEVER
     * skips the receiver's live request-code comparison or file-level consent. */
    public static Pairing connectTrusted(Nearby nearby,TrustedDevices devices,String senderName,
            String requestCode,AtomicBoolean cancelled)throws Exception{
        if(!Objects.requireNonNull(devices).matches(Objects.requireNonNull(nearby)))
            throw new SecurityException("Device identity is not saved or has changed. Verify its current code.");
        return connectPinned(nearby,senderName,requestCode,cancelled);
    }
    private static Pairing connectPinned(Nearby nearby,String senderName,String requestCode,
            AtomicBoolean cancelled)throws Exception{
        return exchange(nearby,senderName,requestCode,cancelled,null,null);
    }

    public static VerifiedConnection byPin(Nearby selected,String pin,String sender,String request,
            AtomicBoolean cancelled) throws Exception {
        if (pin==null || !pin.matches("[0-9]{6}")) throw new IOException("Enter six digits");
        List<Nearby> devices = selected==null ? scan(1350,cancelled,UDP_PORT)
                : Collections.singletonList(selected);
        int tried=0;
        for (Nearby candidate:devices) {
            if (cancelled(cancelled) || ++tried>6) break;
            try {
                Pairing result=exchange(candidate,sender,request,cancelled,pin,null);
                return new VerifiedConnection(result,candidate);
            } catch (IOException failed) {
                if (selected!=null) throw failed;
            }
        }
        throw new IOException("Check the code and Wi-Fi. Wait a minute after five failed attempts or use QR.");
    }

    private static Pairing exchange(Nearby nearby,String senderName,String requestCode,AtomicBoolean cancelled,
                                    String pin,Pairing receiver)throws Exception{
        if (!validRequestCode(requestCode)) throw new IllegalArgumentException("Invalid sender request code");
        if (!Pairing.localIpv4(nearby.host)) throw new IllegalArgumentException("Non-local discovery endpoint");
        if (cancelled(cancelled)) throw new InterruptedIOException("Pairing cancelled");
        SSLContext pinned = TlsIdentity.pinnedClient(nearby.fingerprint);
        try (SSLSocket socket = (SSLSocket) pinned.getSocketFactory().createSocket()) {
            if(receiver!=null)socket.bind(new InetSocketAddress(InetAddress.getByName(receiver.host),0));
            socket.connect(new InetSocketAddress(InetAddress.getByName(nearby.host), nearby.port), HANDSHAKE_MS);
            socket.setSoTimeout(HANDSHAKE_MS);
            TlsIdentity.tlsOnly(socket);
            socket.startHandshake();
            if (cancelled(cancelled)) throw new InterruptedIOException("Pairing cancelled");
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            DataInputStream in = new DataInputStream(socket.getInputStream());
            boolean direct=receiver!=null&&pin!=null&&Pairing.hex64(pin);
            writeText(out, direct?DIRECT:receiver!=null?JOIN:pin==null?MAGIC:PIN_MAGIC, 24);
            if(direct)writeText(out,pin,64);
            out.flush();
            if(pin!=null&&!direct) PinExchange.verify(in,out,false,pin,nearby.fingerprint);
            if(cancelled(cancelled))throw new InterruptedIOException("Pairing cancelled");
            writeText(out, safeName(senderName), MAX_NAME_BYTES);
            writeText(out, requestCode, 8);
            if(receiver!=null)writeText(out,receiver.encode(),MAX_PACKET);
            out.flush();
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(APPROVAL_MS + 5000L);
            socket.setSoTimeout(300);
            int answer = -1;
            while (!cancelled(cancelled) && System.nanoTime() < deadline) {
                try { answer = in.readUnsignedByte(); break; }
                catch (SocketTimeoutException ignored) {}
            }
            if (cancelled(cancelled)) throw new InterruptedIOException("Pairing cancelled");
            if (answer == -1) throw new SocketTimeoutException("The receiver did not approve the pairing in time");
            if (answer != 1) throw new SecurityException("The receiver denied the pairing request");
            socket.setSoTimeout(HANDSHAKE_MS);
            if(receiver!=null)return receiver;
            Pairing pairing = Pairing.parse(readText(in, MAX_PACKET));
            // Never accept a different advertised address or a public/remote redirect.
            if (!nearby.host.equals(pairing.host)) throw new SecurityException("Receiver returned a different transfer address");
            if (cancelled(cancelled)) throw new InterruptedIOException("Pairing cancelled");
            return pairing;
        }
    }

    // Package-private strict codecs for deterministic malformed/secret-free tests.
    static String queryNonce(String query) {
        if (!query.startsWith(QUERY)) return null;
        String n = query.substring(QUERY.length());
        return n.matches("[a-f0-9]{32}") ? n : null;
    }

    static String response(String nonce, String name, int port, String fingerprint) {
        String encoded = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(safeName(name).getBytes(StandardCharsets.UTF_8));
        return REPLY + nonce + "|" + encoded + "|" + port + "|" + fingerprint;
    }

    static Nearby parseResponse(String response, String nonce, InetAddress address) {
        if (!Pairing.isLocalAddress(address) || response == null || response.length() > MAX_PACKET ||
                !response.startsWith(REPLY)) return null;
        String[] p = response.substring(REPLY.length()).split("\\|", -1);
        if (p.length != 4 || !nonce.equals(p[0]) || !p[1].matches("[A-Za-z0-9_-]{1,180}") ||
                !p[2].matches("[1-9][0-9]{3,4}") || !Pairing.hex64(p[3])) return null;
        try {
            byte[] raw = Base64.getUrlDecoder().decode(p[1]);
            if (raw.length > MAX_NAME_BYTES) return null;
            String name = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString();
            return new Nearby(name, address.getHostAddress(), Integer.parseInt(p[2]), p[3]);
        } catch (IOException | IllegalArgumentException e) { return null; }
    }

    private static Set<InetAddress> localBroadcasts() throws IOException {
        Set<InetAddress> destinations = new LinkedHashSet<>();
        // Loopback makes same-computer development/tests possible; never public.
        destinations.add(InetAddress.getByName("127.0.0.1"));
        try {
            Enumeration<NetworkInterface> it = NetworkInterface.getNetworkInterfaces();
            while (it != null && it.hasMoreElements() && destinations.size() < 16) {
                NetworkInterface ni = it.nextElement();
                try {
                    if (!ni.isUp() || ni.isLoopback() || nonLanInterface(ni.getName())) continue;
                    for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                        if (destinations.size() >= 16) break;
                        InetAddress address = ia.getAddress(), broadcast = ia.getBroadcast();
                        if (Pairing.isLocalAddress(address) && Pairing.isLocalAddress(broadcast))
                            destinations.add(broadcast);
                    }
                } catch (SocketException | SecurityException ignored) {}
            }
        } catch (SocketException | SecurityException ignored) {}
        return destinations;
    }

    /** Limit discovery to the receiver-selected local subnet, not all private
     * routes exposed by a wildcard UDP socket. If the platform cannot identify
     * its prefix, QR/manual pairing remains available instead. */
    private static int selectedSubnet(InetAddress address) throws IOException {
        if (!Pairing.isLocalAddress(address)) throw new IOException("Select a private local IPv4 network");
        NetworkInterface ni = NetworkInterface.getByInetAddress(address);
        if (ni == null || (!ni.isLoopback() && nonLanInterface(ni.getName())))
            throw new IOException("Select Wi-Fi, hotspot or a local Ethernet adapter for Nearby");
        for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
            if (address.equals(ia.getAddress())) {
                int prefix = ia.getNetworkPrefixLength();
                if (prefix >= 1 && prefix <= 32) return prefix;
            }
        }
        throw new IOException("Unable to identify the local network for Nearby");
    }

    private static boolean nonLanInterface(String name) {
        String s = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return s.startsWith("rmnet") || s.startsWith("ccmni") || s.startsWith("pdp") ||
                s.startsWith("v4-") || s.startsWith("wwan") || s.startsWith("tun") ||
                s.startsWith("tap") || s.startsWith("utun") || s.startsWith("ppp") ||
                s.startsWith("wg");
    }

    static boolean sameSubnet(InetAddress left, InetAddress right, int prefix) {
        if (prefix < 1 || prefix > 32 || !Pairing.isLocalAddress(left) || !Pairing.isLocalAddress(right)) return false;
        byte[] a = left.getAddress(), b = right.getAddress();
        if (a.length != 4 || b.length != 4) return false;
        int full = prefix / 8, rest = prefix % 8;
        for (int i = 0; i < full; i++) if (a[i] != b[i]) return false;
        if (rest == 0) return true;
        int mask = (0xff << (8 - rest)) & 0xff;
        return ((a[full] ^ b[full]) & mask) == 0;
    }

    private static String safeName(String value) {
        if (value == null) return "NearDrop device";
        StringBuilder b = new StringBuilder();
        // Exclude UI controls, bidirectional overrides, separators and arbitrary
        // markup. Names are cosmetic, never proof of the peer's identity.
        for (int i = 0, n = 0; i < value.length() && n < 32; n++) {
            int c = value.codePointAt(i);
            i += Character.charCount(c);
            if (Character.isLetterOrDigit(c) || c == ' ' || c == '-' || c == '_' || c == '.' || c == '%')
                b.appendCodePoint(c);
            else b.append(' ');
        }
        String s = b.toString().trim();
        return s.isEmpty() ? "NearDrop device" : s;
    }

    private static boolean validRequestCode(String s) { return s != null && s.matches("[0-9]{6}|[0-9]{8}"); }

    private static boolean cancelled(AtomicBoolean c) {
        return Thread.currentThread().isInterrupted() || (c != null && c.get());
    }

    private static ThreadFactory daemonFactory(String name) {
        return r -> { Thread t = new Thread(r, name); t.setDaemon(true); return t; };
    }

    private static void writeText(DataOutputStream out, String s, int max) throws IOException {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        if (b.length > max) throw new IOException("Oversized pairing field");
        out.writeShort(b.length);
        out.write(b);
    }

    private static String readText(DataInputStream in, int max) throws IOException {
        int n = in.readUnsignedShort();
        if (n > max) throw new IOException("Oversized pairing field");
        byte[] b = new byte[n];
        in.readFully(b);
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString();
    }
}
