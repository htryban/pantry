package com.trydent.pantry.keepbridge;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;

/** Reads the grocery list note from Keep's own database, read-only. */
final class KeepNotes {
    static final class Note {
        long rowId, accountId;
        String uuid, title, account;
        boolean newItemsOnTop;
        ChangeLog content;
    }

    private KeepNotes() { }

    /**
     * The list with this title (any case) that isn't archived or in the trash, or null. If several share the
     * title: the one used before ([known]), else the most recently changed.
     */
    static Note find(Context ctx, String title, String known) throws Exception {
        File f = ctx.getDatabasePath("keep.db");
        if (!f.exists()) return null;
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(f.getPath(), null, SQLiteDatabase.OPEN_READONLY)) {
            Note n;
            try (Cursor c = db.rawQuery("SELECT t._id, t.account_id, t.uuid, t.title, t.is_new_list_item_from_top, a.name"
                    + " FROM tree_entity t JOIN account a ON a._id = t.account_id"
                    + " WHERE lower(trim(t.title)) = ? AND t.type = 1 AND t.is_trashed = 0 AND t.is_archived = 0 AND t.is_deleted = 0"
                    + " ORDER BY t.uuid = ? DESC, t.time_last_updated DESC LIMIT 1",
                    new String[]{title.trim().toLowerCase(java.util.Locale.ROOT), known == null ? "" : known})) {
                if (!c.moveToFirst()) return null;
                n = new Note();
                n.rowId = c.getLong(0);
                n.accountId = c.getLong(1);
                n.uuid = c.getString(2);
                n.title = c.getString(3);
                n.newItemsOnTop = c.getInt(4) != 0;
                n.account = c.getString(5);
            }
            n.content = content(db, n.rowId);
            return n;
        }
    }

    private static ChangeLog content(SQLiteDatabase db, long id) throws Exception {
        // The client snapshot also holds edits made on this phone that haven't been uploaded yet.
        long server = revision(db, "server_snapshots", id), client = revision(db, "client_snapshots", id);
        boolean useClient = client >= 0 && client >= server;
        long base = useClient ? client : server;
        ChangeLog log = new ChangeLog();
        if (base >= 0) {
            chunks(db, log, "SELECT snapshot_chunk_index, commands_chunk FROM " + (useClient ? "client" : "server")
                    + "_snapshot_chunks WHERE tree_entity_id = " + id + " ORDER BY snapshot_chunk_index, commands_chunk_index");
        }
        chunks(db, log, "SELECT revision, command_chunk FROM note_changes_chunks WHERE tree_entity_id = " + id
                + " AND revision > " + base + " ORDER BY revision, chunk_index");
        if (!useClient) {
            chunks(db, log, "SELECT request_id, commands_chunk FROM pending_queue_bundles_chunks WHERE tree_entity_id = " + id
                    + " ORDER BY request_id, chunk_index");
        }
        return log;
    }

    private static long revision(SQLiteDatabase db, String table, long id) {
        try (Cursor c = db.rawQuery("SELECT revision FROM " + table + " WHERE tree_entity_id = " + id, null)) {
            return c.moveToFirst() ? c.getLong(0) : -1;
        }
    }

    /** Rows of (group, piece): the pieces of one group are one JSON text cut into chunks. */
    private static void chunks(SQLiteDatabase db, ChangeLog log, String sql) throws Exception {
        try (Cursor c = db.rawQuery(sql, null)) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            long group = Long.MIN_VALUE;
            while (c.moveToNext()) {
                if (c.getLong(0) != group) {
                    log.apply(buf.toString(StandardCharsets.UTF_8.name()));
                    buf.reset();
                    group = c.getLong(0);
                }
                byte[] b = c.getType(1) == Cursor.FIELD_TYPE_STRING ? c.getString(1).getBytes(StandardCharsets.UTF_8) : c.getBlob(1);
                buf.write(b, 0, b.length);
            }
            log.apply(buf.toString(StandardCharsets.UTF_8.name()));
        }
    }
}
