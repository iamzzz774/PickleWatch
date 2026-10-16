package com.iamzz.picklewatch.protocol;
/** Authenticated ACK may precede END indication completion, but cannot commit before it. */
public final class BleAckGate {
    private boolean submitted, confirmed, failed, authenticated, consumed;
    public void finalSubmitted(boolean success) { submitted=success; if(!success)failed=true; }
    public void finalConfirmed(boolean success) { confirmed=success; if(!success)failed=true; }
    public boolean accept(String id, byte[] envelope, byte[] ack) {
        if(!submitted || failed || !BleSyncProtocol.verifyAck(id,envelope,ack))return false;
        authenticated=true; return true;
    }
    public boolean takeSuccess() {
        if(!submitted || !confirmed || failed || !authenticated || consumed)return false;
        consumed=true; return true;
    }
}
