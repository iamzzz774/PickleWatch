package com.iamzz.picklewatch.core;

import com.iamzz.picklewatch.core.RoundScreen.*;
import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.List;
import javax.imageio.ImageIO;

/** Offline executable evidence from actual production layout AND renderer. */
public final class RoundEvidence {
    public static void main(String[] args) throws Exception {
        File out = new File(args[0]); out.mkdirs();
        File png = new File(out, "offline-renders"); png.mkdirs();
        try (PrintWriter report = new PrintWriter(new File(out, "page-geometry.csv"), "UTF-8")) {
            report.println("diameter_dp,density,font_scale,stress,index,page,resolved_rows,max_scroll_dp,initial_visible_cells,final_visible_cells,all_targets_min_dp,geometry");
            for (double size : new double[]{180,200,233,260,300}) {
                for (double font : new double[]{1,1.3}) {
                    for (boolean stress : new boolean[]{false,true}) {
                        List<Scene> scenes = RoundPreviewData.scenes(size, stress);
                        for (int index = 0; index < scenes.size(); index++) {
                            Scene scene = scenes.get(index);
                            RoundRasterSurface surface = new RoundRasterSurface(size,size,2,font);
                            RoundScreenTest.check(scene,size,size,surface);
                            Frame first = RoundScreen.layout(scene,size,size,surface,Double.NaN);
                            Frame last = RoundScreen.layout(scene,size,size,surface,first.maxScroll);
                            report.printf(java.util.Locale.US,"%.0f,2,%.2f,%s,%d,%s,%d,%.2f,%d,%d,48,PASS%n",
                                    size,font,stress,index,scene.name,first.centers.length,first.maxScroll,first.cells.size(),last.cells.size());
                            // Every resolved row gets its own fully revealed image at 233dp.
                            // All other dimensions include initial + final at normal font.
                            if (font == 1 && !stress) {
                                save(png, size,index,scene,surface,Double.NaN,"initial");
                                if (first.maxScroll > 0) save(png,size,index,scene,surface,first.maxScroll,"final");
                            }
                            if (size == 233 && font == 1 && !stress) {
                                for (int row = 0; row < first.centers.length; row++) {
                                    save(png,size,index,scene,surface,first.centers[row],"row-"+row);
                                }
                            }
                            if (stress && (size == 180 || size == 233) && font == 1
                                    && (index == 0 || index == 10 || index == 15 || index == 16 || index == 23 || index == 25)) {
                                save(png,size,index,scene,surface,Double.NaN,"stress-initial");
                                save(png,size,index,scene,surface,first.maxScroll,"stress-final");
                                for (int row = 0; row < first.centers.length; row++)
                                    save(png,size,index,scene,surface,first.centers[row],"stress-row-"+row);
                            }
                            surface.dispose();
                        }
                    }
                }
            }
        }
        WatchRoundPages.Live boundary=new WatchRoundPages.Live();
        boundary.timer="00:59:59";boundary.heart="240 bpm";
        boundary.scoreUs="99";boundary.scoreOpponent="99";
        boundary.total="999m+";boundary.cadence="999m+";boundary.intensity="999m+";boundary.speed="999m+";
        Scene limit=WatchRoundPages.active(boundary);
        RoundRasterSurface limitSurface=new RoundRasterSurface(233,233,2,1);
        Frame limitFrame=RoundScreen.layout(limit,233,233,limitSurface,Double.NaN);
        if(limitFrame.maxScroll!=0 || !limitFrame.concealed.isEmpty())throw new AssertionError("formatted boundary must fit one screen");
        save(png,233,10,limit,limitSurface,Double.NaN,"stress-formatted-boundary");
        limitSurface.dispose();
        for(boolean paused:new boolean[]{false,true}) {
            Scene controls=WatchRoundPages.controls(paused);
            RoundRasterSurface surface=new RoundRasterSurface(233,233,2,1);
            Frame frame=RoundScreen.layout(controls,233,233,surface,Double.NaN);
            save(png,233,paused?91:90,controls,surface,Double.NaN,"controls");
            save(png,233,paused?91:90,controls,surface,frame.centers[3],"held-progress");
            surface.dispose();
        }
        // Per-box detail at production X3 logical dimensions, normal AND stress.
        try (PrintWriter boxes = new PrintWriter(new File(out,"row-bounds-233dp.csv"),"UTF-8")) {
            boxes.println("stress,page,index,scroll_dp,cell_id,left,top,right,bottom,width,height,glyph_count,corner_circle,text_bbox");
            for (boolean stress : new boolean[]{false,true}) {
                List<Scene> scenes = RoundPreviewData.scenes(233,stress);
                for (int i=0;i<scenes.size();i++) {
                    Scene scene=scenes.get(i);
                    RoundRasterSurface s=new RoundRasterSurface(233,233,2,1);
                    Frame first=RoundScreen.layout(scene,233,233,s,Double.NaN);
                    for (double scroll:first.centers) {
                        Frame f=RoundScreen.layout(scene,233,233,s,scroll);
                        RoundScreenTest.validate(f,new HashSet<String>(),new HashSet<Text>());
                        for (PlacedCell c:f.cells) boxes.printf(java.util.Locale.US,
                                "%s,%s,%d,%.2f,%s,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%d,PASS,PASS%n",stress,scene.name,i,scroll,c.cell.id,
                                c.box.left,c.box.top,c.box.right,c.box.bottom,c.box.width(),c.box.height(),c.glyphs.size());
                    }
                    s.dispose();
                }
            }
        }
        System.out.println("Offline production renderer evidence: " + out.getAbsolutePath());
    }
    private static void save(File out,double size,int index,Scene scene,RoundRasterSurface ignored,double scroll,String suffix)throws Exception {
        RoundRasterSurface raster=new RoundRasterSurface(size,size,2,1);
        Frame frame=RoundScreen.layout(scene,size,size,raster,scroll);
        RoundScreen.draw(frame,raster,suffix.equals("held-progress")?"next":"",suffix.equals("held-progress")?.6:0);
        int dim=raster.image.getWidth(), margin=24;
        java.awt.image.BufferedImage labeled=new java.awt.image.BufferedImage(dim+margin*2,dim+margin*2+44,java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g=labeled.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new java.awt.Color(24,26,30));g.fillRect(0,0,labeled.getWidth(),labeled.getHeight());
        g.setColor(new java.awt.Color(75,80,87));g.fillOval(margin-7,margin-7,dim+14,dim+14);
        g.setClip(new java.awt.geom.Ellipse2D.Double(margin,margin,dim,dim));
        g.drawImage(raster.image,margin,margin,null);g.setClip(null);
        g.setFont(new java.awt.Font("SansSerif",java.awt.Font.PLAIN,10));g.setColor(java.awt.Color.WHITE);g.drawString("OFFLINE DEMO / "+(index==31?"MISSING GYRO + HR":scene.name)+" / CLOCK + BATTERY OFFLINE EXAMPLES / "+(suffix.startsWith("stress")?"BOUNDARY DATA":"SAMPLE DATA"),12,dim+margin*2+26);g.dispose();
        ImageIO.write(labeled,"png",new File(out,String.format(java.util.Locale.US,"%03.0fdp-%02d-%s.png",size,index,suffix)));
        raster.dispose();
    }
}
