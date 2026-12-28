package cn.zimu.local;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.text.method.ScrollingMovementMethod;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A touchable caption window only as large as its contents. All methods run on the main thread. */
final class LiveOverlay {
    private final WindowManager manager;
    private final WindowManager.LayoutParams params;
    private final LinearLayout bar;
    private final TextView text;
    private final boolean screen;
    private final float density;
    private int width, height;
    private float dragX, dragY;
    private int startX, startY;
    private boolean added;

    LiveOverlay(Context service, boolean screen, Runnable stop) {
        this.screen = screen;
        int type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        Context ctx = service;
        if (Build.VERSION.SDK_INT >= 30) {
            Display display = service.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
            ctx = service.createDisplayContext(display).createWindowContext(type, null);
        }
        density = ctx.getResources().getDisplayMetrics().density;
        manager = ctx.getSystemService(WindowManager.class);
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
        // Keep translated text out of the next OCR pass.
        if (screen) flags |= WindowManager.LayoutParams.FLAG_SECURE;
        params = new WindowManager.LayoutParams(-2, -2, type, flags, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        params.setTitle("实时中文字幕");
        bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable background = new GradientDrawable();
        background.setColor(0xEB242117);
        background.setCornerRadius(dp(18));
        background.setStroke(dp(1), 0x50FFEAB9);
        bar.setBackground(background);
        bar.setElevation(dp(5));

        ImageView grip = new ImageView(ctx);
        grip.setImageResource(R.drawable.grip);
        grip.setScaleType(ImageView.ScaleType.CENTER);
        grip.setContentDescription("拖动字幕");
        grip.setOnTouchListener(this::drag);
        bar.addView(grip, dp(38), -1);

        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        text = new TextView(ctx);
        text.setTextSize(17);
        text.setTextColor(Color.WHITE);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setGravity(Gravity.CENTER);
        text.setPadding(0, dp(9), 0, dp(9));
        text.setLineSpacing(dp(2), 1);
        text.setHorizontallyScrolling(false);
        text.setMovementMethod(ScrollingMovementMethod.getInstance());
        text.setVerticalScrollBarEnabled(true);
        text.setOnTouchListener((v, event) -> {
            if (v.canScrollVertically(1) || v.canScrollVertically(-1)) return false;
            return drag(v, event);
        });
        body.addView(text, -2, -2);
        bar.addView(body, -2, -2);

        TextView close = new TextView(ctx);
        close.setText("×");
        close.setTextSize(23);
        close.setGravity(Gravity.CENTER);
        close.setTextColor(0xFFFCF8EA);
        close.setContentDescription("停止翻译");
        close.setOnClickListener(v -> stop.run());
        bar.addView(close, dp(44), dp(46));
        bar.setOnTouchListener(this::drag);
        resize();
    }

    void show(String caption) {
        show(caption, false);
    }

    void show(String caption, boolean translated) {
        showSpeech(caption, false);
    }

    void showSpeech(String caption, boolean draft) {
        text.setTextColor(draft ? 0xFFFFE599 : Color.WHITE);
        text.setPadding(0, dp(9), 0, dp(9));
        if (!caption.contentEquals(text.getText())) {
            text.setText(caption);
            text.scrollTo(0, 0);
        }
        if (!added) {
            manager.addView(bar, params);
            added = true;
        }
    }

    void resize() {
        if (Build.VERSION.SDK_INT >= 30) {
            Rect bounds = manager.getCurrentWindowMetrics().getBounds();
            width = bounds.width();
            height = bounds.height();
        } else {
            DisplayMetrics metrics = new DisplayMetrics();
            manager.getDefaultDisplay().getRealMetrics(metrics);
            width = metrics.widthPixels;
            height = metrics.heightPixels;
        }
        text.setMaxWidth(Math.max(dp(72), Math.min(dp(615), width - dp(116))));
        text.setMaxHeight(Math.max(dp(62), height * (screen ? 4 : 3) / 10));
        params.x = 0;
        // OCR masks this window. Leave common hard-coded subtitle positions visible below it.
        params.y = screen ? height / 10 : Math.max(0, height - dp(145));
        if (added) update();
    }

    private boolean drag(View v, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragX = event.getRawX();
                dragY = event.getRawY();
                startX = params.x;
                startY = params.y;
                break;
            case MotionEvent.ACTION_MOVE:
                int maxX = Math.max(0, (width - bar.getWidth()) / 2);
                int x = startX + Math.round(event.getRawX() - dragX);
                int y = startY + Math.round(event.getRawY() - dragY);
                params.x = Math.max(-maxX, Math.min(maxX, x));
                params.y = Math.max(0, Math.min(height - bar.getHeight(), y));
                update();
                break;
            default:
                break;
        }
        return true;
    }

    private void update() {
        try {
            manager.updateViewLayout(bar, params);
        } catch (IllegalArgumentException | WindowManager.BadTokenException ignored) {
            // Android may revoke overlay permission while the service is stopping.
        }
    }

    void remove() {
        if (!added) return;
        added = false;
        try {
            manager.removeViewImmediate(bar);
        } catch (IllegalArgumentException ignored) {
            // Already detached by the window manager.
        }
    }

    private int dp(int value) {
        return Math.round(density * value);
    }
}
