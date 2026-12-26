package com.example.voxmod;

import android.app.Service;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.IBinder;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

public class OverlayService extends Service {

    private WindowManager windowManager;
    private View edgeLineView;
    private LinearLayout miniPanelView;
    private WindowManager.LayoutParams lineParams;
    private WindowManager.LayoutParams panelParams;
    private boolean isPanelOpen = false;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);

        int layoutFlag = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        edgeLineView = new View(this);
        GradientDrawable lineBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#FF4ECD"), Color.parseColor("#8B5CF6"), Color.parseColor("#22D3EE")}
        );
        lineBg.setCornerRadii(new float[]{24, 24, 0, 0, 0, 0, 24, 24});
        edgeLineView.setBackground(lineBg);

        lineParams = new WindowManager.LayoutParams(
                22,
                210,
                layoutFlag,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
        );
        lineParams.gravity = Gravity.TOP | Gravity.END;
        lineParams.x = 0;
        lineParams.y = 450;

        edgeLineView.setOnTouchListener(new View.OnTouchListener() {
            private int initialY;
            private float initialTouchY;
            private boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        initialY = lineParams.y;
                        initialTouchY = event.getRawY();
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dy = (int) (event.getRawY() - initialTouchY);
                        if (Math.abs(dy) > 10) moved = true;
                        lineParams.y = initialY + dy;
                        windowManager.updateViewLayout(edgeLineView, lineParams);
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved) {
                            toggleMiniPanel();
                        }
                        return true;
                }
                return false;
            }
        });

        miniPanelView = new LinearLayout(this);
        miniPanelView.setOrientation(LinearLayout.VERTICAL);
        miniPanelView.setPadding(28, 22, 28, 22);
        GradientDrawable panelBg = new GradientDrawable();
        panelBg.setColor(Color.parseColor("#EE0F172A"));
        panelBg.setCornerRadius(28);
        panelBg.setStroke(3, Color.parseColor("#FF4ECD"));
        miniPanelView.setBackground(panelBg);

        TextView title = new TextView(this);
        title.setText("Tear® VoxMod");
        title.setTextColor(Color.parseColor("#FF4ECD"));
        title.setTextSize(13);
        title.setGravity(Gravity.CENTER);
        miniPanelView.addView(title);

        TextView openBtn = new TextView(this);
        openBtn.setText("🎤 10s App ဖွင့်မည်");
        openBtn.setTextColor(Color.WHITE);
        openBtn.setTextSize(12);
        openBtn.setPadding(22, 16, 22, 16);
        openBtn.setGravity(Gravity.CENTER);
        GradientDrawable btnBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#8B5CF6"), Color.parseColor("#EC4899")}
        );
        btnBg.setCornerRadius(18);
        openBtn.setBackground(btnBg);
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        btnLp.topMargin = 16;
        openBtn.setLayoutParams(btnLp);
        openBtn.setOnClickListener(v -> {
            Intent openApp = new Intent(OverlayService.this, MainActivity.class);
            openApp.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(openApp);
            toggleMiniPanel();
        });
        miniPanelView.addView(openBtn);

        TextView closeBtn = new TextView(this);
        closeBtn.setText("— မျဉ်းကြောင်းပြန်ကျုံ့");
        closeBtn.setTextColor(Color.parseColor("#CBD5E1"));
        closeBtn.setTextSize(11);
        closeBtn.setGravity(Gravity.CENTER);
        closeBtn.setPadding(12, 14, 12, 4);
        closeBtn.setOnClickListener(v -> toggleMiniPanel());
        miniPanelView.addView(closeBtn);

        panelParams = new WindowManager.LayoutParams(
                420,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutFlag,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
        );
        panelParams.gravity = Gravity.TOP | Gravity.END;
        panelParams.x = 36;
        panelParams.y = 420;

        windowManager.addView(edgeLineView, lineParams);
    }

    private void toggleMiniPanel() {
        if (!isPanelOpen) {
            panelParams.y = Math.max(80, lineParams.y - 40);
            windowManager.addView(miniPanelView, panelParams);
            isPanelOpen = true;
        } else {
            windowManager.removeView(miniPanelView);
            isPanelOpen = false;
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (edgeLineView != null) windowManager.removeView(edgeLineView);
        if (isPanelOpen && miniPanelView != null) windowManager.removeView(miniPanelView);
    }
}
