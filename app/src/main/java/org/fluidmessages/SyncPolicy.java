package org.fluidmessages;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.PowerManager;

/**
 * Settings → Battery and sync (BatteryPage): the choices shared by the check while FluidMessages is open (it syncs
 * with FluidMessages Web), the background check (SyncJob: FluidMessages Web, and Matrix and Email on this phone),
 * and attachment downloads. Connections that stay open (Stay connected, Nearby's Stay discoverable) don't follow
 * them. Defaults: every 20 seconds while open, every 15 minutes in the background. The keys are kept for backups.
 */
final class SyncPolicy {
    static final String FOREGROUND = "syncForegroundSeconds", BACKGROUND = "syncBackgroundMinutes",
        WIFI_ONLY = "syncWifiOnly", BATTERY_SAVER = "syncPauseOnBatterySaver", DOWNLOADS = "attachmentDownloads",
        // Sync schedule while FluidMessages is closed, in seconds: INSTANTLY, OFF, or any interval. Added in 0.71.0;
        // before it, "webInstant" (WebWait) and BACKGROUND said the same, and they're still written for older versions.
        CLOSED = "syncClosedSeconds";
    static final int INSTANTLY = -1, OFF = 0;
    /** Under this, Android's job scheduler can't keep up (it waits 15 minutes at least): a loop in ProtocolService. */
    static final int LOOP_UNDER = 15 * 60;
    static final int[] FOREGROUND_CHOICES = {INSTANTLY, 5, 20, 60, 0};
    static final int[] CLOSED_CHOICES = {INSTANTLY, 60, 5 * 60, 15 * 60, 60 * 60, OFF};

    private SyncPolicy() {}

    static SharedPreferences prefs(Context context) { return context.getSharedPreferences("fluid", Context.MODE_PRIVATE); }

    /** Seconds between checks while the app is open; 0 means only when you pull or send, INSTANTLY a waiting connection. */
    static int foregroundSeconds(SharedPreferences prefs) { return prefs.getInt(FOREGROUND, 20); }

    /** The schedule while FluidMessages is closed: INSTANTLY, OFF, or seconds between syncs. */
    static int closedSeconds(SharedPreferences prefs) {
        if (prefs.contains(CLOSED)) return prefs.getInt(CLOSED, INSTANTLY);
        if (prefs.getBoolean("webInstant", true)) return INSTANTLY;
        return prefs.getInt(BACKGROUND, 15) * 60;
    }

    /** Saves [seconds] as the closed schedule, with the older keys older versions and backups read. */
    static void setClosed(SharedPreferences prefs, int seconds) {
        var edit = prefs.edit().putInt(CLOSED, seconds).putBoolean("webInstant", seconds == INSTANTLY);
        if (seconds == OFF) edit.putInt(BACKGROUND, 0);
        else if (seconds >= LOOP_UNDER) edit.putInt(BACKGROUND, seconds / 60);
        else if (prefs.getInt(BACKGROUND, 15) == 0) edit.putInt(BACKGROUND, 15);
        edit.apply();
    }

    /**
     * Minutes between runs of the background job (SyncJob); 0 turns it off. Android enforces 15 minutes at least.
     * Instantly and the short loops keep it at 15 minutes as well, for Matrix, Email, and in case the loop is stopped.
     */
    static int backgroundMinutes(SharedPreferences prefs) {
        int closed = closedSeconds(prefs);
        if (closed == OFF) return 0;
        if (closed >= LOOP_UNDER) return closed / 60;
        return closed == INSTANTLY ? Math.max(15, prefs.getInt(BACKGROUND, 15)) : 15;
    }

    /** Seconds between syncs of the loop kept running in ProtocolService, or 0 when the schedule doesn't need one. */
    static int loopSeconds(SharedPreferences prefs) {
        int closed = closedSeconds(prefs);
        return closed > 0 && closed < LOOP_UNDER ? closed : 0;
    }

    static boolean wifiOnly(SharedPreferences prefs) { return prefs.getBoolean(WIFI_ONLY, false); }

    static String downloads(SharedPreferences prefs) { return prefs.getString(DOWNLOADS, "wifi"); }

    static boolean unmetered(Context context) {
        var manager = context.getSystemService(ConnectivityManager.class);
        var caps = manager == null ? null : manager.getNetworkCapabilities(manager.getActiveNetwork());
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
    }

    /** Whether automatic (not user-requested) network work may run now. */
    static boolean allowed(Context context) {
        var prefs = prefs(context);
        if (prefs.getBoolean(BATTERY_SAVER, true)) {
            var power = context.getSystemService(PowerManager.class);
            if (power != null && power.isPowerSaveMode()) return false;
        }
        return !wifiOnly(prefs) || unmetered(context);
    }

    /** Whether a received attachment should download without a tap. */
    static boolean autoDownload(Context context) {
        return switch (downloads(prefs(context))) {
            case "always" -> allowed(context);
            case "wifi" -> allowed(context) && unmetered(context);
            default -> false;
        };
    }
    // The choices' words are on Settings → Battery and sync (BatteryPage).
}
