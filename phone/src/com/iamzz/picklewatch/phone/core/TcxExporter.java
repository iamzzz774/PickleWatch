package com.iamzz.picklewatch.phone.core;
import java.text.SimpleDateFormat;
import java.util.*;
/** Sample-shaped OPPO candidate, not a claim of vendor import or strict Garmin schema validity. */
public final class TcxExporter {
 public static final String NS="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2.2";
 public static final String EXT="http://www.garmin.com/xmlschemas/ActivityExtension/v2.2";
 private TcxExporter(){}
 public static String export(SessionSummary s) { return exportSessions(Collections.singletonList(s)); }
 /** One summary workout, not a fictional continuous timeline. Duplicate IDs never double count. */
 public static String exportDay(SessionDayGroup day) {
  if(day==null||day.sessions.isEmpty())throw new IllegalArgumentException("empty day");
  Map<String,SessionSummary> unique=new TreeMap<String,SessionSummary>();
  for(SessionSummary s:day.sessions){
   if(s==null||s.id==null)throw new IllegalArgumentException("missing session");
   validateTiming(s);
   SessionSummary previous=unique.get(s.id);
   if(previous!=null && (previous.swings!=s.swings || !export(previous).equals(export(s)) || !Objects.equals(previous.rawJson,s.rawJson)))
    throw new IllegalArgumentException("conflicting session id");
   unique.put(s.id,s);
  }
  long start=Long.MAX_VALUE,active=0; int maxHeart=0;
  double calories=0; boolean caloriesComplete=true;
  for(SessionSummary s:unique.values()){
   start=Math.min(start,s.startedAtMs);
   if(Long.MAX_VALUE-active<s.activeMs)throw new IllegalArgumentException("duration overflow");
   active+=s.activeMs; maxHeart=Math.max(maxHeart,s.heartMax);
   if(Double.isNaN(s.estimatedCaloriesKcal)||Double.isInfinite(s.estimatedCaloriesKcal)||s.estimatedCaloriesKcal<0)caloriesComplete=false;
   else calories+=s.estimatedCaloriesKcal;
  }
  StringBuilder x=documentStart(); String time=utc(start);
  x.append("<Activity Sport=\"Other\"><Id>").append(time).append("</Id><Lap StartTime=\"").append(time).append("\"><TotalTimeSeconds>")
   .append(String.format(Locale.US,"%.3f",active/1000.0)).append("</TotalTimeSeconds>");
  if(caloriesComplete&&!Double.isInfinite(calories))x.append("<Calories>").append(Math.round(calories)).append("</Calories>");
  if(maxHeart>0)x.append("<MaximumHeartRateBpm><Value>").append(maxHeart).append("</Value></MaximumHeartRateBpm>");
  x.append("</Lap><Notes>").append(escape("匹克球 · "+unique.size()+" 局")).append("</Notes>");
  appendSport(x);
  return x.append("</Activity></Activities></TrainingCenterDatabase>").toString();
 }
 private static void validateTiming(SessionSummary s){
  if(s==null||s.startedAtMs<=0||s.endedAtMs<s.startedAtMs||s.activeMs<0||s.activeMs>s.endedAtMs-s.startedAtMs)throw new IllegalArgumentException("invalid session timing");
 }
 private static StringBuilder documentStart(){
  return new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<TrainingCenterDatabase xmlns=\"").append(NS).append("\" xmlns:ns3=\"").append(EXT).append("\"><Activities>");
 }
 private static void appendSport(StringBuilder x){
  x.append("<Extensions><ns3:ActivityExt><ns3:HealthSportMode>612</ns3:HealthSportMode><ns3:HealthSportName>匹克球</ns3:HealthSportName></ns3:ActivityExt></Extensions>");
 }
 private static String exportSessions(List<SessionSummary> sessions) {
  StringBuilder x=new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<TrainingCenterDatabase xmlns=\"").append(NS).append("\" xmlns:ns3=\"").append(EXT).append("\"><Activities>");
  for(SessionSummary session:sessions)appendActivity(x,session);
  return x.append("</Activities></TrainingCenterDatabase>").toString();
 }
 private static void appendActivity(StringBuilder x,SessionSummary s) {
  if(s==null||s.startedAtMs<=0||s.endedAtMs<s.startedAtMs||s.activeMs<0||s.activeMs>s.endedAtMs-s.startedAtMs)throw new IllegalArgumentException("invalid session timing");
  String start=utc(s.startedAtMs),end=utc(s.endedAtMs);
  x.append("<Activity Sport=\"Other\"><Id>").append(start).append("</Id><Lap StartTime=\"").append(start).append("\"><TotalTimeSeconds>").append(String.format(Locale.US,"%.3f",s.activeMs/1000.0)).append("</TotalTimeSeconds>");
  if(!Double.isNaN(s.estimatedCaloriesKcal)&&!Double.isInfinite(s.estimatedCaloriesKcal)&&s.estimatedCaloriesKcal>=0)x.append("<Calories>").append(Math.round(s.estimatedCaloriesKcal)).append("</Calories>");
  if(s.heartAverage>0)x.append("<AverageHeartRateBpm><Value>").append(s.heartAverage).append("</Value></AverageHeartRateBpm>");
  if(s.heartMax>0)x.append("<MaximumHeartRateBpm><Value>").append(s.heartMax).append("</Value></MaximumHeartRateBpm>");
  x.append("<Track><Trackpoint><Time>").append(start).append("</Time></Trackpoint><Trackpoint><Time>").append(end).append("</Time></Trackpoint></Track></Lap><Notes>").append(escape("匹克球")).append("</Notes><Extensions><ns3:ActivityExt><ns3:HealthSportMode>612</ns3:HealthSportMode><ns3:HealthSportName>匹克球</ns3:HealthSportName></ns3:ActivityExt></Extensions></Activity>");
 }
 private static String utc(long ms){SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",Locale.US);f.setTimeZone(TimeZone.getTimeZone("UTC"));return f.format(new Date(ms));}
 static String escape(String s){StringBuilder b=new StringBuilder();for(int i=0;i<s.length();){int c=s.codePointAt(i);i+=Character.charCount(c);if(!(c==9||c==10||c==13||c>=32&&c<=0xD7FF||c>=0xE000&&c<=0xFFFD||c>=0x10000&&c<=0x10FFFF))continue;switch(c){case '&':b.append("&amp;");break;case '<':b.append("&lt;");break;case '>':b.append("&gt;");break;case 34:b.append("&quot;");break;case 39:b.append("&apos;");break;default:b.appendCodePoint(c);}}return b.toString();}
}
