package com.iamzz.picklewatch.core;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
public final class WatchWorkoutHostPolicyTest {
    public static void runAll() {
        for(String m:new String[]{"OWW251","oww251","OWW261","oww261"})
            check(WatchWorkoutHostPolicy.requiresProtectedHost(m),"shared protected host for "+m);
        for(String m:new String[]{null,"","OWW202","X2","X3","PKB110","OWW251-pro"})
            check(!WatchWorkoutHostPolicy.requiresProtectedHost(m),"do not match ambiguous/retired model "+m);
        try {
            Path root=Paths.get(System.getProperty("picklewatch.root"));
            String main=new String(Files.readAllBytes(root.resolve("src/com/iamzz/picklewatch/MainActivity.java")),StandardCharsets.UTF_8);
            String key="WatchWorkoutHostPolicy.requiresProtectedHost(Build.MODEL)";
            check(main.split(java.util.regex.Pattern.quote(key),-1).length-1==3,
                "launcher resume, countdown host and screen lock must share exact same model gate");
            check(!main.contains("\"OWW261\".equalsIgnoreCase(Build.MODEL)"),"no X3-only bypass left in activity");
            check(main.contains("this instanceof WorkoutActivity") && main.contains("releaseWorkoutScreenWakeLock()"),
                "screen lock scoped to workout host, with release retained");
        } catch(java.io.IOException e){throw new AssertionError(e);}
        System.out.println("WatchWorkoutHostPolicyTest PASS shared X2/X3 gates; retired/unknown excluded; protected-host lifecycle preserved");
    }
    private static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
}
