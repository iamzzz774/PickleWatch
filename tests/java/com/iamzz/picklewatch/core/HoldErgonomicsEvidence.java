package com.iamzz.picklewatch.core;

import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;
import com.iamzz.picklewatch.core.RoundScreen.*;

/** TEST ONLY. Same production factory/layout/draw, host raster fonts, no IO to history. */
public final class HoldErgonomicsEvidence {
    private static File out;
    private static PrintWriter boxes;
    private static final String JSON="{\"score_us\":11,\"score_opponent\":9,\"active_ms\":1122000,\"swings\":128,\"cadence_per_min\":6.84,\"intensity_avg\":12.3,\"intensity_max\":22.6,\"estimated_speed_avg_kmh\":58,\"estimated_speed_max_kmh\":123,\"rally_count\":9,\"longest_rally_swings\":24,\"forehand\":62,\"backhand\":53,\"other\":13,\"heart_avg\":138,\"heart_max\":168,\"estimated_calories_kcal\":142.8}";
    public static void main(String[] args) throws Exception {
        out=new File(args[0]);out.mkdirs();
        boxes=new PrintWriter(new File(out,"circle-hit-glyph-bboxes.csv"),"UTF-8");
        boxes.println("image,dp,font,scroll,key,left,top,right,bottom,kind");
        String[][] stats=WorkoutSummaryDisplay.fromJson(JSON);
        for(double[] config:new double[][]{{233,1},{180,1.3},{233,2}}) {
            String suffix="-"+(int)config[0]+"dp-font"+config[1];
            render("end-zero"+suffix,WatchRoundPages.end("0","0",true),config,Double.NaN,"",0);
            render("end-score"+suffix,WatchRoundPages.end("11","9",false),config,Double.NaN,"",0);
            if(config[0]!=233 || config[1]!=1) render("end-choices-scrolled"+suffix,WatchRoundPages.end("11","9",false),config,Double.POSITIVE_INFINITY,"",0);
            render("controls-next-progress"+suffix,WatchRoundPages.controls(false,"16:42"),config,Double.NaN,"next",.6);
            render("controls-end-armed"+suffix,WatchRoundPages.controls(false,"16:42"),config,Double.NaN,"end",1);
            Scene summary=WatchRoundPages.summary(true,stats,"本局尚未同步","同步手机",true);
            Scene history=WatchRoundPages.historyDetail(stats,"10-15 16:42",false);
            for(Scene scene:new Scene[]{summary,history}) {
                String name=scene.name.replace(' ','-');
                render(name+"-top"+suffix,scene,config,Double.NaN,"",0);
                render(name+"-scrolled"+suffix,scene,config,-1,"",0);
                render(name+"-bottom"+suffix,scene,config,Double.POSITIVE_INFINITY,"",0);
            }
        }
        boxes.close();
        try(PrintWriter note=new PrintWriter(new File(out,"OFFLINE-README.txt"),"UTF-8")) {
            note.println("OFFLINE, NOT DEVICE SCREENSHOTS. In-memory fixture only, excluded from APK; no workout/history/cloud writes.");
            note.println("Actual production WatchRoundPages + RoundScreen layout/draw; RoundRasterSurface host fonts, not Android Paint.");
            note.println("233dp*density2 = 466px / density320. Small 180dp/font1.3 and 233dp/font2 preserve scrolling, not one-screen claims.");
            note.println("Every image passed production bbox/circle-safe/hit-center checks. Full suite checks all text/action reachability at every supported size/font and stable card dimensions.");
            note.println("Normal X3 end choices all visible on initial frame, no default save. Captured target hold 850ms + release, 12dp slop, CANCEL/scene/background/multitouch never save.");
        }
        System.out.println("PASS OFFLINE production hold/end/summary/history evidence and bbox assertions: "+out);
    }
    private static void render(String name,Scene scene,double[] config,double requested,String holding,double progress) throws Exception {
        double dp=config[0],font=config[1];
        RoundRasterSurface raster=new RoundRasterSurface(dp,dp,2,font);
        Plan plan=RoundScreen.prepare(scene,dp,dp,raster);
        double offset=requested==-1?plan.centers[Math.min(plan.centers.length-1,8)]:requested;
        Frame f=plan.frame(raster,offset);
        RoundScreenTest.validate(f,new HashSet<String>(),new HashSet<Text>());
        if(scene.name.equals("end save modal") && dp==233 && font==1) {
            Set<String> ids=new HashSet<String>();for(PlacedCell c:f.cells)ids.add(c.cell.id);
            if(f.maxScroll!=0 || !ids.containsAll(Arrays.asList("cancel","save","discard"))) throw new AssertionError("hidden end choice");
        }
        if(!holding.isEmpty()) {
            PlacedCell target=null;
            for(PlacedCell c:f.cells) if(c.cell.id.equals(holding))target=c;
            if(target==null) for(double pos:plan.centers) {
                Frame candidate=plan.frame(raster,pos);
                for(PlacedCell c:candidate.cells)if(c.cell.id.equals(holding)){f=candidate;target=c;}
                if(target!=null)break;
            }
            if(target==null)throw new AssertionError("hold target unreachable");
            RoundInteraction gesture=new RoundInteraction();
            gesture.down(f,(target.box.left+target.box.right)/2,(target.box.top+target.box.bottom)/2,0);
            gesture.tick(Math.round(progress*HoldCompletionPolicy.DURATION_MS),500);
            if(gesture.progress!=progress)throw new AssertionError("production hold progress");
            RoundScreenTest.validate(f,new HashSet<String>(),new HashSet<Text>());
            RoundScreen.draw(f,raster,gesture.holdingId(),gesture.progress);
        } else RoundScreen.draw(f,raster,"",0);
        for(PlacedCell c:f.cells) {
            row(name,dp,font,f.scroll,c.key,c.box,"cell");
            for(Glyph g:c.glyphs)row(name,dp,font,f.scroll,c.key,g.ink,"glyph");
        }
        ImageIO.write(raster.image,"png",new File(out,"OFFLINE-"+name+".png"));raster.dispose();
    }
    private static void row(String name,double dp,double font,double scroll,String key,RoundGeometry.Box b,String kind) {
        boxes.printf(Locale.US,"%s,%.0f,%.1f,%.3f,%s,%.3f,%.3f,%.3f,%.3f,%s%n",name,dp,font,scroll,key,b.left,b.top,b.right,b.bottom,kind);
    }
}
