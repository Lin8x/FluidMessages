package org.fluidmessages;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.HashMap;
import java.util.Map;

/**
 * Keeps one quiet connection open to each FluidMessages Web this phone syncs to (Companions), so texts written there,
 * Test connection, and photos opened there are handled in seconds instead of on the next background sync (Android
 * runs those every 15 minutes at most). The server answers the moment there's work, or after 50 seconds with nothing;
 * nothing else is sent while it waits. Runs in ProtocolService, under its ongoing notification. On by default;
 * Settings → FluidMessages Web → Send texts from the web right away turns it off.
 */
final class WebWait {
    static final String KEY = "webInstant";
    private static final Map<String, Thread> loops = new HashMap<>();

    private WebWait() {}

    static boolean wanted(SharedPreferences prefs) {
        return prefs.getBoolean(KEY, true) && !Companions.all(prefs).isEmpty();
    }

    /** Starts the service if it's needed now (after pairing or adding a computer), and the loops inside it. */
    static void ensure(Context context) {
        var prefs = SyncPolicy.prefs(context);
        if (wanted(prefs) && !ProtocolService.running()) ProtocolService.update(context.getApplicationContext(), true);
        else if (ProtocolService.running()) start(context);
    }

    /** One loop per computer or server; ones removed stop, new ones start. */
    static synchronized void start(Context context) {
        var app = context.getApplicationContext();
        var prefs = SyncPolicy.prefs(app);
        var links = wanted(prefs) ? Companions.all(prefs) : java.util.List.<Companions.Link>of();
        var keep = new java.util.HashSet<String>();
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

    private static void run(Context context, String origin, String token, boolean messaging) {
        var prefs = SyncPolicy.prefs(context);
        long pause = 0;
        while (!Thread.currentThread().isInterrupted()) {
            try {
                if (pause > 0) Thread.sleep(pause);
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
