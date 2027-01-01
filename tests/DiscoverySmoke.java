package com.ak.neardrop.core;

import java.io.File;
import java.io.InterruptedIOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.SSLException;

public final class DiscoverySmoke {
    private static void require(boolean value, String label) {
        if (!value) throw new AssertionError(label);
    }

    private static final class Listener implements TransferEngine.Listener {
        int accepted;
        public boolean accept(String name, long bytes) { accepted++; return true; }
        public void progress(String name, long done, long total) {}
        public void completed(String name, File file) {}
        public void status(String message) {}
    }

    private static String randomNonce() {
        byte[] b = new byte[16]; new SecureRandom().nextBytes(b); return TransferEngine.hex(b);
    }

    public static void main(String[] args) throws Exception {
        InetAddress loop = InetAddress.getByName("127.0.0.1");
        require(Discovery.sameSubnet(loop, InetAddress.getByName("127.0.0.2"), 8), "loopback subnet");
        require(Discovery.sameSubnet(InetAddress.getByName("192.168.1.3"), InetAddress.getByName("192.168.1.15"), 24), "local subnet");
        require(!Discovery.sameSubnet(InetAddress.getByName("192.168.1.3"), InetAddress.getByName("192.168.2.15"), 24), "private but different subnet");
        require(!Discovery.sameSubnet(InetAddress.getByName("192.168.1.3"), InetAddress.getByName("8.8.8.8"), 1), "public subnet");
        String nonce = randomNonce();
        String fp = "a".repeat(64);
        String response = Discovery.response(nonce, "NearDrop Test", 12345, fp);
        require(Discovery.queryNonce("ND-D1|FIND|" + nonce).equals(nonce), "valid query");
        require(Discovery.queryNonce("ND-D1|FIND|" + nonce + "x") == null, "oversized malformed query");
        require(Discovery.parseResponse(response, nonce, loop) != null, "valid local reply");
        require(Discovery.parseResponse(response, randomNonce(), loop) == null, "foreign nonce");
        require(Discovery.parseResponse(response, nonce, InetAddress.getByName("8.8.8.8")) == null, "public source");
        require(Discovery.parseResponse(response + "x", nonce, loop) == null, "invalid fingerprint");
        require(Discovery.parseResponse(response + "x".repeat(512), nonce, loop) == null, "oversized packet");
        try {
            new Discovery.Nearby("Public", "8.8.8.8", 12345, fp);
            throw new AssertionError("public endpoint accepted");
        } catch (IllegalArgumentException expected) {}

        File folder = Files.createTempDirectory("nd-discovery-test-").toFile();
        Listener listener = new Listener();
        AtomicBoolean approve = new AtomicBoolean();
        AtomicInteger prompts = new AtomicInteger();
        AtomicBoolean rightCode = new AtomicBoolean();
        String senderCode = Discovery.sixDigits();
        require(senderCode.matches("[0-9]{6}"), "sender request code");
        Discovery.Nearby candidate;
        try (TransferEngine.Receiver receiver = TransferEngine.listen(loop, folder, listener);
             Discovery.Advertiser advertiser = Discovery.advertise(receiver.pairing(), "NearDrop Test", (name,host,request) -> {
                 prompts.incrementAndGet();
                 rightCode.set(name.equals("Sender Test") && host.equals("127.0.0.1") && senderCode.equals(request));
                 return approve.get();
             })) {
            require(advertiser.verificationCode().matches("[A-F0-9]{4}-[A-F0-9]{4}-[A-F0-9]{4}"), "receiver code format");
            candidate = Discovery.scan(1500).stream()
                    .filter(n -> n.name.equals("NearDrop Test") && n.host.equals("127.0.0.1"))
                    .findFirst().orElseThrow(() -> new AssertionError("real UDP scanner found no local receiver"));
            require(candidate.port != receiver.pairing().port, "transfer endpoint advertised");
            require(!candidate.fingerprint.equals(receiver.pairing().fingerprint), "transfer identity advertised");

            try (DatagramSocket packetSocket = new DatagramSocket()) {
                packetSocket.setSoTimeout(1000);
                String rawNonce = randomNonce();
                byte[] query = ("ND-D1|FIND|" + rawNonce).getBytes(StandardCharsets.US_ASCII);
                byte[] bytes = new byte[513];
                DatagramPacket reply = new DatagramPacket(bytes, bytes.length);
                for (int tryIndex = 0; ; tryIndex++) {
                    packetSocket.send(new DatagramPacket(query, query.length, loop, Discovery.UDP_PORT));
                    try { packetSocket.receive(reply); break; }
                    catch (SocketTimeoutException ignored) {
                        if (tryIndex >= 2) throw ignored;
                    }
                }
                String raw = new String(bytes, 0, reply.getLength(), StandardCharsets.US_ASCII);
                require(Discovery.parseResponse(raw, rawNonce, reply.getAddress()) != null, "actual reply codec");
                require(!raw.contains(receiver.pairing().token), "TOKEN BROADCAST");
                require(!raw.contains(receiver.pairing().encode()), "PAIRING PAYLOAD BROADCAST");
                require(!raw.contains(receiver.pairing().fingerprint), "transfer certificate broadcast");
            }

            String wrong = advertiser.verificationCode().replace("-", "");
            wrong = (wrong.startsWith("0") ? "1" : "0") + wrong.substring(1);
            try {
                Discovery.connect(candidate, wrong, "Sender Test", senderCode);
                throw new AssertionError("wrong code accepted");
            } catch (SecurityException expected) {}
            require(prompts.get() == 0, "wrong receiver code contacted approval");

            String falseFingerprint = candidate.fingerprint.substring(0, 63)
                    + (candidate.fingerprint.endsWith("a") ? "b" : "a");
            Discovery.Nearby fake = new Discovery.Nearby(candidate.name, candidate.host, candidate.port, falseFingerprint);
            try {
                Discovery.connect(fake, advertiser.verificationCode(), "Sender Test", senderCode);
                throw new AssertionError("bogus TLS certificate accepted");
            } catch (SSLException expected) {}
            require(prompts.get() == 0, "invalid full pin reached approval");

            try {
                Discovery.connect(candidate, advertiser.verificationCode(), "Sender Test", senderCode);
                throw new AssertionError("receiver denial returned a credential");
            } catch (SecurityException expected) {}
            require(prompts.get() == 1 && rightCode.get(), "explicit deny callback");

            AtomicBoolean cancel = new AtomicBoolean(true);
            try {
                Discovery.connect(candidate, advertiser.verificationCode(), "Sender Test", senderCode, cancel);
                throw new AssertionError("cancelled pairing connected");
            } catch (InterruptedIOException expected) {}
            require(Discovery.scan(1000, cancel).isEmpty(), "cancelled scan returned peers");

            approve.set(true);
            String pin=advertiser.pin();
            require(pin.matches("[0-9]{6}"),"six digits");
            try{Discovery.byPin(candidate,pin.equals("000000")?"000001":"000000","Sender Test",senderCode,null,false);throw new AssertionError("wrong PIN accepted");}catch(java.io.IOException expected){}
            Pairing paired = Discovery.byPin(null,pin,"Sender Test",senderCode,null,false).pairing;
            require(prompts.get() == 2 && rightCode.get(), "explicit allow callback");
            require(paired.encode().equals(receiver.pairing().encode()), "approved TLS did not return transfer pairing");
            File input = File.createTempFile("nd-discovery-fixture", ".dat");
            byte[] data = new byte[700_123]; new Random(42).nextBytes(data);
            Files.write(input.toPath(), data);
            try {
                TransferEngine.send(paired, input, "discovered-file.dat", new Listener(), new AtomicBoolean());
                require(Arrays.equals(data, Files.readAllBytes(new File(folder, "discovered-file.dat").toPath())),
                        "discovered pairing transferred incorrect data");
            } finally { input.delete(); }
            advertiser.close();
            require(!advertiser.isActive(), "close left discovery active");
            require(Discovery.scan(1000).stream().noneMatch(n -> n.name.equals("NearDrop Test") &&
                    n.port == candidate.port && n.fingerprint.equals(candidate.fingerprint)), "closed receiver still advertises");
            // Stopping receive while an approval dialog is open must revoke
            // discoverability and close that TLS request; any late approval fails.
            CountDownLatch entered = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            try (Discovery.Advertiser closing = Discovery.advertise(receiver.pairing(), "NearDrop Close Test", (n,h,c) -> {
                entered.countDown();
                try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
                return true;
            })) {
                Discovery.Nearby pending = Discovery.scan(1000).stream()
                        .filter(n -> n.name.equals("NearDrop Close Test")).findFirst().orElseThrow(
                                () -> new AssertionError("restart discovery unavailable"));
                ExecutorService worker = Executors.newSingleThreadExecutor();
                try {
                    Future<Pairing> connect = worker.submit(() ->
                            Discovery.connect(pending, closing.verificationCode(), "Sender Test", senderCode));
                    require(entered.await(8, TimeUnit.SECONDS), "pending approval not reached");
                    closing.close();
                    release.countDown();
                    try {
                        connect.get(5, TimeUnit.SECONDS);
                        throw new AssertionError("late approval leaked pairing after Receive stopped");
                    } catch (ExecutionException expected) {}
                } finally { release.countDown(); worker.shutdownNow(); }
            }
        } finally {
            // Remove only the dedicated test directory and its contents.
            try (java.util.stream.Stream<java.nio.file.Path> stream = Files.walk(folder.toPath())) {
                for (java.nio.file.Path p : (Iterable<java.nio.file.Path>) stream.sorted(Comparator.reverseOrder())::iterator)
                    Files.deleteIfExists(p);
            }
        }
        System.out.println("DISCOVERY SMOKE PASSED: real UDP; no secret in advertisement; strict local endpoints; "
                + "wrong code / full TLS pin rejected; explicit deny/approve; actual file transfer; cancellation/stop; late approval revoked");
    }
}
