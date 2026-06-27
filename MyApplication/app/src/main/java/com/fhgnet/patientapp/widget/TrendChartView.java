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
 * 趋势图自定义 View
 */
public class TrendChartView extends View {

    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pointPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private List<Integer> data = new ArrayList<>();
    private int minVal = 0;
    private int maxVal = 100;

    public TrendChartView(Context context) {
        super(context);
        init();
    }

    public TrendChartView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public TrendChartView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        linePaint.setColor(Color.parseColor("#ec4899"));
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(4f);
        linePaint.setStrokeJoin(Paint.Join.ROUND);

        fillPaint.setColor(Color.parseColor("#33ec4899"));
        fillPaint.setStyle(Paint.Style.FILL);

        pointPaint.setColor(Color.parseColor("#ec4899"));
        pointPaint.setStyle(Paint.Style.FILL);

        gridPaint.setColor(Color.parseColor("#F3F4F6"));
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(1f);

        textPaint.setColor(Color.parseColor("#9CA3AF"));
        textPaint.setTextSize(28f);
    }

    public void setData(List<Integer> data) {
        this.data = data != null ? data : new ArrayList<>();
        if (!this.data.isEmpty()) {
            minVal = Integer.MAX_VALUE;
            maxVal = Integer.MIN_VALUE;
            for (Integer v : this.data) {
                if (v < minVal) minVal = v;
                if (v > maxVal) maxVal = v;
            }
            // 上下留 10% 余量
            int range = maxVal - minVal;
            if (range == 0) range = 10;
            minVal -= range / 10;
            maxVal += range / 10;
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (data.isEmpty()) return;

        int w = getWidth();
        int h = getHeight();
        int padLeft = 80;
        int padRight = 40;
        int padTop = 40;
        int padBottom = 60;
        int chartW = w - padLeft - padRight;
        int chartH = h - padTop - padBottom;

        // 绘制网格线
        for (int i = 0; i <= 4; i++) {
            float y = padTop + chartH * i / 4f;
            canvas.drawLine(padLeft, y, w - padRight, y, gridPaint);
            // Y 轴标签
            int val = maxVal - (maxVal - minVal) * i / 4;
            canvas.drawText(String.valueOf(val), 10, y + 10, textPaint);
        }

        // 绘制折线
        Path linePath = new Path();
        Path fillPath = new Path();
        int n = data.size();
        for (int i = 0; i < n; i++) {
            float x = n == 1
                    ? padLeft + chartW / 2f
                    : padLeft + chartW * i / (float) (n - 1);
            float y = padTop + chartH * (maxVal - data.get(i)) / (float) (maxVal - minVal);
            if (i == 0) {
                linePath.moveTo(x, y);
                fillPath.moveTo(x, padTop + chartH);
                fillPath.lineTo(x, y);
            } else {
                linePath.lineTo(x, y);
                fillPath.lineTo(x, y);
            }
        }
        // 闭合填充路径
        if (n > 0) {
            float lastX = n == 1
                    ? padLeft + chartW / 2f
                    : padLeft + chartW;
            fillPath.lineTo(lastX, padTop + chartH);
            fillPath.close();
        }
        canvas.drawPath(fillPath, fillPaint);
        canvas.drawPath(linePath, linePaint);

        // 绘制数据点
        for (int i = 0; i < n; i++) {
            float x = n == 1
                    ? padLeft + chartW / 2f
                    : padLeft + chartW * i / (float) (n - 1);
            float y = padTop + chartH * (maxVal - data.get(i)) / (float) (maxVal - minVal);
            canvas.drawCircle(x, y, 6f, pointPaint);
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredHeight = 600;
        int heightMode = MeasureSpec.getMode(heightMeasureSpec);
        int heightSize = MeasureSpec.getSize(heightMeasureSpec);

        int height;
        if (heightMode == MeasureSpec.EXACTLY) {
            height = heightSize;
        } else if (heightMode == MeasureSpec.AT_MOST) {
            height = Math.min(desiredHeight, heightSize);
        } else {
            height = desiredHeight;
        }
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), height);
    }
}
