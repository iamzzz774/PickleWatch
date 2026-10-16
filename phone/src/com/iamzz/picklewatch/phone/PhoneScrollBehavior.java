package com.iamzz.picklewatch.phone;
public final class PhoneScrollBehavior {
 public static final long DOUBLE_TAP_TIMEOUT_MS=320L; public static final float MAX_TAP_MOVEMENT_DP=18f;
 private PhoneScrollBehavior() {}
 public static boolean isDoubleTap(long previousUp,long currentUp,float dx,float dy){return previousUp>0&&currentUp>=previousUp&&currentUp-previousUp<=DOUBLE_TAP_TIMEOUT_MS&&Math.abs(dx)<=MAX_TAP_MOVEMENT_DP&&Math.abs(dy)<=MAX_TAP_MOVEMENT_DP;}
}
