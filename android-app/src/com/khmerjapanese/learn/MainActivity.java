package com.khmerjapanese.learn;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Insets;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.Set;

public class MainActivity extends Activity {

    private WebView webView;
    private TextToSpeech tts;
    private MediaPlayer mediaPlayer;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile boolean ttsReady = false;
    private volatile String ttsStatus = "INIT";
    private volatile String lastText = "";
    private volatile float lastRate = 0.95f;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        webView = new WebView(this);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setBuiltInZoomControls(false);
        settings.setMediaPlaybackRequiresUserGesture(false);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                notifyWebTtsStatus();
            }
        });
        webView.setWebChromeClient(new WebChromeClient());

        initTextToSpeech("com.google.android.tts");

        webView.addJavascriptInterface(new AndroidTTSBridge(), "AndroidTTS");

        Window window = getWindow();
        if (Build.VERSION.SDK_INT < 35) {
            window.setStatusBarColor(Color.parseColor("#BE123C"));
            window.setNavigationBarColor(Color.WHITE);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                controller.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
                controller.setSystemBarsAppearance(
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                );
            }
        }

        LinearLayout rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setBackgroundColor(Color.parseColor("#BE123C"));

        final View statusSpacer = new View(this);
        statusSpacer.setBackgroundColor(Color.parseColor("#BE123C"));
        rootLayout.addView(statusSpacer, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0
        ));

        LinearLayout.LayoutParams webParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f
        );
        rootLayout.addView(webView, webParams);

        final View navSpacer = new View(this);
        navSpacer.setBackgroundColor(Color.WHITE);
        rootLayout.addView(navSpacer, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0
        ));

        rootLayout.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = 0;
            int bottom = 0;
            int left = 0;
            int right = 0;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                Insets ime = insets.getInsets(WindowInsets.Type.ime());
                top = bars.top;
                bottom = Math.max(bars.bottom, ime.bottom);
                left = bars.left;
                right = bars.right;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
                left = insets.getSystemWindowInsetLeft();
                right = insets.getSystemWindowInsetRight();
            }

            ViewGroup.LayoutParams topLp = statusSpacer.getLayoutParams();
            if (topLp.height != top) {
                topLp.height = top;
                statusSpacer.setLayoutParams(topLp);
            }
            ViewGroup.LayoutParams botLp = navSpacer.getLayoutParams();
            if (botLp.height != bottom) {
                botLp.height = bottom;
                navSpacer.setLayoutParams(botLp);
            }
            rootLayout.setPadding(left, 0, right, 0);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                return WindowInsets.CONSUMED;
            }
            return insets.consumeSystemWindowInsets();
        });

        setContentView(rootLayout);
        rootLayout.requestApplyInsets();
        webView.loadUrl("file:///android_asset/index.html");
    }

    private void initTextToSpeech(String enginePackage) {
        final TextToSpeech oldTts = this.tts;
        if (oldTts != null) {
            mainHandler.post(() -> {
                try { oldTts.shutdown(); } catch (Exception ignored) {}
            });
        }

        final TextToSpeech[] holder = new TextToSpeech[1];
        TextToSpeech.OnInitListener listener = status -> {
            TextToSpeech engine = holder[0];
            if (status == TextToSpeech.SUCCESS && engine != null) {
                configureTtsAudio(engine);
                attachUtteranceListener(engine);
                int res = tryConfigureJapanese(engine);
                if (res >= TextToSpeech.LANG_AVAILABLE) {
                    tts = engine;
                    ttsReady = true;
                    ttsStatus = "READY";
                    notifyWebTtsStatus();
                    return;
                }

                if ("com.google.android.tts".equals(enginePackage)) {
                    mainHandler.post(() -> initTextToSpeech(null));
                    return;
                }

                tts = engine;
                ttsReady = false;
                ttsStatus = (res == TextToSpeech.LANG_MISSING_DATA) ? "MISSING_DATA" : "UNSUPPORTED";
                notifyWebTtsStatus();
            } else {
                if ("com.google.android.tts".equals(enginePackage)) {
                    mainHandler.post(() -> initTextToSpeech(null));
                    return;
                }
                ttsReady = false;
                ttsStatus = "UNSUPPORTED";
                notifyWebTtsStatus();
            }
        };

        if (enginePackage != null) {
            holder[0] = new TextToSpeech(this, listener, enginePackage);
        } else {
            holder[0] = new TextToSpeech(this, listener);
        }
        this.tts = holder[0];
    }

    private void configureTtsAudio(TextToSpeech engine) {
        try {
            engine.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build());
        } catch (Exception ignored) {}
    }

    private void attachUtteranceListener(TextToSpeech engine) {
        engine.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override
            public void onStart(String utteranceId) {}

            @Override
            public void onDone(String utteranceId) {}

            @Override
            public void onError(String utteranceId) {
                ttsReady = false;
                ttsStatus = "MISSING_DATA";
                notifyWebTtsStatus();
                playOnlineTtsFallback(lastText, lastRate);
            }

            @Override
            public void onError(String utteranceId, int errorCode) {
                ttsReady = false;
                ttsStatus = "MISSING_DATA";
                notifyWebTtsStatus();
                playOnlineTtsFallback(lastText, lastRate);
            }
        });
    }

    private int tryConfigureJapanese(TextToSpeech engine) {
        try {
            Set<Voice> voices = engine.getVoices();
            if (voices != null) {
                // First pass: look for a genuinely installed offline Japanese voice
                for (Voice v : voices) {
                    if (v != null && v.getLocale() != null
                            && "ja".equalsIgnoreCase(v.getLocale().getLanguage())
                            && !v.isNetworkConnectionRequired()) {
                        Set<String> features = v.getFeatures();
                        boolean notInstalled = (features != null && features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED));
                        if (!notInstalled) {
                            engine.setVoice(v);
                            return TextToSpeech.LANG_AVAILABLE;
                        }
                    }
                }
            }
        } catch (Exception ignored) {}

        // Second pass: only trust setLanguage if engine reports available AND has no notInstalled flag
        Locale[] candidates = new Locale[] {
            Locale.JAPAN,
            Locale.JAPANESE,
            Locale.forLanguageTag("ja-JP")
        };

        for (Locale loc : candidates) {
            int r = engine.setLanguage(loc);
            if (r >= TextToSpeech.LANG_AVAILABLE) {
                try {
                    Voice active = engine.getVoice();
                    if (active != null && active.getFeatures() != null
                            && active.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) {
                        return TextToSpeech.LANG_MISSING_DATA;
                    }
                    if (active != null && active.isNetworkConnectionRequired()) {
                        return TextToSpeech.LANG_MISSING_DATA;
                    }
                } catch (Exception ignored) {}
                return r;
            }
        }

        return TextToSpeech.LANG_MISSING_DATA;
    }

    private void notifyWebTtsStatus() {
        if (webView == null) return;
        webView.post(() -> {
            String js = "if (window.onAndroidTtsStatus) window.onAndroidTtsStatus('" + ttsStatus + "');";
            webView.evaluateJavascript(js, null);
        });
    }

    private void notifyWebAudioError(String msg) {
        if (webView == null) return;
        final String safe = msg.replace("'", "\\'");
        webView.post(() -> webView.evaluateJavascript("if (window.onAndroidAudioError) window.onAndroidAudioError('" + safe + "');", null));
    }

    private boolean isMediaMuted() {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                return am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private String sha256Short(String input) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] hash = md.digest(input.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            sb.append(String.format("%02x", hash[i]));
        }
        return sb.toString();
    }

    private void playLocalMp3(File mp3File, float rate) {
        mainHandler.post(() -> {
            try {
                if (mediaPlayer != null) {
                    try {
                        if (mediaPlayer.isPlaying()) mediaPlayer.stop();
                        mediaPlayer.release();
                    } catch (Exception ignored) {}
                    mediaPlayer = null;
                }
                MediaPlayer mp = new MediaPlayer();
                mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
                mp.setDataSource(mp3File.getAbsolutePath());
                mp.prepare();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Math.abs(rate - 1.0f) > 0.05f) {
                    try {
                        PlaybackParams params = mp.getPlaybackParams();
                        params.setSpeed(rate);
                        mp.setPlaybackParams(params);
                    } catch (Exception ignored) {}
                }
                mp.setOnCompletionListener(player -> {
                    if (mediaPlayer == player) mediaPlayer = null;
                    try { player.release(); } catch (Exception ignored) {}
                });
                mp.setOnErrorListener((player, what, extra) -> {
                    if (mediaPlayer == player) mediaPlayer = null;
                    try { player.release(); } catch (Exception ignored) {}
                    notifyWebAudioError("មិនអាចចាក់ឯកសារសំឡេងបានទេ");
                    return true;
                });
                mediaPlayer = mp;
                mp.start();
            } catch (Exception e) {
                notifyWebAudioError("កំហុសក្នុងការចាក់សំឡេង៖ " + e.getMessage());
            }
        });
    }

    private void playOnlineTtsFallback(String text, float rate) {
        if (text == null || text.trim().isEmpty()) return;
        new Thread(() -> {
            try {
                String key = sha256Short(text);
                File cacheDir = new File(getCacheDir(), "tts_cache");
                if (!cacheDir.exists()) cacheDir.mkdirs();
                File mp3File = new File(cacheDir, "jp_" + key + ".mp3");

                if (!mp3File.exists() || mp3File.length() < 200) {
                    String encoded = URLEncoder.encode(text, "UTF-8").replace("+", "%20");
                    String urlStr = "https://translate.google.com/translate_tts?ie=UTF-8&tl=ja&client=tw-ob&q=" + encoded;
                    HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
                    conn.setRequestMethod("GET");
                    conn.setConnectTimeout(8000);
                    conn.setReadTimeout(8000);
                    conn.setInstanceFollowRedirects(true);
                    conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36");

                    int code = conn.getResponseCode();
                    if (code != 200) {
                        conn.disconnect();
                        notifyWebAudioError("មិនអាចទាញសំឡេងតាមអ៊ីនធឺណិតបានទេ (HTTP " + code + ")");
                        return;
                    }

                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    try (InputStream is = conn.getInputStream()) {
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = is.read(buf)) != -1) {
                            baos.write(buf, 0, n);
                        }
                    }
                    conn.disconnect();

                    byte[] audioBytes = baos.toByteArray();
                    if (audioBytes.length < 200) {
                        notifyWebAudioError("ទិន្នន័យសំឡេងមិនគ្រប់គ្រាន់");
                        return;
                    }

                    try (FileOutputStream fos = new FileOutputStream(mp3File)) {
                        fos.write(audioBytes);
                    }
                }

                playLocalMp3(mp3File, rate);
            } catch (Exception e) {
                notifyWebAudioError("សូមភ្ជាប់អ៊ីនធឺណិត ឬដំឡើងសំឡេងជប៉ុន Offline");
            }
        }).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!ttsReady && tts != null) {
            int res = tryConfigureJapanese(tts);
            if (res >= TextToSpeech.LANG_AVAILABLE) {
                ttsReady = true;
                ttsStatus = "READY";
                notifyWebTtsStatus();
            }
        }
    }

    private class AndroidTTSBridge {
        @JavascriptInterface
        public String speak(String text, float rate) {
            if (text == null || text.trim().isEmpty()) {
                return "EMPTY";
            }
            if (isMediaMuted()) {
                return "MUTED";
            }
            final float safeRate = (rate >= 0.4f && rate <= 1.5f) ? rate : 0.95f;
            lastText = text;
            lastRate = safeRate;

            if (tts != null && ttsReady) {
                mainHandler.post(() -> {
                    try {
                        tts.setSpeechRate(safeRate);
                        int res = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jp_" + System.currentTimeMillis());
                        if (res != TextToSpeech.SUCCESS) {
                            playOnlineTtsFallback(text, safeRate);
                        }
                    } catch (Exception e) {
                        playOnlineTtsFallback(text, safeRate);
                    }
                });
                return "OK";
            }

            playOnlineTtsFallback(text, safeRate);
            return ttsStatus;
        }

        @JavascriptInterface
        public String getStatus() {
            return ttsStatus;
        }

        @JavascriptInterface
        public boolean isReady() {
            return ttsReady;
        }

        @JavascriptInterface
        public void installJapaneseVoice() {
            mainHandler.post(() -> {
                try {
                    Intent installIntent = new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA);
                    startActivity(installIntent);
                } catch (Exception e) {
                    openTTSSettings();
                }
            });
        }

        @JavascriptInterface
        public void openTTSSettings() {
            mainHandler.post(() -> {
                try {
                    Intent intent = new Intent("com.android.settings.TTS_SETTINGS");
                    intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(intent);
                } catch (Exception ignored) {}
            });
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (mediaPlayer != null) {
            try { mediaPlayer.release(); } catch (Exception ignored) {}
        }
        if (tts != null) {
            try {
                tts.stop();
                tts.shutdown();
            } catch (Exception ignored) {}
        }
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }
}
