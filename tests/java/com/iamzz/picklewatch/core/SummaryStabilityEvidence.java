package com.iamzz.picklewatch.core;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;
import com.iamzz.picklewatch.core.RoundScreen.*;
/** Offline evidence, exact production summary scene and renderer, no persistence. */
public final class SummaryStabilityEvidence {
 public static void main(String[] args)throws Exception {
  File out=new File(args[0]);out.mkdirs();
  Scene scene=RoundPreviewData.scenes(233,false).get(16);
  Map<String,com.iamzz.picklewatch.core.RoundGeometry.Box> prior=new HashMap<>();
  try(PrintWriter csv=new PrintWriter(new File(out,"summary-three-offset-bboxes.csv"),"UTF-8")) {
   csv.println("scroll_dp,key,width_dp,height_dp,radius_dp,boundary,stable");
   for(double scroll:new double[]{0,1,30}) {
    RoundRasterSurface raster=new RoundRasterSurface(233,233,2,1);
    Frame f=RoundScreen.layout(scene,233,233,raster,scroll);
    List<PlacedCell> cells=new ArrayList<>(f.cells);cells.addAll(f.boundaryCells);
    for(PlacedCell c:cells) {
     com.iamzz.picklewatch.core.RoundGeometry.Box old=prior.get(c.key);
     if(old!=null&&(Math.abs(old.width()-c.box.width())>1e-6||Math.abs(old.height()-c.box.height())>1e-6))throw new AssertionError(c.key);
     prior.put(c.key,c.box);
     csv.printf(Locale.US,"%.0f,%s,%.6f,%.6f,%.0f,%s,PASS%n",scroll,c.key,c.box.width(),c.box.height(),c.cell.cornerRadius(),f.boundaryCells.contains(c));
    }
    RoundScreen.draw(f,raster,"",0);
    ImageIO.write(raster.image,"png",new File(out,"OFFLINE-production-summary-offset-"+(int)scroll+".png"));raster.dispose();
   }
  }
  System.out.println("PASS production summary 0/1/30dp same-card bboxes: "+out);
 }
}
