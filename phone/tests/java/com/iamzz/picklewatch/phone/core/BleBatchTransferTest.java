package com.iamzz.picklewatch.phone.core;

import com.iamzz.picklewatch.protocol.BleBatchProtocol;
import com.iamzz.picklewatch.protocol.BleSyncProtocol;
import com.iamzz.picklewatch.protocol.BleAckGate;
import com.iamzz.picklewatch.core.PendingSessionRepository;
import com.iamzz.picklewatch.core.PendingBatchSnapshot;
import java.io.File;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Exercises production pack/validate/store/ACK/pending cleanup, without Android or real workouts. */
public final class BleBatchTransferTest {
 public static void main(String[] args) throws Exception {
  File dir=Files.createTempDirectory("ble-batch-tests-").toFile();
  try {
   List<BleBatchProtocol.Entry> entries=new ArrayList<BleBatchProtocol.Entry>();
   long now=System.currentTimeMillis();
   for(int i=0;i<5;i++) entries.add(new BleBatchProtocol.Entry("batch-test-"+i,json("batch-test-"+i,now-i*86400000L).getBytes(StandardCharsets.UTF_8)));
   File snapshotDir=new File(dir,"snapshot"); snapshotDir.mkdirs();
   List<PendingBatchSnapshot.Source> sources=new ArrayList<PendingBatchSnapshot.Source>();
   for(BleBatchProtocol.Entry entry:entries){
    File file=new File(snapshotDir,entry.id+".json");Files.write(file.toPath(),entry.jsonUtf8);
    sources.add(new PendingBatchSnapshot.Source(entry.id,file));
   }
   BleBatchProtocol.Transfer transfer=PendingBatchSnapshot.capture(sources);
   check(transfer.entries.size()==5,"5 original sessions in one envelope");
   List<BleBatchProtocol.Entry> reversed=new ArrayList<BleBatchProtocol.Entry>(entries);java.util.Collections.reverse(reversed);
   check(java.util.Arrays.equals(transfer.envelope,BleBatchProtocol.build(reversed).envelope),"deterministic ID and manifest");
   List<BleBatchProtocol.Entry> parsed=BleBatchProtocol.parse(transfer.envelope);
   check(parsed.size()==5,"all original days/history retained");
   for(BleBatchProtocol.Entry e:parsed)check(new String(e.jsonUtf8,StandardCharsets.UTF_8).equals(json(e.id,now-Integer.parseInt(e.id.substring(e.id.length()-1))*86400000L)),"byte-preserving originals");
   BleSyncProtocol.FrameCollector c=new BleSyncProtocol.FrameCollector();
   final int[] transportStarts={0};
   BleBatchProtocol.send(transfer,new BleBatchProtocol.Transport(){
    @Override public void send(BleBatchProtocol.Transfer batch){
     transportStarts[0]++;
     for(byte[] f:BleSyncProtocol.frames(batch.envelope,244))c.accept(f);
    }
   });
   SessionRepository repo=new SessionRepository(new File(dir,"phone"));
   final List<String> savedIds=new ArrayList<>();
   BleStoredTransfer.Saved observer=new BleStoredTransfer.Saved(){
    public void accept(String id){savedIds.add(id);throw new IllegalStateException("export unavailable");}
   };
   BleStoredTransfer.Result stored=BleStoredTransfer.store(repo,c.takeCompletedEnvelope(),now,observer);
   check(savedIds.size()==5,"export failure does not block durable ACK");
   SessionSummary sample=repo.find("batch-test-0",now);
   HealthWorkout workout=new HealthWorkout(sample);
   check(workout.start==now-60000 && workout.end==now && workout.calories==7350,"exact times and energy units");
   check(workout.notes.contains("挥拍 "+sample.swings) && workout.notes.contains(sample.scoreUs+":"+sample.scoreOpponent),"notes");
   check(workout.clientId.equals(new HealthWorkout(sample.withScores(1,2)).clientId),"stable client ID");
   check(stored.recordCount==5 && repo.list(now).size()==5 && transportStarts[0]==1,"one receive lifecycle stores five games");
   check(repo.healthIds().size()==5,"history independent of new delivery callbacks");
   repo.updateScores(sample,11,7,now);
   HealthWorkout edited=new HealthWorkout(repo.find(sample.id,now));
   check(edited.notes.contains("比分 11:7") && edited.clientId.equals(workout.clientId),"backfill corrected score");
   BleAckGate gate=new BleAckGate();gate.finalSubmitted(true);
   check(gate.accept(transfer.id,transfer.envelope,stored.ack),"full batch bound ACK");
   check(!gate.takeSuccess(),"no delete before END confirmation");gate.finalConfirmed(true);
   check(gate.takeSuccess()&&!gate.takeSuccess(),"exact once success");
   File watch=new File(dir,"watch");watch.mkdirs();
   for(BleBatchProtocol.Entry e:entries)Files.write(new File(watch,e.id+".json").toPath(),e.jsonUtf8);
   Files.write(new File(watch,"unrelated.json").toPath(),json("unrelated",now).getBytes(StandardCharsets.UTF_8));
   for(BleBatchProtocol.Entry e:parsed)check(PendingSessionRepository.removeAcknowledged(watch,e.id,e.jsonUtf8),"only ACKed exact originals removed");
   check(new File(watch,"unrelated.json").isFile(),"unrelated pending preserved");
   BleStoredTransfer.Result duplicate=BleStoredTransfer.store(repo,transfer.envelope,now,observer);
   check(savedIds.size()==5,"no duplicate enqueue");
   check(java.util.Arrays.equals(stored.ack,duplicate.ack)&&repo.list(now).size()==5,"lost ACK/retry idempotent");
   byte[] changed=transfer.envelope.clone();changed[changed.length-1]^=1;
   check(!BleSyncProtocol.verifyAck(transfer.id,changed,stored.ack),"modified batch ACK rejected");
   expectFailure(repo,changed,now);
   check(repo.list(now).size()==5,"tampered envelope cannot alter durable history");
   File partialRoot=new File(dir,"partial");
   File blocker=new File(partialRoot,"synced_sessions/batch-test-2.json.tmp");blocker.mkdirs();Files.write(new File(blocker,"block").toPath(),new byte[]{1});
   SessionRepository partial=new SessionRepository(partialRoot);
   expectFailure(partial,transfer.envelope,now);
   check(partial.list(now).size()==2,"partial disk failure no batch ACK; already durable files retained");
   for(PendingBatchSnapshot.Source source:sources)check(source.file.isFile(),"all original watch snapshot files retained on partial failure");
   check(new File(watch,"unrelated.json").isFile(),"failure never deletes watch history");
   new File(blocker,"block").delete();blocker.delete();
   BleStoredTransfer.Result retried=BleStoredTransfer.store(partial,transfer.envelope,now);
   check(retried.recordCount==5&&partial.list(now).size()==5,"partial retry deduplicates originals");
   List<BleBatchProtocol.Entry> invalid=new ArrayList<BleBatchProtocol.Entry>(entries);
   invalid.set(4,new BleBatchProtocol.Entry("batch-test-4","{}".getBytes(StandardCharsets.UTF_8)));
   SessionRepository invalidRepo=new SessionRepository(new File(dir,"invalid"));
   expectFailure(invalidRepo,BleBatchProtocol.build(invalid).envelope,now);
   check(invalidRepo.list(now).isEmpty(),"validate entire manifest before any store");
   List<BleBatchProtocol.Entry> conflict=new ArrayList<BleBatchProtocol.Entry>(entries);
   conflict.set(0,new BleBatchProtocol.Entry("batch-test-0",json("batch-test-0",now).replace("\"score_opponent\":8","\"score_opponent\":9").getBytes(StandardCharsets.UTF_8)));
   expectFailure(repo,BleBatchProtocol.build(conflict).envelope,now);
   check(repo.list(now).size()==5,"conflict no replacement/no ACK");
   expectFailure(new SessionRepository(new File(dir,"quota"),1,1000000),transfer.envelope,now);
   boolean oversized=false;try{BleBatchProtocol.build(java.util.Collections.singletonList(new BleBatchProtocol.Entry("too-big",new byte[BleSyncProtocol.MAX_SUMMARY_BYTES+1])));}catch(IllegalArgumentException expected){oversized=true;}
   check(oversized,"oversize rejected without ACK");
   // Five maximum-sized originals still fit one transport batch; preserve the single-record cap.
   List<BleBatchProtocol.Entry> large=new ArrayList<BleBatchProtocol.Entry>();
   List<PendingBatchSnapshot.Source> manySources=new ArrayList<PendingBatchSnapshot.Source>();
   for(int i=0;i<17;i++){
    String id="large-"+i; byte[] raw=json(id,now).getBytes(StandardCharsets.UTF_8);
    byte[] padded=new byte[BleSyncProtocol.MAX_SUMMARY_BYTES];java.util.Arrays.fill(padded,(byte)' ');System.arraycopy(raw,0,padded,0,raw.length);
    if(i<5)large.add(new BleBatchProtocol.Entry(id,padded));
    File f=new File(snapshotDir,id+".json");Files.write(f.toPath(),padded);manySources.add(new PendingBatchSnapshot.Source(id,f));
   }
   BleBatchProtocol.Transfer maximumFive=BleBatchProtocol.build(large);
   check(maximumFive.envelope.length>BleSyncProtocol.MAX_SUMMARY_BYTES&&BleBatchProtocol.parse(maximumFive.envelope).size()==5,"5 max-size records one batch");
   BleBatchProtocol.Transfer prefix=PendingBatchSnapshot.capture(manySources);
   check(prefix.entries.size()>1&&prefix.entries.size()<17&&prefix.envelope.length<=BleSyncProtocol.MAX_ENVELOPE_BYTES,"oversized backlog split into bounded multi-record batches");
   List<BleBatchProtocol.Entry> tooMany=new ArrayList<BleBatchProtocol.Entry>();
   for(int i=0;i<17;i++)tooMany.add(new BleBatchProtocol.Entry("count-"+i,entries.get(0).jsonUtf8));
   boolean countRejected=false;try{BleBatchProtocol.build(tooMany);}catch(IllegalArgumentException expected){countRejected=true;}
   check(countRejected,"record count hard cap");
   BleBatchProtocol.Entry first=entries.get(0);File changedLocal=new File(watch,first.id+".json");
   Files.write(changedLocal.toPath(),(new String(first.jsonUtf8,StandardCharsets.UTF_8)+" ").getBytes(StandardCharsets.UTF_8));
   check(!PendingSessionRepository.removeAcknowledged(watch,first.id,first.jsonUtf8)&&changedLocal.isFile(),"changed snapshot retained");
   System.out.println("PASS BLE batch: 5 originals/one envelope, deterministic manifest, durable store/ACK order, exact cleanup, partial disk retry/dedup, invalid/conflict/quota/oversize");
  } finally { remove(dir); }
 }
 static void expectFailure(SessionRepository repo,byte[] env,long now)throws Exception{
  boolean failed=false;try{BleStoredTransfer.store(repo,env,now);}catch(java.io.IOException expected){failed=true;}check(failed,"no ACK on failed store/validation");
 }
    static String json(String id, long start) {
        return "{\"id\":\"" + id + "\","
                + "\"started_at_ms\":" + (start-60000) + ",\"ended_at_ms\":" + start + ","
                + "\"active_ms\":60000,\"swings\":" + 2 + ","
                + "\"cadence_per_min\":2.0,\"intensity_avg\":45.0,"
                + "\"intensity_max\":70.0,"
                + "\"estimated_speed_avg_kmh\":32.0,"
                + "\"estimated_speed_max_kmh\":46.0,"
                + "\"speed_estimated\":true,"
                + "\"speed_source\":\"wrist_gyroscope_effective_radius\","
                + "\"speed_effective_radius_m\":0.75,"
                + "\"forehand\":1,\"backhand\":1,"
                + "\"serve\":0,\"other\":0,\"heart_current\":110,"
                + "\"heart_avg\":100,\"heart_max\":120,\"score_us\":11,"
                + "\"score_opponent\":8,\"rally_count\":1,"
                + "\"current_rally_swings\":2,\"longest_rally_swings\":2,"
                + "\"rally_gap_ms\":8000,\"rally_inference_experimental\":true,"
                + "\"rally_inference_source\":\"wrist_motion_only\",\"weight_kg\":70,"
                + "\"estimated_calories_kcal\":7.35,\"calorie_met\":6.0,"
                + "\"calories_estimated\":true,\"handedness\":\"right\","
                + "\"classification_experimental\":true,"
                + "\"csv\":\"" + id + ".csv\",\"json\":\"" + id + ".json\"}";
    }
 static void check(boolean v,String m){if(!v)throw new AssertionError(m);}
 static void remove(File f){File[] children=f.listFiles();if(children!=null)for(File c:children)remove(c);f.delete();}
}