package kr.house.medicinemap;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.animation.Animation;
import android.view.animation.TranslateAnimation;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class MainActivity extends Activity {
    private static final int PICK_PHOTO = 1;
    private static final int EXPORT_BACKUP = 2;
    private static final int IMPORT_BACKUP = 3;
    private static final String[] ROOMS = {"거실", "부엌", "안방", "1번 방", "2번 방", "3번 방", "화장실", "현관"};
    private MedicineStore store;
    private FloorMapView map;
    private LinearLayout results;
    private EditText search;
    private Button photoButton;
    private String pendingPhoto = "";
    private MedicineStore.Place repositioning;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new MedicineStore(this);
        getWindow().setStatusBarColor(0xfff8f4eb);
        getWindow().setNavigationBarColor(0xfff8f4eb);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        buildScreen();
        refresh();
    }

    private int dp(float amount) { return (int) (amount * getResources().getDisplayMetrics().density + 0.5f); }

    private TextView text(String value, int size) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextColor(0xff263c33);
        view.setTextSize(size);
        return view;
    }

    private Button button(String label, View.OnClickListener action) {
        Button button = new Button(this);
        button.setText(label);
        button.setOnClickListener(action);
        return button;
    }

    private void buildScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(8), dp(14), dp(10));
        root.setBackgroundColor(0xfff8f4eb);
        setContentView(root);

        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("약 지도", 25);
        title.setTypeface(null, 1);
        heading.addView(title, new LinearLayout.LayoutParams(0, dp(52), 1));
        heading.addView(button("백업", v -> backupMenu()));
        root.addView(heading);

        search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("약 이름 검색");
        root.addView(search, new LinearLayout.LayoutParams(-1, dp(52)));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { refreshResults(); }
            public void afterTextChanged(Editable s) { }
        });

        map = new FloorMapView(this);
        map.setListener(new FloorMapView.Listener() {
            @Override public void onPin(MedicineStore.Place place) { showLocation(place); }
            @Override public void onPoint(float x, float y) {
                map.setPlacing(false);
                if (repositioning != null) {
                    repositioning.x = x;
                    repositioning.y = y;
                    store.savePlace(repositioning);
                    MedicineStore.Place moved = repositioning;
                    repositioning = null;
                    refresh();
                    Toast.makeText(MainActivity.this, "장소 위치를 옮겼어요", Toast.LENGTH_SHORT).show();
                    showLocation(moved);
                } else {
                    MedicineStore.Place place = new MedicineStore.Place();
                    place.room = "거실";
                    place.x = x;
                    place.y = y;
                    placeAndMedicineForm(place);
                }
            }
        });
        root.addView(map, new LinearLayout.LayoutParams(-1, 0, 1));

        TextView hint = text("지도를 두 손가락으로 확대하고 끌어서 이동하세요", 13);
        hint.setGravity(Gravity.CENTER);
        root.addView(hint);
        root.addView(button("＋ 약 추가", v -> addMedicineChooser()), new LinearLayout.LayoutParams(-1, dp(56)));

        ScrollView scroll = new ScrollView(this);
        results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(results);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, dp(130)));
    }

    /** 약 추가: 기존 장소를 먼저 고르게 하고, 없을 때만 새 장소를 지도에서 찍는다. */
    private void addMedicineChooser() {
        List<MedicineStore.Place> places = store.places();
        if (places.isEmpty()) {
            startNewPlace();
            return;
        }
        String[] labels = new String[places.size() + 1];
        for (int i = 0; i < places.size(); i++) {
            MedicineStore.Place p = places.get(i);
            labels[i] = p.room + " · " + p.spot + "  (약 " + p.medicineCount + "개)";
        }
        labels[places.size()] = "＋ 새 장소 만들기 · 지도에서 위치 선택";
        new AlertDialog.Builder(this).setTitle("어느 장소에 약을 넣을까요?")
                .setItems(labels, (dialog, which) -> {
                    if (which == places.size()) startNewPlace();
                    else medicineForm(new MedicineStore.Medicine(), places.get(which));
                }).show();
    }

    private void startNewPlace() {
        repositioning = null;
        map.setPlacing(true);
        Toast.makeText(this, "약을 둔 자리를 지도에서 누르세요", Toast.LENGTH_SHORT).show();
    }

    private void refresh() {
        // 약이 없는 장소는 핀을 그리지 않는다.
        List<MedicineStore.Place> visible = new ArrayList<>();
        for (MedicineStore.Place p : store.places()) if (p.medicineCount > 0) visible.add(p);
        map.setPlaces(visible);
        refreshResults();
    }

    private Map<Long, MedicineStore.Place> placeMap() {
        Map<Long, MedicineStore.Place> byId = new HashMap<>();
        for (MedicineStore.Place p : store.places()) byId.put(p.id, p);
        return byId;
    }

    private void refreshResults() {
        if (results == null || search == null) return;
        results.removeAllViews();
        String query = search.getText().toString().trim().toLowerCase();
        Map<Long, MedicineStore.Place> byId = placeMap();
        List<MedicineStore.Medicine> matches = new ArrayList<>();
        for (MedicineStore.Medicine m : store.medicines()) {
            if (m.name.toLowerCase().contains(query)) matches.add(m);
        }
        if (matches.isEmpty()) {
            TextView empty = text(query.isEmpty() ? "아직 등록된 약이 없어요. ＋ 약 추가를 눌러주세요." : "검색 결과가 없어요.", 15);
            empty.setPadding(dp(4), dp(18), 0, 0);
            results.addView(empty);
            return;
        }
        for (MedicineStore.Medicine m : matches) {
            MedicineStore.Place p = byId.get(m.placeId);
            String where = p == null ? "" : "   ·   " + p.room + " " + p.spot;
            Button item = button(m.name + where, v -> { if (p != null) showLocation(p); });
            item.setAllCaps(false);
            results.addView(item, new LinearLayout.LayoutParams(-1, dp(48)));
        }
    }

    private EditText input(String hint, String value) {
        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setHint(hint);
        field.setText(value);
        return field;
    }

    private Spinner roomSpinner(String selected) {
        Spinner room = new Spinner(this);
        room.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, ROOMS));
        for (int i = 0; i < ROOMS.length; i++) if (ROOMS[i].equals(selected)) room.setSelection(i);
        return room;
    }

    private Button photoPickerButton() {
        photoButton = button(pendingPhoto.isEmpty() ? "가구 정면 사진 선택" : "가구 정면 사진 변경", v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.setType("image/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(intent, PICK_PHOTO);
        });
        return photoButton;
    }

    /** 새 장소 + 첫 약을 한 번에 등록한다. 사진·좌표·화살표는 장소가 소유한다. */
    private void placeAndMedicineForm(MedicineStore.Place place) {
        pendingPhoto = place.photo;
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(8), dp(20), 0);
        EditText name = input("약 이름", "");
        body.addView(name);
        Spinner room = roomSpinner(place.room);
        body.addView(room);
        EditText spot = input("정확한 자리 · 예: TV장 왼쪽 두 번째 서랍", place.spot);
        body.addView(spot);
        EditText expiry = input("사용기한 · 예: 2027-12", "");
        body.addView(expiry);
        EditText note = input("메모 · 선택 사항", "");
        body.addView(note);
        body.addView(photoPickerButton());
        ScrollView scroll = new ScrollView(this);
        scroll.addView(body);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("새 장소에 약 등록")
                .setView(scroll)
                .setNegativeButton("취소", null)
                .setPositiveButton("저장", null).create();
        dialog.setOnShowListener(v -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(save -> {
            String value = name.getText().toString().trim();
            String position = spot.getText().toString().trim();
            if (value.isEmpty()) { name.setError("약 이름을 입력하세요"); return; }
            if (position.isEmpty()) { spot.setError("찾을 수 있도록 정확한 자리를 적어주세요"); return; }
            place.room = room.getSelectedItem().toString();
            place.spot = position;
            place.photo = pendingPhoto;
            MedicineStore.Medicine medicine = new MedicineStore.Medicine();
            medicine.name = value;
            medicine.expiry = expiry.getText().toString().trim();
            medicine.note = note.getText().toString().trim();
            try {
                medicine.placeId = store.savePlace(place);
                store.saveMedicine(medicine);
                refresh();
                dialog.dismiss();
                Toast.makeText(this, "저장 완료", Toast.LENGTH_SHORT).show();
            } catch (Exception error) { Toast.makeText(this, "저장 실패. 다시 시도하세요.", Toast.LENGTH_LONG).show(); }
        }));
        dialog.show();
    }

    /** 기존 장소에 약 추가, 또는 약 정보 수정. */
    private void medicineForm(MedicineStore.Medicine medicine, MedicineStore.Place place) {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(8), dp(20), 0);
        body.addView(text(place.room + " · " + place.spot, 15));
        EditText name = input("약 이름", medicine.name);
        body.addView(name);
        EditText expiry = input("사용기한 · 예: 2027-12", medicine.expiry);
        body.addView(expiry);
        EditText note = input("메모 · 선택 사항", medicine.note);
        body.addView(note);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(body);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(medicine.id == 0 ? "약 추가" : "약 정보 수정")
                .setView(scroll)
                .setNegativeButton("취소", null)
                .setPositiveButton("저장", null).create();
        dialog.setOnShowListener(v -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(save -> {
            String value = name.getText().toString().trim();
            if (value.isEmpty()) { name.setError("약 이름을 입력하세요"); return; }
            medicine.name = value;
            medicine.expiry = expiry.getText().toString().trim();
            medicine.note = note.getText().toString().trim();
            medicine.placeId = place.id;
            try {
                store.saveMedicine(medicine);
                refresh();
                dialog.dismiss();
                Toast.makeText(this, "저장 완료", Toast.LENGTH_SHORT).show();
            } catch (Exception error) { Toast.makeText(this, "저장 실패. 다시 시도하세요.", Toast.LENGTH_LONG).show(); }
        }));
        dialog.show();
    }

    /** 장소 정보(방·자리·정면 사진) 수정. 화살표는 이 장소의 모든 약에 함께 적용된다. */
    private void placeForm(MedicineStore.Place place) {
        pendingPhoto = place.photo;
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(8), dp(20), 0);
        Spinner room = roomSpinner(place.room);
        body.addView(room);
        EditText spot = input("정확한 자리 · 예: TV장 왼쪽 두 번째 서랍", place.spot);
        body.addView(spot);
        body.addView(photoPickerButton());
        ScrollView scroll = new ScrollView(this);
        scroll.addView(body);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("장소 정보 수정")
                .setView(scroll)
                .setNegativeButton("취소", null)
                .setPositiveButton("저장", null).create();
        dialog.setOnShowListener(v -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(save -> {
            String position = spot.getText().toString().trim();
            if (position.isEmpty()) { spot.setError("찾을 수 있도록 정확한 자리를 적어주세요"); return; }
            place.room = room.getSelectedItem().toString();
            place.spot = position;
            place.photo = pendingPhoto;
            try {
                store.savePlace(place);
                refresh();
                dialog.dismiss();
                Toast.makeText(this, "저장 완료", Toast.LENGTH_SHORT).show();
            } catch (Exception error) { Toast.makeText(this, "저장 실패. 다시 시도하세요.", Toast.LENGTH_LONG).show(); }
        }));
        dialog.show();
    }

    private void showLocation(MedicineStore.Place selected) {
        MedicineStore.Place place = store.place(selected.id);
        if (place == null) { refresh(); return; }
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(18), dp(8), dp(18), 0);
        FrameLayout picture = new FrameLayout(this);
        picture.setBackgroundColor(0xffe9dcc8);
        if (!place.photo.isEmpty()) {
            try {
                ImageView photo = new ImageView(this);
                photo.setImageBitmap(BitmapFactory.decodeFile(new File(getFilesDir(), place.photo).getAbsolutePath()));
                photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
                picture.addView(photo, new FrameLayout.LayoutParams(-1, -1));
            } catch (Exception ignored) { }
        }
        TextView arrow = text("▼", 38);
        arrow.setTextColor(0xffdf632e);
        FrameLayout.LayoutParams arrowPosition = new FrameLayout.LayoutParams(dp(58), dp(58), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        arrowPosition.topMargin = dp(22);
        picture.addView(arrow, arrowPosition);
        picture.post(() -> positionArrow(picture, arrow, place));
        picture.setOnTouchListener((view, event) -> {
            if (event.getAction() == android.view.MotionEvent.ACTION_UP && !place.photo.isEmpty()) {
                place.arrowX = Math.max(0.1f, Math.min(0.9f, event.getX() / picture.getWidth()));
                place.arrowY = Math.max(0.1f, Math.min(0.85f, event.getY() / picture.getHeight()));
                store.savePlace(place);
                positionArrow(picture, arrow, place);
                Toast.makeText(this, "화살표 위치 저장 완료 · 이 장소의 모든 약에 적용돼요", Toast.LENGTH_SHORT).show();
                return true;
            }
            return true;
        });
        TranslateAnimation bounce = new TranslateAnimation(0, 0, 0, dp(15));
        bounce.setDuration(650);
        bounce.setRepeatCount(Animation.INFINITE);
        bounce.setRepeatMode(Animation.REVERSE);
        arrow.startAnimation(bounce);
        body.addView(picture, new LinearLayout.LayoutParams(-1, dp(170)));
        TextView position = text(place.room + "  ·  " + place.spot, 18);
        position.setPadding(0, dp(12), 0, dp(8));
        body.addView(position);
        if (place.photo.isEmpty()) body.addView(text("정면 사진을 등록하면 이곳에 표시돼요.", 13));
        else body.addView(text("사진에서 약이 있는 곳을 누르면 화살표가 이동해요.", 13));
        for (MedicineStore.Medicine medicine : store.medicinesInPlace(place.id)) {
            body.addView(button(medicine.name + "   정보 보기", v -> showMedicine(medicine)));
        }
        body.addView(button("＋ 이 장소에 약 추가", v -> medicineForm(new MedicineStore.Medicine(), place)));
        body.addView(button("장소 정보 수정", v -> placeForm(place)));
        AlertDialog[] holder = new AlertDialog[1];
        body.addView(button("핀 위치 변경 · 지도에서 다시 찍기", v -> {
            if (holder[0] != null) holder[0].dismiss();
            repositioning = place;
            map.setPlacing(true);
            Toast.makeText(this, "이 장소의 새 위치를 지도에서 누르세요", Toast.LENGTH_SHORT).show();
        }));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("보관 위치").setView(body).setPositiveButton("닫기", null).create();
        holder[0] = dialog;
        dialog.setOnDismissListener(v -> arrow.clearAnimation());
        dialog.show();
    }

    private void positionArrow(FrameLayout picture, TextView arrow, MedicineStore.Place place) {
        FrameLayout.LayoutParams position = (FrameLayout.LayoutParams) arrow.getLayoutParams();
        position.gravity = Gravity.TOP | Gravity.LEFT;
        position.leftMargin = (int) (picture.getWidth() * place.arrowX) - dp(22);
        position.topMargin = (int) (picture.getHeight() * place.arrowY) - dp(16);
        arrow.setLayoutParams(position);
    }

    private void showMedicine(MedicineStore.Medicine medicine) {
        MedicineStore.Place place = store.place(medicine.placeId);
        String where = place == null ? "" : place.room + " · " + place.spot;
        String detail = where
                + (medicine.expiry.isEmpty() ? "" : "\n사용기한  " + medicine.expiry)
                + (medicine.note.isEmpty() ? "" : "\n메모  " + medicine.note);
        new AlertDialog.Builder(this).setTitle(medicine.name).setMessage(detail)
                .setNeutralButton("삭제", (d, w) -> new AlertDialog.Builder(this)
                        .setMessage(medicine.name + " 기록을 삭제할까요?")
                        .setNegativeButton("취소", null)
                        .setPositiveButton("삭제", (confirm, which) -> {
                            long oldPlaceId = medicine.placeId;
                            store.deleteMedicine(medicine.id);
                            boolean removed = store.deletePlaceIfEmpty(oldPlaceId);
                            refresh();
                            Toast.makeText(this, removed ? "삭제 완료 · 약이 없어진 장소 핀도 함께 지웠어요" : "삭제 완료", Toast.LENGTH_SHORT).show();
                        }).show())
                .setNegativeButton("다른 장소로 이동", (d, w) -> moveMedicine(medicine))
                .setPositiveButton("정보 수정", (d, w) -> { if (place != null) medicineForm(medicine, place); }).show();
    }

    /** 약 이동은 지도를 다시 찍지 않고 장소 목록에서 고른다. */
    private void moveMedicine(MedicineStore.Medicine medicine) {
        List<MedicineStore.Place> places = new ArrayList<>();
        for (MedicineStore.Place p : store.places()) if (p.id != medicine.placeId) places.add(p);
        if (places.isEmpty()) {
            Toast.makeText(this, "옮길 다른 장소가 없어요. 먼저 새 장소를 만들어주세요.", Toast.LENGTH_LONG).show();
            return;
        }
        String[] labels = new String[places.size()];
        for (int i = 0; i < places.size(); i++) labels[i] = places.get(i).room + " · " + places.get(i).spot;
        new AlertDialog.Builder(this).setTitle("어느 장소로 옮길까요?")
                .setItems(labels, (dialog, which) -> {
                    long oldPlaceId = medicine.placeId;
                    medicine.placeId = places.get(which).id;
                    store.saveMedicine(medicine);
                    boolean removed = store.deletePlaceIfEmpty(oldPlaceId);
                    refresh();
                    Toast.makeText(this, removed ? "이동 완료 · 비게 된 옛 장소 핀은 지웠어요" : "이동 완료", Toast.LENGTH_SHORT).show();
                }).show();
    }

    private void backupMenu() {
        new AlertDialog.Builder(this).setTitle("기록 백업")
                .setItems(new String[]{"백업 파일 내보내기", "백업 파일 가져오기"}, (dialog, choice) -> {
                    Intent intent;
                    if (choice == 0) {
                        intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                        intent.setType("application/json");
                        intent.putExtra(Intent.EXTRA_TITLE, "약지도-백업.json");
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        startActivityForResult(intent, EXPORT_BACKUP);
                    } else {
                        intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        intent.setType("application/json");
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        startActivityForResult(intent, IMPORT_BACKUP);
                    }
                }).show();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            if (request == PICK_PHOTO) {
                File directory = new File(getFilesDir(), "photos");
                if (!directory.exists() && !directory.mkdirs()) throw new Exception("사진 저장 폴더 오류");
                String path = "photos/" + UUID.randomUUID() + ".jpg";
                try (InputStream input = getContentResolver().openInputStream(uri);
                     OutputStream output = new FileOutputStream(new File(getFilesDir(), path))) {
                    copyLimited(input, output, 12 * 1024 * 1024);
                }
                pendingPhoto = path;
                if (photoButton != null) photoButton.setText("정면 사진 선택됨");
            } else if (request == EXPORT_BACKUP) {
                JSONObject backup = store.exportJson();
                JSONArray places = backup.getJSONArray("places");
                for (int i = 0; i < places.length(); i++) {
                    JSONObject item = places.getJSONObject(i);
                    String photo = item.optString("photo", "");
                    if (!photo.isEmpty()) {
                        item.put("photoData", Base64.encodeToString(Files.readAllBytes(new File(getFilesDir(), photo).toPath()), Base64.NO_WRAP));
                    }
                }
                try (OutputStream output = getContentResolver().openOutputStream(uri)) {
                    output.write(backup.toString().getBytes(StandardCharsets.UTF_8));
                }
                Toast.makeText(this, "백업 저장 완료", Toast.LENGTH_SHORT).show();
            } else if (request == IMPORT_BACKUP) {
                byte[] bytes;
                try (InputStream input = getContentResolver().openInputStream(uri); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                    copyLimited(input, output, 60 * 1024 * 1024);
                    bytes = output.toByteArray();
                }
                JSONObject backup = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
                int format = backup.getInt("format");
                if (format == 2) {
                    JSONArray items = backup.getJSONArray("medicines");
                    confirmImport("현재 기록을 백업 파일의 약 " + items.length() + "개 기록으로 바꿀까요?", () -> restoreFormat2(backup));
                } else if (format == 1) {
                    JSONArray items = backup.getJSONArray("medicines");
                    confirmImport("현재 기록을 구 백업 파일의 약 " + items.length() + "개 기록으로 바꿀까요?", () -> restoreFormat1(items));
                } else {
                    throw new Exception("지원하지 않는 백업 형식");
                }
            }
        } catch (Exception error) { Toast.makeText(this, "처리 실패: " + error.getMessage(), Toast.LENGTH_LONG).show(); }
    }

    private void confirmImport(String message, Runnable action) {
        new AlertDialog.Builder(this).setTitle("백업 가져오기")
                .setMessage(message)
                .setNegativeButton("취소", null)
                .setPositiveButton("가져오기", (d, w) -> action.run()).show();
    }

    private String writePhotoData(String base64) throws Exception {
        byte[] image = Base64.decode(base64, Base64.DEFAULT);
        if (image.length > 12 * 1024 * 1024) throw new Exception("사진 크기 초과");
        String path = "photos/" + UUID.randomUUID() + ".jpg";
        try (OutputStream output = new FileOutputStream(new File(getFilesDir(), path))) { output.write(image); }
        return path;
    }

    private void restoreFormat2(JSONObject backup) {
        try {
            File directory = new File(getFilesDir(), "photos");
            if (!directory.exists() && !directory.mkdirs()) throw new Exception("사진 폴더 오류");
            JSONArray places = backup.getJSONArray("places");
            for (int i = 0; i < places.length(); i++) {
                JSONObject item = places.getJSONObject(i);
                String data = item.optString("photoData", "");
                item.put("photo", data.isEmpty() ? "" : writePhotoData(data));
                item.remove("photoData");
            }
            store.replaceFormat2(places, backup.getJSONArray("medicines"));
            refresh();
            Toast.makeText(this, "복원 완료", Toast.LENGTH_SHORT).show();
        } catch (Exception error) { Toast.makeText(this, "복원 실패: " + error.getMessage(), Toast.LENGTH_LONG).show(); }
    }

    private void restoreFormat1(JSONArray items) {
        try {
            File directory = new File(getFilesDir(), "photos");
            if (!directory.exists() && !directory.mkdirs()) throw new Exception("사진 폴더 오류");
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.getJSONObject(i);
                String data = item.optString("photoData", "");
                item.put("photo", data.isEmpty() ? "" : writePhotoData(data));
                item.remove("photoData");
            }
            store.replaceFormat1(items);
            refresh();
            Toast.makeText(this, "복원 완료", Toast.LENGTH_SHORT).show();
        } catch (Exception error) { Toast.makeText(this, "복원 실패: " + error.getMessage(), Toast.LENGTH_LONG).show(); }
    }

    private static void copyLimited(InputStream input, OutputStream output, int limit) throws Exception {
        if (input == null || output == null) throw new Exception("파일을 열 수 없음");
        byte[] buffer = new byte[8192];
        int total = 0;
        int count;
        while ((count = input.read(buffer)) != -1) {
            total += count;
            if (total > limit) throw new Exception("파일 크기 초과");
            output.write(buffer, 0, count);
        }
    }
}
