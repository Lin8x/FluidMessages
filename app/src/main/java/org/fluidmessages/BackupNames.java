package org.fluidmessages;

import android.content.SharedPreferences;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Backup file names, keep-last-N retention, the checks a file passes before it's restored, and the Android job ids
 * every backup schedule uses. Plain Java with no Android calls, so the unit tests run it directly.
 */
final class BackupNames {
    static final String KEY = "backupFileName";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.ROOT);
    /** Names this phone (suggest) and FluidMessages Web give dated backups. Only these are ever deleted by retention. */
    static final Pattern DATED = Pattern.compile(
        "FluidMessages_\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}-\\d{2}(?:-\\d{1,6})?_[0-9a-f]{8}\\.fmb");
    static final int DEFAULT_KEEP = 10;
    static final int[] KEEP_CHOICES = {3, 5, 10, 20, 50, 0};

    private BackupNames() {}

    static String fixed(SharedPreferences prefs) {
        try { return normalize(prefs.getString(KEY, "")); }
        catch (IllegalArgumentException ignored) { return ""; }
    }

    static String normalize(String input) {
        String base = input.trim();
        if (base.isEmpty()) return "";
        if (base.toLowerCase(Locale.ROOT).endsWith(".fmb")) base = base.substring(0, base.length() - 4).trim();
        if (!base.matches("[A-Za-z0-9][A-Za-z0-9 _.()-]{0,79}") || base.endsWith(".")) {
            throw new IllegalArgumentException("Use 1–80 letters, numbers, spaces, dots, dashes or parentheses.");
        }
        return base + ".fmb";
    }

    static String suggest(SharedPreferences prefs) {
        String name = fixed(prefs);
        return name.isEmpty() ? "FluidMessages_" + DATE.format(LocalDateTime.now()) + "_" +
            UUID.randomUUID().toString().substring(0, 8) + ".fmb" : name;
    }

    // Keep the last N

    record Stored(String name, long modified) {}

    static String keepLabel(int keep) {
        return keep <= 0 ? "Keep every backup" : keep == 1 ? "Keep the newest backup" : "Keep the last " + keep + " backups";
    }

    static int keep(SharedPreferences prefs, String key) { return Math.max(0, prefs.getInt(key, DEFAULT_KEEP)); }

    /**
     * Dated backups to delete so the newest [keep] stay, newest by modification time and then by name (the order
     * restore uses). 0 keeps everything; fixed names and other files are never chosen.
     */
    static List<String> prune(Collection<Stored> files, int keep) {
        var dated = new ArrayList<Stored>();
        if (keep <= 0) return List.of();
        for (var file : files) if (file.name() != null && DATED.matcher(file.name()).matches()) dated.add(file);
        dated.sort(Comparator.comparingLong(Stored::modified).thenComparing(Stored::name).reversed());
        var doomed = new ArrayList<String>();
        for (int i = keep; i < dated.size(); i++) doomed.add(dated.get(i).name());
        return doomed;
    }

    // Before restoring

    static final int MAX_BYTES = 64 * 1024 * 1024 + 64;
    static final String DAMAGED = "This file is damaged or isn't a FluidMessages backup";
    static final String NEWER = "This backup was made by a newer FluidMessages. Update the app, then try again";

    /**
     * Checks a downloaded backup's first bytes (44 or more) and size before it's opened: "FMB1", or "FMB2" with a known
     * version, compression, encryption and key derivation, and costs a crafted file can't use to exhaust memory. The
     * full integrity check is the decryption or hash when it's read.
     */
    static void check(byte[] head, long size) throws IOException {
        if (size < 5 || size > MAX_BYTES) throw new IOException("This backup is empty or larger than 64 MiB");
        if (head.length < 5) throw new IOException(DAMAGED);
        if (head[0] != 'F' || head[1] != 'M' || head[2] != 'B') throw new IOException(DAMAGED);
        if (head[3] == '1') {
            if (head[4] != 0 && size < 5 + 16 + 12 + 16) throw new IOException(DAMAGED);
            return;
        }
        if (head[3] != '2') throw new IOException(head[3] >= '0' && head[3] <= '9' ? NEWER : DAMAGED);
        if (head.length < 16 || size < 16 + 32) throw new IOException(DAMAGED);
        int version = head[4] & 0xff, compression = head[5] & 0xff, encryption = head[6] & 0xff, kdf = head[7] & 0xff;
        long memory = ((head[8] & 0xffL) << 24) | ((head[9] & 0xffL) << 16) | ((head[10] & 0xffL) << 8) | (head[11] & 0xffL);
        int time = head[12] & 0xff, lanes = head[13] & 0xff;
        if (version != 2 || compression < 1 || compression > 2 || encryption > 1 || kdf > 2) throw new IOException(NEWER);
        if (head[14] != 0 || head[15] != 0) throw new IOException(DAMAGED);
        if (encryption == 0) {
            if (kdf != 0 || memory != 0 || time != 0 || lanes != 0) throw new IOException(DAMAGED);
        } else {
            if (size < 44 + 16 || kdf == 0) throw new IOException(DAMAGED);
            if (kdf == 1 && (memory < 1 || memory > 10_000_000 || time != 0 || lanes != 0)) throw new IOException(DAMAGED);
            if (kdf == 2 && (lanes < 1 || lanes > 8 || time < 1 || time > 20 || memory < 8L * lanes || memory > 1024 * 1024)) {
                throw new IOException(DAMAGED);
            }
        }
    }

    static void check(java.io.File file) throws IOException {
        try (var in = new java.io.FileInputStream(file)) { check(in.readNBytes(64), file.length()); }
    }

    // Android job ids
    //
    //   61 Outbox · 200 and 210 sync · 201 this phone's folder schedule
    //   202–204 OneDrive, Google Drive, S3 through FluidMessages Web (the original three; unchanged so their schedules
    //           keep running) · 205–207 the same providers' phone folder schedules
    //   6000–6999 any other FluidMessages Web destination, one slot each, kept in "cloudBackupJobs"
    //   7000–7999 file servers, one slot each, kept in the server's "job" (they used 400 + hash % 5000, which two
    //             servers could share; FileServers.migrateJobs moves them, schedule and all)

    static final String[] LEGACY_CLOUD = {"onedrive", "drive", "s3"};
    static final int CLOUD_FROM = 6000, CLOUD_TO = 6999, SERVER_FROM = 7000, SERVER_TO = 7999;

    static int legacyCloudJob(String target) {
        for (int i = 0; i < LEGACY_CLOUD.length; i++) if (LEGACY_CLOUD[i].equals(target)) return 202 + i;
        return -1;
    }

    static int legacyServerJob(String id) { return 400 + Math.floorMod(id.hashCode(), 5000); }

    /** A file server's job: its saved slot when it has a valid one, else the old hashed id (until it's migrated). */
    static int serverJob(int saved, String id) {
        return saved >= SERVER_FROM && saved <= SERVER_TO ? saved : legacyServerJob(id);
    }

    /**
     * The file-server migration: [ids] in order with their [saved] slots (-1 for none). Servers with a valid slot of
     * their own keep it; the rest (no slot, an invalid one, or one another server already holds) get the lowest free.
     */
    static Map<String, Integer> planServerJobs(List<String> ids, List<Integer> saved) {
        var kept = new LinkedHashMap<String, Integer>();
        var pending = new ArrayList<String>();
        for (int i = 0; i < ids.size(); i++) {
            int job = saved.get(i);
            if (job >= SERVER_FROM && job <= SERVER_TO && !kept.containsValue(job) && !kept.containsKey(ids.get(i))) kept.put(ids.get(i), job);
            else pending.add(ids.get(i));
        }
        return assign(pending, kept, SERVER_FROM, SERVER_TO);
    }

    /** The lowest id from [from] to [to] that isn't [used]; -1 when the range is full. */
    static int free(Collection<Integer> used, int from, int to) {
        var taken = new HashSet<>(used);
        for (int id = from; id <= to; id++) if (!taken.contains(id)) return id;
        return -1;
    }

    /** Gives each id in [ids] without a slot in [assigned] the lowest free one; returns only the new assignments. */
    static Map<String, Integer> assign(List<String> ids, Map<String, Integer> assigned, int from, int to) {
        var used = new HashSet<>(assigned.values());
        var added = new LinkedHashMap<String, Integer>();
        for (String id : ids) {
            if (assigned.containsKey(id) || added.containsKey(id)) continue;
            int slot = free(used, from, to);
            if (slot < 0) break;
            used.add(slot);
            added.put(id, slot);
        }
        return added;
    }
}
