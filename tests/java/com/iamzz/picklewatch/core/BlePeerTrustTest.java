package com.iamzz.picklewatch.core;
import com.iamzz.picklewatch.protocol.BlePeerTrust;
final class BlePeerTrustTest {
    private static final String WATCH = "AA:BB:CC:DD:EE:01";
    private static final String OTHER = "AA:BB:CC:DD:EE:02";
    static void runAll() {
        for (String address : new String[]{WATCH, OTHER, WATCH.toLowerCase(java.util.Locale.US)}) {
            check(BlePeerTrust.isAllowed(BlePeerTrust.evaluate(address, true)), "valid system-bonded peer accepted");
            check(BlePeerTrust.evaluate(address, false) == BlePeerTrust.Decision.REJECT_UNBONDED, "unbonded peer rejected");
        }
        for (String invalid : new String[]{null, "", "corrupt", "AA:BB:CC:DD:EE:0G", " AA:BB:CC:DD:EE:01"}) {
            check(BlePeerTrust.evaluate(invalid, true) == BlePeerTrust.Decision.REJECT_INVALID_ADDRESS, "invalid bonded address rejected");
        }
        check(BlePeerTrust.isActivePeer(WATCH, WATCH.toLowerCase(java.util.Locale.US), true), "same active bonded peer accepted");
        check(!BlePeerTrust.isActivePeer(WATCH, OTHER, true), "second bonded peer cannot replace active peer");
        check(!BlePeerTrust.isActivePeer(WATCH, WATCH, false), "lost bond rejects active peer");
        check(!BlePeerTrust.isActivePeer(null, WATCH, true), "absent active peer fails closed");
        check(!BlePeerTrust.isActivePeer("corrupt", WATCH, true), "invalid active peer fails closed");
    }
    private static void check(boolean value, String label) { if (!value) throw new AssertionError(label); }
}
