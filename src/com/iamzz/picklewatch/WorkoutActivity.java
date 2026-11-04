package com.iamzz.picklewatch;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import java.lang.ref.WeakReference;

/** App-owned X2/X3 workout host; OEM screen-off return timeout is scoped here only. */
public final class WorkoutActivity extends MainActivity {
    private static WeakReference<WorkoutActivity> current = new WeakReference<>(null);

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        current = new WeakReference<>(this);
    }

    static boolean hasActiveWorkout() {
        WorkoutActivity activity = current.get();
        return activity != null && !activity.isFinishing() && !activity.isDestroyed()
                && activity.hasProtectedWorkout();
    }

    static boolean resumeExistingWorkout(Context context) {
        WorkoutActivity activity = current.get();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()
                || !activity.hasProtectedWorkout()) return false;
        context.startActivity(new Intent(context, WorkoutActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        return true;
    }

    @Override protected void onDestroy() {
        if (current.get() == this) current.clear();
        super.onDestroy();
    }
}
