package org.fluidmessages;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.app.role.RoleManager;
import android.content.ComponentName;
import android.content.Context;
import org.json.JSONObject;
import java.io.IOException;
import java.net.URL;
import java.util.List;
import java.nio.charset.StandardCharsets;

public final class SyncJob extends JobService {
    private static final int PERIODIC = 200;
    private volatile Thread worker;

    static void configure(Context context, boolean enabled) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        var prefs = SyncPolicy.prefs(context);
        int minutes = SyncPolicy.backgroundMinutes(prefs);
        if (enabled && minutes > 0) {
            // Android batches periodic jobs and never runs them more often than every 15 minutes. The flex window lets
            // each run land anywhere in the last third of the period, so checks don't follow a fixed, recognizable beat.
            long period = Math.max(15, minutes) * 60 * 1000L;
            scheduler.schedule(new JobInfo.Builder(PERIODIC, new ComponentName(context, SyncJob.class))
                .setPersisted(true).setPeriodic(period, Math.max(5 * 60 * 1000L, period / 3))
                .setRequiredNetworkType(SyncPolicy.wifiOnly(prefs) ? JobInfo.NETWORK_TYPE_UNMETERED : JobInfo.NETWORK_TYPE_ANY)
                .build());
        } else {
            scheduler.cancel(PERIODIC);
        }
    }

    // Not 201: that's BackupJob.JOB, the phone folder's scheduled backup, which a sync soon used to replace.
    private static final int SOON = 210;

    /**
     * Runs one sync as soon as there's a network, e.g. after disappearing messages were deleted with the app closed,
     * so FluidMessages Web drops its copies on this sync rather than the next periodic one.
     */
    static void syncSoon(Context context) {
        var prefs = SyncPolicy.prefs(context);
        if (!CloudBackup.paired(prefs.getString("server", ""), Privacy.token(prefs)) || !prefs.getBoolean("syncSms", true)) return;
        context.getSystemService(JobScheduler.class).schedule(new JobInfo.Builder(SOON, new ComponentName(context, SyncJob.class))
            .setRequiredNetworkType(SyncPolicy.wifiOnly(prefs) ? JobInfo.NETWORK_TYPE_UNMETERED : JobInfo.NETWORK_TYPE_ANY)
            .build());
    }

    /** Applies the current battery and sync settings to the background job. */
    static void reschedule(Context context) {
        var prefs = SyncPolicy.prefs(context);
        configure(context, DirectProtocols.anyOn(prefs) || Disappearing.anyTimers(prefs) || CloudBackup.paired(prefs.getString("server", ""), Privacy.token(prefs))
            && (prefs.getBoolean("syncSms", true) || GatewayClient.wanted(prefs)));
    }

    /** When the periodic background check last started, and when FluidMessages Web last took this phone's sync. */
    static final String LAST_CHECK = "status.lastBackgroundCheck", LAST_WEB_SYNC = "status.lastWebSync";

    static final int PERIODIC_ID = PERIODIC, SOON_ID = SOON;

    @Override public boolean onStartJob(JobParameters parameters) {
        if (parameters.getJobId() == PERIODIC) {
            SyncPolicy.prefs(this).edit().putLong(LAST_CHECK, System.currentTimeMillis()).apply();
        }
        worker = new Thread(() -> {
            try {
                runOnce(getApplicationContext());
                if (!Thread.currentThread().isInterrupted()) jobFinished(parameters, false);
            } catch (Exception error) {
                if (!Thread.currentThread().isInterrupted()) jobFinished(parameters, true);
            }
        }, "fluid-companion");
        worker.start();
        return true;
    }

    /** One background check: the periodic job, and the Sync schedule's loop under 15 minutes (WebWait). */
    static void runOnce(Context context) throws Exception {
        Disappearing.sweep(context);
        if (SyncPolicy.allowed(context)) {
            DirectProtocols.poll(context);
            try { GatewayClient.refresh(context, SyncPolicy.prefs(context)); } catch (Exception ignored) {}
            sync(context);
        }
    }

    @Override public boolean onStopJob(JobParameters parameters) {
        if (worker != null) worker.interrupt();
        return true;
    }

    static synchronized void sync(Context context) throws Exception {
        if (Thread.currentThread().isInterrupted()) return;
        var preferences = context.getSharedPreferences("fluid", MODE_PRIVATE);
        String url = preferences.getString("server", "");
        String token = Privacy.token(preferences);
        if (!CloudBackup.paired(url, token)) return;
        // The first one, where settings come from, as always; then every other computer and server (Companions).
        Exception failure = null;
        // On its .onion name (away from home), back to a home address once one answers again (CompanionReach).
        String home = CompanionReach.preferHome(context, preferences, Companions.PRIMARY);
        if (home != null) { url = home; moved(context); }
        try {
            syncPrimary(context, preferences, url, token);
            Companions.note(preferences, Companions.PRIMARY, null, null);
        } catch (Exception error) {
            // Not answering at this address: its other addresses, or the Wi-Fi, then once more there.
            String now = unreachable(error) ? CompanionReach.recover(context, preferences, Companions.PRIMARY) : null;
            if (now != null) {
                moved(context);
                try {
                    syncPrimary(context, preferences, now, token);
                    Companions.note(preferences, Companions.PRIMARY, null, null);
                } catch (Exception again) {
                    Companions.note(preferences, Companions.PRIMARY, Companions.problem(again), null);
                    failure = again;
                }
            } else {
                Companions.note(preferences, Companions.PRIMARY, Companions.problem(error), null);
                failure = error;
            }
        }
        syncOthers(context, preferences);
        if (failure != null) throw failure;
    }

    private static void syncPrimary(Context context, android.content.SharedPreferences preferences, String url, String token) throws Exception {
        // Settings first: combined with FluidMessages Web's (SyncMergeRun) before this sync sends the phone's copy.
        try { SyncMergeRun.run(context, false); } catch (Exception ignored) {}
        // Contacts made on the web: shown in the Phone tab, and saved into Android's contacts once you allowed it.
        try { WebContacts.refresh(context); } catch (Exception ignored) {}
        // Texts go to FluidMessages Web only while texting is on here and FluidMessages is the default messages app.
        if (!preferences.getBoolean("syncSms", true) || !TextingGate.showsTexts(context, preferences)) {
            // Still answers Test connection from the browser.
            claimJobs(context, preferences, url, token, false);
            return;
        }
        try { markReadFromWeb(context, preferences, url, token); } catch (Exception ignored) {}
        publishInbox(context, preferences, url, token);
        preferences.edit().putLong(LAST_WEB_SYNC, System.currentTimeMillis()).apply();
        if (claimJobs(context, preferences, url, token, true) && !Thread.currentThread().isInterrupted()) publishInbox(context, preferences, url, token);
    }

    /**
     * Every other computer and server, four at a time so many of them don't hold the phone up: the same texts,
     * photos, and calls (built once), and any texts written there, sent once from each one's own queue.
     */
    private static void syncOthers(Context context, android.content.SharedPreferences preferences) {
        var others = Companions.extras(preferences);
        if (others.isEmpty() || Thread.currentThread().isInterrupted()) return;
        boolean texting = TextingGate.showsTexts(context, preferences);
        JSONObject[] built = {null};
        var pool = java.util.concurrent.Executors.newFixedThreadPool(Math.min(4, others.size()));
        for (var first : others) {
            pool.execute(() -> {
                var link = first;
                String home = CompanionReach.preferHome(context, preferences, link.getId());
                if (home != null) { link = link.copy(link.getId(), home, link.getToken(), link.getPin(), link.getMessaging(), false, link.getName(), link.getAlternates()); moved(context); }
                for (int round = 0; round < 2; round++) {
                try {
                    if (link.getMessaging() && texting) {
                        try { markReadFromWeb(context, preferences, link.getOrigin(), link.getToken()); } catch (Exception ignored) {}
                        JSONObject payload;
                        synchronized (built) {
                            if (built[0] == null) built[0] = inboxPayload(context, preferences);
                            payload = built[0];
                        }
                        sendPayload(context, preferences, link.getOrigin(), link.getToken(), payload);
                        if (claimJobs(context, preferences, link.getOrigin(), link.getToken(), true)) {
                            sendPayload(context, preferences, link.getOrigin(), link.getToken(), inboxPayload(context, preferences));
                        }
                    } else {
                        claimJobs(context, preferences, link.getOrigin(), link.getToken(), false);
                    }
                    Companions.note(preferences, link.getId(), null, null);
                    return;
                } catch (Exception error) {
                    String now = round == 0 && unreachable(error) ? CompanionReach.recover(context, preferences, link.getId()) : null;
                    if (now == null) { Companions.note(preferences, link.getId(), Companions.problem(error), null); return; }
                    link = link.copy(link.getId(), now, link.getToken(), link.getPin(), link.getMessaging(), false, link.getName(), link.getAlternates());
                    moved(context);
                }
                }
            });
        }
        pool.shutdown();
        try {
            if (!pool.awaitTermination(4, java.util.concurrent.TimeUnit.MINUTES)) pool.shutdownNow();
        } catch (InterruptedException stop) {
            pool.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    /** A connection that never reached the computer (rather than one it refused): worth another address. */
    static boolean unreachable(Throwable error) {
        if (CompanionTls.changed(error)) return false;
        return error instanceof java.net.ConnectException || error instanceof java.net.NoRouteToHostException
            || error instanceof java.net.SocketTimeoutException || error instanceof java.net.UnknownHostException
            || error instanceof java.net.PortUnreachableException || error instanceof java.net.SocketException
            || error instanceof java.io.IOException && String.valueOf(error.getMessage()).contains("Tor");
    }

    /** An address changed: the waiting connections (WebWait) follow it. */
    private static void moved(Context context) {
        if (ProtocolService.running()) WebWait.start(context);
    }

    /**
     * Texts written on that computer, sent once each (the server hands each job out once), and Test connection's
     * pings. With [texts] off only pings are answered. Returns whether a text went out.
     */
    private static boolean claimJobs(Context context, android.content.SharedPreferences preferences, String url, String token,
                                     boolean texts) throws Exception {
        boolean submitted = false;
        for (int count = 0; count < 10 && !Thread.currentThread().isInterrupted(); count++) {
            JSONObject job = post(preferences, url, token, "claim", new JSONObject().put("texts", texts)).optJSONObject("job");
            if (job == null) break;
            String state = "submitted";
            try {
                String recipient = job.getString("address");
                if ("ping".equals(job.optString("protocol"))) {
                    post(preferences, url, token, "result", new JSONObject().put("id", job.getLong("id")).put("state", "submitted"));
                    continue;
                }
                if (!texts) throw new IllegalStateException("Browser messaging is off");
                if ("call".equals(job.optString("protocol"))) {
                    callRequest(context, recipient);
                    post(preferences, url, token, "result", new JSONObject().put("id", job.getLong("id")).put("state", "submitted"));
                    continue;
                }
                MessageProtocol.SMS.transport().send(context, new OutgoingMessage(recipient, List.of(recipient),
                    job.getString("body"), null, preferences.getInt("sim", -1)));
                submitted = true;
            } catch (Exception error) {
                state = "failed";
            }
            post(preferences, url, token, "result", new JSONObject().put("id", job.getLong("id")).put("state", state));
        }
        return submitted;
    }

    /**
     * Test connection for one computer or server, a step at a time: [step] gets each line (ok, words, detail or fix)
     * as it finishes. Runs off the main thread. Returns whether everything worked.
     */
    static boolean test(Context context, Companions.Link link, TestStep step) {
        var prefs = SyncPolicy.prefs(context);
        long started = System.currentTimeMillis();
        try {
            var connection = Companions.open(prefs, link.getOrigin(), link.getOrigin() + "/healthz");
            try {
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(8000);
                connection.getResponseCode();
            } finally { connection.disconnect(); }
        } catch (Exception error) {
            boolean certificate = CompanionTls.changed(error) || error instanceof javax.net.ssl.SSLException;
            if (certificate) {
                step.done(true, "Reached " + link.getOrigin(), "");
                step.done(false, "Its certificate doesn’t match the one you paired",
                    "If you reinstalled or reset it, remove it here and pair again. If you didn’t, someone may be trying to listen in.");
            } else {
                step.done(false, "Couldn’t reach " + link.getOrigin(),
                    "Is it on, with FluidMessages Web running, and can this phone reach it? On the same Wi-Fi for a home address. Its address may have changed: open Settings → Phone and other devices on it to see it.");
            }
            Companions.note(prefs, link.getId(), Companions.problem(error), null);
            return false;
        }
        step.done(true, "Reached it in " + (System.currentTimeMillis() - started) + " ms", "");
        step.done(true, !link.getPin().isEmpty() ? "Certificate matches the one you paired"
            : link.getOrigin().startsWith("https") ? "Certificate trusted by Android" : "Plain http, for your home network",
            link.getOrigin().startsWith("https") ? "" : "Anyone on the same Wi-Fi could read what's sent. Use https:// for everyday use.");
        String name;
        try {
            var connection = Companions.open(prefs, link.getOrigin(), link.getOrigin() + "/api/ping");
            try {
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(8000);
                connection.setRequestProperty("Authorization", "Bearer " + link.getToken());
                int code = connection.getResponseCode();
                if (code == 401 || code == 403) {
                    step.done(false, "It didn’t accept the link code",
                        "Make a new link code there (Settings → Phone and other devices → Connect your phone), then remove this one and add it again.");
                    Companions.note(prefs, link.getId(), "It didn’t accept the link code", null);
                    return false;
                }
                if (code == 404) name = "";
                else if (code != 200) throw new IOException("FluidMessages Web returned HTTP " + code);
                else try (var input = connection.getInputStream()) {
                    name = new JSONObject(new String(input.readNBytes(32768), StandardCharsets.UTF_8)).optString("name");
                }
            } finally { connection.disconnect(); }
        } catch (Exception error) {
            step.done(false, "Couldn’t check the link code", Companions.problem(error));
            Companions.note(prefs, link.getId(), Companions.problem(error), null);
            return false;
        }
        step.done(true, "Link code accepted", name.isEmpty() ? "" : "It calls itself " + name);
        try {
            boolean texting = link.getMessaging() && TextingGate.showsTexts(context, prefs);
            if (texting) {
                var payload = inboxPayload(context, prefs);
                sendPayload(context, prefs, link.getOrigin(), link.getToken(), payload);
                claimJobs(context, prefs, link.getOrigin(), link.getToken(), true);
                var messages = payload.optJSONArray("messages");
                int photos = 0;
                for (int i = 0; messages != null && i < messages.length(); i++) if (messages.optJSONObject(i).has("attachment")) photos++;
                step.done(true, "Sync went through", (messages == null ? 0 : messages.length()) + " texts, " + photos + " photos and videos, "
                    + payload.optJSONArray("calls").length() + " calls");
            } else {
                claimJobs(context, prefs, link.getOrigin(), link.getToken(), false);
                step.done(true, "Connected for backups and settings", "Browser messaging is off for this one, so texts don’t sync to it");
            }
        } catch (Exception error) {
            step.done(false, "The test sync didn’t go through", Companions.problem(error));
            Companions.note(prefs, link.getId(), Companions.problem(error), name);
            return false;
        }
        Companions.note(prefs, link.getId(), null, name);
        return true;
    }

    interface TestStep { void done(boolean ok, String text, String detail); }

    /**
     * What WebWait runs the moment FluidMessages Web has something for this phone: texts written there, Test
     * connection's ping, and photos opened there. Then it sends that one a fresh sync if a text went out.
     */
    static void quick(Context context, String url, String token, boolean messaging) throws Exception {
        var prefs = SyncPolicy.prefs(context);
        boolean texts = messaging && prefs.getBoolean("syncSms", true) && TextingGate.showsTexts(context, prefs);
        boolean sent = claimJobs(context, prefs, url, token, texts);
        if (texts) {
            try { uploadMedia(context, prefs, url, token, new org.json.JSONArray()); } catch (Exception ignored) {}
            try { sent |= markReadFromWeb(context, prefs, url, token); } catch (Exception ignored) {}
            if (sent) sendPayload(context, prefs, url, token, inboxPayload(context, prefs));
        }
        Companions.note(prefs, url.equals(prefs.getString("server", "")) ? Companions.PRIMARY
            : Companions.extras(prefs).stream().filter(link -> link.getOrigin().equals(url)).map(Companions.Link::getId).findFirst().orElse(""), null, null);
    }

    /**
     * Texts read on FluidMessages Web are marked read here too, and their notifications go away, the way opening the
     * chat on the phone does. Returns whether any were, so a fresh copy goes back.
     */
    private static boolean markReadFromWeb(Context context, android.content.SharedPreferences prefs, String url, String token) throws Exception {
        JSONObject answer;
        try { answer = post(prefs, url, token, "sync/read", new JSONObject()); }
        catch (IOException older) { return false; }  // FluidMessages Web before 0.68 doesn't ask
        var ids = answer.optJSONArray("ids");
        if (ids == null || ids.length() == 0) return false;
        var texts = new java.util.ArrayList<String>();
        var addresses = new java.util.HashSet<String>();
        var store = ProtocolStore.get(context);
        for (int i = 0; i < ids.length(); i++) {
            String id = ids.optString(i);
            if (id.matches("[0-9]{1,19}")) { texts.add(id); continue; }
            try {
                var stored = store.find(id);
                if (stored == null || stored.optInt("read", 1) == 1) continue;
                store.put(stored.put("read", 1));
                addresses.add(stored.optString("address"));
            } catch (Exception ignored) {}
        }
        if (!texts.isEmpty()) {
            String where = "_id IN (" + String.join(",", java.util.Collections.nCopies(texts.size(), "?")) + ")";
            String[] args = texts.toArray(new String[0]);
            var resolver = context.getContentResolver();
            try (var cursor = resolver.query(android.provider.Telephony.Sms.CONTENT_URI, new String[]{"address"}, where + " AND read = 0", args, null)) {
                while (cursor != null && cursor.moveToNext()) addresses.add(cursor.getString(0));
            } catch (RuntimeException ignored) {}
            var values = new android.content.ContentValues();
            values.put("read", 1);
            values.put("seen", 1);
            try { resolver.update(android.provider.Telephony.Sms.CONTENT_URI, values, where, args); } catch (RuntimeException ignored) {}
        }
        // Each chat's notification goes away once nothing in it is unread here (the phone's own chats do the same).
        var notifications = context.getSystemService(android.app.NotificationManager.class);
        if (notifications != null) for (String address : addresses) if (address != null) notifications.cancel(address.hashCode());
        post(prefs, url, token, "sync/read/done", new JSONObject().put("ids", ids));
        return !addresses.isEmpty() || !texts.isEmpty();
    }

    /** A GET that may wait up to a minute (WebWait). */
    static JSONObject waitForWork(android.content.SharedPreferences prefs, String root, String token, boolean texts) throws Exception {
        NetworkGate.requireInternet();
        var connection = Companions.open(prefs, root, root + "/api/wait" + (texts ? "" : "?texts=0"));
        try {
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(75_000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Authorization", "Bearer " + token);
            int code = connection.getResponseCode();
            if (code == 404) throw new java.io.FileNotFoundException("FluidMessages Web is older");
            if (code != 200) throw new IOException("FluidMessages Web returned HTTP " + code);
            try (var input = connection.getInputStream()) {
                return new JSONObject(new String(input.readNBytes(4096), StandardCharsets.UTF_8));
            }
        } finally {
            connection.disconnect();
        }
    }

    /**
     * A call started from the web companion. Android doesn't let apps place calls from the background without
     * the person, so this shows a notification that opens the dialer with the number filled in.
     */
    static void callRequest(Context context, String number) {
        var manager = context.getSystemService(android.app.NotificationManager.class);
        manager.createNotificationChannel(new android.app.NotificationChannel("calls", "Calls from FluidMessages Web",
            android.app.NotificationManager.IMPORTANCE_HIGH));
        var contact = new ContactDirectory(context).find(number);
        var dial = android.app.PendingIntent.getActivity(context, number.hashCode(),
            new android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.fromParts("tel", number, null)),
            android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT);
        manager.notify(("call" + number).hashCode(), new android.app.Notification.Builder(context, "calls")
            .setSmallIcon(android.R.drawable.stat_sys_phone_call).setContentTitle("Tap to call " + (contact == null ? number : contact.name()))
            .setContentText("Requested from FluidMessages Web").setCategory(android.app.Notification.CATEGORY_CALL)
            .setContentIntent(dial).setAutoCancel(true).setTimeoutAfter(120_000).build());
    }

    /**
     * Adds picture and group messages, which FluidMessages keeps itself rather than in Android's SMS store, so group
     * chats show up in the browser too. Their photos and videos follow, once each (uploadMedia).
     */
    private static org.json.JSONArray withMms(Context context, org.json.JSONArray texts) {
        var rows = new java.util.ArrayList<JSONObject>();
        for (int i = 0; i < texts.length(); i++) rows.add(texts.optJSONObject(i));
        try {
            var contacts = ContactDirectory.shared(context);
            for (JSONObject item : ProtocolStore.get(context).read()) {
                if (!"mms".equals(item.optString("protocol"))) continue;
                var row = new JSONObject().put("id", item.optString("id")).put("address", item.optString("address"))
                    .put("body", item.optString("body")).put("date", item.optLong("date")).put("type", item.optInt("type"))
                    .put("read", item.optInt("read", 1)).put("protocol", "mms").put("status", item.optString("status"));
                if (item.has("reaction_target")) row.put("reaction_target", item.optString("reaction_target"));
                // Its photo or video, uploaded after the sync (uploadMedia), so the web shows it and groups sets.
                var attachment = CompanionSync.attachment(context, item);
                if (attachment != null) {
                    row.put("attachment", attachment);
                    // A blurred preview shows on the web at once; the full file goes only when it's opened there.
                    String preview = CompanionSync.preview(context, item, attachment);
                    if (preview != null) row.put("thumbnail", preview);
                }
                String author = item.optString("author");
                var person = SmsStore.validRecipient(author) ? contacts.find(author) : null;
                if (!author.isEmpty()) row.put("author", person == null ? author : person.name());
                var members = item.optJSONArray("members");
                if (members != null && members.length() > 1) {
                    var names = new java.util.ArrayList<String>();
                    for (int m = 0; m < members.length(); m++) {
                        var match = contacts.find(members.optString(m));
                        names.add(match == null ? members.optString(m) : match.name());
                    }
                    row.put("title", String.join(", ", names));
                }
                rows.add(row);
            }
        } catch (Exception ignored) {}
        rows.sort((a, b) -> Long.compare(b.optLong("date"), a.optLong("date")));
        var result = new org.json.JSONArray();
        for (int i = 0; i < rows.size() && i < 2000; i++) result.put(rows.get(i));
        return result;
    }

    private static void publishInbox(Context context, android.content.SharedPreferences prefs, String url, String token) throws Exception {
        sendPayload(context, prefs, url, token, inboxPayload(context, prefs));
    }

    /** Sends a sync, then the contact photos and picture message files that one doesn't have yet. */
    private static void sendPayload(Context context, android.content.SharedPreferences prefs, String url, String token, JSONObject payload) throws Exception {
        // While the app is open this runs every 20 seconds: an unchanged copy isn't sent again for 10 minutes (then it
        // is, so the web's "Phone synced" time stays true). Saves the phone and the server re-reading thousands of texts.
        String print = CompanionSync.fingerprint(payload.toString());
        String key = "status.syncSent." + CompanionSync.fingerprint(url + token);
        String[] last = prefs.getString(key, "").split(" ", 2);
        long now = System.currentTimeMillis();
        boolean same = last.length == 2 && last[1].equals(print) && now - parse(last[0]) < 10 * 60_000L;
        if (!same) {
            post(prefs, url, token, "sync", payload);
            prefs.edit().putString(key, now + " " + print).apply();
        }
        var messages = payload.getJSONArray("messages");
        try { uploadAvatars(context, prefs, url, token, messages, payload.getJSONArray("calls")); } catch (Exception ignored) {}
        try { uploadMedia(context, prefs, url, token, messages); } catch (Exception ignored) {}
    }

    private static long parse(String value) {
        try { return Long.parseLong(value); } catch (NumberFormatException error) { return 0; }
    }

    /** What a sync sends, built once for every computer and server. */
    private static JSONObject inboxPayload(Context context, android.content.SharedPreferences prefs) throws Exception {
        var all = withMms(context, SmsStore.read(context, 2000));
        // Hidden chats and protocols never leave the phone; the companion is told to hide its own copies too.
        var messages = new org.json.JSONArray();
        long now = System.currentTimeMillis();
        // Each one-to-one text carries its contact's name, so the web's chat list and Contacts show who it is.
        var contacts = ContactDirectory.shared(context);
        var names = new java.util.HashMap<String, String>();
        for (int i = 0; i < all.length(); i++) {
            var row = all.getJSONObject(i);
            if (HiddenChats.rowHidden(prefs, row)) continue;
            // The web groups chats the same way as this phone: one phone number, one key (PhoneKeys).
            String raw = row.optString("address");
            String phoneKey = PhoneKeys.canonical(context, raw);
            if (phoneKey != null && !phoneKey.equals(raw)) row.put("address", phoneKey);
            String address = row.optString("address");
            if (!row.has("title") && contacts.allowed() && !Privacy.decoyMode(prefs) && SmsStore.validRecipient(address)) {
                String name = names.computeIfAbsent(address, key -> { var match = contacts.find(key); return match == null ? "" : match.name(); });
                if (!name.isEmpty() && !name.equals(address)) row.put("title", name);
            }
            SmsCrypto.reveal(prefs, row);
            if (Disappearing.expired(prefs, row, row.optString("address"), now)) continue;
            long expires = Disappearing.expiry(prefs, row, row.optString("address"));
            if (expires > 0) row.put("expires", expires);
            messages.put(row);
        }
        var privacy = new JSONObject()
            .put("hidden_protocols", new org.json.JSONArray(Privacy.vaultExists(prefs) ? Privacy.hiddenProtocols(prefs) : java.util.Set.of()))
            .put("hidden_addresses", new org.json.JSONArray(Privacy.vaultExists(prefs) ? Privacy.hiddenAddresses(prefs) : java.util.Set.of()));
        privacy.put("disappearing", Disappearing.timers(prefs));
        // Which chats the phone encrypts, so the browser can say its own sends there aren't. Keys never leave the phone.
        var fluidProtocols = new org.json.JSONArray();
        for (var protocol : SmsCrypto.PROTOCOLS) if (SmsCrypto.globalOn(prefs, protocol)) fluidProtocols.put(protocol.name().toLowerCase(java.util.Locale.ROOT));
        var fluidChats = new JSONObject();
        for (var entry : prefs.getAll().entrySet()) {
            if (entry.getKey().startsWith("smsEncrypt.") && entry.getValue() instanceof String choice && !choice.isEmpty()) {
                fluidChats.put(entry.getKey().substring("smsEncrypt.".length()), choice);
            }
        }
        privacy.put("fluid_encryption", new JSONObject().put("protocols", fluidProtocols).put("chats", fluidChats));
        // The Phone tab's Recents; "media" says this phone uploads picture message files, so the server may drop old ones.
        var calls = CompanionSync.calls(context, prefs);
        return new JSONObject().put("messages", messages).put("privacy", privacy)
            .put("appearance", CompanionAppearance.snapshot(prefs, messages)).put("calls", calls).put("media", true);
    }

    /**
     * Sends the photos and videos someone opened on the web, oldest request first, up to 150 MB at a time. The rest
     * stay on this phone; the web shows their blurred previews until they're opened.
     */
    private static void uploadMedia(Context context, android.content.SharedPreferences prefs, String url, String token,
                                    org.json.JSONArray messages) throws Exception {
        JSONObject answer;
        try { answer = postLarge(prefs, url, token, "sync/media/requested", new JSONObject()); }
        catch (IOException older) { return; }  // FluidMessages Web before 0.66 doesn't ask
        var missing = answer.optJSONArray("ids");
        long budget = 150L * 1024 * 1024;
        var store = ProtocolStore.get(context);
        for (int i = 0; missing != null && i < missing.length() && !Thread.currentThread().isInterrupted(); i++) {
            var item = store.find(missing.optString(i));
            var file = item == null ? null : CompanionSync.file(context, item);
            if (file == null || file.length() > 25L * 1024 * 1024 || file.length() > budget) continue;
            budget -= file.length();
            uploadFile(prefs, url, token, item.optString("id"), file);
        }
    }

    /** Contact photos for the people in these chats and calls, only when one changed since the last time. */
    private static void uploadAvatars(Context context, android.content.SharedPreferences prefs, String url, String token,
                                      org.json.JSONArray messages, org.json.JSONArray calls) throws Exception {
        var numbers = new java.util.LinkedHashSet<String>();
        for (int i = 0; i < messages.length(); i++) numbers.add(messages.getJSONObject(i).optString("address"));
        for (int i = 0; i < calls.length(); i++) numbers.add(calls.getJSONObject(i).optString("address"));
        var avatars = CompanionSync.avatars(context, prefs, numbers);
        String print = CompanionSync.fingerprint(url + avatars);
        String key = "status.avatarsSent." + CompanionSync.fingerprint(url);
        if (print.equals(prefs.getString(key, ""))) return;
        postLarge(prefs, url, token, "sync/avatars", new JSONObject().put("avatars", avatars));
        prefs.edit().putString(key, print).apply();
    }

    private static void uploadFile(android.content.SharedPreferences prefs, String root, String token, String id, java.io.File file) throws Exception {
        NetworkGate.requireInternet();
        var connection = Companions.open(prefs, root, root + "/api/sync/media?id=" + java.net.URLEncoder.encode(id, "UTF-8"));
        try {
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(120_000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty("Content-Type", "application/octet-stream");
            connection.setFixedLengthStreamingMode(file.length());
            connection.setDoOutput(true);
            try (var output = connection.getOutputStream(); var input = new java.io.FileInputStream(file)) { input.transferTo(output); }
            if (connection.getResponseCode() != 200) throw new IOException("FluidMessages Web returned HTTP " + connection.getResponseCode());
        } finally {
            connection.disconnect();
        }
    }

    private static JSONObject postLarge(android.content.SharedPreferences prefs, String root, String token, String endpoint, JSONObject data) throws Exception {
        return post(prefs, root, token, endpoint, data, 30_000);
    }

    private static JSONObject post(android.content.SharedPreferences prefs, String root, String token, String endpoint, JSONObject data) throws Exception {
        return post(prefs, root, token, endpoint, data, 8000);
    }

    private static JSONObject post(android.content.SharedPreferences prefs, String root, String token, String endpoint, JSONObject data,
                                   int timeout) throws Exception {
        // Pinned to FluidMessages Web's certificate when one was saved (CompanionTls).
        NetworkGate.requireInternet();
        var connection = Companions.open(prefs, root, root + "/api/" + endpoint);
        // This phone answers Test connection's pings (older phones never get one).
        connection.setRequestProperty("X-Fluid-Ping", "1");
        try {
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(timeout);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty("Content-Type", "application/json");
            byte[] content = data.toString().getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(content.length);
            connection.setDoOutput(true);
            try (var output = connection.getOutputStream()) { output.write(content); }
            if (connection.getResponseCode() != 200) throw new IOException("FluidMessages Web returned HTTP " + connection.getResponseCode());
            try (var input = connection.getInputStream()) {
                // The list of photos a server still needs can be long; everything else is small.
                int limit = timeout > 8000 ? 1024 * 1024 : 32768;
                byte[] response = input.readNBytes(limit + 1);
                if (response.length > limit) throw new IOException("FluidMessages Web response is too large");
                return new JSONObject(new String(response, StandardCharsets.UTF_8));
            }
        } finally {
            connection.disconnect();
        }
    }
}
