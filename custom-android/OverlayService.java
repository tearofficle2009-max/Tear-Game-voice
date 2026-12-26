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
import android.media.PlaybackParams;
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
    private WindowManager wm;
    private View lineView;
    private LinearLayout panel;
    private TextView statusTv, lockTv, durTv, pitchTv, onOffTv;
    private WindowManager.LayoutParams lineLp, panelLp;
    private int sw = 1080, sh = 2400, preset = 0, sec = 10;
    private float pitchOff = 0f;
    private boolean open = false, rec = false, play = false, on = true, locked = false;

    private final String[] names = {"Girl", "Robot", "Cry", "Woman", "Boy", "Man", "Child", "Orig"};
    private final float[] pitches = {1.22f, 0.96f, 1.18f, 1.06f, 1.12f, 0.80f, 1.32f, 1.00f};

    private AudioRecord ar;
    private AudioTrack at;
    private CountDownTimer timer;
    private ByteArrayOutputStream pcmOut;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics dm = new DisplayMetrics();
        if (wm != null && wm.getDefaultDisplay() != null) {
            wm.getDefaultDisplay().getMetrics(dm);
            sw = dm.widthPixels; sh = dm.heightPixels;
        }
        int type = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        lineView = new View(this);
        GradientDrawable lBg = new GradientDrawable();
        lBg.setColor(Color.WHITE); lBg.setCornerRadius(16f);
        lineView.setBackground(lBg);

        lineLp = new WindowManager.LayoutParams(14, 125, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        lineLp.gravity = Gravity.TOP | Gravity.START;
        lineLp.x = Math.max(0, sw - 20); lineLp.y = Math.max(80, sh / 3);

        lineView.setOnTouchListener(new View.OnTouchListener() {
            int sx, sy; float dx0, dy0; boolean drag;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    sx = lineLp.x; sy = lineLp.y; dx0 = e.getRawX(); dy0 = e.getRawY(); drag = false; return true;
                } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                    if (locked) return true;
                    int dx = (int) (e.getRawX() - dx0), dy = (int) (e.getRawY() - dy0);
                    if (Math.abs(dx) > 8 || Math.abs(dy) > 8) drag = true;
                    lineLp.x = Math.max(0, Math.min(Math.max(0, sw - 14), sx + dx));
                    lineLp.y = Math.max(20, Math.min(Math.max(20, sh - 140), sy + dy));
                    wm.updateViewLayout(lineView, lineLp); return true;
                } else if (e.getAction() == MotionEvent.ACTION_UP) {
                    if (!drag) togglePanel(); return true;
                }
                return false;
            }
        });

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(10, 8, 10, 9);
        GradientDrawable pBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#F20A1026"), Color.parseColor("#F21A1038")});
        pBg.setCornerRadius(14f); pBg.setStroke(2, Color.parseColor("#8B5CF6"));
        panel.setBackground(pBg);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("VoxMod"); title.setTextColor(Color.WHITE); title.setTextSize(10f);
        title.setTypeface(null, Typeface.BOLD);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        head.setOnTouchListener(new View.OnTouchListener() {
            int sx, sy; float dx0, dy0;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (locked) return false;
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    sx = panelLp.x; sy = panelLp.y; dx0 = e.getRawX(); dy0 = e.getRawY(); return true;
                } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                    panelLp.x = Math.max(0, Math.min(Math.max(0, sw - panelLp.width), sx + (int)(e.getRawX() - dx0)));
                    panelLp.y = Math.max(20, Math.min(Math.max(20, sh - 320), sy + (int)(e.getRawY() - dy0)));
                    wm.updateViewLayout(panel, panelLp); return true;
                }
                return false;
            }
        });

        lockTv = new TextView(this); lockTv.setText("🔓"); lockTv.setTextSize(10.5f); lockTv.setPadding(6, 2, 6, 2);
        lockTv.setOnClickListener(v -> { locked = !locked; lockTv.setText(locked ? "🔒" : "🔓"); });

        TextView xTv = new TextView(this); xTv.setText("✕"); xTv.setTextColor(Color.WHITE);
        xTv.setTextSize(10.5f); xTv.setPadding(6, 2, 2, 2);
        xTv.setOnClickListener(v -> togglePanel());

        head.addView(title); head.addView(lockTv); head.addView(xTv);
        panel.addView(head);

        statusTv = new TextView(this);
        statusTv.setTextColor(Color.parseColor("#67E8F9")); statusTv.setTextSize(8.5f);
        updateStatus();
        panel.addView(statusTv);

        LinearLayout body = new LinearLayout(this);
        body.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = 5; body.setLayoutParams(bLp);

        TextView mic = new TextView(this);
        mic.setText("🎙️"); mic.setTextSize(16f); mic.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(62, 62);
        mic.setLayoutParams(mLp);
        GradientDrawable mBg = new GradientDrawable();
        mBg.setShape(GradientDrawable.OVAL); mBg.setColor(Color.parseColor("#111827")); mBg.setStroke(3, Color.parseColor("#EC4899"));
        mic.setBackground(mBg);
        mic.setOnClickListener(v -> {
            if (play) stopPlay();
            else if (!rec) startRec();
            else stopRecAndPlay();
        });

        GridLayout grid = new GridLayout(this); grid.setColumnCount(2);
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        gLp.leftMargin = 6; grid.setLayoutParams(gLp);

        final TextView[] btns = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView b = new TextView(this);
            b.setText(names[i]); b.setTextColor(Color.WHITE); b.setTextSize(8f);
            b.setTypeface(null, Typeface.BOLD); b.setGravity(Gravity.CENTER); b.setPadding(3, 5, 3, 5);
            GridLayout.LayoutParams gl = new GridLayout.LayoutParams();
            gl.width = 0; gl.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); gl.setMargins(2, 2, 2, 2);
            b.setLayoutParams(gl);
            b.setOnClickListener(v -> { preset = idx; pitchOff = 0f; stylePresets(btns); updatePitch(); updateStatus(); });
            btns[i] = b; grid.addView(b);
        }
        stylePresets(btns);
        body.addView(mic); body.addView(grid);
        panel.addView(body);

        LinearLayout foot = new LinearLayout(this);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = 5; foot.setLayoutParams(fLp);

        durTv = chip(sec + "s");
        durTv.setOnClickListener(v -> { sec = (sec == 10) ? 5 : 10; durTv.setText(sec + "s"); updateStatus(); });

        TextView minus = chip("-");
        minus.setOnClickListener(v -> { pitchOff = Math.max(-0.20f, pitchOff - 0.04f); updatePitch(); });

        pitchTv = new TextView(this);
        pitchTv.setTextColor(Color.parseColor("#CBD5E1")); pitchTv.setTextSize(8f); pitchTv.setGravity(Gravity.CENTER);
        pitchTv.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        updatePitch();

        TextView plus = chip("+");
        plus.setOnClickListener(v -> { pitchOff = Math.min(0.20f, pitchOff + 0.04f); updatePitch(); });

        onOffTv = chip("ON");
        styleOnOff();
        onOffTv.setOnClickListener(v -> { on = !on; styleOnOff(); });

        foot.addView(durTv); foot.addView(minus); foot.addView(pitchTv); foot.addView(plus); foot.addView(onOffTv);
        panel.addView(foot);

        int pw = Math.max(280, (int) (sw * 0.35));
        panelLp = new WindowManager.LayoutParams(pw, WindowManager.LayoutParams.WRAP_CONTENT,
                type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        panelLp.gravity = Gravity.TOP | Gravity.START;
        panelLp.x = Math.max(10, sw - pw - 22); panelLp.y = 220;

        wm.addView(lineView, lineLp);
    }

    private TextView chip(String t) {
        TextView tv = new TextView(this);
        tv.setText(t); tv.setTextColor(Color.WHITE); tv.setTextSize(8.5f);
        tv.setTypeface(null, Typeface.BOLD); tv.setPadding(8, 3, 8, 3);
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.parseColor("#1E293B")); d.setCornerRadius(7f); d.setStroke(1, Color.parseColor("#475569"));
        tv.setBackground(d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = 3; tv.setLayoutParams(lp);
        return tv;
    }

    private void updateStatus() { statusTv.setText("Ready (" + sec + "s) • " + names[preset]); }
    private void updatePitch() { pitchTv.setText(String.format("%.2fx", effPitch())); }
    private float effPitch() { return Math.max(0.65f, Math.min(1.50f, pitches[preset] + pitchOff)); }

    private void stylePresets(TextView[] btns) {
        for (int i = 0; i < btns.length; i++) {
            GradientDrawable d = new GradientDrawable(); d.setCornerRadius(8f);
            if (i == preset) { d.setColor(Color.parseColor("#3322D3EE")); d.setStroke(2, Color.parseColor("#22D3EE")); }
            else { d.setColor(Color.parseColor("#CC111936")); d.setStroke(1, Color.parseColor("#558B5CF6")); }
            btns[i].setBackground(d);
        }
    }

    private void styleOnOff() {
        GradientDrawable d = new GradientDrawable(); d.setCornerRadius(99f);
        onOffTv.setText(on ? "ON" : "OFF");
        d.setColor(Color.parseColor(on ? "#0EA5E9" : "#475569"));
        onOffTv.setBackground(d);
    }

    private void togglePanel() {
        if (!open) {
            panelLp.x = Math.max(10, Math.min(Math.max(0, sw - panelLp.width), lineLp.x - panelLp.width / 2));
            panelLp.y = Math.max(20, Math.min(Math.max(20, sh - 320), lineLp.y - 45));
            wm.addView(panel, panelLp); open = true;
        } else {
            wm.removeView(panel); open = false;
        }
    }

    private void startRec() {
        int min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) { statusTv.setText("Mic error"); return; }
        try {
            ar = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 2);
            if (ar.getState() != AudioRecord.STATE_INITIALIZED) { statusTv.setText("Mic perm"); return; }
        } catch (SecurityException | IllegalArgumentException e) { statusTv.setText("Mic perm"); return; }

        pcmOut = new ByteArrayOutputStream(); rec = true; ar.startRecording();
        exec.execute(() -> {
            byte[] buf = new byte[min];
            while (rec && ar != null) {
                int r = ar.read(buf, 0, buf.length);
                if (r > 0) synchronized (pcmOut) { pcmOut.write(buf, 0, r); }
            }
        });
        timer = new CountDownTimer(sec * 1000L, 100) {
            @Override public void onTick(long ms) { statusTv.setText(String.format("Rec %.1fs", ms / 1000f)); }
            @Override public void onFinish() { stopRecAndPlay(); }
        }.start();
    }

    private void stopRecAndPlay() {
        if (timer != null) { timer.cancel(); timer = null; }
        rec = false;
        if (ar != null) { try { ar.stop(); } catch (Exception ignored) {} ar.release(); ar = null; }
        byte[] data;
        synchronized (pcmOut) { data = pcmOut.toByteArray(); pcmOut.reset(); }
        if (data.length == 0) { statusTv.setText("Empty • Del"); return; }
        playAndDel(data);
    }

    private void stopPlay() {
        if (at != null) { try { at.stop(); } catch (Exception ignored) {} at.release(); at = null; }
        play = false; statusTv.setText("Stopped • Del");
    }

    private byte[] effect(byte[] src, int idx) {
        if (src.length < 4) return src;
        byte[] out = src.clone();
        if (idx == 0) {
            // Girl: gentle high-frequency lift + soft tail
            int d = (int) (SAMPLE_RATE * 0.06f) * 2;
            for (int i = 2; i < out.length - 1; i += 2) {
                short c = (short) ((src[i + 1] << 8) | (src[i] & 0xFF));
                short prevS = (short) ((src[i - 1] << 8) | (src[i - 2] & 0xFF));
                int v = c + (int) ((c - prevS) * 0.25f);
                if (i >= d) {
                    short echoS = (short) ((src[i - d + 1] << 8) | (src[i - d] & 0xFF));
                    v += (int) (echoS * 0.12f);
                }
                v = clamp(v);
                out[i] = (byte) (v & 0xFF); out[i + 1] = (byte) ((v >> 8) & 0xFF);
            }
        } else if (idx == 1) {
            double w = 2.0 * Math.PI * 190.0 / SAMPLE_RATE;
            for (int i = 0, n = 0; i < out.length - 1; i += 2, n++) {
                short s = (short) ((out[i + 1] << 8) | (out[i] & 0xFF));
                int v = clamp((int) (s * (0.65 + 0.35 * Math.sin(w * n))));
                out[i] = (byte) (v & 0xFF); out[i + 1] = (byte) ((v >> 8) & 0xFF);
            }
        } else if (idx == 2) {
            double w = 2.0 * Math.PI * 6.2 / SAMPLE_RATE;
            int d = (int) (SAMPLE_RATE * 0.11f) * 2;
            for (int i = 0, n = 0; i < out.length - 1; i += 2, n++) {
                short s = (short) ((out[i + 1] << 8) | (out[i] & 0xFF));
                int v = (int) (s * (0.78 + 0.22 * Math.sin(w * n)));
                if (i >= d) {
                    short p = (short) ((src[i - d + 1] << 8) | (src[i - d] & 0xFF));
                    v += (int) (p * 0.18f);
                }
                v = clamp(v);
                out[i] = (byte) (v & 0xFF); out[i + 1] = (byte) ((v >> 8) & 0xFF);
            }
        }
        return out;
    }

    private int clamp(int v) { return Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, v)); }

    private void playAndDel(byte[] pcm) {
        play = true;
        final float pVal = on ? effPitch() : 1.0f;
        final int eIdx = on ? preset : 7;
        statusTv.setText("Play (" + names[eIdx] + ")...");
        exec.execute(() -> {
            try {
                AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
                if (am != null) {
                    am.setMode(AudioManager.MODE_NORMAL);
                    am.setSpeakerphoneOn(true);
                    int maxV = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                    int curV = am.getStreamVolume(AudioManager.STREAM_MUSIC);
                    if (curV < maxV / 2) {
                        am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.min(maxV, (int)(maxV * 0.85)), 0);
                    }
                }
                byte[] d = effect(pcm, eIdx);
                int minB = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
                at = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                        .setAudioFormat(new AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(SAMPLE_RATE)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setBufferSizeInBytes(Math.max(minB, d.length))
                        .setTransferMode(AudioTrack.MODE_STREAM).build();

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    PlaybackParams pp = new PlaybackParams();
                    pp.setPitch(pVal);
                    pp.setSpeed(1.0f);
                    at.setPlaybackParams(pp);
                }
                at.play();
                at.write(d, 0, d.length);
                long ms = (long) ((d.length / 2.0 / SAMPLE_RATE) * 1000L) + 180L;
                Thread.sleep(Math.min(12000L, Math.max(250L, ms)));
            } catch (Exception ignored) {
            } finally {
                if (at != null) { try { at.stop(); } catch (Exception ignored) {} at.release(); at = null; }
                ui.post(() -> { play = false; statusTv.setText("Del • " + names[preset]); });
            }
        });
    }

    @Override public void onDestroy() {
        super.onDestroy();
        rec = false; play = false;
        if (timer != null) timer.cancel();
        if (ar != null) { try { ar.stop(); } catch (Exception ignored) {} ar.release(); }
        if (at != null) { try { at.stop(); } catch (Exception ignored) {} at.release(); }
        exec.shutdownNow();
        if (lineView != null) wm.removeView(lineView);
        if (open && panel != null) wm.removeView(panel);
    }
}
