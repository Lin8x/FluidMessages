package org.fluidmessages;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.nio.charset.StandardCharsets;
import java.net.HttpURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;

final class CloudBackup {
    static final int MAX_BYTES = 64 * 1024 * 1024 + 64;
    /**
     * The providers with a page of their own in Backups (by phone, or through FluidMessages Web). Every other
     * destination FluidMessages Web lists goes by its id (Remote).
     */
    enum Target {
        ONEDRIVE("onedrive", "OneDrive"), DRIVE("drive", "Google Drive"), S3("s3", "S3");
        final String id;
        final String label;
        Target(String id, String label) { this.id = id; this.label = label; }
    }

    static boolean paired(Context context) {
        var prefs = context.getSharedPreferences("fluid", Context.MODE_PRIVATE);
        return paired(prefs.getString("server", ""), Privacy.token(prefs));
    }

    /** An https:// address (or http:// for testing at home, see CompanionAddress) and a link code. */
    static boolean paired(String origin, String token) { return CompanionAddress.usable(origin) && token.trim().length() >= 32; }

    /** The ids FluidMessages Web lists (older servers send only these). */
    static JSONArray targets(Context context) throws Exception {
        return answer(context, "", 8192).getJSONArray("targets");
    }

    /**
     * A destination FluidMessages Web offers: [id] from its list (onedrive, drive, s3, dropbox, webdav, http…),
     * [label] to show, how many dated backups it keeps ([keep], 0 = all), and whether it can restore.
     */
    record Remote(String id, String label, int keep, boolean restore) {
        JSONObject json() throws org.json.JSONException {
            return new JSONObject().put("id", id).put("label", label).put("keep", keep).put("restore", restore);
        }
    }

    private static final java.util.regex.Pattern ID = java.util.regex.Pattern.compile("[a-z0-9]{1,24}");
    static final String KNOWN = "cloudBackupTargets";

    static boolean validId(String id) { return id != null && ID.matcher(id).matches(); }

    /** A provider's own name for the original three, which older servers send without labels. */
    static String builtInLabel(String id) {
        for (Target target : Target.values()) if (target.id.equals(id)) return target.label;
        return id;
    }

    /** Reads FluidMessages Web's answer: "destinations" when it has them, else the ids in "targets". */
    static List<Remote> parse(JSONObject answer) {
        var remotes = new ArrayList<Remote>();
        var seen = new java.util.HashSet<String>();
        JSONArray rows = answer.optJSONArray("destinations");
        if (rows != null) for (int i = 0; i < rows.length() && remotes.size() < 64; i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null || !validId(row.optString("id")) || !seen.add(row.optString("id"))) continue;
            String label = row.optString("label").trim();
            remotes.add(new Remote(row.optString("id"), label.isEmpty() || label.length() > 60 ? builtInLabel(row.optString("id")) : label,
                Math.max(0, row.optInt("keep", 0)), row.optBoolean("restore", true)));
        }
        JSONArray ids = answer.optJSONArray("targets");
        if (ids != null) for (int i = 0; i < ids.length() && remotes.size() < 64; i++) {
            String id = ids.optString(i);
            if (validId(id) && seen.add(id)) remotes.add(new Remote(id, builtInLabel(id), 0, true));
        }
        return remotes;
    }

    /** Asks FluidMessages Web for its destinations and remembers them, so Backups can list them offline. */
    static List<Remote> refresh(Context context) throws Exception {
        var remotes = parse(answer(context, "", 65536));
        var array = new JSONArray();
        for (var remote : remotes) array.put(remote.json());
        prefs(context).edit().putString(KNOWN, array.toString()).apply();
        return remotes;
    }

    /** The destinations FluidMessages Web listed last time. */
    static List<Remote> known(SharedPreferences prefs) {
        try { return parse(new JSONObject().put("destinations", new JSONArray(prefs.getString(KNOWN, "[]")))); }
        catch (Exception ignored) { return List.of(); }
    }

    static String label(SharedPreferences prefs, String id) {
        for (var remote : known(prefs)) if (remote.id().equals(id)) return remote.label();
        return builtInLabel(id);
    }

    /** Test connection: FluidMessages Web lists the destination (or asks with HEAD) without writing anything. */
    static String test(Context context, String target) throws Exception {
        JSONObject result;
        try { result = answer(context, "/" + target + "/test", 8192); }
        catch (IOException error) {
            if (String.valueOf(error.getMessage()).contains("missing")) throw new IOException("Update FluidMessages Web to test connections");
            throw error;
        }
        if (!result.optBoolean("ok")) throw new IOException(result.optString("error", "The destination couldn't be reached"));
        return result.optString("message", "Connected");
    }

    private static JSONObject answer(Context context, String suffix, int limit) throws Exception {
        var connection = connect(context, suffix, "GET");
        try {
            require(connection, 200);
            try (var input = connection.getInputStream()) {
                return new JSONObject(new String(input.readNBytes(limit), StandardCharsets.UTF_8));
            }
        } finally { connection.disconnect(); }
    }

    private static SharedPreferences prefs(Context context) { return context.getSharedPreferences("fluid", Context.MODE_PRIVATE); }

    static void upload(Context context, String target, File file, String expectedOrigin, String fixedName) throws Exception {
        var connection = connect(context, "/" + target, "PUT", expectedOrigin);
        try {
            if (file.length() > MAX_BYTES) throw new IOException("Backup is too large for upload");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/octet-stream");
            if (!fixedName.isEmpty()) connection.setRequestProperty("X-Fluid-Backup-Name", fixedName);
            connection.setFixedLengthStreamingMode(file.length());
            try (var input = new java.io.FileInputStream(file); var output = connection.getOutputStream()) {
                input.transferTo(output);
            }
            require(connection, 201);
            if (!fixedName.isEmpty()) try (var input = connection.getInputStream()) {
                var result = new JSONObject(new String(input.readNBytes(4096), StandardCharsets.UTF_8));
                if (!fixedName.equals(result.optString("name"))) throw new IOException("Update FluidMessages Web to use fixed backup names");
            }
        } finally { connection.disconnect(); }
    }

    /** Downloads the newest backup, and checks its header before anything opens it. */
    static void newest(Context context, String target, File file) throws Exception {
        var connection = connect(context, "/" + target + "/latest", "GET");
        try {
            require(connection, 200);
            long length = connection.getContentLengthLong();
            if (length < 5 || length > MAX_BYTES) throw new IOException("Invalid backup size");
            try (var input = connection.getInputStream(); var output = new java.io.FileOutputStream(file)) {
                byte[] buffer = new byte[65536];
                long remaining = length;
                while (remaining > 0) {
                    int count = input.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                    if (count < 0) throw new IOException("Incomplete backup");
                    output.write(buffer, 0, count);
                    remaining -= count;
                }
            }
        } finally { connection.disconnect(); }
        BackupNames.check(file);
    }

    private static HttpURLConnection connect(Context context, String suffix, String method) throws Exception {
        return connect(context, suffix, method, null);
    }

    private static HttpURLConnection connect(Context context, String suffix, String method, String expectedOrigin) throws Exception {
        var prefs = context.getSharedPreferences("fluid", Context.MODE_PRIVATE);
        var settings = prefs.getAll();
            NetworkGate.requireInternet();
        String origin = settings.get("server") instanceof String value ? value : "";
        if (!CompanionAddress.usable(origin)) throw new IOException("Pair an FluidMessages Web first");
        if (expectedOrigin != null && !expectedOrigin.equals(origin)) throw new IOException("The FluidMessages Web has changed");
        // Pinned to FluidMessages Web's certificate when one was saved (CompanionTls).
        var connection = CompanionTls.open(prefs, origin + "/api/backups" + suffix);
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(195000);
        connection.setRequestMethod(method);
        String token = Privacy.token(prefs);
        connection.setRequestProperty("Authorization", "Bearer " + token);
        return connection;
    }

    private static void require(HttpURLConnection connection, int expected) throws IOException {
        int actual = connection.getResponseCode();
        if (actual != expected) {
            // Newer servers say what's wrong in plain words (a damaged file, a destination that can't be reached).
            String said = "";
            try (var error = connection.getErrorStream()) {
                if (error != null && actual != 404) {
                    said = new JSONObject(new String(error.readNBytes(4096), StandardCharsets.UTF_8)).optString("error");
                }
            } catch (Exception ignored) {}
            throw new IOException(actual == 404 ? "Destination is missing or has no backups"
                : !said.isEmpty() && said.length() < 300 ? said : "Cloud backup failed (HTTP " + actual + ")");
        }
    }
}
