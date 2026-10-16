package com.iamzz.picklewatch.phone.core;
import java.util.*;
import java.io.*;
import javax.xml.parsers.*;
import org.w3c.dom.*;
public final class TcxExporterTest {
 static SessionSummary session(int avg,int max,double cal) {
  return new SessionSummary("a<&\"'",1700000000123L,1700000060456L,30001L,12,0,0,0,0,0,0,0,0,0,0,avg,max,0,0,0,0,0,70,cal,"right",Collections.<SwingEvent>emptyList(),false,"");
 }
 static void dailyExport() throws Exception {
  SessionSummary first=session(90,120,7.35);
  SessionSummary second=new SessionSummary("second<&",1700003600123L,1700003720456L,60001L,23,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,80,8.2,"left",Collections.<SwingEvent>emptyList(),false,"");
  SessionDayGroup day=SessionDayGroup.group(Arrays.asList(first,second),TimeZone.getTimeZone("UTC"),100).get(0);
  String xml=TcxExporter.exportDay(day);
  DocumentBuilderFactory f=DocumentBuilderFactory.newInstance(); f.setNamespaceAware(true);
  Document d=f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes("UTF-8")));
  NodeList activities=d.getElementsByTagNameNS(TcxExporter.NS,"Activity");
  check(activities.getLength()==1,"exactly one daily workout Activity");
  check(d.getElementsByTagNameNS(TcxExporter.NS,"Lap").getLength()==1 && d.getElementsByTagNameNS(TcxExporter.NS,"Trackpoint").getLength()==0,"one Lap, no fake timeline");
  Element a=(Element)activities.item(0);
  check(a.getElementsByTagNameNS(TcxExporter.NS,"TotalTimeSeconds").item(0).getTextContent().equals("90.002"),"sum active durations excludes pauses and hour gap");
  check(a.getElementsByTagNameNS(TcxExporter.NS,"Id").item(0).getTextContent().equals("2023-11-14T22:13:20.123Z"),"earliest actual start");
  String notes=a.getElementsByTagNameNS(TcxExporter.NS,"Notes").item(0).getTextContent();
  check(a.getElementsByTagNameNS(TcxExporter.EXT,"HealthSportMode").item(0).getTextContent().equals("612"),"daily native pickleball sport code");
  check(a.getElementsByTagNameNS(TcxExporter.EXT,"HealthSportName").item(0).getTextContent().equals("匹克球"),"daily native pickleball sport name");
  check(notes.equals("匹克球 · 2 局") && !notes.contains("候选") && !notes.contains("会话ID"),"concise imported daily notes");
  check(a.getElementsByTagNameNS(TcxExporter.NS,"Calories").item(0).getTextContent().equals("16"),"sum then round original calories, no phone weight recompute");
  check(a.getElementsByTagNameNS(TcxExporter.NS,"MaximumHeartRateBpm").item(0).getTextContent().equals("120"),"max recorded HR");
  check(!xml.contains("AverageHeartRateBpm") && !xml.contains("<HeartRateBpm>") && !xml.contains("Distance") && !xml.contains("Speed") && !xml.contains("<Time>"),"unsupported average HR and continuous metrics omitted");
  check(first.activeMs==30001L && second.activeMs==60001L && first.estimatedCaloriesKcal==7.35,"source records unchanged");
  check(xml.equals(TcxExporter.exportDay(SessionDayGroup.group(Arrays.asList(second,first,first),TimeZone.getTimeZone("UTC")).get(0))),"deterministic ID dedupe and ordering");
  SessionSummary overlap=new SessionSummary("overlap",first.startedAtMs,first.endedAtMs,10000L,0,0,0,0,0,0,0,0,0,0,0,0,130,0,0,0,0,0,70,Double.NaN,"right",Collections.<SwingEvent>emptyList(),false,"");
  String overlapXml=TcxExporter.exportDay(SessionDayGroup.group(Arrays.asList(first,overlap),TimeZone.getTimeZone("UTC")).get(0));
  check(overlapXml.contains("<TotalTimeSeconds>40.001</TotalTimeSeconds>") && !overlapXml.contains("<Calories>"),"distinct overlapping IDs retain per-session active sums, unknown calories omit aggregate");
  try {TcxExporter.exportDay(SessionDayGroup.group(Arrays.asList(first,session(91,120,7.35)),TimeZone.getTimeZone("UTC")).get(0));throw new AssertionError("conflicting duplicate accepted");}catch(IllegalArgumentException expected){}
  String name=TcxFileContract.dayFileName(day.dayStartMs);
  check(!name.equals(TcxFileContract.fileName(day.dayStartMs)),"day filename distinct from single");
  TcxSaveTransactionTest.Fake provider=new TcxSaveTransactionTest.Fake();
  provider.names.put("old",name); provider.data.put("old",new byte[]{9}); provider.suffix=".bin";
  byte[] bytes=xml.getBytes("UTF-8");
  String saved=TcxSaveTransaction.save(provider,name,bytes);
  check(!saved.equals(name) && saved.endsWith("-1.tcx") && provider.data.get("old")[0]==9,"daily collision never overwrites");
  check(Arrays.equals(bytes,provider.data.get("renamed")),"daily saved XML byte readback");
  check(!TcxExporter.exportDay(SessionDayGroup.group(Collections.singletonList(first),TimeZone.getTimeZone("UTC")).get(0)).contains("<Track>"),"one-session daily export also has no synthetic timeline");
  List<SessionSummary> many=new ArrayList<SessionSummary>();
  for(int i=0;i<501;i++)many.add(new SessionSummary("s"+i,first.startedAtMs,first.endedAtMs,1000L,1,0,0,0,0,0,0,0,0,1,0,0,0,0,0,0,0,0,70,1,"right",Collections.<SwingEvent>emptyList(),false,""));
  String large=TcxExporter.exportDay(SessionDayGroup.group(many,TimeZone.getTimeZone("UTC")).get(0));
  Document largeDoc=f.newDocumentBuilder().parse(new ByteArrayInputStream(large.getBytes("UTF-8")));
  check(largeDoc.getElementsByTagNameNS(TcxExporter.NS,"Activity").getLength()==1 && large.contains("<TotalTimeSeconds>501.000</TotalTimeSeconds>") && large.contains("匹克球 · 501 局"),"over 500 records still one complete aggregate");
  System.out.println("PASS: daily one Activity/Lap, 501-session cardinality, true active sums/no gaps or fake timeline, calories/swings/max HR, omitted unsupported average, dedupe/conflicts/overlap, source preservation, escaped XML + collision-safe save/readback");
 }
 static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
 public static void main(String[] args)throws Exception {
  dailyExport();
  check(TcxFileContract.MIME_TYPE.equals("application/vnd.garmin.tcx+xml"),"TCX share MIME");
  check(TcxFileContract.fileName(1790070676298L).equals("PickleWatch-1790070676298.tcx"),"reported filename stays .tcx");
  for(long t:new long[]{0L,1L,Long.MAX_VALUE}) {
   String name=TcxFileContract.fileName(t);
   check(name.equals(TcxFileContract.fileName(t)) && name.endsWith(".tcx") && !name.contains("+xml"),"stable filename boundary");
  }
  TimeZone old=TimeZone.getDefault(); Locale loc=Locale.getDefault();
  try {
   TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Honolulu")); Locale.setDefault(Locale.GERMANY);
   String x=TcxExporter.export(session(90,120,7.35));
   TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
   check(x.equals(TcxExporter.export(session(90,120,7.35))),"timezone independence");
   check(x.contains("2023-11-14T22:13:20.123Z")&&x.contains("2023-11-14T22:14:20.456Z"),"real UTC timestamps");
   check(x.contains("<TotalTimeSeconds>30.001</TotalTimeSeconds>"),"active duration exact");
   check(!x.contains("Distance")&&!x.contains("Speed")&&!x.contains("Creator")&&!x.contains("<HeartRateBpm>"),"no invented metrics/identity/HR series");
   check(x.contains("<AverageHeartRateBpm><Value>90</Value>")&&x.contains("<MaximumHeartRateBpm><Value>120</Value>"),"real HR aggregates");
   DocumentBuilderFactory f=DocumentBuilderFactory.newInstance(); f.setNamespaceAware(true);
   Document d=f.newDocumentBuilder().parse(new ByteArrayInputStream(x.getBytes("UTF-8")));
   check(d.getElementsByTagNameNS(TcxExporter.NS,"Notes").item(0).getTextContent().equals("匹克球"),"concise imported single notes");
   check(TcxExporter.escape("a<&\"'").equals("a&lt;&amp;&quot;&apos;"),"XML escaping helper remains safe");
   check(d.getElementsByTagNameNS(TcxExporter.EXT,"HealthSportMode").item(0).getTextContent().equals("612"),"native OPPO pickleball sport code");
   String missing=TcxExporter.export(session(0,0,Double.NaN));
   check(!missing.contains("HeartRateBpm")&&!missing.contains("<Calories>"),"missing omitted not zero-filled");
   check(!TcxExporter.export(session(0,0,-1)).contains("<Calories>"),"invalid calories omitted");
   check(TcxExporter.export(session(0,0,0)).contains("<Calories>0</Calories>"),"real zero retained");
   check(TcxExporter.escape("x\u0001y").equals("xy"),"invalid XML control removed");
   System.out.println("PASS: TCX UTC/timezones, XML escaping/parser, real duration/HR, missing values, no invented fields");
  } finally {TimeZone.setDefault(old);Locale.setDefault(loc);}
 }
}
