package com.iamzz.picklewatch.phone.core;

import com.iamzz.picklewatch.protocol.BleBatchProtocol;
import com.iamzz.picklewatch.protocol.BleSyncProtocol;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Validates every original before writing any. Per-record writes are atomic, not whole-batch
 * atomic: an I/O failure may leave a durable prefix; it returns NO ACK and retry is idempotent.
 * Only full completion returns the existing 32-byte ACK bound to the exact batch envelope. */
public final class BleStoredTransfer {
    private BleStoredTransfer() { }
    public static final class Result {
        public final String transferId;
        public final byte[] ack;
        public final int recordCount, newlyStored;
        private Result(String id, byte[] ack, int count, int added) {
            transferId = id; this.ack = ack; recordCount = count; newlyStored = added;
        }
    }
    public static Result store(SessionRepository repository, byte[] envelope, long nowMs) throws IOException {
        return store(repository, envelope, nowMs, null);
    }
    public interface Saved { void accept(String id); }
    public static Result store(SessionRepository repository, byte[] envelope, long nowMs, Saved saved) throws IOException {
        final BleSyncProtocol.Packet packet = BleSyncProtocol.parseAndVerify(envelope);
        final List<BleBatchProtocol.Entry> entries;
        final ArrayList<SessionSummary> summaries = new ArrayList<SessionSummary>();
        try {
            if (packet == null) throw new IllegalArgumentException("invalid envelope integrity");
            entries = BleBatchProtocol.parse(envelope);
            for (BleBatchProtocol.Entry entry : entries) {
                String json = StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(entry.jsonUtf8)).toString();
                SessionSummary summary = SessionValidator.parseAndValidate(json, nowMs);
                if (!entry.id.equals(summary.id)) throw new IllegalArgumentException("member ID mismatch");
                summaries.add(summary);
            }
        } catch (Exception invalid) { throw new IOException("记录包未通过完整性或格式验证，手表记录已保留", invalid); }
        int added = 0;
        for (SessionSummary summary : summaries) {
            SessionRepository.StoreResult stored = repository.store(summary);
            if (stored == SessionRepository.StoreResult.CONFLICT)
                throw new IOException("手机已有同名不同内容记录，未确认此记录包，手表记录已保留");
            if (stored == SessionRepository.StoreResult.QUOTA_EXCEEDED)
                throw new IOException("手机记录存储已达上限，未确认此记录包，手表记录已保留");
            if (stored == SessionRepository.StoreResult.STORED) {
                added++;
                // A partial batch can be replayed; report each durable addition exactly once.
                if (saved != null) {
                    try { saved.accept(summary.id); }
                    catch (RuntimeException ignored) { /* optional export must never veto ACK */ }
                }
            }
        }
        return new Result(packet.sessionId, BleSyncProtocol.buildAck(packet.sessionId, envelope), summaries.size(), added);
    }
}