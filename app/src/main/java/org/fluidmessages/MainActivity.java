package org.fluidmessages;

import android.telephony.PhoneNumberUtils;

import android.Manifest;
import android.app.*;
import android.app.role.RoleManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.ContentObserver;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.Telephony;
import android.provider.DocumentsContract;
import android.provider.ContactsContract;
import android.telephony.SubscriptionManager;
import android.text.*;
import android.view.*;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.DateFormat;
import java.util.*;

public final class MainActivity extends androidx.activity.ComponentActivity {
    private static final int ROLE = 10, EXPORT = 11, IMPORT = 12, SCHEDULE_BACKUP = 15,
        CONTACT_PERMISSION = 16, CONTACT_EDITOR = 17, PICKER_CONTACT_PERMISSION = 18, INSTALL_SOURCE = 19;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private LinearLayout root;
    /** The whole screen: root, or root and the chat list beside it (two panes). Hidden while the app is locked. */
    private LinearLayout screenFrame;
    /** The chat list beside an open chat, kept so it stays where you scrolled. */
    private LinearLayout sideList;
    /** Which chat page the side list belongs with: "chat" (the inbox) or "sampleChat" (the sample inbox). */
    private String sidePageFor = "";
    /** The window's shape the screen was drawn for (WindowShape). */
    private String drawnShape = "";
    private InboxScreen inboxScreen;
    private ConversationScreen conversationScreen;
    private ContactDirectory contacts;
    private RecipientPicker recipientPicker;
    private boolean observingContacts;
    private final java.util.concurrent.ExecutorService inboxWorker = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final java.util.concurrent.ExecutorService chatWorker = java.util.concurrent.Executors.newSingleThreadExecutor();
    private java.util.concurrent.Future<?> chatLoad;
    private int chatVersion;
    // The inbox and every conversation read the same merged list; keep it until a text or protocol message changes.
    private final Object rowsLock = new Object();
    private List<JSONObject> rowsCache;
    private long rowsAt;
    private int rowsGeneration, rowsRevision = -1;
    private java.util.concurrent.Future<?> inboxLoad;
    private int inboxVersion;
    private final Runnable searchInbox = this::refreshVisibleInbox;
    private String address;
    private MessageProtocol activeProtocol = MessageProtocol.SMS;
    private final Map<String, List<String>> unsentGroups = new HashMap<>();
    private final BroadcastReceiver protocolChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            invalidateRows();
            // Decoy mode turned on from the quick settings tile: leave the private folder at once.
            if ("inbox".equals(page) && Privacy.decoyMode(prefs) && folder.equals(HIDDEN_FOLDER)) { folder = "Inbox"; inbox(); return; }
            if (inboxShowing()) refreshVisibleInbox();
            if ("chat".equals(page)) fillChat();
        }
    };
    private String filter = "";
    private String folder = "Inbox";
    /** Inside the open private folder: the filter applied to its chats, by its label ("Inbox" for all of them). */
    private volatile String privateFilter = "Inbox";
    /** Messages → Communities is showing instead of Chats. */
    private volatile boolean communitiesShowing;
    /** Services the inbox has chats or accounts on, for the filter menu's per-service filters. */
    private volatile Set<String> menuServices;
    private String page = "inbox";
    private int setupStep;
    private String sampleSearch = "";
    private String sampleFolder = "Inbox";
    private final Map<String, List<ChatLine>> sampleReplies = new HashMap<>();
    private final Set<String> readSamples = new HashSet<>();
    private String contactToEdit;
    private final Map<String, Set<String>> hiddenSampleMessages = new HashMap<>();
    /** The sample inbox's fictional chats and their group members (SampleInbox). */
    private static final String[][] SAMPLES = SampleInbox.CHATS;
    private static final Map<String, List<String>> SAMPLE_GROUPS = SampleInbox.GROUPS;

    private int samplePhoto(String name) {
        return switch (name) {
            case "Maya Chen" -> R.drawable.sample_maya;
            case "Jordan Ellis" -> R.drawable.sample_jordan;
            default -> 0;
        };
    }

    private List<String> sampleMembers(String[] contact) {
        return SAMPLE_GROUPS.getOrDefault(contact[0], List.of(contact[0]));
    }

    private SenderStyle sampleSender(String name) {
        var group = SAMPLE_GROUPS.get(name);
        if (group != null) return SenderStyle.group(group.stream().map(this::sampleSender).toList());
        if (name.equals("Trail Alerts")) return SenderStyle.AUTOMATED;
        for (String[] sample : SAMPLES) {
            if (sample[0].equals(name) && sample[5].equals("RCS")) return SenderStyle.RCS;
        }
        return SenderStyle.SMS;
    }

    /** A sample chat's style after its own sender type from Conversation details, the same rule as live chats. */
    private SenderStyle sampleStyle(String name) {
        SenderStyle detected = sampleSender(name);
        return SAMPLE_GROUPS.containsKey(name) ? detected : SenderStyle.resolve(detected, SenderStyle.override(prefs, "demo:" + name));
    }
    private String password = "";
    private Backup.Options backupOptions;
    private int backupMinutes;
    private Runnable backupBack;
    private BackupJob.FolderSchedule pendingFolder;
    private CloudBackup.Target pendingFileTarget;
    private boolean backupWifi;
    private boolean sharingBackup;
    private boolean syncing;
    private boolean resumed;
    private boolean checkingUpdates;
    private int updateCheckVersion;
    private boolean downloadingUpdate;
    private String updateStatus = "";
    private ReleaseUpdates.Release pendingRelease;
    private java.io.File pendingInstaller;
    private boolean unlocked;
    private CancellationSignal lockPrompt;
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            int seconds = SyncPolicy.foregroundSeconds(prefs);
            if (seconds > 0 && SyncPolicy.allowed(MainActivity.this)) sync(false);
            if (resumed) checkUpdates(false);
            int next = seconds > 0 ? seconds : 60;
            handler.postDelayed(this, next * 1000L);
        }
    };
    /**
     * Set for the next disappearing message among the loaded ones: it leaves the screen at its time and is deleted
     * from storage straight away. With the app closed, {@link DisappearingAlarm} deletes it instead.
     */
    private final Runnable expireOnScreen = new Runnable() {
        @Override public void run() {
            invalidateRows();
            refreshVisibleInbox();
            if (page.equals("chat")) fillChat();
            new Thread(() -> Disappearing.sweep(getApplicationContext()), "fluid-disappear").start();
        }
    };

    private void expireAt(long at) {
        handler.removeCallbacks(expireOnScreen);
        if (at > 0) handler.postDelayed(expireOnScreen, Math.max(0, at - System.currentTimeMillis()) + 50);
    }
    /** Companion-linked Matrix chats ring here while FluidMessages is open. */
    private final Runnable callPoll = new Runnable() {
        @Override public void run() {
            if (CloudBackup.paired(MainActivity.this) && GatewayClient.hasAccount(prefs, MessageProtocol.MATRIX)) {
                new Thread(() -> CallHub.pollCompanion(getApplicationContext()), "fluid-call-check").start();
            }
            handler.postDelayed(this, 3000);
        }
    };
    private final ContentObserver observer = new ContentObserver(handler) {
        @Override public void onChange(boolean selfChange) {
            invalidateRows();
            if (inboxShowing()) fillInbox();
            if (page.equals("chat")) fillChat();
            if (page.equals("phone")) refreshTabBadges();
        }
    };

    private final ContentObserver contactObserver = new ContentObserver(handler) {
        @Override public void onChange(boolean selfChange) {
            contacts.invalidate();
            scheduleInboxSearch();
            if ("recipients".equals(page)) loadRecipients();
        }
    };

    /** A new or changed call in Android's call history updates the Phone tab's missed-call count. */
    private boolean observingCalls;
    private final ContentObserver callObserver = new ContentObserver(handler) {
        @Override public void onChange(boolean selfChange) {
            if (page.equals("inbox") || page.equals("phone")) refreshTabBadges();
        }
    };

    private void watchCalls() {
        if (observingCalls || checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) return;
        try {
            getContentResolver().registerContentObserver(android.provider.CallLog.Calls.CONTENT_URI, true, callObserver);
            observingCalls = true;
        } catch (SecurityException ignored) {}
    }

    private void refreshVisibleInbox() {
        if (inboxShowing()) fillInbox();
        if (page.equals("phone")) refreshTabBadges();
    }

    /** The counts on the Phone and Messages tabs, shared by the inbox and Phone tab bars. */
    private final TabCounts tabCounts = new TabCounts();
    /** The sample Phone tab was opened since the sample inbox was last reset, so its missed calls are seen. */
    private boolean sampleCallsSeen;

    /**
     * Updates the tab badges: missed calls since the Phone tab was last open, and unread conversations. The live
     * counts are read off the main thread; the sample inbox uses its own made-up chats and calls.
     */
    private void refreshTabBadges() {
        boolean shown = prefs.getBoolean(TabBadges.PREF, true);
        tabCounts.setShown(shown);
        if (!shown) return;
        if (page.equals("phone")) {
            markPhoneSeen();
            tabCounts.setPhone(0);
        }
        switch (page) {
            case "sample", "samplePhone" -> countSampleBadges();
            case "inbox", "phone" -> inboxWorker.submit(this::countTabBadges);
            default -> {}
        }
    }

    private void markPhoneSeen() { prefs.edit().putLong(TabBadges.PHONE_SEEN, System.currentTimeMillis()).apply(); }

    /** Runs on the inbox worker. */
    private void countTabBadges() {
        int[] split;
        try { split = unreadConversations(); } catch (Exception error) { split = new int[2]; }
        // Communities' own count shows whether or not the tabs show counts.
        int communities = split[1];
        runOnUiThread(() -> { if (!isDestroyed()) tabCounts.setCommunities(communities); });
        if (!prefs.getBoolean(TabBadges.PREF, true)) return;
        int unread = split[0];
        // The first time, only calls missed from now on count, not the whole call history.
        if (!prefs.contains(TabBadges.PHONE_SEEN)) markPhoneSeen();
        long since = prefs.getLong(TabBadges.PHONE_SEEN, System.currentTimeMillis());
        List<String> restrict = Privacy.decoyMode(prefs) ? new ArrayList<>(Privacy.decoyAllowed(prefs)) : null;
        int missed = PhoneTab.missedCallsSince(getApplicationContext(), prefs, since, restrict);
        int messages = unread;
        runOnUiThread(() -> {
            if (isDestroyed()) return;
            tabCounts.setMessages(messages);
            tabCounts.setPhone(page.equals("phone") ? 0 : missed);
        });
    }

    /**
     * Unread conversations, counted the way the inbox marks them: a conversation whose newest message is unread.
     * Muted, archived, blocked, private-folder, and decoy chats are left out.
     */
    private int[] unreadConversations() throws Exception {
        var data = messageRows();
        boolean combine = prefs.getBoolean("combineProtocols", false);
        boolean vault = Privacy.vaultOpen();
        boolean decoy = Privacy.decoyMode(prefs);
        var direct = decoy ? Map.<String, String>of() : directServers();
        var serverIds = new HashSet<String>();
        if (!decoy) for (var chip : communityServers(direct)) serverIds.add(chip.getId());
        Map<String, String> identities = new HashMap<>();
        Map<String, Boolean> community = new HashMap<>();
        List<BadgeMessage> rows = new ArrayList<>(data.size());
        // Message requests, and automated chats kept out of the inbox or blocked, don't count (MessageRequests).
        var asks = new InboxRequests(this, prefs, contacts, data, this::rowAddress);
        Set<String> quiet = new HashSet<>(Mutes.mutedAddresses(prefs));
        Set<String> marked = MarkedUnread.all(prefs);
        for (JSONObject message : data) {
            if (Thread.currentThread().isInterrupted()) break;
            String raw = message.optString("address");
            String number = identities.computeIfAbsent(raw, ignored -> rowAddress(message));
            var format = MessageProtocol.parse(message.optString("protocol"));
            String family = format.family().name();
            if (asks.gone(number, family, message.optLong("date"))) continue;
            if (asks.quiet(number, family)) quiet.add(number);
            String thread = combine ? number : number + "\u001f" + format.family().name();
            boolean hidden = raw.startsWith(Privacy.DECOY) || vault && HiddenChats.rowHidden(prefs, message);
            boolean onServer = community.computeIfAbsent(number, ignored -> !communityServer(number, format, direct, serverIds).isEmpty());
            rows.add(new BadgeMessage(thread, number, message.optInt("read", 1) == 0 || marked.contains(number), hidden, onServer));
        }
        return TabBadges.unreadSplit(rows, quiet, list("archived"), list("blocked"), Communities.show(prefs));
    }

    /** The sample inbox's badges, from its own unread chats and missed calls. */
    private void countSampleBadges() {
        List<BadgeMessage> rows = new ArrayList<>();
        Set<String> archived = new HashSet<>();
        Set<String> blocked = new HashSet<>();
        var asks = MessageRequests.sampleSettings(prefs);
        for (String[] contact : SAMPLES) {
            String name = contact[0];
            // Requests, and automated chats kept out of the inbox or blocked, don't count (MessageRequests).
            if (sampleDeleted(name) || sampleIsRequest(name) || sampleBlockedNow.contains(name)
                || sampleAutomated(name) && (asks.getAutomatedOut() || asks.getAutomatedBlock())) continue;
            rows.add(new BadgeMessage(name, "demo:" + name, sampleUnread(contact), false, !SampleInbox.serverOf(name).isEmpty()));
            if (SampleInbox.ARCHIVED.contains(name)) archived.add("demo:" + name);
            if (sampleBlocked(name)) blocked.add("demo:" + name);
        }
        int[] split = TabBadges.unreadSplit(rows, sampleMutedAddresses(), archived, blocked, Communities.show(prefs));
        tabCounts.setMessages(split[0]);
        // Shows on the sample's Communities switch while community chats are left out of Chats.
        tabCounts.setCommunities(split[1]);
        tabCounts.setPhone(sampleCallsSeen || page.equals("samplePhone") ? 0 : PhoneTab.sampleMissedCalls());
    }

    /** A sample chat starts unread (SampleInbox.UNREAD) until it's opened or answered. */
    private boolean sampleUnread(String[] contact) {
        return SampleInbox.UNREAD.contains(contact[0]) && !readSamples.contains(contact[0])
            && sampleReplies.getOrDefault(contact[0], List.of()).isEmpty();
    }

    private void scheduleInboxSearch() {
        handler.removeCallbacks(searchInbox);
        handler.postDelayed(searchInbox, 150);
    }

    private void watchContacts() {
        contacts.watch();
        if (contacts.allowed() && !observingContacts) {
            try {
                getContentResolver().registerContentObserver(ContactsContract.AUTHORITY_URI, true, contactObserver);
                observingContacts = true;
                getContentResolver().registerContentObserver(ContactsContract.Data.CONTENT_URI, true, contactObserver);
                getContentResolver().registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, contactObserver);
            } catch (SecurityException ignored) {}
        }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        PhoneKeys.migrate(this, getSharedPreferences("fluid", MODE_PRIVATE));
        prefs = getSharedPreferences("fluid", MODE_PRIVATE);
        // A fresh install starts in the phone's light or dark mode; after that the choice is the user's.
        if (!prefs.contains("dark") && !prefs.getBoolean("onboarded", false)) {
            int night = getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
            prefs.edit().putBoolean("dark", night == android.content.res.Configuration.UI_MODE_NIGHT_YES).apply();
        }
        // Shared with the rest of the app and kept between visits; it clears itself when a contact changes.
        contacts = ContactDirectory.shared(this);
        new Thread(() -> {
            Privacy.migrate(prefs);
            DirectEmail.stripStoredQuotes(getApplicationContext());
        }, "fluid-email-cleanup").start();
        // Catches disappearing messages whose alarm Android dropped (a force stop clears alarms) and sets it again.
        // Waits until the inbox has loaded, so it doesn't slow the first screen.
        if (Disappearing.anyTimers(prefs) || Disappearing.alarmSet(this)) handler.postDelayed(() ->
            new Thread(() -> Disappearing.sweep(getApplicationContext()), "fluid-disappear-start").start(), 4000);
        // The step's key is saved too, so a step added or removed since doesn't shift where setup reopens.
        if (state != null && state.containsKey("setupStep"))
            onboarding(OnboardingScreen.stepIndex(state.getString("setupKey"), state.getInt("setupStep")));
        else if (prefs.getBoolean("onboarded", false)) { if (state == null) openInDecoy(); open(getIntent()); }
        else onboarding(0);
        getContentResolver().registerContentObserver(Telephony.Sms.CONTENT_URI, true, observer);
        registerReceiver(protocolChanges, new IntentFilter(MmsTransport.CHANGED), Context.RECEIVER_NOT_EXPORTED);
    }
    @Override public void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (prefs.getBoolean("onboarded", false)) open(intent);
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (page.equals("setup")) {
            state.putInt("setupStep", setupStep);
            state.putString("setupKey", OnboardingScreen.stepKey(setupStep));
        }
    }
    @Override protected void onStart() {
        super.onStart();
        started = true;
        if (prefs.getBoolean("lock", false) && !unlocked) authenticate();
        // The first companion sync waits a moment, so it doesn't compete with the inbox for the message store.
        handler.postDelayed(poll, 1500);
        handler.post(callPoll);
        SipAgent.setAppVisible(this, true);
        // Phone-direct connections run while FluidMessages is visible, unless set to stay connected.
        new Thread(() -> DirectProtocols.foreground(this, true), "fluid-direct-start").start();
    }
    private boolean userLeaving;
    /** Between onStart and onStop. */
    private boolean started;
    /** A fingerprint, face, or screen lock prompt for a chat, kind, or the private folder is up (deviceAuth). */
    private boolean authPrompting;
    /** FluidMessages itself opened the next screen (the photo picker, camera, a call, or Android settings). */
    private boolean openingInside;
    /** The chat you're in, whose unlocked locks stay open on its own pages (ChatLocks.stillOpen). */
    private String lockOwner;
    @Override protected void onUserLeaveHint() {
        userLeaving = true;
        super.onUserLeaveHint();
    }
    // Android calls onUserLeaveHint for screens the app opens itself too, so those are told apart here. Every
    // startActivity and activity-result launch goes through this one.
    @SuppressWarnings("deprecation")
    @Override public void startActivityForResult(Intent intent, int request, Bundle options) {
        openingInside = true;
        super.startActivityForResult(intent, request, options);
    }
    @Override protected void onResume() {
        // FluidMessages Web's open connection, so texts written there go out in seconds (WebWait).
        WebWait.visible(this, true);
        super.onResume();
        resumed = true;
        openingInside = false;
        // Texting is on but another app is Android's default messages app: ask again, and show no messages. Once that's
        // settled outside the app (FluidMessages made the default in Android's settings), the ask gives way to the inbox.
        if (!TextingGate.staysOpen(page) && !textingGated() && page.equals("texting") && textingBack == null) inbox();
        // Texts, internet messages, and settings changes already refresh the shared message list as they happen,
        // and contacts clear themselves when they change, so coming back reuses what's loaded instead of reading
        // every message and contact again.
        if (page.equals("chat")) fillChat();
        // Back from Android's notification settings: show whether notifications are allowed now.
        if (page.equals("sounds")) soundsSettings();
        if (contacts.allowed() && !contacts.watching()) contacts.invalidate();
        watchContacts();
        watchCalls();
        refreshVisibleInbox();
        checkUpdates(false);
        promptUpdate();
        if (pendingInstaller != null && canPromptUpdate()) installUpdate();
    }
    @Override protected void onPause() {
        resumed = false;
        super.onPause();
    }
    @Override protected void onStop() {
        handler.removeCallbacks(poll);
        handler.removeCallbacks(callPoll);
        SipAgent.setAppVisible(this, false);
        WebWait.visible(this, false);
        new Thread(() -> DirectProtocols.foreground(this, false), "fluid-direct-stop").start();
        started = false;
        // A fingerprint, face, or PIN prompt can stop this activity when Android shows its PIN screen as its own
        // activity. That isn't leaving: cancelling the prompt here and asking again in onStart looped forever.
        boolean prompting = authPrompting || lockPrompt != null;
        if (!prompting) unlocked = false;
        // Leaving the app or turning off the screen closes hidden chats and asks for chat locks again. Opening the
        // photo picker, camera, or a call from inside the app doesn't.
        if (ChatLocks.leftApp(!getSystemService(android.os.PowerManager.class).isInteractive(), userLeaving, openingInside, prompting)) {
            leftApp();
        }
        userLeaving = false;
        openingInside = false;
        new Thread(() -> HiddenChats.sweep(getApplicationContext()), "fluid-hide-sweep").start();
        super.onStop();
    }

    /**
     * Settings → Privacy → Decoy mode → Always open in decoy mode: after leaving the app, and on a fresh
     * start, FluidMessages opens on the decoy inbox. The real one comes back the usual way: hold the Messages title and
     * enter the private folder passcode, or type the passcode into search. Returns whether decoy mode just started.
     */
    private boolean openInDecoy() {
        if (!DecoyStories.openInDecoy(prefs) || !Privacy.vaultExists(prefs) || Privacy.decoyMode(prefs)) return false;
        Privacy.setDecoyMode(prefs, true);
        if (Privacy.decoys(prefs).isEmpty()) DecoyStories.fill(this, prefs); else DecoyStories.freshen(prefs);
        Privacy.forget();
        invalidateRows();
        folder = "Inbox";
        updateQuickHide();
        DecoyTile.refresh(this);
        return true;
    }

    /** Locks everything again after you leave the app: hidden chats close, and a locked chat on screen goes back to the inbox. */
    private void leftApp() {
        if (openInDecoy()) { inbox(); return; }
        unlocked = false;
        boolean wasOpen = Privacy.vaultOpen() || emptyHidden || !Privacy.openedScopes().isEmpty();
        emptyHidden = false;
        Privacy.forget();
        lockOwner = null;
        invalidateRows();
        if (lockPrompt != null) {
            lockPrompt.cancel();
            lockPrompt = null;
        }
        if (wasOpen && !isChangingConfigurations() && prefs.getBoolean("onboarded", false)) inbox();
    }
    @Override protected void onDestroy() {
        handler.removeCallbacks(searchInbox);
        handler.removeCallbacks(expireOnScreen);
        inboxWorker.shutdownNow();
        chatWorker.shutdownNow();
        if (observingContacts) getContentResolver().unregisterContentObserver(contactObserver);
        getContentResolver().unregisterContentObserver(observer);
        if (observingCalls) getContentResolver().unregisterContentObserver(callObserver);
        unregisterReceiver(protocolChanges);
        super.onDestroy();
    }
    @Override public void onBackPressed() {
        // Something open on the screen asked for Back first (the press-and-hold menu over a chat): it closes, and the
        // page stays.
        if (getOnBackPressedDispatcher().hasEnabledCallbacks()) {
            getOnBackPressedDispatcher().onBackPressed();
            return;
        }
        switch (page) {
            case "inbox" -> super.onBackPressed();
            case "setup" -> { if (setupStep > 0) onboarding(setupStep - 1); else finish(); }
            case "sampleChat" -> sampleInbox();
            case "texting" -> { if (textingBack != null) textingBack.run(); else super.onBackPressed(); }
            case "contact", "chatAppearance", "chatSounds", "decoy" -> contactBack.run();
            case "contactEditor", "webContacts" -> { if (contactEditorBack != null) contactEditorBack.run(); else phone(); }
            case "sample" -> inbox();
            case "theme", "backups", "messaging", "about", "protocols", "privacy", "security", "reset", "calls", "gifs", "payments", "sounds" -> settings();
            case "communities-intro" -> helpGuides();
            case "battery", "helpGuides", "running" -> settings();
            // The guides open from Help and guides.
            case "tor-intro" -> helpGuides();
            case "disguise" -> privacySettings();
            case "recording", "meetingLinks" -> callsSettings();
            case "recordings" -> recordingSettings();
            case "hiddenChats", "decoyMode", "requestsSettings", "quickSetup" -> privacySettings();
            case "locks", "encryption", "tor" -> securitySettings();
            case "requestConfirm" -> requestBack.run();
            case "phone" -> inbox();
            case "samplePhone" -> sampleInbox();
            case "cloud", "fileServer", "webBackup" -> backups();
            case "fileServerEdit" -> fileServerBack.run();
            case "backupKeep" -> keepBack.run();
            case "backupForm", "backupReview", "companion" -> backupBack.run();
            case "linked" -> { addingCompanion = false; linkedBack.run(); }
            case "syncGuide" -> { if (syncStep > 0) syncGuide(syncStep - 1, syncBack); else syncBack.run(); }
            case "syncConflicts" -> conflictsBack.run();
            case "pairScan" -> scanBack.run();
            case "findComputer" -> findBack.run();
            default -> inbox();
        }
    }

    private void open(Intent intent) {
        if (textingGated()) return;
        if (DecoyTile.END.equals(intent.getAction())) { if (Privacy.decoyMode(prefs)) { inbox(); endDecoyMode(); return; } }
        if (QUICK_HIDE.equals(intent.getAction())) {
            // From the app icon's Quick hide shortcut: switch to decoy mode straight away.
            if (Privacy.vaultExists(prefs)) { startDecoyMode(); return; }
        }
        String number = intent.getStringExtra("address");
        if (intent.getData() != null && Intent.ACTION_SENDTO.equals(intent.getAction())) {
            number = intent.getData().getSchemeSpecificPart().split("\\?", 2)[0];
        }
        if (number != null && number.startsWith("mms:") && texts()) { chat(number, MessageProtocol.MMS); return; }
        if (number != null && !number.isBlank() && texts()) {
            String body = intent.getStringExtra("sms_body");
            if (Intent.ACTION_SENDTO.equals(intent.getAction()) && (number.contains(",") || number.contains(";"))) {
                openRecipients(number, body == null ? "" : body);
            } else {
                boolean mms = intent.getData() != null && List.of("mms", "mmsto").contains(intent.getData().getScheme());
                chat(number, mms ? MessageProtocol.MMS : MessageProtocol.SMS);
                if (body != null) conversationScreen.setDraft(body);
            }
        } else if ("phone".equals(prefs.getString("lastTab", "")) && hasRole()) phone();
        else inbox();
    }

    private boolean hasRole() { return getSystemService(RoleManager.class).isRoleHeld(RoleManager.ROLE_SMS); }
    /** Texts are shown and sent: texting is on in Settings → Chat services and FluidMessages is the default messages app. */
    private boolean texts() { return TextingGate.showsTexts(TextingGate.textingOn(prefs), hasRole()); }

    /** Where the texting ask goes back to when a switch opened it. Null while it is the gate, which has no way around it. */
    private Runnable textingBack;

    /**
     * The gate: with texting on and another app as Android's default messages app, shows the full-page ask in place of
     * the page that was opening and returns true. No inbox, chat, or other message shows until FluidMessages is the
     * default app or the person turns texting off there.
     */
    private boolean textingGated() {
        if (!TextingGate.mustAsk(TextingGate.textingOn(prefs), hasRole())) return false;
        if (!page.equals("texting") || textingBack != null) textingAsk(null);
        return true;
    }

    /** The ask as a full page. With back, it was opened by a switch that tried to turn texting on, and can be left. */
    private void textingAsk(Runnable back) {
        render("texting");
        textingBack = back;
        TextingGateScreen.mount(root, prefs, back == null, this::requestSmsRole, back == null ? this::turnOffTexting : back,
            back == null ? this::sampleInbox : null);
    }

    /** "Turn off texting in FluidMessages": SMS, MMS, and RCS go off together, and the other chat services stay. */
    private void turnOffTexting() {
        TextingGate.turnOff(prefs);
        textingChanged();
        inbox();
    }

    /** Turns texting on, which needs the default messages app role first: without it this opens the ask instead. */
    private void turnOnTexting(Runnable back) {
        if (!hasRole()) { textingAsk(back); return; }
        TextingGate.turnOn(prefs);
        textingChanged();
        back.run();
    }

    /** Texting went on or off: drop the loaded messages and the remembered inbox, so texts appear or leave at once. */
    private void textingChanged() {
        invalidateRows();
        InboxSnapshot.clear(this);
    }
    private int accent() { return MessageStyle.controls(prefs); }
    private int canvas() { return MessageStyle.canvas(prefs); }

    /** The window's shape now (WindowShape: the same sizes as FluidMessages Web), from the space this window has. */
    private String windowShape() {
        var config = getResources().getConfiguration();
        return WindowShape.of(config.screenWidthDp, config.screenHeightDp);
    }

    private boolean twoPanes() {
        var config = getResources().getConfiguration();
        return WindowShape.twoPanes(config.screenWidthDp, config.screenHeightDp);
    }

    /** The chat list is on screen: the inbox page, or the list beside an open chat. */
    private boolean inboxShowing() {
        return "inbox".equals(page) || ("chat".equals(page) && "chat".equals(sidePageFor) && sideList != null && inboxScreen != null);
    }

    /**
     * The window changed size (a foldable unfolded, the phone turned, a split screen dragged): the screen is redrawn
     * only when its shape changes, keeping the open chat and what's typed in it.
     */
    @Override public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        if (screenFrame == null || windowShape().equals(drawnShape)) return;
        if ("chat".equals(page) && address != null && activeProtocol != null && conversationScreen != null) {
            String draft = conversationScreen.getDraft();
            sideList = null;
            chat(address, activeProtocol);
            if (conversationScreen != null) conversationScreen.setDraft(draft);
        } else if ("sampleChat".equals(page) && sampleOpen != null && conversationScreen != null) {
            String draft = conversationScreen.getDraft();
            sideList = null;
            sampleChat(sampleOpen, sampleOpenFormat);
            if (conversationScreen != null) conversationScreen.setDraft(draft);
        } else if ("inbox".equals(page)) {
            inbox();
        } else if ("sample".equals(page)) {
            sampleInbox();
        } else {
            drawnShape = windowShape();
            screenFrame.requestApplyInsets();
        }
    }
    private MessageStyle.UiColors uiColors() { return MessageStyle.uiColors(prefs); }
    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }
    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }
    private TextView title(String value, int size) {
        TextView label = text(value, size, uiColors().ink());
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return label;
    }
    private Button button(String label, boolean primary, Runnable action) {
        Button view = new Button(this);
        view.setAllCaps(false);
        view.setText(label);
        view.setMinHeight(dp(44));
        int fill = primary ? MessageStyle.filledControl(accent()) : uiColors().raised();
        tintButton(view, fill, primary ? MessageStyle.filledControlInk(accent()) : MessageStyle.textOn(fill));
        view.setPadding(dp(12), dp(6), dp(12), dp(6));
        view.setOnClickListener(ignored -> action.run());
        return view;
    }
    private void tintButton(Button view, int fill, int textColor) {
        view.setTextColor(textColor);
        view.setBackground(new android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(0x22000000 | (textColor & 0xffffff)), shape(fill, 22), null));
    }
    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }
    private LinearLayout row() {
        LinearLayout view = new LinearLayout(this);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }
    /** Every page's frame sits in here, so the one leaving can stay on screen while a chat slides in or out over it. */
    private FrameLayout pageHost;
    /** A chat sliding in or out: touches wait until it settles. */
    private android.animation.ValueAnimator pageSlide;

    private void render(String screen) {
        // Leaving the Phone tab: calls missed while it was open were seen there.
        if ("phone".equals(page) && !"phone".equals(screen)) markPhoneSeen();
        relockFor(screen, null);
        String leaving = page;
        page = screen;
        // Two panes (WindowShape): an open chat keeps the same chat list beside it, scrolled where it was.
        boolean listPage = "inbox".equals(screen) || "sample".equals(screen), chatPage = "chat".equals(screen) || "sampleChat".equals(screen);
        boolean panes = twoPanes() && (listPage || chatPage);
        // The list beside a chat is the real inbox for a real chat and the sample inbox for a sample one.
        if (panes && chatPage && sideList != null && !screen.equals(sidePageFor)) sideList = null;
        InboxScreen keptInbox = panes && chatPage && sideList != null ? inboxScreen : null;
        if (!panes) sideList = null;
        inboxScreen = keptInbox;
        conversationScreen = null;
        recipientPicker = null;
        boolean fullWidth = switch (screen) {
            case "inbox", "chat", "sample", "sampleChat", "phone", "samplePhone" -> true;
            default -> false;
        };
        int side = dp(fullWidth ? 0 : 18);
        int top = dp(fullWidth ? 0 : 10);
        int bottom = dp(fullWidth ? 0 : 12);
        root = column();
        LinearLayout frame = root;
        boolean buildList = false;
        // Opening another chat beside the list swaps only the chat side, so the list stays live and where you scrolled.
        boolean reuse = panes && keptInbox != null && screenFrame != null && sideList.getParent() == screenFrame
            && screenFrame.getChildCount() == 3;
        if (reuse) {
            frame = screenFrame;
            LinearLayout pane = column();
            frame.removeViewAt(2);
            frame.addView(pane, 2, new LinearLayout.LayoutParams(0, -1, 1f));
            root = pane;
        } else if (panes) {
            frame = new LinearLayout(this);
            frame.setOrientation(LinearLayout.HORIZONTAL);
            if (keptInbox == null || listPage) { sideList = column(); buildList = chatPage; inboxScreen = null; }
            sidePageFor = listPage ? ("inbox".equals(screen) ? "chat" : "sampleChat") : screen;
            if (sideList.getParent() instanceof ViewGroup parent) parent.removeView(sideList);
            frame.addView(sideList, new LinearLayout.LayoutParams(dp(WindowShape.listWidth(windowShape())), -1));
            View divider = new View(this);
            divider.setBackgroundColor(uiColors().divider());
            frame.addView(divider, new LinearLayout.LayoutParams(Math.max(1, dp(1) / 2), -1));
            LinearLayout pane = column();
            if (listPage) {
                // No chat open yet: the space beside the list says what goes there.
                TextView hint = text("Choose a conversation", 16, uiColors().muted());
                hint.setGravity(Gravity.CENTER);
                pane.setGravity(Gravity.CENTER);
                pane.addView(hint);
                root = sideList;
            } else {
                root = pane;
            }
            frame.addView(pane, new LinearLayout.LayoutParams(0, -1, 1f));
        }
        root.setPadding(side, top, side, bottom);
        root.setBackgroundColor(canvas());
        frame.setBackgroundColor(canvas());
        // Settings and other single-column pages stay a readable width on wide windows, centered.
        frame.setOnApplyWindowInsetsListener((view, insets) -> {
            var safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            int extra = fullWidth ? 0 : Math.max(0, (view.getWidth() - safe.left - safe.right - dp(WindowShape.READABLE)) / 2);
            view.setPadding(side + safe.left + extra, top + safe.top, side + safe.right + extra, bottom + safe.bottom);
            return insets;
        });
        frame.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> { if (r - l != or - ol) view.requestApplyInsets(); });
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        getWindow().setNavigationBarContrastEnforced(false);
        if (!reuse) showPage(frame, leaving, screen, panes);
        screenFrame = frame;
        drawnShape = windowShape();
        if (buildList) {
            // A chat opened with no list yet (from a notification, say): the list is built beside it.
            LinearLayout chatPane = root;
            root = sideList;
            if ("sampleChat".equals(screen)) buildSampleInbox(); else buildInbox();
            root = chatPane;
        }
        recolorWindow(canvas());
        if (prefs.getBoolean("lock", false) && !unlocked) screenFrame.setVisibility(View.INVISIBLE);
    }

    /**
     * Puts a page's frame on screen. Opening a chat from the list slides it in from the trailing edge over the list,
     * which drifts back a little and dims; going back slides the chat out the same way. Other pages simply replace
     * the last one, and motion off (or Android's Remove animations) skips the slide.
     */
    private void showPage(View frame, String from, String to, boolean panes) {
        if (pageSlide != null) pageSlide.end();
        if (pageHost == null) {
            pageHost = new FrameLayout(this) {
                @Override public boolean onInterceptTouchEvent(MotionEvent event) { return pageSlide != null || super.onInterceptTouchEvent(event); }
                @Override public boolean onTouchEvent(MotionEvent event) { return pageSlide != null || super.onTouchEvent(event); }
            };
            setContentView(pageHost);
        }
        View previous = screenFrame != null && screenFrame.getParent() == pageHost ? screenFrame : null;
        boolean fromList = "inbox".equals(from) || "sample".equals(from), fromChat = "chat".equals(from) || "sampleChat".equals(from);
        boolean toList = "inbox".equals(to) || "sample".equals(to), toChat = "chat".equals(to) || "sampleChat".equals(to);
        boolean push = fromList && toChat, pop = fromChat && toList;
        int width = pageHost.getWidth();
        boolean slide = previous != null && (push || pop) && !panes && width > 0 && bounded("speed", 220, 0, 800) > 0
            && android.animation.ValueAnimator.areAnimatorsEnabled();
        // Going back, the list goes under the chat that's leaving; opening a chat, the chat goes on top.
        if (slide && pop) pageHost.addView(frame, 0, new FrameLayout.LayoutParams(-1, -1));
        else pageHost.addView(frame, new FrameLayout.LayoutParams(-1, -1));
        frame.requestApplyInsets();
        if (previous == null) return;
        if (!slide) { pageHost.removeView(previous); return; }
        View top = push ? frame : previous, under = push ? previous : frame;
        var dim = new android.graphics.drawable.ColorDrawable(Color.BLACK);
        dim.setAlpha(0);
        under.setForeground(dim);
        top.setElevation(dp(10));
        top.setTranslationX(push ? width : 0);
        var animator = android.animation.ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(Math.max(300, Math.min(480, bounded("speed", 220, 0, 800) + 160)));
        animator.setInterpolator(new android.view.animation.PathInterpolator(.22f, .9f, .24f, 1f));
        animator.addUpdateListener(update -> {
            float progress = (float) update.getAnimatedValue();
            // shown: how far the chat is in, 0 (off to the side) to 1 (covering the list).
            float shown = push ? progress : 1f - progress;
            boolean rtl = pageHost.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            top.setTranslationX((rtl ? -1 : 1) * width * (1f - shown));
            under.setTranslationX((rtl ? 1 : -1) * width * .28f * shown);
            dim.setAlpha(Math.round(46 * shown));
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                top.setTranslationX(0);
                top.setElevation(0);
                under.setTranslationX(0);
                under.setForeground(null);
                pageHost.removeView(previous);
                if (pageSlide == animation) pageSlide = null;
            }
        });
        pageSlide = animator;
        animator.start();
    }

    private void recolorWindow(int background) {
        root.setBackgroundColor(background);
        getWindow().setNavigationBarColor(background);
        WindowInsetsController controller = getWindow().getInsetsController();
        if (controller != null) {
            int bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            controller.setSystemBarsAppearance(MessageStyle.textOn(background) == Color.BLACK ? bars : 0, bars);
        }
    }
    private java.util.function.IntConsumer heading(String label, String action, Runnable run) {
        LinearLayout bar = row();
        TextView heading = title(label, 29);
        Button control = button(action, false, run);
        bar.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(control, new LinearLayout.LayoutParams(-2, dp(44)));
        root.addView(bar);
        return background -> {
            heading.setTextColor(MessageStyle.textOn(background));
            int fill = uiColors().raised();
            tintButton(control, fill, MessageStyle.textOn(fill));
        };
    }
    private EditText field(String hint) {
        var palette = uiColors();
        // Private keyboard: decided when the keyboard opens, from the field's own input type (PrivateKeyboard).
        EditText view = new EditText(this) {
            @Override public android.view.inputmethod.InputConnection onCreateInputConnection(android.view.inputmethod.EditorInfo out) {
                var connection = super.onCreateInputConnection(out);
                out.imeOptions = PrivateKeyboard.imeOptions(out.imeOptions, out.inputType, PrivateKeyboard.enabled(prefs));
                return connection;
            }
        };
        view.setHint(hint);
        view.setTextColor(palette.ink());
        view.setHintTextColor(palette.muted());
        view.setHighlightColor(0x55000000 | (palette.action() & 0xffffff));
        var cursor = view.getTextCursorDrawable();
        if (cursor != null) {
            cursor.mutate().setTint(palette.action());
            view.setTextCursorDrawable(cursor);
        }
        view.setTextSize(16);
        view.setPadding(dp(13), dp(9), dp(13), dp(9));
        view.setBackground(shape(palette.surface(), 22));
        return view;
    }
    private void item(LinearLayout parent, View child) {
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.topMargin = dp(8);
        parent.addView(child, layout);
    }

    private void onboarding(int step) {
        setupStep = step;
        render("setup");
        OnboardingScreen.mount(root, prefs, step, () -> onboarding(step + 1), () -> onboarding(step - 1),
            () -> finishSetup(false), () -> finishSetup(true), () -> finishSetup(false), this::recolorWindow,
            () -> accounts(() -> onboarding(step)), () -> syncGuide(0, () -> onboarding(step)),
            () -> openWebsite(ReleaseUpdates.REPOSITORY + "/blob/main/docs/self-hosting.md#https-and-connecting-your-phone"), () -> backupsFrom(() -> onboarding(step)),
            this::allowNotifications, this::requestSmsRole);
    }

    private void finishSetup(boolean demo) {
        boolean replay = prefs.getBoolean("onboarded", false);
        prefs.edit().putBoolean("onboarded", true).apply();
        // Leaving setup without making FluidMessages the default messages app means texting stays off.
        if (!hasRole() && TextingGate.textingOn(prefs)) {
            TextingGate.turnOff(prefs);
            textingChanged();
        }
        if (demo) sampleInbox();
        else if (replay) inbox();
        else open(getIntent());
    }

    static final String HIDDEN_FOLDER = "Private folder";

    static final String QUICK_HIDE_LABEL = "Quick hide (decoy mode)";

    private void chooseFolder(String folder) {
        if (folder.equals(QUICK_HIDE_LABEL)) { startDecoyMode(); return; }
        privateFilter = "Inbox";
        // Leaving the open private folder asks for the passcode again, then locks it.
        if (this.folder.equals(HIDDEN_FOLDER) && !folder.equals(HIDDEN_FOLDER) && Privacy.vaultOpen() && closeNeedsCode()) {
            confirmPrivate("Close the private folder", () -> {
                Privacy.closeVault();
                invalidateRows();
                emptyHidden = false;
                this.folder = folder;
                inbox();
            });
            return;
        }
        if (!folder.equals(HIDDEN_FOLDER)) emptyHidden = false;
        if (folder.equals(HIDDEN_FOLDER) && !Privacy.vaultOpen()) {
            openHiddenChats(() -> { this.folder = HIDDEN_FOLDER; inbox(); });
            return;
        }
        this.folder = folder;
        inbox();
    }

    /**
     * The inbox filter menu: the filters chosen in Settings → Messaging → Inbox filters, in their order (a service's
     * only once there are chats or an account there), then Private folder and Quick hide.
     */
    private List<String> inboxFolders() {
        var services = menuServices;
        return inboxFolders(services != null ? services : guessedServices());
    }

    private List<String> inboxFolders(Set<String> services) {
        var folders = new ArrayList<>(InboxFilters.menu(InboxFilters.read(prefs), services));
        // Every inbox has Private folder in this menu, set up or not, so its presence gives nothing away.
        folders.add(HIDDEN_FOLDER);
        if (Privacy.vaultExists(prefs) && !Privacy.decoyMode(prefs)) folders.add(QUICK_HIDE_LABEL);
        return folders;
    }

    /** Services the menu offers before the inbox has loaded: texts, and internet services with an account. Decoy mode: texts. */
    private Set<String> guessedServices() {
        var services = new HashSet<String>();
        services.add(MessageProtocol.SMS.name());
        if (!Privacy.decoyMode(prefs)) for (var format : reachableProtocols(true)) services.add(format.family().name());
        return services;
    }

    /** The filter (by id) the inbox applies: the private folder's own filter there, otherwise the folder's. */
    private String filterId(String selectedFolder) {
        return InboxFilters.INSTANCE.idOf(selectedFolder.equals(HIDDEN_FOLDER) ? privateFilter : selectedFolder);
    }

    private InboxFilters.Scope inboxScope(String selectedFolder) {
        if (selectedFolder.equals(HIDDEN_FOLDER)) return InboxFilters.Scope.PRIVATE;
        return Privacy.decoyMode(prefs) ? InboxFilters.Scope.DECOY : InboxFilters.Scope.INBOX;
    }

    /** Phone → Favorites, as the chats they reach: contacts' numbers and linked chat addresses. None in decoy mode. */
    private List<String> favoriteAddresses() {
        if (Privacy.decoyMode(prefs)) return List.of();
        return InboxFiltersKt.favoriteAddresses(this, InboxFiltersKt.favoriteKeys(prefs, false));
    }

    /** Settings → Messaging → Inbox filters. */
    private void inboxFiltersSettings() {
        render("inbox-filters");
        heading("Inbox filters", "Messaging", this::messagingSettings);
        SettingsPages.mountInboxFilters(root, prefs);
    }

    /** True while the Hidden chats folder is showing empty after a passcode that didn't open anything. */
    private boolean emptyHidden;

    /**
     * Opens hidden chats with a fingerprint, face, or screen lock when that's on; otherwise with the passcode. A wrong
     * passcode opens an empty folder rather than an error, so nobody can tell whether anything is hidden.
     */
    private void openHiddenChats(Runnable opened) {
        if (!Privacy.vaultExists(prefs)) {
            SecurityDialogs.page(this, prefs, "Private folder",
                "Move private chats here so they never show in your inbox. Only you can open this folder, with your "
                    + "fingerprint or a passcode.",
                "Set up", this::hiddenChatsSettings, "Not now", null);
            return;
        }
        Runnable withPasscode = () -> SecurityDialogs.passcodeEntry(this, prefs, "Private folder", code -> new Thread(() -> {
            if (distress(code)) return;
            boolean match = Privacy.openVault(prefs, code);
            runOnUiThread(() -> {
                invalidateRows();
                if (match) { emptyHidden = false; opened.run(); }
                else { emptyHidden = true; folder = HIDDEN_FOLDER; inbox(); }
            });
        }, "fluid-hidden").start());
        if (!Privacy.deviceUnlockOn(prefs)) { withPasscode.run(); return; }
        deviceAuth("Open the private folder", () -> {
            if (Privacy.openVaultWithDevice(prefs)) { invalidateRows(); opened.run(); }
            else withPasscode.run();
        }, withPasscode);
    }

    private boolean closeNeedsCode() { return prefs.getBoolean("privateCloseCode", true); }

    /** Asks for the private folder passcode (or fingerprint, when that's on) and runs ok only if it matches. */
    private void confirmPrivate(String title, Runnable ok) {
        Runnable withPasscode = () -> SecurityDialogs.passcodeEntry(this, prefs, title, code -> new Thread(() -> {
            if (distress(code)) return;
            boolean match = Privacy.checkVaultCode(prefs, code);
            runOnUiThread(() -> { if (match) ok.run(); else toast("That passcode doesn't match"); });
        }, "fluid-private-check").start());
        if (!Privacy.deviceUnlockOn(prefs)) { withPasscode.run(); return; }
        deviceAuth(title, ok, withPasscode);
    }

    /** Ends decoy mode after the private folder passcode, leaving the private folder itself closed. */
    private void endDecoyMode() {
        if (!Privacy.decoyMode(prefs)) return;
        confirmPrivate("Show your real inbox", () -> {
            Privacy.setDecoyMode(prefs, false);
            Privacy.closeVault();
            invalidateRows();
            folder = "Inbox";
            DecoyTile.refresh(this);
            inbox();
            toast("Decoy mode is off");
        });
    }

    /** Asks for the fingerprint, face, or screen lock, then runs ok; failed runs when it's cancelled or unavailable. */
    private void deviceAuth(String title, Runnable ok, Runnable failed) { deviceAuth(title, null, ok, failed); }

    private void deviceAuth(String title, String subtitle, Runnable ok, Runnable failed) {
        // One prompt at a time: a second tap while one is up would stack them.
        if (authPrompting) return;
        var builder = new android.hardware.biometrics.BiometricPrompt.Builder(this).setTitle(title)
            .setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
                | android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL);
        if (subtitle != null) builder.setSubtitle(subtitle);
        authPrompting = true;
        builder.build().authenticate(new CancellationSignal(), getMainExecutor(), new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
            @Override public void onAuthenticationSucceeded(android.hardware.biometrics.BiometricPrompt.AuthenticationResult result) {
                authPrompting = false;
                ok.run();
            }
            @Override public void onAuthenticationError(int code, CharSequence message) {
                authPrompting = false;
                // Cancelled because you left the app while it was up (onStop let it stay): that's leaving.
                if (!started) { leftApp(); return; }
                if (failed != null) failed.run();
            }
        });
    }

    private String initials(String value) {
        return value.codePoints().filter(Character::isLetter).limit(2)
            .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
            .toString().toUpperCase(Locale.ROOT);
    }

    private void sampleInbox() {
        render("sample");
        buildSampleInbox();
    }

    /** The sample chat list, built into root: the whole screen, or beside an open sample chat (two panes). */
    private void buildSampleInbox() {
        inboxScreen = new InboxScreen(root, prefs, true, false, sampleFolder, sampleSearch,
            query -> { sampleSearch = query; fillSampleInbox(); }, this::settings,
            selected -> { sampleFolder = selected; sampleInbox(); }, this::inbox, this::requestSmsRole, this::openSampleThread, ignored -> {},
            name -> contactDetails("demo:" + name, name, this::sampleInbox), this::confirmSampleReset, this::sampleCalls,
            InboxFilters.menu(InboxFilters.read(prefs), sampleServices()), tabCounts);
        seedSampleMutes();
        // Messages → Chats | Communities, with the sample's own servers. The side and sort stay on this screen only.
        inboxScreen.setCommunitiesOffered(true);
        inboxScreen.setShowingCommunities(sampleCommunities);
        inboxScreen.setCommunitySort(sampleSort);
        inboxScreen.setPickView(side -> { sampleCommunities = side; fillSampleInbox(); });
        inboxScreen.setSortChanged(choice -> sampleSort = Communities.Sort.parse(choice));
        inboxScreen.setServerAction(this::sampleServerAction);
        // The filter menu's Connections page, with the sample's pretend servers.
        inboxScreen.setConnections(() -> connectionsPage(true));
        fillSampleInbox();
    }

    /** The sample inbox shows Communities instead of Chats. */
    private boolean sampleCommunities;
    private Communities.Sort sampleSort = Communities.Sort.RECENT;

    /** The sample servers, for Messages → Communities. */
    private List<ServerChip> sampleServers() {
        List<ServerChip> chips = new ArrayList<>();
        for (var server : SampleInbox.SERVERS) {
            chips.add(new ServerChip(server.getId(), server.getName(), server.getService(), chips.size(),
                server.getAccount() + " · sample", Mutes.label(sampleMuteEnds(Mutes.serverKey(server.getId())))));
        }
        return chips;
    }

    /** A sample server's ⋯ menu: Browse, Join, Mute, and details explain the sample; only the mute changes anything. */
    private void sampleServerAction(String action, String id) {
        var server = SampleInbox.server(id);
        if (action.equals("guide")) { communitiesIntro(this::sampleInbox); return; }
        if (server == null || action.equals("add")) {
            SecurityDialogs.page(this, prefs, "Add server",
                "In your own inbox, Add server connects an IRC network, a Matrix homeserver, or an XMPP server, and its "
                    + "channels and rooms show here. The sample inbox doesn't connect anything.", "OK", null);
            return;
        }
        String noun = Communities.INSTANCE.noun(server.getService());
        switch (action) {
            case "mute" -> openSampleMute(Mutes.serverKey(id), server.getName(), this::sampleInbox);
            case "browse" -> SecurityDialogs.options(this, prefs, "Browse " + server.getName() + " · sample", "",
                SampleInbox.directory(id),
                which -> toast("Sample server: nothing is joined. On a real server, this opens the " + noun + "."), "Close");
            case "join" -> SecurityDialogs.page(this, prefs, "Join a " + noun + " · sample",
                "On a real server, type a " + noun + "'s name or address here and it opens as a chat. "
                    + server.getName() + " is a sample server, so nothing is joined or sent.", "OK", null);
            default -> SecurityDialogs.page(this, prefs, server.getName(),
                ServersScreen.INSTANCE.serviceTitle(server.getService()) + " · " + server.getAccount() + "\n"
                    + server.getChannels().size() + " " + noun + "s joined: " + String.join(", ", server.getChannels())
                    + "\n\nSample server: nothing here is real, and nothing is sent.",
                "OK", null, "Browse", () -> sampleServerAction("browse", id));
        }
    }

    /** A rough time for a sample chat's newest message, for Communities' Recent activity order. */
    private static long sampleLastAt(String[] contact, int index) {
        long hour = 3_600_000L;
        long ago = switch (contact[4]) {
            case "Today" -> 2 * hour;
            case "Yesterday" -> 26 * hour;
            case "Monday" -> 74 * hour;
            case "Tuesday" -> 98 * hour;
            default -> hour;
        };
        return System.currentTimeMillis() - ago - index * 60_000L;
    }

    /** The sample chats' services, for the sample inbox's filter menu. */
    private Set<String> sampleServices() {
        var services = new HashSet<String>();
        for (String[] contact : SAMPLES) for (var format : sampleFormats(contact)) services.add(format.family().name());
        return services;
    }

    /** The sample request's decision and the sample chats blocked from a request, on this screen only (MessageRequests). */
    private final Map<String, String> sampleRequestDecisions = new HashMap<>();
    private final Set<String> sampleBlockedNow = new HashSet<>();

    /** The sample's request from a new number, until it's answered, accepted, deleted, or blocked. */
    private boolean sampleIsRequest(String name) {
        if (!name.equals(SampleInbox.REQUEST) || sampleBlockedNow.contains(name)) return false;
        boolean sent = !sampleReplies.getOrDefault(name, List.of()).isEmpty();
        return MessageRequests.isRequest(MessageRequests.sampleFacts(sent, sampleRequestDecisions.getOrDefault(name, "")),
            MessageRequests.sampleSettings(prefs));
    }

    private boolean sampleDeleted(String name) {
        return MessageRequests.deletedAt(sampleRequestDecisions.get(name)) > 0;
    }

    private boolean sampleAutomated(String name) {
        return !SAMPLE_GROUPS.containsKey(name) && sampleStyle(name) == SenderStyle.AUTOMATED;
    }

    private void fillSampleInbox() {
        var search = new MessageSearch(sampleSearch);
        List<ThreadRow> threads = new ArrayList<>();
        String filterId = InboxFilters.INSTANCE.idOf(sampleFolder);
        // The sample inbox's own favorites, starred in its Phone tab; never your real ones.
        var favorites = InboxFiltersKt.favoriteKeys(prefs, true);
        var muted = sampleMutedAddresses();
        List<ThreadRow> channels = new ArrayList<>();
        boolean communityChats = Communities.show(prefs);
        var asks = MessageRequests.sampleSettings(prefs);
        for (int index = 0; index < SAMPLES.length; index++) {
            String[] contact = SAMPLES[index];
            if (sampleDeleted(contact[0])) continue;
            String folder = sampleBlocked(contact[0]) ? "Blocked" : sampleUnblockedNow.contains(contact[0]) ? "Inbox" : SampleInbox.folderOf(contact[0]);
            String server = SampleInbox.serverOf(contact[0]);
            List<ChatLine> lines = sampleLines(contact, sampleReplies.getOrDefault(contact[0], List.of()));
            if (!search.matches(contact[0]) && lines.stream().noneMatch(line ->
                    search.matches(contact[0], line.getText(), Objects.toString(line.getAuthor(), "")))) continue;
            ChatLine latest = null;
            for (ChatLine line : lines) if (line.getReactionTarget() == null) latest = line;
            String preview = "";
            if (latest != null) {
                String card = latest.getAttachment() == null ? RichCardsKt.cardPreview(latest.getText()) : null;
                preview = card != null ? card : latest.getMedia() == null || latest.getText().equals(latest.getMedia().getCaption())
                    ? latest.getText() : latest.getMedia().getKind().getLabel() + " · " + latest.getText();
            }
            boolean group = !sampleGroupMembers(contact[0]).isEmpty() || "Group".equals(contact[5]);
            if (group && latest != null && latest.getAuthor() != null) {
                preview = latest.getAuthor().split(" ", 2)[0] + ": " + preview;
            }
            var row = new ThreadRow(contact[0], contact[0], contact[1],
                preview, sampleReplies.getOrDefault(contact[0], List.of()).isEmpty() || latest == null
                    ? withTime(contact[4], sampleTime(contact)) : latest.getTime(),
                sampleUnread(contact), false,
                samplePhoto(contact[0]), null, 0, sampleFormats(contact).stream().map(format -> format.label)
                    .collect(java.util.stream.Collectors.joining(" · ")),
                sampleStyle(contact[0]) == SenderStyle.AUTOMATED, sampleGroupMembers(contact[0]), server,
                sampleLastAt(contact, index), server.isEmpty() ? 0L : SampleInbox.SERVERS.size() * 10L - index,
                Mutes.label(sampleChatMuteEnds("demo:" + contact[0])), "", SampleInbox.connection(contact[0]), SampleInbox.tor(contact[0]));
            // Communities lists every channel and room on the sample servers, whatever the filter.
            if (!server.isEmpty()) channels.add(row);
            if (!Communities.showsInChats(!server.isEmpty(), communityChats)) continue;
            var services = new HashSet<String>();
            for (var format : sampleFormats(contact)) services.add(format.family().name());
            // Unread: the inbox's sample chats that the Messages badge counts.
            // Requests and Automated (MessageRequests): the sample's new number, and Trail Alerts.
            boolean automated = sampleAutomated(contact[0]);
            var facts = new InboxFilters.Chat(group, favorites.contains("demo:" + contact[0]), services,
                TabBadges.unreadThread(sampleUnread(contact), "demo:" + contact[0], muted),
                folder.equals("Archived"), folder.equals("Blocked") || automated && asks.getAutomatedBlock(), false, false,
                sampleIsRequest(contact[0]), automated, automated && asks.getAutomatedOut());
            if (InboxFilters.shows(InboxFilters.Scope.SAMPLE, filterId, facts)) threads.add(row);
        }
        inboxScreen.setServers(sampleServers());
        inboxScreen.setCommunityRows(channels);
        inboxScreen.setThreads(threads);
        refreshTabBadges();
    }

    private void confirmSampleReset() {
        SecurityDialogs.page(this, prefs, "Reset the sample inbox?",
            "Your practice replies, reactions, and deleted sample messages are cleared, the sample mutes and "
                + "favorites go back to how they started, and the sample conversations are unread again. Your real "
                + "messages and settings aren't touched.",
            "Reset", () -> {
                sampleReplies.clear();
                hiddenSampleMessages.clear();
                readSamples.clear();
                sampleCallsSeen = false;
                sampleSearch = "";
                sampleFolder = "Inbox";
                sampleCommunities = false;
                // The starting mutes and favorites come back too.
                sampleMutes.clear();
                sampleMutesSeeded = false;
                sampleRequestDecisions.clear();
                sampleBlockedNow.clear();
                sampleUnblockedNow.clear();
                prefs.edit().remove(InboxFiltersKt.SAMPLE_FAVORITES).apply();
                sampleInbox();
            }, "Cancel", null);
    }

    private void openSampleThread(String name) {
        readSamples.add(name);
        for (String[] contact : SAMPLES) if (contact[0].equals(name)) {
            sampleChat(contact);
            return;
        }
    }

    private List<MessageProtocol> sampleFormats(String[] contact) {
        if (contact[0].equals("Maya Chen")) return List.of(MessageProtocol.RCS,
            MessageProtocol.MATRIX, MessageProtocol.XMPP, MessageProtocol.EMAIL);
        return List.of("Group".equals(contact[5]) && sampleSender(contact[0]) == SenderStyle.RCS
            ? MessageProtocol.RCS : MessageProtocol.parse(contact[5]));
    }

    private void sampleChat(String[] contact) {
        var routes = sampleFormats(contact);
        sampleChat(contact, MessageProtocol.preferred(prefs, "demo:" + contact[0], routes));
    }

    /** The sample chat on screen, so a change of window shape can draw it again. */
    private String[] sampleOpen;
    private MessageProtocol sampleOpenFormat;

    private void sampleChat(String[] contact, MessageProtocol format) {
        sampleOpen = contact;
        sampleOpenFormat = format;
        render("sampleChat");
        List<ChatLine> replies = sampleReplies.computeIfAbsent(contact[0], ignored -> new ArrayList<>());
        String key = "demo:" + contact[0];
        ChatProfile profile = ChatProfile.read(prefs, key);
        var formats = sampleFormats(contact);
        boolean combined = prefs.getBoolean("combineProtocols", false) && formats.size() > 1;
        var routing = new ChatRouting(format, formats, combined, next -> sampleChat(contact, next), next -> {
            prefs.edit().putString("protocolRoute." + key, next.name()).apply();
            sampleChat(contact, next.family() == format.family() ? format : next);
        }, "", false, savedRoute(key), null,
            // One sample chat is on a second account, the way a chat shows it when a service has more than one.
            contact[0].equals(SampleInbox.SECOND_ACCOUNT_CHAT)
                ? AccountKeys.INSTANCE.via("xmpp:" + SampleInbox.SECOND_ACCOUNT, SampleInbox.SECOND_ACCOUNT, 2) : "");
        activeProtocol = format;
        conversationScreen = new ConversationScreen(root, prefs, profile, contact[0], contact[1], contact[5], true,
            sampleStyle(contact[0]),
            null, this::sampleInbox, () -> contactDetails(key, contact[0], () -> sampleChat(contact, format)), null, null,
            this::forwardSample, line -> confirmDelete(() -> {
                hiddenSampleMessages.computeIfAbsent(key, ignored -> new HashSet<>()).add(line.getId());
                showSampleLines(contact, replies);
            }), null, sampleMembers(contact),
            (text, author, relation, attachment, via) -> {
                boolean sent = addSampleMessage(contact, replies, author, new OutgoingMessage(key, List.of(), text, attachment, -1, relation), via);
                // Replying accepts a request.
                if (sent && conversationScreen != null && !sampleIsRequest(contact[0])) conversationScreen.setRequest(null);
                return sent;
            },
            samplePhoto(contact[0]), null, routing, sampleGroupMembers(contact[0]));
        conversationScreen.setMuted(Mutes.label(sampleChatMuteEnds(key)));
        // The same top bar as a live chat: the unread count, and a call that only says it's a sample.
        conversationScreen.setCounts(tabCounts);
        conversationScreen.setCall(() -> toast("Sample chat: nothing is dialed"));
        // A set of photos and videos forwards and deletes as a whole (MediaSets.kt).
        conversationScreen.setForwardSet((words, media) -> {
            String[] names = Arrays.stream(SAMPLES).map(each -> each[0]).toArray(String[]::new);
            SecurityDialogs.options(this, prefs, "Forward to a sample conversation", "", Arrays.asList(names), which -> {
                sampleChat(SAMPLES[which]);
                conversationScreen.setDraft(words);
                conversationScreen.setDraftBatch(media);
            });
        });
        conversationScreen.setDeleteSet(lines -> confirmDeleteSet(lines.size(), () -> {
            for (ChatLine line : lines) hiddenSampleMessages.computeIfAbsent(key, ignored -> new HashSet<>()).add(line.getId());
            showSampleLines(contact, replies);
        }));
        conversationScreen.setTorChat(new TorChat.Ref(key, format, contact[0]));
        ConversationScreen screen = conversationScreen;
        if (sampleIsRequest(contact[0])) screen.setRequest(sampleRequestBar(contact, format));
        conversationScreen.setOpenMute(() -> openSampleMute(key, contact[0], () -> screen.setMuted(Mutes.label(sampleChatMuteEnds(key)))));
        showSampleLines(contact, replies);
        animateIn(root.getChildAt(0), 10);
    }

    /** Accept, Delete, Block, and Block and report spam for the sample's request. Nothing leaves this screen. */
    private RequestBar sampleRequestBar(String[] contact, MessageProtocol format) {
        String name = contact[0];
        return new RequestBar(name + " isn't in your contacts", "Sample request · they won't know you've seen this until you reply "
            + "or accept. Be careful with links and codes from numbers you don't know.", false, true,
            save -> {
                sampleRequestDecisions.put(name, MessageRequests.ACCEPTED);
                toast(save ? "Sample: moved to the inbox. No contact is saved." : "Sample: moved to the inbox");
                sampleChat(contact, format);
            },
            () -> confirmRequestPage("Delete request?", "The sample messages from " + name + " are removed and the chat leaves Requests. "
                + "In your own inbox this deletes the texts from this phone and can't be undone.", "Delete", () -> {
                    sampleRequestDecisions.put(name, MessageRequests.DELETED + System.currentTimeMillis());
                    toast("Sample request deleted");
                    sampleInbox();
                }, () -> sampleChat(contact, format)),
            () -> { sampleBlockedNow.add(name); toast("Sample: " + name + " is blocked"); sampleInbox(); },
            () -> { sampleBlockedNow.add(name); toast("Sample: blocked. In your own inbox, Android's blocked numbers get it too."); sampleInbox(); });
    }

    /** Where the delete confirmation goes back to. */
    private Runnable requestBack = this::inbox;

    /** A full page confirming a request action that can't be undone. */
    private void confirmRequestPage(String title, String explanation, String actionLabel, Runnable action, Runnable back) {
        render("requestConfirm");
        requestBack = back;
        heading(title, "Back", back);
        RequestSettingsPage.mountConfirm(root, prefs, explanation, actionLabel, action, back);
    }

    /** Shows the request bar on a live chat when it's a message request or an invitation (MessageRequests). */
    private void showRequestBar(String number, MessageProtocol format) {
        ConversationScreen screen = conversationScreen;
        inboxWorker.submit(() -> {
            var facts = MessageRequests.factsFor(getApplicationContext(), prefs, number);
            boolean asking = MessageRequests.isRequest(facts, MessageRequests.settings(prefs))
                || facts.getInvite() && !MessageRequests.ACCEPTED.equals(facts.getDecision());
            if (!asking) return;
            var route = MessageRequests.route(prefs, number);
            String name = threadTitle(number);
            String inviter = route == null ? "" : route.optString("inviter");
            runOnUiThread(() -> {
                if (conversationScreen != screen || isDestroyed()) return;
                screen.setRequest(liveRequestBar(number, format, name, facts.getInvite(), facts.getGroup(), inviter,
                    route != null && !route.optBoolean("direct")));
            });
        });
    }

    private RequestBar liveRequestBar(String number, MessageProtocol format, String name, boolean invite, boolean group, String inviter,
                                      boolean throughWeb) {
        boolean phone = !throughWeb && SmsStore.validRecipient(number);
        String title = invite ? (inviter.isEmpty() ? name : inviter) + (group ? " invited you to " + name : " wants to chat") : name + " isn't in your contacts";
        String detail = invite ? "Accept to join and reply. Decline and they won't know whether you saw it."
            : "They won't know you've seen this until you reply or accept. " + (phone
                ? "Be careful with links and codes from numbers you don't know." : "Replying accepts the request.");
        Runnable reopen = () -> chat(number, format);
        return new RequestBar(title, detail, invite, phone,
            save -> {
                MessageRequests.decide(prefs, number, MessageRequests.ACCEPTED);
                requestOnWeb(throughWeb, "accept", number);
                toast(name + " moved to your inbox");
                if (save && phone) {
                    try {
                        startActivity(new Intent(ContactsContract.Intents.Insert.ACTION).setType(ContactsContract.RawContacts.CONTENT_TYPE)
                            .putExtra(ContactsContract.Intents.Insert.PHONE, number));
                    } catch (RuntimeException error) { toast("No app here can add contacts"); }
                }
                SyncJob.syncSoon(this);
                reopen.run();
            },
            () -> confirmRequestPage(invite ? "Decline invitation?" : "Delete request?", invite
                    ? "The invitation from " + name + " is declined and the chat leaves Requests."
                    : "The messages from " + name + " are deleted from this phone and the chat leaves Requests. If they write again, "
                        + "it's a new request. This can't be undone.", invite ? "Decline" : "Delete", () -> new Thread(() -> {
                    try {
                        for (var row : messageRows()) {
                            if (!number.equals(rowAddress(row))) continue;
                            String id = row.optString("id");
                            if (id.isEmpty()) continue;
                            try { deleteLine(id, MessageProtocol.parse(row.optString("protocol")), row.optString("address")); }
                            catch (Exception ignored) {}
                        }
                    } catch (Exception ignored) {}
                    MessageRequests.decide(prefs, number, MessageRequests.DELETED + System.currentTimeMillis());
                    requestOnWeb(throughWeb, "delete", number);
                    invalidateRows();
                    SyncJob.syncSoon(this);
                    runOnUiThread(() -> { toast(invite ? "Invitation declined" : "Request deleted"); inbox(); });
                }, "fluid-request-delete").start(), reopen),
            () -> {
                blockChat(number);
                requestOnWeb(throughWeb, "block", number);
                toast(name + " is blocked");
                inbox();
            },
            () -> {
                blockChat(number);
                boolean system = phone && MessageRequests.systemBlock(this, number);
                requestOnWeb(throughWeb, "report", number);
                toast(phone ? (system ? "Blocked here and in Android's blocked numbers" : "Blocked. To block in Android too, make "
                    + "FluidMessages your texting app.") : throughWeb && format.family() == MessageProtocol.MATRIX
                    ? "Blocked and reported to the chat service" : name + " is blocked");
                inbox();
            });
    }

    private void blockChat(String number) {
        if (!list("blocked").contains(number)) toggleAddress("blocked", number);
        MessageRequests.decide(prefs, number, null);
        SyncJob.syncSoon(this);
    }

    /** A request that came through FluidMessages Web is answered there too: invites, and blocking on the server. */
    private void requestOnWeb(boolean throughWeb, String action, String number) {
        if (!throughWeb) return;
        new Thread(() -> {
            try { GatewayClient.post(prefs, "requests/" + action, new JSONObject().put("address", number)); }
            catch (Exception ignored) {}
        }, "fluid-request-web").start();
    }

    private MessageProtocol savedRoute(String conversation) {
        String saved = prefs.getString("protocolRoute." + conversation, "");
        return saved.isEmpty() ? null : MessageProtocol.parse(saved);
    }

    private boolean addSampleMessage(String[] contact, List<ChatLine> replies, String author, OutgoingMessage message,
                                     MessageProtocol via) {
        // Sample attachments stay on this device and in memory only.
        var attachment = message.getAttachment();
        Uri photo = message.getPhoto();
        var other = attachment != null && attachment.isFile() && photo == null ? attachment : null;
        // Samples use the same fallback text as live chats, so quotes and reactions render identically.
        String body = message.fallbackBody();
        if (body.isBlank()) return false;
        var relation = message.getRelation();
        String target = relation != null && relation.getKind() == RelationKind.REACTION ? relation.getTargetId() : null;
        String id = "reply-" + replies.size();
        replies.add(new ChatLine(id, body, "", author == null, "",
            DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date()), author, target, photo, via, other));
        conversationScreen.setAnimatedId(id);
        showSampleLines(contact, replies);
        if (author == null) feedback(root);
        else if (sampleChatMuteEnds("demo:" + contact[0]) < 0) MessageFeedback.play(this, prefs, true);
        return true;
    }

    private void forwardSample(String message, Attachment attachment) {
        String[] names = Arrays.stream(SAMPLES).map(contact -> contact[0]).toArray(String[]::new);
        SecurityDialogs.options(this, prefs, "Forward to a sample conversation", "", Arrays.asList(names), which -> {
            sampleChat(SAMPLES[which]);
            conversationScreen.setDraft(message);
            conversationScreen.setDraftAttachment(attachment);
        });
    }

    private void confirmDeleteSet(int count, Runnable delete) {
        SecurityDialogs.page(this, prefs, "Delete these " + count + " photos and videos?", "This removes them from this device.",
            "Delete all " + count, delete, "Cancel", null, true);
    }

    private void confirmDelete(Runnable delete) {
        SecurityDialogs.page(this, prefs, "Delete this message?", "This removes the message from this device.",
            "Delete for me", delete, "Cancel", null, true);
    }

    private String sampleTime(String[] contact) {
        return contact == SAMPLES[0] ? "9:41 AM" : contact == SAMPLES[1] ? "2:00 PM" : "6:26 PM";
    }

    private String withTime(String date, String clock) {
        return prefs.getBoolean("exactTimes", false) && !date.equals(clock) ? date + " " + clock : date;
    }

    private void showSampleLines(String[] contact, List<ChatLine> replies) {
        var formats = sampleFormats(contact);
        boolean combined = prefs.getBoolean("combineProtocols", false);
        var lines = sampleLines(contact, replies);
        conversationScreen.setLines(formats.size() <= 1 || combined ? lines : lines.stream().filter(line ->
            (line.getFormat() == null ? MessageProtocol.SMS : line.getFormat()).family() == activeProtocol.family()).toList());
    }

    private List<ChatLine> sampleLines(String[] contact, List<ChatLine> replies) {
        List<ChatLine> messages = new ArrayList<>();
        var members = sampleMembers(contact);
        messages.add(new ChatLine("incoming", contact[2], contact[4], false, "", sampleTime(contact), members.get(0)));
        if (members.size() > 1) {
            var answers = SampleInbox.groupReplies(contact[0]);
            messages.add(new ChatLine("group-answer", answers.getFirst(), "", false, "", "6:28 PM", members.get(1)));
            messages.add(new ChatLine("group-time", answers.getSecond(), "", false, "", "6:31 PM", members.get(2)));
        }
        if (!contact[3].isEmpty()) {
            messages.add(new ChatLine("sent", contact[3], "", true, "", members.size() > 1 ? "6:34 PM" : "2:01 PM"));
        }
        if (contact[0].equals("#radio-club")) {
            // IRC samples show channel events and /me actions the way the IRC layout draws them.
            messages.add(0, new ChatLine("irc-join", "orbital joined", contact[4], false, "", "6:58 PM", null, null, null,
                MessageProtocol.IRC, null, true));
            messages.add(new ChatLine("irc-action", "/me tunes the dipole for 20 meters", "", false, "", "7:03 PM", "kestrel"));
        }
        if (contact[0].equals("Nora Patel")) {
            // A chat setting notice, shown locally as the outlined note a real announcement gets.
            messages.add(new ChatLine("demo-notice", ExtrasKt.timerNoticeText(86400), "", true, "", "2:03 PM"));
            messages.add(new ChatLine("demo-quote", "Reply to “Did you want the window seat?”\n\nOnly if you don’t mind.", "", true, "", "2:04 PM"));
            messages.add(new ChatLine("demo-reaction", "Loved “Only if you don’t mind.”", "", false, "", "2:05 PM", contact[0], "demo-quote"));
            messages.add(new ChatLine("demo-forward", "Forwarded “Boarding starts at 4 PM.” by “Station Updates”", "", false, "", "2:09 PM", contact[0]));
        }
        if (contact[0].equals("Cameron Reed") || contact[0].equals("Photo Walk")) {
            boolean groupPhoto = contact[0].equals("Photo Walk");
            int drawable = groupPhoto ? R.drawable.sample_lakeside : R.drawable.sample_pottery;
            Uri photo = Uri.parse("android.resource://" + getPackageName() + "/" + drawable);
            messages.add(new ChatLine("demo-photo", groupPhoto ? "The lake just before sunset." :
                "Both mugs made it home in one piece!", "", false, "", "6:37 PM", "Cameron Reed", null, photo));
            if (groupPhoto) {
                // A second picture in the same minute: the two show as one set (MediaSets.kt).
                Uri second = Uri.parse("android.resource://" + getPackageName() + "/" + R.drawable.sample_pottery);
                messages.add(new ChatLine("demo-photo-2", "Photo", "", false, "", "6:37 PM", "Cameron Reed", null, second));
            }
        }
        if (contact[0].equals("Maya Chen")) {
            messages.add(0, new ChatLine("maya-rcs", "I can send you the event poster here.", "Yesterday", false,
                "", "4:20 PM", contact[0], null, null, MessageProtocol.RCS));
            messages.add(0, new ChatLine("maya-matrix", "The library has a quiet room we can borrow.", "Yesterday", false,
                "", "2:40 PM", contact[0], null, null, MessageProtocol.MATRIX));
            messages.add(0, new ChatLine("maya-xmpp", "I’m on the earlier train this week.", "Yesterday", false,
                "", "1:12 PM", contact[0], null, null, MessageProtocol.XMPP));
            messages.add(0, new ChatLine("maya-email", "I sent the confirmation to the whole team.", "Monday", false,
                "", "5:10 PM", contact[0], null, null, MessageProtocol.EMAIL));
        }
        sampleCards(contact, messages);
        messages.addAll(replies);
        Set<String> hidden = hiddenSampleMessages.getOrDefault("demo:" + contact[0], Set.of());
        messages.removeIf(line -> hidden.contains(line.getId()));
        return messages;
    }

    /**
     * The sample's cards and message features, built with the same text a real chat sends, so they draw and answer the
     * same way: a link preview, an edit, a voice message, a disappearing message, reactions, a poll, an event with
     * RSVPs, a game, and invisible ink. Answering them only adds practice replies on this screen.
     */
    private void sampleCards(String[] contact, List<ChatLine> messages) {
        String name = contact[0];
        switch (name) {
            case "Jordan Ellis" -> {
                LinkPreviews.sample(new LinkPreview(SampleInbox.LINK, SampleInbox.LINK_TITLE, SampleInbox.LINK_ABOUT,
                    "android.resource://" + getPackageName() + "/" + R.drawable.sample_lakeside, SampleInbox.LINK_SITE));
                String link = "Here’s the loop we talked about: " + SampleInbox.LINK;
                messages.add(new ChatLine("jordan-link", link, "", false, "", "2:02 PM", name));
                messages.add(new ChatLine("jordan-love", SmsReaction.LOVE.sms(link, false), "", true, "", "2:03 PM", null, "jordan-link"));
                messages.add(new ChatLine("jordan-laugh", SmsReaction.LAUGH.sms(contact[3], false), "", false, "", "2:03 PM", name, "sent"));
                String plan = "Meet at 7:30 at the north lot?";
                messages.add(new ChatLine("jordan-plan", plan, "", false, "", "2:05 PM", name));
                messages.add(new ChatLine("jordan-edit", ExtrasKt.editText(plan, "Meet at 8 at the north lot? The gate opens late."),
                    "", false, "", "2:06 PM", name));
                Uri voice = Uri.parse("android.resource://" + getPackageName() + "/" + R.raw.sample_voice);
                messages.add(new ChatLine("jordan-voice", AttachmentKind.VOICE.getLabel(), "", false, "", "2:08 PM", name, null, null,
                    null, new Attachment(AttachmentKind.VOICE, voice, "Voice message", "audio/wav", -1, 4_000)));
                messages.add(new ChatLine("jordan-gone", "The parking pass is on the dashboard. This one disappears tomorrow.", "", false,
                    "", "2:10 PM", name, null, null, null, null, false, false, System.currentTimeMillis() + 20 * 3_600_000L));
            }
            case "Weekend Plans" -> {
                var members = sampleMembers(contact);
                String pollText = SampleInbox.pollText();
                messages.add(new ChatLine("wp-poll", pollText, "", false, "", "6:40 PM", members.get(0)));
                var poll = RichCardsKt.parsePoll(pollText);
                if (poll != null) {
                    messages.add(new ChatLine("wp-vote-1", RichCardsKt.voteText(poll, 1), "", false, "", "6:41 PM", members.get(1)));
                    messages.add(new ChatLine("wp-vote-2", RichCardsKt.voteText(poll, 0), "", false, "", "6:42 PM", members.get(2)));
                }
                var start = Calendar.getInstance();
                int days = (Calendar.SATURDAY - start.get(Calendar.DAY_OF_WEEK) + 7) % 7;
                start.add(Calendar.DAY_OF_YEAR, days == 0 ? 7 : days);
                start.set(Calendar.HOUR_OF_DAY, 12);
                start.set(Calendar.MINUTE, 0);
                start.set(Calendar.SECOND, 0);
                start.set(Calendar.MILLISECOND, 0);
                var event = new CalendarEvent("Lake picnic", start.getTimeInMillis(), start.getTimeInMillis() + 3 * 3_600_000L, false,
                    "Willow Point, North Lake", "Bring a blanket and something to share.");
                messages.add(new ChatLine("wp-event", RichCardsKt.eventText(event), "", false, "", "6:45 PM", members.get(2)));
                messages.add(new ChatLine("wp-rsvp-1", RichCardsKt.rsvpText(event, Rsvp.GOING), "", false, "", "6:46 PM", members.get(0)));
                messages.add(new ChatLine("wp-rsvp-2", RichCardsKt.rsvpText(event, Rsvp.MAYBE), "", false, "", "6:47 PM", members.get(1)));
                messages.add(new ChatLine("wp-love", SmsReaction.LOVE.sms(contact[3], false), "", false, "", "6:48 PM", members.get(1), "sent"));
            }
            case "Cameron Reed" -> messages.add(new ChatLine("cr-game", GamesKt.gameText(GameKind.TIC_TAC_TOE, "kiln0ttt", true,
                List.of("5"), "I took the middle square. Your move!", false), "", false, "", "6:40 PM", name));
            case "Nora Patel" -> messages.add(new ChatLine("np-ink", ExtrasKt.effectText(
                "The surprise party is at the boathouse on Friday. Don’t tell Sam!", MessageEffect.INVISIBLE_INK), "", false, "", "2:12 PM", name));
            case "Amir Nasser" -> messages.add(new ChatLine("an-account", "I’m writing from my work account this week.", "", false,
                "", "2:15 PM", name));
            default -> {}
        }
    }

    private void animateIn(View view, int offset) {
        int speed = bounded("speed", 220, 0, 800);
        // A chat sliding in from the side doesn't also rise.
        if (pageSlide != null) return;
        if (speed == 0 || !android.animation.ValueAnimator.areAnimatorsEnabled()) return;
        view.setTranslationY(dp(offset));
        view.setAlpha(.35f);
        view.animate().translationY(0).alpha(1).setDuration(speed)
            .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }

    private void requestSmsRole() {
        startActivityForResult(getSystemService(RoleManager.class).createRequestRoleIntent(RoleManager.ROLE_SMS), ROLE);
    }

    /**
     * Android 15 and later block the default SMS role for apps installed from a downloaded APK
     * ("App was denied access to default SMS app") until the user allows restricted settings.
     */
    private void smsRoleBlocked() {
        SecurityDialogs.page(this, prefs, "Couldn't become your texting app",
            "If Android said FluidMessages was denied access, it's because the app was installed from a "
                + "downloaded file. To allow it:\n\n1. Open App info.\n2. Tap ⋮ in the top corner, then "
                + "Allow restricted settings, and confirm.\n3. Come back and tap " + TextingGate.ALLOW + " again.\n\n"
                + "If you don't see Allow restricted settings, try making FluidMessages your texting app once first, then check again.",
            "Open App info", () -> {
                try {
                    startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
                } catch (RuntimeException error) { toast("Open Settings → Apps → FluidMessages"); }
            }, "Not now", null);
    }

    /** The emergency erase passcode: typed anywhere a passcode is asked for, it erases everything at once. */
    private boolean distress(String code) {
        if (!Privacy.hasCode(prefs, DISTRESS) || !Privacy.checkCode(prefs, DISTRESS, code)) return false;
        Resets.eraseEverything(this);
        return true;
    }

    static final String DISTRESS = "distress";
    /** Whether changing a chat's disappearing timer or encryption sends a short notice to the other person. */
    static final String ANNOUNCE_SETTINGS = "announceSettings";

    private void inbox() {
        if (textingGated()) return;
        if (folder.equals(HIDDEN_FOLDER) && !Privacy.vaultOpen() && !emptyHidden) folder = "Inbox";
        // A filter turned off in Settings → Inbox filters goes back to Inbox.
        if (!folder.equals(HIDDEN_FOLDER) && !InboxFilters.menu(InboxFilters.read(prefs), Set.of("SMS", "MATRIX", "XMPP", "EMAIL", "IRC", "TELEGRAM")).contains(folder)) folder = "Inbox";
        render("inbox");
        prefs.edit().putString("lastTab", "messages").apply();
        buildInbox();
    }

    /** The chat list, built into root: the whole screen, or the list beside an open chat when there's room (two panes). */
    private void buildInbox() {
        // An internet account alone is enough to start chats, with texting off.
        boolean connected = texts() || GatewayClient.hasRoutes(prefs) || !reachableProtocols(true).isEmpty();
        inboxScreen = new InboxScreen(root, prefs, false, connected, folder, filter,
            query -> { filter = query; scheduleInboxSearch(); }, this::settings, this::chooseFolder,
            connected ? this::compose : this::sampleInbox, () -> turnOnTexting(this::inbox), this::openThread,
            key -> conversationMenu(threadAddress(key), textThread(key)), key -> contactDetails(threadAddress(key), threadAddress(key), this::inbox), null,
            connected ? this::phone : null, inboxFolders(), tabCounts);
        // The counts themselves update once the inbox has loaded.
        tabCounts.setShown(prefs.getBoolean(TabBadges.PREF, true));
        // Swipe a row for Unread or Pin, or the other way for Archive or Mute: the same as its menu's choices.
        if (connected) {
            inboxScreen.setMarkedUnread(key -> MarkedUnread.has(prefs, threadAddress(key)));
            inboxScreen.setSwipe((key, action) -> threadSwipe(threadAddress(key), action));
        }
        if (Privacy.decoyMode(prefs)) inboxScreen.setTitleHold(this::endDecoyMode);
        if (folder.equals(HIDDEN_FOLDER) && Privacy.vaultOpen()) {
            // Filters inside the open private folder apply to its chats only.
            var filters = new ArrayList<>(InboxFilters.menu(InboxFilters.read(prefs), menuServices != null ? menuServices : guessedServices()));
            inboxScreen.setPrivateFilter(privateFilter);
            inboxScreen.setPrivateFilters(filters);
            inboxScreen.setPickPrivateFilter(choice -> { privateFilter = choice; inbox(); });
        }
        // Messages → Chats | Communities, in the real inbox only: not decoy mode or the private folder.
        boolean offered = connected && !Privacy.decoyMode(prefs) && !folder.equals(HIDDEN_FOLDER);
        communitiesShowing = offered && "communities".equals(prefs.getString(Communities.VIEW_PREF, "chats"));
        if (offered) {
            inboxScreen.setCommunitiesOffered(true);
            inboxScreen.setShowingCommunities(communitiesShowing);
            inboxScreen.setServers(communityServers());
            inboxScreen.setCommunitySort(Communities.sort(prefs));
            inboxScreen.setPickView(side -> {
                prefs.edit().putString(Communities.VIEW_PREF, side ? "communities" : "chats").apply();
                communitiesShowing = side;
                fillInbox();
            });
            inboxScreen.setSortChanged(choice -> {
                prefs.edit().putString(Communities.SORT_PREF, choice).apply();
                // FluidMessages Web follows the phone's choice (appearance.communitySort).
                SyncJob.syncSoon(this);
            });
            inboxScreen.setServerAction(this::serverAction);
        }
        if (connected) {
            // Android 13 and later drop every notification until this permission is granted, and it was only ever
            // asked right after choosing FluidMessages as the SMS app. Ask once here too.
            if (!prefs.getBoolean("lock", false) || unlocked) askNotificationsOnce();
            inboxScreen.setResync(this::resync);
            // Connections, in the filter menu once there's an IRC network or a Matrix or XMPP account (not in decoy mode).
            if (!Privacy.decoyMode(prefs) && !PhoneChat.connectionServers(this).isEmpty()) inboxScreen.setConnections(() -> connectionsPage(false));
            if (!communitiesShowing) seedInbox(inboxScreen);
            fillInbox();
        }
        // Ask once, for people who made FluidMessages their SMS app before group MMS used it.
        if (hasRole() && !prefs.getBoolean("askedPhoneNumbers", false)
                && checkSelfPermission(Manifest.permission.READ_PHONE_NUMBERS) != PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putBoolean("askedPhoneNumbers", true).apply();
            requestPermissions(new String[]{Manifest.permission.READ_PHONE_NUMBERS}, 24);
        }
    }

    private String pendingCall;

    /** The Phone tab: favorites, recent calls, contacts, and the keypad, in the same window as Messages. */
    private void phone() {
        if (textingGated()) return;
        render("phone");
        prefs.edit().putString("lastTab", "phone").apply();
        // Opening the Phone tab sees its missed calls; the Messages count stays.
        refreshTabBadges();
        List<String> restrict = null;
        List<String> decoyNames = new ArrayList<>();
        if (Privacy.decoyMode(prefs)) {
            restrict = new ArrayList<>(Privacy.decoyAllowed(prefs));
            for (var row : Privacy.decoys(prefs)) {
                String name = row.optString("address").substring(Privacy.DECOY.length());
                if (!decoyNames.contains(name)) decoyNames.add(name);
            }
        }
        PhoneTab.mount(root, prefs, new PhoneActions() {
            @Override public void messages() { inbox(); }
            @Override public void call(String number) { placeCall(number); }
            @Override public void internetCall(String address, String title, boolean video, String protocol) {
                startCall(address, title, video, protocol);
            }
            @Override public void openChat(String address, String protocol) { chat(address, MessageProtocol.parse(protocol)); }
            @Override public void callUsername(String id, boolean video) { MainActivity.this.callUsername(id, video); }
            @Override public void meeting(List<String> addresses, String title, boolean video) { startMeeting(addresses, title, video); }
            @Override public void allowCallHistory() { requestPermissions(new String[]{Manifest.permission.READ_CALL_LOG}, CALL_LOG_PERMISSION); }
            @Override public void allowContacts() { requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, CALL_LOG_PERMISSION); }
            @Override public String preview(String address) {
                try {
                    for (JSONObject row : messageRows()) {
                        String other = row.optString("address");
                        boolean match = other.equals(address) || SmsStore.validRecipient(other) && SmsStore.validRecipient(address)
                            && PhoneNumberUtils.compare(other, address);
                        if (!match) continue;
                        var format = MessageProtocol.parse(row.optString("protocol"));
                        return Privacy.locked(prefs, address, format) ? "Locked" : row.optString("body");
                    }
                } catch (Exception ignored) {}
                return "";
            }
            @Override public void newContact(String name, List<String> numbers, List<ChatAddress> addresses) {
                contactEditor(new ContactDraft(name, numbers, addresses, "", 0), null, null, false, MainActivity.this::phone);
            }
            @Override public void editContact(String key) { editPhoneContact(key); }
            @Override public void saveWebContacts() { webContactsPage(); }
            @Override public void startChat(String service, String target) { startTypedChat(service, target); }
            @Override public String muteLabel(List<String> keys) { return Mutes.rowLabel(Mutes.endsForAll(prefs, keys)); }
            @Override public void mute(List<String> keys, String name, Runnable done) {
                openMute(keys, name, "All of " + name + "’s chats and numbers.", done);
            }
            @Override public boolean blocked(List<String> keys) { return !keys.isEmpty() && list("blocked").containsAll(keys); }
            @Override public void block(List<String> keys, boolean on) { setBlocked(keys, on); }
        }, false, restrict, decoyNames, tabCounts);
    }

    /** The sample inbox's Phone tab: fictional people and calls on several protocols. Nothing is dialed. */
    private void sampleCalls() {
        render("samplePhone");
        sampleCallsSeen = true;
        refreshTabBadges();
        PhoneTab.mount(root, prefs, new PhoneActions() {
            @Override public void messages() { sampleInbox(); }
            // Sample calls open the real call screen as a pretend call: nothing is dialed, sent, or recorded.
            @Override public void call(String number) {
                String name = PhoneTab.sampleName(number);
                startActivity(CallHub.demo(MainActivity.this, "demo:" + name, name, false, "Phone", Encryption.NONE));
            }
            @Override public void internetCall(String address, String title, boolean video, String protocol) {
                startActivity(CallHub.demo(MainActivity.this, address.startsWith("demo:") ? address : "demo:" + title, title, video, protocol,
                    "SIP".equals(protocol) ? Encryption.IN_TRANSIT : Encryption.END_TO_END));
            }
            @Override public void openChat(String address, String protocol) {
                String name = address.startsWith("demo:") ? address.substring(5) : address;
                for (String[] contact : SAMPLES) {
                    if (contact[0].equals(name) || samplePhone(contact[0]).equals(address)) {
                        var format = MessageProtocol.parse(protocol);
                        var formats = sampleFormats(contact);
                        readSamples.add(contact[0]);
                        sampleChat(contact, formats.contains(format) ? format : formats.get(0));
                        return;
                    }
                }
                toast("Sample contact: there's no sample chat with them");
            }
            @Override public void callUsername(String id, boolean video) {
                startActivity(CallHub.demo(MainActivity.this, "demo:" + id, id, video, "Matrix", Encryption.END_TO_END));
            }
            @Override public void meeting(List<String> addresses, String title, boolean video) {
                startActivity(CallHub.demo(MainActivity.this, "demo:" + title, title, video, "Meeting link", Encryption.IN_TRANSIT));
            }
            @Override public void allowCallHistory() {}
            @Override public void allowContacts() {}
            @Override public String preview(String address) {
                String name = address.startsWith("demo:") ? address.substring(5) : address;
                for (String[] contact : SAMPLES) if (contact[0].equals(name) || samplePhone(contact[0]).equals(address)) return contact[3];
                return "";
            }
            // Sample contacts open the real editor, and nothing is saved.
            @Override public void newContact(String name, List<String> numbers, List<ChatAddress> addresses) {
                contactEditor(new ContactDraft(name, numbers, addresses, "", 0), null, null, true, MainActivity.this::sampleCalls);
            }
            @Override public void editContact(String key) {}
            @Override public void saveWebContacts() {}
            @Override public void startChat(String service, String target) { toast("Sample contact: nothing is sent"); }
            @Override public String muteLabel(List<String> keys) { return keys.isEmpty() ? "" : Mutes.rowLabel(sampleMuteEnds(keys.get(0))); }
            @Override public void mute(List<String> keys, String name, Runnable done) {
                if (!keys.isEmpty()) openSampleMute(keys.get(0), name, done);
            }
            // Sample people block on this screen only; nothing is saved.
            @Override public boolean blocked(List<String> keys) {
                return !keys.isEmpty() && keys.stream().allMatch(key -> sampleBlocked(key.replaceFirst("^demo:", "")));
            }
            @Override public void block(List<String> keys, boolean on) {
                for (String key : keys) setSampleBlocked(key.replaceFirst("^demo:", ""), on);
            }
        }, true, null, List.of(), tabCounts);
    }

    private String meetingServer() { return prefs.getString("meetingServer", "meet.jit.si"); }

    private void startMeeting(String key, boolean video) { startMeeting(List.of(key), threadTitle(key), video); }

    /**
     * Starts a meeting-link call: you pick the service (Zoom, Jitsi Meet, and any others turned on), then which chat
     * gets the link (any way you can message them), or not to send it at all, and then the meeting opens.
     */
    private void startMeeting(List<String> addresses, String name, boolean video) {
        if (callBlocked(Calling.Method.MEETING)) return;
        MeetingPages.start(this, prefs, (video ? "Video meeting with " : "Meeting with ") + name,
            (service, link) -> sendMeeting(addresses, video, service, link));
    }

    private void sendMeeting(List<String> addresses, boolean video, MeetingService service, String link) {
        record Route(String address, MessageProtocol format) {}
        List<Route> routes = new ArrayList<>();
        List<String[]> items = new ArrayList<>();
        for (String address : addresses) for (var format : formats(address)) {
            // No meeting links into IRC unless they're turned on for IRC (IrcCalls).
            if (!IrcCalls.meetingRoute(format, IrcCalls.allowed(prefs))) continue;
            routes.add(new Route(address, format));
            String target = address;
            for (var item : GatewayClient.links(prefs, address)) {
                if (MessageProtocol.parse(item.optString("protocol")) == format) target = item.optString("target", address);
            }
            items.add(new String[]{"Send with " + format.label, target});
        }
        items.add(new String[]{"Copy the link instead", "Paste it wherever you like"});
        items.add(new String[]{"Don't send the link", "Just open the meeting"});
        Runnable open = () -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(MeetingLinks.joinLink(service, video, link)))
                    .addCategory(Intent.CATEGORY_BROWSABLE));
            } catch (ActivityNotFoundException error) { toast("No browser is available to join the call"); }
        };
        SecurityDialogs.options(this, prefs, "Send the " + service.getLabel() + " link",
            "They join by tapping the link, in a browser or the " + service.getLabel() + " app. " + service.getPrivacy(),
            items.stream().map(item -> item[0] + " · " + item[1]).toList(), index -> {
                if (index < routes.size()) {
                    var route = routes.get(index);
                    sendRouted(route.format(), new OutgoingMessage(route.address(), route.address().startsWith("mms:")
                        ? groupNumbers(route.address()) : List.of(route.address()),
                        MeetingLinks.text(service, video, link), null, prefs.getInt("sim", -1), null));
                } else if (index == routes.size()) {
                    getSystemService(android.content.ClipboardManager.class)
                        .setPrimaryClip(android.content.ClipData.newPlainText("Meeting link", link));
                    toast("Meeting link copied");
                }
                open.run();
            });
    }

    private boolean meetingLinks() { return Calling.allowed(prefs, Calling.Method.MEETING); }

    /** Settings → Accounts and calls → Calls, kept short: ways to call, SIP when it's on, recording, and recent calls. */
    private void callsSettings() {
        render("calls");
        heading("Calls", "Back", this::settings);
        List<SettingsAction> allowed = new ArrayList<>();
        for (var method : Calling.Method.values()) {
            boolean on = Calling.allowed(prefs, method);
            if (TorRoute.holdsCalls(prefs, method)) { allowed.add(action(method.label, "Off while Connect through Tor is on", this::torSettings)); continue; }
            allowed.add(toggleRow(method.label, method.detail, on, () -> {
                Calling.set(prefs, method, !on);
                DirectProtocols.restart(this);
                SipAgent.sync(this);
                callsSettings();
            }));
        }
        List<SettingsSection> sections = new ArrayList<>();
        sections.add(new SettingsSection("Ways to call · separate from messaging", allowed));
        if (Calling.allowed(prefs, Calling.Method.SIP)) {
            var sip = Calling.sipAccount(prefs);
            List<SettingsAction> rows = new ArrayList<>();
            rows.add(action("SIP account", sip == null ? "Not set up · your SIP provider gives you the details"
                : sip.optString("uri").replaceFirst("^sip:", ""), this::editSipAccount));
            if (sip != null) rows.add(action("Receive SIP calls", receiveLabel() + " · " + SipAgent.status(), this::chooseSipReceive));
            sections.add(new SettingsSection("SIP", rows));
        }
        List<SettingsAction> more = new ArrayList<>();
        if (meetingLinks()) more.add(action("Meeting links", MeetingPages.summary(prefs) + " · services, your saved links, and the Jitsi server",
            this::meetingLinksSettings));
        more.add(action("Call recording", CallRecordings.allowed(prefs) ? "On · where recordings are saved" : "Off", this::recordingSettings));
        boolean phoneCalls = prefs.getBoolean("showPhoneCalls", true);
        more.add(toggleRow("Show regular phone calls in Recents", "Next to internet calls in the Phone tab", phoneCalls, () -> {
            prefs.edit().putBoolean("showPhoneCalls", !phoneCalls).apply();
            callsSettings();
        }));
        sections.add(new SettingsSection("More", more));
        SettingsPages.mount(root, prefs, sections);
    }

    private String receiveLabel() {
        return switch (SipAgent.mode(prefs)) {
            case SipAgent.OFF -> "Off";
            case SipAgent.ALWAYS -> "Always";
            default -> "While FluidMessages is open";
        };
    }

    private void chooseSipReceive() {
        String[] modes = {SipAgent.OFF, SipAgent.OPEN, SipAgent.ALWAYS};
        String[] labels = {"Off · you can still make SIP calls", "While FluidMessages is open",
            "Always · uses a little more battery and shows an ongoing notification"};
        SecurityDialogs.options(this, prefs, "Receive SIP calls", "", Arrays.asList(labels), which -> {
            prefs.edit().putString("sip.receive", modes[which]).apply();
            DirectProtocols.restart(this);
            SipAgent.sync(this);
            callsSettings();
        });
    }

    private void recordingSettings() {
        render("recording");
        heading("Call recording", "Back", this::callsSettings);
        boolean recording = CallRecordings.allowed(prefs);
        List<SettingsAction> record = new ArrayList<>();
        record.add(toggleRow("Allow recording calls", "Adds a Record button on Matrix, XMPP, and SIP calls. Android doesn't let "
            + "apps record regular phone calls.", recording, () -> {
                prefs.edit().putBoolean("recordCalls", !recording).apply();
                recordingSettings();
            }));
        List<SettingsSection> sections = new ArrayList<>();
        sections.add(new SettingsSection("Recording", record));
        if (recording) {
            boolean announce = prefs.getBoolean("announceRecording", true);
            List<SettingsAction> saving = new ArrayList<>();
            saving.add(toggleRow("Tell them when you record", "Sends “I started recording this call” in the chat (Matrix and XMPP)",
                announce, () -> { prefs.edit().putBoolean("announceRecording", !announce).apply(); recordingSettings(); }));
            for (boolean video : new boolean[]{false, true}) {
                saving.add(action(video ? "Save video calls to" : "Save voice calls to",
                    CallRecordings.describe(prefs, video), () -> chooseRecordingPlace(video)));
            }
            int kept = CallRecordings.inApp(this).size();
            if (kept > 0) saving.add(action("Recordings kept in FluidMessages", kept + (kept == 1 ? " recording" : " recordings"),
                this::recordingsPage));
            sections.add(new SettingsSection("Saving", saving));
            sections.add(new SettingsSection("Be fair", List.of(new SettingsAction("Ask first",
                "Let everyone on the call know before you record. In some places it's against the law not to.", () -> {}, true, null))));
        }
        SettingsPages.mount(root, prefs, sections);
    }

    private static final int RECORDING_FOLDER = 43;
    private boolean pickingVideoFolder;

    /** Where recordings go: the phone's standard folder, only inside FluidMessages, or any folder you pick. */
    private void chooseRecordingPlace(boolean video) {
        String folder = video ? "Movies" : "Recordings";
        String current = CallRecordings.destination(prefs, video);
        List<String[]> items = List.of(
            new String[]{(CallRecordings.DEVICE.equals(current) ? "✓ " : "") + "Your phone's " + folder + " folder",
                folder + "/FluidMessages · other apps like Files and Gallery can open them"},
            new String[]{(CallRecordings.APP.equals(current) ? "✓ " : "") + "Only inside FluidMessages",
                "Private to this app · find them in Recordings kept in FluidMessages"},
            new String[]{(current.startsWith(CallRecordings.TREE) ? "✓ " : "") + "Choose a folder…",
                current.startsWith(CallRecordings.TREE) ? "Now: " + CallRecordings.describe(prefs, video)
                    : "Any folder, including an SD card or a folder your cloud app syncs"});
        SecurityDialogs.chooseOne(this, prefs, video ? "Save video calls to" : "Save voice calls to", "", items, index -> {
            if (index == 2) {
                pickingVideoFolder = video;
                try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), RECORDING_FOLDER); }
                catch (ActivityNotFoundException error) { toast("No file manager is available to choose a folder"); }
                return;
            }
            prefs.edit().putString(video ? "recordings.video" : "recordings.audio", index == 0 ? CallRecordings.DEVICE : CallRecordings.APP).apply();
            recordingSettings();
        });
    }

    /** Recordings kept only inside FluidMessages: tap to play, share, or delete. */
    private void recordingsPage() {
        render("recordings");
        heading("Call recordings", "Back", this::recordingSettings);
        List<SettingsAction> rows = new ArrayList<>();
        for (var file : CallRecordings.inApp(this)) {
            String size = android.text.format.Formatter.formatShortFileSize(this, file.length());
            rows.add(action(file.getName().replaceFirst("\\.webm$", ""), size + " · tap to play, share, or delete", () ->
                SecurityDialogs.options(this, prefs, file.getName(), "", List.of("Play", "Share", "Delete"), which -> {
                    var uri = androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".backup-files", file);
                    String type = file.getName().startsWith("Video") ? "video/webm" : "audio/webm";
                    try {
                        if (which == 0) startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                        else if (which == 1) startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType(type)
                            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share recording"));
                        else SecurityDialogs.page(this, prefs, "Delete this recording?", "It can't be recovered.", "Delete", () -> {
                                if (!file.delete()) toast("Couldn't delete it");
                                recordingsPage();
                            }, "Cancel", null, true);
                    } catch (ActivityNotFoundException error) { toast("No app on this phone can open it"); }
                })));
        }
        if (rows.isEmpty()) rows.add(new SettingsAction("No recordings", "", () -> {}, true, null));
        SettingsPages.mount(root, prefs, List.of(new SettingsSection("Kept inside FluidMessages", rows)));
    }

    /** The SIP account: from your provider, including a secure WebSocket address for calling from the app. */
    private void editSipAccount() {
        var current = Calling.sipAccount(prefs);
        String[][] fields = {{"uri", "SIP address", "name@sip.example.com"}, {"password", "Password", ""},
            {"ws", "WebSocket address", "wss://sip.example.com:7443"}, {"user", "Username (if different)", ""},
            {"domain", "Domain for calling numbers (optional)", "sip.example.com"}, {"display", "Your name (optional)", ""}};
        List<String[]> form = new ArrayList<>();
        for (String[] field : fields) form.add(new String[]{field[1], field[0].equals("password") || current == null ? "" : current.optString(field[0]),
            field[0].equals("password") && current != null ? "Leave blank to keep" : field[2], field[0].equals("password") ? "password"
            : field[0].equals("uri") || field[0].equals("ws") ? "uri" : "text"});
        SecurityDialogs.form(this, prefs, "SIP account", "Your SIP provider gives you these. Calls from the app need a provider that "
            + "accepts secure WebSocket connections (wss://).", form, "Save", current != null ? "Remove" : null, values -> {
            try {
                var account = new JSONObject();
                for (int i = 0; i < fields.length; i++) account.put(fields[i][0], values[i].trim());
                if (account.optString("password").isEmpty() && current != null) account.put("password", current.optString("password"));
                String uri = account.optString("uri");
                if (!uri.startsWith("sip:")) uri = "sip:" + uri;
                account.put("uri", uri);
                if (!uri.matches("sip:[^@\\s]+@[A-Za-z0-9.-]+(:[0-9]+)?") || !account.optString("ws").matches("wss://\\S+")) {
                    return "Enter a SIP address like name@sip.example.com and a wss:// address.";
                }
                if (account.optString("domain").isEmpty()) account.put("domain", uri.substring(uri.indexOf('@') + 1));
                Calling.saveSipAccount(prefs, account);
                callsSettings();
                return null;
            } catch (Exception error) { return "Couldn't save the SIP account."; }
        }, () -> { Calling.saveSipAccount(prefs, null); callsSettings(); });
    }

    /** Settings → Accounts and calls → Calls → Meeting links: each service on or off, your saved links, and the Jitsi server. */
    private void meetingLinksSettings() {
        render("meetingLinks");
        heading("Meeting links", "Calls", this::callsSettings);
        SettingsPages.mount(root, prefs, MeetingPages.settingsSections(this, prefs, this::meetingLinksSettings, this::chooseMeetingServer));
    }

    private void chooseMeetingServer() {
        SecurityDialogs.form(this, prefs, "Jitsi server", "Jitsi Meet works in any browser and the free Jitsi app, with no account. "
            + "Use meet.jit.si, or your own Jitsi server. The meeting server can see who joins.",
            List.<String[]>of(new String[]{"Jitsi server", meetingServer(), "meet.jit.si", "uri"}), "Save", null, values -> {
                String value = values[0].trim().replaceFirst("^https?://", "").replaceAll("/+$", "");
                if (!value.matches("[A-Za-z0-9.-]{3,253}(:[0-9]{1,5})?")) return "Enter a server name like meet.jit.si.";
                prefs.edit().putString("meetingServer", value).apply();
                meetingLinksSettings();
                return null;
            }, null);
    }

    /** A username from the keypad: @name:server is Matrix, sip:name@host is SIP, and name@server is XMPP. */
    private void callUsername(String id, boolean video) {
        Calling.Method method = id.startsWith("sip:") ? Calling.Method.SIP : id.startsWith("@") ? Calling.Method.MATRIX : Calling.Method.XMPP;
        if (callBlocked(method)) return;
        if (id.startsWith("sip:")) { startCall(id, id.substring(4), false, "SIP"); return; }
        if (id.startsWith("@")) { callMatrixUser(id, video); return; }
        if (!DirectProtocols.on(prefs, MessageProtocol.XMPP)) {
            toast("XMPP calls need XMPP connected from this phone, in Settings → Accounts and calls → Accounts");
            return;
        }
        new Thread(() -> {
            try {
                var route = DirectProtocols.routeForTarget(this, MessageProtocol.XMPP, id.toLowerCase(java.util.Locale.ROOT));
                String address = route != null ? route.getString("address") : "xmpp-" + Integer.toHexString(id.toLowerCase(java.util.Locale.ROOT).hashCode());
                if (route == null) DirectProtocols.link(this, address, MessageProtocol.XMPP, id, id, false);
                runOnUiThread(() -> startCall(address, id, video, "XMPP"));
            } catch (Exception error) { runOnUiThread(() -> toast(error.getMessage() == null ? "Couldn't reach " + id : error.getMessage())); }
        }, "fluid-call-xmpp").start();
    }

    /** Calls a Matrix username from the keypad, linking a chat with them first when there isn't one yet. */
    private void callMatrixUser(String id, boolean video) {
        if (!DirectProtocols.on(prefs, MessageProtocol.MATRIX) && !GatewayClient.hasAccount(prefs, MessageProtocol.MATRIX)) {
            toast("Add a Matrix account in Settings → Accounts first");
            return;
        }
        toast("Connecting to " + id + "…");
        new Thread(() -> {
            String address = null;
            for (var route : GatewayClient.allRoutes(prefs)) {
                if (MessageProtocol.parse(route.optString("protocol")) == MessageProtocol.MATRIX
                        && (id.equalsIgnoreCase(route.optString("target")) || id.equalsIgnoreCase(route.optString("title")))) {
                    address = route.optString("address");
                }
            }
            try {
                if (address == null) {
                    address = "mx-" + Integer.toHexString(id.toLowerCase(java.util.Locale.ROOT).hashCode());
                    if (DirectProtocols.on(prefs, MessageProtocol.MATRIX)) DirectProtocols.link(this, address, MessageProtocol.MATRIX, id, id, false);
                    else {
                        GatewayClient.link(prefs, address, MessageProtocol.MATRIX, id, id, false);
                        GatewayClient.refresh(this, prefs);
                    }
                }
                String target = address;
                runOnUiThread(() -> startActivity(CallHub.screen(this, target, id, video, null)));
            } catch (Exception error) {
                runOnUiThread(() -> toast(error.getMessage() == null ? "Couldn't reach " + id : error.getMessage()));
            }
        }, "fluid-call-user").start();
    }

    /** Starts an internet call. For SIP, target is a phone number or SIP address dialed through your provider. */
    private void startCall(String target, String title, boolean video, String protocol) {
        if (callBlocked(Calling.method(protocol))) return;
        if ("SIP".equals(protocol)) {
            if (!Calling.sipReady(prefs)) { toast("Add a SIP account in Settings → Accounts and calls → Calls"); return; }
            startActivity(CallHub.screen(this, target, title, false, null, "SIP").putExtra("sipTarget", Calling.sipTarget(prefs, target)));
            return;
        }
        startActivity(CallHub.screen(this, target, title, video, null, protocol));
    }

    /** Says why a call can't start: every way to call is off, or just this one. */
    private boolean callBlocked(Calling.Method method) {
        if (Calling.allowed(prefs, method)) return false;
        if (TorRoute.holdsCalls(prefs, method)) toast(TorRoute.CALLS_HELD);
        else if (!Calling.anyAllowed(prefs)) toast(Calling.CALLS_OFF);
        else toast(method.label + " calls are turned off in Settings → Calls");
        return true;
    }

    private void readOnlyNotice() {
        SecurityDialogs.page(this, prefs, "Sending is off",
            "Every chat service is turned off, so FluidMessages is read-only: you can read your chats, but nothing is sent. "
                + "Turn a chat service back on in Settings → Chat services.",
            "Open settings", this::protocolSettings, "Close", null);
    }

    /** Places a phone-network call through Android's call screen, or opens the dialer if calling isn't allowed. */
    private void placeCall(String number) {
        if (number == null || number.isBlank()) return;
        if (!Calling.allowed(prefs, Calling.Method.PHONE)) {
            // Phone calls are turned off: use SIP for the number when it's set up.
            if (Calling.sipReady(prefs)) startCall(number, threadTitle(number), false, "SIP");
            else toast(Calling.anyAllowed(prefs) ? "Phone calls are turned off in Settings → Calls" : Calling.CALLS_OFF);
            return;
        }
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            pendingCall = number;
            requestPermissions(new String[]{Manifest.permission.CALL_PHONE}, CALL_PERMISSION);
            return;
        }
        try { startActivity(new Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null))); }
        catch (RuntimeException error) { dialContact(number); }
    }

    private static final int CALL_PERMISSION = 25;
    private static final int CALL_LOG_PERMISSION = 26;

    private Set<String> list(String key) { return addressList(prefs, key); }

    static Set<String> addressList(SharedPreferences prefs, String key) {
        Set<String> values = new LinkedHashSet<>();
        try {
            JSONArray array = new JSONArray(prefs.getString(key, "[]"));
            for (int i = 0; i < array.length(); i++) values.add(array.getString(i));
        } catch (Exception ignored) {}
        return values;
    }
    private void toggle(String key, String number) {
        toggleAddress(key, number);
        inbox();
    }

    /**
     * The mute page for [keys]: one chat, all of a person's addresses, or a server's key (Mutes). [done] runs after a
     * choice, to redraw where it was opened.
     */
    void openMute(List<String> keys, String title, String what, Runnable done) {
        SecurityDialogs.mute(this, prefs, title, what, Mutes.endsForAll(prefs, keys), duration -> {
            if (duration < 0) Mutes.unmute(prefs, keys); else Mutes.mute(prefs, keys, duration);
            toast(duration < 0 ? "Unmuted" : Mutes.label(duration == 0 ? 0 : System.currentTimeMillis() + duration));
            refreshTabBadges();
            done.run();
        });
    }

    private void openChatMute(String key, Runnable done) {
        String server = Mutes.serverOf(prefs, key);
        boolean serverMuted = !server.isEmpty() && Mutes.endsForAll(prefs, List.of(Mutes.serverKey(server))) >= 0;
        openMute(List.of(key), threadTitle(key), serverMuted
            ? "Just this chat. Its whole server is muted too; unmute the server from its card above the inbox." : "Just this chat.", done);
    }

    /** The sample chats' mutes: key → end (0 forever), on this screen only, never saved or synced. */
    private final Map<String, Long> sampleMutes = new HashMap<>();

    private long sampleMuteEnds(String key) {
        return Mutes.INSTANCE.ends(sampleMutes.keySet(), sampleMutes, key, System.currentTimeMillis());
    }

    /** A sample chat's mute, counting its sample server's. */
    private long sampleChatMuteEnds(String key) {
        String server = key.startsWith("demo:") ? SampleInbox.serverOf(key.substring(5)) : "";
        return Mutes.INSTANCE.chatEnds(sampleMutes.keySet(), sampleMutes, key, server, System.currentTimeMillis());
    }

    private boolean sampleMutesSeeded;

    /** The sample starts with a chat muted for a few hours and a whole server muted (SampleInbox.MUTES). */
    private void seedSampleMutes() {
        if (sampleMutesSeeded) return;
        sampleMutesSeeded = true;
        long now = System.currentTimeMillis();
        for (var entry : SampleInbox.MUTES.entrySet()) sampleMutes.put(entry.getKey(), entry.getValue() == 0 ? 0L : now + entry.getValue());
    }

    private Set<String> sampleMutedAddresses() {
        Set<String> result = new HashSet<>();
        for (String key : sampleMutes.keySet()) if (sampleMuteEnds(key) >= 0) result.add(key);
        for (String[] contact : SAMPLES) if (sampleChatMuteEnds("demo:" + contact[0]) >= 0) result.add("demo:" + contact[0]);
        return result;
    }

    private void openSampleMute(String key, String name, Runnable done) {
        SecurityDialogs.mute(this, prefs, name, "Sample chat: this is kept on this screen only.", sampleMuteEnds(key), duration -> {
            if (duration < 0) sampleMutes.remove(key); else sampleMutes.put(key, duration == 0 ? 0L : System.currentTimeMillis() + duration);
            toast(duration < 0 ? "Unmuted" : Mutes.label(sampleMutes.get(key)));
            refreshTabBadges();
            done.run();
        });
    }

    private void toggleAddress(String key, String number) {
        Set<String> values = list(key);
        if (!values.remove(number)) values.add(number);
        prefs.edit().putString(key, new JSONArray(values).toString()).apply();
    }
    /**
     * The ⋯ menu on an inbox row: the everyday actions first, then privacy, then the full details. [texts] is an SMS
     * or MMS chat, whose disappearing timer notes that carriers keep a copy.
     */
    /** A swipe button on an inbox row: "read", "pin", "mute", or "archive", each as the row's menu does it. */
    private void threadSwipe(String number, String action) {
        switch (action) {
            case "pin" -> toggle("pinned", number);
            case "archive" -> toggle("archived", number);
            case "mute" -> openChatMute(number, this::inbox);
            case "read" -> {
                if (MarkedUnread.has(prefs, number)) MarkedUnread.clear(prefs, number); else MarkedUnread.mark(prefs, number);
                refreshTabBadges();
                inbox();
            }
            default -> { }
        }
    }

    private void conversationMenu(String number, boolean texts) {
        List<String> labels = new ArrayList<>();
        List<Runnable> runs = new ArrayList<>();
        java.util.function.BiConsumer<String, Runnable> add = (label, run) -> { labels.add(label); runs.add(run); };
        String name = threadTitle(number);
        add.accept(list("pinned").contains(number) ? "Unpin" : "Pin", () -> toggle("pinned", number));
        // Like email: the dot comes back until the chat is opened again (MarkedUnread).
        if (MarkedUnread.has(prefs, number)) add.accept("Mark as read", () -> { MarkedUnread.clear(prefs, number); refreshTabBadges(); inbox(); });
        else add.accept("Mark as unread", () -> { MarkedUnread.mark(prefs, number); refreshTabBadges(); inbox(); });
        long muteEnds = Mutes.endsFor(prefs, number);
        add.accept(muteEnds < 0 ? "Mute…" : Mutes.label(muteEnds) + " · change or unmute", () -> openChatMute(number, this::inbox));
        add.accept(list("archived").contains(number) ? "Unarchive" : "Archive", () -> toggle("archived", number));
        add.accept(list("blocked").contains(number) ? "Unblock" : "Block", () -> toggle("blocked", number));
        if (!number.startsWith(Privacy.DECOY) && !Privacy.decoyMode(prefs)) {
            if (Privacy.vaultExists(prefs)) {
                boolean hidden = HiddenChats.addressHidden(prefs, number);
                add.accept(hidden ? "Move out of private folder" : "Move to private folder", () -> setHidden(number, name, !hidden, this::inbox));
            }
            String scope = Privacy.chatScope(number);
            if (Privacy.hasLock(prefs, scope)) add.accept("Turn off chat lock", () -> unlockLock(scope, "Turn off the lock", () -> {
                Privacy.removeLock(prefs, scope);
                invalidateRows();
                inbox();
            }));
            else add.accept("Lock this chat", () -> turnOnLock(scope, name, this::inbox));
            add.accept("Disappearing messages · " + Disappearing.label(Disappearing.seconds(prefs, number)),
                () -> SecurityDialogs.disappearing(this, prefs, "Disappearing messages", prefs.contains("disappear." + number)
                    ? Disappearing.seconds(prefs, number) : -1, Disappearing.label(Disappearing.globalSeconds(prefs)), seconds -> {
                        int before = Disappearing.seconds(prefs, number);
                        Disappearing.set(prefs, number, seconds);
                        announceTimer(number, preferredFormat(number), before);
                        SyncJob.reschedule(this);
                        invalidateRows();
                        inbox();
                    }, texts));
        }
        // An IRC channel (in Communities, or Chats): leave it and take it out of the list, unless another needs it.
        var channel = PhoneJoinFirst.channelLink(prefs, number);
        if (channel != null && !Privacy.decoyMode(prefs)) add.accept("Leave and remove channel", () -> removeChannel(number, channel));
        // IRC, Matrix, and XMPP chats: turn their server's connection off (it stays off, also after a restart) or on.
        String server = PhoneChat.chatServer(this, number);
        if (!server.isEmpty() && !PhoneChat.serviceOff(this, server)) {
            boolean off = PhoneChat.turnedOff(this, server);
            String serverName = AccountKeys.INSTANCE.serverName(server);
            add.accept((off ? "Connect " : "Disconnect ") + serverName, () -> new Thread(() -> {
                try {
                    if (off) PhoneChat.connect(this, server); else PhoneChat.disconnect(this, server);
                    runOnUiThread(() -> { toast(off ? "Connecting to " + serverName : "Disconnected from " + serverName
                        + ". It stays off until you connect."); inbox(); });
                } catch (Exception error) { runOnUiThread(() -> toast(error.getMessage())); }
            }, "fluid-connection").start());
        }
        add.accept("Conversation details", () -> contactDetails(number, number, this::inbox));
        SecurityDialogs.options(this, prefs, name, "", labels, index -> runs.get(index).run());
    }

    /**
     * Leave and remove an IRC channel, with the same Remove channel page as its details (confirmLeave). A channel that
     * another joined channel needs first says so on its own page and offers to remove them together.
     */
    private void removeChannel(String key, JSONObject link) {
        String account = link.optBoolean("direct") ? PhoneChat.directAccountId(this, MessageProtocol.IRC) : link.optString("account");
        String server = MessageProtocol.IRC.label + " · " + (account.isEmpty() ? link.optString("target") : AccountKeys.INSTANCE.serverName(account))
            + (link.optBoolean("direct") ? " · on this phone" : "");
        var needs = PhoneJoinFirst.neededBy(this, link);
        if (needs.isEmpty()) { confirmLeave(key, MessageProtocol.IRC, "channel", server, this::inbox); return; }
        var names = new ArrayList<String>();
        for (var other : needs) names.add(other.optString("target"));
        String channel = link.optString("target");
        SecurityDialogs.page(this, prefs, "Remove " + channel + "?", IrcJoins.neededText(channel, names) + " Removing it means leaving "
                + (names.size() == 1 ? names.get(0) : "those channels") + " too. Earlier messages stay in Archived. " + server,
            "Remove all " + (names.size() + 1), () -> new Thread(() -> {
                try {
                    // The channels that need it go first, so none is left behind without what it needs.
                    var all = new ArrayList<>(needs);
                    all.add(link);
                    for (var item : all) {
                        String address = item.optString("address");
                        if (DirectProtocols.route(prefs, address, MessageProtocol.IRC) != null) DirectProtocols.removeChannel(this, address, MessageProtocol.IRC);
                        else GatewayClient.leave(prefs, address, MessageProtocol.IRC);
                        if (!list("archived").contains(address)) toggleAddress("archived", address);
                    }
                    if (!link.optBoolean("direct")) GatewayClient.refresh(this, prefs);
                    invalidateRows();
                    runOnUiThread(() -> { toast("Removed " + (names.size() + 1) + " channels"); inbox(); });
                } catch (Exception error) {
                    runOnUiThread(() -> toast(error.getMessage()));
                }
            }, "fluid-leave").start(), "Keep them", null, true);
    }

    /** Moves a chat into or out of hidden chats. Moving in takes its texts out of Android's shared message store. */
    private void setHidden(String key, String name, boolean hide, Runnable done) {
        if (!hide) {
            new Thread(() -> {
                try {
                    if (Privacy.vaultOpen()) HiddenChats.restore(this, key);
                    Privacy.setHidden(prefs, "hidden.addresses", key, false);
                    invalidateRows();
                    runOnUiThread(() -> { toast(name + " is back in the inbox"); done.run(); });
                } catch (Exception error) { runOnUiThread(() -> toast(error.getMessage())); }
            }, "fluid-unhide").start();
            return;
        }
        SecurityDialogs.page(this, prefs, "Move " + name + " to the private folder?",
            "It leaves your inbox and is only in the private folder, which opens with your fingerprint or passcode. "
                + "Its texts are moved into FluidMessages' encrypted storage, so other apps and FluidMessages Web won't show them. "
                + "New messages from them alert without showing who they're from.",
            "Move", () -> new Thread(() -> {
                Privacy.setHidden(prefs, "hidden.addresses", key, true);
                HiddenChats.sweep(this);
                invalidateRows();
                runOnUiThread(() -> { toast(name + " moved to the private folder"); done.run(); });
            }, "fluid-hide").start(), "Cancel", null);
    }

    private boolean inboxLoading, inboxAgain;
    private final Runnable inboxRefresh = this::loadInbox;

    /**
     * Refreshes the inbox. Bursts of changes (a sync, an MMS download) collapse into one load, and a load that's
     * running finishes and shows its results before the next starts, so the list always fills.
     */
    private void fillInbox() {
        handler.removeCallbacks(inboxRefresh);
        handler.postDelayed(inboxRefresh, inboxScreen != null && filledInbox != inboxScreen ? 0 : 90);
    }

    /** The inbox screen that has shown a full load, rather than only the remembered rows. */
    private InboxScreen filledInbox;
    /** Marks the stand-in row for a joined channel or room that has no messages yet. */
    private static final String EMPTY_CHANNEL = "emptyChannel";

    /**
     * Shows the inbox as it last looked straight away, while the full list loads behind it. Rows are checked against
     * the current hidden, archived, blocked, locked, and disappearing state first. From memory this is ready for the
     * first frame; after a cold start it's read from disk off the main thread.
     */
    private void seedInbox(InboxScreen target) {
        String key = InboxSnapshot.key(prefs, folder, filter);
        if (key == null) return;
        int revision = contacts.revision();
        if (InboxSnapshot.inMemory(key)) {
            var rows = InboxSnapshot.recall(this, prefs, key, revision, this::inboxDate);
            if (!rows.isEmpty()) target.setThreads(rows);
            return;
        }
        inboxWorker.submit(() -> {
            var rows = InboxSnapshot.recall(getApplicationContext(), prefs, key, revision, this::inboxDate);
            if (rows.isEmpty()) return;
            runOnUiThread(() -> {
                if (inboxScreen == target && filledInbox != target && target.getThreads().isEmpty() && !isDestroyed()) {
                    target.setThreads(rows);
                }
            });
        });
    }

    private void loadInbox() {
        if (inboxLoading) { inboxAgain = true; return; }
        var target = inboxScreen;
        if (target == null || (!texts() && !GatewayClient.hasRoutes(prefs) && reachableProtocols(true).isEmpty())) return;
        inboxLoading = true;
        inboxAgain = false;
        int version = ++inboxVersion;
        var query = new MessageSearch(filter);
        String selectedFolder = folder;
        int contactRevision = contacts.revision();
        String typed = filter == null ? "" : filter.trim();
        inboxLoad = inboxWorker.submit(() -> {
            try {
                buildInbox(target, version, query, selectedFolder, contactRevision, typed);
                // The same rows, already loaded, give the tab bar its counts.
                if (!Thread.currentThread().isInterrupted()) countTabBadges();
            }
            finally {
                runOnUiThread(() -> {
                    inboxLoading = false;
                    if (inboxAgain && inboxShowing()) fillInbox();
                });
            }
        });
    }

    /** Passcodes typed into search are checked here, one at a time and only the newest, so search never waits on them. */
    private final java.util.concurrent.ExecutorService passcodeWorker = java.util.concurrent.Executors.newSingleThreadExecutor();
    private volatile String passcodeLatest = "";
    private volatile String passcodeTried = "";

    /**
     * Typing the hidden-chats code into search opens them until the app leaves the screen; the emergency erase code
     * erases. Each check is a deliberately slow Argon2id hash, so it runs beside the search, skipping keystrokes
     * that a newer one has already replaced.
     */
    private void probeSearchPasscode(String typed) {
        if (typed.length() < 4 || typed.equals(passcodeTried)) return;
        boolean vault = !Privacy.vaultOpen() && Privacy.vaultExists(prefs);
        boolean erase = typed.length() >= 6 && Privacy.hasCode(prefs, DISTRESS);
        if (!vault && !erase) return;
        passcodeLatest = typed;
        passcodeWorker.execute(() -> {
            if (!typed.equals(passcodeLatest)) return;
            passcodeTried = typed;
            if (erase && distress(typed)) return;
            if (vault && !Privacy.vaultOpen() && Privacy.openVault(prefs, typed)) {
                // Typed again after the folder closes, the same passcode opens it again.
                passcodeTried = "";
                invalidateRows();
                // The passcode also ends decoy mode.
                Privacy.setDecoyMode(prefs, false);
                runOnUiThread(() -> {
                    filter = "";
                    folder = HIDDEN_FOLDER;
                    toast("The private folder is open until you leave the app");
                    inbox();
                });
            }
        });
    }

    private void buildInbox(InboxScreen target, int version, MessageSearch query, String selectedFolder, int contactRevision,
                            String typed) {
            try {
                probeSearchPasscode(typed);
                var data = messageRows();
                Set<String> pinned = list("pinned"), archived = list("archived"), blocked = list("blocked"), muted = Mutes.mutedAddresses(prefs);
                // Running mutes, for each row's bell-with-a-slash mark (Mutes); read once for the whole list.
                Map<String, Long> mutes = Mutes.active(prefs, System.currentTimeMillis());
                boolean serverMutes = mutes.keySet().stream().anyMatch(item -> item.startsWith(Mutes.SERVER));
                // The inbox filter (Settings → Messaging → Inbox filters) within its scope: the inbox, the open
                // private folder, or decoy mode's chats.
                String filterId = filterId(selectedFolder);
                var scope = inboxScope(selectedFolder);
                boolean decoy = scope == InboxFilters.Scope.DECOY;
                boolean unreadOnly = filterId.equals("unread");
                boolean communities = communitiesShowing && scope == InboxFilters.Scope.INBOX;
                boolean showCommunity = Communities.show(prefs);
                var direct = decoy ? Map.<String, String>of() : directServers();
                var serverIds = new HashSet<String>();
                if (scope == InboxFilters.Scope.INBOX) for (var chip : communityServers(direct)) serverIds.add(chip.getId());
                List<String> favorites = filterId.equals("favorites") ? favoriteAddresses() : List.of();
                // Unread: threads whose newest message (the first one seen, newest first) isn't unread are left out.
                Set<String> seenThreads = new HashSet<>(), readThreads = new HashSet<>();
                Map<String, JSONObject> threads = new LinkedHashMap<>();
                Map<String, String> identities = new HashMap<>();
                Map<String, String> servers = new HashMap<>();
                Set<String> services = new HashSet<>();
                // Message requests and automated senders (MessageRequests): Requests and Automated, and out of the inbox.
                var asks = new InboxRequests(this, prefs, contacts, data, this::rowAddress);
                for (JSONObject message : data) {
                    if (Thread.currentThread().isInterrupted()) return;
                    String found = identities.computeIfAbsent(message.optString("address"), raw -> rowAddress(message));
                    // Merged chats (ChatMerges) are one row under their group's address, every service together.
                    String number = ChatMerges.group(prefs, found);
                    boolean mergedChat = ChatMerges.isMerged(prefs, found);
                    var format = MessageProtocol.parse(message.optString("protocol"));
                    String family = format.family().name();
                    if (mergedChat && message.optInt("type") == 1) mergeReplyTo.putIfAbsent(number, found + "\u001f" + format.name());
                    // A deleted request: what came before stays gone, and a newer message makes it a request again.
                    if (asks.gone(number, family, message.optLong("date"))) continue;
                    String thread = mergedChat || prefs.getBoolean("combineProtocols", false) ? number : number + "\u001f" + format.family().name();
                    // Private chats only ever show in their own folder, never mixed into the inbox.
                    boolean hiddenChat = Privacy.vaultOpen() && HiddenChats.rowHidden(prefs, message);
                    if (hiddenChat == (scope == InboxFilters.Scope.PRIVATE)) services.add(format.family().name());
                    // The service filters pick their own messages, so a combined chat shows that service's newest one.
                    if (!InboxFilters.keepsMessage(filterId, format.family().name())) continue;
                    if (threads.containsKey(thread) || readThreads.contains(thread)) continue;
                    String server = servers.computeIfAbsent(number, ignored -> communityServer(number, format, direct, serverIds));
                    boolean community = !server.isEmpty();
                    // Communities lists only channels and rooms; Chats leaves them out when they're set to show only there.
                    if (communities ? !community : !Communities.showsInChats(community, showCommunity || scope != InboxFilters.Scope.INBOX)) continue;
                    boolean unread = TabBadges.unreadThread(message.optInt("read", 1) == 0 || MarkedUnread.has(prefs, number), number, muted);
                    var facts = new InboxFilters.Chat(filterId.equals("groups") || filterId.equals("direct") ? isGroupChat(number) : false,
                        // One-to-one chats only, as on FluidMessages Web: a group with a favorite in it isn't theirs.
                        !favorites.isEmpty() && InboxFiltersKt.favoriteChat(number, favorites) && !isGroupChat(number),
                        Set.of(format.family().name()), unread,
                        archived.contains(number), blocked.contains(number) || asks.automatedBlocked(number, family), hiddenChat, decoy,
                        asks.request(number, family), asks.automated(number, family), asks.automatedOut(number, family));
                    if (unreadOnly && seenThreads.add(thread) && !unread) { readThreads.add(thread); continue; }
                    if (!InboxFilters.shows(scope, filterId, facts)) continue;
                    boolean codeLocked = Privacy.locked(prefs, number, format);
                    if (query.empty() || query.matches(number, threadTitle(number), codeLocked ? "" : message.getString("body"))) {
                        threads.put(thread, message);
                    }
                }
                // Channels and rooms joined on a server show straight away, before their first message, connected or
                // not. So does each IRC network's server chat (in Chats). Links made on this phone name no account:
                // theirs is this phone's own account on the service (directServers).
                if (scope == InboxFilters.Scope.INBOX) {
                    for (var route : GatewayClient.allRoutes(prefs)) {
                        String account = route.optString("account");
                        if (account.isEmpty() && route.optBoolean("direct")) account = direct.getOrDefault(route.optString("protocol"), "");
                        boolean channel = route.optBoolean("group") && serverIds.contains(account);
                        boolean serverChat = route.optBoolean("server_chat") && !communities;
                        if (channel ? !(communities || showCommunity) : !serverChat) continue;
                        var placeholder = new JSONObject().put("address", route.optString("address")).put("protocol", route.optString("protocol"))
                            .put("body", "No messages yet").put("date", 0L).put("type", 1).put("read", 1).put(EMPTY_CHANNEL, true);
                        String number = rowAddress(placeholder);
                        var format = MessageProtocol.parse(route.optString("protocol"));
                        String thread = prefs.getBoolean("combineProtocols", false) ? number : number + "\u001f" + format.family().name();
                        var facts = new InboxFilters.Chat(channel, false, Set.of(format.family().name()), false,
                            archived.contains(number), blocked.contains(number), HiddenChats.rowHidden(prefs, placeholder), false);
                        if (threads.containsKey(thread) || !InboxFilters.keepsMessage(filterId, format.family().name())
                            || !InboxFilters.shows(scope, filterId, facts)) continue;
                        if (channel) servers.putIfAbsent(number, account);
                        if (query.empty() || query.matches(number, threadTitle(number), "")) threads.put(thread, placeholder);
                    }
                }
                // The menu's per-service filters follow the services this inbox (or the open private folder) has.
                if (!decoy) for (var format : reachableProtocols(true)) if (scope == InboxFilters.Scope.INBOX) services.add(format.family().name());
                if (!services.equals(menuServices)) {
                    menuServices = Set.copyOf(services);
                    var menu = inboxFolders(services);
                    var inside = InboxFilters.menu(InboxFilters.read(prefs), services);
                    runOnUiThread(() -> {
                        if (inboxScreen != target || isDestroyed()) return;
                        target.setFolders(menu);
                        if (target.getPrivateFilter() != null) target.setPrivateFilters(inside);
                    });
                }
                var numbers = new ArrayList<>(threads.keySet());
                numbers.sort(Comparator.comparing(number -> !pinned.contains(threadAddress(number))));
                // Communities: when each channel was joined, or its place in the link list for older links.
                Map<String, Long> joined = new HashMap<>();
                if (communities) {
                    var links = GatewayClient.allRoutes(prefs);
                    for (int index = 0; index < links.size(); index++) {
                        var link = links.get(index);
                        joined.putIfAbsent(link.optString("address"), link.optLong("joined", 0) > 0 ? link.optLong("joined") : index);
                    }
                }
                List<ThreadRow> entries = new ArrayList<>();
                List<InboxSnapshot.Entry> remembered = new ArrayList<>();
                // Unsent drafts show on their rows in the normal inbox only (Drafts), never for private-folder chats.
                Map<String, String> drafts = scope == InboxFilters.Scope.INBOX ? Drafts.inbox(this, prefs) : Map.of();
                // Services with more than one account: their rows on another account get a small hint.
                var severalAccounts = java.util.EnumSet.noneOf(MessageProtocol.class);
                // The small connection mark beside an IRC, Matrix, or XMPP chat's tag (PhoneChat.ConnectionStates).
                var connections = decoy ? null : new PhoneChat.ConnectionStates(this);
                // The onion beside chats whose connection goes through Tor right now (TorChat).
                var torMarks = decoy ? null : new TorChat.Marks(this);
                if (!decoy) for (var format : reachableProtocols(true)) {
                    if (FromAccount.INSTANCE.shows(GatewayClient.sendAccounts(prefs, format))) severalAccounts.add(format);
                }
                for (String thread : numbers) {
                    if (Thread.currentThread().isInterrupted()) return;
                    JSONObject message = threads.get(thread);
                    String number = threadAddress(thread);
                    var contact = SmsStore.validRecipient(number) ? contacts.find(number) : null;
                    String name = threadTitle(number);
                    var format = MessageProtocol.parse(message.optString("protocol"));
                    String label = prefs.getBoolean("combineProtocols", false) ? formats(number).stream()
                        .map(item -> item.label).collect(java.util.stream.Collectors.joining(" · ")) : format.label;
                    String rowKey = prefs.getBoolean("combineProtocols", false) ? number + "\u001f" + format.family().name() : thread;
                    String meetingLine = MeetingKt.meetingPreview(message.getString("body"));
                    if (meetingLine == null) meetingLine = RichCardsKt.cardPreview(message.getString("body"));
                    String lockedLine = Privacy.lockedPreview(prefs, number, format);
                    String preview = lockedLine != null ? lockedLine
                        : drafts.containsKey(number) ? Drafts.preview(drafts.get(number))
                        : meetingLine != null ? meetingLine : message.getString("body");
                    boolean empty = message.optBoolean(EMPTY_CHANNEL);
                    var row = new ThreadRow(rowKey, name, initials(name), preview,
                        empty ? "" : inboxDate(displayedTimestamp(message)), message.optInt("read", 1) == 0,
                        pinned.contains(number), 0, contact == null ? null : contact.photo(), contactRevision, label,
                        (format == MessageProtocol.SMS || format == MessageProtocol.MMS) && !number.startsWith("mms:")
                            && SenderStyle.forAddress(prefs, number) == SenderStyle.AUTOMATED,
                        number.startsWith("mms:") ? groupMembers(number) : GatewayClient.members(prefs, number),
                        servers.getOrDefault(number, ""), empty ? 0L : displayedTimestamp(message), joined.getOrDefault(number, 0L),
                        mutes.isEmpty() ? "" : Mutes.label(Mutes.INSTANCE.chatEnds(mutes.keySet(), mutes, number,
                            serverMutes ? Mutes.serverOf(prefs, number) : "", System.currentTimeMillis())),
                        severalAccounts.contains(format) ? GatewayClient.inboxAccountHint(prefs, number, format) : "",
                        connections == null ? "" : connections.of(number, format), torMarks != null && torMarks.of(number, format));
                    entries.add(row);
                    if (!empty) remembered.add(new InboxSnapshot.Entry(row, number, message.optString("protocol"), displayedTimestamp(message),
                        Disappearing.expiry(prefs, message, message.optString("address"))));
                }
                if (!Thread.currentThread().isInterrupted()) runOnUiThread(() -> {
                    if (inboxScreen == target && version == inboxVersion && !isDestroyed()) {
                        filledInbox = target;
                        target.setError(null);
                        if (communities) target.setCommunityRows(entries);
                        else target.setThreads(entries);
                        if (!communities && "Inbox".equals(selectedFolder) && typed.isEmpty()) {
                            lastInboxRows = entries;
                            target.setSuggestion(mergeSuggestion(entries));
                        }
                    }
                });
                // The next time the inbox opens, this shows at once while the full list loads.
                if (!Thread.currentThread().isInterrupted() && !communities && !selectedFolder.equals(HIDDEN_FOLDER)) {
                    InboxSnapshot.remember(getApplicationContext(), InboxSnapshot.key(prefs, selectedFolder, typed), remembered);
                }
            } catch (Exception error) {
                if (!Thread.currentThread().isInterrupted()) runOnUiThread(() -> {
                    if (inboxScreen == target && version == inboxVersion && !isDestroyed()) {
                        filledInbox = target;
                        target.setThreads(List.of());
                        target.setError("Unable to load the Android SMS inbox");
                    }
                });
            }
    }

    /** A group text, or a channel, room, or group chat on an internet service. */
    private boolean isGroupChat(String number) {
        if (number.startsWith("mms:") || GatewayClient.groupChat(prefs, number)) return true;
        for (var format : List.of(MessageProtocol.MATRIX, MessageProtocol.XMPP, MessageProtocol.IRC)) {
            var route = DirectProtocols.route(prefs, number, format);
            if (route != null && route.optBoolean("group")) return true;
        }
        return false;
    }

    /**
     * The server a chat is a channel or room on (an account id in [servers]), or "" for any other chat, including
     * direct messages on those services. [direct] maps services connected from this phone to their account ids.
     */
    private String communityServer(String number, MessageProtocol format, Map<String, String> direct, Set<String> servers) {
        if (servers.isEmpty()) return "";
        String account = GatewayClient.serverOf(prefs, number);
        if (!account.isEmpty() && servers.contains(account) && GatewayClient.groupChat(prefs, number)) return account;
        String mine = direct.get(format.name().toLowerCase(Locale.ROOT));
        var route = mine == null ? null : DirectProtocols.route(prefs, number, format);
        return route != null && route.optBoolean("group") && servers.contains(mine) ? mine : "";
    }

    /** Servers connected from this phone (IRC, Matrix, XMPP), as service → account id. */
    private Map<String, String> directServers() {
        var result = new LinkedHashMap<String, String>();
        for (var format : List.of(MessageProtocol.IRC, MessageProtocol.MATRIX, MessageProtocol.XMPP)) {
            if (!DirectProtocols.on(prefs, format)) continue;
            var account = DirectProtocols.account(this, format);
            if (account == null) continue;
            String service = format.name().toLowerCase(Locale.ROOT);
            var fields = new HashMap<String, String>();
            for (var names = account.keys(); names.hasNext(); ) { String name = names.next(); fields.put(name, account.optString(name)); }
            String identity = AccountKeys.INSTANCE.identity(service, fields);
            if (!identity.isEmpty()) result.put(service, service + ":" + identity);
        }
        return result;
    }

    private List<ServerChip> communityServers() { return communityServers(directServers()); }

    /** Messages → Communities' servers: those on FluidMessages Web (when paired), then any connected from this phone. */
    private List<ServerChip> communityServers(Map<String, String> direct) {
        var chips = new ArrayList<ServerChip>();
        var seen = new HashSet<String>();
        if (CloudBackup.paired(this)) for (var account : GatewayClient.servers(prefs)) {
            String id = account.optString("id");
            if (seen.add(id)) chips.add(new ServerChip(id, AccountKeys.INSTANCE.serverName(id), account.optString("protocol"), chips.size(),
                AccountKeys.INSTANCE.address(id), serverMuted(id)));
        }
        for (var entry : direct.entrySet()) {
            String id = entry.getValue();
            if (seen.add(id)) chips.add(new ServerChip(id, AccountKeys.INSTANCE.serverName(id), entry.getKey(), chips.size(),
                AccountKeys.INSTANCE.address(id) + " · on this phone", serverMuted(id)));
        }
        return chips;
    }

    /** "Muted until 3:40 PM" and the like while a whole server is muted (Mutes), or "". */
    private String serverMuted(String id) { return Mutes.label(Mutes.endsForAll(prefs, List.of(Mutes.serverKey(id)))); }

    private static String threadAddress(String key) { return key.split("\u001f", 2)[0]; }

    /** An inbox key for an SMS, MMS, or RCS chat. Combined chats have no protocol in the key, so a phone number counts. */
    private static boolean textThread(String key) {
        var parts = key.split("\u001f", 2);
        return parts.length > 1 ? MessageProtocol.parse(parts[1]).isText() : SmsStore.validRecipient(parts[0]) || parts[0].startsWith("mms:");
    }

    private String rowAddress(JSONObject row) {
        // One phone number, one chat, however the carrier wrote it (PhoneKeys).
        return GatewayClient.identity(prefs, PhoneKeys.canonical(this, row.optString("address")), contacts);
    }

    private void invalidateRows() {
        synchronized (rowsLock) {
            rowsCache = null;
            rowsGeneration++;
        }
    }

    /** Every text and protocol message, newest first. Shared read-only between the inbox and conversations. */
    private List<JSONObject> messageRows() throws Exception {
        int generation, revision = ProtocolStore.revision.get();
        synchronized (rowsLock) {
            if (rowsCache != null && rowsRevision == revision && android.os.SystemClock.elapsedRealtime() - rowsAt < 30_000) {
                return rowsCache;
            }
            generation = rowsGeneration;
        }
        var store = ProtocolStore.get(this);
        var rows = new ArrayList<>(store.read());
        // With texting off, or another app as the default messages app, no text is read or shown: not from Android's
        // message store, and not the MMS and private-folder texts FluidMessages keeps itself.
        boolean showTexts = texts();
        java.util.function.Predicate<JSONObject> hiddenText = row -> TextingGate.hidesRow(row.optString("protocol"), showTexts);
        rows.removeIf(hiddenText);
        if (showTexts) {
            var texts = SmsStore.read(this, 0);
            for (int i = 0; i < texts.length(); i++) rows.add(texts.getJSONObject(i));
        }
        if (Privacy.decoyMode(prefs)) {
            // Decoy mode: only the chats you allowed, plus your decoy chats. Everything else stays out of sight.
            var allowed = Privacy.decoyAllowed(prefs);
            rows.removeIf(row -> allowed.stream().noneMatch(address -> sameAddress(address, row.optString("address"))));
            rows.addAll(Privacy.decoys(prefs));
        } else if (Privacy.vaultOpen()) {
            for (var row : store.readHidden()) if (!hiddenText.test(row)) rows.add(row);
        } else if (Privacy.vaultExists(prefs)) rows.removeIf(row -> HiddenChats.rowHidden(prefs, row));
        // Encrypted texts are stored scrambled; show what they say, and leave out anything whose time is up.
        long now = System.currentTimeMillis();
        long[] due = {0};
        rows.removeIf(row -> {
            SmsCrypto.reveal(prefs, row);
            long at = Disappearing.expiry(prefs, row, row.optString("address"));
            if (at > now) due[0] = Disappearing.earliest(due[0], at);
            return at > 0 && at <= now;
        });
        // The next one to go leaves the screen at its time, not at the next refresh.
        expireAt(due[0]);
        rows.sort(Comparator.comparingLong((JSONObject row) -> row.optLong("date")).reversed());
        var result = java.util.Collections.unmodifiableList(rows);
        synchronized (rowsLock) {
            if (generation == rowsGeneration) {
                rowsCache = result;
                rowsRevision = revision;
                rowsAt = android.os.SystemClock.elapsedRealtime();
            }
        }
        return result;
    }

    static boolean sameAddress(String one, String two) {
        return one.equals(two) || SmsStore.validRecipient(one) && SmsStore.validRecipient(two) && PhoneNumberUtils.compare(one, two);
    }

    private String threadTitle(String number) {
        if (number.startsWith(Privacy.DECOY)) return number.substring(Privacy.DECOY.length());
        if (number.startsWith("mms:")) {
            var members = groupMembers(number);
            return members.isEmpty() ? "MMS group" : members.stream().map(GroupMember::getName)
                .collect(java.util.stream.Collectors.joining(", "));
        }
        String name = GatewayClient.title(prefs, number);
        if (!name.isEmpty()) return name;
        var contact = SmsStore.validRecipient(number) ? contacts.find(number) : null;
        return contact == null ? number : contact.name();
    }

    private List<GroupMember> sampleGroupMembers(String name) {
        var members = SAMPLE_GROUPS.get(name);
        return members == null ? List.of() : members.stream().map(member ->
            new GroupMember(member, "", null, () -> contactDetails("demo:" + member, member,
                () -> contactDetails("demo:" + name, name, () -> openSampleThread(name))), samplePhoto(member))).toList();
    }

    private List<String> groupNumbers(String key) {
        var draft = unsentGroups.get(key);
        if (draft != null) return draft;
        return key.startsWith("mms:") ? List.of(key.substring(4).split(",")) : List.of();
    }

    private List<GroupMember> groupMembers(String key) {
        var channel = GatewayClient.channel(prefs, key);
        if (channel != null) {
            // IRC channels list nicknames from the live member list on the companion.
            var nicks = channel.optJSONArray("members");
            var result = new ArrayList<GroupMember>();
            for (int i = 0; nicks != null && i < nicks.length() && i < 500; i++) result.add(new GroupMember(nicks.optString(i)));
            return result;
        }
        var users = groupNumbers(key);
        if (users.isEmpty()) return GatewayClient.members(prefs, key);
        return users.stream().map(number -> {
            var match = contacts.find(number);
            return new GroupMember(match == null ? number : match.name(), number, match == null ? null : match.photo(),
                () -> contactDetails(number, number, () -> contactDetails(key, key, () -> chat(key, MessageProtocol.MMS))));
        }).toList();
    }

    private List<MessageProtocol> formats(String key) {
        var routes = new ArrayList<>(GatewayClient.formats(prefs, key));
        if (texts()) {
            if (key.startsWith("mms:")) routes.add(MessageProtocol.MMS);
            // One text route per person: SMS upgrades itself to MMS for photos and files.
            else if (SmsStore.validRecipient(key)) routes.add(MessageProtocol.SMS);
        }
        routes.sort(Comparator.naturalOrder());
        return routes.stream().distinct().toList();
    }

    /** The chat list last shown in the inbox, for merge suggestions and the merge picker. */
    private List<ThreadRow> lastInboxRows = List.of();

    /** "These look like the same person": chats with the same saved name, not merged or dismissed (ChatMerges). */
    private MergeSuggestion mergeSuggestion(List<ThreadRow> rows) {
        if (Privacy.decoyMode(prefs)) return null;
        List<ChatMerges.Chat> chats = new ArrayList<>();
        for (var row : rows) {
            String chatAddress = row.getId().split("\u001f", 2)[0];
            if (chatAddress.startsWith("demo:") || chatAddress.startsWith("mms:")) continue;
            chats.add(new ChatMerges.Chat(chatAddress, row.getName()));
        }
        var found = ChatMerges.suggest(chats, ChatMerges.read(prefs), ChatMerges.dismissedPairs(prefs));
        if (found == null) return null;
        var addresses = found.getAddresses();
        return new MergeSuggestion("These look like the same person",
            addresses.size() + " chats with " + found.getName() + " from your contacts. Merge them into one?",
            () -> mergeConfirm(addresses, this::inbox),
            () -> { ChatMerges.dismiss(prefs, addresses); SyncJob.syncSoon(this); fillInbox(); });
    }

    /** Merge with another chat…: every other chat in the inbox, to pick the one that's the same person. */
    private void mergePick(String key, Runnable back) {
        render("mergePick");
        heading("Merge with…", "Back", back);
        root.addView(text("Pick the other chat for " + threadTitle(key) + ". You'll check both before anything merges.", 15, uiColors().muted()));
        String group = ChatMerges.group(prefs, key);
        LinearLayout list = column();
        for (var row : lastInboxRows) {
            String other = row.getId().split("\u001f", 2)[0];
            if (other.startsWith("demo:") || other.startsWith("mms:") || ChatMerges.group(prefs, other).equals(group)) continue;
            Button pick = button(row.getName() + (row.getName().equals(other) ? "" : "  ·  " + other), false,
                () -> mergeConfirm(List.of(key, other), () -> mergePick(key, back)));
            list.addView(pick, new LinearLayout.LayoutParams(-1, -2));
        }
        if (list.getChildCount() == 0) list.addView(text("Open your inbox first, then come back here.", 15, uiColors().muted()));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
    }

    /** Merge into one chat?: both chats side by side, so you check they're the same person first. */
    private void mergeConfirm(List<String> addresses, Runnable back) {
        render("mergeConfirm");
        heading("Merge into one chat?", "Back", back);
        root.addView(text("Check these are the same person. Their messages show together in one chat. Nothing is deleted, "
            + "and Unmerge in the chat's details splits them again.", 15, uiColors().muted()));
        for (String chatAddress : addresses) {
            String name = threadTitle(chatAddress);
            root.addView(title(name, 19));
            root.addView(text(name.equals(chatAddress) ? "Chat address" : chatAddress, 15, uiColors().muted()));
        }
        root.addView(text("Your replies go the way they last wrote to you. Reply by, above the message box, switches it.", 14, uiColors().muted()));
        root.addView(button("Merge", true, () -> {
            String into = addresses.get(0);
            for (String other : addresses.subList(1, addresses.size())) ChatMerges.merge(prefs, into, other);
            SyncJob.syncSoon(this);
            toast("Merged into one chat");
            inbox();
        }), new LinearLayout.LayoutParams(-1, dp(52)));
        root.addView(button("They're not the same", false, () -> {
            ChatMerges.dismiss(prefs, addresses);
            SyncJob.syncSoon(this);
            back.run();
        }), new LinearLayout.LayoutParams(-1, dp(52)));
    }

    /** Who last wrote in each merged chat, "address\u001fPROTOCOL": replies go that way first (Reply by switches). */
    private final Map<String, String> mergeReplyTo = new java.util.concurrent.ConcurrentHashMap<>();

    private void openThread(String key) {
        var parts = key.split("\u001f", 2);
        if (parts.length == 1 && ChatMerges.isMerged(prefs, parts[0])) {
            String last = mergeReplyTo.get(parts[0]);
            if (last != null) {
                var reply = last.split("\u001f", 2);
                chat(reply[0], MessageProtocol.parse(reply[1]));
                return;
            }
        }
        var routes = formats(parts[0]);
        if (routes.isEmpty() && parts.length > 1) routes = List.of(MessageProtocol.parse(parts[1]));
        if (routes.isEmpty()) { toast("This conversation has no message route"); return; }
        var requested = parts.length > 1 && (prefs.getBoolean("combineProtocols", false)
                ? prefs.getString("protocolRoute." + parts[0], "").isEmpty() : true)
            ? MessageProtocol.concrete(routes, MessageProtocol.parse(parts[1])) : MessageProtocol.preferred(prefs, parts[0], routes);
        chat(parts[0], requested);
    }

    private long displayedTimestamp(JSONObject message) throws org.json.JSONException {
        long sent = message.optLong("sentAt", 0);
        return sent > 0 && prefs.getBoolean("exactTimes", false) ? sent : message.getLong("date");
    }

    private String inboxDate(long date) {
        Date message = new Date(date);
        if (android.text.format.DateUtils.isToday(date)) {
            return DateFormat.getTimeInstance(DateFormat.SHORT).format(message);
        }
        if (prefs.getBoolean("exactTimes", false)) {
            var zone = java.time.ZoneId.systemDefault();
            var dateTime = java.time.Instant.ofEpochMilli(date).atZone(zone);
            long age = java.time.temporal.ChronoUnit.DAYS.between(dateTime.toLocalDate(), java.time.LocalDate.now(zone));
            String day = new java.text.SimpleDateFormat(age >= 0 && age < 7 ? "EEEE" : "MMM d", Locale.getDefault()).format(message);
            return withTime(day, DateFormat.getTimeInstance(DateFormat.SHORT).format(message));
        }
        return new java.text.SimpleDateFormat("MMM d", Locale.getDefault()).format(message);
    }

    private void compose() { compose(""); }

    /** The address a chat sends from, for its "From:" line, when its service has more than one account. */
    private String fromLine(String address, MessageProtocol format) {
        var from = GatewayClient.fromAccount(prefs, address, format);
        return from == null ? "" : from.getShown();
    }

    private void compose(String body) {
        if (!MessageProtocol.anyEnabled(prefs)) { readOnlyNotice(); return; }
        openRecipientPicker(body, recipients -> composeRecipients(recipients, body));
    }

    private void openRecipientPicker(String body, java.util.function.Consumer<List<String>> proceed) {
        render("recipients");
        heading(body.isEmpty() ? "New message" : "Forward message", "Cancel", this::inbox);
        recipientPicker = new RecipientPicker(root, prefs,
            () -> requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, PICKER_CONTACT_PERMISSION),
            contacts::key, recipients -> {
                getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .hideSoftInputFromWindow(root.getWindowToken(), 0);
                proceed.accept(recipients);
            }, reachableProtocols(true), reachableProtocols(false), () -> accounts(() -> openRecipientPicker(body, proceed)),
            Privacy.decoyMode(prefs) ? null : joinedChannels(),
            (address, protocol) -> {
                chat(address, MessageProtocol.parse(protocol));
                if (!body.isEmpty() && conversationScreen != null) conversationScreen.setDraft(body);
            },
            (action, id) -> { if (action.equals("add")) addServer(); else if (!action.equals("guide")) serverAction(action, id); },
            fromChoices(), pickedFrom::put);
        pickedFrom.clear();
        loadRecipients();
    }

    /** New message's From: the accounts on each service that has more than one, so you pick which one sends. */
    private final java.util.Map<MessageProtocol, String> pickedFrom = new java.util.EnumMap<>(MessageProtocol.class);

    private java.util.Map<MessageProtocol, List<SendAccount>> fromChoices() {
        var result = new java.util.EnumMap<MessageProtocol, List<SendAccount>>(MessageProtocol.class);
        for (var format : reachableProtocols(true)) {
            var accounts = GatewayClient.sendAccounts(prefs, format);
            if (FromAccount.INSTANCE.shows(accounts)) result.put(format, accounts);
        }
        return result;
    }

    /** New message → Channels: each server on FluidMessages Web with the channels and rooms joined there. */
    private List<ServerChannels> joinedChannels() {
        var servers = new ArrayList<kotlin.Pair<String, String>>();
        for (var account : GatewayClient.servers(prefs)) {
            if (MessageProtocol.parse(account.optString("protocol")).enabled(prefs)) {
                servers.add(new kotlin.Pair<>(account.optString("id"), account.optString("protocol")));
            }
        }
        // An IRC network this phone connects itself is listed too, with its channels and Join or browse.
        String phoneIrc = directServers().getOrDefault("irc", "");
        if (!phoneIrc.isEmpty() && MessageProtocol.IRC.enabled(prefs) && servers.stream().noneMatch(server -> server.getFirst().equals(phoneIrc))) {
            servers.add(new kotlin.Pair<>(phoneIrc, "irc"));
        }
        var links = new ArrayList<ChannelLink>();
        for (var route : GatewayClient.allRoutes(prefs)) {
            boolean onPhone = route.optBoolean("direct") && "irc".equals(route.optString("protocol")) && route.optString("account").isEmpty();
            links.add(new ChannelLink(route.optString("address"), route.optString("title"), route.optString("protocol"),
                onPhone ? phoneIrc : route.optString("account"), route.optBoolean("group")));
        }
        return ChannelDirectory.group(servers, links);
    }

    /**
     * Internet protocols that can start a new chat (an account on the companion or this phone), or, with
     * ready=false, ones that are turned on but still need an account. Turned-off protocols are never offered.
     */
    private Set<MessageProtocol> reachableProtocols(boolean ready) {
        var result = new LinkedHashSet<MessageProtocol>();
        // Telegram isn't here: its chats are ids, never an address typed in New message. A contact's Link an address starts one.
        for (var format : List.of(MessageProtocol.MATRIX, MessageProtocol.XMPP, MessageProtocol.EMAIL, MessageProtocol.IRC)) {
            if (!format.enabled(prefs)) continue;
            boolean has = DirectProtocols.on(prefs, format) || GatewayClient.hasAccount(prefs, format);
            if (has == ready) result.add(format);
        }
        return result;
    }

    /** Opens (or creates) the conversation for a typed internet address, then hands it a draft. */
    private void openAddress(String encoded, String draft) {
        int split = encoded.indexOf(':');
        var format = MessageProtocol.parse(encoded.substring(0, split));
        String typed = encoded.substring(split + 1);
        // An IRC nickname typed as riley@irc.libera.chat goes through your account on that network.
        int at = format == MessageProtocol.IRC ? typed.indexOf('@') : -1;
        String target = at > 0 ? typed.substring(0, at) : typed;
        String network = at > 0 ? typed.substring(at + 1).toLowerCase(Locale.ROOT) : "";
        // The account picked under From in New message, if it's still there.
        var choices = DirectProtocols.on(prefs, format) ? List.<JSONObject>of() : GatewayClient.accountsFor(prefs, format.name().toLowerCase(Locale.ROOT));
        String chosen = pickedFrom.getOrDefault(format, "");
        pickedFrom.clear();
        String picked = choices.stream().anyMatch(account -> account.optString("id").equals(chosen)) ? chosen : "";
        // One chat per address, service, and account: with an account picked under From, only a chat through that
        // account is the same chat; this phone's own connection has one account per service.
        var direct = DirectProtocols.on(prefs, format) ? DirectProtocols.routeForTarget(this, format, target) : null;
        var existing = direct != null ? direct.optString("address") : GatewayClient.routeForTarget(prefs, format, target, picked);
        if (existing != null) {
            chat(existing, format);
            conversationScreen.setDraft(draft);
            return;
        }
        String address = "chat-" + Integer.toHexString((format.name() + target.toLowerCase(Locale.ROOT)).hashCode());
        if (!picked.isEmpty()) {
            startAddress(address, format, target, picked, draft);
            return;
        }
        // With more than one account on FluidMessages Web for this service, pick which one the chat goes through.
        if (!network.isEmpty()) {
            for (var account : choices) {
                if (account.optString("name").toLowerCase(Locale.ROOT).endsWith("@" + network)) {
                    startAddress(address, format, target, account.optString("id"), draft);
                    return;
                }
            }
        }
        if (choices.size() > 1) {
            List<String[]> items = new ArrayList<>();
            for (var account : choices) items.add(new String[]{account.optString("name"), AccountKeys.INSTANCE.serverName(account.optString("id"))});
            SecurityDialogs.chooseOne(this, prefs, "Chat on " + format.label + " as", "", items,
                which -> startAddress(address, format, target, choices.get(which).optString("id"), draft));
            return;
        }
        startAddress(address, format, target, choices.isEmpty() ? "" : choices.get(0).optString("id"), draft);
    }

    /** A Matrix room (#name:server or !id:server) or an XMPP group chat, which is joined rather than linked. */
    private static boolean roomAddress(MessageProtocol format, String target) {
        for (var typed : NewAddress.INSTANCE.detect(target)) {
            if (typed.getGroup() && MessageProtocol.parse(typed.getService()) == format) return true;
        }
        return false;
    }

    private void startAddress(String address, MessageProtocol format, String target, String account, String draft) {
        new Thread(() -> {
            try {
                String opened = address;
                if (DirectProtocols.on(prefs, format)) DirectProtocols.link(this, address, format, target, target, false);
                else if (!account.isEmpty() && format != MessageProtocol.IRC && roomAddress(format, target)) {
                    // Message a room: join it on that account's server, like New message → Channels → Join.
                    var route = GatewayClient.join(prefs, account, target, "");
                    if (route != null) opened = route.optString("address", address);
                    GatewayClient.refresh(this, prefs);
                } else {
                    opened = GatewayClient.link(prefs, address, format, target, target, false, account);
                    GatewayClient.refresh(this, prefs);
                }
                String chatAddress = opened;
                runOnUiThread(() -> {
                    chat(chatAddress, format);
                    conversationScreen.setDraft(draft);
                });
            } catch (Exception error) {
                runOnUiThread(() -> toast(error.getMessage()));
            }
        }, "fluid-new-address").start();
    }

    private void loadRecipients() {
        var picker = recipientPicker;
        if (picker == null) return;
        picker.setContactsAllowed(contacts.allowed());
        new Thread(() -> {
            var rows = contacts.recipients();
            if (Privacy.decoyMode(prefs)) {
                // Decoy mode shows only the people you chose to keep visible.
                var allowed = Privacy.decoyAllowed(prefs);
                rows = rows.stream().filter(row -> allowed.stream().anyMatch(address -> sameAddress(address, row.getAddress()))).toList();
            }
            var shown = rows;
            runOnUiThread(() -> {
                if (recipientPicker == picker && !isDestroyed()) {
                    picker.setRecipients(shown);
                    picker.setLoading(false);
                }
            });
        }, "fluid-recipients").start();
    }

    private void openRecipients(String addresses, String body) {
        try { composeRecipients(SmsStore.recipients(addresses), body); }
        catch (IllegalArgumentException error) { inbox(); toast(error.getMessage()); }
    }

    private void composeRecipients(List<String> recipients, String draft) {
        var internet = recipients.stream().filter(recipient -> recipient.matches("(matrix|xmpp|email|irc):.+")).toList();
        if (!internet.isEmpty()) {
            // Groups live on one protocol; internet groups are linked from a room or channel instead.
            if (recipients.size() > 1) { toast("Start internet chats one at a time. To message a group, link its room or channel."); return; }
            openAddress(internet.get(0), draft);
            return;
        }
        if (recipients.size() == 1) {
            chat(recipients.get(0));
            conversationScreen.setDraft(draft);
            return;
        }
        var choice = GroupRouting.pick(prefs, recipients, this::formats);
        if (choice.getProtocol() == MessageProtocol.MMS) {
            String group = MmsTransport.thread(this, recipients);
            unsentGroups.put(group, recipients);
            chat(group, MessageProtocol.MMS);
            conversationScreen.setDraft(draft);
            return;
        }
        // Without a shared group protocol, phone numbers still get the same text one by one.
        if (!MessageProtocol.SMS.enabled(prefs) || !recipients.stream().allMatch(SmsStore::validRecipient)) {
            toast(choice.getReason());
            return;
        }
        toast(choice.getReason());
        render("groupSms");
        heading("Multiple recipients", "Inbox", this::inbox);
        var labels = recipients.stream().map(recipient -> {
            var contact = contacts.find(recipient);
            return contact == null ? recipient : contact.name();
        }).toList();
        GroupSmsComposer.mount(root, prefs, labels, draft, () -> simLabel(), this::chooseSim, (body, result) -> {
            int sim = prefs.getInt("sim", -1);
            new Thread(() -> {
                int submitted = 0;
                for (String recipient : recipients) {
                    try {
                        MessageProtocol.SMS.transport().send(this, new OutgoingMessage(recipient, List.of(recipient), body, null, sim));
                        submitted++;
                    } catch (Exception ignored) {}
                }
                int count = submitted;
                runOnUiThread(() -> {
                    result.accept(count);
                    if (count > 0) sync(false);
                });
            }, "fluid-sms-recipients").start();
        });
    }
    private void chat(String number) {
        var routes = formats(number);
        chat(number, routes.isEmpty() ? MessageProtocol.SMS : MessageProtocol.preferred(prefs, number, routes));
    }

    /** Locks a chat again once you leave it: for another page, or for a different chat ([chat]). */
    private void relockFor(String screen, String chat) {
        if (Privacy.keepOpen(ChatLocks.stillOpen(Privacy.openedScopes(), lockOwner, screen, chat))) invalidateRows();
        if (!ChatLocks.CHAT_PAGES.contains(screen)) lockOwner = null;
        else if (chat != null) lockOwner = chat;
    }

    private void chat(String given, MessageProtocol format) {
        if (textingGated()) return;
        // A number from a notification, a link, or the keypad opens the same chat however it's written.
        String number = PhoneKeys.canonical(this, given);
        relockFor("chat", number);
        var scopes = Privacy.lockedScopes(prefs, number, format);
        if (!scopes.isEmpty()) {
            unlockScopes(scopes, "Open " + threadTitle(number), () -> chat(number, format));
            return;
        }
        address = number;
        activeProtocol = format;
        render("chat");
        ChatProfile profile = ChatProfile.read(prefs, number);
        boolean phone = format == MessageProtocol.SMS || format == MessageProtocol.MMS;
        var match = SmsStore.validRecipient(number) ? contacts.find(number) : null;
        String name = threadTitle(number);
        var routes = new ArrayList<>(formats(number));
        if (!routes.contains(format)) routes.add(format);
        // A merged chat (ChatMerges): Reply by offers every member's services, and picking one writes from that member.
        boolean mergedChat = ChatMerges.isMerged(prefs, number);
        Map<MessageProtocol, String> routeOwner = new LinkedHashMap<>();
        for (var route : routes) routeOwner.put(route, number);
        if (mergedChat) {
            for (String member : ChatMerges.members(prefs, ChatMerges.group(prefs, number))) {
                for (var route : formats(member)) if (routeOwner.putIfAbsent(route, member) == null) routes.add(route);
            }
        }
        var routing = new ChatRouting(format, routes, (mergedChat || prefs.getBoolean("combineProtocols", false)) && routes.size() > 1,
            next -> {
                String draft = conversationScreen.getDraft();
                chat(routeOwner.getOrDefault(next, number), next);
                conversationScreen.setDraft(draft);
            }, next -> {
                prefs.edit().putString("protocolRoute." + number, next.name()).apply();
                chat(number, next.family() == format.family() ? format : next);
            }, format.transport().unavailable(this, prefs, number), format.transport().getCapabilities().getAttachments()
                || (format == MessageProtocol.SMS && MessageProtocol.MMS.enabled(prefs))
                // Telegram from this phone sends photos and files; through FluidMessages Web it's words for now.
                || (format == MessageProtocol.TELEGRAM && DirectProtocols.on(prefs, format) && DirectProtocols.route(prefs, number, format) != null),
            savedRoute(number),
            protection(number, format), GatewayClient.via(prefs, number, format), fromLine(number, format), this::compose,
            format == MessageProtocol.NEARBY ? DirectNearby.notice(prefs, number)
                : format == MessageProtocol.TELEGRAM && DirectTelegram.secretChat(prefs, number) ? TelegramRules.SECRET_NOTICE : "");
        conversationScreen = new ConversationScreen(root, prefs, profile, name, initials(name), format.label, false,
            phone && !number.startsWith("mms:") ? SenderStyle.forAddress(prefs, number) : SenderStyle.SMS,
            phone ? simLabel() : null, this::inbox, () -> contactDetails(number, number, () -> chat(number, format)),
            () -> conversationMenu(number, format.isText()), phone ? this::chooseSim : null, this::forwardLive,
            line -> confirmDelete(() -> {
                try {
                    deleteLine(line.getId(), line.getFormat(), number);
                    invalidateRows();
                    fillChat();
                } catch (Exception error) { toast("Could not delete the message"); }
            }), null, List.of(), (text, author, relation, photo, via) -> {
                // Replying to a message request accepts it (MessageRequests).
                MessageRequests.acceptOnReply(getApplicationContext(), prefs, number);
                if (conversationScreen != null) conversationScreen.setRequest(null);
                return sendRouted(via, new OutgoingMessage(number,
                    number.startsWith("mms:") ? groupNumbers(number) : List.of(number), text, photo, prefs.getInt("sim", -1), relation));
            },
            0, match == null ? null : match.photo(), routing, groupMembers(number), this::downloadAttachment, line -> {
                try {
                    deleteLine(line.getId(), line.getFormat(), number);
                    invalidateRows();
                    fillChat();
                } catch (Exception ignored) {}
            });
        conversationScreen.setOpenGifSettings(this::gifSettings);
        conversationScreen.setOpenQuickSetup(this::quickSetup);
        // The top bar: the inbox's unread count by the back chevron, and calls where this chat has them.
        conversationScreen.setCounts(tabCounts);
        if (phone && !number.startsWith("mms:") && SmsStore.validRecipient(number)) conversationScreen.setCall(() -> placeCall(number));
        else if (format == MessageProtocol.MATRIX || format == MessageProtocol.XMPP) {
            conversationScreen.setCall(() -> startCall(number, name, false, format.label));
            conversationScreen.setVideoCall(() -> startCall(number, name, true, format.label));
        }
        Drafts.attach(conversationScreen, this, prefs, number, Privacy.hidden(prefs, number, format));
        conversationScreen.setSavedSender(LinkLoading.savedSenders(this, prefs, number, phone, groupMembers(number)));
        // The bell with a slash beside the lock while this chat or its server is muted; tapping it opens the mute page.
        conversationScreen.setMuted(Mutes.label(Mutes.endsFor(prefs, number)));
        ConversationScreen screen = conversationScreen;
        conversationScreen.setOpenMute(() -> openChatMute(number, () -> screen.setMuted(Mutes.label(Mutes.endsFor(prefs, number)))));
        conversationScreen.setMarkUnread(this::markUnreadFrom);
        // A set of photos and videos forwards and deletes as a whole (MediaSets.kt).
        conversationScreen.setForwardSet((words, media) -> openRecipientPicker(words, recipients -> {
            if (recipients.size() == 1) chat(recipients.get(0));
            else {
                String group = MmsTransport.thread(this, recipients);
                unsentGroups.put(group, recipients);
                chat(group, MessageProtocol.MMS);
            }
            conversationScreen.setDraft(words);
            conversationScreen.setDraftBatch(media);
        }));
        conversationScreen.setDeleteSet(lines -> confirmDeleteSet(lines.size(), () -> {
            int failed = 0;
            for (ChatLine line : lines) {
                try { deleteLine(line.getId(), line.getFormat(), number); } catch (Exception error) { failed++; }
            }
            invalidateRows();
            fillChat();
            if (failed > 0) toast("Could not delete " + failed + " of them");
        }));
        // "/" command hints, the Disconnected · Reconnect bar, and rejoining a channel that isn't kept joined (ChatExtras).
        String commandFamily = PhoneChat.family(prefs, number, format);
        conversationScreen.setCommandFamily(ChatCommands.isChat(commandFamily) ? commandFamily : "");
        conversationScreen.setConnectionAccount(PhoneChat.chatAccount(this, number, format));
        conversationScreen.setTorChat(new TorChat.Ref(number, format));
        if (format == MessageProtocol.IRC) {
            // NickServ's identify notices as one card with a password field (NickServ.kt).
            conversationScreen.setNickServ(PhoneNickServ.identifier(getApplicationContext(), number));
            conversationScreen.setNickServSaved(PhoneNickServ.saved(this, number));
            conversationScreen.setNickServNick(PhoneNickServ.nick(this, number));
            conversationScreen.setNickServChat(NickServRules.isNickServ(PhoneChat.target(prefs, number, format)));
            // What a channel (the first time) or the server chat is, in one line at the top (IrcIntro).
            String intro = IrcIntro.forChat(prefs, number);
            conversationScreen.setIrcIntro(intro);
            conversationScreen.setIrcIntroSeen(intro == null || intro.equals(IrcIntro.SERVER) ? null
                : () -> prefs.edit().putBoolean(IrcIntro.SEEN, true).apply());
        }
        PhoneChat.opened(this, number, format);
        showRequestBar(number, format);
        fillChat();
        animateIn(root.getChildAt(0), 10);
    }

    private void deleteLine(String id, MessageProtocol format, String number) throws Exception {
        if (id.startsWith("hsms-")) ProtocolStore.get(this).removeHidden(id);
        else if (id.startsWith("decoy-")) {
            var rows = Privacy.decoys(prefs);
            rows.removeIf(row -> row.optString("id").equals(id));
            Privacy.saveDecoys(prefs, rows);
        }
        else if (format == MessageProtocol.SMS) SmsStore.delete(this, Long.parseLong(id), number);
        else ProtocolStore.get(this).remove(id);
        // A deleted message is never shown again, not even as the remembered preview while the inbox reloads.
        InboxSnapshot.clear(this);
    }

    /** Asks for a chat's or protocol's code, then continues. A wrong code keeps the dialog open. */
    private void askCode(String scope, Runnable opened) {
        String title = scope.startsWith("protocol:") ? "Enter the " + MessageProtocol.parse(scope.substring(9)).label + " code"
            : "Enter this chat's passcode";
        SecurityDialogs.askCode(this, prefs, title, code -> !distress(code) && Privacy.checkCode(prefs, scope, code),
            () -> { invalidateRows(); opened.run(); });
    }

    /**
     * Opens the first of [scopes] (a chat's own lock, then its kind's), then runs [opened]. A screen-lock one asks for
     * the phone's PIN, fingerprint, or face once and opens every screen-lock one in the list; a passcode one asks
     * for its passcode. Cancelling leaves you where you were.
     */
    private void unlockScopes(List<String> scopes, String title, Runnable opened) {
        String first = scopes.get(0);
        if (!Privacy.usesScreenLock(prefs, first)) { askCode(first, opened); return; }
        withPhoneLock(title, () -> {
            for (String scope : scopes) if (Privacy.usesScreenLock(prefs, scope)) Privacy.markOpened(scope);
            invalidateRows();
            opened.run();
        });
    }

    /** Asks for a lock's own unlock (the phone's screen lock or its passcode), then runs [ok]. */
    private void unlockLock(String scope, String title, Runnable ok) { unlockScopes(List.of(scope), title, ok); }

    private boolean phoneLockReady() { return getSystemService(KeyguardManager.class).isDeviceSecure(); }

    /**
     * The phone's PIN, pattern, password, fingerprint, or face, then [ok]. Without a screen lock on the phone, a page
     * says so and offers Android's settings, since nothing else may open a lock that uses it.
     */
    private void withPhoneLock(String title, Runnable ok) {
        if (!phoneLockReady()) {
            SecurityDialogs.page(this, prefs, "Set a screen lock first", "This lock asks for your phone's PIN, pattern, "
                + "fingerprint, or face, but your phone has no screen lock right now. Set one in your phone's settings, "
                + "then try again.", "Open settings", this::openSecuritySettings, "Cancel", null);
            return;
        }
        deviceAuth(title, "Use your phone's PIN, pattern, fingerprint, or face", ok, null);
    }

    private void openSecuritySettings() {
        try { startActivity(new Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)); }
        catch (ActivityNotFoundException error) { toast("Open your phone's settings to set a screen lock"); }
    }

    /** Every live send goes through the protocol's shared transport, including replies and reactions. */
    private boolean sendRouted(MessageProtocol format, OutgoingMessage outgoing) {
        if (outgoing.getConversation().startsWith(Privacy.DECOY)) {
            // Made-up conversations never send; the reply is only added on this phone.
            try {
                Privacy.addDecoy(prefs, outgoing.getConversation().substring(Privacy.DECOY.length()), outgoing.getText(), true,
                    System.currentTimeMillis());
            } catch (Exception error) { toast("Could not add the message"); return false; }
            invalidateRows();
            sent();
            return true;
        }
        // Slash commands in IRC, Matrix, and XMPP chats; refused in texts and email; // sends a / line as written (ChatCommands).
        if (outgoing.getRelation() == null || outgoing.getRelation().getKind() == RelationKind.REPLY) {
            var typed = ChatCommands.read(format, PhoneChat.target(prefs, outgoing.getConversation(), format), outgoing.getText());
            if (typed instanceof TypedLine.Refused refused) {
                if (conversationScreen != null) conversationScreen.setError(refused.getReason());
                return false;
            }
            if (typed instanceof TypedLine.Command command) { runCommand(format, outgoing, command); return true; }
            if (typed instanceof TypedLine.Text line && line.getLiteral()) outgoing = PhoneChat.literal(outgoing, line.getText());
        }
        // Remove tracking from links (LinkCleaner), when it's on.
        String cleaned = LinkCleaner.apply(prefs, outgoing.getText());
        if (cleaned != null && !cleaned.equals(outgoing.getText())) outgoing = outgoing.withText(cleaned);
        var message = outgoing.forTransport(format);
        var transport = format.transport();
        // Only send encrypted messages (QuickSetup): the same state as the chat's colored lock decides.
        String refused = QuickSetup.sendRefused(QuickSetup.encryptedOnly(prefs), format, protection(outgoing.getConversation(), format));
        if (!refused.isEmpty()) {
            if (conversationScreen != null) conversationScreen.setError(refused); else toast(refused);
            return false;
        }
        String reason = transport.unavailable(this, prefs, message.getConversation());
        if (!reason.isEmpty()) { toast(reason); return false; }
        var current = conversationScreen;
        new Thread(() -> {
            try {
                transport.send(this, message);
                runOnUiThread(() -> { if (conversationScreen == current) sent(); });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (conversationScreen == current) {
                        if (message.getRelation() == null || message.getRelation().getKind() == RelationKind.REPLY) {
                            current.setDraft(message.getText());
                            current.setDraftAttachment(message.getAttachment());
                        }
                        current.setError(error.getMessage() == null ? "Could not send " + format.label : error.getMessage());
                    }
                });
            }
        }, "fluid-send-" + format.name()).start();
        return true;
    }

    /** Runs a slash command off the main thread; /help opens its page, /join and /msg open the chat they name. */
    private void runCommand(MessageProtocol format, OutgoingMessage outgoing, TypedLine.Command command) {
        var current = conversationScreen;
        if (command.getCommand().getName().equals("help")) {
            if (current != null) current.setHelpFamily(command.getFamily());
            return;
        }
        String conversation = outgoing.getConversation();
        new Thread(() -> {
            try {
                var result = PhoneChat.run(this, conversation, format, outgoing.getText(), command);
                runOnUiThread(() -> {
                    String notice = result.optString("notice");
                    if (!notice.isEmpty()) toast(notice);
                    String open = result.optString("open");
                    invalidateRows();
                    if (!open.isEmpty()) chat(open, format);
                    else if (conversationScreen == current) fillChat();
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (conversationScreen != current) return;
                    current.setDraft(outgoing.getText());
                    current.setError(error.getMessage() == null ? "That command didn’t work" : error.getMessage());
                });
            }
        }, "fluid-command").start();
    }

    /** Fetches a received attachment the person tapped, then shows it in place. */
    private void downloadAttachment(ChatLine line) {
        new Thread(() -> {
            try {
                var message = ProtocolStore.get(this).find(line.getId());
                if (message == null) return;
                GatewayClient.download(this, message);
                runOnUiThread(this::fillChat);
            } catch (Exception error) {
                runOnUiThread(() -> toast(error.getMessage() == null ? "Could not download the attachment" : error.getMessage()));
            }
        }, "fluid-download").start();
    }

    private void sent() {
        feedback(root);
        animateNextMessage = true;
        fillChat();
        sync(false);
    }

    private void forwardLive(String body, Attachment attachment) {
        if (attachment == null) { compose(body); return; }
        openRecipientPicker(body, recipients -> {
            if (recipients.size() == 1) chat(recipients.get(0));
            else {
                String group = MmsTransport.thread(this, recipients);
                unsentGroups.put(group, recipients);
                chat(group, MessageProtocol.MMS);
            }
            conversationScreen.setDraft(body);
            conversationScreen.setDraftAttachment(attachment);
        });
    }

    private String simLabel() {
        int sim = prefs.getInt("sim", -1);
        if (sim < 0) return "SIM";
        try {
            var info = getSystemService(SubscriptionManager.class).getActiveSubscriptionInfo(sim);
            return info == null ? "SIM" : "SIM " + (info.getSimSlotIndex() + 1);
        } catch (SecurityException error) { return "SIM"; }
    }
    private void chooseSim() {
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.READ_PHONE_STATE}, 13);
            return;
        }
        var active = getSystemService(SubscriptionManager.class).getActiveSubscriptionInfoList();
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Integer> ids = new ArrayList<>();
        labels.add("System default");
        ids.add(-1);
        if (active != null) for (var sim : active) {
            ids.add(sim.getSubscriptionId());
            labels.add("SIM " + (sim.getSimSlotIndex() + 1) + " · " + sim.getDisplayName());
        }
        SecurityDialogs.options(this, prefs, "Send with", "", labels, index -> {
            prefs.edit().putInt("sim", ids.get(index)).apply();
            if (conversationScreen != null) conversationScreen.setSim(simLabel());
        });
    }
    private boolean animateNextMessage;
    private void fillChat() {
        var screen = conversationScreen;
        if (screen == null) return;
        // Reading and formatting runs off the main thread; only the newest request updates the screen.
        if (chatLoad != null) chatLoad.cancel(true);
        int version = ++chatVersion;
        String chatAddress = address;
        var chatProtocol = activeProtocol;
        String chatGroup = ChatMerges.group(prefs, chatAddress);
        boolean combined = prefs.getBoolean("combineProtocols", false) || ChatMerges.isMerged(prefs, chatAddress);
        boolean looking = resumed;
        chatLoad = chatWorker.submit(() -> {
            try {
                var all = messageRows();
                DateFormat day = DateFormat.getDateInstance(DateFormat.MEDIUM);
                DateFormat time = DateFormat.getTimeInstance(DateFormat.SHORT);
                var store = ProtocolStore.get(this);
                List<ChatLine> entries = new ArrayList<>();
                List<JSONObject> unread = new ArrayList<>();
                List<JSONObject> shown = new ArrayList<>();
                for (int i = all.size() - 1; i >= 0; i--) {
                    if (Thread.currentThread().isInterrupted()) return;
                    JSONObject entry = all.get(i);
                    if (!chatGroup.equals(ChatMerges.group(prefs, rowAddress(entry)))) continue;
                    var format = MessageProtocol.parse(entry.optString("protocol"));
                    if (!combined && chatProtocol.family() != format.family()) continue;
                    if (PhoneChat.hidden(prefs, entry)) continue; // Joins and leaves, while hidden.
                    int kind = entry.getInt("type");
                    if (kind == Telephony.Sms.MESSAGE_TYPE_INBOX && entry.optInt("read", 1) == 0) unread.add(entry);
                    shown.add(entry);
                    long date = displayedTimestamp(entry);
                    String status = entry.optString("status", switch (kind) {
                        case Telephony.Sms.MESSAGE_TYPE_FAILED -> "Couldn’t send";
                        case Telephony.Sms.MESSAGE_TYPE_OUTBOX -> "Sending…";
                        case Telephony.Sms.MESSAGE_TYPE_QUEUED -> "Queued · sends when you have signal";
                        default -> "";
                    });
                    String author = entry.optString("author");
                    if (SmsStore.validRecipient(author)) {
                        var match = contacts.find(author);
                        if (match != null) author = match.name();
                    }
                    entries.add(new ChatLine(entry.getString("id"), entry.getString("body"),
                        messageDay(day, date), kind != Telephony.Sms.MESSAGE_TYPE_INBOX, status, time.format(new Date(date)),
                        author.isBlank() ? null : author, entry.optString("reaction_target").isEmpty() ? null
                            : entry.optString("reaction_target"), store.photo(entry), format,
                        Attachment.fromJson(entry.optJSONObject("attachment"), store.file(entry)),
                        entry.optBoolean("event"), entry.optBoolean("encrypted_text"),
                        Disappearing.expiry(prefs, entry, entry.optString("address")), entry.optBoolean("mention"), date));
                }
                chatRows = shown;
                // Seeing the conversation reads it: clear the unread dot here, in Android's inbox, and on the companion.
                if (looking) MarkedUnread.clear(prefs, chatAddress);
                if (looking && !unread.isEmpty()) markRead(chatAddress, unread);
                if (!Thread.currentThread().isInterrupted()) runOnUiThread(() -> {
                    if (conversationScreen != screen || version != chatVersion || isDestroyed()) return;
                    if (animateNextMessage && !entries.isEmpty()) screen.setAnimatedId(entries.get(entries.size() - 1).getId());
                    animateNextMessage = false;
                    screen.setError(null);
                    screen.setLines(entries);
                });
            } catch (Exception error) {
                if (!Thread.currentThread().isInterrupted()) runOnUiThread(() -> {
                    if (conversationScreen == screen && version == chatVersion && !isDestroyed()) {
                        screen.setError("Unable to open conversation");
                    }
                });
            }
        });
    }

    /** Off the main thread. Marks received texts and protocol messages read and clears their notification. */
    /** The open chat's messages as last shown (fillChat), for Mark unread from here. */
    private volatile List<JSONObject> chatRows = List.of();

    /**
     * Mark unread from here: [line] and every message the other person sent after it count as unread again, here, in
     * Android's own inbox, and on FluidMessages Web. Back in the inbox the chat shows its dot until it's opened again.
     */
    private void markUnreadFrom(ChatLine line) {
        String chatAddress = address;
        var rows = chatRows;
        long from = Long.MAX_VALUE;
        for (JSONObject row : rows) if (row.optString("id").equals(line.getId())) from = row.optLong("date");
        if (chatAddress == null || from == Long.MAX_VALUE) return;
        long since = from;
        MarkedUnread.mark(prefs, chatAddress);
        new Thread(() -> {
            var texts = new ArrayList<String>();
            var companion = new ArrayList<String>();
            var store = ProtocolStore.get(this);
            for (JSONObject row : rows) {
                if (row.optInt("type") != Telephony.Sms.MESSAGE_TYPE_INBOX || row.optLong("date") < since) continue;
                if (row.has("protocol")) {
                    try {
                        var stored = store.find(row.getString("id"));
                        if (stored == null) continue;
                        store.put(stored.put("read", 0));
                        if (!stored.optBoolean("direct") && !stored.getString("id").startsWith("mms-")) companion.add(stored.getString("id"));
                    } catch (Exception ignored) {}
                } else if (!row.optBoolean("hidden")) {
                    texts.add(String.valueOf(row.optLong("id")));
                }
            }
            if (!texts.isEmpty() && hasRole()) {
                var values = new android.content.ContentValues();
                values.put("read", 0);
                values.put("seen", 0);
                try {
                    getContentResolver().update(Telephony.Sms.CONTENT_URI, values,
                        "_id IN (" + String.join(",", java.util.Collections.nCopies(texts.size(), "?")) + ")", texts.toArray(new String[0]));
                } catch (RuntimeException ignored) {}
            }
            invalidateRows();
            if (!companion.isEmpty()) GatewayClient.markUnread(prefs, companion);
            runOnUiThread(() -> { refreshTabBadges(); inbox(); });
        }, "fluid-unread").start();
    }

    private void markRead(String chatAddress, List<JSONObject> rows) {
        var texts = new ArrayList<String>();
        var companion = new ArrayList<String>();
        var direct = new ArrayList<JSONObject>();
        var store = ProtocolStore.get(this);
        var notifications = getSystemService(android.app.NotificationManager.class);
        notifications.cancel(chatAddress.hashCode());
        for (JSONObject row : rows) {
            notifications.cancel(row.optString("address").hashCode());
            if (row.optBoolean("hidden")) {
                try { store.putHidden(new JSONObject(row.toString()).put("read", 1)); } catch (Exception ignored) {}
                continue;
            }
            if (row.has("protocol")) {
                try {
                    var stored = store.find(row.getString("id"));
                    if (stored == null) continue;
                    store.put(stored.put("read", 1));
                    if (!stored.optBoolean("direct") && !stored.getString("id").startsWith("mms-")) companion.add(stored.getString("id"));
                    else if (stored.optBoolean("direct")) direct.add(stored);
                } catch (Exception ignored) {}
            } else {
                texts.add(String.valueOf(row.optLong("id")));
            }
        }
        // Chats this phone connects itself (Telegram) tell the service they were read.
        if (!direct.isEmpty()) DirectProtocols.read(this, direct);
        if (!texts.isEmpty() && hasRole()) {
            var values = new android.content.ContentValues();
            values.put("read", 1);
            values.put("seen", 1);
            try {
                getContentResolver().update(Telephony.Sms.CONTENT_URI, values,
                    "_id IN (" + String.join(",", java.util.Collections.nCopies(texts.size(), "?")) + ")", texts.toArray(new String[0]));
            } catch (RuntimeException ignored) {}
        }
        invalidateRows();
        if (!companion.isEmpty()) GatewayClient.markRead(prefs, companion);
        runOnUiThread(() -> { if (inboxShowing()) fillInbox(); });
    }

    private static String messageDay(DateFormat format, long date) {
        return android.text.format.DateUtils.isToday(date) ? "Today" : format.format(new Date(date));
    }

    private int bounded(String key, int fallback, int min, int max) {
        return Math.max(min, Math.min(max, prefs.getInt(key, fallback)));
    }
    private void feedback(View target) {
        MessageFeedback.vibrate(target, prefs);
        // The open chat's own send sound (ChatSounds), or the usual one.
        MessageFeedback.play(this, prefs, ChatSounds.send(prefs, address), false);
    }

    private static final String[] TONE_VALUES = {"", MessageFeedback.FLUID, MessageFeedback.CLASSIC, MessageFeedback.DEFAULT, MessageFeedback.SILENT};
    private static final String[] TONE_LABELS = {"The usual sound", "Soft", "Classic", "Device default", "Silent"};

    private static String toneLabel(String value) {
        if (value == null || value.isEmpty()) return "Usual";
        for (int i = 1; i < TONE_VALUES.length; i++) if (TONE_VALUES[i].equals(value)) return TONE_LABELS[i];
        return ChatSounds.playable(value) ? "A device tone" : "FluidMessages Web's " + value;
    }

    private String chatSoundsLabel(String key) {
        var own = ChatSounds.read(prefs, key);
        if (own.isEmpty()) return "Usual sounds · choose this chat's own";
        return "Sending: " + toneLabel(own.getSend()) + " · New messages: " + toneLabel(own.getReceive());
    }

    /** Chat details → Sounds: this chat's own send and new-message sounds, or the usual ones (ChatSounds, ChatSoundsPage). */
    private void chatSounds(String key, Runnable back) {
        render("chatSounds");
        contactBack = back;
        heading("Sounds for this chat", "Back", back);
        ChatSoundsPage.mount(root, prefs, key, this::soundsSettings);
    }

    private void contactDetails(String key, String original, Runnable done) {
        String draft = conversationScreen == null ? "" : conversationScreen.getDraft();
        Runnable back = () -> {
            done.run();
            if (conversationScreen != null) conversationScreen.setDraft(draft);
        };
        showContact(key, original, back);
    }

    private void linkAddress(String key, String name, Runnable done) {
        // Telegram, when this phone connects it: a @username or phone number starts the chat (a Secret Chat by default).
        var formats = DirectProtocols.on(prefs, MessageProtocol.TELEGRAM)
            ? List.of(MessageProtocol.MATRIX, MessageProtocol.XMPP, MessageProtocol.EMAIL, MessageProtocol.IRC, MessageProtocol.TELEGRAM)
            : List.of(MessageProtocol.MATRIX, MessageProtocol.XMPP, MessageProtocol.EMAIL, MessageProtocol.IRC);
        String[] labels = formats.stream().map(format -> format.label).toArray(String[]::new);
        SecurityDialogs.options(this, prefs, "Link an address", "", Arrays.asList(labels), which -> {
            var format = formats.get(which);
            String hint = switch (format) {
                case MATRIX -> "@maya:example.org";
                case XMPP -> "maya@example.org or room@conference.example.org";
                case EMAIL -> "maya@example.org";
                case TELEGRAM -> TelegramSettings.secretDefault(prefs) ? "@maya_chen or +1 202 555 0123 · starts a Secret Chat"
                    : "@maya_chen or +1 202 555 0123";
                default -> "nickname or #channel";
            };
            // Suggestions come from this phone's own chats on that service; what's typed never leaves the phone to search.
            LinkAddressPage.show(this, prefs, format.label + " for " + name, format.name().toLowerCase(Locale.ROOT), hint,
                LinkSuggestions.known(prefs), (target, group) -> {
                if (target.isEmpty()) return "Enter an address.";
                new Thread(() -> {
                    try {
                        if (DirectProtocols.on(prefs, format)) DirectProtocols.link(this, key, format, target, name, group);
                        else {
                            GatewayClient.link(prefs, key, format, target, name, group);
                            GatewayClient.refresh(this, prefs);
                        }
                        runOnUiThread(() -> { toast(format.label + " linked"); done.run(); });
                    } catch (Exception error) {
                        runOnUiThread(() -> toast(error.getMessage()));
                    }
                }, "fluid-link").start();
                return null;
            });
        });
    }

    /** Leaving a channel or room, confirmed on its own page; Cancel goes back to its details. */
    /**
     * Remove channel (or room, or group chat), confirmed on a full page: leaves it on the server (an IRC connection on
     * this phone parts it at once) and takes it out of the list. Earlier messages stay, in Archived, like Leave always
     * kept them; joining again brings the chat back (openJoined).
     */
    private void confirmLeave(String key, MessageProtocol format, String noun, String server, Runnable back) {
        render("server-leave");
        heading("Remove " + noun, "Back", back);
        String name = threadTitle(key);
        ServersScreen.leave(root, prefs, noun, name, server, () -> new Thread(() -> {
            try {
                if (DirectProtocols.route(prefs, key, format) != null) DirectProtocols.removeChannel(this, key, format);
                else {
                    GatewayClient.leave(prefs, key, format);
                    GatewayClient.refresh(this, prefs);
                }
                if (!list("archived").contains(key)) toggleAddress("archived", key);
                invalidateRows();
                runOnUiThread(() -> { toast("Removed " + name); inbox(); });
            } catch (Exception error) {
                runOnUiThread(() -> { toast(error.getMessage()); back.run(); });
            }
        }, "fluid-leave").start(), back);
    }

    private void confirmUnlink(String key, MessageProtocol format, Runnable done) {
        SecurityDialogs.page(this, prefs, "Unlink " + format.label + "?",
            "New " + format.label + " messages stop appearing here. Earlier messages stay.", "Unlink", () -> new Thread(() -> {
                try {
                    if (DirectProtocols.route(prefs, key, format) != null) DirectProtocols.unlink(this, key, format);
                    else {
                        GatewayClient.unlink(prefs, key, format);
                        GatewayClient.refresh(this, prefs);
                    }
                    runOnUiThread(done);
                } catch (Exception error) { runOnUiThread(() -> toast(error.getMessage())); }
            }, "fluid-unlink").start(), "Cancel", null, true);
    }

    private void showContact(String key, String original, Runnable back) {
        boolean sample = key.startsWith("demo:");
        boolean phone = !sample && SmsStore.validRecipient(key);
        var contact = phone ? contacts.find(key) : null;
        String name = sample ? original : threadTitle(key);
        var members = sample ? sampleGroupMembers(original) : groupMembers(key);
        render("contact");
        contactBack = back;
        heading("Conversation details", "Done", back);
        Runnable returnToDetails = () -> showContact(key, original, back);
        List<SettingsAction> actions = new ArrayList<>();
        ChatProfile profile = ChatProfile.read(prefs, key);
        String themeLabel = Arrays.stream(MessageStyle.Theme.values()).filter(theme -> theme.name().equals(profile.theme()))
            .map(theme -> theme.label).findFirst().orElse("Global theme");
        actions.add(action("Theme and wallpaper", themeLabel, () -> {
            render("chatAppearance");
            contactBack = returnToDetails;
            heading("Chat appearance", "Back", returnToDetails);
            ProfileEditor.mount(root, prefs, key);
        }));
        if (textSender(key, original, sample, members)) {
            // Short codes and business names are detected as automated senders; this chat can say otherwise.
            String choice = SenderStyle.override(prefs, key);
            SenderStyle detected = sample ? sampleSender(original) : SenderStyle.infer(key);
            String detectedLabel = detected == SenderStyle.AUTOMATED ? "Automated sender" : "Person (SMS)";
            actions.add(action("Sender type", choice.isEmpty() ? "Automatic · " + detectedLabel : SenderStyle.label(choice),
                () -> SecurityDialogs.senderType(this, prefs, name, choice, detectedLabel, value -> {
                    SenderStyle.setOverride(prefs, key, value);
                    invalidateRows();
                    if (!sample) SyncJob.reschedule(this);
                    returnToDetails.run();
                })));
        }
        if (sample) {
            // The sample chats mute like real ones, kept on this screen only. Turning it on asks for how long.
            long muteEnds = sampleMuteEnds(key);
            actions.add(toggleRow("Mute notifications", muteEnds < 0 ? "Choose 1 hour, 6 hours, 1 day, 1 week, or forever"
                : Mutes.rowLabel(muteEnds), muteEnds >= 0, () -> {
                if (muteEnds < 0) { openSampleMute(key, name, returnToDetails); return; }
                sampleMutes.remove(key);
                refreshTabBadges();
                returnToDetails.run();
            }));
        }
        if (!sample) {
            if (!contacts.allowed()) actions.add(action("Allow contacts", "Show saved names and photos",
                () -> requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, PICKER_CONTACT_PERMISSION)));
            // Mute is a switch: on opens its own page to choose 1 hour, 6 hours, 1 day, 1 week, or forever; off unmutes.
            long muteEnds = Mutes.endsFor(prefs, key);
            actions.add(toggleRow("Mute notifications", muteEnds < 0 ? "Choose 1 hour, 6 hours, 1 day, 1 week, or forever"
                : Mutes.rowLabel(muteEnds), muteEnds >= 0, () -> {
                if (muteEnds < 0) { openChatMute(key, returnToDetails); return; }
                Mutes.unmute(prefs, List.of(key));
                refreshTabBadges();
                if (Mutes.endsFor(prefs, key) >= 0) toast("Its whole server is still muted. Unmute the server from its card above the inbox.");
                returnToDetails.run();
            }));
            // This chat's own send and new-message sounds (ChatSounds), when it should sound different.
            actions.add(action("Sounds", chatSoundsLabel(key), () -> chatSounds(key, returnToDetails)));
            // One person on several numbers or apps, or a chat split by mistake (ChatMerges).
            if (!sample && members.isEmpty() && !key.startsWith(Privacy.DECOY)) {
                String mergeGroup = ChatMerges.group(prefs, key);
                if (ChatMerges.isMerged(prefs, key)) {
                    int count = ChatMerges.members(prefs, mergeGroup).size();
                    actions.add(action("Unmerge", "Split back into " + count + " separate chats", () -> {
                        ChatMerges.unmerge(prefs, mergeGroup);
                        mergeReplyTo.remove(mergeGroup);
                        SyncJob.syncSoon(this);
                        toast("Unmerged");
                        inbox();
                    }));
                }
                actions.add(action("Merge with another chat…", "For the same person on another number or app", () -> mergePick(key, returnToDetails)));
            }
            for (String setting : List.of("pinned", "archived")) {
                boolean active = list(setting).contains(key);
                String label = setting.equals("pinned") ? "Pin conversation" : "Archive conversation";
                String detail = switch (setting) {
                    case "pinned" -> active ? "Shown at the top of your inbox" : "Keep this chat at the top";
                    default -> active ? "In Archived" : "Move this chat out of your inbox";
                };
                actions.add(toggleRow(label, detail, active, () -> {
                    toggleAddress(setting, key);
                    returnToDetails.run();
                }));
            }
        }
        // Every chat's Security section says how it's protected, with the same colored badge as its header.
        List<SettingsAction> security = new ArrayList<>();
        var protection = protection(key, activeProtocol);
        security.add(new SettingsAction(SecurityUiKt.getShortLabel(protection), activeProtocol.label + " · " + switch (protection) {
            case FLUIDMESSAGES -> "Only people with your shared encryption key can read these messages.";
            case END_TO_END -> "Only you and the people in this chat can read it.";
            case COMPANION_E2EE -> "End-to-end encrypted. Your FluidMessages server holds the keys to show it in the web app.";
            case IN_TRANSIT -> "Protected on the way to the server, but the server can read it.";
            case PREVIEW -> "RCS isn't available in FluidMessages yet, so nothing is sent this way.";
            case UNVERIFIED -> DirectNearby.trustWords(prefs, key);
            default -> activeProtocol == MessageProtocol.NEARBY ? NearbyText.OPEN_NOTICE : "Your carrier and anyone along the way can read these messages.";
        }, () -> {}, true, protection));
        // Nearby, one to one: Verify <name> (safety code or their code), or Verified.
        var nearbyPerson = sample || activeProtocol != MessageProtocol.NEARBY ? null : DirectProtocols.route(prefs, key, MessageProtocol.NEARBY);
        if (nearbyPerson != null && !nearbyPerson.optBoolean("group")) {
            String who = nearbyPerson.optString("title").split(" · ")[0];
            var trust = DirectNearby.person(prefs, nearbyPerson);
            boolean changed = !trust.getChangedKey().isEmpty();
            security.add(action(changed ? "Check " + who + "’s new key" : NearbyPeople.INSTANCE.verified(trust) ? "Verified" : "Verify " + who,
                changed ? "Messages are on hold until you decide" : NearbyPeople.INSTANCE.verified(trust)
                    ? "You checked " + who + "’s key in person" : "Compare the safety code, or scan their code",
                () -> nearby("verify:" + key)));
        }
        // IRC, Matrix, and XMPP chats: a Connection section with the status, Reconnect or Connect, Disconnect, and
        // Reconnect automatically (ConnectionsUi); a channel's Rejoin automatically goes there too.
        String connectionAccount = sample ? (SampleInbox.connection(original).isEmpty() ? "" : ConnectionNow.SAMPLE_CHAT + original)
            : PhoneChat.chatServer(this, key);
        List<SettingsAction> connection = new ArrayList<>();
        var channel = GatewayClient.channel(prefs, key);
        boolean irc = channel != null || sample && original.startsWith("#");
        // One person, not a group or channel: Block, and Ways to reach them (another address of theirs, linked here).
        boolean group = irc || !members.isEmpty() || key.startsWith("mms:") || (sample ? SAMPLE_GROUPS.containsKey(original) : groupRoute(key) != null);
        List<SettingsAction> ways = new ArrayList<>();
        boolean linking = !sample && (CloudBackup.paired(this) || DirectProtocols.anyOn(prefs));
        if (linking) {
            // Linked addresses let one contact be reached on several protocols, in one chat when combined.
            for (var link : GatewayClient.links(prefs, key)) {
                var format = MessageProtocol.parse(link.optString("protocol"));
                String via = GatewayClient.via(prefs, key, format);
                if (format == MessageProtocol.IRC && link.optBoolean("group")) {
                    // Rejoin automatically (Keep joined): join as soon as the connection opens, or only when you open
                    // the channel (ChatExtras). A real switch, in the Connection section.
                    boolean keep = PhoneChat.keepJoined(prefs, link);
                    (connectionAccount.isEmpty() ? actions : connection).add(toggleRow("Rejoin automatically", keep
                        ? "Joins this channel as soon as you connect"
                        : "Off: joins only when you open this channel. It stays in your list.",
                        keep, () -> { PhoneChat.setKeepJoined(this, link, !keep); returnToDetails.run(); }));
                    boolean shown = !PhoneChat.hideJoins(prefs);
                    actions.add(toggleRow("Show joins and leaves", "In every channel and room", shown,
                        () -> { prefs.edit().putBoolean("hideJoins", shown).apply(); returnToDetails.run(); }));
                    // Channels this network needs joined first (IrcJoins): tap one to stop joining it first.
                    for (String first : PhoneJoinFirst.of(this, link)) {
                        actions.add(action(IrcJoins.detailsLine(first), "Tap to stop. If the network still needs it, FluidMessages adds it back.",
                            () -> new Thread(() -> {
                                try { PhoneJoinFirst.forget(this, link, first); } catch (Exception ignored) {}
                                runOnUiThread(returnToDetails);
                            }, "fluid-join-first").start()));
                    }
                }
                boolean directChannel = link.optBoolean("direct") && link.optBoolean("group") && !link.optBoolean("server_chat");
                if (link.optBoolean("group") && (directChannel || !link.optString("account").isEmpty())
                        && AccountKeys.INSTANCE.getServerServices().contains(format.name().toLowerCase(Locale.ROOT))) {
                    // A channel or room on a server, joined here or on FluidMessages Web: remove it, on its own page.
                    String noun = format == MessageProtocol.IRC ? "channel" : format == MessageProtocol.MATRIX ? "room" : "group chat";
                    String account = directChannel ? PhoneChat.directAccountId(this, format) : link.optString("account");
                    String server = format.label + " · " + (account.isEmpty() ? link.optString("target") : AccountKeys.INSTANCE.serverName(account))
                        + (via.isEmpty() ? "" : " · " + via) + (directChannel ? " · on this phone" : "");
                    actions.add(action("Remove " + noun, "Leaves it and takes it out of your list · " + server,
                        () -> confirmLeave(key, format, noun, server, returnToDetails)));
                    continue;
                }
                (group ? actions : ways).add(action(format.label + " · " + link.optString("target"), (via.isEmpty() ? "" : via + " · ") + "Linked · tap to unlink",
                    () -> confirmUnlink(key, format, returnToDetails)));
            }
        }
        // The button above their linked addresses. With no chat account yet, it opens Accounts to add one first.
        Runnable addWay = group || key.startsWith(Privacy.DECOY) ? null
            : sample ? () -> toast("Sample: nothing is linked. Try it in a real chat.")
            : linking ? () -> linkAddress(key, name, returnToDetails)
            : () -> accounts(returnToDetails);
        if (!sample && key.startsWith(Privacy.DECOY)) {
            actions.add(action("Edit this decoy chat", "Only on this phone · never sent",
                () -> editDecoy(name, returnToDetails)));
        } else if (!sample) {
            groupActions(key, members, actions, returnToDetails);
            securityActions(key, name, security, returnToDetails);
        }
        refreshContact = returnToDetails;
        String topic = channel == null ? (irc ? "Antenna tuning tonight at seven" : "") : channel.optString("topic");
        String subtitle = irc ? (topic.isEmpty() ? "IRC channel" : "Topic: " + topic) + " · " + (members.size() + (channel == null ? 1 : 0)) + " people"
            : members.isEmpty() ? (sample ? "Sample contact" : phone ? key : "Conversation")
            : (sample ? "Sample group · " : "") + (members.size() + 1) + " members including you";
        // Contact info: a tap copies it; a long press offers Message, Call, Email, or Map, where they apply.
        List<SettingsAction> info = new ArrayList<>();
        if (phone && contact != null) {
            for (var field : ContactFields.forNumber(this, key)) info.add(new SettingsAction(field.getLabel(), field.getValue(),
                () -> copyToClipboard(field.getLabel(), field.getValue()), false, null, null, null, () -> useContactField(field, name), "More options"));
        }
        if (info.isEmpty() && members.isEmpty() && !sample && !key.startsWith(Privacy.DECOY)) {
            // A number that isn't in Contacts, or a username on Matrix, XMPP, Telegram, IRC, or Email: still one tap to copy.
            String shown = phone ? key : key.replaceFirst("^[a-z]+:", "");
            String label = phone ? "Phone number" : activeProtocol != null ? activeProtocol.label + " address" : "Address";
            info.add(new SettingsAction(label, shown, () -> copyToClipboard(label, shown)));
        }
        // A merged chat lists every address in it, each one tap to copy (ChatMerges).
        if (!sample && ChatMerges.isMerged(prefs, key)) {
            for (String member : ChatMerges.members(prefs, ChatMerges.group(prefs, key))) {
                if (member.equals(key)) continue;
                String shownMember = member.replaceFirst("^[a-z]+:", "");
                String memberLabel = SmsStore.validRecipient(member) ? "Phone number" : "Also merged here";
                info.add(new SettingsAction(memberLabel, shownMember, () -> copyToClipboard(memberLabel, shownMember)));
            }
        }
        BlockChoice block = group || key.startsWith(Privacy.DECOY) ? null : sample
            ? new BlockChoice(name, sampleBlocked(original), on -> setSampleBlocked(original, on))
            : new BlockChoice(name, list("blocked").contains(key), on -> setBlocked(List.of(key), on));
        ConversationDetails.mount(root, prefs, name, initials(name), subtitle, sample ? samplePhoto(name) : 0,
            contact == null ? null : contact.photo(), key, reachOptions(key, original, name, sample),
            phone ? () -> editContact(key) : null, actions, members, security, info, block, connectionAccount, connection,
            ways, addWay, ReachWays.detail(linking || sample), key, activeProtocol.name(), sample ? original : "");
    }

    /** The Connections page, from the inbox's filter menu: every server, with its status, a switch, and Reconnect. */
    private void connectionsPage(boolean sample) {
        Runnable back = sample ? this::sampleInbox : this::inbox;
        render("connections");
        heading("Connections", "Back", back);
        ConnectionsScreen.mount(root, prefs, sample, this::protocolSettings);
    }

    /** Blocks or unblocks [keys] (a chat, or all of a person's chats and numbers): the inbox's Blocked folder. */
    private void setBlocked(List<String> keys, boolean on) {
        for (String key : keys) {
            if (on) blockChat(key);
            else if (list("blocked").contains(key)) toggleAddress("blocked", key);
        }
        invalidateRows();
        SyncJob.syncSoon(this);
        refreshTabBadges();
        toast(on ? "Blocked" : "Unblocked");
    }

    /** Sample chats blocked or unblocked from their details, on this screen only. */
    private final Set<String> sampleUnblockedNow = new HashSet<>();

    private boolean sampleBlocked(String name) {
        return sampleBlockedNow.contains(name) || SampleInbox.BLOCKED.contains(name) && !sampleUnblockedNow.contains(name);
    }

    private void setSampleBlocked(String name, boolean on) {
        if (on) { sampleBlockedNow.add(name); sampleUnblockedNow.remove(name); }
        else { sampleBlockedNow.remove(name); if (SampleInbox.BLOCKED.contains(name)) sampleUnblockedNow.add(name); }
        refreshTabBadges();
        toast(on ? "Sample: " + name + " is blocked" : "Sample: " + name + " is unblocked");
    }

    /** Whether this is a one-to-one text chat, where a sender can be shown as automated or as a person. */
    private boolean textSender(String key, String original, boolean sample, List<?> members) {
        if (!members.isEmpty() || key.startsWith("mms:") || key.startsWith(Privacy.DECOY)) return false;
        if (sample) {
            for (String[] contact : SAMPLES) if (contact[0].equals(original) && !SAMPLE_GROUPS.containsKey(original)) {
                var formats = sampleFormats(contact);
                return formats.contains(MessageProtocol.SMS) || formats.contains(MessageProtocol.MMS);
            }
            return false;
        }
        if (SmsStore.validRecipient(key)) return true;
        if (key.equals(address)) return activeProtocol == MessageProtocol.SMS || activeProtocol == MessageProtocol.MMS;
        // A business name or other sender ID that only texts, reached from the inbox menu.
        return SenderStyle.infer(key) == SenderStyle.AUTOMATED && formats(key).isEmpty();
    }

    /** What tapping a saved contact detail does: message or call a number, write an email, open a site or map. */
    private void useContactField(ContactField field, String name) {
        String value = field.getValue();
        switch (field.getKind()) {
            case PHONE -> {
                List<String[]> items = new ArrayList<>();
                List<Runnable> runs = new ArrayList<>();
                if (MessageProtocol.SMS.enabled(prefs) && hasRole()) { items.add(new String[]{"Message", "Text " + value}); runs.add(() -> chat(value, MessageProtocol.SMS)); }
                if (Calling.allowed(prefs, Calling.Method.PHONE) || Calling.sipReady(prefs)) { items.add(new String[]{"Call", value}); runs.add(() -> placeCall(value)); }
                items.add(new String[]{"Copy", "Copy the number"});
                runs.add(() -> copyToClipboard(field.getLabel(), value));
                SecurityDialogs.chooseOne(this, prefs, name + " · " + field.getLabel(), "", items, index -> runs.get(index).run());
            }
            case EMAIL -> openExternal(new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(value))));
            case SIP -> startCall("sip:" + value.replaceFirst("^sip:", ""), name, false, "SIP");
            case WEBSITE -> openExternal(new Intent(Intent.ACTION_VIEW, Uri.parse(value.matches("(?i)^https?://.*") ? value : "https://" + value)));
            case ADDRESS -> openExternal(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(value))));
            default -> copyToClipboard(field.getLabel(), value);
        }
    }

    private void openExternal(Intent intent) {
        try { startActivity(intent); } catch (android.content.ActivityNotFoundException error) { toast("No app on this phone can open that"); }
    }

    private void copyToClipboard(String label, String value) {
        getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText(label, value));
        toast("Copied");
    }

    private Runnable contactBack;
    private Runnable refreshContact;

    /** Every way to message, call, or video call this chat, for the buttons under its name. */
    private List<ReachOption> reachOptions(String key, String original, String name, boolean sample) {
        List<ReachOption> options = new ArrayList<>();
        if (sample) {
            for (String[] contact : SAMPLES) {
                if (!contact[0].equals(original)) continue;
                for (var format : sampleFormats(contact)) options.add(new ReachOption(ReachOption.MESSAGE, format.label, name,
                    () -> sampleChat(contact, format)));
                // Pretend calls open the real call screen, with this chat's wallpaper; nothing is dialed or sent.
                if (!SAMPLE_GROUPS.containsKey(original) && !original.equals("Trail Alerts")) {
                    options.add(new ReachOption(ReachOption.CALL, "Phone", samplePhone(original),
                        () -> startActivity(CallHub.demo(this, key, name, false, "Phone", Encryption.NONE))));
                }
                if (contact[5].equals("Matrix") || original.equals("Maya Chen")) {
                    options.add(new ReachOption(ReachOption.CALL, "Matrix", sampleMatrix(original),
                        () -> startActivity(CallHub.demo(this, key, name, false, "Matrix", Encryption.END_TO_END))));
                    options.add(new ReachOption(ReachOption.VIDEO, "Matrix", sampleMatrix(original),
                        () -> startActivity(CallHub.demo(this, key, name, true, "Matrix", Encryption.END_TO_END))));
                }
                if (original.equals("Maya Chen") || contact[5].equals("XMPP")) {
                    options.add(new ReachOption(ReachOption.CALL, "XMPP", "maya@example.org",
                        () -> startActivity(CallHub.demo(this, key, name, false, "XMPP", Encryption.END_TO_END))));
                    options.add(new ReachOption(ReachOption.VIDEO, "XMPP", "maya@example.org",
                        () -> startActivity(CallHub.demo(this, key, name, true, "XMPP", Encryption.END_TO_END))));
                }
                if (!SAMPLE_GROUPS.containsKey(original) && !original.equals("Trail Alerts")) {
                    options.add(new ReachOption(ReachOption.CALL, "SIP", samplePhone(original),
                        () -> startActivity(CallHub.demo(this, key, name, false, "SIP", Encryption.IN_TRANSIT))));
                }
                if (meetingLinks()) {
                    options.add(new ReachOption(ReachOption.CALL, "Meeting link", MeetingPages.summary(prefs),
                        () -> startActivity(CallHub.demo(this, key, name, false, "Meeting link", Encryption.IN_TRANSIT))));
                    options.add(new ReachOption(ReachOption.VIDEO, "Meeting link", MeetingPages.summary(prefs),
                        () -> startActivity(CallHub.demo(this, key, name, true, "Meeting link", Encryption.IN_TRANSIT))));
                }
                // Sample IRC channels hide Call and Video too, like live ones (IrcCalls).
                return IrcCalls.filter(options, sampleFormats(contact), IrcCalls.allowed(prefs));
            }
            return options;
        }
        if (key.startsWith(Privacy.DECOY)) {
            options.add(new ReachOption(ReachOption.MESSAGE, "SMS", name, () -> chat(key, MessageProtocol.SMS)));
            return options;
        }
        for (var format : formats(key)) {
            String target = key;
            for (var link : GatewayClient.links(prefs, key)) {
                if (MessageProtocol.parse(link.optString("protocol")) == format) target = link.optString("target", key);
            }
            if (key.startsWith("mms:")) target = name;
            options.add(new ReachOption(ReachOption.MESSAGE, format.label, target, () -> chat(key, format)));
        }
        if (SmsStore.validRecipient(key) && Calling.allowed(prefs, Calling.Method.PHONE)) {
            options.add(new ReachOption(ReachOption.CALL, "Phone", key, () -> placeCall(key)));
        }
        if (SmsStore.validRecipient(key) && Calling.sipReady(prefs)) {
            options.add(new ReachOption(ReachOption.CALL, "SIP", key, () -> startCall(key, name, false, "SIP")));
        }
        if (CallHub.xmppCallable(prefs, key)) {
            String target = CallHub.xmppTarget(prefs, key);
            options.add(new ReachOption(ReachOption.CALL, "XMPP", target, () -> startCall(key, name, false, "XMPP")));
            options.add(new ReachOption(ReachOption.VIDEO, "XMPP", target, () -> startCall(key, name, true, "XMPP")));
        }
        if (meetingLinks() && !formats(key).isEmpty()) {
            // A meeting link works with anyone on any service: they tap it to join in their browser or the meeting app.
            String server = MeetingPages.summary(prefs);
            options.add(new ReachOption(ReachOption.CALL, "Meeting link", server, () -> startMeeting(key, false)));
            options.add(new ReachOption(ReachOption.VIDEO, "Meeting link", server, () -> startMeeting(key, true)));
        }
        if (CallHub.callable(prefs, key)) {
            String target = GatewayClient.links(prefs, key).stream()
                .filter(link -> MessageProtocol.parse(link.optString("protocol")) == MessageProtocol.MATRIX)
                .map(link -> link.optString("target")).findFirst().orElse(name);
            options.add(new ReachOption(ReachOption.CALL, "Matrix", target, () -> { if (!callBlocked(Calling.Method.MATRIX)) startActivity(CallHub.screen(this, key, name, false, null)); }));
            options.add(new ReachOption(ReachOption.VIDEO, "Matrix", target, () -> { if (!callBlocked(Calling.Method.MATRIX)) startActivity(CallHub.screen(this, key, name, true, null)); }));
        }
        // An IRC channel or private chat hides Call and Video unless Settings → Accounts → IRC turns them on (IrcCalls).
        return IrcCalls.filter(options, formats(key), IrcCalls.allowed(prefs));
    }

    /** Fictional numbers in the reserved 555-01xx range, and Matrix IDs on example.org, for the sample inbox. */
    static String samplePhone(String name) {
        // Real-looking US numbers in the 555-0100 to 555-0199 range, which is reserved for fiction and never rings anyone.
        String[] areas = {"415", "212", "312", "206", "617", "503", "720", "404", "512", "305"};
        int hash = Math.abs(name.hashCode());
        return "(" + areas[hash % areas.length] + ") 555-01" + String.format(java.util.Locale.ROOT, "%02d", (hash / 7) % 100);
    }
    static String sampleMatrix(String name) { return "@" + name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z]", "") + ":example.org"; }

    /** A linked group's route: its protocol, target, and whether the phone or the companion connects it. */
    private record GroupRoute(MessageProtocol format, String target, boolean direct) {}

    private GroupRoute groupRoute(String key) {
        if (key.startsWith("mms:")) return new GroupRoute(MessageProtocol.MMS, key, true);
        for (var format : List.of(MessageProtocol.MATRIX, MessageProtocol.XMPP, MessageProtocol.IRC)) {
            var direct = DirectProtocols.route(prefs, key, format);
            for (var route : direct == null ? GatewayClient.links(prefs, key) : List.of(direct)) {
                if (MessageProtocol.parse(route.optString("protocol")) != format) continue;
                String target = route.optString("target");
                boolean group = route.optBoolean("group") || format == MessageProtocol.IRC && target.startsWith("#")
                    || format == MessageProtocol.MATRIX && (target.startsWith("!") || target.startsWith("#"));
                if (group) return new GroupRoute(format, target, direct != null);
            }
        }
        return null;
    }

    private void groupActions(String key, List<GroupMember> members, List<SettingsAction> actions, Runnable refresh) {
        var group = groupRoute(key);
        if (group == null) return;
        String hint = switch (group.format()) {
            case MMS -> "Phone number";
            case MATRIX -> "@maya:example.org";
            case XMPP -> "maya@example.org";
            default -> "Nickname";
        };
        actions.add(action("Add people", group.format() == MessageProtocol.MMS ? "Starts a new group text with everyone"
            : "Invite someone to this " + group.format().label + " group", () -> {
            SecurityDialogs.form(this, prefs, "Add someone", "", List.<String[]>of(new String[]{"Who to add", "", hint,
                group.format() == MessageProtocol.MMS ? "phone" : "email"}), "Add", null, values -> {
                if (values[0].trim().isEmpty()) return "Enter who to add.";
                changeMember(key, group, true, values[0].trim(), refresh);
                return null;
            }, null);
        }));
        if (members.isEmpty() && group.format() != MessageProtocol.XMPP && group.format() != MessageProtocol.IRC) return;
        actions.add(action("Remove someone", switch (group.format()) {
            case MMS -> "Starts a new group text without them";
            case MATRIX -> "Needs permission to remove people in this room";
            default -> "Needs moderator or operator rights";
        }, () -> {
            if (members.isEmpty()) {
                SecurityDialogs.form(this, prefs, "Remove someone", "", List.<String[]>of(new String[]{
                    group.format() == MessageProtocol.XMPP ? "Their nickname in the room" : "Nickname", "", "", "text"}), "Remove", null, values -> {
                    if (values[0].trim().isEmpty()) return "Enter their nickname.";
                    changeMember(key, group, false, values[0].trim(), refresh);
                    return null;
                }, null);
                return;
            }
            String[] names = members.stream().map(GroupMember::getName).toArray(String[]::new);
            SecurityDialogs.options(this, prefs, "Remove someone", "", Arrays.asList(names), which -> {
                var member = members.get(which);
                String id = member.getAddress().isEmpty() ? member.getName() : member.getAddress();
                SecurityDialogs.page(this, prefs, "Remove " + member.getName() + "?", "", "Remove",
                    () -> changeMember(key, group, false, id, refresh), "Cancel", null, true);
            });
        }));
    }

    private void changeMember(String key, GroupRoute group, boolean add, String member, Runnable refresh) {
        if (member.isEmpty()) return;
        if (group.format() == MessageProtocol.MMS) {
            // Carriers treat every set of people as its own group text, so a change opens a new conversation.
            var people = new ArrayList<>(groupNumbers(key));
            if (add) {
                if (!SmsStore.validRecipient(member)) { toast("Enter a phone number"); return; }
                people.add(member);
            } else people.removeIf(number -> number.equals(member) || PhoneNumberUtils.compare(number, member));
            if (people.size() < 2) { toast("A group text needs at least two other people"); return; }
            String next = MmsTransport.thread(this, people);
            unsentGroups.put(next, people);
            toast("Group texts can't change members, so this is a new group");
            chat(next, MessageProtocol.MMS);
            return;
        }
        new Thread(() -> {
            try {
                if (group.direct()) DirectProtocols.changeMember(this, key, group.format(), add, member);
                else GatewayClient.changeMember(prefs, key, group.format(), add, member);
                runOnUiThread(() -> { toast(add ? "Invited " + member : "Removed " + member); refresh.run(); });
            } catch (Exception error) {
                runOnUiThread(() -> toast(error.getMessage() == null ? "Couldn't change the group" : error.getMessage()));
            }
        }, "fluid-members").start();
    }

    /** The protocol a chat opens with, as chat(number) picks it. */
    private MessageProtocol preferredFormat(String number) {
        var routes = formats(number);
        return routes.isEmpty() ? MessageProtocol.SMS : MessageProtocol.preferred(prefs, number, routes);
    }

    private void announceTimer(String key, MessageProtocol format, int before) {
        int after = Disappearing.seconds(prefs, key);
        if (after != before) announceSetting(key, format, ExtrasKt.timerNoticeText(after));
    }

    /**
     * Tells the other person about a chat setting change they'd notice, as a plain-text notice any app can read and
     * FluidMessages shows as an outlined note. Not when "Announce chat setting changes" is off, and never from sample or
     * decoy chats, where nothing is sent. Goes quietly: it never touches the composer's draft.
     */
    private void announceSetting(String key, MessageProtocol format, String text) {
        if (!prefs.getBoolean(ANNOUNCE_SETTINGS, true) || key.startsWith("demo:") || key.startsWith(Privacy.DECOY) || Privacy.decoyMode(prefs)) return;
        var transport = format.transport();
        if (!transport.unavailable(this, prefs, key).isEmpty()) return;
        var message = new OutgoingMessage(key, key.startsWith("mms:") ? groupNumbers(key) : List.of(key), text, null,
            prefs.getInt("sim", -1), null).forTransport(format);
        new Thread(() -> {
            try {
                transport.send(this, message);
                runOnUiThread(() -> { invalidateRows(); sync(false); });
            } catch (Exception error) {
                runOnUiThread(() -> toast("Couldn't tell them about the change"));
            }
        }, "fluid-announce").start();
    }

    /** XMPP chats: Encryption (OMEMO), with each device's fingerprint and a choice per device. */
    private void omemoAction(String key, List<SettingsAction> security, Runnable refresh) {
        var direct = DirectProtocols.route(prefs, key, MessageProtocol.XMPP);
        var phone = DirectProtocols.xmpp();
        var device = phone == null ? null : phone.omemo();
        if (direct != null) {
            String target = direct.optString("target");
            if (direct.optBoolean("group")) {
                security.add(action("Encryption (OMEMO)", "Group chats from this phone aren't locked yet. FluidMessages Web locks members-only groups.", () -> {}));
                return;
            }
            security.add(action("Encryption (OMEMO)", device == null ? "Not ready on this phone yet" : "Devices and fingerprints", () -> {
                if (device == null) { toast("OMEMO isn't ready on this phone yet. Connect XMPP and try again."); return; }
                OmemoPage.show(this, prefs, "this phone", () -> device.page(target),
                    (jid, id, trust) -> { device.setTrust(jid, id, trust); return device.page(target); },
                    uri -> device.verifyLink(target, uri));
            }));
        } else {
            security.add(action("Encryption (OMEMO)", "Devices and fingerprints on FluidMessages Web", () ->
                OmemoPage.show(this, prefs, "FluidMessages Web", () -> GatewayClient.omemo(prefs, key),
                    (jid, id, trust) -> GatewayClient.omemoTrust(prefs, key, jid, id, trust),
                    uri -> GatewayClient.omemoLink(prefs, key, uri))));
        }
    }

    /** How protected this chat is: FluidMessages encryption, an encrypted room on the companion, or the protocol's own. */
    private Encryption protection(String key, MessageProtocol format) {
        if (format != MessageProtocol.RCS && SmsCrypto.active(prefs, key, format)) return Encryption.FLUIDMESSAGES;
        if (GatewayClient.encrypted(prefs, key, format)) return Encryption.COMPANION_E2EE;
        // Nearby: open channels aren't secret (red); rooms with a passphrase and one-to-one chats are end-to-end encrypted.
        if (format == MessageProtocol.NEARBY) return DirectNearby.encryption(prefs, key);
        if (format == MessageProtocol.XMPP) {
            // XMPP connected from this phone: locked with OMEMO when its last message was locked for all trusted devices.
            var direct = DirectProtocols.route(prefs, key, MessageProtocol.XMPP);
            if (direct != null && !direct.optBoolean("group") && PhoneOmemo.locked(this, direct.optString("target"))) return Encryption.END_TO_END;
        }
        // Telegram Secret Chats are end-to-end encrypted; cloud chats are encrypted on the way to Telegram only.
        if (format == MessageProtocol.TELEGRAM && DirectTelegram.secretChat(prefs, key)) return Encryption.END_TO_END;
        return format.transport().getCapabilities().getEncryption();
    }

    /** The Security section of a conversation's details: encryption, disappearing messages, hiding, and its code. */
    private void securityActions(String key, String name, List<SettingsAction> security, Runnable refresh) {
        var format = activeProtocol;
        if (format == MessageProtocol.XMPP && !key.startsWith("demo:")) omemoAction(key, security, refresh);
        String choice = SmsCrypto.chatChoice(prefs, key);
        boolean on = SmsCrypto.wanted(prefs, key, format);
        String state = on ? (SmsCrypto.active(prefs, key, format) ? "On" : "On · needs a key") : "Off";
        String source = choice.isEmpty() ? " · " + format.label + " default" : " · set for this chat";
        security.add(action("FluidMessages encryption", state + source, () -> SecurityDialogs.chatEncryption(this, prefs, name,
            format.label, choice, SmsCrypto.globalOn(prefs, format), SmsCrypto.chatKey(prefs, key), !SmsCrypto.defaultKey(prefs).isEmpty(),
            value -> {
                SmsCrypto.setChatChoice(prefs, key, value);
                boolean now = SmsCrypto.wanted(prefs, key, format);
                if (now != on) announceSetting(key, format, ExtrasKt.encryptionNoticeText(now));
                invalidateRows();
                refresh.run();
            },
            value -> { try { SmsCrypto.setChatKey(prefs, key, value); } catch (Exception error) { toast("Could not save the key"); } refresh.run(); },
            () -> { try { SmsCrypto.setChatKey(prefs, key, ""); } catch (Exception ignored) {} refresh.run(); })));
        boolean ownTimer = prefs.contains("disappear." + key);
        security.add(action("Disappearing messages", Disappearing.label(Disappearing.seconds(prefs, key)) + (ownTimer ? "" : " · default"),
            () -> SecurityDialogs.disappearing(this, prefs, "Disappearing messages", ownTimer ? Disappearing.seconds(prefs, key) : -1,
                Disappearing.label(Disappearing.globalSeconds(prefs)), seconds -> {
                    int before = Disappearing.seconds(prefs, key);
                    Disappearing.set(prefs, key, seconds);
                    announceTimer(key, format, before);
                    SyncJob.reschedule(this);
                    invalidateRows();
                    refresh.run();
                }, format.isText())));
        boolean hidden = HiddenChats.addressHidden(prefs, key);
        if (!Privacy.vaultExists(prefs)) {
            security.add(action("Hide this conversation", "Set up the private folder first", this::privacySettings));
        } else if (hidden) {
            security.add(action("Show in the inbox again", "Chats in the private folder only appear after you enter the passcode", () ->
                new Thread(() -> {
                    try {
                        HiddenChats.restore(this, key);
                        Privacy.setHidden(prefs, "hidden.addresses", key, false);
                        invalidateRows();
                        runOnUiThread(() -> { toast(name + " is back in the inbox"); refresh.run(); });
                    } catch (Exception error) { runOnUiThread(() -> toast(error.getMessage())); }
                }, "fluid-unhide").start()));
        } else {
            security.add(action("Hide this conversation", "Only shows after you type the private folder passcode in search", () ->
                SecurityDialogs.page(this, prefs, "Hide " + name + "?",
                    "Its texts move out of Android's shared message store into FluidMessages' encrypted vault, so "
                        + "other apps, Android search, and FluidMessages Web won't show them. New texts go straight to the "
                        + "vault, with an alert that names no one.",
                    "Hide", () -> new Thread(() -> {
                        Privacy.setHidden(prefs, "hidden.addresses", key, true);
                        HiddenChats.sweep(this);
                        invalidateRows();
                        runOnUiThread(() -> { toast(name + " is hidden"); refresh.run(); });
                    }, "fluid-hide").start(), "Cancel", null)));
        }
        lockRows(Privacy.chatScope(key), name, "this chat", "Chat lock", security, refresh);
    }

    /**
     * A lock's switches, the same in a chat's details and in Settings → Chat locks: the lock itself, and once it's on,
     * "Use your phone's screen lock" under it. [what] is "this chat" or "these chats".
     */
    private void lockRows(String scope, String name, String what, String label, List<SettingsAction> rows, Runnable done) {
        boolean locked = Privacy.hasLock(prefs, scope);
        boolean screen = Privacy.usesScreenLock(prefs, scope);
        boolean one = what.equals("this chat");
        rows.add(toggleRow(label, !locked ? (one ? "Off · turn on to hide its preview and ask to unlock before it opens"
                : "Off · turn on to hide their previews and ask to unlock before they open")
                : screen ? "On · asks for your phone's PIN, fingerprint, or face to open " + what
                : "On · asks for a passcode to open " + what, locked, () -> {
            if (locked) unlockLock(scope, "Turn off the lock", () -> {
                Privacy.removeLock(prefs, scope);
                invalidateRows();
                done.run();
            });
            else turnOnLock(scope, name, done);
        }));
        if (!locked) return;
        boolean ready = phoneLockReady();
        rows.add(toggleRow("Use your phone's screen lock", screen ? "Ask for your phone's PIN, fingerprint, or face to open " + what
            : ready ? "Off · asks for a FluidMessages passcode instead"
            : "Off · your phone has no screen lock. Set one in your phone's settings to use it here.", screen, () -> {
            if (screen) unlockLock(scope, "Use a passcode instead", () -> newPasscode(scope, name, false, done));
            else if (!ready) openSecuritySettings();
            else unlockLock(scope, "Use your phone's screen lock", () -> withPhoneLock("Use your phone's screen lock", () -> {
                Privacy.setScreenLock(prefs, scope);
                invalidateRows();
                done.run();
            }));
        }));
    }

    /**
     * Turns a chat or kind lock on. It uses the phone's screen lock, asking for it once to confirm; a phone without a
     * screen lock gets a passcode instead, and the passcode page says why.
     */
    private void turnOnLock(String scope, String name, Runnable done) {
        if (!phoneLockReady()) { newPasscode(scope, name, true, done); return; }
        withPhoneLock("Lock " + name, () -> {
            Privacy.setScreenLock(prefs, scope);
            invalidateRows();
            done.run();
        });
    }

    /** A new passcode for a lock, which replaces the screen lock if it used that. */
    private void newPasscode(String scope, String name, boolean noScreenLock, Runnable done) {
        SecurityDialogs.code(this, prefs, "Passcode for " + name, (noScreenLock
                ? "Your phone has no screen lock, so this lock uses a passcode. To use your PIN, fingerprint, or face, set a "
                    + "screen lock in your phone's settings first. " : "")
                + "You'll be asked for it each time you open " + (scope.startsWith("protocol:") ? "these chats." : "this chat."),
            true, 4, false, value -> new Thread(() -> {
                try {
                    Privacy.setCode(prefs, scope, value);
                    invalidateRows();
                    runOnUiThread(() -> { toast("Passcode saved"); done.run(); });
                } catch (Exception error) { runOnUiThread(() -> toast("Could not save the passcode")); }
            }, "fluid-set-code").start());
    }

    /** Opens the made-up conversation editor, for a new chat (name null) or an existing one. */
    private void editDecoy(String name, Runnable back) {
        render("decoy");
        contactBack = back;
        heading(name == null ? "New decoy chat" : name, "Back", back);
        root.setPadding(dp(18), root.getPaddingTop(), dp(18), root.getPaddingBottom());
        DecoyEditor.mount(root, prefs, name, () -> { invalidateRows(); back.run(); });
    }

    /**
     * Settings → Privacy: who sees what. Quick setup, hiding chats (private folder, decoy mode, app icon), requests and
     * spam, disappearing messages, and what typing and links give away. Locks, encryption, and Tor are on Security.
     */
    private void privacySettings() {
        render("privacy");
        heading("Privacy", "Settings", this::settings);
        boolean decoy = Privacy.decoyMode(prefs);
        List<SettingsSection> sections = new ArrayList<>();
        // Quick setup (QuickSetup): a few settings at once, for people who don't want to learn every switch.
        sections.add(new SettingsSection("Quick setup", List.of(action(QuickSetup.label(prefs),
            "Pick what fits you. Each choice says who it's for and what it doesn't protect.", this::quickSetup))));
        List<SettingsAction> tools = new ArrayList<>();
        // In decoy mode these stay out of sight, so someone looking can't tell anything is hidden.
        if (!decoy) {
            tools.add(action("Private folder", Privacy.vaultExists(prefs) ? "Set up · open from the inbox filter menu or search"
                : "Keep chats out of your inbox, behind your fingerprint or a passcode", this::hiddenChatsSettings));
            tools.add(action("Decoy mode", "If someone else is using your phone, show only pretend chats and the ones you choose",
                this::decoySettings));
            tools.add(action("App icon and name", Disguises.isOwn(Disguises.current(prefs)) ? (Disguises.current(prefs).isEmpty() ? "FluidMessages" : "FluidMessages, dark icon") + " · light or dark, or look like an everyday app"
                : "Shows as " + Disguises.label(Disguises.current(prefs)), this::disguiseSettings));
        }
        var asks = MessageRequests.settings(prefs);
        tools.add(action("Requests and spam",
            "Unknown texts " + (asks.getTexts() ? "filtered" : "in the inbox") + " · chat services " + (asks.getChats() ? "filtered" : "in the inbox")
                + " · automated senders", this::requestSettings));
        sections.add(new SettingsSection("Who sees your chats", tools));
        sections.add(new SettingsSection("Messages", List.of(
            action("Disappearing messages", "Default: " + Disappearing.label(Disappearing.globalSeconds(prefs)),
                () -> SecurityDialogs.disappearing(this, prefs, "Default timer", Disappearing.globalSeconds(prefs), null, seconds -> {
                    Disappearing.setGlobal(prefs, seconds);
                    SyncJob.reschedule(this);
                    invalidateRows();
                    privacySettings();
                }, true)),
            toggleRow("Announce chat setting changes", "When you change a chat's disappearing timer or encryption, send a short note "
                + "so the other person knows. Off: the setting still changes, nothing is sent", prefs.getBoolean(ANNOUNCE_SETTINGS, true), () -> {
                    prefs.edit().putBoolean(ANNOUNCE_SETTINGS, !prefs.getBoolean(ANNOUNCE_SETTINGS, true)).apply();
                    privacySettings();
                }))));
        sections.add(new SettingsSection("Typing and links", List.of(
            toggleRow("Private keyboard", "Ask your keyboard not to learn or remember what you type in FluidMessages.",
                PrivateKeyboard.enabled(prefs), () -> {
                    prefs.edit().putBoolean(PrivateKeyboard.PREF, !PrivateKeyboard.enabled(prefs)).apply();
                    privacySettings();
                }),
            toggleRow("Remove tracking from links", "Links you send lose the parts that only track who clicked, like "
                + "utm_source or fbclid. The page they open stays the same.", LinkCleaner.enabled(prefs), () -> {
                    prefs.edit().putBoolean(LinkCleaner.PREF, !LinkCleaner.enabled(prefs)).apply();
                    privacySettings();
                }),
            toggleRow("Server directory searches", "Browse on an IRC, Matrix, or XMPP server asks it for its public rooms. "
                + "Off: nothing is asked, and you join by name.", LinkCleaner.directorySearch(prefs), () -> {
                    prefs.edit().putBoolean(LinkCleaner.DIRECTORY_SEARCH, !LinkCleaner.directorySearch(prefs)).apply();
                    privacySettings();
                }))));
        SettingsPages.mount(root, prefs, sections);
    }

    /** Settings → Security: what keeps the app and your messages locked: app and chat locks, emergency erase, encryption, and Tor. */
    private void securitySettings() {
        render("security");
        heading("Security", "Settings", this::settings);
        boolean locked = prefs.getBoolean("lock", false);
        SettingsPages.mount(root, prefs, List.of(
            new SettingsSection("Protect the app", List.of(
                toggleRow("App lock", "Ask for your fingerprint, face, or screen lock to open FluidMessages", locked, () -> toggleLock(locked)),
                action("Chat locks", lockSummary(), this::locksSettings),
                action("Emergency erase passcode", Privacy.hasCode(prefs, DISTRESS) ? "On · change or turn off"
                    : "A second passcode that erases everything if you're ever forced to unlock", this::chooseDistress))),
            new SettingsSection("Encryption", List.of(
                action("Encryption", "Scramble messages so only you and the other person can read them. You both type the same key first.", this::encryptionSettings),
                toggleRow("Only send encrypted messages", "Sending is off in chats that can't be encrypted right now, like IRC or plain "
                    + "texts. You can still read everything.", QuickSetup.encryptedOnly(prefs), () -> {
                        prefs.edit().putBoolean(QuickSetup.ENCRYPTED_ONLY, !QuickSetup.encryptedOnly(prefs)).apply();
                        securitySettings();
                    }))),
            new SettingsSection("Network", List.of(
                action("Connect through Tor", TorSettingsPage.summary(prefs), this::torSettings),
                new SettingsAction("Blending in", "Every connection this app makes looks like an ordinary phone browser, with no "
                    + "app name, language, or device details, and background checks don't run on a fixed schedule. Drafts "
                    + "never leave this phone.", () -> {}, true, null)))));
    }

    /** Settings → Privacy → Quick setup (QuickSetupPage), also opened from Accounts, Chat services, and a chat. */
    private void quickSetup() {
        render("quickSetup");
        heading("Quick setup", "Privacy", this::privacySettings);
        QuickSetupPage.mount(root, prefs, () -> nearby("home"), this::invalidateRows);
    }

    /** Settings → Security → Connect through Tor (TorRoute). Connections restart to use the new route. */
    private void torSettings() {
        render("tor");
        heading("Connect through Tor", "Security", this::securitySettings);
        TorSettingsPage.mount(root, prefs, () -> { DirectProtocols.restart(this); SipAgent.sync(this); });
    }

    /** Settings → Privacy → Requests and spam (MessageRequests). FluidMessages Web follows on the next sync. */
    private void requestSettings() {
        render("requestsSettings");
        heading("Requests and spam", "Privacy", this::privacySettings);
        RequestSettingsPage.mount(root, prefs, () -> SyncJob.syncSoon(this));
    }

    private void chooseDistress() {
        boolean on = Privacy.hasCode(prefs, DISTRESS);
        Runnable edit = () -> SecurityDialogs.code(this, prefs, on ? "Change emergency erase passcode" : "Emergency erase passcode",
            "If you're ever forced to open your private folder or a locked chat, type this passcode instead of your real one. "
                + "FluidMessages immediately erases every account, message, key, and setting, as if it were just installed, "
                + "and closes. It can't be undone. Use at least 6 characters, different from your other passcodes."
                + (on ? " Leave it empty to turn it off." : ""), true, 6, on,
            value -> new Thread(() -> {
                try {
                    boolean wasOpen = Privacy.vaultOpen();
                    if (!value.isEmpty() && Privacy.vaultExists(prefs) && Privacy.openVault(prefs, value)) {
                        if (!wasOpen) Privacy.closeVault();
                        runOnUiThread(() -> toast("Use a passcode that's different from your private folder passcode"));
                        return;
                    }
                    Privacy.setCode(prefs, DISTRESS, value);
                    runOnUiThread(() -> { toast(value.isEmpty() ? "Emergency erase turned off" : "Emergency erase passcode saved"); securitySettings(); });
                } catch (Exception error) { runOnUiThread(() -> toast("Could not save the passcode")); }
            }, "fluid-distress").start());
        if (on) deviceAuth("Change emergency erase", edit, null); else edit.run();
    }

    private String lockSummary() {
        long services = SmsCrypto.PROTOCOLS.stream().filter(format -> format != MessageProtocol.MMS
            && Privacy.hasLock(prefs, Privacy.protocolScope(format))).count();
        return services == 0 ? "Lock a chat from its details, or every chat of one kind here"
            : services + (services == 1 ? " kind of chat is locked" : " kinds of chats are locked");
    }

    /** A page under Privacy or, for chat locks and encryption, under Security. */
    private void subpage(String page, String title, List<SettingsSection> sections) {
        render(page);
        heading(title, "Back", page.equals("locks") || page.equals("encryption") ? this::securitySettings : this::privacySettings);
        SettingsPages.mount(root, prefs, sections);
    }

    private void locksSettings() {
        List<SettingsAction> codes = new ArrayList<>();
        for (var format : List.of(MessageProtocol.SMS, MessageProtocol.MATRIX, MessageProtocol.XMPP, MessageProtocol.EMAIL,
                MessageProtocol.IRC, MessageProtocol.TELEGRAM, MessageProtocol.NEARBY)) {
            String scope = Privacy.protocolScope(format);
            String label = format == MessageProtocol.SMS ? "All texts" : "All " + format.label + " chats";
            lockRows(scope, label.toLowerCase(Locale.ROOT), "these chats", label, codes, this::locksSettings);
        }
        subpage("locks", "Chat locks", List.of(
            new SettingsSection("How it works", List.of(new SettingsAction("Locked chats ask you to unlock them",
                "With your phone's PIN, fingerprint, or face, or with a passcode you choose. Their previews are hidden in the inbox, "
                    + "and they lock again as soon as you leave the chat or the app. To lock one chat, open its details and turn on "
                    + "Chat lock.", () -> {}, true, null))),
            new SettingsSection("Lock every chat of one kind", codes)));
    }

    private void hiddenChatsSettings() {
        boolean vault = Privacy.vaultExists(prefs);
        boolean open = Privacy.vaultOpen();
        List<SettingsSection> sections = new ArrayList<>();
        sections.add(new SettingsSection("How it works", List.of(new SettingsAction("Chats in the private folder stay out of your inbox",
            "They're only in the private folder. Open it from the filter button at the top of the inbox with your passcode or "
                + "fingerprint, or type your passcode into search. Closing it asks again, and it always closes when you leave the app.",
            () -> {}, true, null))));
        if (!vault) {
            sections.add(new SettingsSection("Get started", List.of(action("Set up the private folder", "Choose a passcode", this::setUpVault))));
            subpage("hiddenChats", "Private folder", sections);
            return;
        }
        if (!open) {
            sections.add(new SettingsSection("The private folder is closed", List.of(action("Open the private folder", "To change these settings",
                () -> openHiddenChats(this::hiddenChatsSettings)))));
            subpage("hiddenChats", "Private folder", sections);
            return;
        }
        boolean device = Privacy.deviceUnlockOn(prefs);
        sections.add(new SettingsSection("Opening", List.of(
            toggleRow("Open with fingerprint or screen lock",
                "Open the private folder from the inbox filter menu without typing the passcode", device, () -> {
                    if (device) { Privacy.disableDeviceUnlock(prefs); hiddenChatsSettings(); return; }
                    deviceAuth("Turn on quick unlock", () -> {
                        try { Privacy.enableDeviceUnlock(prefs); } catch (Exception error) { toast("Couldn't turn on quick unlock"); }
                        hiddenChatsSettings();
                    }, null);
                }),
            toggleRow("Ask for the passcode to close it", "Leaving the private folder for another folder asks again",
                closeNeedsCode(), () -> { prefs.edit().putBoolean("privateCloseCode", !closeNeedsCode()).apply(); hiddenChatsSettings(); }),
            action("Change passcode", "", this::setUpVault))));
        sections.add(new SettingsSection("What's hidden", List.of(
            action("Hide whole services", hiddenProtocolLabel(), this::chooseHiddenProtocols),
            new SettingsAction("Hide one chat", "Open the chat's ⋯ menu or details and choose Move to private folder", () -> {}, true, null))));
        sections.add(new SettingsSection("Done with the private folder?", List.of(
            action("Close the private folder now", "", () -> { Privacy.closeVault(); invalidateRows(); privacySettings(); }),
            action("Turn off the private folder", "Moves everything back to your inbox and deletes the passcode", this::removeVault))));
        subpage("hiddenChats", "Private folder", sections);
    }

    private void decoySettings() {
        boolean vault = Privacy.vaultExists(prefs);
        List<SettingsSection> sections = new ArrayList<>();
        sections.add(new SettingsSection("How it works", List.of(new SettingsAction("For when someone else is using your phone",
            "Decoy mode instantly swaps your inbox and contacts for pretend chats, plus only the real chats you allow. Nothing is deleted. "
                + "Turn it on from the inbox filter menu, the Quick hide tile in your phone's quick settings, or by long-pressing the "
                + "FluidMessages icon. To end it, long-press the Messages title and enter your private folder passcode, type the "
                + "passcode into search, or tap the Quick hide tile again.", () -> {}, true, null))));
        if (!vault) {
            sections.add(new SettingsSection("Get started", List.of(action("Set up the private folder first",
                "Decoy mode ends with your private folder passcode, so set one up", this::hiddenChatsSettings))));
            subpage("decoyMode", "Decoy mode", sections);
            return;
        }
        sections.add(new SettingsSection("Turn on", List.of(action("Turn on decoy mode now", "Shows the decoy inbox right away",
            this::startDecoyMode),
            toggleRow("Always open in decoy mode", "FluidMessages opens on the decoy inbox every time, and goes back to it whenever "
                + "you leave the app. To see your real inbox, hold the Messages title at the top of the inbox and enter your "
                + "private folder passcode, or type the passcode into search. Anyone else only ever sees the decoy.",
                DecoyStories.openInDecoy(prefs), () -> {
                    prefs.edit().putBoolean(DecoyStories.OPEN_IN_DECOY, !DecoyStories.openInDecoy(prefs)).apply();
                    decoySettings();
                }),
            action("Add the Quick hide tile", "One tap from your phone's quick settings, even outside the app",
            () -> DecoyTile.offer(this)))));
        int allowed = Privacy.decoyAllowed(prefs).size();
        List<SettingsAction> decoys = new ArrayList<>();
        decoys.add(action("Real chats that stay visible", allowed == 0 ? "None · only pretend chats show" : allowed + " chosen",
            this::chooseDecoyAllowed));
        decoys.add(action(DecoyStories.present(prefs) ? "Refresh the ready-made chats" : "Add ready-made chats",
            "Everyday chats with family, friends, work, and a couple of businesses, so the decoy inbox looks lived in. "
                + "Their times move each time decoy mode starts.", () -> { DecoyStories.fill(this, prefs); invalidateRows(); decoySettings(); }));
        decoys.add(toggleRow("Use names from my contacts", "The ready-made chats take first names from your contacts, so they look "
            + "like yours. Nothing leaves this phone.", DecoyStories.useContactNames(prefs), () -> {
                prefs.edit().putBoolean(DecoyStories.CONTACT_NAMES, !DecoyStories.useContactNames(prefs)).apply();
                if (DecoyStories.present(prefs)) DecoyStories.fill(this, prefs);
                if (DecoyStories.useContactNames(prefs) && checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, PICKER_CONTACT_PERMISSION);
                }
                invalidateRows();
                decoySettings();
            }));
        decoys.add(action("New pretend chat", "Looks like a normal chat. Nothing is ever sent.", () -> editDecoy(null, this::decoySettings)));
        var names = new LinkedHashSet<String>();
        for (var row : Privacy.decoys(prefs)) names.add(row.optString("address").substring(Privacy.DECOY.length()));
        for (String name : names) decoys.add(action(name, "Pretend chat · edit or delete", () -> editDecoy(name, this::decoySettings)));
        sections.add(new SettingsSection("What decoy mode shows", decoys));
        subpage("decoyMode", "Decoy mode", sections);
    }

    private static final int DISGUISE_PICTURE = 64;
    private String pendingShortcutName;

    /** Settings → Privacy → App icon and name (Disguises): look like an everyday app in the app list. */
    private void disguiseSettings() {
        render("disguise");
        heading("App icon and name", "Privacy", this::privacySettings);
        Disguises.mount(root, prefs, this::recolorWindow, id -> {
            Disguises.apply(this, prefs, id);
            toast(id.isEmpty() ? "Back to FluidMessages" : id.equals(Disguises.DARK) ? "FluidMessages, with the dark icon" : "Now shows as " + Disguises.label(id));
            disguiseSettings();
        }, this::customShortcut);
    }

    /** Any name and picture: a home screen shortcut, since Android fixes app list names at install. */
    private void customShortcut() {
        SecurityDialogs.form(this, prefs, "Any name and picture", "Adds a shortcut to your home screen with the name you type and a "
            + "picture from your phone. Close the picture picker to keep the current icon. It opens FluidMessages.",
            List.<String[]>of(new String[]{"Name", "", "Recipes", "text"}),
            "Choose a picture", null, values -> {
                String name = values[0].trim();
                if (name.isEmpty() || name.length() > 25) return "Type a name of up to 25 letters.";
                pendingShortcutName = name;
                try { startActivityForResult(new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES).setType("image/*"), DISGUISE_PICTURE); }
                catch (ActivityNotFoundException error) { toast("No picture picker on this phone"); }
                return null;
            }, null);
    }

    private void pinShortcut(String name, android.graphics.drawable.Icon icon) {
        var shortcuts = getSystemService(android.content.pm.ShortcutManager.class);
        if (shortcuts == null || !shortcuts.isRequestPinShortcutSupported()) { toast("Your home screen doesn't take shortcuts"); return; }
        var intent = new Intent(this, MainActivity.class).setAction(Intent.ACTION_MAIN).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        shortcuts.requestPinShortcut(new android.content.pm.ShortcutInfo.Builder(this, "custom-" + Long.toHexString(System.nanoTime()))
            .setShortLabel(name).setLongLabel(name).setIcon(icon).setIntent(intent).build(), null);
    }

    private void startDecoyMode() {
        Privacy.setDecoyMode(prefs, true);
        // A decoy inbox with nothing in it would give it away: the ready-made chats fill it, with fresh times each time.
        if (Privacy.decoys(prefs).isEmpty()) DecoyStories.fill(this, prefs); else DecoyStories.freshen(prefs);
        Privacy.forget();
        invalidateRows();
        folder = "Inbox";
        updateQuickHide();
        DecoyTile.refresh(this);
        inbox();
    }

    /** "Quick hide" on the app icon's long-press menu turns on decoy mode in one tap. */
    private void updateQuickHide() {
        var shortcuts = getSystemService(android.content.pm.ShortcutManager.class);
        if (shortcuts == null) return;
        if (!Privacy.vaultExists(prefs)) { shortcuts.removeAllDynamicShortcuts(); return; }
        var intent = new Intent(this, MainActivity.class).setAction(QUICK_HIDE).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        shortcuts.setDynamicShortcuts(List.of(new android.content.pm.ShortcutInfo.Builder(this, "quick-hide")
            .setShortLabel("Quick hide").setLongLabel("Quick hide")
            .setIcon(android.graphics.drawable.Icon.createWithResource(this, R.mipmap.ic_launcher)).setIntent(intent).build()));
    }

    static final String QUICK_HIDE = "org.fluidmessages.QUICK_HIDE";

    private void chooseDecoyAllowed() {
        new Thread(() -> {
            try {
                var allowed = Privacy.decoyAllowed(prefs);
                Privacy.setDecoyMode(prefs, false);
                List<String> addresses = new ArrayList<>();
                List<String[]> items = new ArrayList<>();
                List<Integer> selected = new ArrayList<>();
                for (JSONObject row : messageRows()) {
                    String address = row.optString("address");
                    if (address.startsWith(Privacy.DECOY) || addresses.contains(address) || HiddenChats.rowHidden(prefs, row)) continue;
                    if (addresses.size() >= 60) break;
                    if (allowed.stream().anyMatch(item -> sameAddress(item, address))) selected.add(addresses.size());
                    addresses.add(address);
                    items.add(new String[]{threadTitle(address), MessageProtocol.parse(row.optString("protocol")).label});
                }
                runOnUiThread(() -> SecurityDialogs.chooseMany(this, prefs, "Real chats in decoy mode",
                    "These stay visible in decoy mode. Choose chats that would look normal to someone else.", items, selected, "Save",
                    chosen -> {
                        Set<String> keep = new LinkedHashSet<>();
                        for (int index : chosen) keep.add(addresses.get(index));
                        Privacy.setDecoyAllowed(prefs, keep);
                        decoySettings();
                    }));
            } catch (Exception error) { runOnUiThread(() -> toast("Couldn't load your chats")); }
        }, "fluid-decoy-chats").start();
    }

    private void encryptionSettings() {
        var encrypted = SmsCrypto.PROTOCOLS.stream().filter(format -> SmsCrypto.globalOn(prefs, format))
            .map(format -> format == MessageProtocol.SMS ? "Texts" : format == MessageProtocol.MMS ? "Group texts" : format.label)
            .collect(java.util.stream.Collectors.joining(", "));
        subpage("encryption", "Encryption", List.of(
            new SettingsSection("What the lock colors mean", List.of(
                new SettingsAction("Green lock", "End-to-end encrypted, or encrypted with FluidMessages. Only you and the people in the chat can read it.",
                    () -> {}, true, Encryption.END_TO_END),
                new SettingsAction("Yellow lock", "Protected on its way to the server, but the service can read it.", () -> {}, true, Encryption.IN_TRANSIT),
                new SettingsAction("Red open lock", "Not encrypted. Regular texts work this way; your carrier can read them.",
                    () -> {}, true, Encryption.NONE))),
            new SettingsSection("Encrypt with FluidMessages", List.of(
                action("Turn on for", (encrypted.isEmpty() ? "Nothing yet" : encrypted)
                    + (SmsCrypto.defaultKey(prefs).isEmpty() ? " · no default key" : " · default key set"),
                    () -> SecurityDialogs.protocolEncryption(this, prefs, this::encryptionSettings)),
                new SettingsAction("How it works", "It does not turn on by itself. You and the other person both type the same encryption key, like a "
                    + "shared secret code. Then messages are scrambled before they leave your phone. Both of you need FluidMessages. A chat's own setting, in its details, always wins.",
                    () -> {}, true, null))),
            new SettingsSection("On this phone", List.of(new SettingsAction("What is locked on this phone",
                "Messages from chat services, picture messages, and saved accounts and passwords are locked with a key kept in your "
                    + "phone's secure hardware. Regular texts are kept in Android's shared text storage, like in any texting app, so "
                    + "they are not locked this way. Texts you move to the private folder are locked too.", () -> {}, true, null)))));
    }

    private String hiddenProtocolLabel() {
        var hidden = Privacy.hiddenProtocols(prefs);
        if (hidden.isEmpty()) return "None";
        return hidden.stream().map(name -> name.equals("SMS") ? "Texts" : MessageProtocol.parse(name).label)
            .collect(java.util.stream.Collectors.joining(", "));
    }

    private void chooseHiddenProtocols() {
        var formats = List.of(MessageProtocol.SMS, MessageProtocol.MATRIX, MessageProtocol.XMPP, MessageProtocol.EMAIL, MessageProtocol.IRC,
            MessageProtocol.TELEGRAM);
        var hidden = Privacy.hiddenProtocols(prefs);
        List<String[]> items = new ArrayList<>();
        List<Integer> selected = new ArrayList<>();
        for (int i = 0; i < formats.size(); i++) {
            var format = formats.get(i);
            items.add(format == MessageProtocol.SMS ? new String[]{"Texts", "SMS, picture messages, and group texts"}
                : new String[]{format.label, "Every " + format.label + " chat"});
            if (hidden.contains(format.family().name())) selected.add(i);
        }
        SecurityDialogs.chooseMany(this, prefs, "Hide whole services", "Every chat on the services you check moves to the Private folder "
            + "folder, including new ones.", items, selected, "Save", chosen -> {
                for (int i = 0; i < formats.size(); i++) Privacy.setHidden(prefs, "hidden.protocols", formats.get(i).family().name(), chosen.contains(i));
                invalidateRows();
                hiddenChatsSettings();
            });
    }

    private void removeVault() {
        SecurityDialogs.page(this, prefs, "Remove the private folder?",
            "Texts in the private folder go back to Android's message store and the inbox. Hidden services show again.",
            "Remove", () -> new Thread(() -> {
                try {
                    for (String hidden : HiddenChats.addresses(prefs)) HiddenChats.restore(this, hidden);
                    Privacy.removeVault(prefs);
                    Privacy.setDecoyMode(prefs, false);
                    invalidateRows();
                    runOnUiThread(() -> { updateQuickHide(); privacySettings(); });
                } catch (Exception error) { runOnUiThread(() -> toast(error.getMessage())); }
            }, "fluid-vault-remove").start(), "Cancel", null, true);
    }

    private void setUpVault() {
        boolean exists = Privacy.vaultExists(prefs);
        SecurityDialogs.code(this, prefs, exists ? "New private folder passcode" : "Private folder",
            "To show the private folder, type this passcode into the inbox search. Pick something you wouldn't search for. "
                + "If you forget it, texts in the private folder can't be recovered.", true, 4, false,
            value -> new Thread(() -> {
                try {
                    Privacy.setVaultCode(prefs, value);
                    invalidateRows();
                    runOnUiThread(this::updateQuickHide);
                    runOnUiThread(() -> { toast("The private folder is ready"); hiddenChatsSettings(); });
                } catch (Exception error) { runOnUiThread(() -> toast(error.getMessage())); }
            }, "fluid-vault").start());
    }

    private void editContact(String number) {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED
            && !prefs.getBoolean("askedContactLookup", false)) {
            contactToEdit = number;
            prefs.edit().putBoolean("askedContactLookup", true).apply();
            requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, CONTACT_PERMISSION);
        } else openContactEditor(number);
    }

    /** Conversation details → Edit contact: FluidMessages' own editor, for the saved contact or a new one with this number. */
    private void openContactEditor(String number) {
        var contact = contacts.find(number);
        Long id = null;
        if (contact != null && contact.uri() != null) {
            try {
                var found = ContactsContract.Contacts.lookupContact(getContentResolver(), contact.uri());
                if (found != null) id = android.content.ContentUris.parseId(found);
            } catch (RuntimeException ignored) {}
        }
        Runnable back = contactBack != null && page.equals("contact") && refreshContact != null ? refreshContact : this::inbox;
        var draft = id == null ? null : ContactWriter.read(this, id);
        if (draft == null) contactEditor(new ContactDraft("", List.of(number), List.of(), "", 0), null, null, false, back);
        else contactEditor(draft, id, ContactWriter.photo(this, id), false, back);
    }

    // New contact and Edit (ContactEditor.kt): a full page that saves into Android's contacts. WRITE_CONTACTS is asked
    // for when you save, after the page says why; without it, the Contacts app opens with everything filled in.

    private static final int CONTACT_SAVE_PERMISSION = 51, CONTACT_PHOTO = 52;
    private ContactEditorState contactEditorState;
    private Runnable contactEditorBack, contactSaveLater;
    private ContactDraft contactSaveDraft;
    private Long contactSaveId;

    /** [contactId] edits that contact; null makes a new one. [back] runs for Cancel and after saving. */
    private void contactEditor(ContactDraft draft, Long contactId, Uri photo, boolean sample, Runnable back) {
        render("contactEditor");
        contactEditorBack = back;
        boolean fromWeb = !draft.getWebId().isEmpty();
        heading(contactId != null ? "Edit contact" : fromWeb ? "Save contact" : "New contact", "Cancel", back);
        var state = new ContactEditorState(draft, photo);
        contactEditorState = state;
        ContactEditor.mount(root, prefs, state, sample, () -> {
            try { startActivityForResult(new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES).setType("image/*"), CONTACT_PHOTO); }
            catch (ActivityNotFoundException error) { toast("No photo picker is available"); }
        }, saved -> {
            if (sample) { toast("Sample contact · nothing was saved"); back.run(); return; }
            saveContact(saved, contactId, state, back);
        });
    }

    private void saveContact(ContactDraft draft, Long contactId, ContactEditorState state, Runnable back) {
        if (!ContactWriter.allowed(this)) {
            // Asked now, at the moment of saving; the page already said what it's for.
            contactSaveDraft = draft;
            contactSaveId = contactId;
            contactSaveLater = () -> saveContact(draft, contactId, state, back);
            var wanted = new ArrayList<String>(List.of(Manifest.permission.WRITE_CONTACTS));
            if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) wanted.add(Manifest.permission.READ_CONTACTS);
            requestPermissions(wanted.toArray(new String[0]), CONTACT_SAVE_PERMISSION);
            return;
        }
        state.setSaving(true);
        byte[] photo = state.getPhotoBytes();
        new Thread(() -> {
            try {
                long raw = ContactWriter.save(this, draft, photo, contactId);
                if (!draft.getWebId().isEmpty()) WebContacts.remember(prefs, new WebContacts.Entry(draft.getWebId(), draft.getWebUpdated(), draft), raw);
                Long saved = ContactWriter.contactOf(this, raw);
                contacts.invalidate();
                runOnUiThread(() -> {
                    toast(contactId == null ? "Saved to your contacts" : "Contact saved");
                    if (saved != null) PhoneTab.reopen = "contact:" + saved;
                    back.run();
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    state.setSaving(false);
                    // A contact from an account that can't be changed here, for example: the Contacts app can.
                    state.setStatus("Couldn't save here. Opening your Contacts app instead.");
                    contactsAppFallback(draft, contactId, back);
                });
            }
        }, "fluid-save-contact").start();
    }

    /** Without permission to write contacts: the Contacts app's own new-contact or edit screen, filled in. */
    private void contactsAppFallback(ContactDraft draft, Long contactId, Runnable back) {
        contactEditorBack = back;
        Intent intent = contactId != null ? ContactWriter.editIntent(this, contactId, draft) : ContactWriter.insertIntent(draft);
        try { startActivityForResult(intent, CONTACT_EDITOR); }
        catch (ActivityNotFoundException error) { toast("No Android Contacts app is available to save this contact"); }
    }

    /** Phone tab → Edit on a saved contact, or Save to contacts on one from FluidMessages Web. */
    private void editPhoneContact(String key) {
        if (key.startsWith("contact:")) {
            long id;
            try { id = Long.parseLong(key.substring(8)); } catch (NumberFormatException error) { return; }
            var draft = ContactWriter.read(this, id);
            if (draft == null) { toast("Allow contacts to edit this contact"); return; }
            contactEditor(draft, id, ContactWriter.photo(this, id), false, this::phone);
        } else if (key.startsWith("web:")) {
            var entry = WebContacts.find(prefs, key.substring(4));
            if (entry == null) { phone(); return; }
            Long existing = WebContacts.contactFor(this, prefs, entry.getId());
            if (existing == null) existing = ContactWriter.findByNumber(this, entry.getDraft().getNumbers());
            contactEditor(entry.getDraft(), existing, existing == null ? null : ContactWriter.photo(this, existing), false, this::phone);
        }
    }

    /** Contacts from FluidMessages Web, as a full page: what they are, and saving them into the phone's contacts. */
    private void webContactsPage() {
        render("webContacts");
        contactEditorBack = this::phone;
        heading("From FluidMessages Web", "Back", this::phone);
        var pending = WebContacts.pending(this, prefs);
        List<SettingsAction> rows = new ArrayList<>();
        rows.add(new SettingsAction("Contacts you made on the web", "They show in the Phone tab now. Saving puts them in your phone's contacts, "
            + "so your dialer and other apps see them too, and later edits on the web update them. Deleting one on the web keeps your phone's copy.",
            () -> {}, true));
        rows.add(action(ContactWriter.allowed(this) ? "Save all to your contacts" : "Allow and save all",
            ContactWriter.allowed(this) ? pending.size() + " to save · new ones from the web will be saved too"
                : "Android asks once to let FluidMessages change your contacts", this::saveAllWebContacts));
        for (var entry : pending) {
            var draft = entry.getDraft();
            String detail = String.join(" · ", draft.getNumbers());
            for (var address : draft.getAddresses()) detail += (detail.isEmpty() ? "" : " · ") + address.getAddress();
            rows.add(action(draft.getName(), detail.isEmpty() ? "Review and save" : detail, () -> editPhoneContact("web:" + entry.getId())));
        }
        SettingsPages.mount(root, prefs, List.of(new SettingsSection(pending.size() == 1 ? "1 contact" : pending.size() + " contacts", rows)));
    }

    private void saveAllWebContacts() {
        if (!ContactWriter.allowed(this)) {
            contactSaveDraft = null;
            contactSaveLater = this::saveAllWebContacts;
            var wanted = new ArrayList<String>(List.of(Manifest.permission.WRITE_CONTACTS));
            if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) wanted.add(Manifest.permission.READ_CONTACTS);
            requestPermissions(wanted.toArray(new String[0]), CONTACT_SAVE_PERMISSION);
            return;
        }
        // Allowed and asked for: contacts made on the web later are saved on their own, during sync.
        prefs.edit().putBoolean(WebContacts.AUTO, true).apply();
        new Thread(() -> {
            int count = WebContacts.saveAll(this);
            contacts.invalidate();
            runOnUiThread(() -> {
                toast(count == 1 ? "Saved 1 contact" : "Saved " + count + " contacts");
                PhoneTab.showContacts = true;
                phone();
            });
        }, "fluid-save-web-contacts").start();
    }

    /** A chat address from a contact or the keypad: opens its chat, starting one first if it's new. */
    private void startTypedChat(String service, String target) {
        var format = NewAddress.INSTANCE.protocol(service);
        if (format == null) return;
        if (!format.enabled(prefs)) { toast(format.label + " is turned off in Settings → Chat services"); return; }
        if (!DirectProtocols.on(prefs, format) && !GatewayClient.hasAccount(prefs, format)) {
            toast("Add a " + format.label + " account in Settings → Accounts to message " + target);
            return;
        }
        openAddress(format.name().toLowerCase(Locale.ROOT) + ":" + target, "");
    }

    /** A picked picture as a contact photo: at most 720 pixels across, as JPEG. */
    private byte[] contactPhoto(Uri uri) {
        try (var input = getContentResolver().openInputStream(uri)) {
            var bitmap = android.graphics.BitmapFactory.decodeStream(input);
            if (bitmap == null) return null;
            float scale = Math.min(1f, 720f / Math.max(bitmap.getWidth(), bitmap.getHeight()));
            var sized = android.graphics.Bitmap.createScaledBitmap(bitmap, Math.max(1, Math.round(bitmap.getWidth() * scale)),
                Math.max(1, Math.round(bitmap.getHeight() * scale)), true);
            var output = new java.io.ByteArrayOutputStream();
            sized.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, output);
            return output.toByteArray();
        } catch (Exception | OutOfMemoryError error) { return null; }
    }

    private void dialContact(String number) {
        try { startActivity(new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))); }
        catch (ActivityNotFoundException error) { toast("No Android dialer is available"); }
    }

    /** A row with an on/off switch. flip runs when it's tapped, and should save and redraw the page. */
    private SettingsAction toggleRow(String label, String detail, boolean on, Runnable flip) {
        return new SettingsAction(label, detail, flip, false, null, on);
    }

    /** GIFs, stickers, where to search for them, and pictures and previews from links. */
    private void gifSettings() {
        render("gifs");
        heading("Media, GIFs, and fun", "Back", this::settings);
        List<SettingsAction> gifs = new ArrayList<>();
        boolean gifsOn = GifSettings.gifsOn(prefs), stickersOn = GifSettings.stickersOn(prefs);
        gifs.add(toggleRow("GIFs", "Send GIFs from the + menu and your keyboard", gifsOn, () -> {
            prefs.edit().putBoolean("gifs", !gifsOn).apply(); gifSettings(); }));
        gifs.add(toggleRow("Stickers", "Send stickers, and make your own from photos", stickersOn, () -> {
            prefs.edit().putBoolean("stickers", !stickersOn).apply(); gifSettings(); }));
        String source = GifSettings.source(prefs);
        gifs.add(action("Search results in the picker", GifSettings.label(source).equals("Your phone and keyboard") ? "Off · browse sites instead" : GifSettings.label(source), () -> {
            List<String[]> items = List.of(
                new String[]{"Your phone and keyboard", "No searching here. Nothing is sent anywhere until you send a GIF."},
                new String[]{"Tenor", "Search Tenor with your own free API key from Google"},
                new String[]{"GIPHY", "Search GIPHY with your own free API key"});
            String[] values = {GifSettings.NONE, GifSettings.TENOR, GifSettings.GIPHY};
            SecurityDialogs.chooseOne(this, prefs, "Search GIFs and stickers with", "Searches go to the service you pick.", items, index -> {
                prefs.edit().putString("gifSource", values[index]).apply();
                gifSettings();
            });
        }));
        if (!source.equals(GifSettings.NONE)) {
            gifs.add(action("API key", GifSettings.key(prefs).isEmpty() ? "Not set · searching is off until you add one" : "Saved",
                () -> textSetting("API key", "Create a free key at " + (source.equals(GifSettings.TENOR) ? "developers.google.com/tenor" : "developers.giphy.com")
                    + ", then paste it here.", "gifKey", true, this::gifSettings)));
            gifs.add(action("API address", GifSettings.apiBase(prefs).isEmpty() ? "Default · " + GifSettings.label(source) + "'s own"
                : GifSettings.apiBase(prefs), () -> textSetting("API address", "Optional. A compatible server or proxy, starting with https://. "
                    + "Leave blank to use " + GifSettings.label(source) + " directly.", "gifApi", false, this::gifSettings)));
        }
        List<SettingsAction> sites = new ArrayList<>();
        for (var site : GifSites.INSTANCE.getDefaults()) {
            boolean on = GifSites.on(prefs, site);
            sites.add(toggleRow(site.getName(), on ? "Shown in the GIF picker" : "Hidden", on, () -> {
                GifSites.setOn(prefs, site.getId(), !on); gifSettings(); }));
        }
        for (String name : GifSites.names(prefs)) sites.add(action(name, "Added by you · tap to remove", () ->
            SecurityDialogs.page(this, prefs, "Remove " + name + "?", "", "Remove",
                () -> { GifSites.remove(prefs, name); gifSettings(); }, "Cancel", null, true)));
        sites.add(action("Add a GIF site", "Any site you like, with {query} where search words go", () -> {
            SecurityDialogs.form(this, prefs, "Add a GIF site", "It opens inside the GIF picker, where you can send the GIFs you find.",
                List.of(new String[]{"Name", "", "My GIF site", "text"}, new String[]{"Search address", "", "https://example.com/search/{query}", "uri"}),
                "Add", null, values -> {
                    if (!GifSites.add(prefs, values[0], values[1])) return "Enter a name and an https:// address.";
                    gifSettings();
                    return null;
                }, null);
        }));
        List<SettingsAction> media = new ArrayList<>();
        String quality = MediaSanitizer.quality(this);
        String[] qualities = {"auto", "saver", "standard", "high"};
        String[][] qualityItems = {{"Automatic", "Smaller photos when your connection is slow, normal size otherwise"},
            {"Data saver", "Always small photos that send fast on weak signal"},
            {"Standard", "Sharp photos at a sensible size"},
            {"High quality", "Up to 4096 pixels, with the most detail each service allows"}};
        int chosen = Math.max(0, Arrays.asList(qualities).indexOf(quality));
        media.add(action("Photo quality", qualityItems[chosen][0], () -> SecurityDialogs.chooseOne(this, prefs, "Photo quality",
            "Text messages (MMS) still shrink photos to fit your carrier's limit. Messages that can't send right away wait and send when you're back online.",
            Arrays.asList(qualityItems), index -> { prefs.edit().putString("mediaQuality", qualities[index]).apply(); gifSettings(); })));
        List<SettingsAction> links = new ArrayList<>();
        boolean pictures = GifSettings.autoPictures(prefs), previews = GifSettings.linkPreviews(prefs);
        links.add(toggleRow("Show pictures and GIFs from links", "Loads them from the site that hosts them", pictures, () -> {
            prefs.edit().putBoolean("autoPictures", !pictures).apply(); gifSettings(); }));
        links.add(toggleRow("Link previews", "A card with the title and picture of shared links, like videos and songs", previews, () -> {
            prefs.edit().putBoolean("linkPreviews", !previews).apply(); gifSettings(); }));
        // Which maps apps a map link offers (MapLinks.kt); every one is on unless turned off.
        List<SettingsAction> maps = new ArrayList<>();
        for (MapApp app : MapApp.getEntries()) {
            boolean shown = MapLinksKt.mapAppShown(prefs, app);
            maps.add(toggleRow(app.getTitle(), app == MapApp.DEVICE ? "Whatever maps app this phone uses; tapping the card opens it too" : "",
                shown, () -> { prefs.edit().putBoolean(MapLinksKt.mapAppKey(app), !shown).apply(); gifSettings(); }));
        }
        SettingsPages.mount(root, prefs, List.of(new SettingsSection("GIFs and stickers", gifs), new SettingsSection("GIF sites to browse", sites),
            new SettingsSection("Photos and videos", media),
            new SettingsSection("Links", links), new SettingsSection("Open map links in", maps), new SettingsSection("Fun and effects", funRows())));
    }

    /** Switches for what plays and shows in chats: effects, reaction animations, games, and dice. */
    private List<SettingsAction> funRows() {
        List<SettingsAction> rows = new ArrayList<>();
        boolean effects = FunSettings.effects(prefs), reactions = FunSettings.reactions(prefs),
            games = FunSettings.games(prefs), random = FunSettings.random(prefs);
        rows.add(toggleRow("Message effects", "Confetti, Slam, and the others play, and + offers Send with effect", effects, () -> {
            FunSettings.set(prefs, "effects", !effects); gifSettings(); }));
        rows.add(toggleRow("Reaction animations", "Each built-in reaction plays its own short animation; other emoji pop", reactions, () -> {
            FunSettings.set(prefs, "reactions", !reactions); gifSettings(); }));
        rows.add(toggleRow("Games", "Game boards in chats, and Games in the + menu. Off shows game messages as text", games, () -> {
            FunSettings.set(prefs, "games", !games); gifSettings(); }));
        rows.add(toggleRow("Dice and random", "Dice, coin flips, and random picks as cards", random, () -> {
            FunSettings.set(prefs, "random", !random); gifSettings(); }));
        return rows;
    }

    private void textSetting(String title, String message, String key, boolean secret, Runnable done) {
        SecurityDialogs.form(this, prefs, title, message, List.<String[]>of(new String[]{title, secret ? "" : prefs.getString(key, ""),
            "", secret ? "password" : key.equals("gifApi") ? "uri" : "text"}), "Save", null, values -> {
            String value = values[0].trim();
            if (key.equals("gifApi") && !value.isEmpty() && !value.startsWith("https://")) return "The address needs to start with https://.";
            if (secret && value.isEmpty()) return "Enter a value, or press Back to leave it as it is.";
            prefs.edit().putString(key, value).apply();
            done.run();
            return null;
        }, null);
    }

    /** The way to pay that money requests start with, and payment methods you added yourself. */
    private void paymentSettings() {
        render("payments");
        heading("Payments", "Back", this::settings);
        List<SettingsAction> main = new ArrayList<>();
        main.add(action("Default way to pay", MoneyKt.defaultMoney(prefs).getName(), () -> {
            var all = MoneyKt.moneyAssets(prefs);
            List<String[]> items = new ArrayList<>();
            for (var asset : all) items.add(new String[]{asset.getName().replaceFirst("^via ", ""),
                asset.getCustom() ? "Added by you" : asset.getFiat() ? "Payment app or bank" : "Crypto"});
            SecurityDialogs.chooseOne(this, prefs, "Default way to pay", "Money requests start with this. You can change it each time.", items, index -> {
                prefs.edit().putString("money.default", all.get(index).getName()).apply();
                paymentSettings();
            });
        }));
        List<SettingsAction> custom = new ArrayList<>();
        for (String name : CustomMoney.names(prefs)) custom.add(action(name, "Tap to remove", () ->
            SecurityDialogs.page(this, prefs, "Remove " + name + "?", "", "Remove",
                () -> { CustomMoney.remove(prefs, name); paymentSettings(); }, "Cancel", null, true)));
        custom.add(action("Add a way to pay", "Any coin or service with a payment link", () -> {
            SecurityDialogs.form(this, prefs, "Add a way to pay", "Put {address}, {amount}, and {note} where they go in the link. "
                + "FluidMessages can't check custom methods, so their cards show a warning.",
                List.of(new String[]{"Name", "", "DOGE on Dogecoin", "text"}, new String[]{"Payment link", "", "dogecoin:{address}?amount={amount}", "uri"}),
                "Add", null, values -> {
                    String label = values[0].trim(), template = values[1].trim();
                    if (label.isEmpty() || !CustomMoney.validTemplate(template)) return "Enter a name and a link with {address} in it.";
                    CustomMoney.add(prefs, label, template);
                    paymentSettings();
                    return null;
                }, null);
        }));
        List<SettingsAction> about = List.of(new SettingsAction("How paying works",
            "FluidMessages never holds money, keys, or card numbers. A request is a standard payment link (Monero, Bitcoin, Lightning, "
                + "Solana Pay, Ethereum, PayPal.me, Venmo, Cash App, Revolut, UPI, or a payto: bank transfer) that opens the payer's own app. "
                + "Google Pay and Apple Pay don't offer payment links other apps can use, so they aren't listed.", () -> {}, true, null));
        SettingsPages.mount(root, prefs, List.of(new SettingsSection("Requests", main), new SettingsSection("Added by you", custom),
            new SettingsSection("About", about)));
    }

    private SettingsAction action(String label, String detail, Runnable run) {
        return new SettingsAction(label, detail, run);
    }

    /** A Settings category with its icon (SettingsIcons), like the web's. */
    private SettingsAction action(String icon, String label, String detail, Runnable run) {
        return new SettingsAction(label, detail, run, false, null, null, icon);
    }

    private void settings() {
        if (textingGated()) return;
        render("settings");
        heading("Settings", "Inbox", this::inbox);
        boolean locked = prefs.getBoolean("lock", false);
        // Five groups, the most used first, and a search box above them that finds any setting by name or by everyday
        // words (SettingsPages.mountHome). The guides live on one Help and guides page.
        SettingsPages.mountHome(root, prefs, List.of(
            new SettingsSection("Look and sound", List.of(
                action("palette", "Themes and appearance", "Colors, wallpapers, bubbles, and motion", this::theme),
                action("messaging", "Messaging", "Timestamps, inbox filters, communities, and gestures", this::messagingSettings),
                action("sounds", "Sounds and notifications", soundsDetail(), this::soundsSettings))),
            new SettingsSection("Chats and accounts", List.of(
                action("account", "Accounts", "Sign in to Matrix, XMPP, Email, IRC, or Telegram to chat there too", this::accounts),
                action("ways", "Chat services", MessageProtocol.anyEnabled(prefs) ? "Turn services on or off, and combine one person's chats"
                    : "All off · read-only, nothing is sent", this::protocolSettings),
                action("calls", "Calls", Calling.anyAllowed(prefs) ? "Recent calls and meeting links" : "All off · you can't place calls",
                    this::callsSettings),
                action("media", "Media, GIFs, and fun", "GIFs, stickers, photo quality, links, effects, and games", this::gifSettings),
                action("payments", "Payments", "Default: " + MoneyKt.defaultMoney(prefs).getName(), this::paymentSettings))),
            // Two pages instead of one long one: Privacy (who sees what) and Security (locks, encryption, Tor).
            new SettingsSection("Privacy and security", List.of(
                action("privacy", "Privacy", "Quick setup, private folder, decoy mode, requests, disappearing messages, and links",
                    this::privacySettings),
                action("security", "Security", (locked ? "App lock on" : "App lock off") + " · chat locks, encryption, and Tor",
                    this::securitySettings))),
            new SettingsSection("Phone and devices", List.of(
                action("devices", "FluidMessages Web", prefs.getBoolean(CompanionTls.CHANGED, false) ? "Its certificate changed · pair again"
                    : CloudBackup.paired(this) ? "On · your messages in a browser" : "Off · your messages in a browser",
                    this::companion),
                action("backups", "Backups", "Save and restore your messages and settings", this::backups),
                action("battery", "Battery and sync", BatteryPage.summary(prefs), this::batterySettings),
                action("running", "Running now", RunningNowPage.summary(this), this::runningNow))),
            new SettingsSection("Help", List.of(
                action("guide", "Help and guides", "Sample inbox, setup guide, Nearby, offline, Tor, and communities", this::helpGuides),
                action("about", "About and updates", "Version and updates", this::about),
                action("reset", "Reset or erase", "Start over with default settings, or remove everything", this::resetPage)))),
            settingsSearch());
    }

    /** Settings → Help and guides: every guide and practice space in one place. */
    private void helpGuides() {
        render("helpGuides");
        heading("Help and guides", "Settings", this::settings);
        SettingsPages.mount(root, prefs, List.of(
            new SettingsSection("Practice", List.of(
                action("sample", "Sample inbox", "Practice with made-up chats and calls. Nothing is sent.", this::sampleInbox),
                action("guide", "Setup guide", "A quick tour of what FluidMessages can do", () -> onboarding(0)))),
            new SettingsSection("Guides", List.of(
                action("messaging", "Communities", "Servers with their channels and rooms, beside your chats", this::communitiesIntro),
                action("offline", OfflineGuide.TITLE, "Texts, Nearby, and other ways to reach people when the internet is down",
                    () -> nearby("guide:settings")),
                action("nearby", NearbyIntro.TITLE, "Message friends close by with no internet or cell signal",
                    () -> nearby("intro:settings")),
                action("security", TorIntro.TITLE, "How Tor hides where you connect from, and its downsides", this::torIntro)))));
    }

    /** What Settings' search can find: every page, and the settings people look for most, with everyday words for them. */
    private List<SettingsSearch> settingsSearch() {
        String look = "Look and sound", chats = "Chats and accounts", privacy = "Privacy", security = "Security", devices = "Phone and devices",
            help = "Help and guides";
        return List.of(
            new SettingsSearch("Themes and appearance", look, "theme color colour dark light mode wallpaper background bubble font size motion animation", this::theme, "palette"),
            new SettingsSearch("Messaging", look, "timestamps time inbox filters swipe gestures communities tabs counts send enter", this::messagingSettings, "messaging"),
            new SettingsSearch("Sounds and notifications", look, "sound tone ringtone volume vibrate vibration haptics notification preview alert", this::soundsSettings, "sounds"),
            new SettingsSearch("Accounts", chats, "matrix xmpp jabber email mail irc telegram sign in login account server", this::accounts, "account"),
            new SettingsSearch(TelegramSettings.SECRET_TITLE, chats, "telegram secret chats end to end encrypted private new chat", this::accounts, "account"),
            new SettingsSearch("Chat services", chats, "services sms mms rcs texts combine merge protocols turn off", this::protocolSettings, "ways"),
            new SettingsSearch("Calls", chats, "call voice video meeting links jitsi zoom", this::callsSettings, "calls"),
            new SettingsSearch("Media, GIFs, and fun", chats, "gif sticker photo picture quality link previews effects games confetti map maps google apple openstreetmap waze location", this::gifSettings, "media"),
            new SettingsSearch("Payments", chats, "pay money monero bitcoin paypal venmo request", this::paymentSettings, "payments"),
            new SettingsSearch("Privacy", privacy, "privacy private hide hidden who sees", this::privacySettings, "privacy"),
            new SettingsSearch("Security", security, "security app lock fingerprint face pin screen lock", this::securitySettings, "security"),
            new SettingsSearch("App lock", security, "app lock fingerprint face pin screen lock biometric", this::securitySettings, "security"),
            new SettingsSearch("Quick setup", privacy, "quick setup privacy level simple standard", this::quickSetup, "privacy"),
            new SettingsSearch("Chat locks", security, "lock chat code passcode hide preview", this::locksSettings, "security"),
            new SettingsSearch("Emergency erase passcode", security, "emergency erase wipe distress duress passcode", this::chooseDistress, "erase"),
            new SettingsSearch("Private folder", privacy, "private folder hidden hide chats vault secret", this::hiddenChatsSettings, "privacy"),
            new SettingsSearch("Decoy mode", privacy, "decoy fake pretend hide quick hide always open", this::decoySettings, "privacy"),
            new SettingsSearch("App icon and name", privacy, "disguise icon name hide app calculator calendar launcher", this::disguiseSettings, "privacy"),
            new SettingsSearch("Requests and spam", privacy, "requests spam unknown senders block filter automated", this::requestSettings, "privacy"),
            new SettingsSearch("Encryption", security, "encryption encrypt end to end key lock secure", this::encryptionSettings, "security"),
            new SettingsSearch("Only send encrypted messages", security, "only encrypted block unencrypted plain", this::securitySettings, "security"),
            new SettingsSearch("Remove tracking from links", privacy, "tracking links utm clean url parameters directory search fingerprint", this::privacySettings, "privacy"),
            new SettingsSearch("Connect through Tor", security, "tor onion orbot proxy anonymous network", this::torSettings, "security"),
            new SettingsSearch("Disappearing messages", privacy, "disappearing self destruct timer delete automatically", this::privacySettings, "privacy"),
            new SettingsSearch("FluidMessages Web", devices, "computer web browser desktop pair pairing qr find my computer companion sync", this::companion, "devices"),
            new SettingsSearch("Backups", devices, "backup restore export import cloud drive onedrive s3 webdav nextcloud", this::backups, "backups"),
            new SettingsSearch("Battery and sync", devices, "battery sync background wifi data saver", this::batterySettings, "battery"),
            new SettingsSearch("Running now", devices, "running background status what is running", this::runningNow, "running"),
            new SettingsSearch("Sample inbox", help, "sample practice demo try", this::sampleInbox, "sample"),
            new SettingsSearch("Setup guide", help, "setup guide tour onboarding welcome", () -> onboarding(0), "guide"),
            new SettingsSearch(NearbyIntro.TITLE, help, "nearby bluetooth wifi direct no internet offline mesh", () -> nearby("intro:settings"), "nearby"),
            new SettingsSearch(OfflineGuide.TITLE, help, "offline no internet outage emergency", () -> nearby("guide:settings"), "offline"),
            new SettingsSearch("About and updates", help, "about version update signing key verify license", this::about, "about"),
            new SettingsSearch("Reset or erase", help, "reset defaults erase everything start over delete", this::resetPage, "reset"));
    }

    /** Settings → Status → Running now (RunningNowPage): what runs in the background; each row opens its setting. */
    private void runningNow() {
        render("running");
        heading("Running now", "Back", this::settings);
        RunningNowPage.mount(root, prefs, opens -> {
            switch (opens) {
                case ACCOUNTS -> accounts(this::runningNow);
                case BATTERY -> batterySettings();
                case COMPANION -> companion(this::runningNow);
                case BACKUPS -> backups();
                case NEARBY -> nearby("home");
                case TOR -> torSettings();
                case CALLS -> callsSettings();
                case PRIVACY -> privacySettings();
                case ABOUT -> about();
            }
        });
    }

    /** Settings → Help → What is Tor? (TorIntro): the page that shows the first time Connect through Tor is turned on. */
    private void torIntro() {
        render("tor-intro");
        heading(TorIntro.TITLE, "Back", this::settings);
        TorIntro.markSeen(prefs);
        TorIntro.mount(root, prefs, this::settings);
    }

    /** Settings → Help → Communities: the page that shows once after the first IRC, Matrix, or XMPP account. */
    private void communitiesIntro() { communitiesIntro(this::settings); }

    /** The Communities guide, from Settings → Help or from "How communities work" under Add server. */
    private void communitiesIntro(Runnable back) {
        render("communities-intro");
        heading("Communities", "Back", back);
        CommunitiesIntro.mount(root, prefs, back);
    }

    private void resetPage() {
        render("reset");
        heading("Reset or erase", "Back", this::settings);
        SettingsPages.mount(root, prefs, List.of(
            new SettingsSection("Settings", List.of(action("Reset settings to defaults",
                "Keeps your messages, accounts, FluidMessages Web, the private folder, and keys", this::confirmResetSettings))),
            new SettingsSection("Everything", List.of(action("Erase everything",
                "Removes all accounts, messages, keys, and settings from this app", this::confirmErase)))));
    }

    private void confirmResetSettings() {
        SecurityDialogs.page(this, prefs, "Reset settings to defaults?",
            "Themes, wallpapers, sounds, notifications, messaging options, encryption and disappearing defaults, "
                + "and per-chat themes go back to how they start. Your messages, accounts, FluidMessages Web pairing, the private folder, "
                + "passcodes, and keys stay.",
            "Reset", () -> {
                Resets.resetSettings(this, prefs);
                invalidateRows();
                toast("Settings are back to their defaults");
                settings();
            }, "Cancel", null, true);
    }

    private void confirmErase() {
        SecurityDialogs.page(this, prefs, "Erase everything?",
            "This deletes every account, internet and picture message, hidden chat, decoy, key, passcode, and setting from "
                + "FluidMessages on this phone, and closes the app. It can't be undone. Texts in Android's message store stay, and "
                + "FluidMessages Web keeps its own copy until you reset it there. Make a backup first if you might want anything back.",
            "Erase", () -> SecurityDialogs.page(this, prefs, "Erase FluidMessages now?", "Last chance: this can't be undone.",
                "Erase everything", () -> Resets.eraseEverything(this), "Cancel", null, true),
            "Cancel", null, true);
    }

    private void about() {
        render("about");
        heading("About and updates", "Back", this::settings);
        try {
            var installed = ReleaseUpdates.installed(this, 0);
            long lastChecked = prefs.getLong("lastUpdateCheck", 0);
            String status = updateStatus.isEmpty() && lastChecked > 0
                ? "Last checked " + DateFormat.getDateTimeInstance().format(new Date(lastChecked)) : updateStatus;
            SettingsPages.mountAbout(root, prefs, installed.versionName, installed.getLongVersionCode(), status,
                ReleaseUpdates.managedByStore(this), checkingUpdates || downloadingUpdate, () -> checkUpdates(true),
                () -> openWebsite(ReleaseUpdates.REPOSITORY + "/releases"),
                () -> openWebsite(HOMEPAGE), ReleaseUpdates.REPOSITORY + "/releases", HOMEPAGE,
                ReleaseUpdates.fdroidBuild(), SigningKey.installed(this), () -> openWebsite(SigningKey.VERIFY_PAGE));
        } catch (PackageManager.NameNotFoundException error) { toast("Could not read app version"); }
    }

    private static final String HOMEPAGE = ReleaseUpdates.REPOSITORY;

    private void openWebsite(String url) {
        // Hand the link to the user's default browser in its own task, the same as tapping a link elsewhere.
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NEW_DOCUMENT));
        }
        catch (ActivityNotFoundException error) { toast("No browser is available"); }
    }

    /** Messages → Communities: join a channel or room, browse the server's directory, see its details, or add a server. */
    private void serverAction(String action, String id) {
        if (action.equals("add")) { addServer(); return; }
        if (action.equals("guide")) { communitiesIntro(this::inbox); return; }
        if (action.equals("mute")) {
            String name = AccountKeys.INSTANCE.serverName(id);
            openMute(List.of(Mutes.serverKey(id)), name, "Every channel, room, and direct message on " + name + ".", this::inbox);
            return;
        }
        var account = GatewayClient.servers(prefs).stream().filter(item -> item.optString("id").equals(id)).findFirst().orElse(null);
        if (account == null) {
            // Connected from this phone: its account lives in Settings → Chat services.
            if (!directServers().containsValue(id)) { inbox(); return; }
            // Its details page has Reconnect automatically, like a server on FluidMessages Web.
            if (action.equals("details")) { serverDetails(ServersScreen.directAccount(id)); return; }
            if (!id.startsWith("irc:")) {
                // The phone's own Matrix and XMPP connections can't look up rooms yet; IRC can (below).
                toast(ServersScreen.phoneOnly(id));
                protocolSettings();
                return;
            }
            // IRC joins and browses on the phone's own connection.
            account = ServersScreen.directAccount(id);
        }
        if (action.equals("details")) {
            serverDetails(account);
            return;
        }
        if (action.equals("join")) {
            render("server-join");
            heading("Join", "Back", this::inbox);
            ServersScreen.join(root, prefs, account, () -> serverAction("browse", id), this::openJoined);
        } else {
            render("server-browse");
            heading("Browse " + AccountKeys.INSTANCE.serverName(id), "Back", this::inbox);
            ServersScreen.browse(root, prefs, account, this::openJoined);
        }
    }

    /** A server's details: its account, Browse and Join, and Remove for one added from the phone or the web app. */
    private void serverDetails(JSONObject account) {
        String id = account.optString("id");
        String service = account.optString("protocol");
        String noun = Communities.INSTANCE.noun(service);
        boolean onPhone = account.optBoolean("direct");
        long joined = GatewayClient.allRoutes(prefs).stream().filter(route -> route.optBoolean("group") && (id.equals(route.optString("account"))
            || onPhone && route.optBoolean("direct") && service.equals(route.optString("protocol")))).count();
        render("server-details");
        heading(AccountKeys.INSTANCE.serverName(id), "Back", this::inbox);
        var actions = new ArrayList<SettingsAction>();
        actions.add(action("Browse " + AccountKeys.INSTANCE.serverName(id), "Find public " + noun + "s to join", () -> serverAction("browse", id)));
        actions.add(action("Join a " + noun, "By name or address", () -> serverAction("join", id)));
        var account2 = new ArrayList<SettingsAction>();
        account2.add(action(AccountKeys.INSTANCE.address(id), ServersScreen.INSTANCE.serviceTitle(service) + " · " + joined + " " + noun + (joined == 1 ? "" : "s")
            + " joined. Leave one from its chat details.", this::accounts));
        account2.add(action("Remove server", "Signs out in Settings → Accounts. Earlier messages stay.", this::accounts));
        // Connection first (ConnectionsUi): the status, Reconnect or Connect, Disconnect, and Reconnect automatically.
        ConnectionsScreen.mountServer(root, prefs, id, List.of(new SettingsSection("Server", account2),
            new SettingsSection("Channels and rooms", actions)));
    }

    /**
     * Add server, from Communities, its empty state, or the recipient picker: the Communities page first while no
     * IRC, Matrix, or XMPP server is added yet (AddServerFlow), then Choose a service.
     */
    private void addServer() {
        if (!AddServerFlow.introDue(addedServices())) { chooseService(); return; }
        render("server-intro");
        heading("Communities", "Back", this::inbox);
        CommunitiesIntro.mount(root, prefs, this::chooseService);
    }

    /** The services that already have an account, on FluidMessages Web or on this phone: "irc", "matrix", "xmpp". */
    private Set<String> addedServices() {
        var added = new HashSet<String>();
        for (var account : GatewayClient.servers(prefs)) added.add(account.optString("protocol").toLowerCase(Locale.ROOT));
        for (var format : List.of(MessageProtocol.IRC, MessageProtocol.MATRIX, MessageProtocol.XMPP)) {
            if (DirectProtocols.account(this, format) != null) added.add(format.name().toLowerCase(Locale.ROOT));
        }
        return added;
    }

    /** Add server, Choose a service; a service with no account yet opens its help page, any other its servers. */
    private void chooseService() {
        render("server-add");
        heading("Add server", "Back", this::inbox);
        ServersScreen.add(root, prefs, protocol -> {
            if (AddServerFlow.guideDue(protocol, addedServices())) serverGuide(protocol); else serverDirectory(protocol, false);
        });
    }

    /** Add server, the service's help page: Pick a server, its example or "I already know what I'm doing" (the form), or Back. */
    private void serverGuide(MessageProtocol protocol) {
        render("server-guide");
        heading("Add " + protocol.label, "Back", this::chooseService);
        ServersScreen.guide(root, prefs, protocol, () -> serverDirectory(protocol, true),
            (name, preset) -> serverForm(protocol, name, preset, () -> serverGuide(protocol)), this::chooseService);
    }

    /** Add server: the service's well-known public servers; Back goes to its help page when that showed. */
    private void serverDirectory(MessageProtocol protocol, boolean guided) {
        render("server-directory");
        String title = ServersScreen.INSTANCE.serviceTitle(protocol.name().toLowerCase(Locale.ROOT));
        heading(title, "Back", AddServerFlow.listBack(guided).equals("guide") ? () -> serverGuide(protocol) : this::chooseService);
        ServersScreen.directory(root, prefs, protocol, (name, preset) -> serverForm(protocol, name, preset, () -> serverDirectory(protocol, guided)));
    }

    /** Add server, the sign-in form with the picked server filled in, for checking. Nothing connects until Save. */
    private void serverForm(MessageProtocol protocol, String name, Map<String, String> preset, Runnable back) {
        render("server-add-form");
        String title = ServersScreen.INSTANCE.serviceTitle(protocol.name().toLowerCase(Locale.ROOT));
        heading(name.isEmpty() ? (preset.isEmpty() ? "Other " + title : title) : name, "Back", back);
        AccountsScreen.mount(root, prefs, this::companion, protocol, preset, this::inbox, back);
    }

    /** Opens a channel or room just joined on a server, once this phone has its link. */
    private void openJoined(String address, String protocol) {
        // Joined again after Remove channel: back out of Archived.
        if (list("archived").contains(address)) toggleAddress("archived", address);
        new Thread(() -> {
            try { GatewayClient.refresh(this, prefs); } catch (Exception ignored) {}
            runOnUiThread(() -> chat(address, MessageProtocol.parse(protocol)));
        }, "fluid-joined").start();
    }

    private void protocolSettings() {
        render("protocols");
        heading("Chat services", "Back", this::settings);
        QuickSetupPage.mountRow(root, prefs, this::quickSetup);
        ProtocolSettingsScreen.mount(root, prefs, () -> turnOnTexting(this::protocolSettings), this::textingChanged, () -> nearby("home"));
    }

    /** Settings → Chat services → Nearby, and its pages: your code, scan theirs, type it, and Add nearby person. */
    private void nearby(String step) {
        render("nearby");
        Runnable back = step.equals("home") ? this::protocolSettings
            : step.startsWith("verify:") ? () -> chat(step.substring(7), MessageProtocol.NEARBY)
            : step.endsWith(":settings") ? this::settings : () -> nearby("home");
        heading(NearbyScreen.title(step), "Back", back);
        NearbyScreen.mount(root, prefs, step, this::nearby, address -> chat(address, MessageProtocol.NEARBY), back);
    }

    private void accounts() { accounts(this::settings); }

    private void accounts(Runnable back) {
        render("accounts");
        heading("Accounts", "Back", back);
        QuickSetupPage.mountRow(root, prefs, this::quickSetup);
        AccountsScreen.mount(root, prefs, this::companion);
    }

    private void batterySettings() {
        render("battery");
        heading("Battery and sync", "Back", this::settings);
        BatteryPage.mount(root, prefs, this::runningNow);
    }

    private boolean canPromptUpdate() {
        return resumed && !isFinishing() && !isDestroyed() && !page.equals("setup")
            && (!prefs.getBoolean("lock", false) || unlocked);
    }

    private void checkUpdates(boolean manual) {
        if (checkingUpdates || downloadingUpdate || !canPromptUpdate() ||
                !prefs.getBoolean("onboarded", false) || ReleaseUpdates.managedByStore(this)) return;
        long now = System.currentTimeMillis();
        long previous = prefs.getLong("lastUpdateAttempt", 0);
        if (!manual && (!prefs.getBoolean("automaticUpdateChecks", true) ||
                (previous <= now && now - previous < ReleaseUpdates.CHECK_INTERVAL))) return;
        checkingUpdates = true;
        int version = ++updateCheckVersion;
        prefs.edit().putLong("lastUpdateAttempt", now).apply();
        if (manual || page.equals("about")) updateStatus("Checking GitHub for updates…");
        handler.postDelayed(() -> {
            if (!checkingUpdates || version != updateCheckVersion || isDestroyed()) return;
            checkingUpdates = false;
            updateCheckVersion++;
            if (manual || page.equals("about")) updateStatus("Could not check for updates. Try again when you’re online.");
        }, 25000);
        new Thread(() -> {
            ReleaseUpdates.Result response;
            try { response = ReleaseUpdates.check(ReleaseUpdates.installed(this, 0).versionName); }
            catch (Exception error) { response = null; }
            var result = response;
            runOnUiThread(() -> {
                if (version != updateCheckVersion) return;
                checkingUpdates = false;
                if (isFinishing() || isDestroyed()) return;
                if (result == null) {
                    if (manual || page.equals("about")) updateStatus("Could not check for updates. Try again when you’re online.");
                    return;
                }
                prefs.edit().putLong("lastUpdateCheck", System.currentTimeMillis()).apply();
                if (manual || page.equals("about")) updateStatus(result.status());
                var release = result.update();
                if (release != null && (manual || (prefs.getBoolean("automaticUpdateChecks", true)
                        && !release.version().equals(prefs.getString("lastUpdatePrompt", ""))))) {
                    pendingRelease = release;
                    promptUpdate();
                }
            });
        }, "fluid-update-check").start();
    }

    private void updateStatus(String status) {
        updateStatus = status;
        if (page.equals("about") && canPromptUpdate()) about();
        else if (!isDestroyed() && !isFinishing() && resumed) toast(status);
    }

    private void promptUpdate() {
        if (pendingRelease == null || !canPromptUpdate()) return;
        var release = pendingRelease;
        pendingRelease = null;
        prefs.edit().putString("lastUpdatePrompt", release.version()).apply();
        SecurityDialogs.page(this, prefs, "Update available",
            "FluidMessages " + release.version() + " is available on GitHub. Android will ask you to confirm installation.",
            "Download update", () -> downloadUpdate(release), "Later", null);
    }

    private void downloadUpdate(ReleaseUpdates.Release release) {
        if (downloadingUpdate) return;
        downloadingUpdate = true;
        updateStatus("Downloading version " + release.version() + "…");
        new Thread(() -> {
            try {
                var file = ReleaseUpdates.download(this, release);
                runOnUiThread(() -> {
                    downloadingUpdate = false;
                    if (isFinishing() || isDestroyed()) { file.delete(); return; }
                    pendingInstaller = file;
                    updateStatus("Update verified and ready to install.");
                    if (canPromptUpdate()) installUpdate();
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    downloadingUpdate = false;
                    if (!isDestroyed() && !isFinishing()) updateStatus(error instanceof java.io.IOException
                        ? error.getMessage() : "Could not verify the update.");
                });
            }
        }, "fluid-update-download").start();
    }

    private void installUpdate() {
        if (pendingInstaller == null) return;
        try {
            if (!getPackageManager().canRequestPackageInstalls()) {
                startActivityForResult(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())), INSTALL_SOURCE);
                return;
            }
            Uri apk = androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".backup-files", pendingInstaller);
            pendingInstaller = null;
            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(apk, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (RuntimeException error) {
            pendingInstaller = null;
            updateStatus("Could not open the Android package installer.");
        }
    }

    private void toggleLock(boolean locked) {
        if (!locked && !getSystemService(KeyguardManager.class).isDeviceSecure()) {
            toast("Set a device screen lock before enabling app lock");
            return;
        }
        prefs.edit().putBoolean("lock", !locked).apply();
        if (locked) {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
            securitySettings();
        } else authenticate();
    }

    private void messagingSettings() {
        render("messaging");
        heading("Messaging", "Settings", this::settings);
        SettingsPages.mountMessaging(root, prefs, this::sampleInbox, this::inboxFiltersSettings);
    }

    private static final int NOTIFICATION_PERMISSION = 44;
    /** Set once Android's notification prompt was shown automatically, so it's never shown again uninvited. */
    private static final String NOTIFICATIONS_ASKED = "notificationsAsked";

    private String soundsDetail() {
        var status = SmsDelivery.status(this);
        return (status.getAllowed() ? "Notifications on" : "Notifications blocked") + " · sounds, volume, and tab counts";
    }

    /** Settings → Sounds and notifications. Shown again on return, so the status line follows Android's settings. */
    private void soundsSettings() {
        render("sounds");
        heading("Sounds and notifications", "Settings", this::settings);
        SoundSettings.mount(root, prefs, SmsDelivery.status(this), this::allowNotifications, () -> {
            boolean shown = SmsDelivery.notifyTest(this);
            if (!shown) toast("Notifications are blocked, so Android won't show it. Tap Allow first.");
            return shown;
        }, this::openNotificationSettings, this::openMessageChannelSettings);
    }

    /**
     * Asks Android for the notification permission (Android 13 and later). Android only shows its prompt a couple of
     * times; after that, or when notifications are turned off in settings, this opens FluidMessages' notification settings.
     */
    private void allowNotifications() {
        var status = SmsDelivery.status(this);
        prefs.edit().putBoolean(NOTIFICATIONS_ASKED, true).apply();
        if (status.getCanAsk() && (!prefs.getBoolean("notificationsPrompted", false)
                || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
            prefs.edit().putBoolean("notificationsPrompted", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATION_PERMISSION);
        } else if (!status.getAppEnabled() || status.getCanAsk()) openNotificationSettings();
        else openMessageChannelSettings();
    }

    /** The first time the inbox shows (after setup, or after updating to this version), ask once for notifications. */
    private void askNotificationsOnce() {
        if (prefs.getBoolean(NOTIFICATIONS_ASKED, false)
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return;
        prefs.edit().putBoolean(NOTIFICATIONS_ASKED, true).putBoolean("notificationsPrompted", true).apply();
        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATION_PERMISSION);
    }

    private void openNotificationSettings() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName()));
        } catch (ActivityNotFoundException error) { toast("Open Settings → Apps → FluidMessages → Notifications"); }
    }

    /** Android's page for the message channel: its sound, vibration, pop-up, and lock screen choices. */
    private void openMessageChannelSettings() {
        String channel = SmsDelivery.currentChannel(this);
        if (channel == null) { openNotificationSettings(); return; }
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName())
                .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, channel));
        } catch (ActivityNotFoundException error) { openNotificationSettings(); }
    }

    private String lastRun(long timestamp, String fallback) {
        return timestamp == 0 ? fallback : "Last backup " + DateFormat.getDateTimeInstance().format(new Date(timestamp));
    }

    private Runnable backupsBack = this::settings;

    /** Backups opened from the setup guide go back there. */
    private void backupsFrom(Runnable back) {
        backupsBack = back;
        backups();
        backupsBack = this::settings;
    }

    private void backups() {
        render("backups");
        Runnable back = backupsBack;
        heading("Backups", back == null ? "Settings" : "Back", back);
        List<SettingsAction> local = new ArrayList<>();
        local.add(action("Export a file", lastRun(prefs.getLong("lastBackup", 0), "Save through Android’s file picker"),
            () -> backupDialog(true)));
        local.add(action("Share to a storage app", "Send a backup to a compatible app on your phone", this::shareBackup));
        local.add(action("Restore from a file", "Choose an archive and review its contents", () -> backupDialog(false)));
        String fixedName = BackupNames.fixed(prefs);
        local.add(action("Backup file name", fixedName.isEmpty() ? "New dated file each time" : fixedName, this::backupFileName));
        var localFolder = BackupJob.FolderSchedule.LOCAL;
        boolean scheduled = !localFolder.tree(prefs).isEmpty();
        local.add(action("Local folder schedule", scheduled ? intervalLabel(localFolder.minutes(prefs))
            : "Schedule a device or storage-app folder", () -> scheduleFolder(localFolder, false)));
        if (scheduled) {
            local.add(action("Keep the last backups", keepDetail(localFolder.keep(prefs)), () -> keepPage("Local folder schedule",
                localFolder.keep(prefs), keep -> prefs.edit().putInt(localFolder.keepKey(), keep).apply(), this::backups)));
            local.add(action("Change backup folder", "Pick a different destination", () -> scheduleFolder(localFolder, true)));
            local.add(action("Disable local schedule", lastRun(localFolder.last(prefs), "No local backup run yet"),
                () -> { BackupJob.cancelFolder(this, localFolder); backups(); }));
        }
        List<SettingsAction> cloud = new ArrayList<>();
        List<Runnable> scheduledCloud = new ArrayList<>();
        FileServers.migrateJobs(this);
        for (CloudBackup.Target target : CloudBackup.Target.values()) {
            int minutes = BackupJob.interval(prefs, target.id);
            var phoneFolder = new BackupJob.FolderSchedule(target);
            boolean phone = backupFromPhone(target);
            boolean hasPhoneSchedule = !phoneFolder.tree(prefs).isEmpty();
            String detail = phone ? "Phone" : "FluidMessages Web";
            if (phone && hasPhoneSchedule) detail += " · " + intervalLabel(phoneFolder.minutes(prefs));
            else if (!phone && minutes > 0) detail += " · " + intervalLabel(minutes);
            cloud.add(action(target.label, detail, () -> cloudDestination(target)));
            if (minutes > 0 && CloudBackup.paired(this)) scheduledCloud.add(() -> runCloudNow(target.id));
            if (hasPhoneSchedule) scheduledCloud.add(() -> runPhoneBackup(phoneFolder));
        }
        // Every other destination FluidMessages Web lists (Dropbox, WebDAV, SFTP, S3-compatible storage, an HTTP address…).
        List<SettingsAction> web = new ArrayList<>();
        boolean paired = CloudBackup.paired(this);
        for (var remote : webOnlyRemotes()) {
            int minutes = BackupJob.interval(prefs, remote.id());
            web.add(action(remote.label(), minutes > 0 ? "FluidMessages Web · " + intervalLabel(minutes) : "FluidMessages Web",
                () -> webDestination(remote.id())));
            if (minutes > 0 && paired) scheduledCloud.add(() -> runCloudNow(remote.id()));
        }
        if (paired) refreshWebDestinations();
        if (scheduledCloud.size() > 1) {
            cloud.add(action("Back up all cloud schedules", "Run each configured phone and FluidMessages Web schedule", () -> {
                toast("Starting " + scheduledCloud.size() + " cloud backups");
                scheduledCloud.forEach(Runnable::run);
            }));
        }
        List<SettingsAction> servers = new ArrayList<>();
        for (var server : FileServers.list(prefs)) {
            String detail = FileServers.label(server.optString("kind")) + " · " + server.optString("host");
            if (server.optInt("minutes") > 0) detail += " · " + intervalLabel(server.optInt("minutes"));
            String id = server.optString("id");
            servers.add(action(server.optString("name"), detail, () -> fileServer(id)));
        }
        servers.add(action("Add a file server", servers.isEmpty() ? "SFTP, WebDAV (Nextcloud and most NAS boxes), FTPS, or FTP, on any port" : "",
            () -> editFileServer(null)));
        List<SettingsSection> sections = new ArrayList<>(List.of(
            new SettingsSection("On this phone", local),
            new SettingsSection("Your own server", servers),
            new SettingsSection("Cloud services", cloud)));
        if (!web.isEmpty()) sections.add(new SettingsSection("More through FluidMessages Web", web));
        SettingsPages.mount(root, prefs, sections);
    }

    /** FluidMessages Web's destinations beyond the providers that have their own page. */
    private List<CloudBackup.Remote> webOnlyRemotes() {
        List<CloudBackup.Remote> remotes = new ArrayList<>();
        for (var remote : CloudBackup.known(prefs)) {
            boolean provider = false;
            for (CloudBackup.Target target : CloudBackup.Target.values()) provider |= target.id.equals(remote.id());
            if (!provider) remotes.add(remote);
        }
        return remotes;
    }

    private boolean refreshingWeb;

    /** Asks FluidMessages Web for its destinations, and redraws Backups when the list changed. */
    private void refreshWebDestinations() {
        if (refreshingWeb) return;
        refreshingWeb = true;
        String before = prefs.getString(CloudBackup.KNOWN, "[]");
        View currentPage = root;
        new Thread(() -> {
            try { CloudBackup.refresh(this); }
            catch (Exception ignored) {}
            runOnUiThread(() -> {
                refreshingWeb = false;
                if (!before.equals(prefs.getString(CloudBackup.KNOWN, "[]")) && root == currentPage && !isFinishing()
                    && page.equals("backups")) backups();
            });
        }, "fluid-web-destinations").start();
    }

    private String keepDetail(int keep) {
        return BackupNames.keepLabel(keep) + (keep > 0 ? " · older dated backups are deleted after each new one" : "");
    }

    private Runnable keepBack = this::backups;

    /** Keep the last N backups: a page of choices, like the other backup settings (no pop-up). */
    private void keepPage(String where, int current, java.util.function.IntConsumer save, Runnable back) {
        render("backupKeep");
        keepBack = back;
        heading("Keep the last backups", "Back", back);
        List<SettingsAction> choices = new ArrayList<>();
        for (int keep : BackupNames.KEEP_CHOICES) {
            choices.add(action(BackupNames.keepLabel(keep), keep == current ? "Selected" : "", () -> {
                save.accept(keep);
                back.run();
                toast(BackupNames.keepLabel(keep));
            }));
        }
        SettingsPages.mount(root, prefs, List.of(new SettingsSection(where, choices), new SettingsSection("How it works", List.of(
            new SettingsAction("Only dated backups are deleted", "After a new backup is saved, dated FluidMessages backups beyond "
                + "the newest ones you keep are deleted. A fixed backup file name is a single file and other files are never touched.",
                () -> {}, true, null)))));
    }

    private Runnable fileServerBack = this::backups;

    /** One file server: back up now, schedule, restore, edit, remove. */
    private void fileServer(String id) {
        var server = FileServers.find(prefs, id);
        if (server == null) { backups(); return; }
        render("fileServer");
        heading(server.optString("name"), "Backups", this::backups);
        int minutes = server.optInt("minutes");
        List<SettingsAction> entries = new ArrayList<>();
        entries.add(action("Back up now", lastRun(server.optLong("last"), "Choose what to upload"), () -> fileServerBackupNow(id)));
        entries.add(action("Backup schedule", minutes > 0 ? intervalLabel(minutes) : "Off · back up automatically", () -> fileServerSchedule(id)));
        if (minutes > 0) entries.add(action("Turn off the schedule", "", () -> {
            try { FileServers.unschedule(this, server); } catch (Exception ignored) {}
            fileServer(id);
        }));
        entries.add(action("Keep the last backups", keepDetail(FileServers.keep(server)), () -> keepPage(server.optString("name"),
            FileServers.keep(server), keep -> {
                try { FileServers.setKeep(prefs, id, keep); } catch (Exception error) { toast("Couldn't save the choice"); }
            }, () -> fileServer(id))));
        entries.add(action("Restore newest backup", "Download it and review before restoring", () -> fileServerRestore(id)));
        List<SettingsAction> setup = new ArrayList<>();
        String where = FileServers.label(server.optString("kind")) + " · " + server.optString("host") + ":" + server.optInt("port")
            + (FileServers.folder(server).isEmpty() ? "" : " · /" + FileServers.folder(server));
        setup.add(action("Server details", where, () -> editFileServer(server)));
        setup.add(action("Test connection", "Check the address, sign-in, and folder", () -> testFileServer(server, () -> {})));
        setup.add(action("Remove this server", "Backups already on the server stay there", () -> {
            FileServers.remove(this, id);
            backups();
            toast("Removed " + server.optString("name"));
        }));
        SettingsPages.mount(root, prefs, List.of(new SettingsSection("Backups", entries), new SettingsSection("Server", setup)));
    }

    private void editFileServer(JSONObject existing) {
        render("fileServerEdit");
        Runnable back = existing == null ? this::backups : () -> fileServer(existing.optString("id"));
        fileServerBack = back;
        heading(existing == null ? "Add a file server" : "Server details", "Back", back);
        FileServerForm.mount(root, prefs, existing, (server, testOnly) -> {
            if (existing != null && server.optString("password").isEmpty()) {
                try { server.put("password", existing.optString("password")).put("hostKey", existing.optString("hostKey")); }
                catch (Exception ignored) {}
            }
            testFileServer(server, () -> {
                if (testOnly) return;
                try {
                    FileServers.save(prefs, server);
                    fileServer(server.optString("id"));
                    toast("Saved " + server.optString("name"));
                } catch (Exception error) { toast("Couldn't save the server"); }
            });
        });
    }

    private void testFileServer(JSONObject server, Runnable passed) {
        View currentPage = root;
        toast("Connecting to " + server.optString("host") + "…");
        new Thread(() -> {
            try {
                FileServers.test(this, server);
                runOnUiThread(() -> {
                    if (root != currentPage || isFinishing()) return;
                    toast("Connected · the folder is ready");
                    passed.run();
                });
            } catch (Exception error) {
                String message = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
                runOnUiThread(() -> SecurityDialogs.page(this, prefs, "Couldn't connect",
                    message + "\n\nCheck the address, port, username, and password.", "OK", null));
            }
        }, "fluid-test-server").start();
    }

    private void fileServerBackupNow(String id) {
        var server = FileServers.find(prefs, id);
        if (server == null) return;
        openBackupForm("Back up to " + server.optString("name"), () -> fileServer(id), BackupFormMode.CLOUD_NOW,
            fileServerDefaults(server, false), selection -> runFileServer(id, "Backup saved to " + server.optString("name"),
                () -> FileServers.run(this, FileServers.find(prefs, id), backupOptions(selection), selection.getPassword())));
    }

    private void fileServerSchedule(String id) {
        var server = FileServers.find(prefs, id);
        if (server == null) return;
        openBackupForm("Schedule " + server.optString("name"), () -> fileServer(id), BackupFormMode.CLOUD,
            fileServerDefaults(server, true), selection -> {
                try {
                    var current = FileServers.find(prefs, id);
                    String password = selection.getKeepPassword() ? Privacy.open(prefs, current.optString("secret")) : selection.getPassword();
                    FileServers.schedule(this, current, backupOptions(selection), password, selection.getIntervalMinutes(), selection.getWifi());
                    fileServer(id);
                    toast("Backups scheduled to " + server.optString("name"));
                } catch (Exception error) { toast(error.getMessage()); }
            });
    }

    private void fileServerRestore(String id) {
        var server = FileServers.find(prefs, id);
        if (server == null) return;
        openBackupForm("Restore from " + server.optString("name"), () -> fileServer(id), BackupFormMode.CLOUD_RESTORE,
            fileServerDefaults(server, false), selection -> {
                Backup.Options options = backupOptions(selection);
                View currentPage = root;
                toast("Downloading the newest backup");
                new Thread(() -> {
                    java.io.File file = null;
                    try {
                        file = java.io.File.createTempFile("fluid-restore-", ".fmb", getCacheDir());
                        FileServers.newest(this, server, file);
                        restorePreview(Backup.read(this, Uri.fromFile(file), selection.getPassword()), options, currentPage,
                            () -> fileServer(id));
                    } catch (Exception error) {
                        String message = error.getMessage();
                        runOnUiThread(() -> toast(message == null ? "Couldn't download or unlock the newest backup" : message));
                    } finally { if (file != null) file.delete(); }
                }, "fluid-server-restore").start();
            });
    }

    private BackupFormDefaults fileServerDefaults(JSONObject server, boolean schedule) {
        var base = backupDefaults();
        String where = FileServers.label(server.optString("kind")) + " · " + server.optString("host");
        if (!schedule) return new BackupFormDefaults(base.getCategories(), base.getIntervalMinutes(), base.getWifi(), false,
            "Straight from this phone to " + where + ".");
        int minutes = server.optInt("minutes");
        return new BackupFormDefaults(minutes > 0 ? server.optInt("categories") : base.getCategories(),
            minutes > 0 ? minutes : base.getIntervalMinutes(), server.optBoolean("wifi"), minutes > 0 && server.has("secret"),
            "Back up to " + where + " automatically. Android runs it when the phone is online, about this often.");
    }

    private void runFileServer(String id, String success, CloudTransfer transfer) {
        View currentPage = root;
        toast("Backing up…");
        new Thread(() -> {
            try {
                transfer.run();
                runOnUiThread(() -> {
                    toast(success);
                    if (root == currentPage && !isFinishing()) fileServer(id);
                });
            } catch (Exception error) {
                String message = error.getMessage();
                runOnUiThread(() -> toast(message == null ? "The backup didn't finish" : message));
            }
        }, "fluid-server-backup").start();
    }

    private void backupFileName() {
        SecurityDialogs.form(this, prefs, "Backup file name", "A fixed name replaces that file in scheduled folders and on FluidMessages Web. "
            + "File pickers and sharing apps manage their own copies.", List.<String[]>of(new String[]{"File name", BackupNames.fixed(prefs),
            "Leave blank to use the date", "text"}), "Save", null, values -> {
            try {
                prefs.edit().putString(BackupNames.KEY, BackupNames.normalize(values[0])).apply();
                backups();
                return null;
            } catch (IllegalArgumentException error) { return error.getMessage(); }
        }, null);
    }

    private String phoneRouteKey(CloudBackup.Target target) { return "backupFromPhone." + target.id; }

    private boolean backupFromPhone(CloudBackup.Target target) {
        return prefs.getBoolean(phoneRouteKey(target), BackupJob.interval(prefs, target.id) == 0 && !CloudBackup.paired(this));
    }

    private void cloudDestination(CloudBackup.Target target) {
        render("cloud");
        heading(target.label, "Backups", this::backups);
        boolean phone = backupFromPhone(target);
        var folder = new BackupJob.FolderSchedule(target);
        String description = "";
        List<SettingsSection> sections;
        if (phone) {
            boolean scheduled = !folder.tree(prefs).isEmpty();
            description = "Save through Android’s file picker, share to a storage app, or schedule backups to a writable folder.";
            if (CloudBackup.paired(this) && BackupJob.interval(prefs, target.id) > 0) {
                description += " A FluidMessages Web schedule is also active.";
            }
            List<SettingsAction> entries = new ArrayList<>();
            long last = Math.max(folder.last(prefs), prefs.getLong(folder.key("lastManual", ""), 0));
            entries.add(action("Back up now", lastRun(last, "Choose a location on your phone or in a storage app"),
                () -> backupDialog(true, target)));
            entries.add(action("Share to a storage app", "Choose an app from Android’s share menu", () -> shareBackup(target)));
            entries.add(action("Restore from a file", "Choose a FluidMessages archive", () -> backupDialog(false, target)));
            entries.add(action("Backup schedule", scheduled ? intervalLabel(folder.minutes(prefs)) : "Choose a writable folder and interval",
                () -> scheduleFolder(folder, false)));
            if (scheduled) {
                entries.add(action("Run saved schedule now", "Use the saved folder and categories", () -> runPhoneBackup(folder)));
                entries.add(action("Keep the last backups", keepDetail(folder.keep(prefs)), () -> keepPage(target.label,
                    folder.keep(prefs), keep -> prefs.edit().putInt(folder.keepKey(), keep).apply(), () -> cloudDestination(target))));
                entries.add(action("Change backup folder", "Choose a different folder", () -> scheduleFolder(folder, true)));
                entries.add(action("Disable this schedule", "", () -> {
                    BackupJob.cancelFolder(this, folder);
                    cloudDestination(target);
                }));
            }
            sections = List.of(new SettingsSection("Phone backup", entries));
        } else if (CloudBackup.paired(this)) {
            if (!folder.tree(prefs).isEmpty()) description = "A phone schedule is also active.";
            sections = List.of(new SettingsSection("FluidMessages Web backup", companionBackupActions(target.id)));
        } else {
            description = "FluidMessages Web · Not set up";
            sections = List.of(new SettingsSection("FluidMessages Web backup", List.of(
                action("Set up FluidMessages Web", "", () -> companion(() -> cloudDestination(target), true)))));
        }
        SettingsPages.mountBackupProvider(root, prefs, phone, description, sections, selected -> {
            prefs.edit().putBoolean(phoneRouteKey(target), selected).apply();
            cloudDestination(target);
        });
    }

    /** A FluidMessages Web destination beyond the providers with their own page: back up, schedule, test, restore. */
    private void webDestination(String id) {
        render("webBackup");
        heading(CloudBackup.label(prefs, id), "Backups", this::backups);
        List<SettingsSection> sections;
        if (CloudBackup.paired(this)) {
            sections = List.of(new SettingsSection("FluidMessages Web backup", companionBackupActions(id)));
        } else {
            sections = List.of(new SettingsSection("FluidMessages Web backup", List.of(
                action("Set up FluidMessages Web", "", () -> companion(() -> webDestination(id), true)))));
        }
        SettingsPages.mount(root, prefs, sections);
    }

    /** Where a FluidMessages Web destination's page is: a provider's own page, or the shared one. */
    private Runnable webBack(String id) {
        for (CloudBackup.Target target : CloudBackup.Target.values()) if (target.id.equals(id)) return () -> cloudDestination(target);
        return () -> webDestination(id);
    }

    private List<SettingsAction> companionBackupActions(String target) {
        int minutes = BackupJob.interval(prefs, target);
        List<SettingsAction> entries = new ArrayList<>();
        entries.add(action("Back up now", lastRun(prefs.getLong(BackupJob.cloudKey(target, "last"), 0),
            "Choose what to upload for this backup"), () -> checkCloud(target, () -> cloudBackupNow(target))));
        entries.add(action("Backup schedule", minutes == 0 ? "Choose an independent interval" : intervalLabel(minutes),
            () -> checkCloud(target, () -> scheduleBackup(target))));
        if (minutes > 0) {
            entries.add(action("Run saved schedule now", "Use the saved categories and encryption",
                () -> checkCloud(target, () -> runCloudNow(target))));
            entries.add(action("Disable this schedule", "Other destination schedules continue",
                () -> { BackupJob.cancelCloud(this, target); webBack(target).run(); }));
        }
        CloudBackup.Remote remote = null;
        for (var known : CloudBackup.known(prefs)) if (known.id().equals(target)) remote = known;
        if (remote == null || remote.restore()) entries.add(action("Restore newest backup",
            "Download the newest archive and review before importing", () -> checkCloud(target, () -> restoreCloud(target))));
        entries.add(action("Test connection", "FluidMessages Web checks the destination without uploading anything",
            () -> testWebDestination(target)));
        if (remote != null) entries.add(new SettingsAction(remote.keep() > 0 ? "Keeps the last " + remote.keep() + " backups"
            : remote.restore() ? "Keeps every backup" : "Only receives backups",
            remote.keep() > 0 ? "FluidMessages Web deletes older dated backups there after each new one (FLUID_BACKUP_KEEP)"
                : remote.restore() ? "Set FLUID_BACKUP_KEEP on FluidMessages Web to keep fewer"
                : "This destination takes uploads only; restore from it elsewhere", () -> {}, true, null));
        return entries;
    }

    private void testWebDestination(String target) {
        if (!CloudBackup.paired(this)) { companion(webBack(target)); return; }
        View currentPage = root;
        toast("Testing " + CloudBackup.label(prefs, target) + "…");
        new Thread(() -> {
            String result;
            try { result = CloudBackup.test(this, target); }
            catch (Exception error) {
                result = "Couldn't connect: " + (error.getMessage() == null ? "FluidMessages Web didn't answer" : error.getMessage());
            }
            String words = result;
            runOnUiThread(() -> { if (root == currentPage && !isFinishing()) toast(words); });
        }, "fluid-test-cloud").start();
    }

    private void checkCloud(String target, Runnable configured) {
        if (!CloudBackup.paired(this)) {
            companion(webBack(target));
            return;
        }
        View currentPage = root;
        new Thread(() -> {
            try {
                JSONArray targets = CloudBackup.targets(this);
                boolean found = false;
                for (int index = 0; index < targets.length(); index++) {
                    if (target.equals(targets.getString(index))) { found = true; break; }
                }
                boolean available = found;
                runOnUiThread(() -> {
                    if (root != currentPage || isFinishing()) return;
                    if (available) configured.run();
                    else toast("Configure " + CloudBackup.label(prefs, target) + " on your FluidMessages Web server first");
                });
            } catch (Exception error) {
                runOnUiThread(() -> toast("Could not check FluidMessages Web’s backup destinations"));
            }
        }, "fluid-check-cloud").start();
    }

    private void runCloudNow(String target) {
        runCloudNow(target, () -> BackupJob.runCloud(this, target));
    }

    private void runPhoneBackup(BackupJob.FolderSchedule folder) {
        runProviderBackup(folder.target().label, () -> cloudDestination(folder.target()), "Backup saved to the chosen folder",
            () -> BackupJob.runFolder(this, folder));
    }

    private void cloudBackupNow(String target) {
        openBackupForm("Back up to " + CloudBackup.label(prefs, target), webBack(target),
            BackupFormMode.CLOUD_NOW, backupDefaults(), selection -> {
                String origin = prefs.getString("server", "");
                runCloudNow(target, () -> BackupJob.runCloud(this, target, backupOptions(selection),
                    selection.getPassword(), origin));
            });
    }

    private interface CloudTransfer { void run() throws Exception; }

    private void runCloudNow(String target, CloudTransfer transfer) {
        String label = CloudBackup.label(prefs, target);
        runProviderBackup(label, webBack(target), "Backup saved to " + label, transfer);
    }

    private void runProviderBackup(String label, Runnable reopen, String success, CloudTransfer transfer) {
        View currentPage = root;
        toast("Backing up to " + label);
        new Thread(() -> {
            try {
                transfer.run();
                runOnUiThread(() -> {
                    toast(success);
                    if (root == currentPage && !isFinishing()
                        && (page.equals("cloud") || page.equals("webBackup") || page.equals("backupForm"))) {
                        reopen.run();
                    }
                });
            } catch (Exception error) {
                runOnUiThread(() -> toast(error.getMessage()));
            }
        }, "fluid-cloud-backup").start();
    }

    private void restoreCloud(String target) {
        openBackupForm("Restore from " + CloudBackup.label(prefs, target), webBack(target),
            BackupFormMode.CLOUD_RESTORE, backupDefaults(), selection -> {
                Backup.Options options = backupOptions(selection);
                View currentPage = root;
                toast("Downloading the latest backup");
                new Thread(() -> {
                    java.io.File file = null;
                    try {
                        file = java.io.File.createTempFile("fluid-restore-", ".fmb", getCacheDir());
                        CloudBackup.newest(this, target, file);
                        restorePreview(Backup.read(this, Uri.fromFile(file), selection.getPassword()), options, currentPage,
                            webBack(target));
                    } catch (java.io.IOException error) {
                        // Plain words: a damaged file, one from a newer FluidMessages, a destination that can't be reached.
                        String message = error.getMessage();
                        runOnUiThread(() -> toast(message == null ? "Could not download or unlock the newest backup" : message));
                    } catch (Exception error) {
                        runOnUiThread(() -> toast("Could not download or unlock the newest backup"));
                    } finally { if (file != null) file.delete(); }
                }, "fluid-cloud-restore").start();
            });
    }

    private void authenticate() {
        if (lockPrompt != null) return;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        screenFrame.setVisibility(View.INVISIBLE);
        lockPrompt = new CancellationSignal();
        CancellationSignal prompt = lockPrompt;
        var biometric = new android.hardware.biometrics.BiometricPrompt.Builder(this)
            .setTitle("Unlock FluidMessages")
            .setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
                | android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
            .build();
        biometric.authenticate(prompt, getMainExecutor(), new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
            @Override public void onAuthenticationSucceeded(android.hardware.biometrics.BiometricPrompt.AuthenticationResult result) {
                if (prompt != lockPrompt) return;
                lockPrompt = null;
                unlocked = true;
                if (page.equals("settings")) settings();
                if (page.equals("privacy")) privacySettings();
                if (page.equals("security")) securitySettings();
                screenFrame.setVisibility(View.VISIBLE);
                checkUpdates(false);
                promptUpdate();
                if (pendingInstaller != null && canPromptUpdate()) installUpdate();
            }
            @Override public void onAuthenticationError(int code, CharSequence message) {
                if (prompt != lockPrompt) return;
                lockPrompt = null;
                // Cancelled because you left the app while it was up: lock everything, and ask again when you're back.
                if (!started) { leftApp(); return; }
                finish();
            }
        });
    }
    private void theme() {
        render("theme");
        var recolorHeading = heading("Appearance", "Done", this::settings);
        ThemeEditor.mount(root, prefs, background -> {
            recolorWindow(background);
            recolorHeading.accept(background);
        }, this::soundsSettings);
    }

    private String intervalLabel(int minutes) {
        int hours = minutes / 60;
        int remainder = minutes % 60;
        if (hours == 24 && remainder == 0) return "Daily";
        String duration = hours == 0 ? "" : hours + (hours == 1 ? " hour" : " hours");
        if (remainder > 0) duration += (duration.isEmpty() ? "" : " ") + remainder + " min";
        return duration.isEmpty() ? "Choose an interval" : "Every " + duration;
    }

    private Backup.Options backupOptions(BackupFormSelection selection) {
        return new Backup.Options(selection.getCategories());
    }

    private BackupFormDefaults backupDefaults() {
        return new BackupFormDefaults(Arrays.stream(BackupCategory.values()).mapToInt(BackupCategory::getFlag).sum(),
            1440, false, false);
    }

    private void openBackupForm(String title, Runnable back, BackupFormMode mode, BackupFormDefaults defaults,
                                java.util.function.Consumer<BackupFormSelection> submit) {
        render("backupForm");
        backupBack = back;
        heading(title, "Back", back);
        BackupForms.mount(root, prefs, mode, hasRole(), defaults, submit);
    }

    private void backupDialog(boolean export) {
        backupDialog(export, null);
    }

    private void backupDialog(boolean export, CloudBackup.Target target) {
        String title = export ? (target == null ? "Export backup" : "Back up from phone") : "Restore from a file";
        openBackupForm(title, backupDestinationBack(target),
            export ? BackupFormMode.EXPORT : BackupFormMode.RESTORE, backupDefaults(), selection -> {
                password = selection.getPassword();
                backupOptions = backupOptions(selection);
                pendingFileTarget = target;
                Intent picker = new Intent(export ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                    .setType(export ? "application/octet-stream" : "*/*").addCategory(Intent.CATEGORY_OPENABLE);
                if (export) picker.putExtra(Intent.EXTRA_TITLE, BackupNames.suggest(prefs));
                startActivityForResult(picker, export ? EXPORT : IMPORT);
            });
    }

    private Runnable backupDestinationBack(CloudBackup.Target target) {
        return target == null ? this::backups : () -> cloudDestination(target);
    }

    private void shareBackup() { shareBackup(null); }

    private void shareBackup(CloudBackup.Target target) {
        openBackupForm("Share a backup", backupDestinationBack(target), BackupFormMode.SHARE, backupDefaults(), selection -> {
            if (sharingBackup) return;
            sharingBackup = true;
            View currentPage = root;
            new Thread(() -> {
                java.io.File file = null;
                try {
                    var folder = new java.io.File(getCacheDir(), "shared-backups");
                    if (!folder.mkdirs() && !folder.isDirectory()) throw new java.io.IOException();
                    var expired = folder.listFiles(old -> old.isFile()
                        && old.lastModified() < System.currentTimeMillis() - 24L * 60 * 60 * 1000);
                    if (expired != null) for (var old : expired) old.delete();
                    file = java.io.File.createTempFile("FluidMessages-", ".fmb", folder);
                    Backup.write(this, Uri.fromFile(file), backupOptions(selection), selection.getPassword());
                    Uri uri = androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".backup-files",
                        file, BackupNames.suggest(prefs));
                    Intent share = new Intent(Intent.ACTION_SEND).setType("application/octet-stream")
                        .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    share.setClipData(ClipData.newUri(getContentResolver(), "FluidMessages backup", uri));
                    var archive = file;
                    runOnUiThread(() -> {
                        if (root == currentPage && !isFinishing() && !isDestroyed()) {
                            startActivity(Intent.createChooser(share, "Share backup"));
                        } else archive.delete();
                    });
                } catch (Exception error) {
                    if (file != null) file.delete();
                    runOnUiThread(() -> toast("Could not prepare the backup to share"));
                } finally {
                    runOnUiThread(() -> sharingBackup = false);
                }
            }, "fluid-share-backup").start();
        });
    }

    private void scheduleBackup(String target) {
        int saved = BackupJob.interval(prefs, target);
        String label = CloudBackup.label(prefs, target);
        BackupFormDefaults defaults = saved > 0 ? new BackupFormDefaults(BackupJob.categories(prefs, target), saved,
            prefs.getBoolean(BackupJob.cloudKey(target, "wifi"), false), BackupJob.hasSavedPassword(prefs, target)) : backupDefaults();
        openBackupForm("Schedule " + label, webBack(target), BackupFormMode.CLOUD, defaults, selection -> {
            String schedulePassword = selection.getKeepPassword() ? null : selection.getPassword();
            try {
                BackupJob.configureCloud(this, target, backupOptions(selection), schedulePassword,
                    selection.getIntervalMinutes(), selection.getWifi());
                webBack(target).run();
                toast("Backup scheduled for " + label);
            } catch (Exception error) { toast(error.getMessage()); }
        });
    }

    private void scheduleFolder(BackupJob.FolderSchedule folder, boolean replaceFolder) {
        String existing = folder.tree(prefs);
        int saved = folder.minutes(prefs);
        boolean keepFolder = !existing.isEmpty() && !replaceFolder;
        Runnable back = backupDestinationBack(folder.target());
        BackupFormDefaults defaults = saved > 0 ? new BackupFormDefaults(folder.categories(prefs), saved,
            folder.wifiOnly(prefs), folder.savedPassword(prefs)) : backupDefaults();
        openBackupForm(folder.target() == null ? "Local folder schedule" : "Phone backup schedule", back,
            keepFolder ? BackupFormMode.LOCAL_EXISTING : BackupFormMode.LOCAL, defaults, selection -> {
                Backup.Options options = backupOptions(selection);
                String schedulePassword = selection.getKeepPassword() ? null : selection.getPassword();
                if (keepFolder) {
                    try {
                        BackupJob.configureFolder(this, folder, Uri.parse(existing), options, schedulePassword,
                            selection.getIntervalMinutes(), selection.getWifi());
                        back.run();
                        toast("Backup schedule updated");
                    } catch (Exception error) { toast(error.getMessage()); }
                } else {
                    pendingFolder = folder;
                    backupOptions = options;
                    password = schedulePassword;
                    backupMinutes = selection.getIntervalMinutes();
                    backupWifi = selection.getWifi();
                    startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), SCHEDULE_BACKUP);
                }
            });
    }

    private CheckBox option(LinearLayout parent, String label, boolean selected) {
        var palette = uiColors();
        CheckBox view = new CheckBox(this);
        view.setText(label);
        view.setChecked(selected);
        view.setTextColor(palette.ink());
        view.setButtonTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked}, new int[0]},
            new int[]{palette.action(), palette.outline()}));
        parent.addView(view);
        return view;
    }
    private void backupResult(Uri uri, boolean export, Backup.Options options, String secret, CloudBackup.Target target) {
        View currentPage = root;
        Runnable back = backupDestinationBack(target);
        new Thread(() -> {
            try {
                if (export) {
                    Backup.write(this, uri, options, secret);
                    String last = target == null ? "lastBackup" : new BackupJob.FolderSchedule(target).key("lastManual", "");
                    prefs.edit().putLong(last, System.currentTimeMillis()).apply();
                    runOnUiThread(() -> {
                        if (root == currentPage && !isFinishing() && !isDestroyed()) back.run();
                        toast("Backup saved");
                    });
                } else {
                    restorePreview(Backup.read(this, uri, secret), options, currentPage, back);
                }
            } catch (Exception error) {
                runOnUiThread(() -> toast(export ? "Unable to write the backup" : "Unable to read the file or unlock the backup"));
            }
        }, "fluid-backup").start();
    }
    private void saveFolderSchedule(Intent data, BackupJob.FolderSchedule folder, Backup.Options options,
                                    String secret, int minutes, boolean wifiOnly) {
        Uri tree = data.getData();
        int granted = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        int access = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        View currentPage = root;
        new Thread(() -> {
            try {
                if (!DocumentsContract.isTreeUri(tree) || (granted & access) != access) {
                    throw new java.io.IOException("Choose a writable backup folder");
                }
                var resolver = getContentResolver();
                var directory = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
                try (var cursor = resolver.query(directory, new String[]{DocumentsContract.Document.COLUMN_FLAGS},
                    null, null, null)) {
                    if (cursor == null || !cursor.moveToFirst() ||
                        (cursor.getInt(0) & DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE) == 0) {
                        throw new java.io.IOException("This storage app does not let FluidMessages write to that folder");
                    }
                }
                resolver.takePersistableUriPermission(tree, granted);
                runOnUiThread(() -> {
                    try {
                        BackupJob.configureFolder(this, folder, tree, options, secret, minutes, wifiOnly);
                        if (root == currentPage && !isFinishing() && !isDestroyed()) backupDestinationBack(folder.target()).run();
                        toast("Backup scheduled");
                    } catch (Exception error) {
                        BackupJob.release(this, tree);
                        toast("Unable to schedule backups for this folder");
                    }
                });
            } catch (Exception error) {
                runOnUiThread(() -> toast(error instanceof java.io.IOException ? error.getMessage() :
                    "Unable to schedule backups for this folder"));
            }
        }, "fluid-backup-folder").start();
    }
    private void restorePreview(JSONObject archive, Backup.Options options, View currentPage, Runnable back) {
        List<String> summary = Backup.summary(archive, options);
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || root != currentPage) return;
            render("backupReview");
            backupBack = back;
            heading("Review backup", "Cancel", back);
            BackupForms.review(root, prefs, summary, () -> new Thread(() -> {
                try {
                    int count = Backup.restore(this, archive, options);
                    runOnUiThread(() -> { back.run(); toast(count > 0 ? "Restored · " + count + " new texts" : "Backup restored"); });
                } catch (Exception error) {
                    runOnUiThread(() -> { back.run(); toast("Restore could not finish"); });
                }
            }, "fluid-restore").start());
        });
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == RECORDING_FOLDER) {
            if (result == RESULT_OK && data != null && data.getData() != null) {
                // Keep access to the folder after restarts, so recordings can be saved there later.
                getContentResolver().takePersistableUriPermission(data.getData(),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                prefs.edit().putString(pickingVideoFolder ? "recordings.video" : "recordings.audio",
                    CallRecordings.TREE + data.getData()).apply();
            }
            recordingSettings();
            return;
        }
        if (request == INSTALL_SOURCE) {
            if (pendingInstaller != null && getPackageManager().canRequestPackageInstalls()) installUpdate();
            else {
                if (pendingInstaller != null) pendingInstaller.delete();
                pendingInstaller = null;
                updateStatus("Installation permission was not granted.");
            }
        } else if (request == DISGUISE_PICTURE) {
            if (result != RESULT_OK && pendingShortcutName != null) {
                pinShortcut(pendingShortcutName, android.graphics.drawable.Icon.createWithResource(this, Disguises.icon(this, Disguises.current(prefs))));
            } else if (result == RESULT_OK && data != null && data.getData() != null && pendingShortcutName != null) {
                String name = pendingShortcutName;
                var picked = data.getData();
                new Thread(() -> {
                    android.graphics.Bitmap picture = null;
                    try (var input = getContentResolver().openInputStream(picked)) {
                        var decoded = android.graphics.BitmapFactory.decodeStream(input);
                        if (decoded != null) {
                            int side = Math.min(decoded.getWidth(), decoded.getHeight());
                            var square = android.graphics.Bitmap.createBitmap(decoded, (decoded.getWidth() - side) / 2, (decoded.getHeight() - side) / 2, side, side);
                            picture = android.graphics.Bitmap.createScaledBitmap(square, 432, 432, true);
                        }
                    } catch (Exception ignored) {}
                    var finished = picture;
                    runOnUiThread(() -> { if (finished == null) toast("That picture couldn't be used"); else pinShortcut(name, android.graphics.drawable.Icon.createWithAdaptiveBitmap(finished)); });
                }, "fluid-disguise-picture").start();
            }
        } else if (request == CONTACT_PHOTO) {
            if (result == RESULT_OK && data != null && data.getData() != null && contactEditorState != null) {
                var state = contactEditorState;
                var picked = data.getData();
                new Thread(() -> {
                    byte[] bytes = contactPhoto(picked);
                    runOnUiThread(() -> { if (bytes != null) state.setPhotoBytes(bytes); else toast("That picture couldn't be used"); });
                }, "fluid-contact-photo").start();
            }
        } else if (request == CONTACT_EDITOR) {
            contacts.invalidate();
            if (page.equals("contact") && refreshContact != null) refreshContact.run();
            else if (page.equals("contactEditor") && contactEditorBack != null) contactEditorBack.run();
        } else if (request == ROLE) {
            // The prompt below asks for notifications together with the phone number, so the inbox doesn't ask too.
            // Not from the setup guide: its own pages ask, and Android's prompt must still be unused for them.
            if (hasRole() && !page.equals("setup")
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                prefs.edit().putBoolean(NOTIFICATIONS_ASKED, true).putBoolean("notificationsPrompted", true).apply();
            }
            if (hasRole()) {
                // Asking for the role is asking for texting: it turns on once FluidMessages is the default messages app.
                if (!TextingGate.textingOn(prefs)) TextingGate.turnOn(prefs);
                textingChanged();
            }
            Runnable back = textingBack;
            // From the setup guide: back to its step, which shows the new state and asks for the rest itself.
            if (page.equals("setup")) { onboarding(setupStep); if (!hasRole()) smsRoleBlocked(); return; }
            // From a switch that tried to turn texting on: back to it once that worked; otherwise the ask stays.
            if (page.equals("texting") && back != null) { if (hasRole()) back.run(); }
            else inbox();
            if (!hasRole()) smsRoleBlocked();
            if (hasRole()) {
                // Your own number lets group MMS replies join the group you're in instead of a new one.
                var missing = new ArrayList<String>();
                for (String permission : new String[]{Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_PHONE_NUMBERS}) {
                    if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) missing.add(permission);
                }
                if (!missing.isEmpty()) requestPermissions(missing.toArray(new String[0]), 14);
            }
        } else if (request == SCHEDULE_BACKUP) {
            if (result == RESULT_OK && data != null && data.getData() != null && backupOptions != null && pendingFolder != null) {
                saveFolderSchedule(data, pendingFolder, backupOptions, password, backupMinutes, backupWifi);
            }
            pendingFolder = null;
            backupOptions = null;
            password = "";
        } else if (request == EXPORT || request == IMPORT) {
            if (result == RESULT_OK && data != null && data.getData() != null && backupOptions != null) {
                backupResult(data.getData(), request == EXPORT, backupOptions, password, pendingFileTarget);
            }
            pendingFileTarget = null;
            backupOptions = null;
            password = "";
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (request == CALL_PERMISSION && pendingCall != null) {
            String number = pendingCall;
            pendingCall = null;
            if (checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) placeCall(number);
            else dialContact(number);
            return;
        }
        // Choosing a SIM (chooseSim): opens the choice once allowed; without it, texts keep using the default SIM.
        if (request == 13) {
            if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) { if (page.equals("chat")) chooseSim(); }
            else toast("Without phone access, FluidMessages can’t list your SIMs, so texts use your default SIM");
            return;
        }
        if (request == CALL_LOG_PERMISSION) { if (page.equals("phone")) phone(); return; }
        if (request == CAMERA_PERMISSION) {
            if (!page.equals("pairScan")) return;
            boolean allowed = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
            // Asked again after "Don't allow": Android doesn't show the question, so this says where to allow it.
            pairScan(scanBack, scanPaired, allowed ? null : shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
                ? "Without the camera, FluidMessages can’t read the code. Tap Allow camera to try again, or type the address and link code instead."
                : "The camera is off for FluidMessages. To scan, allow it in Android Settings → Apps → FluidMessages → Permissions. Or type the address and link code instead.");
            return;
        }
        if (request == NOTIFICATION_PERMISSION) { if (page.equals("sounds")) soundsSettings(); return; }
        if (request == PICKER_CONTACT_PERMISSION) {
            contacts.invalidate();
            watchContacts();
            if (page.equals("recipients")) loadRecipients();
            else if (page.equals("contact") && refreshContact != null) refreshContact.run();
        }
        if (request == CONTACT_SAVE_PERMISSION) {
            Runnable later = contactSaveLater;
            contactSaveLater = null;
            contacts.invalidate();
            watchContacts();
            if (ContactWriter.allowed(this) && later != null) later.run();
            else if (contactSaveDraft != null) contactsAppFallback(contactSaveDraft, contactSaveId, contactEditorBack == null ? this::phone : contactEditorBack);
            else if (page.equals("webContacts")) toast("Without that, save each one from its contact page with your Contacts app");
            return;
        }
        if (request == CONTACT_PERMISSION && contactToEdit != null) {
            String number = contactToEdit;
            contactToEdit = null;
            if (page.equals("contact")) openContactEditor(number);
        }
    }

    private void companion() { companion(this::settings); }

    private void companion(Runnable back) { companion(back, false); }

    private void companion(Runnable back, boolean setup) {
        // Once linked: every computer and server, as a summary and a full list (LinkedComputers).
        if (!setup && CloudBackup.paired(this)) { linkedHome(back); return; }
        render("companion");
        backupBack = back;
        heading("FluidMessages Web", "Done", back);
        boolean connected = CloudBackup.paired(this);
        if (!connected && !setup) {
            SettingsPages.mount(root, prefs, List.of(new SettingsSection("Not set up", List.of(
                action("Add a computer", "Finds FluidMessages Web on this Wi-Fi, or scan its QR code or type its pairing code",
                    () -> findComputer(() -> companion(back), () -> {
                        new Thread(() -> { try { SyncMergeRun.run(getApplicationContext(), true); } catch (Exception ignored) {} }, "fluid-merge").start();
                        if (prefs.getBoolean("syncSms", false)) sync(true);
                        back.run();
                        toast("Connected to FluidMessages Web");
                    })),
                action("Set up step by step", "Start FluidMessages Web on a computer, then connect this phone",
                    () -> syncGuide(0, () -> companion(back))),
                action("Scan QR code", "FluidMessages Web shows it when you connect your phone",
                    () -> startPairScan(() -> companion(back), () -> {
                        new Thread(() -> { try { SyncMergeRun.run(getApplicationContext(), true); } catch (Exception ignored) {} }, "fluid-merge").start();
                        if (prefs.getBoolean("syncSms", false)) sync(true);
                        back.run();
                        toast("Connected to FluidMessages Web");
                    })),
                action("Enter address and link code", "If you already have a link code", () -> companion(back, true))))));
            return;
        }
        // The pinned certificate stopped matching (CompanionTls): said plainly, at the top, with the way to fix it.
        if (prefs.getBoolean(CompanionTls.CHANGED, false)) {
            TextView changed = text(CompanionTls.CHANGED_MESSAGE, 16, uiColors().ink());
            changed.setPadding(dp(14), dp(12), dp(14), dp(12));
            changed.setBackground(shape(uiColors().raised(), 14));
            item(root, changed);
        }
        Runnable connectedNow = () -> {
            new Thread(() -> { try { SyncMergeRun.run(getApplicationContext(), true); } catch (Exception ignored) {} }, "fluid-merge").start();
            if (prefs.getBoolean("syncSms", false)) sync(true);
            back.run();
            toast("Connected to FluidMessages Web");
        };
        item(root, button("Add a computer", true, () -> findComputer(() -> companion(back, setup), connectedNow)));
        item(root, button("Scan QR code", false, () -> startPairScan(() -> companion(back, setup), connectedNow)));
        item(root, text("In FluidMessages Web, open Settings → Phone and other devices → Connect your phone, then scan its QR code, or enter the address it shows and the link code here. "
            + "Linking turns on cloud backups. Browser messaging also syncs the newest 2,000 texts and sends texts you write on the web.", 16, uiColors().muted()));
        EditText url = field("https://messages.example.net");
        url.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        url.setText(prefs.getString("server", ""));
        item(root, url);
        // An http:// address still saves; this says what that means, right under the address, while you type.
        TextView plainWarning = text(CompanionAddress.PLAIN_WARNING, 15, uiColors().ink());
        plainWarning.setVisibility(CompanionAddress.plain(url.getText().toString()) ? View.VISIBLE : View.GONE);
        item(root, plainWarning);
        url.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable value) {
                plainWarning.setVisibility(CompanionAddress.plain(value.toString()) ? View.VISIBLE : View.GONE);
            }
        });
        EditText token = field("Link code");
        token.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        token.setText(Privacy.token(prefs));
        item(root, token);
        // Optional: with it, this phone trusts only FluidMessages Web's own certificate (CompanionTls).
        EditText pin = field("Certificate fingerprint (optional)");
        pin.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        String savedPin = prefs.getString(CompanionTls.PIN, "");
        pin.setText(savedPin.isEmpty() ? "" : CompanionPairing.shown(savedPin));
        item(root, pin);
        item(root, text(CompanionPairing.FINGERPRINT_HELP, 14, uiColors().muted()));
        CheckBox syncMessages = option(root, "Enable browser messaging",
            prefs.getBoolean("syncSms", CloudBackup.paired(this)));
        syncMessages.setMinHeight(dp(48));
        item(root, button("Save connection", true, () -> {
            String problem = saveCompanion(url.getText().toString(), token.getText().toString(), syncMessages.isChecked(), pin.getText().toString());
            if (problem != null) { toast(problem); return; }
            // Settings combine with the web's now, with browser messaging on or off (the guide's test does the same).
            new Thread(() -> { try { SyncMergeRun.run(getApplicationContext(), true); } catch (Exception ignored) {} }, "fluid-merge").start();
            if (syncMessages.isChecked()) sync(true);
            back.run();
            toast("FluidMessages Web connection saved");
        }));
        item(root, button("Set up step by step", false, () -> syncGuide(0, () -> companion(back, true))));
        int differences = SyncPending.count(prefs);
        if (connected && differences > 0) item(root, button("Choose what to keep (" + differences + (differences == 1 ? " difference)" : " differences)"),
            true, () -> syncConflicts(() -> companion(back), () -> companion(back))));
        if (connected) item(root, button("Disconnect phone", false, () -> {
            // Differences waiting for a choice go; the pair id stays, so reconnecting to the same FluidMessages Web
            // merges against what both last agreed on (a different or erased one has a new pair id and combines).
            prefs.edit().remove("server").remove("token").remove(CompanionTls.PIN).remove(CompanionTls.CHANGED).remove("merge.pending").apply();
            WebContacts.forget(prefs);
            // Keeps the background job only if disappearing timers or phone-direct accounts still need it.
            SyncJob.reschedule(this);
            back.run();
        }));
    }

    /**
     * Checks and saves the FluidMessages Web address and pairing token, for the settings form and the step-by-step
     * guide. Returns what to fix, or null once it's saved.
     */
    private String saveCompanion(String address, String pairingToken, boolean messaging, String fingerprint) {
        if (messaging && !hasRole()) return "To text from a browser, make FluidMessages your texting app first. Or turn browser messaging off to link for backups only.";
        var checked = CompanionAddress.check(address);
        String token = pairingToken.trim();
        if (checked == null || token.length() < 32) {
            return "Enter the address FluidMessages Web shows (like https://messages.example.net or http://192.168.1.20:8080) and the link code from its Settings";
        }
        String typedPin = fingerprint == null ? "" : fingerprint.trim();
        String pin = typedPin.isEmpty() ? "" : CompanionPairing.normalize(typedPin);
        if (pin == null) return "That certificate fingerprint isn’t right. It’s 64 letters and numbers, shown under the link code in FluidMessages Web. Or leave it empty.";
        if (!pin.isEmpty() && checked.getPlain()) return "A certificate fingerprint works only with an https:// address. Use the https:// address FluidMessages Web shows, or leave the fingerprint empty.";
        // Keeps the scheme you typed: https://, or http:// for testing at home (the form shows a warning for it).
        // The fingerprint sits next to the address, the same way; a new pairing clears a changed-certificate notice.
        // Adding another computer or server keeps the first one where it is (Companions).
        if (addingCompanion && CloudBackup.paired(this)) {
            addingCompanion = false;
            String added = Companions.add(prefs, checked.getOrigin(), token, pin, messaging);
            if (added == null) { sync(false); WebWait.ensure(this); }
            return added;
        }
        var editor = prefs.edit().putString("server", checked.getOrigin())
            .putString("token", Privacy.seal(prefs, token))
            .putBoolean("syncSms", messaging).remove(CompanionTls.CHANGED);
        if (pin.isEmpty()) editor.remove(CompanionTls.PIN); else editor.putString(CompanionTls.PIN, pin);
        editor.apply();
        // A new pairing starts with no other addresses; the QR code or the Wi-Fi adds them (pairFromCode, FindComputerScreen).
        Companions.setAlternates(prefs, checked.getOrigin(), java.util.List.of());
        SyncJob.reschedule(this);
        WebWait.ensure(this);
        return null;
    }

    /** Asks the saved FluidMessages Web for its backup list, which needs the token, then sends the first sync. */
    private void testCompanion(java.util.function.Consumer<String> done) {
        new Thread(() -> {
            String problem = null;
            try { CloudBackup.targets(this); }
            catch (Exception error) { problem = CompanionTls.changed(error) || prefs.getBoolean(CompanionTls.CHANGED, false) ? CompanionTls.CHANGED_MESSAGE : "Couldn't reach FluidMessages Web. Check the address and the link code, and that this phone can reach that computer (for an address like http://192.168.1.20:8080, the same Wi-Fi)."; }
            // Combines this phone's settings with the web's now, so the guide can go straight to any differences.
            if (problem == null) try { SyncMergeRun.run(getApplicationContext(), true); } catch (Exception ignored) {}
            String result = problem;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (result == null) sync(false);
                done.accept(result);
            });
        }, "fluid-test-web").start();
    }

    private int syncStep;
    private Runnable syncBack;
    private boolean addingCompanion;
    private Runnable linkedBack, linkedOut;

    /** Settings → FluidMessages Web with one or many computers and servers (mockups/linked-devices). */
    private void linkedHome(Runnable back) {
        linkedOut = back;
        linkedBack = back;
        addingCompanion = false;
        render("linked");
        heading("FluidMessages Web", "Done", back);
        LinkedComputers.mountHome(root, prefs, SyncPending.count(prefs), linkedActions());
    }

    private void linkedList() {
        linkedBack = () -> linkedHome(linkedOut);
        addingCompanion = false;
        render("linked");
        heading("Computers and servers", "Back", linkedBack);
        LinkedComputers.mountList(root, prefs, linkedActions());
    }

    private void linkedDetail(String id) {
        linkedBack = this::linkedList;
        render("linked");
        heading(LinkedComputers.title(prefs, id), "Back", linkedBack);
        LinkedComputers.mountDetail(root, prefs, id, linkedActions());
    }

    private void linkedAdd() {
        linkedBack = () -> { addingCompanion = false; linkedHome(linkedOut); };
        render("linked");
        heading("Enter an address", "Back", linkedBack);
        LinkedComputers.mountAdd(root, prefs, linkedActions());
    }

    private LinkedComputers.Actions linkedActions() {
        Runnable added = () -> { addingCompanion = false; toast("Added. Syncing to it now"); linkedList(); };
        return new LinkedComputers.Actions() {
            @Override public void list() { linkedList(); }
            @Override public void detail(String id) { linkedDetail(id); }
            // Add a computer: looks on this Wi-Fi right away, with Scan, Type a pairing code, and Enter an address below.
            @Override public void add() { addingCompanion = true; findComputer(() -> linkedHome(linkedOut), added, () -> linkedAdd()); }
            @Override public void findOnWifi() { addingCompanion = true; findComputer(() -> linkedAdd(), added, () -> linkedAdd()); }
            @Override public void scanCode() { addingCompanion = true; startPairScan(() -> linkedAdd(), added); }
            @Override public String addByAddress(String origin, String token, String pin) {
                var checked = CompanionAddress.check(origin);
                if (checked == null || token.trim().length() < 32) return "Enter the address FluidMessages Web shows and the link code from its Settings";
                String typed = pin.trim();
                String normalized = typed.isEmpty() ? "" : CompanionPairing.normalize(typed);
                if (normalized == null) return "That certificate fingerprint isn’t right. Leave it empty, or copy all 64 letters and numbers";
                int answer = CompanionTls.probe(checked.getOrigin(), normalized.isEmpty() ? null : normalized, token.trim());
                if (answer == 401 || answer == 403) return "It didn’t accept that link code";
                if (answer == CompanionTls.WRONG_CERTIFICATE) return "Its certificate doesn’t match that fingerprint";
                if (answer != 200) return "Couldn’t reach it. Check the address, and that this phone can reach that computer";
                String problem = Companions.add(prefs, checked.getOrigin(), token.trim(), normalized, prefs.getBoolean("syncSms", true));
                if (problem == null) runOnUiThread(() -> { SyncJob.reschedule(MainActivity.this); sync(false); WebWait.ensure(MainActivity.this); });
                return problem;
            }
            @Override public void editFirst() { companion(() -> linkedHome(linkedOut), true); }
            @Override public void differences() { syncConflicts(() -> linkedHome(linkedOut), () -> linkedHome(linkedOut)); }
            @Override public void removed(boolean nothingLeft) {
                DirectProtocols.restart(MainActivity.this);
                if (nothingLeft) companion(linkedOut); else linkedList();
            }
            @Override public void syncNow() { sync(true); }
        };
    }

    /** Connecting this phone to FluidMessages Web, one full page per step, like the setup guide. */
    private void syncGuide(int step, Runnable back) {
        syncStep = step;
        syncBack = back;
        render("syncGuide");
        SyncGuideScreen.mount(root, prefs, step, () -> syncGuide(step + 1, back),
            () -> { if (step > 0) syncGuide(step - 1, back); else back.run(); }, back, this::recolorWindow,
            () -> openWebsite(ReleaseUpdates.REPOSITORY + "/blob/main/docs/self-hosting.md#https-and-connecting-your-phone"), hasRole(), this::saveCompanion, this::testCompanion,
            () -> syncConflicts(() -> syncGuide(5, back), () -> syncGuide(step, back)),
            // Scanning from "Enter it here": once saved, straight on to the connection test.
            () -> startPairScan(() -> syncGuide(step, back), () -> syncGuide(step + 1, back)),
            () -> findComputer(() -> syncGuide(step, back), () -> syncGuide(step + 1, back)));
    }

    private Runnable findBack;

    /**
     * Add a computer, a full page (FindComputerScreen): FluidMessages Web on this Wi-Fi, connected once you click
     * Connect on the computer. Saved like a scanned code: the address that answered, the token, and the fingerprint.
     */
    private void findComputer(Runnable back, Runnable paired) {
        findComputer(back, paired, () -> companion(back, true));
    }

    /** [address]: Enter an address, the typed address and link code form for this flow. */
    private void findComputer(Runnable back, Runnable paired, Runnable address) {
        findBack = back;
        render("findComputer");
        boolean messaging = prefs.getBoolean("syncSms", hasRole()) && hasRole();
        FindComputerScreen.mount(root, prefs, this::recolorWindow, back,
            () -> startPairScan(back, paired), address,
            (origin, token, fingerprint) -> page.equals("findComputer") ? saveCompanion(origin, token, messaging, fingerprint) : "Closed",
            paired);
    }

    private static final int CAMERA_PERMISSION = 61;
    private Runnable scanBack, scanPaired;

    /** Scan QR code: asks for the camera only now, the first time, then opens the scanner page. */
    private void startPairScan(Runnable back, Runnable paired) {
        boolean allowed = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        pairScan(back, paired, null);
        if (!allowed) requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA_PERMISSION);
    }

    /** The scanner, a full page (PairScanScreen). [problem]: why the camera isn't on, shown inline. */
    private void pairScan(Runnable back, Runnable paired, String problem) {
        scanBack = back;
        scanPaired = paired;
        render("pairScan");
        boolean allowed = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        PairScanScreen.mount(root, prefs, this, this::recolorWindow, allowed, problem,
            () -> requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA_PERMISSION), back, back,
            (payload, done) -> pairFromCode(payload, paired, done));
    }

    /**
     * Tries a scanned code's addresses in order (this computer's own, trusted by the fingerprint, then any other
     * https:// address) and saves the first that answers, with its fingerprint. [done] gets what went wrong, if all fail.
     */
    private void pairFromCode(CompanionPairing.Payload payload, Runnable paired, java.util.function.Consumer<String> done) {
        boolean messaging = prefs.getBoolean("syncSms", hasRole()) && hasRole();
        String phone = LanPairing.phoneName(android.os.Build.MANUFACTURER, android.os.Build.MODEL);
        new Thread(() -> {
            CompanionPairing.Attempt found = null;
            String token = payload.getToken(), ticketProblem = null;
            boolean refused = false, wrongCertificate = false, waiting = false;
            for (var attempt : CompanionPairing.attempts(payload)) {
                if (payload.getTicket() != null) {
                    // Connect a phone's always-shown code: its ticket, traded for this phone's own token, once.
                    var redeemed = LanPairing.redeem(attempt.getOrigin(), attempt.getFingerprint(), payload.getTicket(), phone);
                    if (redeemed.getToken() != null) { found = attempt; token = redeemed.getToken(); break; }
                    if (redeemed.getProblem() != null) { ticketProblem = redeemed.getProblem(); if (redeemed.getReached()) break; }
                    continue;
                }
                int answer = CompanionTls.probe(attempt.getOrigin(), attempt.getFingerprint(), payload.getToken());
                if (answer == 200) { found = attempt; break; }
                if (answer == 401 || answer == 403) refused = true;
                else if (answer == 429) waiting = true;
                else if (answer == CompanionTls.WRONG_CERTIFICATE) wrongCertificate = true;
            }
            var chosen = found;
            String saveToken = token;
            String problem = chosen != null ? null
                : ticketProblem != null ? ticketProblem
                : waiting ? "FluidMessages Web asked this phone to wait after too many tries. Wait a minute, then tap Try again."
                : refused ? "FluidMessages Web didn’t accept this link code. Make a new pairing token there, then scan the new code."
                : wrongCertificate ? "The certificate didn’t match the code. Make a new pairing token in FluidMessages Web, then scan the new code."
                : payload.getPinned().stream().anyMatch(CompanionReach::onion)
                    ? "Couldn’t reach FluidMessages Web at the addresses in the code, through Tor either. Check this phone’s internet connection, then tap Try again."
                    : "Couldn’t reach FluidMessages Web at the addresses in the code. Check that this phone is on the same Wi-Fi as that computer. Away from home, turn on Reach this computer from anywhere on the computer, then scan again.";
            runOnUiThread(() -> {
                if (isDestroyed() || !page.equals("pairScan")) return;
                if (chosen == null) { done.accept(problem); return; }
                String saved = saveCompanion(chosen.getOrigin(), saveToken, messaging,
                    chosen.getFingerprint() == null ? "" : chosen.getFingerprint());
                if (saved != null) { done.accept(saved); return; }
                // The code's other addresses (home ones, and the .onion name) stay as ways to reach it (CompanionReach).
                if (chosen.getFingerprint() != null) Companions.setAlternates(prefs, chosen.getOrigin(), payload.getPinned());
                done.accept(null);
                paired.run();
            });
        }, "fluid-pair-scan").start();
    }

    private Runnable conflictsBack;

    /** Differences between this phone and FluidMessages Web, to settle here or in the browser (SyncConflictScreen). */
    private void syncConflicts(Runnable done, Runnable back) {
        conflictsBack = back;
        render("syncConflicts");
        SyncConflictScreen.mount(root, prefs, this::recolorWindow, this::threadTitle,
            (id, choices, finished) -> new Thread(() -> {
                String problem = SyncMergeRun.resolve(getApplicationContext(), id, choices);
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    if (problem == null) {
                        invalidateRows();
                        toast("Saved on this phone and FluidMessages Web");
                    }
                    finished.accept(problem);
                });
            }, "fluid-merge-resolve").start(), done, back);
    }

    /** Reloads everything from the start: texts, contacts, internet accounts, and FluidMessages Web. */
    private void resync() {
        toast("Resyncing…");
        invalidateRows();
        InboxSnapshot.clear(this);
        if (contacts.allowed()) contacts.invalidate();
        new Thread(() -> {
            try { DirectProtocols.restart(getApplicationContext()); } catch (Exception ignored) {}
            try { DirectProtocols.poll(getApplicationContext()); } catch (Exception ignored) {}
            runOnUiThread(() -> {
                invalidateRows();
                if (CloudBackup.paired(this)) sync(true);
                if (inboxShowing()) fillInbox();
            });
        }, "fluid-resync").start();
    }

    private void sync(boolean report) {
        boolean carrierSync = prefs.getBoolean("syncSms", true) && texts();
        if (syncing || !CloudBackup.paired(this) || (!carrierSync && !GatewayClient.wanted(prefs))) return;
        syncing = true;
        new Thread(() -> {
            try {
                boolean before = GatewayClient.hasRoutes(prefs);
                boolean updated = GatewayClient.refresh(this, prefs);
                if (updated) invalidateRows();
                if (updated) runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    if (page.equals("inbox") && !before && GatewayClient.hasRoutes(prefs)) inbox();
                    else if (inboxShowing()) fillInbox();
                    else if (page.equals("chat")) fillChat();
                });
                SyncJob.sync(getApplicationContext());
                if (report) runOnUiThread(() -> toast("FluidMessages Web synced"));
            } catch (Exception error) {
                if (report) runOnUiThread(() -> toast(CompanionTls.changed(error) ? CompanionTls.CHANGED_MESSAGE
                    : "Could not sync. Check the address and the link code, and that this phone can reach FluidMessages Web."));
            } finally {
                runOnUiThread(() -> syncing = false);
            }
        }, "fluid-sync-now").start();
    }
    private void toast(String message) { Toast.makeText(this, message == null ? "Operation failed" : message, Toast.LENGTH_LONG).show(); }
}
