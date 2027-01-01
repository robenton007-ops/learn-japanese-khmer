package com.khmerjapanese.learn;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.net.URLEncoder;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {

    private WebView webView;
    private TextToSpeech tts;
    private MediaPlayer mediaPlayer;
    private volatile boolean ttsReady = false;
    private volatile String ttsStatus = "INIT";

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

        initTextToSpeech(null);

        webView.addJavascriptInterface(new AndroidTTSBridge(), "AndroidTTS");
        setContentView(webView);
        webView.loadUrl("file:///android_asset/index.html");
    }

    private void initTextToSpeech(String enginePackage) {
        if (tts != null) {
            try { tts.shutdown(); } catch (Exception ignored) {}
        }

        TextToSpeech.OnInitListener listener = status -> {
            if (status == TextToSpeech.SUCCESS && tts != null) {
                configureTtsAudio();
                int res = tryConfigureJapanese(tts);
                if (res == TextToSpeech.LANG_AVAILABLE
                        || res == TextToSpeech.LANG_COUNTRY_AVAILABLE
                        || res == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE) {
                    ttsReady = true;
                    ttsStatus = "READY";
                    notifyWebTtsStatus();
                    return;
                }

                // If default engine lacked Japanese, try Google TTS engine explicitly
                if (enginePackage == null) {
                    initTextToSpeech("com.google.android.tts");
                    return;
                }

                ttsReady = false;
                ttsStatus = (res == TextToSpeech.LANG_MISSING_DATA) ? "MISSING_DATA" : "UNSUPPORTED";
                notifyWebTtsStatus();
            } else {
                if (enginePackage == null) {
                    initTextToSpeech("com.google.android.tts");
                    return;
                }
                ttsReady = false;
                ttsStatus = "UNSUPPORTED";
                notifyWebTtsStatus();
            }
        };

        if (enginePackage != null) {
            tts = new TextToSpeech(this, listener, enginePackage);
        } else {
            tts = new TextToSpeech(this, listener);
        }
    }

    private void configureTtsAudio() {
        try {
            tts.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build());
        } catch (Exception ignored) {}
    }

    private int tryConfigureJapanese(TextToSpeech engine) {
        Locale[] candidates = new Locale[] {
            Locale.JAPAN,
            Locale.JAPANESE,
            Locale.forLanguageTag("ja-JP")
        };

        int bestResult = TextToSpeech.LANG_NOT_SUPPORTED;
        for (Locale loc : candidates) {
            int r = engine.setLanguage(loc);
            if (r >= TextToSpeech.LANG_AVAILABLE) {
                return r;
            }
            if (r == TextToSpeech.LANG_MISSING_DATA) {
                bestResult = r;
            }
        }

        try {
            Set<Voice> voices = engine.getVoices();
            if (voices != null) {
                for (Voice v : voices) {
                    if (v != null && v.getLocale() != null
                            && "ja".equalsIgnoreCase(v.getLocale().getLanguage())
                            && !v.isNetworkConnectionRequired()) {
                        engine.setVoice(v);
                        return TextToSpeech.LANG_AVAILABLE;
                    }
                }
                for (Voice v : voices) {
                    if (v != null && v.getLocale() != null
                            && "ja".equalsIgnoreCase(v.getLocale().getLanguage())) {
                        engine.setVoice(v);
                        return TextToSpeech.LANG_AVAILABLE;
                    }
                }
            }
        } catch (Exception ignored) {}

        return bestResult;
    }

    private void notifyWebTtsStatus() {
        if (webView == null) return;
        webView.post(() -> {
            String js = "if (window.onAndroidTtsStatus) window.onAndroidTtsStatus('" + ttsStatus + "');";
            webView.evaluateJavascript(js, null);
        });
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

    private void playOnlineTtsFallback(String text) {
        new Thread(() -> {
            try {
                if (mediaPlayer != null) {
                    try {
                        mediaPlayer.stop();
                        mediaPlayer.release();
                    } catch (Exception ignored) {}
                    mediaPlayer = null;
                }
                String encoded = URLEncoder.encode(text, "UTF-8");
                String url = "https://translate.google.com/translate_tts?ie=UTF-8&tl=ja&client=tw-ob&q=" + encoded;

                MediaPlayer mp = new MediaPlayer();
                mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
                Map<String, String> headers = new HashMap<>();
                headers.put("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36");
                mp.setDataSource(MainActivity.this, Uri.parse(url), headers);
                mp.setOnPreparedListener(MediaPlayer::start);
                mp.setOnCompletionListener(MediaPlayer::release);
                mp.setOnErrorListener((player, what, extra) -> {
                    try { player.release(); } catch (Exception ignored) {}
                    return true;
                });
                mediaPlayer = mp;
                mp.prepareAsync();
            } catch (Exception ignored) {}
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
            if (tts != null && ttsReady) {
                final float safeRate = rate > 0.1f ? rate : 0.95f;
                runOnUiThread(() -> {
                    try {
                        tts.setSpeechRate(safeRate);
                        int res = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jp_" + System.currentTimeMillis());
                        if (res != TextToSpeech.SUCCESS) {
                            playOnlineTtsFallback(text);
                        }
                    } catch (Exception e) {
                        playOnlineTtsFallback(text);
                    }
                });
                return "OK";
            }
            // Fallback to online TTS audio stream when offline Japanese TTS data is missing
            playOnlineTtsFallback(text);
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
            runOnUiThread(() -> {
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
            runOnUiThread(() -> {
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
            tts.stop();
            tts.shutdown();
        }
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }
}
