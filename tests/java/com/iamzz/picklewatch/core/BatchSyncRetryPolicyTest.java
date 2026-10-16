package com.iamzz.picklewatch.core;
public final class BatchSyncRetryPolicyTest {
 public static void runAll() {
  TestSupport.assertEquals(1,BatchSyncRetryPolicy.MAX_ATTEMPTS_PER_RECORD,"one attempt");
  for(int i=0;i<10;i++) {
   TestSupport.assertFalse(BatchSyncRetryPolicy.canRetry(i),"manual retry only");
   TestSupport.assertEquals(0L,BatchSyncRetryPolicy.retryDelayMs(i),"no automatic retries");
  }
  TestSupport.assertTrue(BatchSyncRetryPolicy.stopBatchAfterFailure(),"stop with remaining pending");
 }
}
