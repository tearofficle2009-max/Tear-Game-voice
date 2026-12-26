package com.example.voxmod;

import android.app.Service;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class OverlayService extends Service {

    private static final int SAMPLE_RATE = 22050;

    private WindowManager windowManager;
    private View whiteEdgeLine;
    private LinearLayout panelContainer;
    private TextView statusText;
    private TextView micBtn;
    private TextView toggleOnOffBtn;
    private TextView lockBtn;
    private TextView durationBtn;
    private TextView pitchLabel;

    private WindowManager.LayoutParams lineParams;
    private WindowManager.LayoutParams panelParams;

    private int screenWidth = 1080;
    private int screenHeight = 2400;

    private boolean isPanelOpen = false;
    private boolean isRecording = false;
    private boolean isPlaying = false;
    private boolean voiceEnabled = true;
    private boolean isLocked = false;

    private int maxSeconds = 10;
    private float pitchOffset = 0.0f;

    // 0: Sweet Girl (မိန်းကလေး), 1: Robot (စက်ရုပ်), 2: Cry (ငိုသံ), 3: Woman (မိန်းမကြီး),
    // 4: Young Boy (ယောက်ျားလေးငယ်), 5: Deep Man (ယောက်ျားကြီး), 6: Child (ကလေး), 7: Original
    private int selectedPreset = 0;
    private final String[] presetNames = {
            "Girl (ချွဲနွဲ့)",
            "Robot (စက်ရုပ်)",
            "Cry (ငိုသံ)",
            "Woman (မိန်းမကြီး)",
            "Boy (လူငယ်)",
            "Man (ယောက်ျားကြီး)",
            "Child (ကလေး)",
            "Original (မူလ)"
    };
    private final float[] presetRates = {
            1.30f, // Girl
            0.96f, // Robot
            1.22f, // Cry
            1.06f, // Woman
            1.14f, // Boy
            0.76f, // Man
            1.42f, // Child
            1.00f  // Original
    };

    private AudioRecord audioRecord;
    private AudioTrack audioTrack;
    private CountDownTimer countDownTimer;
    private ByteArrayOutputStream recordedPcm;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);

        DisplayMetrics metrics = new DisplayMetrics();
        if (windowManager != null && windowManager.getDefaultDisplay() != null) {
            windowManager.getDefaultDisplay().getMetrics(metrics);
            screenWidth = metrics.widthPixels;
            screenHeight = metrics.heightPixels;
        }

        int windowType = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        // 1. အဖြူရောင် မျဉ်းကြောင်းလေး (ဖုန်းမျက်နှာပြင် ဘယ်နေရာမဆို ရွှေ့နိုင်သည်)
        whiteEdgeLine = new View(this);
        GradientDrawable lineBg = new GradientDrawable();
        lineBg.setColor(Color.WHITE);
        lineBg.setCornerRadius(16);
        whiteEdgeLine.setBackground(lineBg);

        lineParams = new WindowManager.LayoutParams(
                14,
                130,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
        );
        lineParams.gravity = Gravity.TOP | Gravity.START;
        lineParams.x = Math.max(0, screenWidth - 20);
        lineParams.y = Math.max(100, screenHeight / 3);

        whiteEdgeLine.setOnTouchListener(new View.OnTouchListener() {
            int startX, startY;
            float downX, downY;
            boolean dragged;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = lineParams.x;
                        startY = lineParams.y;
                        downX = event.getRawX();
                        downY = event.getRawY();
                        dragged = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (isLocked) return true;
                        int dx = (int) (event.getRawX() - downX);
                        int dy = (int) (event.getRawY() - downY);
                        if (Math.abs(dx) > 10 || Math.abs(dy) > 10) dragged = true;
                        int maxX = Math.max(0, screenWidth - lineParams.width);
                        int maxY = Math.max(20, screenHeight - lineParams.height - 20);
                        lineParams.x = Math.max(0, Math.min(maxX, startX + dx));
                        lineParams.y = Math.max(20, Math.min(maxY, startY + dy));
                        windowManager.updateViewLayout(whiteEdgeLine, lineParams);
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!dragged) togglePanel();
                        return true;
                }
                return false;
            }
        });

        // 2. သေးငယ်ပြီး ရွှေ့လို့ရသော Mini Box
        panelContainer = new LinearLayout(this);
        panelContainer.setOrientation(LinearLayout.VERTICAL);
        panelContainer.setPadding(12, 9, 12, 10);

        GradientDrawable boxBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#F20A1026"), Color.parseColor("#F21A1038")}
        );
        boxBg.setCornerRadius(16);
        boxBg.setStroke(2, Color.parseColor("#8B5CF6"));
        panelContainer.setBackground(boxBg);

        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView titleView = new TextView(this);
        titleView.setText("VoxMod Mini");
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(10);
        titleView.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        );
        titleView.setLayoutParams(titleLp);

        headerRow.setOnTouchListener(new View.OnTouchListener() {
            int startX, startY;
            float downX, downY;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (isLocked) return false;
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = panelParams.x;
                        startY = panelParams.y;
                        downX = event.getRawX();
                        downY = event.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (event.getRawX() - downX);
                        int dy = (int) (event.getRawY() - downY);
                        int maxX = Math.max(0, screenWidth - panelParams.width);
                        int maxY = Math.max(20, screenHeight - 340);
                        panelParams.x = Math.max(0, Math.min(maxX, startX + dx));
                        panelParams.y = Math.max(20, Math.min(maxY, startY + dy));
                        windowManager.updateViewLayout(panelContainer, panelParams);
                        return true;
                }
                return false;
            }
        });

        lockBtn = new TextView(this);
        lockBtn.setText("🔓");
        lockBtn.setTextSize(11);
        lockBtn.setPadding(6, 2, 6, 2);
        lockBtn.setOnClickListener(v -> {
            isLocked = !isLocked;
            lockBtn.setText(isLocked ? "🔒" : "🔓");
            statusText.setText(isLocked ? "Locked" : "Unlocked");
        });

        TextView closeBtn = new TextView(this);
        closeBtn.setText("✕");
        closeBtn.setTextColor(Color.parseColor("#E2E8F0"));
        closeBtn.setTextSize(10.5f);
        closeBtn.setPadding(6, 2, 2, 2);
        closeBtn.setOnClickListener(v -> togglePanel());

        headerRow.addView(titleView);
        headerRow.addView(lockBtn);
        headerRow.addView(closeBtn);
        panelContainer.addView(headerRow);

        statusText = new TextView(this);
        statusText.setText("Ready (" + maxSeconds + "s) • " + presetNames[selectedPreset]);
        statusText.setTextColor(Color.parseColor("#67E8F9"));
        statusText.setTextSize(8.5f);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        stLp.topMargin = 2;
        statusText.setLayoutParams(stLp);
        panelContainer.addView(statusText);

        LinearLayout bodyRow = new LinearLayout(this);
        bodyRow.setOrientation(LinearLayout.HORIZONTAL);
        bodyRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        bodyLp.topMargin = 6;
        bodyRow.setLayoutParams(bodyLp);

        LinearLayout leftBox = new LinearLayout(this);
        leftBox.setOrientation(LinearLayout.VERTICAL);
        leftBox.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.72f
        );
        leftBox.setLayoutParams(leftLp);

        micBtn = new TextView(this);
        micBtn.setText("🎙️");
        micBtn.setTextSize(16);
        micBtn.setGravity(Gravity.CENTER);
        int circleSize = 66;
        LinearLayout.LayoutParams micLp = new LinearLayout.LayoutParams(circleSize, circleSize);
        micBtn.setLayoutParams(micLp);

        GradientDrawable micBg = new GradientDrawable();
        micBg.setShape(GradientDrawable.OVAL);
        micBg.setColor(Color.parseColor("#111827"));
        micBg.setStroke(3, Color.parseColor("#EC4899"));
        micBtn.setBackground(micBg);
        micBtn.setOnClickListener(v -> {
            if (isPlaying) {
                stopPlaybackNow();
                return;
            }
            if (!isRecording) startRecording();
            else stopRecordingAndPlay();
        });

        TextView tapLabel = new TextView(this);
        tapLabel.setText("Tap Talk");
        tapLabel.setTextColor(Color.WHITE);
        tapLabel.setTextSize(8.5f);
        tapLabel.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams tapLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        tapLp.topMargin = 2;
        tapLabel.setLayoutParams(tapLp);

        leftBox.addView(micBtn);
        leftBox.addView(tapLabel);

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(2);
        LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.48f
        );
        gridLp.leftMargin = 6;
        grid.setLayoutParams(gridLp);

        final TextView[] presetButtons = new TextView[presetNames.length];
        for (int i = 0; i < presetNames.length; i++) {
            final int idx = i;
            TextView pBtn = new TextView(this);
            pBtn.setText(presetNames[i]);
            pBtn.setTextColor(Color.WHITE);
            pBtn.setTextSize(8);
            pBtn.setTypeface(null, Typeface.BOLD);
            pBtn.setGravity(Gravity.CENTER);
            pBtn.setPadding(3, 5, 3, 5);

            GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
            glp.width = 0;
            glp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            glp.setMargins(2, 2, 2, 2);
            pBtn.setLayoutParams(glp);

            pBtn.setOnClickListener(v -> {
                selectedPreset = idx;
                pitchOffset = 0.0f;
                refreshPresetStyles(presetButtons);
                updatePitchLabel();
                statusText.setText("Ready (" + maxSeconds + "s) • " + presetNames[selectedPreset]);
            });
            presetButtons[i] = pBtn;
            grid.addView(pBtn);
        }
        refreshPresetStyles(presetButtons);

        bodyRow.addView(leftBox);
        bodyRow.addView(grid);
        panelContainer.addView(bodyRow);

        LinearLayout ctrlRow = new LinearLayout(this);
        ctrlRow.setOrientation(LinearLayout.HORIZONTAL);
        ctrlRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams ctrlLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        ctrlLp.topMargin = 6;
        ctrlRow.setLayoutParams(ctrlLp);

        durationBtn = makeSmallChip(maxSeconds + "s", "#1E293B");
        durationBtn.setOnClickListener(v -> {
            maxSeconds = (maxSeconds == 10) ? 5 : 10;
            durationBtn.setText(maxSeconds + "s");
            statusText.setText("Time: " + maxSeconds + "s • " + presetNames[selectedPreset]);
        });

        TextView pitchMinus = makeSmallChip("-", "#1E293B");
        pitchMinus.setOnClickListener(v -> {
            pitchOffset = Math.max(-0.24f, pitchOffset - 0.04f);
            updatePitchLabel();
        });

        pitchLabel = new TextView(this);
        pitchLabel.setTextColor(Color.parseColor("#CBD5E1"));
        pitchLabel.setTextSize(8f);
        pitchLabel.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        pitchLabel.setLayoutParams(plp);
        updatePitchLabel();

        TextView pitchPlus = makeSmallChip("+", "#1E293B");
        pitchPlus.setOnClickListener(v -> {
            pitchOffset = Math.min(0.24f, pitchOffset + 0.04f);
            updatePitchLabel();
        });

        toggleOnOffBtn = new TextView(this);
        toggleOnOffBtn.setTextColor(Color.WHITE);
        toggleOnOffBtn.setTextSize(8.5f);
        toggleOnOffBtn.setTypeface(null, Typeface.BOLD);
        toggleOnOffBtn.setPadding(10, 4, 10, 4);
        updateToggleStyle();
        toggleOnOffBtn.setOnClickListener(v -> {
            voiceEnabled = !voiceEnabled;
            updateToggleStyle();
        });

        ctrlRow.addView(durationBtn);
        ctrlRow.addView(pitchMinus);
        ctrlRow.addView(pitchLabel);
        ctrlRow.addView(pitchPlus);
        ctrlRow.addView(toggleOnOffBtn);
        panelContainer.addView(ctrlRow);

        // အရွယ်အစား ပိုသေးအောင် (Screen width ၏ 36% ခန့်) ညှိထားသည်
        int compactWidth = Math.max(290, (int) (screenWidth * 0.36));
        panelParams = new WindowManager.LayoutParams(
                compactWidth,
                WindowManager.LayoutParams.WRAP_CONTENT,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
        );
        panelParams.gravity = Gravity.TOP | Gravity.START;
        panelParams.x = Math.max(12, screenWidth - compactWidth - 24);
        panelParams.y = 220;

        windowManager.addView(whiteEdgeLine, lineParams);
    }

    private TextView makeSmallChip(String text, String hexColor) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(8.5f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(8, 3, 8, 3);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(hexColor));
        bg.setCornerRadius(7);
        bg.setStroke(1, Color.parseColor("#475569"));
        tv.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.rightMargin = 3;
        tv.setLayoutParams(lp);
        return tv;
    }

    private void updatePitchLabel() {
        float effective = Math.max(0.55f, Math.min(1.65f, presetRates[selectedPreset] + pitchOffset));
        pitchLabel.setText(String.format("%.2fx", effective));
    }

    private void refreshPresetStyles(TextView[] buttons) {
        for (int i = 0; i < buttons.length; i++) {
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(8);
            if (i == selectedPreset) {
                bg.setColor(Color.parseColor("#3322D3EE"));
                bg.setStroke(2, Color.parseColor("#22D3EE"));
            } else {
                bg.setColor(Color.parseColor("#CC111936"));
                bg.setStroke(1, Color.parseColor("#558B5CF6"));
            }
            buttons[i].setBackground(bg);
        }
    }

    private void updateToggleStyle() {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(99);
        if (voiceEnabled) {
            toggleOnOffBtn.setText("ON");
            bg.setColor(Color.parseColor("#0EA5E9"));
        } else {
            toggleOnOffBtn.setText("OFF");
            bg.setColor(Color.parseColor("#475569"));
        }
        toggleOnOffBtn.setBackground(bg);
    }

    private void togglePanel() {
        if (!isPanelOpen) {
            int maxX = Math.max(0, screenWidth - panelParams.width);
            int maxY = Math.max(20, screenHeight - 340);
            panelParams.x = Math.max(10, Math.min(maxX, lineParams.x - panelParams.width / 2));
            panelParams.y = Math.max(20, Math.min(maxY, lineParams.y - 50));
            windowManager.addView(panelContainer, panelParams);
            isPanelOpen = true;
        } else {
            windowManager.removeView(panelContainer);
            isPanelOpen = false;
        }
    }

    private void startRecording() {
        int minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
        );
        if (minBuf <= 0) {
            statusText.setText("Mic error");
            return;
        }

        try {
            audioRecord = new AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
            );
            if (audioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
                statusText.setText("Mic permission စစ်ပါ");
                return;
            }
        } catch (SecurityException | IllegalArgumentException e) {
            statusText.setText("Mic ခွင့်ပြုချက် လိုပါသည်");
            return;
        }

        recordedPcm = new ByteArrayOutputStream();
        isRecording = true;
        audioRecord.startRecording();

        executor.execute(() -> {
            byte[] buffer = new byte[minBuf];
            while (isRecording && audioRecord 
