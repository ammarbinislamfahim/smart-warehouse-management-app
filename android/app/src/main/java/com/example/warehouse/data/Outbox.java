package com.example.warehouse.data;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The queue of changes made on this phone that the central server has not
 * accepted yet.
 *
 * Every write the user makes is saved to the local database and also appended
 * here. When a connection comes back, the queue is replayed to the server in
 * the order it was created. Each entry carries its own opId, so if the phone
 * loses signal after the server applied an entry but before we read the reply,
 * sending it again is harmless.
 */
public final class Outbox {
    public record Entry(long rowId, String opId, String kind, String payloadJson, int attempts) {
    }

    private final WarehouseDbHelper helper;

    public Outbox(WarehouseDbHelper helper) {
        this.helper = helper;
    }

    /** Adds a change to the queue and returns its generated opId. */
    public String enqueue(String kind, JSONObject payload) {
        String opId = UUID.randomUUID().toString();
        ContentValues cv = new ContentValues();
        cv.put("op_id", opId);
        cv.put("kind", kind);
        cv.put("payload", payload == null ? "{}" : payload.toString());
        cv.put("created_at", System.currentTimeMillis());
        cv.put("attempts", 0);
        helper.getWritableDatabase().insert("outbox", null, cv);
        return opId;
    }

    /** Oldest first, because a later change may depend on an earlier one. */
    public List<Entry> pending(int limit) {
        var out = new ArrayList<Entry>();
        SQLiteDatabase db = helper.getReadableDatabase();
        try (Cursor c = db.rawQuery(
                "SELECT rowid, op_id, kind, payload, attempts FROM outbox ORDER BY created_at ASC, rowid ASC LIMIT ?",
                new String[]{String.valueOf(limit)})) {
            while (c.moveToNext()) {
                out.add(new Entry(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getInt(4)));
            }
        }
        return out;
    }

    public int count() {
        SQLiteDatabase db = helper.getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM outbox", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    public boolean isEmpty() {
        return count() == 0;
    }

    public void remove(String opId) {
        helper.getWritableDatabase().delete("outbox", "op_id = ?", new String[]{opId});
    }

    public void removeAll(List<String> opIds) {
        if (opIds == null || opIds.isEmpty()) {
            return;
        }
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            for (String opId : opIds) {
                db.delete("outbox", "op_id = ?", new String[]{opId});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public void recordAttempt(String opId) {
        helper.getWritableDatabase().execSQL(
                "UPDATE outbox SET attempts = attempts + 1 WHERE op_id = ?", new String[]{opId});
    }

    public void clear() {
        helper.getWritableDatabase().delete("outbox", null, null);
    }
}
