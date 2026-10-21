package com.iamzz.picklewatch.core;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import com.iamzz.picklewatch.core.RoundScreen.*;
import com.iamzz.picklewatch.core.RoundInteraction.*;

final class RoundBackPolicyTest {
    static void runAll() {
        String[] scenes = {"home", "settings", "hand editor", "history", "history detail",
                "history delete confirmation", "summary", "countdown", "active", "active paused", "controls", "workout details", "end save modal"};
        for (String state : new String[]{"COUNTDOWN", "RECORDING", "PAUSED"}) {
            for (String scene : scenes) check(RoundBackPolicy.action(state, scene).isEmpty(), "protected workout never gets back: " + scene);
        }
        check("cancel".equals(RoundBackPolicy.action("IDLE", "hand editor")), "hand editor cancels unsaved choice");
        check("cancel".equals(RoundBackPolicy.action("IDLE", "history delete confirmation")), "back never confirms deletion");
        check("close".equals(RoundBackPolicy.action("IDLE", "settings")), "settings closes to home");
        check("close".equals(RoundBackPolicy.action("IDLE", "history detail")), "record detail closes to record list");
        check("back".equals(RoundBackPolicy.action("IDLE", "history")), "history returns home");
        check("home".equals(RoundBackPolicy.action("SUMMARY", "summary")), "summary returns home without new workout");
        check(RoundBackPolicy.SYSTEM_BACK.equals(RoundBackPolicy.action("IDLE", "home")), "home preserves native exit");
        RoundRasterSurface surface=new RoundRasterSurface(233,233,2,1);
        for (Scene scene : new Scene[]{WatchRoundPages.home("20:00",true,4,233), WatchRoundPages.settings(true,"test"),
                WatchRoundPages.hand(true), WatchRoundPages.history(java.util.Collections.<WatchRoundPages.HistoryEntry>emptyList(),"暂无记录","同步",false),
                WatchRoundPages.historyDetail(new String[][]{{"比分","8 : 11"}},"10-20",false)}) {
            Frame f=RoundScreen.layout(scene,233,233,surface,Double.NaN);
            RoundInteraction g=new RoundInteraction();g.down(f,50,116,100);
            g.move(f,180,120,4);Result right=g.up(f,180,120);
            check(right.kind==Kind.SWIPE_RIGHT, "actual gesture on ordinary scene: "+scene.name);
            check(!RoundBackPolicy.action("IDLE",scene.name).isEmpty(), "ordinary scene back route");
            g.down(f,116,75,200);g.move(f,118,155,4);
            check(g.up(f,118,155).kind==Kind.NONE,"vertical scrolling never back");
            g.down(f,50,116,300);g.cancel();
            check(g.up(f,180,120).kind==Kind.NONE,"cancel never navigates");
            g.down(f,50,116,400);g.move(f,75,116,4);
            check(g.up(f,75,116).kind==Kind.NONE,"short drag never navigates");
        }
        surface.dispose();
        try {
            Path root=Paths.get(System.getProperty("picklewatch.root","."));
            String main=read(root,"src/com/iamzz/picklewatch/MainActivity.java");
            String view=read(root,"src/com/iamzz/picklewatch/RoundScreenView.java");
            check(view.contains("result.kind == Kind.SWIPE_RIGHT") && view.contains("dispatch(\"navigate_back\", false)"),"Android view forwards right swipe");
            check(view.contains("scene.footer != null && listener != null"),"workout data/control paging remains separate");
            check(main.contains("if (!isWorkoutSessionPage()) onBackPressed();"),"root gesture cannot exit workout");
            check(main.contains("RoundBackPolicy.action(state.name(), scene.name)"),"dialogs use tested hierarchy policy");
            check(main.contains("dialog.setCancelable(!isWorkoutSessionPage())"),"active confirmation cannot dismiss via system Back");
            check(main.contains("KEYCODE_BACK") && main.contains("safeBack.run()"),"key and swipe share dialog back behavior");
            check(main.contains("\"cancel\".equals(id)) { dialog.dismiss(); showRoundSettings();"),"hand back restores parent without saving");
            check(main.contains("if (!\"delete\".equals(id)) return;"),"cancel preserves existing records");
        } catch(java.io.IOException e) { throw new AssertionError(e); }
        System.out.println("RoundBackPolicyTest PASS ordinary hierarchy/unsaved cancel + 39 protected combinations + swipe/scroll/cancel/short guards");
    }
    private static String read(Path root,String path)throws java.io.IOException {return new String(Files.readAllBytes(root.resolve(path)),StandardCharsets.UTF_8);}
    private static void check(boolean value,String message) {if(!value)throw new AssertionError(message);}
}
