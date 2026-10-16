package com.iamzz.picklewatch.core;

import com.iamzz.picklewatch.protocol.BleSyncProtocol;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

final class BleSyncProtocolTest {
    static void runAll() {
        envelopeIntegrityAndFraming();
        ackBindsSessionAndExactEnvelope();
    }

    private static void envelopeIntegrityAndFraming() {
        byte[] json = "{\"id\":\"session-1\",\"swings\":36}"
                .getBytes(StandardCharsets.UTF_8);
        byte[] envelope = BleSyncProtocol.buildEnvelope("session-1", json);
        BleSyncProtocol.Packet packet = BleSyncProtocol.parseAndVerify(envelope);
        check(packet != null && "session-1".equals(packet.sessionId), "BLE packet id");
        check(Arrays.equals(json, packet.jsonUtf8), "BLE packet payload");

        List<byte[]> frames = BleSyncProtocol.frames(envelope, 20);
        BleSyncProtocol.FrameCollector collector = new BleSyncProtocol.FrameCollector();
        BleSyncProtocol.FrameState state = null;
        for (byte[] frame : frames) state = collector.accept(frame);
        check(state == BleSyncProtocol.FrameState.COMPLETE, "BLE frames complete");
        check(Arrays.equals(envelope, collector.takeCompletedEnvelope()), "BLE reassembly");

        byte[] tamperedPayload = envelope.clone();
        tamperedPayload[8] ^= 1;
        check(BleSyncProtocol.parseAndVerify(tamperedPayload) == null,
                "tampered envelope payload must fail");
        byte[] tamperedDigest = envelope.clone();
        tamperedDigest[tamperedDigest.length - 1] ^= 1;
        check(BleSyncProtocol.parseAndVerify(tamperedDigest) == null,
                "tampered envelope digest must fail");
        check(collector.accept(new byte[]{2, 1}) == BleSyncProtocol.FrameState.ERROR,
                "BLE data before start rejected");
        check(BleSyncProtocol.frames(envelope, 247).size() < frames.size(),
                "BLE MTU chunking");
    }



    private static void ackBindsSessionAndExactEnvelope() {
        String id = "20260725-084859-672";
        byte[] envelope = BleSyncProtocol.buildEnvelope(id,
                ("{\"id\":\"" + id + "\"}").getBytes(StandardCharsets.UTF_8));
        byte[] ack = BleSyncProtocol.buildAck(id, envelope);
        check(BleSyncProtocol.verifyAck(id, envelope, ack), "ACK should verify");
        check(!BleSyncProtocol.verifyAck(id + "-other", envelope, ack),
                "ACK must bind the session ID");
        byte[] otherEnvelope = envelope.clone();
        otherEnvelope[7] ^= 1;
        check(!BleSyncProtocol.verifyAck(id, otherEnvelope, ack),
                "ACK must bind the exact envelope");
        ack[ack.length - 1] ^= 1;
        check(!BleSyncProtocol.verifyAck(id, envelope, ack), "tampered ACK must fail");
    }

    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
    }
}
