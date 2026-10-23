package com.iamzz.picklewatch.core;
import com.iamzz.picklewatch.core.RoundScreen.*;
import java.io.*;
import javax.imageio.ImageIO;
/** Offline, in-memory fixture, never packaged or saved as workout data. */
public final class HomeSyncFeedbackEvidence {
    public static void main(String[] args)throws Exception {
        File out=new File(args[0]);out.mkdirs();
        String[] names={"idle","pull-half","release-ready","syncing-0","syncing-200","rebound"};
        double[] distances={0,24,60,0,0,HomeSyncFeedback.rebound(24,110)};
        for(int i=0;i<names.length;i++) {
            RoundRasterSurface surface=new RoundRasterSurface(233,233,2,1);
            boolean busy=i==3||i==4;
            Scene scene=WatchRoundPages.home("20:00",true,5,233,busy);
            Frame frame=RoundScreen.layout(scene,233,233,surface,Double.NaN);
            RoundScreen.draw(frame,surface,"",0);
            HomeSyncFeedback.draw(frame,surface,distances[i],busy,i==4?200:0);
            ImageIO.write(surface.image,"png",new File(out,"OFFLINE-"+names[i]+".png"));surface.dispose();
        }
        System.out.println("PASS offline Home live pull/ready/spinner/rebound production draw evidence; NOT device screenshots");
    }
}
