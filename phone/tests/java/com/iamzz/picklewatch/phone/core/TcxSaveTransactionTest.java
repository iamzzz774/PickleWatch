package com.iamzz.picklewatch.phone.core;
import java.io.*;
import java.util.*;
public final class TcxSaveTransactionTest {
 static int checks;
 static void check(boolean b) { checks++; if (!b) throw new AssertionError("check " + checks); }
 static final class Fake implements TcxSaveTransaction.Provider {
  Map<String,String> names = new HashMap<String,String>(); Map<String,byte[]> data = new HashMap<String,byte[]>();
  String suffix="", mode=""; int writes, deletes, renames;
  public Map<String,String> children() { return new HashMap<String,String>(names); }
  public String create(String n) { if (mode.equals("reuse")) return "old"; names.put("new", n+suffix); if(mode.equals("race")) names.put("racer",n); return "new"; }
  public String name(String id) { return mode.equals("metadata") ? null : names.get(id); }
  public String rename(String id,String n) throws IOException {
   renames++; if (mode.equals("refuse")) throw new IOException("rename unsupported");
   if (mode.equals("null")) return null;
   if (mode.equals("wrong")) { names.put(id,n+".bin");return id; }
   if (mode.equals("existing")) return "old";
   names.remove(id); names.put("renamed", n); return "renamed";
  }
  public void write(String id, byte[] b) { writes++; data.put(id, mode.equals("corrupt") || mode.equals("cleanup") ? new byte[]{0} : mode.equals("extra") ? new byte[]{1,2,3} : b); }
  public InputStream read(String id) { return new ByteArrayInputStream(data.get(id)); }
  public void delete(String id) throws IOException { deletes++; if (mode.equals("cleanup")) throw new IOException("delete refused"); names.remove(id);data.remove(id); }
 }
 static void fails(Fake f) throws Exception { try { TcxSaveTransaction.save(f,"PickleWatch-1.tcx",new byte[]{1,2});throw new AssertionError("false success"); } catch(IOException expected) {} }
 public static void main(String[] args) throws Exception {
  for(String suffix:new String[]{"", ".bin", ".tcx+xml"}) {
   Fake f=new Fake(); f.suffix=suffix; check(TcxSaveTransaction.save(f,"PickleWatch-1.tcx",new byte[]{1,2}).equals("PickleWatch-1.tcx"));
   check(f.writes==1);check(f.renames==(suffix.isEmpty()?0:1));check(f.deletes==0);
  }
  Fake f=new Fake(); f.names.put("old","PickleWatch-1.tcx");f.data.put("old",new byte[]{9}); f.suffix=".bin";
  check(TcxSaveTransaction.save(f,"PickleWatch-1.tcx",new byte[]{1,2}).equals("PickleWatch-1-1.tcx"));check(f.data.get("old")[0]==9);
  for(String mode:new String[]{"refuse","null","wrong","existing"}) { f=new Fake();f.mode=mode;f.suffix=".bin"; f.names.put("old","untouched.tcx");fails(f);check(f.writes==0);check(f.names.containsKey("old"));check(f.deletes==(mode.equals("existing")?0:1)); }
  f=new Fake();f.mode="reuse";f.names.put("old","PickleWatch-1.tcx");fails(f);check(f.writes==0 && f.deletes==0);
  f=new Fake();f.mode="corrupt";fails(f);check(f.deletes==1);
  f=new Fake();f.mode="race";f.suffix=".bin";fails(f);check(f.writes==0 && f.renames==0 && f.names.containsKey("racer"));
  f=new Fake();f.mode="metadata";fails(f);check(f.writes==0 && f.deletes==1);
  f=new Fake();f.mode="extra";fails(f);check(f.deletes==1);
  f=new Fake();f.mode="cleanup";try { TcxSaveTransaction.save(f,"PickleWatch-1.tcx",new byte[]{1,2});throw new AssertionError(); }catch(IOException e){check(e.getMessage().contains("清理失败"));}
  try { TcxFileContract.requireExact("x.tcx",null);throw new AssertionError(); }catch(IOException expected){checks++;}
  Set<String> names=new HashSet<String>(Arrays.asList("x.tcx","x-1.tcx"));check(TcxFileContract.uniqueName("x.tcx",names).equals("x-2.tcx"));
  System.out.println("TCX transaction: " + checks + " assertions passed (fake provider, not device validation)");
 }
}
