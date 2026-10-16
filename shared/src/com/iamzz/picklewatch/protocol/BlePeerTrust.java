package com.iamzz.picklewatch.protocol;

import java.util.Locale;

/** Pure-Java system-bond trust policy shared by both Android applications. */
public final class BlePeerTrust {
    public enum Decision {
        ALLOW_BONDED,
        REJECT_UNBONDED,
        REJECT_INVALID_ADDRESS
    }

    private BlePeerTrust() {
    }

    public static Decision evaluate(
            String candidateAddress, boolean bonded) {
        String candidate = normalizeAddress(candidateAddress);
        if (candidate == null) return Decision.REJECT_INVALID_ADDRESS;
        if (!bonded) return Decision.REJECT_UNBONDED;
        return Decision.ALLOW_BONDED;
    }

    public static boolean isAllowed(Decision decision) {
        return decision == Decision.ALLOW_BONDED;
    }

    public static boolean isActivePeer(String activeAddress, String candidateAddress, boolean bonded) {
        String active = normalizeAddress(activeAddress);
        String candidate = normalizeAddress(candidateAddress);
        return bonded && active != null && active.equals(candidate);
    }

    public static String normalizeAddress(String address) {
        if (address == null || address.length() != 17) return null;
        for (int index = 0; index < address.length(); index++) {
            char value = address.charAt(index);
            if (index % 3 == 2) {
                if (value != ':') return null;
            } else if (!isHex(value)) {
                return null;
            }
        }
        return address.toUpperCase(Locale.US);
    }

    private static boolean isHex(char value) {
        return value >= '0' && value <= '9'
                || value >= 'a' && value <= 'f'
                || value >= 'A' && value <= 'F';
    }
}
