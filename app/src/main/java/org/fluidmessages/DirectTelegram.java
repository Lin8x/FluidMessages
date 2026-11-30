package org.fluidmessages;

import android.content.Context;
import android.util.Base64;
import java.io.File;
import java.io.IOException;
import java.net.Proxy;
import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.drinkless.tdlib.Client;
import org.drinkless.tdlib.TdApi;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Telegram from the phone itself, on TDLib (Telegram's own client library): cloud chats, groups, and channels, and
 * Secret Chats, which are end-to-end encrypted and exist only on this phone. Modeled on DirectXmpp: it keeps an open
 * connection while FluidMessages is open, or always with "Stay connected"; with a UnifiedPush app installed, Telegram's
 * pushes wake it for a minute instead (TelegramPush).
 *
 * TDLib's database lives in the app's no-backup storage (getNoBackupFilesDir()/telegram/&lt;name&gt;), encrypted by TDLib
 * with a random 32-byte key. The key and the folder's name are in the account, which DirectProtocols seals with the
 * Android Keystore like every other account on this phone. Its logs are off, so no message, name, or number is logged.
 *
 * Chats are stored like other phone connections: links in directRoutes (targets user:, chat:, channel:, and secret:,
 * TelegramRules) and messages in ProtocolStore, with "telegram_id" for replies, reads, and deletes. Secret Chat
 * messages carry "secret" and never leave the phone: not to FluidMessages Web, not into backups, not into sync.
 *
 * With Connect through Tor on, TDLib goes through Tor's SOCKS port (TorRoute), and waits for Tor instead of going direct.
 */
final class DirectTelegram implements DirectProtocols.DirectClient {
    /** The pseudo host Tor's per-connection choices use for Telegram, which has no server name of its own to set. */
    static final String HOST = "telegram.org";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static volatile long awakeUntil;

    private final String signature;
    private volatile boolean stopped, manual, ready;
    private final Object wake = new Object();
    private Context context;
    private JSONObject account;
    private volatile Session session;
    private volatile List<TdApi.Function<?>> startRoute = List.of();
    private final Map<Long, TdApi.Chat> chats = new ConcurrentHashMap<>();
    private final Map<Long, TdApi.User> users = new ConcurrentHashMap<>();
    private final Map<Integer, TdApi.SecretChat> secrets = new ConcurrentHashMap<>();
    private final Map<Long, CompletableFuture<TdApi.Message>> sending = new ConcurrentHashMap<>();
    /** Results that came before send() started waiting for them: the sent message, or its TelegramError. */
    private final Map<Long, Object> finished = new ConcurrentHashMap<>();
    private final Map<Long, File> uploads = new ConcurrentHashMap<>();
    private final java.util.Set<String> pushes = ConcurrentHashMap.newKeySet();

    DirectTelegram(String signature) { this.signature = signature; }

    @Override public String toString() { return signature; }
    @Override public boolean persistent() { return true; }

    // TDLib itself

    private static volatile Boolean available;

    /** Whether TDLib loads on this phone (it's built for arm64-v8a, armeabi-v7a, and x86_64). */
    static boolean available() {
        if (available == null) {
            synchronized (DirectTelegram.class) {
                if (available == null) {
                    try {
                        Client.execute(new TdApi.SetLogVerbosityLevel(0));
                        Client.execute(new TdApi.SetLogStream(new TdApi.LogStreamEmpty()));
                        available = true;
                    } catch (Throwable error) {
                        available = false;
                    }
                }
            }
        }
        return available;
    }

    static final String UNAVAILABLE = "Telegram from this phone needs a newer processor type. Use FluidMessages Web for Telegram.";

    /** A TDLib error, in plain words for the screen. */
    static final class TelegramError extends Exception {
        final int code;
        final String raw;
        TelegramError(int code, String raw) { super(TelegramRules.plainError(code, raw)); this.code = code; this.raw = raw == null ? "" : raw; }
    }

    /** One TDLib client: requests that wait for their answer, and updates handled in order off TDLib's own thread. */
    static final class Session {
        private final Client client;
        private final ExecutorService updates = Executors.newSingleThreadExecutor(run -> new Thread(run, "fluid-telegram"));
        private final java.util.concurrent.CountDownLatch made = new java.util.concurrent.CountDownLatch(1);
        final CompletableFuture<Void> closed = new CompletableFuture<>();

        /** [handler] gets this session with each update, so it can answer before the caller has stored it anywhere. */
        Session(java.util.function.BiConsumer<Session, TdApi.Object> handler) {
            if (!available()) throw new IllegalStateException(UNAVAILABLE);
            client = Client.create(object -> {
                if (object instanceof TdApi.UpdateAuthorizationState state && state.authorizationState instanceof TdApi.AuthorizationStateClosed) {
                    closed.complete(null);
                }
                try {
                    updates.execute(() -> {
                        try { made.await(); handler.accept(this, object); } catch (Throwable ignored) {}
                    });
                } catch (java.util.concurrent.RejectedExecutionException ignored) {}
            }, error -> {}, error -> {});
            made.countDown();
        }

        TdApi.Object call(TdApi.Function<?> function, long millis) throws Exception {
            var future = new CompletableFuture<TdApi.Object>();
            client.send(function, future::complete, future::completeExceptionally);
            TdApi.Object result;
            try { result = future.get(millis, TimeUnit.MILLISECONDS); }
            catch (java.util.concurrent.TimeoutException late) { throw new IOException("Telegram didn’t answer in time"); }
            if (result instanceof TdApi.Error error) throw new TelegramError(error.code, error.message);
            return result;
        }

        void send(TdApi.Function<?> function) { client.send(function, result -> {}, error -> {}); }

        /** Closes TDLib and waits for it to let go of its database. */
        void close(long millis) {
            send(new TdApi.Close());
            try { closed.get(millis, TimeUnit.MILLISECONDS); } catch (Exception ignored) {}
            updates.shutdown();
        }
    }

    static File folder(Context context, String name) {
        return new File(new File(context.getNoBackupFilesDir(), "telegram"), name);
    }

    /** TDLib's settings for an account: its own database and key, and the API ID and hash (FluidMessages' placeholder). */
    static TdApi.SetTdlibParameters parameters(Context context, JSONObject account) {
        var dir = folder(context, account.optString("database"));
        int apiId = TelegramRules.PLACEHOLDER_API_ID;
        try { if (!account.optString("api_id").isEmpty()) apiId = Integer.parseInt(account.optString("api_id")); } catch (NumberFormatException ignored) {}
        String apiHash = account.optString("api_hash").isEmpty() ? TelegramRules.PLACEHOLDER_API_HASH : account.optString("api_hash");
        // A plain device name, the same for every phone, so Telegram's device list doesn't name this phone's model.
        return new TdApi.SetTdlibParameters(false, new File(dir, "db").getAbsolutePath(), new File(dir, "files").getAbsolutePath(),
            Base64.decode(account.optString("database_key"), Base64.NO_WRAP), true, true, true, true, apiId, apiHash,
            Locale.getDefault().getLanguage().isEmpty() ? "en" : Locale.getDefault().getLanguage(), "Android phone", "Android",
            "FluidMessages " + BuildConfig.VERSION_NAME);
    }

    /**
     * Tor's SOCKS proxy when Connect through Tor is on (or chosen for Telegram), else no proxy. Throws with TorRoute's
     * words while Tor isn't ready, so Telegram waits instead of connecting directly.
     *
     * Sent before TDLib's parameters, these wait inside TDLib and run first when it starts (Td.cpp keeps them as
     * "preauthentication requests"): the network is off while the proxy is set, so nothing connects around Tor.
     */
    static List<TdApi.Function<?>> route(Context context) throws IOException {
        TorRoute.remember(context);
        Proxy proxy = TorRoute.proxy(TorRoute.Use.CHAT, HOST);
        TdApi.Function<?> choice = proxy == Proxy.NO_PROXY ? new TdApi.DisableProxy()
            : new TdApi.AddProxy(new TdApi.Proxy(TorRoute.HOST, TorRoute.socksPort(), new TdApi.ProxyTypeSocks5("", "")), true, "Tor");
        return List.of(new TdApi.SetNetworkType(new TdApi.NetworkTypeNone()), choice, new TdApi.SetNetworkType(new TdApi.NetworkTypeOther()));
    }

    static void apply(Session session, List<TdApi.Function<?>> route) {
        for (var request : route) session.send(request);
    }

    // Connection

    @Override public void start(Context context, JSONObject account) {
        this.context = context;
        this.account = account;
        new Thread(this::connect, "fluid-direct-telegram").start();
    }

    private boolean autoReconnect() { return DirectProtocols.autoReconnect(DirectProtocols.prefs(context), MessageProtocol.TELEGRAM); }

    private void status(String state, String error) {
        try {
            DirectProtocols.saveStatus(context, MessageProtocol.TELEGRAM, new JSONObject().put("state", state)
                .put("network", "Telegram").put("error", error == null ? "" : error)
                .put("manual", !autoReconnect() && !state.equals("connected") && !state.equals("connecting")));
        } catch (Exception ignored) {}
    }

    private boolean pause(long millis) {
        synchronized (wake) {
            try { if (!manual && !stopped) wake.wait(millis); } catch (InterruptedException interrupted) { return false; }
            manual = false;
        }
        return !stopped;
    }

    private void connect() {
        if (!available()) { status("disconnected", UNAVAILABLE); return; }
        // Reconnect automatically off (and no push to answer): connect only once you tap Reconnect.
        if (!autoReconnect() && !awake()) {
            status("disconnected", "");
            synchronized (wake) {
                while (!manual && !stopped) { try { wake.wait(); } catch (InterruptedException interrupted) { return; } }
                manual = false;
            }
        }
        long delay = 5_000;
        while (!stopped) {
            status("connecting", "");
            Session opened = null;
            try {
                // Tor's route goes in right before the parameters (authorization below).
                startRoute = route(context);
                opened = new Session(this::update);
                session = opened;
                return;  // TDLib reconnects by itself from here; updates say how it's going.
            } catch (Exception error) {
                if (opened != null) opened.close(5_000);
                session = null;
                if (stopped) return;
                status(autoReconnect() ? "reconnecting" : "disconnected", error.getMessage());
                if (!pause(delay)) return;
                delay = Math.min(delay * 2, 300_000);
            }
        }
    }

    @Override public void reconnectNow() {
        var current = session;
        if (current != null) {
            // A new Tor port, or the network changed: apply the route again and let TDLib try at once.
            new Thread(() -> {
                try { apply(current, route(context)); }
                catch (Exception error) { status("reconnecting", error.getMessage()); }
            }, "fluid-telegram-reconnect").start();
        }
        synchronized (wake) { manual = true; wake.notifyAll(); }
    }

    @Override public void stop() {
        stopped = true;
        synchronized (wake) { wake.notifyAll(); }
        var current = session;
        session = null;
        if (current != null) new Thread(() -> current.close(15_000), "fluid-telegram-close").start();
    }

    /** Stops and waits for TDLib to let go of its database (before signing out, which opens it again). */
    void stopAndWait() {
        stopped = true;
        synchronized (wake) { wake.notifyAll(); }
        var current = session;
        session = null;
        if (current != null) current.close(15_000);
    }

    /** Pushed: the client runs for a minute even with FluidMessages closed (DirectProtocols.restart asks). */
    static boolean awake() { return System.currentTimeMillis() < awakeUntil; }

    static void wake(long millis) { awakeUntil = System.currentTimeMillis() + millis; }

    /** A push from Telegram through UnifiedPush: TDLib reads it and fetches what's new. */
    void push(String payload) {
        var current = session;
        if (current == null || payload == null || payload.isEmpty()) { if (payload != null) pushes.add(payload); return; }
        current.send(new TdApi.ProcessPushNotification(payload));
    }

    /** The UnifiedPush address changed (or is new): tell Telegram where to push. */
    void registerPush() {
        var current = session;
        String endpoint = TelegramPush.endpoint(context);
        if (current == null || !ready || endpoint.isEmpty()) return;
        try {
            current.call(new TdApi.RegisterDevice(new TdApi.DeviceTokenSimplePush(endpoint), new long[0]), 30_000);
            DirectProtocols.prefs(context).edit().putString(TelegramPush.REGISTERED, endpoint).apply();
        } catch (Exception ignored) {}
    }

    // Updates

    private void update(Session from, TdApi.Object object) {
        if (session == null && !stopped) session = from;
        if (from != session && !(object instanceof TdApi.UpdateAuthorizationState)) return;
        if (object instanceof TdApi.UpdateAuthorizationState state) authorization(from, state.authorizationState);
        else if (object instanceof TdApi.UpdateConnectionState state) {
            if (!ready) return;
            if (state.state instanceof TdApi.ConnectionStateReady) status("connected", "");
            else if (state.state instanceof TdApi.ConnectionStateWaitingForNetwork) status("reconnecting", "Waiting for the network");
            else status("connecting", "");
        } else if (object instanceof TdApi.UpdateUser user) users.put(user.user.id, user.user);
        else if (object instanceof TdApi.UpdateSecretChat secret) secretChanged(secret.secretChat);
        else if (object instanceof TdApi.UpdateNewChat chat) {
            chats.put(chat.chat.id, chat.chat);
            // Chats from your main list (the first load), and every Secret Chat, appear in the inbox.
            if (chat.chat.type instanceof TdApi.ChatTypeSecret || inMain(chat.chat.positions)) {
                var route = link(chat.chat);
                if (route != null && chat.chat.lastMessage != null) accept(chat.chat.lastMessage, false);
            }
        } else if (object instanceof TdApi.UpdateChatPosition moved) {
            // A chat loaded by LoadChats after it was first seen: now it's in your main list.
            var chat = chats.get(moved.chatId);
            if (chat != null && moved.position.list instanceof TdApi.ChatListMain && moved.position.order != 0
                    && DirectProtocols.routeForTarget(context, MessageProtocol.TELEGRAM, target(chat.type)) == null) {
                if (link(chat) != null && chat.lastMessage != null) accept(chat.lastMessage, false);
            }
        } else if (object instanceof TdApi.UpdateChatLastMessage last) {
            var chat = chats.get(last.chatId);
            if (chat != null) chat.lastMessage = last.lastMessage;
            // A chat already in the inbox shows its newest message even before it's opened (TDLib often sends it here).
            if (chat != null && last.lastMessage != null && last.lastMessage.sendingState == null
                    && DirectProtocols.routeForTarget(context, MessageProtocol.TELEGRAM, target(chat.type)) != null) accept(last.lastMessage, false);
        } else if (object instanceof TdApi.UpdateChatTitle title) {
            var chat = chats.get(title.chatId);
            if (chat != null) chat.title = title.title;
        } else if (object instanceof TdApi.UpdateChatReadInbox read) {
            var chat = chats.get(read.chatId);
            if (chat != null) chat.lastReadInboxMessageId = read.lastReadInboxMessageId;
            markRead(read.chatId, read.lastReadInboxMessageId);
        } else if (object instanceof TdApi.UpdateNewMessage message) {
            // Your own message on its way out: it's already in the chat, and its result comes below.
            if (message.message.sendingState == null) accept(message.message, true);
        } else if (object instanceof TdApi.UpdateMessageSendSucceeded sent) {
            var waiting = sending.remove(sent.oldMessageId);
            if (waiting != null) waiting.complete(sent.message);
            else finished.put(sent.oldMessageId, sent.message);
            sentLater(sent.message.chatId, sent.oldMessageId, String.valueOf(sent.message.id), "Sent");
            forgetUpload(sent.oldMessageId);
        } else if (object instanceof TdApi.UpdateMessageSendFailed failed) {
            var waiting = sending.remove(failed.oldMessageId);
            var error = new TelegramError(failed.error.code, failed.error.message);
            if (waiting != null) waiting.completeExceptionally(error);
            else finished.put(failed.oldMessageId, error);
            sentLater(failed.message.chatId, failed.oldMessageId, String.valueOf(failed.oldMessageId), "Couldn’t send · " + error.getMessage());
            forgetUpload(failed.oldMessageId);
        } else if (object instanceof TdApi.UpdateDeleteMessages deleted) {
            if (deleted.isPermanent && !deleted.fromCache) removed(deleted.chatId, deleted.messageIds);
        } else if (object instanceof TdApi.UpdateMessageContent edited) editedText(edited.chatId, edited.messageId, edited.newContent);
    }

    private void authorization(Session current, TdApi.AuthorizationState state) {
        if (state instanceof TdApi.AuthorizationStateWaitTdlibParameters) {
            apply(current, startRoute);
            current.send(parameters(context, account));
        }
        else if (state instanceof TdApi.AuthorizationStateReady) {
            if (current != session) return;
            ready = true;
            status("connected", "");
            for (String payload : pushes) current.send(new TdApi.ProcessPushNotification(payload));
            pushes.clear();
            // The most recent 50 chats in your main list; more show up as messages arrive.
            current.send(new TdApi.LoadChats(new TdApi.ChatListMain(), 50));
            new Thread(() -> {
                if (!TelegramPush.endpoint(context).equals(DirectProtocols.prefs(context).getString(TelegramPush.REGISTERED, ""))) registerPush();
            }, "fluid-telegram-push").start();
        } else if (state instanceof TdApi.AuthorizationStateClosed) {
            if (current != session) return;
            ready = false;
            if (!stopped) status("disconnected", "Telegram closed the connection. Tap Reconnect.");
        } else if (state instanceof TdApi.AuthorizationStateLoggingOut || state instanceof TdApi.AuthorizationStateClosing) {
            if (current == session) ready = false;
        } else {
            // Signed out elsewhere (Telegram → Settings → Devices), or the session ended: sign in again.
            if (current != session) return;
            ready = false;
            status("disconnected", "Telegram signed this phone out. Sign in again in Settings → Accounts → Telegram.");
            current.send(new TdApi.Close());
        }
    }

    private static boolean inMain(TdApi.ChatPosition[] positions) {
        if (positions == null) return false;
        for (var position : positions) if (position.list instanceof TdApi.ChatListMain && position.order != 0) return true;
        return false;
    }

    // Chats

    static String target(TdApi.ChatType type) {
        if (type instanceof TdApi.ChatTypePrivate person) return TelegramRules.user(person.userId);
        if (type instanceof TdApi.ChatTypeBasicGroup group) return TelegramRules.basicGroup(group.basicGroupId);
        if (type instanceof TdApi.ChatTypeSupergroup group) return TelegramRules.supergroup(group.supergroupId);
        if (type instanceof TdApi.ChatTypeSecret secret) return TelegramRules.secretChat(secret.secretChatId);
        return "";
    }

    private TdApi.Chat chat(long chatId) {
        var known = chats.get(chatId);
        if (known != null) return known;
        var current = session;
        if (current == null) return null;
        try {
            var loaded = (TdApi.Chat) current.call(new TdApi.GetChat(chatId), 15_000);
            chats.put(chatId, loaded);
            return loaded;
        } catch (Exception error) { return null; }
    }

    /** The chat's link, made the first time it's seen. A chat FluidMessages Web had keeps its conversation and history. */
    private JSONObject link(TdApi.Chat chat) {
        String target = target(chat.type);
        if (target.isEmpty()) return null;
        try {
            var existing = DirectProtocols.routeForTarget(context, MessageProtocol.TELEGRAM, target);
            if (existing != null) return existing;
            boolean secret = TelegramRules.secret(target);
            String title = secret ? TelegramRules.secretTitle(chat.title) : chat.title.isBlank() ? "Telegram" : chat.title;
            var extra = new JSONObject();
            if (secret) extra.put("secret", true);
            String web = secret ? null : GatewayClient.routeForTarget(DirectProtocols.prefs(context), MessageProtocol.TELEGRAM, target);
            var route = DirectProtocols.linkQuietly(context, MessageProtocol.TELEGRAM, target, title, TelegramRules.group(target), extra, web);
            if (secret) notice(route, TelegramRules.SECRET_NOTICE, "start");
            return route;
        } catch (Exception error) { return null; }
    }

    private void secretChanged(TdApi.SecretChat secret) {
        var before = secrets.put(secret.id, secret);
        var route = DirectProtocols.routeForTarget(context, MessageProtocol.TELEGRAM, TelegramRules.secretChat(secret.id));
        if (route == null) return;
        boolean wasPending = before == null || before.state instanceof TdApi.SecretChatStatePending;
        if (secret.state instanceof TdApi.SecretChatStatePending && before == null && secret.isOutbound) notice(route, TelegramRules.SECRET_WAITING, "pending");
        if (secret.state instanceof TdApi.SecretChatStateClosed) notice(route, TelegramRules.SECRET_CLOSED, "closed");
        if (secret.state instanceof TdApi.SecretChatStateReady && wasPending && before != null) {
            notice(route, "They opened the Secret Chat. Messages now go end to end.", "ready");
        }
    }

    /** A line in a chat about the chat itself, added once per [kind]. */
    private void notice(JSONObject route, String text, String kind) {
        try {
            String id = "telegram-note-" + Integer.toHexString((route.getString("target") + ":" + kind).hashCode());
            var store = ProtocolStore.get(context);
            if (store.find(id) != null) return;
            var record = DirectProtocols.record(route, id, text, false, System.currentTimeMillis(), "").put("event", true).put("read", 1);
            if (route.optBoolean("secret")) record.put("secret", true);
            store.put(record);
            MmsTransport.changed(context);
        } catch (Exception ignored) {}
    }

    private String name(TdApi.MessageSender sender) {
        if (sender instanceof TdApi.MessageSenderUser user) {
            var known = users.get(user.userId);
            if (known == null) {
                var current = session;
                try { if (current != null) { known = (TdApi.User) current.call(new TdApi.GetUser(user.userId), 10_000); users.put(known.id, known); } }
                catch (Exception ignored) {}
            }
            if (known == null) return "Someone";
            String full = (known.firstName + " " + known.lastName).trim();
            if (!full.isEmpty()) return full;
            if (known.usernames != null && known.usernames.activeUsernames.length > 0) return "@" + known.usernames.activeUsernames[0];
            return "Someone";
        }
        if (sender instanceof TdApi.MessageSenderChat from) {
            var chat = chats.get(from.chatId);
            return chat == null ? "A channel" : chat.title;
        }
        return "";
    }

    // Messages

    private void accept(TdApi.Message message, boolean notify) {
        var chat = chat(message.chatId);
        if (chat == null) return;
        var route = link(chat);
        if (route == null) return;
        try {
            String address = route.getString("address");
            String messageId = String.valueOf(message.id);
            if (DirectProtocols.findBy(context, address, "telegram_id", messageId) != null) return;
            String target = route.getString("target");
            boolean outgoing = message.isOutgoing;
            String author = outgoing || !TelegramRules.group(target) ? "" : name(message.senderId);
            String id = TelegramRules.recordId(target, message.id);
            String body = text(message.content);
            JSONObject replyTo = null;
            if (message.replyTo instanceof TdApi.MessageReplyToMessage reply && (reply.chatId == 0 || reply.chatId == message.chatId)) {
                replyTo = DirectProtocols.findBy(context, address, "telegram_id", String.valueOf(reply.messageId));
            }
            if (replyTo != null) body = "Reply to “" + MessageInteractionsKt.messageExcerpt(replyTo.optString("body"), 240) + "”\n\n" + body;
            var record = DirectProtocols.record(route, id, body, outgoing, message.date * 1000L, author).put("telegram_id", messageId);
            if (replyTo != null) record.put("reply_target", replyTo.getString("id"));
            if (route.optBoolean("secret")) record.put("secret", true);
            if (!outgoing && message.id <= chat.lastReadInboxMessageId) record.put("read", 1);
            // Secret Chats' self-destruct timers, and auto-delete in any chat: gone here at the same time.
            double left = message.selfDestructIn > 0 ? message.selfDestructIn : message.autoDeleteIn;
            if (left > 0) record.put("expires", System.currentTimeMillis() + (long) (left * 1000));
            if (SyncPolicy.autoDownload(context)) download(record, message.content);
            if (notify && record.optInt("read") == 0) DirectProtocols.incoming(context, record);
            else {
                ProtocolStore.get(context).put(record);
                MmsTransport.changed(context);
            }
        } catch (Exception ignored) {}
    }

    private static String caption(TdApi.FormattedText text) { return text == null ? "" : text.text; }

    static String text(TdApi.MessageContent content) {
        if (content instanceof TdApi.MessageText text) return caption(text.text);
        if (content instanceof TdApi.MessagePhoto photo) return TelegramRules.describe("photo", caption(photo.caption));
        if (content instanceof TdApi.MessageVideo video) return TelegramRules.describe("video", caption(video.caption));
        if (content instanceof TdApi.MessageAnimation animation) return TelegramRules.describe("animation", caption(animation.caption));
        if (content instanceof TdApi.MessageVoiceNote voice) return TelegramRules.describe("voice", caption(voice.caption));
        if (content instanceof TdApi.MessageAudio audio) return TelegramRules.describe("audio", caption(audio.caption));
        if (content instanceof TdApi.MessageDocument document) return TelegramRules.describe("document",
            caption(document.caption).isEmpty() ? document.document.fileName : caption(document.caption));
        if (content instanceof TdApi.MessageSticker sticker) return TelegramRules.describe("sticker", sticker.sticker.emoji);
        if (content instanceof TdApi.MessageLocation) return TelegramRules.describe("location", "");
        if (content instanceof TdApi.MessageContact) return TelegramRules.describe("contact", "");
        if (content instanceof TdApi.MessagePoll) return TelegramRules.describe("poll", "");
        if (content instanceof TdApi.MessageCall) return TelegramRules.describe("call", "");
        return TelegramRules.describe("", "");
    }

    /** Photos and files up to 25 MB, downloaded like other attachments (on your Downloads setting). */
    private void download(JSONObject record, TdApi.MessageContent content) {
        TdApi.File file = null;
        String name = "", mime = "application/octet-stream";
        if (content instanceof TdApi.MessagePhoto photo && photo.photo.sizes.length > 0) {
            file = photo.photo.sizes[photo.photo.sizes.length - 1].photo;
            name = "photo.jpg";
            mime = "image/jpeg";
        } else if (content instanceof TdApi.MessageDocument document) {
            file = document.document.document;
            name = MediaSanitizer.safeName(document.document.fileName);
            if (!document.document.mimeType.isEmpty()) mime = document.document.mimeType;
        }
        var current = session;
        if (file == null || current == null || Math.max(file.size, file.expectedSize) > MediaSanitizer.MAX_FILE) return;
        try {
            var done = (TdApi.File) current.call(new TdApi.DownloadFile(file.id, 1, 0, 0, true), 120_000);
            if (done.local == null || !done.local.isDownloadingCompleted) return;
            String id = record.getString("id");
            var store = ProtocolStore.get(context);
            try (var input = java.nio.file.Files.newInputStream(new File(done.local.path).toPath())) { store.putFile(id, input, MediaSanitizer.MAX_FILE); }
            record.put("attachment", new Attachment(Attachment.kindFor(mime), null, name, mime, store.attachmentFile(id).length()).toJson());
            // TDLib's own copy isn't needed once FluidMessages has it.
            current.send(new TdApi.DeleteFile(done.id));
        } catch (Exception ignored) {}
    }

    private void sentLater(long chatId, long oldId, String newId, String state) {
        var chat = chats.get(chatId);
        if (chat == null) return;
        var route = DirectProtocols.routeForTarget(context, MessageProtocol.TELEGRAM, target(chat.type));
        if (route == null) return;
        var record = DirectProtocols.findBy(context, route.optString("address"), "telegram_id", String.valueOf(oldId));
        if (record == null) return;
        try {
            ProtocolStore.get(context).put(record.put("telegram_id", newId).put("status", state));
            MmsTransport.changed(context);
        } catch (Exception ignored) {}
    }

    private void forgetUpload(long messageId) {
        var file = uploads.remove(messageId);
        if (file != null) file.delete();
    }

    private void markRead(long chatId, long upTo) {
        var chat = chats.get(chatId);
        if (chat == null) return;
        var route = DirectProtocols.routeForTarget(context, MessageProtocol.TELEGRAM, target(chat.type));
        if (route == null) return;
        try {
            var store = ProtocolStore.get(context);
            boolean changed = false;
            for (var row : store.read()) {
                if (!route.optString("address").equals(row.optString("address")) || row.optInt("type") != 1 || row.optInt("read") == 1) continue;
                long id;
                try { id = Long.parseLong(row.optString("telegram_id")); } catch (NumberFormatException skip) { continue; }
                if (id <= upTo) { store.put(row.put("read", 1)); changed = true; }
            }
            if (changed) MmsTransport.changed(context);
        } catch (Exception ignored) {}
    }

    private void removed(long chatId, long[] ids) {
        var chat = chats.get(chatId);
        if (chat == null) return;
        var route = DirectProtocols.routeForTarget(context, MessageProtocol.TELEGRAM, target(chat.type));
        if (route == null) return;
        boolean changed = false;
        for (long id : ids) {
            var record = DirectProtocols.findBy(context, route.optString("address"), "telegram_id", String.valueOf(id));
            if (record == null) continue;
            try { ProtocolStore.get(context).remove(record.getString("id")); changed = true; } catch (Exception ignored) {}
        }
        if (changed) MmsTransport.changed(context);
    }

    private void editedText(long chatId, long messageId, TdApi.MessageContent content) {
        if (!(content instanceof TdApi.MessageText)) return;
        var chat = chats.get(chatId);
        if (chat == null) return;
        var route = DirectProtocols.routeForTarget(context, MessageProtocol.TELEGRAM, target(chat.type));
        if (route == null) return;
        var record = DirectProtocols.findBy(context, route.optString("address"), "telegram_id", String.valueOf(messageId));
        if (record == null) return;
        try {
            ProtocolStore.get(context).put(record.put("body", text(content)).put("edited", true));
            MmsTransport.changed(context);
        } catch (Exception ignored) {}
    }

    // Sending

    private Session readySession(long millis) throws Exception {
        long deadline = System.currentTimeMillis() + millis;
        while ((session == null || !ready) && System.currentTimeMillis() < deadline && !stopped) Thread.sleep(200);
        var current = session;
        if (current == null || !ready) throw new IOException("Telegram isn’t connected yet");
        return current;
    }

    /** Loads the chat into TDLib by its target, so a message can go to it. */
    private long open(Session current, String target) throws Exception {
        var parsed = TelegramRules.INSTANCE.parse(target);
        if (parsed == null) throw new IllegalStateException("This isn’t a Telegram chat FluidMessages knows");
        long id = parsed.getSecond();
        TdApi.Function<TdApi.Chat> load;
        switch (parsed.getFirst()) {
            case "user" -> load = new TdApi.CreatePrivateChat(id, false);
            case "chat" -> load = new TdApi.CreateBasicGroupChat(id, false);
            case "channel" -> load = new TdApi.CreateSupergroupChat(id, false);
            default -> load = new TdApi.CreateSecretChat((int) id);
        }
        var chat = (TdApi.Chat) current.call(load, 20_000);
        chats.put(chat.id, chat);
        return chat.id;
    }

    @Override public JSONObject send(Context context, JSONObject route, JSONObject message, MediaSanitizer.Prepared file) throws Exception {
        var current = readySession(15_000);
        String target = route.getString("target");
        long chatId = open(current, target);
        var relation = message.optJSONObject("relation");
        String reply = relation == null ? "" : relation.optString("telegram_id");
        boolean replying = !reply.isEmpty() && "reply".equals(relation.optString("kind"));
        String text = replying ? message.optString("text") : message.getString("body");
        TdApi.InputMessageReplyTo replyTo = null;
        if (replying) {
            try { replyTo = new TdApi.InputMessageReplyToMessage(Long.parseLong(reply), null, 0, ""); } catch (NumberFormatException ignored) {}
        }
        TdApi.InputMessageContent content;
        File upload = null;
        if (file != null) {
            // TDLib uploads in the background, after this returns, so it gets its own copy of the prepared file.
            var dir = new File(folder(context, account.optString("database")), "uploads");
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Couldn’t prepare the file for Telegram");
            upload = new File(dir, java.util.UUID.randomUUID() + "-" + MediaSanitizer.safeName(file.name()));
            java.nio.file.Files.copy(file.file().toPath(), upload.toPath());
            var caption = new TdApi.FormattedText(message.optString("text"), new TdApi.TextEntity[0]);
            content = file.mime().startsWith("image/") && !file.mime().equals("image/gif")
                ? new TdApi.InputMessagePhoto(new TdApi.InputPhoto(new TdApi.InputFileLocal(upload.getAbsolutePath()), null, null, new int[0], 0, 0),
                    caption, false, null, false)
                : new TdApi.InputMessageDocument(new TdApi.InputDocument(new TdApi.InputFileLocal(upload.getAbsolutePath()), null, false), caption);
        } else {
            content = new TdApi.InputMessageText(new TdApi.FormattedText(text, new TdApi.TextEntity[0]), null, true);
        }
        TdApi.Message pending;
        try {
            pending = (TdApi.Message) current.call(new TdApi.SendMessage(chatId, null, replyTo, null, null, content), 30_000);
        } catch (Exception error) {
            if (upload != null) upload.delete();
            throw error;
        }
        var result = new JSONObject();
        if (TelegramRules.secret(target)) result.put("secret", true);
        if (pending.sendingState == null) return result.put("telegram_id", String.valueOf(pending.id));
        var waiting = new CompletableFuture<TdApi.Message>();
        sending.put(pending.id, waiting);
        if (upload != null) uploads.put(pending.id, upload);
        var early = finished.remove(pending.id);
        if (early != null) {
            sending.remove(pending.id);
            if (early instanceof TdApi.Message done) waiting.complete(done);
            else waiting.completeExceptionally((Throwable) early);
            forgetUpload(pending.id);
        }
        try {
            var sent = waiting.get(file != null ? 120 : 20, TimeUnit.SECONDS);
            return result.put("telegram_id", String.valueOf(sent.id));
        } catch (java.util.concurrent.TimeoutException slow) {
            // Still going (a slow network or a Secret Chat they haven't opened yet): the update fixes the status later.
            return result.put("telegram_id", String.valueOf(pending.id)).put("status", "Sending…");
        } catch (java.util.concurrent.ExecutionException failed) {
            throw failed.getCause() instanceof Exception cause ? cause : failed;
        }
    }

    /** Read here: Telegram marks the same messages read on your other devices and for the sender. */
    @Override public void read(Context context, JSONObject route, List<JSONObject> records) {
        var current = session;
        if (current == null || !ready) return;
        long chatId = TelegramRules.chatId(route.optString("target"));
        var ids = new java.util.ArrayList<Long>();
        for (var record : records) {
            try { ids.add(Long.parseLong(record.optString("telegram_id"))); } catch (NumberFormatException ignored) {}
        }
        if (chatId == 0 || ids.isEmpty()) return;
        long[] array = ids.stream().mapToLong(Long::longValue).toArray();
        current.send(new TdApi.ViewMessages(chatId, array, null, true));
    }

    /** A disappearing message you sent goes for everyone on Telegram too. */
    @Override public void retract(Context context, JSONObject route, JSONObject record) {
        var current = session;
        if (current == null || !ready || record.optInt("type") != 2) return;
        try {
            long id = Long.parseLong(record.optString("telegram_id"));
            current.send(new TdApi.DeleteMessages(TelegramRules.chatId(route.optString("target")), new long[]{id}, true));
        } catch (NumberFormatException ignored) {}
    }

    /**
     * A new chat started from FluidMessages (a contact's @username or phone number): its target. One-to-one chats
     * start as Secret Chats when "Start new chats as Secret Chats" is on (the default).
     */
    String resolve(String typed, boolean secretDefault) throws Exception {
        if (TelegramRules.valid(typed)) return typed.trim();
        var parsed = TelegramRules.typed(typed);
        if (parsed == null) throw new IllegalArgumentException("Enter a Telegram @username or a phone number with its country code");
        var current = readySession(15_000);
        long userId;
        if (parsed.getUsername() != null) {
            var chat = (TdApi.Chat) current.call(new TdApi.SearchPublicChat(parsed.getUsername()), 20_000);
            chats.put(chat.id, chat);
            if (!(chat.type instanceof TdApi.ChatTypePrivate person)) return target(chat.type);  // A public group or channel.
            userId = person.userId;
        } else {
            try { userId = ((TdApi.User) current.call(new TdApi.SearchUserByPhoneNumber(parsed.getPhone(), false), 20_000)).id; }
            catch (TelegramError missing) { throw new IllegalArgumentException("No one on Telegram has that phone number, or they keep it private."); }
        }
        if (TelegramRules.startSecret(secretDefault, false)) {
            // An existing Secret Chat with them that's still open is used again rather than starting another.
            for (var secret : secrets.values()) {
                if (secret.userId == userId && !(secret.state instanceof TdApi.SecretChatStateClosed)) return TelegramRules.secretChat(secret.id);
            }
            var chat = (TdApi.Chat) current.call(new TdApi.CreateNewSecretChat(userId), 30_000);
            chats.put(chat.id, chat);
            return target(chat.type);
        }
        var chat = (TdApi.Chat) current.call(new TdApi.CreatePrivateChat(userId, false), 20_000);
        chats.put(chat.id, chat);
        return target(chat.type);
    }

    // Signing in and out

    /** A new account's database: a random folder name and a random 32-byte key, both kept in the sealed account. */
    static JSONObject newDatabase(JSONObject fields) throws Exception {
        byte[] key = new byte[32], name = new byte[8];
        RANDOM.nextBytes(key);
        RANDOM.nextBytes(name);
        var hex = new StringBuilder("td-");
        for (byte value : name) hex.append(String.format(Locale.ROOT, "%02x", value & 255));
        return fields.put("database", hex.toString()).put("database_key", Base64.encodeToString(key, Base64.NO_WRAP));
    }

    /**
     * Signing in on this phone, step by step, like FluidMessages Web's: the phone number, the code Telegram sends, then
     * the two-step password if the account has one. One sign-in at a time; its TDLib closes once it's done.
     */
    static final class Login {
        private static volatile Login active;
        final JSONObject account;
        private final Session session;
        private final Context context;
        private final java.util.concurrent.LinkedBlockingQueue<TdApi.AuthorizationState> states = new java.util.concurrent.LinkedBlockingQueue<>();

        private Login(Context context, JSONObject account) {
            this.context = context.getApplicationContext();
            this.account = account;
            session = new Session((from, object) -> {
                if (object instanceof TdApi.UpdateAuthorizationState state) states.add(state.authorizationState);
            });
        }

        /** Starts signing in with [phone]; returns the next step. */
        static synchronized TelegramSettings.Step start(Context context, String phone, String apiId, String apiHash) throws Exception {
            if (active != null) active.cancel();
            var fields = new JSONObject().put("phone", phone);
            if (!apiId.isBlank()) fields.put("api_id", apiId.trim());
            if (!apiHash.isBlank()) fields.put("api_hash", apiHash.trim());
            newDatabase(fields);
            var login = new Login(context, fields);
            active = login;
            try {
                // The route (Tor when it's on) before the parameters, so nothing connects around it; then the number.
                apply(login.session, route(login.context));
                login.await(TdApi.AuthorizationStateWaitTdlibParameters.class);
                login.session.call(parameters(login.context, fields), 30_000);
                login.await(TdApi.AuthorizationStateWaitPhoneNumber.class);
                login.session.call(new TdApi.SetAuthenticationPhoneNumber(phone, null), 60_000);
                return login.next();
            } catch (Exception error) {
                login.cancel();
                throw error;
            }
        }

        static synchronized TelegramSettings.Step code(String code) throws Exception {
            var login = current();
            login.session.call(new TdApi.CheckAuthenticationCode(code), 60_000);
            return login.next();
        }

        static synchronized TelegramSettings.Step password(String password) throws Exception {
            var login = current();
            login.session.call(new TdApi.CheckAuthenticationPassword(password), 60_000);
            return login.next();
        }

        /** The signed-in account to save, once a step returned DONE. Its TDLib is closed, ready for DirectTelegram. */
        static synchronized JSONObject finish() throws Exception {
            var login = current();
            var me = (TdApi.User) login.session.call(new TdApi.GetMe(), 30_000);
            login.account.put("user_id", String.valueOf(me.id)).put("name", (me.firstName + " " + me.lastName).trim());
            login.session.close(15_000);
            active = null;
            return login.account;
        }

        /** Start over, or leave the page: the half-made sign-in and its database go. Never waits (it's called on screen). */
        static void abandon() {
            var current = active;
            active = null;
            if (current != null) current.cancel();
        }

        private static Login current() {
            if (active == null) throw new IllegalStateException("The sign-in expired. Start over.");
            return active;
        }

        private void cancel() {
            new Thread(() -> {
                session.close(10_000);
                deleteFolder(folder(context, account.optString("database")));
            }, "fluid-telegram-cancel").start();
        }

        private void await(Class<? extends TdApi.AuthorizationState> wanted) throws Exception {
            long deadline = System.currentTimeMillis() + 60_000;
            while (System.currentTimeMillis() < deadline) {
                var state = states.poll(1, TimeUnit.SECONDS);
                if (state == null) continue;
                if (wanted.isInstance(state)) return;
            }
            throw new IOException("Telegram didn’t answer in time. Check your connection and try again.");
        }

        private TelegramSettings.Step next() throws Exception {
            long deadline = System.currentTimeMillis() + 60_000;
            while (System.currentTimeMillis() < deadline) {
                var state = states.poll(1, TimeUnit.SECONDS);
                if (state == null) continue;
                if (state instanceof TdApi.AuthorizationStateWaitCode) return TelegramSettings.Step.CODE;
                if (state instanceof TdApi.AuthorizationStateWaitPassword) return TelegramSettings.Step.PASSWORD;
                if (state instanceof TdApi.AuthorizationStateReady) return TelegramSettings.Step.DONE;
                if (state instanceof TdApi.AuthorizationStateWaitRegistration)
                    throw new IllegalStateException("This number doesn’t have a Telegram account yet. Make one in Telegram’s own app first.");
                if (state instanceof TdApi.AuthorizationStateWaitEmailAddress)
                    throw new IllegalStateException("Telegram wants an email address for this account first. Add it in Telegram’s own app, then try again.");
                if (state instanceof TdApi.AuthorizationStateWaitEmailCode)
                    throw new IllegalStateException("Telegram sent the code by email. Sign in once in Telegram’s own app, then try again.");
                if (state instanceof TdApi.AuthorizationStateWaitPremiumPurchase)
                    throw new IllegalStateException("Telegram wants this account to sign in from its own app first.");
            }
            throw new IOException("Telegram didn’t answer in time. Check your connection and try again.");
        }
    }

    /**
     * Signing out: Telegram ends this phone's session (it disappears from Telegram → Settings → Devices) and TDLib
     * destroys its database; the folder is removed either way. The chats and messages already here stay, like other
     * accounts' history.
     */
    static void signOut(Context context, JSONObject account) {
        if (account == null || account.optString("database").isEmpty()) return;
        var app = context.getApplicationContext();
        var dir = folder(app, account.optString("database"));
        if (available() && dir.isDirectory()) {
            try {
                var ready = new CompletableFuture<Void>();
                var route = route(app);  // Tor not ready: skip telling Telegram, rather than going around Tor.
                Session[] holder = new Session[1];
                holder[0] = new Session((from, object) -> {
                    if (!(object instanceof TdApi.UpdateAuthorizationState state)) return;
                    if (state.authorizationState instanceof TdApi.AuthorizationStateWaitTdlibParameters) {
                        apply(from, route);
                        from.send(parameters(app, account));
                    }
                    else if (!(state.authorizationState instanceof TdApi.AuthorizationStateClosing
                        || state.authorizationState instanceof TdApi.AuthorizationStateLoggingOut)) ready.complete(null);
                });
                ready.get(30, TimeUnit.SECONDS);
                holder[0].send(new TdApi.LogOut());
                try { holder[0].closed.get(30, TimeUnit.SECONDS); } catch (Exception ignored) {}
                holder[0].close(5_000);
            } catch (Exception ignored) {}
        }
        deleteFolder(dir);
        DirectProtocols.prefs(app).edit().remove(TelegramPush.REGISTERED).apply();
    }

    static void deleteFolder(File dir) {
        File[] children = dir.listFiles();
        if (children != null) for (File child : children) deleteFolder(child);
        dir.delete();
    }

    /** Whether a stored message (or its chat) is a Secret Chat's, which never leaves the phone. */
    static boolean secretRecord(android.content.SharedPreferences prefs, JSONObject record) {
        if (record.optBoolean("secret")) return true;
        if (MessageProtocol.parse(record.optString("protocol")) != MessageProtocol.TELEGRAM) return false;
        return secretChat(prefs, record.optString("address"));
    }

    static boolean secretChat(android.content.SharedPreferences prefs, String address) {
        var route = DirectProtocols.route(prefs, address, MessageProtocol.TELEGRAM);
        return route != null && (route.optBoolean("secret") || TelegramRules.secret(route.optString("target")));
    }

    static JSONArray withoutSecrets(android.content.SharedPreferences prefs, JSONArray rows) {
        var kept = new JSONArray();
        for (int i = 0; i < rows.length(); i++) {
            var row = rows.optJSONObject(i);
            if (row != null && !secretRecord(prefs, row)) kept.put(row);
        }
        return kept;
    }
}
