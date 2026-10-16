package com.iamzz.picklewatch.core;
import java.io.File;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.Graphics2D;
import java.awt.Color;
import com.iamzz.picklewatch.core.WorkoutStatusArcs.Phase;
/** Offline fixtures only. No sensors, storage, BLE or saved workouts. */
public final class HeartRateRingEvidence {
    public static void main(String[] args)throws Exception {
        File out=new File(args[0]);out.mkdirs();
        for(String mode:new String[]{"95","96","107","138","150","169","220","stale","paused","calibration","unavailable"}) {
            WatchRoundPages.Live d=new WatchRoundPages.Live();
            Phase phase=mode.equals("paused")?Phase.PAUSED:mode.equals("calibration")?Phase.CALIBRATING:Phase.RECORDING;
            int bpm=mode.matches("[0-9]+")?Integer.parseInt(mode):138;
            d.hrRing=HeartRateZoneRing.create(bpm,20000,mode.equals("stale")?1:20000,!mode.equals("unavailable"),phase);
            d.heart=d.hrRing.heartText();d.timer="00:18:42";d.clock="23:59";d.battery="76%";
            d.total="128";d.cadence="27.8";d.intensity="12.3";d.speed="58";d.scoreUs="11";d.scoreOpponent="9";d.paused=phase==Phase.PAUSED;
            RoundScreen.Scene scene=phase==Phase.CALIBRATING?WatchRoundPages.countdown(3,true,233):WatchRoundPages.active(d);
            scene.hrRing=d.hrRing;
            RoundRasterSurface surface=new RoundRasterSurface(233,233,2,1);
            RoundScreen.draw(RoundScreen.layout(scene,233,233,surface,Double.NaN),surface,"",0);
            BufferedImage labeled=new BufferedImage(466,510,BufferedImage.TYPE_INT_RGB);
            Graphics2D g=labeled.createGraphics();g.setColor(Color.DARK_GRAY);g.fillRect(0,0,466,510);
            g.setColor(Color.WHITE);g.drawString("OFFLINE DEMO - not device/sensor data: "+mode,8,18);
            g.drawImage(surface.image,0,36,null);g.dispose();surface.dispose();
            File file=new File(out,"hr-ring-"+mode+".png");ImageIO.write(labeled,"png",file);
            System.out.println(file.getAbsolutePath());
        }
    }
}
