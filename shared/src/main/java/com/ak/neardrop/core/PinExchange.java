package com.ak.neardrop.core;

import java.io.*;
import java.math.BigInteger;
import org.bouncycastle.crypto.CryptoException;
import org.bouncycastle.crypto.agreement.jpake.*;

/** Bounded wire format for BC J-PAKE inside discovery TLS. Both participant IDs
 * include the pinned endpoint and purpose so a relay cannot substitute its key. */
final class PinExchange {
    private static void send(DataOutputStream out, BigInteger... fields) throws IOException {
        for (BigInteger field : fields) {
            byte[] bytes = field.toByteArray();
            out.writeShort(bytes.length);
            out.write(bytes);
        }
        out.flush();
    }

    private static BigInteger read(DataInputStream in) throws IOException {
        int size = in.readUnsignedShort();
        if (size < 1 || size > 385) throw new IOException("Invalid pairing field");
        byte[] bytes = new byte[size];
        in.readFully(bytes);
        return new BigInteger(bytes);
    }

    private static BigInteger[] proof(DataInputStream in) throws IOException {
        return new BigInteger[]{read(in), read(in)};
    }

    static void verify(DataInputStream in, DataOutputStream out, boolean receiver,
                       String pin, String fingerprint, boolean cast) throws IOException {
        String context = (cast ? "/cast/" : "/files/") + fingerprint;
        String peer = (receiver ? "sender" : "receiver") + context;
        JPAKEParticipant local = new JPAKEParticipant((receiver ? "receiver" : "sender") + context, pin.toCharArray());
        try {
            JPAKERound1Payload first = local.createRound1PayloadToSend();
            send(out, first.getGx1(), first.getGx2());
            send(out, first.getKnowledgeProofForX1());
            send(out, first.getKnowledgeProofForX2());
            local.validateRound1PayloadReceived(new JPAKERound1Payload(peer, read(in), read(in), proof(in), proof(in)));
            JPAKERound2Payload second = local.createRound2PayloadToSend();
            send(out, second.getA());
            send(out, second.getKnowledgeProofForX2s());
            local.validateRound2PayloadReceived(new JPAKERound2Payload(peer, read(in), proof(in)));
            BigInteger key = local.calculateKeyingMaterial();
            send(out, local.createRound3PayloadToSend(key).getMacTag());
            local.validateRound3PayloadReceived(new JPAKERound3Payload(peer, read(in)), key);
        } catch (CryptoException | IllegalArgumentException ex) {
            throw new IOException("Check the six-digit code and try again.", ex);
        }
    }
}
