package org.fluidmessages;

import android.content.Context;
import java.nio.charset.StandardCharsets;
import org.unifiedpush.android.connector.MessagingReceiver;
import org.unifiedpush.android.connector.UnifiedPush;

/**
 * Telegram's notifications without Google: when a UnifiedPush app (a "distributor", such as one that keeps its own
 * connection to a push server you pick) is installed, FluidMessages registers with it, and the phone's Telegram tells
 * Telegram to push to that address (TDLib's registerDevice with a simple push token). A push wakes the phone's Telegram
 * for a minute (DirectProtocols.pushed), which fetches the new messages and notifies as usual. Nothing goes through
 * Google's services. Without a UnifiedPush app, Telegram arrives while FluidMessages is open, or always with Stay
 * connected, like XMPP.
 *
 * The push itself carries no message text: TDLib reads it and asks Telegram, through Tor when that's on.
 */
public final class TelegramPush extends MessagingReceiver {
    static final String INSTANCE = "telegram";
    /** The address the UnifiedPush app gave, and the one Telegram was last told (DirectTelegram.registerPush). */
    static final String ENDPOINT = "telegram.push.endpoint", REGISTERED = "telegram.push.registered";

    static String endpoint(Context context) { return DirectProtocols.prefs(context).getString(ENDPOINT, ""); }

    /** The UnifiedPush app in use, or "" when there's none (for the Telegram account's Notifications line). */
    static String distributor(Context context) {
        try {
            var installed = UnifiedPush.getDistributors(context, UnifiedPush.getDEFAULT_FEATURES());
            String picked = TelegramRules.distributor(UnifiedPush.getSavedDistributor(context), installed);
            return picked == null ? "" : picked;
        } catch (RuntimeException error) { return ""; }
    }

    /** The distributor app's name, for the account page. */
    static String distributorName(Context context) {
        String id = distributor(context);
        if (id.isEmpty()) return "";
        try {
            var info = context.getPackageManager().getApplicationInfo(id, 0);
            return String.valueOf(context.getPackageManager().getApplicationLabel(info));
        } catch (Exception missing) { return id; }
    }

    /** Registers while Telegram is connected from this phone and a UnifiedPush app is installed; unregisters otherwise. */
    static void sync(Context context) {
        var app = context.getApplicationContext();
        try {
            boolean wanted = DirectProtocols.on(DirectProtocols.prefs(app), MessageProtocol.TELEGRAM);
            String picked = wanted ? distributor(app) : "";
            if (!picked.isEmpty()) {
                if (!picked.equals(UnifiedPush.getSavedDistributor(app))) UnifiedPush.saveDistributor(app, picked);
                UnifiedPush.registerApp(app, INSTANCE, UnifiedPush.getDEFAULT_FEATURES(), "Telegram messages");
            } else if (!endpoint(app).isEmpty()) {
                UnifiedPush.unregisterApp(app, INSTANCE);
                DirectProtocols.prefs(app).edit().remove(ENDPOINT).remove(REGISTERED).apply();
            }
        } catch (RuntimeException ignored) {}
    }

    @Override public void onNewEndpoint(Context context, String endpoint, String instance) {
        if (!INSTANCE.equals(instance) || endpoint == null || !endpoint.startsWith("https://")) return;
        DirectProtocols.prefs(context).edit().putString(ENDPOINT, endpoint).apply();
        var telegram = DirectProtocols.telegram();
        if (telegram != null) new Thread(telegram::registerPush, "fluid-telegram-push").start();
    }

    @Override public void onRegistrationFailed(Context context, String instance) {
        if (INSTANCE.equals(instance)) DirectProtocols.prefs(context).edit().remove(ENDPOINT).apply();
    }

    @Override public void onUnregistered(Context context, String instance) {
        if (INSTANCE.equals(instance)) DirectProtocols.prefs(context).edit().remove(ENDPOINT).remove(REGISTERED).apply();
    }

    @Override public void onMessage(Context context, byte[] message, String instance) {
        if (!INSTANCE.equals(instance) || message == null || message.length == 0 || message.length > 65536) return;
        DirectProtocols.pushed(context, new String(message, StandardCharsets.UTF_8));
    }
}
