package com.moportor.portwatch;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Burbuja flotante estilo "chat heads" de Facebook Messenger:
 * círculo arrastrable que se pega al borde, contador rojo, globo con la vista previa
 * y una ✕ abajo para descartarla. Al tocarla abre la app.
 */
public final class BubbleManager {
    private static BubbleManager instance;

    private final Context ctx;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final float dp;

    private FrameLayout bubble;
    private TextView badge;
    private WindowManager.LayoutParams bubbleLp;
    private LinearLayout preview;
    private TextView previewTitle, previewText;
    private WindowManager.LayoutParams previewLp;
    private FrameLayout trash;
    private View trashCircle;
    private WindowManager.LayoutParams trashLp;
    private int count;
    private final Runnable hidePreview = this::hidePreviewNow;

    private BubbleManager(Context c) {
        ctx = c.getApplicationContext();
        wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        dp = ctx.getResources().getDisplayMetrics().density;
    }

    public static synchronized BubbleManager get(Context c) {
        if (instance == null) instance = new BubbleManager(c);
        return instance;
    }

    public static boolean canShow(Context c) {
        return Settings.canDrawOverlays(c);
    }

    /** Muestra (o actualiza) la burbuja con los avisos. Se puede llamar desde cualquier hilo. */
    public void show(List<Tracker.Alert> alerts) {
        if (alerts.isEmpty() || !canShow(ctx)) return;
        final Tracker.Alert first = alerts.get(alerts.size() - 1);
        final int n = alerts.size();
        main.post(() -> {
            try {
                if (bubble == null) createBubble();
                count += n;
                badge.setText(count > 99 ? "99+" : String.valueOf(count));
                badge.setVisibility(View.VISIBLE);
                pop();
                showPreview(n > 1 ? first.title + "  (+" + (n - 1) + " más)" : first.title, first.text);
            } catch (Exception ignored) {
                // Si el sistema rechaza la ventana flotante, queda la notificación normal.
            }
        });
    }

    public void dismiss() {
        main.post(() -> {
            main.removeCallbacks(hidePreview);
            if (preview != null) removeSafe(root(preview)); preview = null;
            removeSafe(trash); trash = null;
            removeSafe(bubble); bubble = null;
            count = 0;
        });
    }

    // ---------- construcción ----------

    private int px(float v) { return Math.round(v * dp); }

    private int overlayType() { return WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY; }

    private DisplayMetrics screen() { return ctx.getResources().getDisplayMetrics(); }

    @SuppressLint("ClickableViewAccessibility")
    private void createBubble() {
        int size = px(60), pad = px(8);
        bubble = new FrameLayout(ctx);
        bubble.setClipChildren(false);
        bubble.setClipToPadding(false);
        bubble.setPadding(pad, pad, pad, pad);

        ImageView head = new ImageView(ctx);
        GradientDrawable circle = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF2D1B4E, 0xFFFF4F8B});
        circle.setShape(GradientDrawable.OVAL);
        circle.setStroke(px(2), Color.WHITE);
        head.setBackground(circle);
        head.setImageResource(R.drawable.ic_bubble);
        head.setScaleType(ImageView.ScaleType.FIT_CENTER);
        head.setPadding(px(9), px(9), px(9), px(9));
        head.setElevation(px(6));
        bubble.addView(head, new FrameLayout.LayoutParams(size, size));

        badge = new TextView(ctx);
        GradientDrawable red = new GradientDrawable();
        red.setShape(GradientDrawable.RECTANGLE);
        red.setCornerRadius(px(11));
        red.setColor(0xFFFA3E3E);
        red.setStroke(px(2), Color.WHITE);
        badge.setBackground(red);
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(12);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setGravity(Gravity.CENTER);
        badge.setMinWidth(px(22));
        badge.setPadding(px(5), 0, px(5), 0);
        badge.setElevation(px(8));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, px(22));
        blp.gravity = Gravity.TOP | Gravity.END;
        blp.topMargin = -px(4);
        blp.rightMargin = -px(4);
        bubble.addView(badge, blp);

        bubbleLp = new WindowManager.LayoutParams(size + pad * 2, size + pad * 2, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        bubbleLp.gravity = Gravity.TOP | Gravity.START;
        bubbleLp.x = screen().widthPixels - bubbleLp.width;
        bubbleLp.y = screen().heightPixels / 4;
        bubble.setOnTouchListener(new Drag());
        wm.addView(bubble, bubbleLp);
        bubble.setScaleX(0f);
        bubble.setScaleY(0f);
        bubble.animate().scaleX(1f).scaleY(1f).setDuration(350).setInterpolator(new OvershootInterpolator(2f)).start();
    }

    private void pop() {
        if (bubble == null) return;
        bubble.animate().cancel();
        bubble.animate().scaleX(1.15f).scaleY(1.15f).setDuration(120)
                .withEndAction(() -> { if (bubble != null) bubble.animate().scaleX(1f).scaleY(1f).setDuration(160).start(); })
                .start();
    }

    // ---------- globo de vista previa ----------

    private void showPreview(String title, String text) {
        if (preview == null) {
            preview = new LinearLayout(ctx);
            preview.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.WHITE);
            bg.setCornerRadius(px(18));
            preview.setBackground(bg);
            preview.setPadding(px(14), px(10), px(14), px(10));
            preview.setElevation(px(6));
            previewTitle = new TextView(ctx);
            previewTitle.setTextColor(0xFF111111);
            previewTitle.setTypeface(Typeface.DEFAULT_BOLD);
            previewTitle.setTextSize(14);
            previewTitle.setMaxLines(2);
            previewTitle.setEllipsize(TextUtils.TruncateAt.END);
            previewText = new TextView(ctx);
            previewText.setTextColor(0xFF555555);
            previewText.setTextSize(13);
            previewText.setMaxLines(3);
            previewText.setEllipsize(TextUtils.TruncateAt.END);
            preview.addView(previewTitle);
            preview.addView(previewText);
            preview.setOnClickListener(v -> openApp());
            FrameLayout holder = new FrameLayout(ctx); // margen para que no se corte la sombra
            holder.setPadding(px(6), px(6), px(6), px(6));
            holder.setClipToPadding(false);
            previewLp = new WindowManager.LayoutParams(
                    Math.min(px(260), screen().widthPixels - bubbleLp.width - px(8)),
                    WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
            previewLp.gravity = Gravity.TOP | Gravity.START;
            holder.addView(preview);
            preview = wrap(holder);
            placePreview();
            wm.addView(holder, previewLp);
        }
        previewTitle.setText(title);
        previewText.setText(text == null ? "" : text);
        previewText.setVisibility(text == null || text.isEmpty() ? View.GONE : View.VISIBLE);
        placePreview();
        View root = root(preview);
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(200).start();
        main.removeCallbacks(hidePreview);
        main.postDelayed(hidePreview, 5000);
    }

    // El globo se guarda como su contenedor para poder quitarlo de la ventana.
    private LinearLayout wrap(FrameLayout holder) {
        LinearLayout content = (LinearLayout) holder.getChildAt(0);
        content.setTag(holder);
        return content;
    }

    private View root(View content) {
        Object t = content.getTag();
        return t instanceof View ? (View) t : content;
    }

    private void placePreview() {
        if (preview == null || bubble == null) return;
        boolean onRight = bubbleLp.x + bubbleLp.width / 2 > screen().widthPixels / 2;
        previewLp.x = onRight ? bubbleLp.x - previewLp.width : bubbleLp.x + bubbleLp.width;
        previewLp.y = bubbleLp.y;
        try { wm.updateViewLayout(root(preview), previewLp); } catch (Exception ignored) {}
    }

    private void hidePreviewNow() {
        if (preview == null) return;
        final View r = root(preview);
        preview = null; // un aviso nuevo crea su propio globo
        r.animate().alpha(0f).setDuration(200).withEndAction(() -> removeSafe(r)).start();
    }

    // ---------- ✕ para descartar ----------

    private void showTrash() {
        if (trash != null) return;
        trash = new FrameLayout(ctx);
        trashCircle = new TextView(ctx);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0xCC222222);
        g.setStroke(px(2), 0x88FFFFFF);
        trashCircle.setBackground(g);
        ((TextView) trashCircle).setText("✕");
        ((TextView) trashCircle).setTextColor(Color.WHITE);
        ((TextView) trashCircle).setTextSize(22);
        ((TextView) trashCircle).setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px(56), px(56));
        lp.gravity = Gravity.CENTER;
        trash.addView(trashCircle, lp);
        trashLp = new WindowManager.LayoutParams(px(90), px(90), overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT);
        trashLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        trashLp.y = px(40);
        wm.addView(trash, trashLp);
        trash.setAlpha(0f);
        trash.setTranslationY(px(40));
        trash.animate().alpha(1f).translationY(0).setDuration(180).start();
    }

    private void hideTrash() {
        if (trash == null) return;
        final View t = trash;
        trash = null;
        t.animate().alpha(0f).translationY(px(40)).setDuration(150).withEndAction(() -> removeSafe(t)).start();
    }

    private boolean overTrash() {
        if (trash == null) return false;
        DisplayMetrics s = screen();
        float cx = bubbleLp.x + bubbleLp.width / 2f, cy = bubbleLp.y + bubbleLp.height / 2f;
        float tx = s.widthPixels / 2f, ty = s.heightPixels - px(40) - px(45);
        return Math.hypot(cx - tx, cy - ty) < px(80);
    }

    // ---------- arrastre ----------

    private class Drag implements View.OnTouchListener {
        float downX, downY;
        int startX, startY;
        boolean moving, wasOver;
        final int slop = ViewConfiguration.get(ctx).getScaledTouchSlop();

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX(); downY = e.getRawY();
                    startX = bubbleLp.x; startY = bubbleLp.y;
                    moving = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                    if (!moving && Math.hypot(dx, dy) > slop) {
                        moving = true;
                        hidePreviewNow();
                        showTrash();
                    }
                    if (moving) {
                        bubbleLp.x = startX + (int) dx;
                        bubbleLp.y = startY + (int) dy;
                        wm.updateViewLayout(bubble, bubbleLp);
                        boolean over = overTrash();
                        if (over != wasOver) {
                            wasOver = over;
                            if (trashCircle != null) trashCircle.animate().scaleX(over ? 1.3f : 1f).scaleY(over ? 1.3f : 1f).setDuration(120).start();
                            if (over) v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (!moving) {
                        if (e.getActionMasked() == MotionEvent.ACTION_UP) openApp();
                        return true;
                    }
                    boolean drop = overTrash();
                    hideTrash();
                    wasOver = false;
                    if (drop) {
                        bubble.animate().scaleX(0f).scaleY(0f).setDuration(150).withEndAction(BubbleManager.this::dismiss).start();
                    } else {
                        snapToEdge();
                    }
                    return true;
            }
            return false;
        }
    }

    private void snapToEdge() {
        DisplayMetrics s = screen();
        int target = bubbleLp.x + bubbleLp.width / 2 > s.widthPixels / 2 ? s.widthPixels - bubbleLp.width : 0;
        bubbleLp.y = Math.max(px(24), Math.min(bubbleLp.y, s.heightPixels - bubbleLp.height - px(48)));
        ValueAnimator a = ValueAnimator.ofInt(bubbleLp.x, target);
        a.setDuration(250);
        a.setInterpolator(new OvershootInterpolator(1.2f));
        a.addUpdateListener(an -> {
            if (bubble == null) return;
            bubbleLp.x = (int) an.getAnimatedValue();
            try { wm.updateViewLayout(bubble, bubbleLp); } catch (Exception ignored) {}
        });
        a.start();
    }

    private void openApp() {
        Intent i = new Intent(ctx, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        ctx.startActivity(i);
        dismiss();
    }

    private void removeSafe(View v) {
        if (v == null) return;
        try { wm.removeView(v); } catch (Exception ignored) {}
    }
}
