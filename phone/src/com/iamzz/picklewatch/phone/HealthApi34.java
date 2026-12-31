package com.iamzz.picklewatch.phone;

import android.content.Context;
import android.health.connect.HealthConnectManager;
import android.health.connect.HealthConnectException;
import android.health.connect.InsertRecordsResponse;
import android.health.connect.datatypes.*;
import android.health.connect.datatypes.Record;
import android.health.connect.datatypes.units.Energy;
import android.os.OutcomeReceiver;
import com.iamzz.picklewatch.phone.core.HealthWorkout;
import java.time.Instant;
import java.util.ArrayList;
import java.util.concurrent.Executor;

@android.annotation.TargetApi(34)
final class HealthApi34 {
    static boolean available(Context c) {
        return c.getSystemService(HealthConnectManager.class) != null;
    }

    private static Metadata meta(String id, long version) {
        return new Metadata.Builder().setClientRecordId(id).setClientRecordVersion(version)
                .setDevice(new Device.Builder().setType(Device.DEVICE_TYPE_WATCH).build())
                .setRecordingMethod(Metadata.RECORDING_METHOD_ACTIVELY_RECORDED).build();
    }

    static void insert(Context c, HealthWorkout w, boolean energy, long version, Executor executor,
                       Runnable success, Runnable failure) {
        Instant start = Instant.ofEpochMilli(w.start), end = Instant.ofEpochMilli(w.end);
        ArrayList<Record> records = new ArrayList<>();
        records.add(new ExerciseSessionRecord.Builder(meta(w.clientId, version), start, end,
                ExerciseSessionType.EXERCISE_SESSION_TYPE_OTHER_WORKOUT)
                .setTitle("匹克球").setNotes(w.notes).build());
        if (energy && w.calories > 0) {
            records.add(new TotalCaloriesBurnedRecord.Builder(meta(w.clientId + ":total", version),
                    start, end, Energy.fromCalories(w.calories)).build());
        }
        c.getSystemService(HealthConnectManager.class).insertRecords(records, executor,
                new OutcomeReceiver<InsertRecordsResponse, HealthConnectException>() {
                    @Override public void onResult(InsertRecordsResponse result) { success.run(); }
                    @Override public void onError(HealthConnectException error) { failure.run(); }
                });
    }
}