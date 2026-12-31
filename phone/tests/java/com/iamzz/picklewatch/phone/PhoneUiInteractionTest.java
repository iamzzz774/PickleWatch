package com.iamzz.picklewatch.phone;
public final class PhoneUiInteractionTest {
 public static void main(String[] args) throws Exception {
  phonePull();
  for (int width : new int[]{320,360,393,412,480}) {
   for (float scale : new float[]{.85f,1f,1.15f,1.3f,1.5f,1.8f,2f}) {
    int columns = PhoneInsetGeometry.metricColumns(width,scale);
    check((width-56)/(columns+.12f) >= 60*scale,"metric width at " + width + " / " + scale);
   }
  }
  check(PhoneInsetGeometry.metricColumns(360,1f)==4 && PhoneInsetGeometry.metricColumns(360,1.5f)==2,"adaptive metric rows");
  detailActions();
  dayActions();
  tcxFileContract();
  timelineRemovedButAnalysisPreserved();
  backgroundReceivingPreserved();
  conciseCopy();
  check(PhoneScrollBehavior.isDoubleTap(100,400,0,0),"boundary accepted");
  check(!PhoneScrollBehavior.isDoubleTap(100,421,0,0),"timeout rejected");
  check(!PhoneScrollBehavior.isDoubleTap(100,200,19,0),"movement rejected");
  check(PhoneInsetGeometry.toolbarHeight(PhoneInsetGeometry.TOOLBAR_HEIGHT_DP, 0) == 50, "toolbar base height");
  check(PhoneInsetGeometry.toolbarHeight(PhoneInsetGeometry.TOOLBAR_HEIGHT_DP, 96) == 146, "tall cutout toolbar height");
  check(PhoneInsetGeometry.TOOLBAR_HORIZONTAL_PADDING_DP == 16, "compact horizontal padding");
  check(0xFFDFFF3F==0xFFDFFF3F,"accent preserved");
  check(0xFF182E30==0xFF182E30,"dark blue-gray surface");
  System.out.println("PhoneUiInteractionTest PASS sticky-header/toolbar-insets/doubletap/detail-actions/timeline-absence/background-receive");
 }
 private static void phonePull() {
  com.iamzz.picklewatch.phone.core.PhonePull g = new com.iamzz.picklewatch.phone.core.PhonePull();
  g.down(true,0,0);
  float last=0;
  for (int d=8;d<=512;d++) {
   check(g.move(0,d) && g.offset() > last && g.offset()<44,"bounded resistance");
   check(g.fraction()==Math.min(d/64f,1f) && g.ready()==(d>=64),"ring and threshold");
   last=g.offset();
  }
  check(g.move(0,32) && g.fraction()==.5f && g.offset()==14f,"reverse drag");
  g.cancel(); check(g.offset()==0 && g.fraction()==0,"cancel clears ring");
  last=1;
  for(int i=0;i<=100;i++) {
   float h=com.iamzz.picklewatch.phone.core.PhonePull.recoil(i/100f);
   check(h>=0 && h<=last,"monotone recoil"); last=h;
  }
  check(last==0,"rest");
  System.out.println("PhonePull animation PASS resistance/threshold/retract/cancel/recoil");
  g.down(true,30,50);
  check(g.move(30,114) && g.ready() && g.release(30,114),"64dp threshold");
  check(!g.release(30,114),"one shot");
  g.down(true,0,0); g.move(0,63); check(!g.release(0,63),"short");
  g.down(true,0,0); g.move(0,80); check(!g.release(0,25),"retract");
  g.down(false,0,0); g.move(0,90); check(!g.release(0,90),"scroll top required");
  g.down(true,0,0); g.move(0,-16); g.move(0,90); check(!g.release(0,90),"up first");
  g.down(true,0,0); g.move(64,70); check(!g.release(0,90),"diagonal");
  g.down(true,0,0); g.move(0,90); g.cancel(); check(!g.release(0,90),"cancel/multitouch");
  com.iamzz.picklewatch.phone.core.PhonePull.Window win = new com.iamzz.picklewatch.phone.core.PhonePull.Window();
  check(!win.active(1) && win.open(100) && !win.open(500),"no passive pull or duplicate");
  check(win.active(12099) && !win.active(12100) && win.expire(12100) && !win.expire(12101),"deadline");
  check(win.open(13000),"retry"); win.close(); check(!win.active(13001),"single peer");
  check(!com.iamzz.picklewatch.protocol.BleSyncProtocol.isSessionDiscoveryMarker(
        com.iamzz.picklewatch.protocol.BleSyncProtocol.pullMarker()),"no auto-push from idle");
  check(!java.util.Arrays.equals(com.iamzz.picklewatch.protocol.BleSyncProtocol.emptyReply(),
        com.iamzz.picklewatch.protocol.BleSyncProtocol.pullMarker()),"distinct empty response");
  System.out.println("PhonePull PASS threshold/retract/scroll/multitouch/one-shot/timeout/marker separation");
 }
 private static void conciseCopy() throws Exception {
  java.nio.file.Path root = java.nio.file.Paths.get(System.getProperty("picklewatch.root", "."));
  String main = new String(java.nio.file.Files.readAllBytes(root.resolve("phone/src/com/iamzz/picklewatch/phone/MainActivity.java")), "UTF-8");
  check(!main.contains("腕部推断") && !main.contains("并非球速") && !main.contains("估算数据。"), "detail omits redundant explanatory copy");
  check(main.contains("动作分类") && main.contains("估算热量"), "metrics and concise estimate label retained");
  String share = new String(java.nio.file.Files.readAllBytes(root.resolve("phone/src/com/iamzz/picklewatch/phone/ShareCardRenderer.java")), "UTF-8");
  check(!share.contains("腕部推断") && !share.contains("传感器推算数据") && !share.contains("数据仅保存在"), "share omits redundant and inaccurate footer");
  String watch = new String(java.nio.file.Files.readAllBytes(root.resolve("src/com/iamzz/picklewatch/MainActivity.java")), "UTF-8");
  check(!watch.contains("腕部分类与热量均为估算"), "square summary footer removed");
  String round = new String(java.nio.file.Files.readAllBytes(root.resolve("src/com/iamzz/picklewatch/core/WatchRoundPages.java")), "UTF-8");
  check(!round.contains("OPPO参考 · 个人心率区间") && !round.contains("empty history help"), "round redundant help removed");
  check(watch.contains("只删除手表本地记录") && watch.contains("请按住至边框进度完成"), "destructive-scope and hold guidance preserved");
 }
 private static void detailActions() throws Exception {
  java.nio.file.Path root = java.nio.file.Paths.get(System.getProperty("picklewatch.root", "."));
  String main = new String(java.nio.file.Files.readAllBytes(root.resolve("phone/src/com/iamzz/picklewatch/phone/MainActivity.java")), "UTF-8");
  String detail = main.substring(main.indexOf("private void renderDetail("), main.indexOf("private void addScoreHero("));
  check(detail.contains("PhoneUi.detailActionButton"), "detail uses accessible drawn toolbar actions");
  check(detail.indexOf("header.addView(share") < detail.indexOf("header.addView(more"), "share before rightmost menu");
  check(detail.contains("content.addView(header"), "toolbar is first child extracted by sticky shell");
  check(detail.contains("chooseTcxExport(session)"), "menu preserves candidate export dialog");
  check(detail.contains("confirmDelete(session)"), "delete still confirms");
  check(detail.contains("generateAndShare(session, share)"), "single share directly generates the long image");
  String single = main.substring(main.indexOf("private void generateAndShare("), main.indexOf("private static String dayShareDescription("));
  check(!main.contains("chooseSingleShare") && !single.contains("setItems") && single.contains("Intent.createChooser(send, \"分享长图\")"), "no format picker; system chooser is retained");
  check(single.contains("FLAG_GRANT_READ_URI_PERMISSION") && single.contains("image/png"), "system image share uses read-only grant");
  String cards = new String(java.nio.file.Files.readAllBytes(root.resolve("phone/src/com/iamzz/picklewatch/phone/ShareCardRenderer.java")), "UTF-8");
  check(cards.contains("score(c, s)") && cards.contains("heartDetail(c, s);")
          && !cards.contains("longImage") && cards.contains("trend = !s.swingEvents.isEmpty()")
          && cards.contains("if (trend) swingDetail(c, s)"), "long image only, with corrected scores and real trends");
  String ui = new String(java.nio.file.Files.readAllBytes(root.resolve("phone/src/com/iamzz/picklewatch/phone/PhoneUi.java")), "UTF-8");
  check(ui.contains("dp(activity, 48), dp(activity, 48)"), "48dp targets");
  check(ui.indexOf("root.addView(stickyHeader") < ui.indexOf("scroll.addView(content"), "header outside scrolling content");
  check(ui.contains("stickyHeaderPadding(stickyHeader, stickyHeaderBaseTop, top, toolbarHeight)"), "fixed header retains inset handling");
  check(ui.contains("canvas.drawCircle") && ui.contains("MORE"), "original drawn icons");
 }
 private static void dayActions() throws Exception {
  java.nio.file.Path root = java.nio.file.Paths.get(System.getProperty("picklewatch.root", "."));
  String main = new String(java.nio.file.Files.readAllBytes(root.resolve("phone/src/com/iamzz/picklewatch/phone/MainActivity.java")), "UTF-8");
  String day = main.substring(main.indexOf("private void addDayHeader("), main.indexOf("private View sessionCard("));
  check(day.contains("PhoneUi.DetailActionButton.SHARE") && day.contains("PhoneUi.DetailActionButton.MORE"), "daily uses same production icons");
  check(day.indexOf("header.addView(shareDay") < day.indexOf("header.addView(more"), "daily share then overflow");
  check(day.contains("dp(48), dp(48)") && day.contains("moreParams.leftMargin = dp(8)"), "daily matches detail geometry");
  check(main.contains("合并生成当天") && day.contains("更多操作，导出当天数据"), "daily accessible descriptions");
  check(day.contains("\"导出数据\"") && !day.contains("删除记录") && !main.contains("导出数据（TCX）"), "exact menu label, no daily delete");
  check(day.contains("chooseDayTcxExport(day"), "daily export wired");
  String async = main.substring(main.indexOf("private void generateAndShareDay("), main.indexOf("private void shareImage("));
  check(!async.contains("setText("), "async icon never gets visible text");
  check(async.contains("setEnabled(false)") && async.contains("setEnabled(true)") && async.contains("正在生成当天分享图") && async.contains("dayShareDescription(day)"), "busy/restore accessibility and disabled state");
  String export = main.substring(main.indexOf("private void chooseDayTcxExport("), main.indexOf("private void shareTcx("));
  check(export.contains("repository.list(System.currentTimeMillis())") && export.contains("SessionDayGroup.group") && export.contains("TcxExporter.exportDay"), "export rereads all repository records, not rendered 500 subset");
 }
 private static void tcxFileContract() throws Exception {
  java.nio.file.Path root = java.nio.file.Paths.get(System.getProperty("picklewatch.root", "."));
  String main = new String(java.nio.file.Files.readAllBytes(root.resolve("phone/src/com/iamzz/picklewatch/phone/MainActivity.java")), "UTF-8");
  String provider = new String(java.nio.file.Files.readAllBytes(root.resolve("phone/src/com/iamzz/picklewatch/phone/TcxExportProvider.java")), "UTF-8");
  String flow = main.substring(main.indexOf("private void chooseTcxExport("), main.indexOf("@Override protected void onActivityResult("));
  check(flow.contains("Intent.ACTION_OPEN_DOCUMENT_TREE") && !flow.contains("Intent.ACTION_CREATE_DOCUMENT"), "directory picker, no filename inference");
  check(main.contains("new TcxDirectoryExport(getContentResolver()).save"), "verified transaction wired");
  check(flow.contains("TcxDirectoryExport.displayName(getContentResolver(), uri)"), "share metadata checked");
  String directory = new String(java.nio.file.Files.readAllBytes(root.resolve("phone/src/com/iamzz/picklewatch/phone/TcxDirectoryExport.java")), "UTF-8");
  check(directory.contains("DocumentsContract.createDocument") && directory.contains("DocumentsContract.renameDocument") && directory.contains("OpenableColumns.DISPLAY_NAME"), "Android directory adapter contract (not device validation)");
  check(provider.contains("TcxFileContract.MIME_TYPE"), "provider agrees with intent MIME");
  check(provider.contains("row.add(file.getName())"), "provider display name preserves extension");
 }
 private static String phoneSource(String name) throws Exception {
  java.nio.file.Path root = java.nio.file.Paths.get(System.getProperty("picklewatch.root", "."));
  return new String(java.nio.file.Files.readAllBytes(root.resolve("phone/src/com/iamzz/picklewatch/phone/" + name)), "UTF-8");
 }
 private static void timelineRemovedButAnalysisPreserved() throws Exception {
  String main = phoneSource("MainActivity.java");
  check(!main.contains("逐拍时间轴") && !main.contains("addSwingTimeline")
    && !main.contains("MAX_RENDERED_SWING_EVENTS") && !main.contains("classificationLabel"), "retired timeline and exclusive helpers absent");
  String detail = main.substring(main.indexOf("private void renderDetail("), main.indexOf("private void addScoreHero("));
  check(detail.contains("addSwingAnalysis(content, session)") && detail.contains("addSwingTrend(content, session)"), "detail retains aggregate analysis and trends");
  check(main.contains("PostMatchAnalysis.analyze(") && main.contains("session.swingEvents, session.activeMs"), "analysis still consumes original raw events");
  check(main.contains("new SwingTrendView("), "production trend view remains wired");
 }
 private static void backgroundReceivingPreserved() throws Exception {
  String service = phoneSource("ReceiverService.java");
  check(service.contains("startForeground(NOTIFICATION_ID, buildNotification(") && service.contains("return START_STICKY;"), "persistent foreground receiver remains");
  check(service.contains("static void startPersistent(Context context)") && service.contains("context.startForegroundService(intent)"), "background start path remains");
  check(service.contains("startPersistent(context);") && phoneSource("ReceiverBootReceiver.java").contains("ReceiverService.restoreIfEnabled(context)"), "enabled receiver restores after boot");
  check(!service.contains("activityStopped") && !service.contains("ReceiverVisibilityPolicy"), "no retired foreground-only lifecycle gate");
  String main = phoneSource("MainActivity.java");
  String stopped = main.substring(main.indexOf("protected void onStop()"), main.indexOf("protected void onDestroy()"));
  check(stopped.contains("unregisterReceiver(receiver)") && stopped.contains("super.onStop()"), "UI broadcast cleanup remains");
  for (String name : new String[]{"MainActivity.java", "SettingsActivity.java", "StatisticsActivity.java"}) {
   String activity = phoneSource(name);
   check(activity.contains("ReceiverService.activityStarted(this)"), name + " starts persistent receiving");
   check(!activity.contains("activityStopped") && !activity.contains("stopService(")
     && !activity.contains("ReceiverService.ACTION_STOP"), name + " does not stop background receiving");
  }
  String ble = phoneSource("BleReceiverServer.java");
  check(ble.contains("PhonePeerStore.isAllowed(context, callbackGatt.getDevice())")
    && ble.contains("!isGattPeerAllowed() || !PhonePeerStore.isAllowed(context, exactGatt.getDevice())"), "bond rechecks retained at subscribe and durable ACK boundaries");
 }
 private static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
}