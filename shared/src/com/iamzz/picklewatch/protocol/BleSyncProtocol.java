package com.iamzz.picklewatch.protocol;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Bounded data framing used inside an authenticated encrypted BLE link. */
public final class BleSyncProtocol {
    public static final String SERVICE_UUID = "b6f10000-1c5d-4f3b-9a2e-4a8d40e8a101";
    public static final String WRITE_UUID = "b6f10001-1c5d-4f3b-9a2e-4a8d40e8a101";
    public static final String ACK_UUID = "b6f10002-1c5d-4f3b-9a2e-4a8d40e8a101";
    public static final int DISCOVERY_MANUFACTURER_ID = 0xffff;
    public static final int MAX_SUMMARY_BYTES = 128 * 1024;
    // A batch holds up to sixteen bounded originals; individual JSON remains capped at 128 KiB.
    public static final int MAX_TRANSFER_PAYLOAD_BYTES = 1024 * 1024;
    public static final int MAX_ENVELOPE_BYTES = MAX_TRANSFER_PAYLOAD_BYTES + 128;
    public static final int FRAME_START = 1;
    public static final int FRAME_DATA = 2;
    public static final int FRAME_END = 3;

    // These public discovery values identify this protocol. They are not secrets
    // and provide no authentication; GATT authenticated-encryption does that.
    private static final byte[] WATCH_DISCOVERY_MARKER = new byte[]{'P', 'W', 'W', '3'};
    private static final byte[] MAGIC = new byte[]{'P', 'W', 'B', '2'};
    private static final byte[] ENVELOPE_DOMAIN =
            "PickleWatch BLE envelope SHA-256 v1".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] ACK_DOMAIN =
            "PickleWatch BLE ACK SHA-256 v1".getBytes(StandardCharsets.US_ASCII);
    private static final int INTEGRITY_BYTES = 32;

    public enum FrameState { INCOMPLETE, COMPLETE, ERROR }

    public static final class Packet {
        public final String sessionId;
        public final byte[] jsonUtf8;

        Packet(String sessionId, byte[] jsonUtf8) {
            this.sessionId = sessionId;
            this.jsonUtf8 = jsonUtf8;
        }

        public String json() throws CharacterCodingException {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(jsonUtf8)).toString();
        }
    }


    public static final class FrameCollector {
        private ByteArrayOutputStream output;
        private int expectedLength;
        private byte[] completedEnvelope;

        public synchronized FrameState accept(byte[] frame) {
            if (frame == null || frame.length == 0) {
                reset();
                return FrameState.ERROR;
            }
            int type = frame[0] & 0xff;
            if (type == FRAME_START) {
                if (frame.length != 9
                        || frame[1] != MAGIC[0] || frame[2] != MAGIC[1]
                        || frame[3] != MAGIC[2] || frame[4] != MAGIC[3]) {
                    reset();
                    return FrameState.ERROR;
                }
                int length = readInt(frame, 5);
                if (length <= 0 || length > MAX_ENVELOPE_BYTES) {
                    reset();
                    return FrameState.ERROR;
                }
                output = new ByteArrayOutputStream(length);
                expectedLength = length;
                completedEnvelope = null;
                return FrameState.INCOMPLETE;
            }
            if (type == FRAME_DATA) {
                if (output == null || frame.length <= 1
                        || output.size() + frame.length - 1 > expectedLength) {
                    reset();
                    return FrameState.ERROR;
                }
                output.write(frame, 1, frame.length - 1);
                return FrameState.INCOMPLETE;
            }
            if (type == FRAME_END) {
                if (frame.length != 1 || output == null || output.size() != expectedLength) {
                    reset();
                    return FrameState.ERROR;
                }
                completedEnvelope = output.toByteArray();
                output = null;
                expectedLength = 0;
                return FrameState.COMPLETE;
            }
            reset();
            return FrameState.ERROR;
        }

        public synchronized byte[] takeCompletedEnvelope() {
            byte[] value = completedEnvelope;
            completedEnvelope = null;
            return value;
        }

        public synchronized void reset() {
            output = null;
            expectedLength = 0;
            completedEnvelope = null;
        }
    }

    private BleSyncProtocol() {
    }

    // Distinct from a watch push: only a deliberate phone pull may subscribe.
    public static byte[] pullMarker() { return new byte[]{'P','W','R','1'}; }
    public static byte[] emptyReply() { return new byte[]{'P','W','E','1'}; }

    public static byte[] watchDiscoveryMarker() {
        return WATCH_DISCOVERY_MARKER.clone();
    }


    public static boolean isSessionDiscoveryMarker(byte[] marker) {
        return Arrays.equals(WATCH_DISCOVERY_MARKER, marker);
    }



    public static byte[] buildAck(String sessionId, byte[] envelope) {
        if (!isSafeSessionId(sessionId)
                || envelope == null || envelope.length == 0
                || envelope.length > MAX_ENVELOPE_BYTES) {
            throw new IllegalArgumentException("invalid BLE ack");
        }
        byte[] id = sessionId.getBytes(StandardCharsets.US_ASCII);
        return digest(ACK_DOMAIN, new byte[]{(byte) id.length}, id, digest(envelope));
    }

    public static boolean verifyAck(String sessionId, byte[] envelope, byte[] ack) {
        if (ack == null || ack.length != INTEGRITY_BYTES) return false;
        try {
            return MessageDigest.isEqual(buildAck(sessionId, envelope), ack);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    public static byte[] buildEnvelope(String sessionId, byte[] jsonUtf8) {
        if (jsonUtf8 == null || jsonUtf8.length > MAX_SUMMARY_BYTES)
            throw new IllegalArgumentException("invalid single summary size");
        return buildTransferEnvelope(sessionId, jsonUtf8);
    }

    static byte[] buildTransferEnvelope(String sessionId, byte[] jsonUtf8) {
        if (!isSafeSessionId(sessionId)
                || jsonUtf8 == null || jsonUtf8.length == 0
                || jsonUtf8.length > MAX_TRANSFER_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("invalid BLE sync envelope");
        }
        byte[] id = sessionId.getBytes(StandardCharsets.US_ASCII);
        ByteBuffer material = ByteBuffer.allocate(1 + id.length + 4 + jsonUtf8.length);
        material.put((byte) id.length);
        material.put(id);
        material.putInt(jsonUtf8.length);
        material.put(jsonUtf8);
        byte[] body = material.array();
        ByteBuffer envelope = ByteBuffer.allocate(body.length + INTEGRITY_BYTES);
        envelope.put(body);
        envelope.put(digest(ENVELOPE_DOMAIN, body));
        return envelope.array();
    }

    public static Packet parseAndVerify(byte[] envelope) {
        if (envelope == null || envelope.length < 1 + 1 + 4 + INTEGRITY_BYTES
                || envelope.length > MAX_ENVELOPE_BYTES) {
            return null;
        }
        int bodyLength = envelope.length - INTEGRITY_BYTES;
        byte[] body = Arrays.copyOf(envelope, bodyLength);
        byte[] providedDigest = Arrays.copyOfRange(envelope, bodyLength, envelope.length);
        if (!MessageDigest.isEqual(digest(ENVELOPE_DOMAIN, body), providedDigest)) return null;
        int idLength = envelope[0] & 0xff;
        int jsonLengthOffset = 1 + idLength;
        if (idLength == 0 || jsonLengthOffset + 4 > bodyLength) return null;
        String sessionId = new String(envelope, 1, idLength, StandardCharsets.US_ASCII);
        if (!isSafeSessionId(sessionId)) return null;
        int jsonLength = readInt(envelope, jsonLengthOffset);
        int jsonOffset = jsonLengthOffset + 4;
        if (jsonLength <= 0 || jsonLength > MAX_TRANSFER_PAYLOAD_BYTES
                || jsonOffset + jsonLength != bodyLength) return null;
        if (jsonLength > MAX_SUMMARY_BYTES
                && !BleBatchProtocol.isBatchPayload(Arrays.copyOfRange(envelope, jsonOffset, jsonOffset + jsonLength))) return null;
        return new Packet(sessionId,
                Arrays.copyOfRange(envelope, jsonOffset, jsonOffset + jsonLength));
    }

    public static List<byte[]> frames(byte[] envelope, int maximumWriteBytes) {
        if (envelope == null || envelope.length == 0
                || envelope.length > MAX_ENVELOPE_BYTES
                || maximumWriteBytes < 20 || maximumWriteBytes > 512) {
            throw new IllegalArgumentException("invalid BLE frame size");
        }
        ArrayList<byte[]> result = new ArrayList<byte[]>();
        byte[] start = new byte[9];
        start[0] = (byte) FRAME_START;
        System.arraycopy(MAGIC, 0, start, 1, MAGIC.length);
        writeInt(start, 5, envelope.length);
        result.add(start);
        int chunkBytes = maximumWriteBytes - 1;
        for (int offset = 0; offset < envelope.length; offset += chunkBytes) {
            int count = Math.min(chunkBytes, envelope.length - offset);
            byte[] frame = new byte[count + 1];
            frame[0] = (byte) FRAME_DATA;
            System.arraycopy(envelope, offset, frame, 1, count);
            result.add(frame);
        }
        result.add(new byte[]{(byte) FRAME_END});
        return result;
    }

    public static boolean isSafeSessionId(String id) {
        if (id == null || id.length() < 1 || id.length() > 64) return false;
        for (int index = 0; index < id.length(); index++) {
            char value = id.charAt(index);
            boolean alphaNumeric = value >= 'a' && value <= 'z'
                    || value >= 'A' && value <= 'Z'
                    || value >= '0' && value <= '9';
            if (!alphaNumeric && (index == 0
                    || value != '-' && value != '_' && value != '.')) return false;
        }
        return true;
    }

    private static byte[] digest(byte[]... values) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (byte[] value : values) digest.update(value);
            return digest.digest();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private static int readInt(byte[] value, int offset) {
        return ((value[offset] & 0xff) << 24)
                | ((value[offset + 1] & 0xff) << 16)
                | ((value[offset + 2] & 0xff) << 8)
                | (value[offset + 3] & 0xff);
    }

    private static void writeInt(byte[] value, int offset, int item) {
        value[offset] = (byte) (item >>> 24);
        value[offset + 1] = (byte) (item >>> 16);
        value[offset + 2] = (byte) (item >>> 8);
        value[offset + 3] = (byte) item;
    }
}
