package org.fluidmessages;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.HashMap;
import java.util.Map;

/**
 * Keeps one quiet connection open to each FluidMessages Web this phone syncs to (Companions), so texts written there,
 * Test connection, and photos opened there are handled in seconds instead of on the next background sync (Android
 * runs those every 15 minutes at most). The server answers the moment there's work, or after 50 seconds with nothing;
 * nothing else is sent while it waits. Runs in ProtocolService, under its ongoing notification.
 *
 * Settings → FluidMessages Web → Sync schedule (SyncPolicy.closedSeconds): Instantly (the default) is this waiting
 * connection; an interval under 15 minutes is one loop here that syncs on that beat instead; longer ones and Off
 * leave it to the background job. "While FluidMessages is open: Instantly" opens the waiting connection only while
 * the app is on screen.
 */
final class WebWait {
    static final String KEY = "webInstant";
    private static final Map<String, Thread> loops = new HashMap<>();
    private static final String EVERY = "\u001fevery";
    /** FluidMessages is on screen (MainActivity): its own check runs, so the interval loop skips its turns. */
    static volatile boolean appOpen;

    private WebWait() {}

    /** Whether the Sync schedule needs ProtocolService while FluidMessages is closed. */
    static boolean wanted(SharedPreferences prefs) {
        if (Companions.all(prefs).isEmpty()) return false;
        return SyncPolicy.closedSeconds(prefs) == SyncPolicy.INSTANTLY || SyncPolicy.loopSeconds(prefs) > 0;
    }

    /** Whether the waiting connections should be open now. */
    private static boolean instant(SharedPreferences prefs) {
        return SyncPolicy.closedSeconds(prefs) == SyncPolicy.INSTANTLY && ProtocolService.running()
            || appOpen && SyncPolicy.foregroundSeconds(prefs) == SyncPolicy.INSTANTLY;
    }

    private static final java.util.concurrent.atomic.AtomicBoolean pushing = new java.util.concurrent.atomic.AtomicBoolean();

    /**
     * Something changed on this phone that FluidMessages Web should see now: a text arrived, finished sending, or was
     * read or answered from a notification. With the Sync schedule's connection open (ProtocolService) or FluidMessages
     * on screen, it syncs within about a second (a pause, so the parts of a long text and quick replies go together);
     * otherwise Android runs one sync as soon as there's a network (SyncJob.syncSoon).
     */
    static void push(Context context) {
        var app = context.getApplicationContext();
        var prefs = SyncPolicy.prefs(app);
        if (Companions.all(prefs).isEmpty() || SyncPolicy.closedSeconds(prefs) == SyncPolicy.OFF && !appOpen) return;
        if (!ProtocolService.running() && !appOpen) { SyncJob.syncSoon(app); return; }
        if (!pushing.compareAndSet(false, true)) return;  // one already waiting picks this change up too
        Thread worker = new Thread(() -> {
            try {
                Thread.sleep(1200);
                pushing.set(false);
                if (SyncPolicy.allowed(app)) SyncJob.sync(app);
            } catch (Exception error) {
                pushing.set(false);
                SyncJob.syncSoon(app);
            }
        }, "fluid-web-push");
        worker.setDaemon(true);
        worker.start();
    }

    /** FluidMessages came on screen or left it: opens or closes the waiting connections that only run while it's open. */
    static void visible(Context context, boolean open) {
        appOpen = open;
        try { if (open) ensure(context); else start(context); } catch (RuntimeException ignored) {}
    }

    /** Starts the service if it's needed now (after pairing or adding a computer), and the loops inside it. */
    static void ensure(Context context) {
        var prefs = SyncPolicy.prefs(context);
        if (wanted(prefs) && !ProtocolService.running()) ProtocolService.update(context.getApplicationContext(), true);
        else start(context);
    }

    /** One loop per computer or server; ones removed stop, new ones start. */
    static synchronized void start(Context context) {
        var app = context.getApplicationContext();
        watchNetwork(app);
        var prefs = SyncPolicy.prefs(app);
        var links = instant(prefs) ? Companions.all(prefs) : java.util.List.<Companions.Link>of();
        var keep = new java.util.HashSet<String>();
        int every = ProtocolService.running() ? SyncPolicy.loopSeconds(prefs) : 0;
        if (every > 0) {
            String key = EVERY + every;
            keep.add(key);
            if (!loops.containsKey(key) || !loops.get(key).isAlive()) {
                Thread loop = new Thread(() -> every(app, every), "fluid-web-every");
                loop.setDaemon(true);
                loops.put(key, loop);
                loop.start();
            }
        }
        for (var link : links) {
            String key = link.getOrigin() + "\u001f" + link.getToken().hashCode() + "\u001f" + link.getMessaging();
            keep.add(key);
            if (loops.containsKey(key) && loops.get(key).isAlive()) continue;
            Thread loop = new Thread(() -> run(app, link.getOrigin(), link.getToken(), link.getMessaging()), "fluid-web-wait");
            loop.setDaemon(true);
            loops.put(key, loop);
            loop.start();
        }
        for (var entry : new HashMap<>(loops).entrySet()) {
            if (!keep.contains(entry.getKey())) { entry.getValue().interrupt(); loops.remove(entry.getKey()); }
        }
    }

    static synchronized void stop() {
        for (Thread loop : loops.values()) loop.interrupt();
        loops.clear();
    }

    // A connection that dropped (switching between Wi-Fi and mobile data, a computer restarting) waits before trying
    // again, up to 5 minutes; a network coming back cuts the wait short.
    private static final Object wake = new Object();
    private static boolean watching;

    private static void rest(long millis) throws InterruptedException {
        synchronized (wake) { wake.wait(millis); }
    }

    private static void watchNetwork(Context app) {
        if (watching) return;
        var manager = app.getSystemService(android.net.ConnectivityManager.class);
        if (manager == null) return;
        try {
            manager.registerDefaultNetworkCallback(new android.net.ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(android.net.Network network) { synchronized (wake) { wake.notifyAll(); } }
            });
            watching = true;
        } catch (RuntimeException ignored) {}
    }

    /** The Sync schedule's interval under 15 minutes: one full sync every [seconds], like the background job. */
    private static void every(Context context, int seconds) {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                Thread.sleep(seconds * 1000L);
                if (!appOpen) SyncJob.runOnce(context);
            } catch (InterruptedException stop) {
                return;
            } catch (Exception error) {
                // The next turn tries again; Companions notes the problem for Settings.
            }
        }
    }

    private static void run(Context context, String origin, String token, boolean messaging) {
        var prefs = SyncPolicy.prefs(context);
        long pause = 0;
        while (!Thread.currentThread().isInterrupted()) {
            try {
                if (pause > 0) rest(pause);
                if (!SyncPolicy.allowed(context)) { pause = 60_000; continue; }
                var answer = SyncJob.waitForWork(prefs, origin, token, messaging);
                pause = 0;
                if (answer.optBoolean("work")) SyncJob.quick(context, origin, token, messaging);
            } catch (InterruptedException stop) {
                return;
            } catch (java.io.FileNotFoundException older) {
                pause = 10 * 60_000;  // that FluidMessages Web is older and can't wake the phone; the regular sync still runs
            } catch (Exception error) {
                pause = Math.min(Math.max(pause * 2, 15_000), 5 * 60_000);
            }
        }
    }
}
