package kr.house.medicinemap;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * DB v2: places (핀 1개 = 장소 1개) 와 medicines (장소에 매달린 약) 분리.
 * v1 (약 1개에 장소·사진·좌표 중복 저장) 에서 자동 마이그레이션한다.
 */
final class MedicineStore extends SQLiteOpenHelper {
    static final class Place {
        long id;
        String room = "";
        String spot = "";
        String photo = "";
        float x;
        float y;
        float arrowX = 0.5f;
        float arrowY = 0.2f;
        int medicineCount;
    }

    static final class Medicine {
        long id;
        long placeId;
        String name = "";
        String note = "";
        String expiry = "";
    }

    MedicineStore(Context context) {
        super(context, "medicine_map.db", null, 2);
        setWriteAheadLoggingEnabled(true);
    }

    private static final String CREATE_PLACES =
            "CREATE TABLE places (id INTEGER PRIMARY KEY AUTOINCREMENT, room TEXT NOT NULL, spot TEXT NOT NULL, " +
            "photo TEXT NOT NULL DEFAULT '', x REAL NOT NULL, y REAL NOT NULL, " +
            "arrow_x REAL NOT NULL DEFAULT 0.5, arrow_y REAL NOT NULL DEFAULT 0.2)";
    private static final String CREATE_MEDICINES =
            "CREATE TABLE medicines (id INTEGER PRIMARY KEY AUTOINCREMENT, place_id INTEGER NOT NULL REFERENCES places(id), " +
            "name TEXT NOT NULL, note TEXT NOT NULL DEFAULT '', expiry TEXT NOT NULL DEFAULT '')";

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL(CREATE_PLACES);
        db.execSQL(CREATE_MEDICINES);
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion >= 2) return;
        // v1: medicines 한 테이블에 room/spot/photo/x/y/arrow 가 약마다 들어 있음.
        // (room, spot) 이 같은 약들을 장소 1개로 묶고, 첫 약의 좌표·사진·화살표를 장소가 이어받는다.
        db.execSQL("CREATE TABLE places_new (id INTEGER PRIMARY KEY AUTOINCREMENT, room TEXT NOT NULL, spot TEXT NOT NULL, " +
                "photo TEXT NOT NULL DEFAULT '', x REAL NOT NULL, y REAL NOT NULL, " +
                "arrow_x REAL NOT NULL DEFAULT 0.5, arrow_y REAL NOT NULL DEFAULT 0.2)");
        db.execSQL("CREATE TABLE medicines_new (id INTEGER PRIMARY KEY AUTOINCREMENT, place_id INTEGER NOT NULL, " +
                "name TEXT NOT NULL, note TEXT NOT NULL DEFAULT '', expiry TEXT NOT NULL DEFAULT '')");
        Map<String, Long> placeIds = new LinkedHashMap<>();
        try (Cursor c = db.rawQuery("SELECT id,name,room,spot,note,expiry,photo,x,y,arrow_x,arrow_y FROM medicines ORDER BY id", null)) {
            while (c.moveToNext()) {
                String room = c.getString(2);
                String spot = c.getString(3);
                String key = room + "\u0000" + spot;
                Long placeId = placeIds.get(key);
                if (placeId == null) {
                    ContentValues pv = new ContentValues();
                    pv.put("room", room);
                    pv.put("spot", spot);
                    pv.put("photo", c.getString(6));
                    pv.put("x", c.getFloat(7));
                    pv.put("y", c.getFloat(8));
                    pv.put("arrow_x", c.getFloat(9));
                    pv.put("arrow_y", c.getFloat(10));
                    placeId = db.insertOrThrow("places_new", null, pv);
                    placeIds.put(key, placeId);
                }
                ContentValues mv = new ContentValues();
                mv.put("id", c.getLong(0));
                mv.put("place_id", placeId);
                mv.put("name", c.getString(1));
                mv.put("note", c.getString(4));
                mv.put("expiry", c.getString(5));
                db.insertOrThrow("medicines_new", null, mv);
            }
        }
        db.execSQL("DROP TABLE medicines");
        db.execSQL("ALTER TABLE places_new RENAME TO places");
        db.execSQL("ALTER TABLE medicines_new RENAME TO medicines");
    }

    // ---------- Places ----------

    List<Place> places() {
        List<Place> items = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT p.id,p.room,p.spot,p.photo,p.x,p.y,p.arrow_x,p.arrow_y,(SELECT COUNT(*) FROM medicines m WHERE m.place_id=p.id) " +
                "FROM places p ORDER BY p.room,p.spot", null)) {
            while (c.moveToNext()) items.add(readPlace(c));
        }
        return items;
    }

    Place place(long id) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT p.id,p.room,p.spot,p.photo,p.x,p.y,p.arrow_x,p.arrow_y,(SELECT COUNT(*) FROM medicines m WHERE m.place_id=p.id) " +
                "FROM places p WHERE p.id=?", new String[]{Long.toString(id)})) {
            return c.moveToFirst() ? readPlace(c) : null;
        }
    }

    private static Place readPlace(Cursor c) {
        Place p = new Place();
        p.id = c.getLong(0);
        p.room = c.getString(1);
        p.spot = c.getString(2);
        p.photo = c.getString(3);
        p.x = c.getFloat(4);
        p.y = c.getFloat(5);
        p.arrowX = c.getFloat(6);
        p.arrowY = c.getFloat(7);
        p.medicineCount = c.getInt(8);
        return p;
    }

    long savePlace(Place p) {
        ContentValues v = new ContentValues();
        if (p.id != 0) v.put("id", p.id);
        v.put("room", p.room);
        v.put("spot", p.spot);
        v.put("photo", p.photo);
        v.put("x", p.x);
        v.put("y", p.y);
        v.put("arrow_x", p.arrowX);
        v.put("arrow_y", p.arrowY);
        if (p.id == 0) return getWritableDatabase().insertOrThrow("places", null, v);
        getWritableDatabase().update("places", v, "id=?", new String[]{Long.toString(p.id)});
        return p.id;
    }

    /** 약이 하나라도 남아 있는 장소는 지우지 않는다. 지웠으면 true. */
    boolean deletePlaceIfEmpty(long id) {
        Place p = place(id);
        if (p == null || p.medicineCount > 0) return false;
        getWritableDatabase().delete("places", "id=?", new String[]{Long.toString(id)});
        return true;
    }

    // ---------- Medicines ----------

    List<Medicine> medicines() {
        List<Medicine> items = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,place_id,name,note,expiry FROM medicines ORDER BY name COLLATE NOCASE", null)) {
            while (c.moveToNext()) items.add(readMedicine(c));
        }
        return items;
    }

    List<Medicine> medicinesInPlace(long placeId) {
        List<Medicine> items = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,place_id,name,note,expiry FROM medicines WHERE place_id=? ORDER BY name COLLATE NOCASE",
                new String[]{Long.toString(placeId)})) {
            while (c.moveToNext()) items.add(readMedicine(c));
        }
        return items;
    }

    private static Medicine readMedicine(Cursor c) {
        Medicine m = new Medicine();
        m.id = c.getLong(0);
        m.placeId = c.getLong(1);
        m.name = c.getString(2);
        m.note = c.getString(3);
        m.expiry = c.getString(4);
        return m;
    }

    long saveMedicine(Medicine m) {
        ContentValues v = new ContentValues();
        if (m.id != 0) v.put("id", m.id);
        v.put("place_id", m.placeId);
        v.put("name", m.name);
        v.put("note", m.note);
        v.put("expiry", m.expiry);
        if (m.id == 0) return getWritableDatabase().insertOrThrow("medicines", null, v);
        getWritableDatabase().update("medicines", v, "id=?", new String[]{Long.toString(m.id)});
        return m.id;
    }

    void deleteMedicine(long id) {
        getWritableDatabase().delete("medicines", "id=?", new String[]{Long.toString(id)});
    }

    // ---------- Backup ----------

    /** format 2: 장소 배열 + 약 배열. 사진 데이터(Base64)는 MainActivity가 채운다. */
    JSONObject exportJson() throws Exception {
        JSONObject root = new JSONObject();
        root.put("format", 2);
        JSONArray places = new JSONArray();
        for (Place p : places()) {
            JSONObject j = new JSONObject();
            j.put("id", p.id);
            j.put("room", p.room);
            j.put("spot", p.spot);
            j.put("photo", p.photo);
            j.put("x", p.x);
            j.put("y", p.y);
            j.put("arrowX", p.arrowX);
            j.put("arrowY", p.arrowY);
            places.put(j);
        }
        root.put("places", places);
        JSONArray medicines = new JSONArray();
        for (Medicine m : medicines()) {
            JSONObject j = new JSONObject();
            j.put("id", m.id);
            j.put("placeId", m.placeId);
            j.put("name", m.name);
            j.put("note", m.note);
            j.put("expiry", m.expiry);
            medicines.put(j);
        }
        root.put("medicines", medicines);
        return root;
    }

    /** format 2 가져오기. photo 경로는 MainActivity가 복원한 값으로 이미 바꿔 넣은 상태여야 한다. */
    void replaceFormat2(JSONArray placesJson, JSONArray medicinesJson) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("medicines", null, null);
            db.delete("places", null, null);
            for (int i = 0; i < placesJson.length(); i++) {
                JSONObject j = placesJson.getJSONObject(i);
                double x = j.getDouble("x");
                double y = j.getDouble("y");
                if (x < 0 || x > 1 || y < 0 || y > 1) throw new IllegalArgumentException("잘못된 장소 기록");
                ContentValues v = new ContentValues();
                v.put("id", j.getLong("id"));
                v.put("room", j.getString("room"));
                v.put("spot", j.getString("spot"));
                v.put("photo", j.optString("photo", ""));
                v.put("x", x);
                v.put("y", y);
                v.put("arrow_x", j.optDouble("arrowX", 0.5));
                v.put("arrow_y", j.optDouble("arrowY", 0.2));
                db.insertOrThrow("places", null, v);
            }
            for (int i = 0; i < medicinesJson.length(); i++) {
                JSONObject j = medicinesJson.getJSONObject(i);
                String name = j.getString("name");
                if (name.trim().isEmpty()) throw new IllegalArgumentException("잘못된 약 기록");
                ContentValues v = new ContentValues();
                v.put("id", j.getLong("id"));
                v.put("place_id", j.getLong("placeId"));
                v.put("name", name);
                v.put("note", j.optString("note", ""));
                v.put("expiry", j.optString("expiry", ""));
                db.insertOrThrow("medicines", null, v);
            }
            db.setTransactionSuccessful();
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            db.endTransaction();
        }
    }

    /** format 1 (구 백업): 약마다 장소가 중복된 배열을 장소/약으로 묶어 넣는다. */
    void replaceFormat1(JSONArray items) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("medicines", null, null);
            db.delete("places", null, null);
            Map<String, Long> placeIds = new LinkedHashMap<>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject j = items.getJSONObject(i);
                String room = j.getString("room");
                String spot = j.getString("spot");
                String key = room + "\u0000" + spot;
                Long placeId = placeIds.get(key);
                if (placeId == null) {
                    ContentValues pv = new ContentValues();
                    pv.put("room", room);
                    pv.put("spot", spot);
                    pv.put("photo", j.optString("photo", ""));
                    pv.put("x", j.getDouble("x"));
                    pv.put("y", j.getDouble("y"));
                    pv.put("arrow_x", j.optDouble("arrowX", 0.5));
                    pv.put("arrow_y", j.optDouble("arrowY", 0.2));
                    placeId = db.insertOrThrow("places", null, pv);
                    placeIds.put(key, placeId);
                }
                String name = j.getString("name");
                if (name.trim().isEmpty()) throw new IllegalArgumentException("잘못된 약 기록");
                ContentValues mv = new ContentValues();
                mv.put("id", j.getLong("id"));
                mv.put("place_id", placeId);
                mv.put("name", name);
                mv.put("note", j.optString("note", ""));
                mv.put("expiry", j.optString("expiry", ""));
                db.insertOrThrow("medicines", null, mv);
            }
            db.setTransactionSuccessful();
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            db.endTransaction();
        }
    }
}
