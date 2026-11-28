package kr.house.medicinemap;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

final class FloorMapView extends View {
    interface Listener {
        void onPin(MedicineStore.Place place);
        void onPoint(float x, float y);
    }

    private final Bitmap bitmap;
    private final Paint paint = new Paint(3);
    private final ScaleGestureDetector scaleDetector;
    private final List<MedicineStore.Place> places = new ArrayList<>();
    private Listener listener;
    private float zoom = 1f;
    private float offsetX;
    private float offsetY;
    private float downX;
    private float downY;
    private float previousX;
    private float previousY;
    private boolean dragging;
    private boolean placing;

    FloorMapView(Context context) {
        super(context);
        bitmap = BitmapFactory.decodeResource(getResources(), R.drawable.house_map);
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                float oldZoom = zoom;
                zoom = Math.max(1f, Math.min(4f, zoom * detector.getScaleFactor()));
                float ratio = zoom / oldZoom;
                offsetX = detector.getFocusX() - (detector.getFocusX() - offsetX) * ratio;
                offsetY = detector.getFocusY() - (detector.getFocusY() - offsetY) * ratio;
                clampOffset();
                invalidate();
                return true;
            }
        });
        setContentDescription("집 지도. 두 손가락으로 확대할 수 있습니다.");
    }

    void setListener(Listener value) { listener = value; }
    void setPlacing(boolean value) { placing = value; invalidate(); }
    void setPlaces(List<MedicineStore.Place> value) {
        places.clear();
        places.addAll(value);
        invalidate();
    }

    private RectF imageRect() {
        float base = Math.min(getWidth() / (float) bitmap.getWidth(), getHeight() / (float) bitmap.getHeight());
        float width = bitmap.getWidth() * base * zoom;
        float height = bitmap.getHeight() * base * zoom;
        return new RectF((getWidth() - width) / 2 + offsetX, (getHeight() - height) / 2 + offsetY,
                (getWidth() + width) / 2 + offsetX, (getHeight() + height) / 2 + offsetY);
    }

    private void clampOffset() {
        float base = Math.min(getWidth() / (float) bitmap.getWidth(), getHeight() / (float) bitmap.getHeight());
        float width = bitmap.getWidth() * base * zoom;
        float height = bitmap.getHeight() * base * zoom;
        offsetX = Math.max(-(Math.max(0, width - getWidth()) / 2), Math.min(Math.max(0, width - getWidth()) / 2, offsetX));
        offsetY = Math.max(-(Math.max(0, height - getHeight()) / 2), Math.min(Math.max(0, height - getHeight()) / 2, offsetY));
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.drawColor(Color.rgb(250, 246, 238));
        RectF rect = imageRect();
        canvas.drawBitmap(bitmap, null, rect, paint);
        float density = getResources().getDisplayMetrics().density;
        for (MedicineStore.Place place : places) {
            float x = rect.left + place.x * rect.width();
            float y = rect.top + place.y * rect.height();
            paint.setColor(Color.rgb(231, 101, 48));
            canvas.drawCircle(x, y, 17 * density, paint);
            paint.setColor(Color.WHITE);
            paint.setStrokeWidth(3 * density);
            canvas.drawLine(x - 7, y, x + 7, y, paint);
            canvas.drawLine(x, y - 7, x, y + 7, paint);
            if (place.medicineCount > 1) {
                float bx = x + 15 * density;
                float by = y - 15 * density;
                paint.setColor(Color.rgb(37, 65, 52));
                canvas.drawCircle(bx, by, 10 * density, paint);
                paint.setColor(Color.WHITE);
                paint.setStrokeWidth(0);
                paint.setTextSize(11 * density);
                paint.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(Integer.toString(place.medicineCount), bx, by + 4 * density, paint);
                paint.setTextAlign(Paint.Align.LEFT);
            }
        }
        if (placing) {
            paint.setColor(Color.rgb(37, 65, 52));
            paint.setTextSize(16 * getResources().getDisplayMetrics().scaledDensity);
            canvas.drawText("약을 둘 위치를 지도에서 누르세요", 18, 35, paint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        if (event.getPointerCount() > 1) return true;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = previousX = event.getX();
                downY = previousY = event.getY();
                dragging = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = event.getX() - previousX;
                float dy = event.getY() - previousY;
                if (Math.hypot(event.getX() - downX, event.getY() - downY) > 12) dragging = true;
                if (dragging) {
                    offsetX += dx;
                    offsetY += dy;
                    clampOffset();
                    invalidate();
                }
                previousX = event.getX();
                previousY = event.getY();
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragging && listener != null) {
                    RectF rect = imageRect();
                    float x = (event.getX() - rect.left) / rect.width();
                    float y = (event.getY() - rect.top) / rect.height();
                    if (x >= 0 && x <= 1 && y >= 0 && y <= 1) {
                        if (placing) listener.onPoint(x, y);
                        else {
                            MedicineStore.Place nearest = null;
                            float distance = Float.MAX_VALUE;
                            for (MedicineStore.Place place : places) {
                                float px = rect.left + place.x * rect.width();
                                float py = rect.top + place.y * rect.height();
                                float d = (float) Math.hypot(px - event.getX(), py - event.getY());
                                if (d < distance) { nearest = place; distance = d; }
                            }
                            if (nearest != null && distance < 28 * getResources().getDisplayMetrics().density) listener.onPin(nearest);
                        }
                    }
                }
                performClick();
                return true;
        }
        return true;
    }

    @Override public boolean performClick() { super.performClick(); return true; }
}
