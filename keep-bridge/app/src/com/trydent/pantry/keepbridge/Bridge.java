package com.trydent.pantry.keepbridge;

import android.accounts.Account;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Answers Pantry's requests inside Keep. A request is a broadcast with:
 *   from   PendingIntent made by Pantry, sent back when the list changes later
 *   reply  ResultReceiver for the answer
 *   title  title of the note to use
 *   add    String[] lines to add; check / uncheck  String[] ids of lines to tick or untick
 *   fetch  true to have Keep sync with Google as well
 *   note   the note used so far, if any: preferred when several have this title, and edits are refused if it is gone
 * Android tells who sent it (see {@link #sender}); only Pantry gets an answer.
 * The answer always holds the list as it is after the edits.
 */
final class Bridge {
    static final String ACTION = "com.trydent.pantry.keep.REQUEST", ACTION_NOTHING = "com.trydent.pantry.keep.NOTHING";
    private static final String PANTRY = "com.trydent.pantry", KEEP = "com.google.android.keep";
    static final int VERSION = 1;

    interface Log { void log(String message, Throwable t); }

    private final Log log;
    private final ClassLoader keepClasses;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private KeepEditor editor;
    private volatile PendingIntent listener;
    private String lastSent = "";
    private String title = "", note = "";
    private boolean watching;

    Bridge(ClassLoader keepClasses, Log log) {
        this.keepClasses = keepClasses;
        this.log = log;
    }

    /** On Keep's main thread, in place of the widget's own onReceive. */
    void onRequest(BroadcastReceiver receiver, Context context, Intent intent) {
        PendingIntent from = intent.getParcelableExtra("from");
        ResultReceiver reply = intent.getParcelableExtra("reply");
        String sender = sender(receiver, from);
        if (from == null || reply == null || !PANTRY.equals(sender)) {
            log.log("refused a request from " + sender, null);
            return;
        }
        Context app = context.getApplicationContext();
        String[] add = intent.getStringArrayExtra("add"), check = intent.getStringArrayExtra("check"), uncheck = intent.getStringArrayExtra("uncheck");
        boolean edits = length(add) + length(check) + length(uncheck) > 0;
        Exception editorError = null;
        if (edits && editor == null) {
            try {
                editor = new KeepEditor(app, keepClasses);
            } catch (Exception e) {
                editorError = e;
                log.log("this version of Keep can't be edited", e);
            }
        }
        listener = from;
        watch(app);
        Exception noEditor = editorError;
        BroadcastReceiver.PendingResult pending = receiver.goAsync();
        worker.execute(() -> {
            Bundle out = new Bundle();
            out.putInt("version", VERSION);
            try {
                title = String.valueOf(intent.getStringExtra("title"));
                note = intent.getStringExtra("note");
                KeepNotes.Note n = KeepNotes.find(app, title, note);
                String error = null;
                if (n != null && edits) {
                    if (!n.uuid.equals(note)) error = "note_changed";
                    else if (!n.content.isChecklist()) error = "not_a_list";
                    else if (noEditor != null || editor == null) error = "unsupported_keep";
                    else {
                        edit(n, add, check, uncheck);
                        n = settled(app, add, check, uncheck);
                    }
                }
                if (n != null && intent.getBooleanExtra("fetch", false)) requestSync(n);
                describe(out, n);
                if (error != null) out.putString("error", error);
            } catch (ChangeLog.FormatException e) {
                log.log("Keep's note format is not known", e);
                out.putString("error", "unsupported_keep");
            } catch (Throwable e) {
                log.log("request failed", e);
                out.putString("error", "failed");
            }
            reply.send(0, out);
            pending.finish();
        });
    }

    /**
     * The app that sent the request, as verified by Android, or null. Keep can't see Pantry, so newer versions of
     * Android hide the maker of the PendingIntent from it: Pantry shares its identity with the broadcast instead.
     * Older ones can't do that. Call before goAsync().
     */
    private static String sender(BroadcastReceiver receiver, PendingIntent from) {
        if (Build.VERSION.SDK_INT >= 34) return receiver.getSentFromPackage();
        return from == null ? null : from.getCreatorPackage();
    }

    private void edit(KeepNotes.Note n, String[] add, String[] check, String[] uncheck) throws Exception {
        Set<String> on = set(check), off = set(uncheck);
        for (ChangeLog.Item it : new ArrayList<>(n.content.items())) {
            if (it.checked ? off.contains(it.id) : on.contains(it.id)) editor.toggle(n, it.id);
        }
        List<String> lines = new ArrayList<>();
        if (add != null) for (String s : add) {
            String t = s.replace('\n', ' ').trim();
            if (!t.isEmpty()) lines.add(t);
        }
        if (!lines.isEmpty()) editor.add(n, lines);
    }

    /** Keep writes edits to its database a moment later: wait until they show, up to a few seconds. */
    private KeepNotes.Note settled(Context app, String[] add, String[] check, String[] uncheck) throws Exception {
        Set<String> on = set(check), off = set(uncheck);
        KeepNotes.Note n = null;
        for (int i = 0; i < 20; i++) {
            Thread.sleep(200);
            n = KeepNotes.find(app, title, note);
            if (n == null) return null;
            Set<String> open = new HashSet<>();
            boolean done = true;
            for (ChangeLog.Item it : n.content.items()) {
                if (!it.checked) open.add(it.text.toString().trim());
                if (it.checked ? off.contains(it.id) : on.contains(it.id)) done = false;
            }
            if (add != null) for (String s : add) if (!s.trim().isEmpty() && !open.contains(s.replace('\n', ' ').trim())) done = false;
            if (done) return n;
        }
        return n;
    }

    private void describe(Bundle out, KeepNotes.Note n) {
        out.putBoolean("found", n != null);
        if (n == null) return;
        note = n.uuid;
        int size = n.content.items().size(), i = 0;
        String[] ids = new String[size], texts = new String[size];
        boolean[] checked = new boolean[size];
        for (ChangeLog.Item it : n.content.items()) {
            ids[i] = it.id;
            texts[i] = it.text.toString();
            checked[i++] = it.checked;
        }
        out.putString("note", n.uuid);
        out.putString("title", n.title);
        out.putString("account", n.account);
        out.putBoolean("checklist", n.content.isChecklist());
        out.putStringArray("ids", ids);
        out.putStringArray("texts", texts);
        out.putBooleanArray("checked", checked);
        lastSent = fingerprint(n);
    }

    /**
     * Asks Keep to sync with Google now. Only when Pantry can't ask Android itself: these requests count against the
     * little background time Android gives Keep.
     */
    private static void requestSync(KeepNotes.Note n) {
        Bundle b = new Bundle();
        b.putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true);
        b.putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true);
        ContentResolver.requestSync(new Account(n.account, "com.google"), KEEP, b);
    }

    /** While Keep is running, tells Pantry when the list changed. */
    private void watch(Context app) {
        if (watching) return;
        watching = true;
        Runnable look = () -> worker.execute(() -> {
            try {
                KeepNotes.Note n = KeepNotes.find(app, title, note);
                String now = n == null ? "" : fingerprint(n);
                PendingIntent l = listener;
                if (l == null || now.equals(lastSent)) return;
                lastSent = now;
                l.send();
            } catch (PendingIntent.CanceledException e) {
                listener = null;
            } catch (Throwable e) {
                log.log("could not check the list", e);
            }
        });
        app.getContentResolver().registerContentObserver(Uri.parse("content://" + KEEP), true, new ContentObserver(main) {
            @Override public void onChange(boolean self) {
                main.removeCallbacks(look);
                main.postDelayed(look, 1500);
            }
        });
    }

    private static String fingerprint(KeepNotes.Note n) {
        StringBuilder b = new StringBuilder(n.uuid);
        for (ChangeLog.Item it : n.content.items()) b.append('\n').append(it.id).append(it.checked).append(it.text);
        return b.toString();
    }

    private static int length(String[] a) { return a == null ? 0 : a.length; }

    private static Set<String> set(String[] a) { return a == null ? new HashSet<>() : new HashSet<>(java.util.Arrays.asList(a)); }
}
