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
    private static final int MAX_SECONDS = 10;

    private WindowManager windowManager;
    private View whiteEdgeLine;
    private LinearLayout panelContainer;
    private TextView statusText;
    private TextView micBtn;
    private TextView toggleOnOffBtn;

    private WindowManager.LayoutParams lineParams;
    private WindowManager.LayoutParams panelParams;

    private boolean isPanelOpen = false;
    private boolean isRecording = false;
    private boolean isPlaying = false;
    private boolean voiceEnabled = true;

    // 0: Original, 1: Male, 2: Female (ချွဲနွဲ့), 3: Robot, 4: Monster, 5: Funny
    private int selectedPreset = 2;
    private final String[] presetNames = {
            "Original", "Male", "Sweet Girl", "Robot", "Monster", "Funny"
    };
    private final float[] presetRates = {
            1.00f, 0.84f, 1.28f, 0.96f, 0.72f, 1.38f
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

        int windowType = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        // 1. ဂိမ်းထဲမှာ ပေါ်နေမယ့် အဖြူရောင် မျဉ်းကြောင်းလေး
        whiteEdgeLine = new View(this);
        GradientDrawable lineBg = new GradientDrawable();
        lineBg.setColor(Color.WHITE);
        lineBg.setCornerRadii(new float[]{18, 18, 0, 0, 0, 0, 18, 18});
        whiteEdgeLine.setBackground(lineBg);

        lineParams = new WindowManager.LayoutParams(
                14,
                190,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
        );
        lineParams.gravity = Gravity.TOP | Gravity.END;
        lineParams.x = 0;
        lineParams.y = 360;

        whiteEdgeLine.setOnTouchListener(new View.OnTouchListener() {
            int startY;
            float downY;
            boolean dragged;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startY = lineParams.y;
                        downY = event.getRawY();
                        dragged = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dy = (int) (event.getRawY() - downY);
                        if (Math.abs(dy) > 10) dragged = true;
                        lineParams.y = Math.max(40, startY + dy);
                        windowManager.updateViewLayout(whiteEdgeLine, lineParams);
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!dragged) togglePanel();
                        return true;
                }
                return false;
            }
        });

        // 2. နှိပ်လိုက်ရင် ဂိမ်းထဲမှာ ပေါ်လာမယ့် Game Voice Changer Box
        panelContainer = new LinearLayout(this);
        panelContainer.setOrientation(LinearLayout.VERTICAL);
        panelContainer.setPadding(24, 20, 24, 20);

        GradientDrawable boxBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#F20A1026"), Color.parseColor("#F21A1038")}
        );
        boxBg.setCornerRadius(28);
        boxBg.setStroke(3, Color.parseColor("#8B5CF6"));
        panelContainer.setBackground(boxBg);

        // Top Header Bar
        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView titleView = new TextView(this);
        titleView.setText("Game Voice Changer");
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(14);
        titleView.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        );
        titleView.setLayoutParams(titleLp);

        TextView minimizeBtn = new TextView(this);
        minimizeBtn.setText("—  ✕");
        minimizeBtn.setTextColor(Color.parseColor("#E2E8F0"));
        minimizeBtn.setTextSize(13);
        minimizeBtn.setPadding(12, 4, 6, 4);
        minimizeBtn.setOnClickListener(v -> togglePanel());

        headerRow.addView(titleView);
        headerRow.addView(minimizeBtn);
        panelContainer.addView(headerRow);

        // Status Line
        statusText = new TextView(this);
        statusText.setText("Ready (10s) • " + presetNames[selectedPreset]);
        statusText.setTextColor(Color.parseColor("#67E8F9"));
        statusText.setTextSize(11);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        stLp.topMargin = 6;
        statusText.setLayoutParams(stLp);
        panelContainer.addView(statusText);

        // Main Body: Left Tap-to-Talk + Right Preset Grid
        LinearLayout bodyRow = new LinearLayout(this);
        bodyRow.setOrientation(LinearLayout.HORIZONTAL);
        bodyRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        bodyLp.topMargin = 14;
        bodyRow.setLayoutParams(bodyLp);

        LinearLayout leftBox = new LinearLayout(this);
        leftBox.setOrientation(LinearLayout.VERTICAL);
        leftBox.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.85f
        );
        leftBox.setLayoutParams(leftLp);

        micBtn = new TextView(this);
        micBtn.setText("🎙️");
        micBtn.setTextSize(28);
        micBtn.setGravity(Gravity.CENTER);
        int circleSize = 140;
        LinearLayout.LayoutParams micLp = new LinearLayout.LayoutParams(circleSize, circleSize);
        micBtn.setLayoutParams(micLp);

        GradientDrawable micBg = new GradientDrawable();
        micBg.setShape(GradientDrawable.OVAL);
        micBg.setColor(Color.parseColor("#111827"));
        micBg.setStroke(6, Color.parseColor("#EC4899"));
        micBtn.setBackground(micBg);
        micBtn.setOnClickListener(v -> {
            if (isPlaying) return;
            if (!isRecording) startRecording10s();
            else stopRecordingAndPlay();
        });

        TextView tapLabel = new TextView(this);
        tapLabel.setText("Tap to Talk");
        tapLabel.setTextColor(Color.WHITE);
        tapLabel.setTextSize(11);
        tapLabel.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams tapLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        tapLp.topMargin = 6;
        tapLabel.setLayoutParams(tapLp);

        leftBox.addView(micBtn);
        leftBox.addView(tapLabel);

        // Preset Grid (2 columns x 3 rows)
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(2);
        LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.15f
        );
        gridLp.leftMargin = 14;
        grid.setLayoutParams(gridLp);

        final TextView[] presetButtons = new TextView[presetNames.length];
        for (int i = 0; i < presetNames.length; i++) {
            final int idx = i;
            TextView pBtn = new TextView(this);
            pBtn.setText(presetNames[i]);
            pBtn.setTextColor(Color.WHITE);
            pBtn.setTextSize(11);
            pBtn.setTypeface(null, Typeface.BOLD);
            pBtn.setGravity(Gravity.CENTER);
            pBtn.setPadding(10, 14, 10, 14);

            GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
            glp.width = 0;
            glp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            glp.setMargins(5, 5, 5, 5);
            pBtn.setLayoutParams(glp);

            pBtn.setOnClickListener(v -> {
                selectedPreset = idx;
                refreshPresetStyles(presetButtons);
                statusText.setText("Ready (10s) • " + presetNames[selectedPreset]);
            });
            presetButtons[i] = pBtn;
            grid.addView(pBtn);
        }
        refreshPresetStyles(presetButtons);

        bodyRow.addView(leftBox);
        bodyRow.addView(grid);
        panelContainer.addView(bodyRow);

        // Bottom Row: ON/OFF Toggle
        LinearLayout bottomRow = new LinearLayout(this);
        bottomRow.setOrientation(LinearLayout.HORIZONTAL);
        bottomRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams botLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        botLp.topMargin = 12;
        bottomRow.setLayoutParams(botLp);

        toggleOnOffBtn = new TextView(this);
        toggleOnOffBtn.setText("🔊 ON");
        toggleOnOffBtn.setTextColor(Color.WHITE);
        toggleOnOffBtn.setTextSize(12);
        toggleOnOffBtn.setTypeface(null, Typeface.BOLD);
        toggleOnOffBtn.setPadding(24, 8, 24, 8);
        updateToggleStyle();
        toggleOnOffBtn.setOnClickListener(v -> {
            voiceEnabled = !voiceEnabled;
            updateToggleStyle();
        });

        bottomRow.addView(toggleOnOffBtn);
        panelContainer.addView(bottomRow);

        panelParams = new WindowManager.LayoutParams(
                680,
                WindowManager.LayoutParams.WRAP_CONTENT,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
        );
        panelParams.gravity = Gravity.TOP | Gravity.END;
        panelParams.x = 24;
        panelParams.y = 220;

        windowManager.addView(whiteEdgeLine, lineParams);
    }

    private void refreshPresetStyles(TextView[] buttons) {
        for (int i = 0; i < buttons.length; i++) {
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(14);
            if (i == selectedPreset) {
                bg.setColor(Color.parseColor("#3322D3EE"));
                bg.setStroke(3, Color.parseColor("#22D3EE"));
            } else {
                bg.setColor(Color.parseColor("#CC111936"));
                bg.setStroke(2, Color.parseColor("#558B5CF6"));
            }
            buttons[i].setBackground(bg);
        }
    }

    private void updateToggleStyle() {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(99);
        if (voiceEnabled) {
            toggleOnOffBtn.setText("🔊 ON");
            bg.setColor(Color.parseColor("#0EA5E9"));
        } else {
            toggleOnOffBtn.setText("🔇 OFF");
            bg.setColor(Color.parseColor("#475569"));
        }
        toggleOnOffBtn.setBackground(bg);
    }

    private void togglePanel() {
        if (!isPanelOpen) {
            panelParams.y = Math.max(40, lineParams.y - 80);
            windowManager.addView(panelContainer, panelParams);
            isPanelOpen = true;
        } else {
            windowManager.removeView(panelContainer);
            isPanelOpen = false;
        }
    }

    private void startRecording10s() {
        int minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
        );
        if (minBuf <= 0) {
            statusText.setText("Mic buffer error");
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
            while (isRecording && audioRecord != null) {
                int read = audioRecord.read(buffer, 0, buffer.length);
                if (read > 0) {
                    synchronized (recordedPcm) {
                        recordedPcm.write(buffer, 0, read);
                    }
                }
            }
        });

        countDownTimer = new CountDownTimer(MAX_SECONDS * 1000L, 100) {
            @Override
            public void onTick(long millisUntilFinished) {
                statusText.setText("Recording... " + String.format("%.1fs", millisUntilFinished / 1000.0));
            }

            @Override
            public void onFinish() {
                stopRecordingAndPlay();
            }
        }.start();
    }

    private void stopRecordingAndPlay() {
        if (countDownTimer != null) {
            countDownTimer.cancel();
            countDownTimer = null;
        }
        isRecording = false;

        if (audioRecord != null) {
            try {
                audioRecord.stop();
            } catch (IllegalStateException ignored) {}
            audioRecord.release();
            audioRecord = null;
        }

        byte[] pcmData;
        synchronized (recordedPcm) {
            pcmData = recordedPcm.toByteArray();
            recordedPcm.reset();
        }

        if (pcmData.length == 0) {
            statusText.setText("အသံမရှိပါ • Deleted");
            return;
        }

        playPcmOnSpeakerAndDelete(pcmData);
    }

    private void playPcmOnSpeakerAndDelete(byte[] pcmData) {
        isPlaying = true;
        final float rate = voiceEnabled ? presetRates[selectedPreset] : 1.0f;
        final String label = voiceEnabled ? presetNames[selectedPreset] : "Original";
        statusText.setText("Speaker Playing (" + label + ")...");

        executor.execute(() -> {
            try {
                AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
                if (am != null) {
                    am.setMode(AudioManager.MODE_NORMAL);
                    am.setSpeakerphoneOn(true);
                }

                int playRate = Math.max(8000, Math.min(48000, Math.round(SAMPLE_RATE * rate)));
                int outMinBuf = AudioTrack.getMinBufferSize(
                        playRate,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT
                );

                AudioTrack.Builder builder = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build())
                        .setAudioFormat(new AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(playRate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build())
                        .setBufferSizeInBytes(Math.max(outMinBuf, pcmData.length))
                        .setTransferMode(AudioTrack.MODE_STREAM);

                audioTrack = builder.build();
                audioTrack.play();
                audioTrack.write(pcmData, 0, pcmData.length);

                long durationMs = (long) ((pcmData.length / 2.0 / playRate) * 1000L) + 120L;
                Thread.sleep(Math.min(12000L, Math.max(200L, durationMs)));
            } catch (InterruptedException | RuntimeException ignored) {
            } finally {
                if (audioTrack != null) {
                    try { audioTrack.stop(); } catch (IllegalStateException ignored) {}
                    audioTrack.release();
                    audioTrack = null;
                }
                // Auto-delete audio buffer in memory
                mainHandler.post(() -> {
                    isPlaying = false;
                    statusText.setText("Deleted & Ready • " + presetNames[selectedPreset]);
                });
            }
        });
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        isRecording = false;
        isPlaying = false;
        if (countDownTimer != null) countDownTimer.cancel();
        if (audioRecord != null) {
            try { audioRecord.stop(); } catch (IllegalStateException ignored) {}
            audioRecord.release();
        }
        if (audioTrack != null) {
            try { audioTrack.stop(); } catch (IllegalStateException ignored) {}
            audioTrack.release();
        }
        executor.shutdownNow();
        if (whiteEdgeLine != null) windowManager.removeView(whiteEdgeLine);
        if (isPanelOpen && panelContainer != null) windowManager.removeView(panelContainer);
    }
}
