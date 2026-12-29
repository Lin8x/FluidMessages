package org.fluidmessages;

import android.content.Context;
import android.content.SharedPreferences;
import android.telephony.PhoneNumberUtils;
import android.telephony.TelephonyManager;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One phone number, one conversation: "954 555 0100", "(954) 555-0100", and "+1 954 555 0100" are the same person, so
 * they share a key, the international form (+19545550100) for this phone's country. Carriers write the sender of a
 * text and of a picture message differently, which used to split a chat in two and make pictures seem not to arrive.
 * Short codes (72975), business names, email senders, and group threads keep their own form.
 */
final class PhoneKeys {
    private static final Map<String, String> cache = new ConcurrentHashMap<>();
    private static final String MIGRATED = "phoneKeys.v1";

    private PhoneKeys() {}

    /** The key for [address]: its international form when it's a phone number, else [address] unchanged. */
    static String canonical(Context context, String address) {
        if (address == null || !SmsStore.validRecipient(address)) return address;
        if (address.indexOf('*') >= 0 || address.indexOf('#') >= 0) return address;
        String digits = address.replaceAll("[^0-9]", "");
        if (digits.length() < 7) return address;  // short codes and service numbers
        return cache.computeIfAbsent(address, raw -> {
            String e164 = PhoneNumberUtils.formatNumberToE164(raw, country(context));
            return e164 != null ? e164 : PhoneNumberUtils.normalizeNumber(raw);
        });
    }

    /** Whether [address] is in the list under [key] (blocked, archived, pinned), however either one is written. */
    static boolean listed(Context context, Set<String> list, String address) {
        return list.contains(address) || list.contains(canonical(context, address));
    }

    private static String country(Context context) {
        var telephony = context.getSystemService(TelephonyManager.class);
        String country = telephony == null ? "" : telephony.getNetworkCountryIso();
        if ((country == null || country.isBlank()) && telephony != null) country = telephony.getSimCountryIso();
        if (country == null || country.isBlank()) country = Locale.getDefault().getCountry();
        return country.toUpperCase(Locale.ROOT);
    }

    /**
     * Once: chats pinned, archived, or blocked, their profiles (nicknames, colors), and their chosen service are saved
     * under the new keys too, so nothing set on a number is lost now that its forms share one chat.
     */
    static void migrate(Context context, SharedPreferences prefs) {
        if (prefs.getBoolean(MIGRATED, false)) return;
        var edit = prefs.edit();
        for (String list : new String[]{"pinned", "archived", "blocked"}) {
            Set<String> values = MainActivity.addressList(prefs, list);
            Set<String> keyed = new LinkedHashSet<>(values);
            for (String value : values) keyed.add(canonical(context, value));
            if (keyed.size() != values.size()) edit.putString(list, new JSONArray(new ArrayList<>(keyed)).toString());
        }
        try {
            JSONObject profiles = new JSONObject(prefs.getString("chatProfiles", "{}"));
            JSONObject keyed = new JSONObject(profiles.toString());
            for (Iterator<String> it = profiles.keys(); it.hasNext(); ) {
                String address = it.next();
                String key = canonical(context, address);
                if (!key.equals(address) && !keyed.has(key)) keyed.put(key, profiles.get(address));
            }
            if (keyed.length() != profiles.length()) edit.putString("chatProfiles", keyed.toString());
        } catch (Exception ignored) {}
        for (var entry : prefs.getAll().entrySet()) {
            if (!entry.getKey().startsWith("protocolRoute.") || !(entry.getValue() instanceof String value)) continue;
            String address = entry.getKey().substring("protocolRoute.".length());
            String key = canonical(context, address);
            if (!key.equals(address) && !prefs.contains("protocolRoute." + key)) edit.putString("protocolRoute." + key, value);
        }
        edit.putBoolean(MIGRATED, true).apply();
    }
}
