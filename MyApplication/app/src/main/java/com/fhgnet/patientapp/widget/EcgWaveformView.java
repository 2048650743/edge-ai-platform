package com.fhgnet.patientapp.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * ECG 波形显示视图 — 支持完整信号横向滚动
 */
public class EcgWaveformView extends View {

    private static final int MAX_VISIBLE_POINTS = 250;
    private static final float PX_PER_SAMPLE = 4f;

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    private final List<Float> points = new ArrayList<>();
    private boolean recording = false;
    private int waveColor = Color.parseColor("#ef4444");

    public EcgWaveformView(Context context) {
        super(context);
        init();
    }

    public EcgWaveformView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public EcgWaveformView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        bgPaint.setColor(Color.parseColor("#fafafa"));
        bgPaint.setStyle(Paint.Style.FILL);

        gridPaint.setColor(Color.parseColor("#f3f4f6"));
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(1f);

        wavePaint.setColor(waveColor);
        wavePaint.setStyle(Paint.Style.STROKE);
        wavePaint.setStrokeWidth(3f);
        wavePaint.setStrokeJoin(Paint.Join.ROUND);
        wavePaint.setStrokeCap(Paint.Cap.ROUND);

        for (int i = 0; i < MAX_VISIBLE_POINTS; i++) points.add(0f);
    }

    public void setRecording(boolean recording) {
        this.recording = recording;
        if (!recording) {
            wavePaint.setColor(Color.parseColor("#e5e7eb"));
        } else {
            wavePaint.setColor(waveColor);
        }
        invalidate();
    }

    public void pushPoint(float value) {
        points.add(value);
        while (points.size() > MAX_VISIBLE_POINTS) points.remove(0);
        invalidate();
    }

    /** 设置完整信号数据（用于回放历史波形） */
    public void setSignal(double[] signal, int sampleRate) {
        points.clear();
        if (signal == null || signal.length == 0) {
            requestLayout();
            invalidate();
            return;
        }
        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        for (double v : signal) {
            if (Double.isFinite(v)) {
                if (v < min) min = v;
                if (v > max) max = v;
            }
        }
        double range = Math.max(max - min, 1e-6);
        for (double v : signal) {
            double val = Double.isFinite(v) ? v : min;
            float normalized = (float) (((val - min) / range) * 2 - 1);
            points.add(normalized);
        }
        requestLayout();
        invalidate();
    }

    public void reset() {
        for (int i = 0; i < points.size(); i++) points.set(i, 0f);
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int heightMode = MeasureSpec.getMode(heightMeasureSpec);
        int heightSize = MeasureSpec.getSize(heightMeasureSpec);
        int height;
        if (heightMode == MeasureSpec.EXACTLY) {
            height = heightSize;
        } else if (heightMode == MeasureSpec.AT_MOST) {
            height = Math.min(180, heightSize);
        } else {
            height = 180;
        }

        int dataWidth = (int) (points.size() * PX_PER_SAMPLE);
        int minWidth = MeasureSpec.getSize(widthMeasureSpec);
        int desiredWidth = Math.max(minWidth, dataWidth + 16);
        setMeasuredDimension(desiredWidth, height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();

        canvas.drawRect(0, 0, w, h, bgPaint);

        float cellSize = h / 4f;
        for (float x = 0; x <= w; x += cellSize) {
            canvas.drawLine(x, 0, x, h, gridPaint);
        }
        for (float y = 0; y <= h; y += cellSize) {
            canvas.drawLine(0, y, w, y, gridPaint);
        }

        if (points.isEmpty()) return;
        path.reset();
        float stepX = (float) w / Math.max(1, points.size() - 1);
        float centerY = h / 2f;
        float scale = (h / 2f) * 0.9f;

        for (int i = 0; i < points.size(); i++) {
            float x = i * stepX;
            float y = centerY - points.get(i) * scale;
            if (i == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        canvas.drawPath(path, wavePaint);
    }
}
