package com.iamzz.picklewatch.phone;
/** Pure geometry contract for edge-to-edge phone chrome. */
public final class PhoneInsetGeometry {
    public static final int TOOLBAR_HEIGHT_DP = 56;
    public static final int TOOLBAR_HORIZONTAL_PADDING_DP = 20;
    private PhoneInsetGeometry() {}
    public static int toolbarHeight(int toolbarHeight, int topInset) {
        return Math.max(0, toolbarHeight) + Math.max(0, topInset);
    }
}
