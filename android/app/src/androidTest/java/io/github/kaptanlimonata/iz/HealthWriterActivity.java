package io.github.kaptanlimonata.iz;

import android.app.Activity;
import android.health.connect.HealthConnectException;
import android.health.connect.HealthConnectManager;
import android.health.connect.InsertRecordsResponse;
import android.health.connect.datatypes.Device;
import android.health.connect.datatypes.Metadata;
import android.health.connect.datatypes.Record;
import android.health.connect.datatypes.SleepSessionRecord;
import android.health.connect.datatypes.StepsRecord;
import android.os.Build;
import android.os.Bundle;
import android.os.OutcomeReceiver;
import android.util.Log;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;

/**
 * Writes test data into Health Connect as another app would (Mi Fitness on the phone), through the framework's own
 * API (Android 14+). Java, not Kotlin: the test APK runs in its own process and holds neither connect-client nor the
 * Kotlin runtime (both are left to the app). Started with
 * am start -n io.github.kaptanlimonata.iz.debug.test/io.github.kaptanlimonata.iz.HealthWriterActivity --el base EPOCH_MS --ei daysAgo N.
 * Writes, relative to base: two steps records of the same walk (watch 1000, phone 900; İz counts it once), a sleep
 * session with stages (20 min awake in bed, then 400 min light sleep). Tag IzHealthWriter.
 */
public class HealthWriterActivity extends Activity {
    private long base;
    private final ZoneOffset off = ZoneOffset.ofHours(3);

    private Instant t(long minutes) { return Instant.ofEpochMilli(base + minutes * 60_000L); }

    private Metadata meta(int type) {
        return new Metadata.Builder().setDevice(new Device.Builder().setType(type).build())
            .setRecordingMethod(Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED).build();
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT < 34) { Log.i("IzHealthWriter", "needs Android 14"); finish(); return; }
        base = getIntent().getLongExtra("base", System.currentTimeMillis()) - getIntent().getIntExtra("daysAgo", 0) * 86_400_000L;
        List<Record> records = Arrays.asList(
            new StepsRecord.Builder(meta(Device.DEVICE_TYPE_WATCH), t(-120), t(-60), 1000).setStartZoneOffset(off).setEndZoneOffset(off).build(),
            new StepsRecord.Builder(meta(Device.DEVICE_TYPE_PHONE), t(-120), t(-60), 900).setStartZoneOffset(off).setEndZoneOffset(off).build(),
            new SleepSessionRecord.Builder(meta(Device.DEVICE_TYPE_WATCH), t(-600), t(-180)).setStartZoneOffset(off).setEndZoneOffset(off).setStages(Arrays.asList(
                new SleepSessionRecord.Stage(t(-600), t(-580), SleepSessionRecord.StageType.STAGE_TYPE_AWAKE_IN_BED),
                new SleepSessionRecord.Stage(t(-580), t(-180), SleepSessionRecord.StageType.STAGE_TYPE_SLEEPING_LIGHT))).build());
        getSystemService(HealthConnectManager.class).insertRecords(records, getMainExecutor(), new OutcomeReceiver<InsertRecordsResponse, HealthConnectException>() {
            @Override public void onResult(InsertRecordsResponse r) { Log.i("IzHealthWriter", "inserted " + r.getRecords().size() + " records at base=" + base); finish(); }
            @Override public void onError(HealthConnectException e) { Log.i("IzHealthWriter", "failed: " + e.getErrorCode() + " " + e.getMessage()); finish(); }
        });
    }
}
