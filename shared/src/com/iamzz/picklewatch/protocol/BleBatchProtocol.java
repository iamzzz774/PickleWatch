package com.iamzz.picklewatch.protocol;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

/** Transport-only batch. Original IDs and UTF-8 JSON bytes are never statistically merged.
 * Uses the existing encrypted/bonded GATT, framing, full envelope digest and bound 32-byte ACK.
 * Legacy single envelopes remain readable; old phones safely reject a batch without ACK. */
public final class BleBatchProtocol {
    public static final int MAX_RECORDS = 16;
    public static final int MAX_PAYLOAD_BYTES = BleSyncProtocol.MAX_TRANSFER_PAYLOAD_BYTES;
    private static final byte[] MAGIC = new byte[]{'P','W','B','T',1};
    private static final int HEADER_BYTES = MAGIC.length + 2;
    private BleBatchProtocol() { }

    public static final class Entry {
        public final String id;
        public final byte[] jsonUtf8;
        public Entry(String id, byte[] jsonUtf8) {
            if (!BleSyncProtocol.isSafeSessionId(id) || jsonUtf8 == null
                    || jsonUtf8.length == 0 || jsonUtf8.length > BleSyncProtocol.MAX_SUMMARY_BYTES)
                throw new IllegalArgumentException("invalid batch member");
            this.id = id;
            this.jsonUtf8 = jsonUtf8.clone();
        }
    }
    public static final class Transfer {
        public final String id;
        public final byte[] envelope;
        public final List<Entry> entries;
        private Transfer(String id, byte[] envelope, List<Entry> entries) {
            this.id = id; this.envelope = envelope;
            this.entries = Collections.unmodifiableList(new ArrayList<Entry>(entries));
        }
    }
    public interface Transport { void send(Transfer transfer); }
    /** One transfer lease/call regardless of the number of original records. */
    public static void send(Transfer transfer, Transport transport) { transport.send(transfer); }

    public static int encodedMemberBytes(Entry entry) {
        return 1 + entry.id.length() + 4 + entry.jsonUtf8.length;
    }
    public static boolean fits(List<Entry> entries, Entry next) {
        if (entries.size() >= MAX_RECORDS) return false;
        int length = HEADER_BYTES + encodedMemberBytes(next);
        for (Entry entry : entries) length += encodedMemberBytes(entry);
        return length <= MAX_PAYLOAD_BYTES;
    }
    public static Transfer legacy(Entry entry) {
        return new Transfer(entry.id, BleSyncProtocol.buildEnvelope(entry.id, entry.jsonUtf8),
                Collections.singletonList(entry));
    }
    public static Transfer build(List<Entry> input) {
        if (input == null || input.isEmpty() || input.size() > MAX_RECORDS)
            throw new IllegalArgumentException("invalid batch count");
        ArrayList<Entry> entries = new ArrayList<Entry>();
        HashSet<String> ids = new HashSet<String>();
        int length = HEADER_BYTES;
        for (Entry entry : input) {
            if (entry == null || !ids.add(entry.id)) throw new IllegalArgumentException("duplicate batch ID");
            Entry copy = new Entry(entry.id, entry.jsonUtf8);
            entries.add(copy); length += encodedMemberBytes(copy);
            if (length > MAX_PAYLOAD_BYTES) throw new IllegalArgumentException("batch too large");
        }
        Collections.sort(entries, new Comparator<Entry>() {
            @Override public int compare(Entry a, Entry b) { return a.id.compareTo(b.id); }
        });
        ByteBuffer body = ByteBuffer.allocate(length);
        body.put(MAGIC).putShort((short) entries.size());
        for (Entry entry : entries) {
            byte[] id = entry.id.getBytes(StandardCharsets.US_ASCII);
            body.put((byte) id.length).put(id).putInt(entry.jsonUtf8.length).put(entry.jsonUtf8);
        }
        byte[] payload = body.array();
        String id = batchId(payload);
        return new Transfer(id, BleSyncProtocol.buildTransferEnvelope(id, payload), entries);
    }
    /** Returns original members only after checking all bounds, uniqueness and exact manifest ID. */
    public static List<Entry> parse(byte[] envelope) {
        BleSyncProtocol.Packet packet = BleSyncProtocol.parseAndVerify(envelope);
        if (packet == null) throw new IllegalArgumentException("invalid envelope");
        byte[] payload = packet.jsonUtf8;
        if (!isBatchPayload(payload)) return Collections.singletonList(new Entry(packet.sessionId, payload));
        if (payload.length < HEADER_BYTES || payload.length > MAX_PAYLOAD_BYTES
                || !packet.sessionId.equals(batchId(payload)))
            throw new IllegalArgumentException("invalid batch identity");
        ByteBuffer body = ByteBuffer.wrap(payload); body.position(MAGIC.length);
        int count = body.getShort() & 0xffff;
        if (count < 1 || count > MAX_RECORDS) throw new IllegalArgumentException("invalid batch count");
        ArrayList<Entry> entries = new ArrayList<Entry>();
        String previous = null;
        for (int i = 0; i < count; i++) {
            if (body.remaining() < 1) throw new IllegalArgumentException("truncated ID");
            int idLength = body.get() & 0xff;
            if (idLength < 1 || idLength > 64 || body.remaining() < idLength + 4)
                throw new IllegalArgumentException("invalid member ID length");
            byte[] idBytes = new byte[idLength]; body.get(idBytes);
            for (byte value : idBytes) if (value < 0) throw new IllegalArgumentException("non ASCII ID");
            String id = new String(idBytes, StandardCharsets.US_ASCII);
            int bytes = body.getInt();
            if (bytes < 1 || bytes > BleSyncProtocol.MAX_SUMMARY_BYTES || bytes > body.remaining()
                    || previous != null && previous.compareTo(id) >= 0)
                throw new IllegalArgumentException("invalid member length/order");
            byte[] json = new byte[bytes]; body.get(json);
            entries.add(new Entry(id, json)); previous = id;
        }
        if (body.hasRemaining()) throw new IllegalArgumentException("trailing batch bytes");
        return Collections.unmodifiableList(entries);
    }
    static boolean isBatchPayload(byte[] payload) {
        if (payload == null || payload.length < MAGIC.length) return false;
        for (int i = 0; i < MAGIC.length; i++) if (payload[i] != MAGIC[i]) return false;
        return true;
    }
    private static String batchId(byte[] payload) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(payload);
            StringBuilder id = new StringBuilder("batch-");
            // 28 digest bytes keep the transport identity below the existing 64-character cap.
            // The full SHA-256 envelope and ACK still bind every byte, not this prefix alone.
            char[] digits = "0123456789abcdef".toCharArray();
            for (int i = 0; i < 28; i++) { id.append(digits[(hash[i] & 0xff) >>> 4]); id.append(digits[hash[i] & 15]); }
            return id.toString();
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
