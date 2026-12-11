package com.notifbox.app;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

/** Yakalanan bildirimleri (SQLite) ve ayarları (SharedPreferences) tutar. */
public class Store extends SQLiteOpenHelper {
    private static Store inst;

    public static synchronized Store get(Context c) {
        if (inst == null) inst = new Store(c.getApplicationContext());
        return inst;
    }

    private final SharedPreferences prefs;

    private Store(Context c) {
        super(c, "nb.db", null, 2);
        prefs = c.getSharedPreferences("nb", Context.MODE_PRIVATE);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE n (id INTEGER PRIMARY KEY AUTOINCREMENT, p TEXT, who TEXT, txt TEXT, ts INTEGER, conv TEXT)");
        db.execSQL("CREATE INDEX n_p ON n (p)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int o, int n) {
        if (o < 2) db.execSQL("ALTER TABLE n ADD COLUMN conv TEXT");
    }

    public synchronized Set<String> apps() {
        return new HashSet<String>(prefs.getStringSet("apps", new HashSet<String>()));
    }

    public synchronized void setApp(String p, boolean on) {
        Set<String> s = apps();
        if (on) s.add(p);
        else s.remove(p);
        prefs.edit().putStringSet("apps", s).apply();
    }

    public boolean hide() {
        return prefs.getBoolean("hide", true);
    }

    public void setHide(boolean b) {
        prefs.edit().putBoolean("hide", b).apply();
    }

    public synchronized Set<String> pins() {
        return new HashSet<String>(prefs.getStringSet("pins", new HashSet<String>()));
    }

    public synchronized void setPin(String key, boolean on) {
        Set<String> s = pins();
        if (on) s.add(key);
        else s.remove(key);
        prefs.edit().putStringSet("pins", s).apply();
    }

    public boolean keep() {
        return prefs.getBoolean("keep", true);
    }

    public void setKeep(boolean b) {
        prefs.edit().putBoolean("keep", b).apply();
    }

    public boolean group() {
        return prefs.getBoolean("group", true);
    }

    public void setGroup(boolean b) {
        prefs.edit().putBoolean("group", b).apply();
    }

    public long lastTs() {
        return prefs.getLong("last", 0);
    }

    public int theme() {
        return prefs.getInt("theme", 0);
    }

    public void setTheme(int i) {
        prefs.edit().putInt("theme", i).apply();
    }

    /** Aynı bildirimin art arda gelen kopyasını eklemez. */
    public synchronized long add(String p, String who, String conv, String txt, long ts) {
        SQLiteDatabase db = getWritableDatabase();
        Cursor c = db.rawQuery("SELECT who, txt, ts FROM n WHERE p = ? ORDER BY id DESC LIMIT 1", new String[]{p});
        try {
            if (c.moveToFirst()) {
                if (who.equals(c.getString(0)) && txt.equals(c.getString(1)) && ts - c.getLong(2) < 3000) {
                    return -1;
                }
            }
        } finally {
            c.close();
        }
        ContentValues v = new ContentValues();
        v.put("p", p);
        v.put("who", who);
        v.put("txt", txt);
        v.put("conv", conv);
        v.put("ts", ts);
        long id = db.insert("n", null, v);
        if (ts > lastTs()) prefs.edit().putLong("last", ts).apply();
        db.execSQL("DELETE FROM n WHERE id < (SELECT MAX(id) FROM n) - 2000");
        return id;
    }

    public synchronized JSONArray items() {
        JSONArray out = new JSONArray();
        Cursor c = getReadableDatabase().rawQuery("SELECT id, p, who, txt, ts, conv FROM n ORDER BY id DESC LIMIT 1000", null);
        try {
            while (c.moveToNext()) {
                JSONObject o = new JSONObject();
                try {
                    o.put("id", c.getLong(0));
                    o.put("p", c.getString(1));
                    o.put("who", c.getString(2));
                    o.put("txt", c.getString(3));
                    o.put("ts", c.getLong(4));
                    if (c.getString(5) != null) o.put("conv", c.getString(5));
                } catch (Exception e) {
                }
                out.put(o);
            }
        } finally {
            c.close();
        }
        return out;
    }

    /** "1,2,3" biçimindeki kimlikleri siler. */
    public synchronized void deleteIds(String csv) {
        if (csv == null || !csv.matches("[0-9,]+")) return;
        getWritableDatabase().execSQL("DELETE FROM n WHERE id IN (" + csv + ")");
    }

    public synchronized void clear(String p) {
        SQLiteDatabase db = getWritableDatabase();
        if (p == null || p.isEmpty()) db.delete("n", null, null);
        else db.delete("n", "p = ?", new String[]{p});
    }
}
