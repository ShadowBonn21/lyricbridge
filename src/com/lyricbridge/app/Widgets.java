package com.lyricbridge.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Настраиваемые элементы: волновой прогресс и иконки управления. */
public final class Widgets {

    private Widgets() {
    }

    /** Волнообразный прогресс-бар: заполненная часть колышется. */
    public static class WaveBar extends View {

        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint wave = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private float progress;
        private float phase;
        private boolean running = true;

        public WaveBar(Context c) {
            super(c);
            track.setColor(0x33FFFFFF);
            track.setStyle(Paint.Style.FILL);
            wave.setColor(Ui.accent(c));
            wave.setStyle(Paint.Style.FILL);
        }

        public void setProgress(float p) {
            progress = Math.max(0f, Math.min(1f, p));
            invalidate();
        }

        public void setBarColors(int trackColor, int fillColor) {
            track.setColor(trackColor);
            wave.setColor(fillColor);
            invalidate();
        }

        public void setBarHeightDp(float dp) {
            barDp = dp;
        }

        private float barDp = 5f;

        public void setRunning(boolean r) {
            running = r;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w == 0 || h == 0) {
                return;
            }
            float cy = h / 2f;
            float bar = Ui.dp(getContext(), (int) barDp);
            rect.set(0, cy - bar / 2f, w, cy + bar / 2f);
            float r = bar / 2f;
            canvas.drawRoundRect(rect, r, r, track);
            if (progress > 0f) {
                rect.set(0, cy - bar / 2f, Math.max(bar, w * progress), cy + bar / 2f);
                canvas.drawRoundRect(rect, r, r, wave);
            }
        }
    }

    /** Иконка управления: рисуется кодом, без эмодзи. */
    public static class ControlIcon extends View {

        public static final int PREV = 0;
        public static final int PLAY = 1;
        public static final int PAUSE = 2;
        public static final int NEXT = 3;

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int shape = PLAY;
        private float scale = 0.42f;

        public void setScale(float s) {
            scale = s;
            invalidate();
        }

        public ControlIcon(Context c) {
            super(c);
            paint.setColor(Ui.onSurface(c));
            paint.setStyle(Paint.Style.FILL);
        }

        public void setShape(int s) {
            shape = s;
            invalidate();
        }

        public void setColor(int color) {
            paint.setColor(color);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            float size = Math.min(w, h) * scale;
            float cx = w / 2f;
            float cy = h / 2f;
            Path p = new Path();

            if (shape == PLAY) {
                p.moveTo(cx - size * 0.55f, cy - size);
                p.lineTo(cx + size * 0.75f, cy);
                p.lineTo(cx - size * 0.55f, cy + size);
                p.close();
                canvas.drawPath(p, paint);
            } else if (shape == PAUSE) {
                float bw = size * 0.38f;
                canvas.drawRoundRect(new RectF(cx - size * 0.6f, cy - size,
                        cx - size * 0.6f + bw, cy + size), bw / 2, bw / 2, paint);
                canvas.drawRoundRect(new RectF(cx + size * 0.22f, cy - size,
                        cx + size * 0.22f + bw, cy + size), bw / 2, bw / 2, paint);
            } else {
                boolean left = shape == PREV;
                float dir = left ? -1f : 1f;
                // треугольник
                p.moveTo(cx - dir * size * 0.75f, cy - size);
                p.lineTo(cx + dir * size * 0.35f, cy);
                p.lineTo(cx - dir * size * 0.75f, cy + size);
                p.close();
                canvas.drawPath(p, paint);
                // ограничительная полоска
                float bw = size * 0.22f;
                float x = cx + dir * size * 0.55f;
                canvas.drawRoundRect(new RectF(
                        left ? x : x - bw, cy - size, left ? x + bw : x, cy + size),
                        bw / 2, bw / 2, paint);
            }
        }
    }
}
