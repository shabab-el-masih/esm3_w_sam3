package com.hfz.ketabak;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;

public class MainActivity extends Activity {

    private WebView web;

    // ===== التسميع بالصوت: SpeechRecognizer الأصلي =====
    private SpeechRecognizer sr;
    private boolean srWanted = false;
    private boolean srAvail = false;
    private boolean srPreferOffline = true;   // جرّب أوفلاين الأول، ولو الجهاز مش فيه الحزمة يرجع أونلاين
    private int srFails = 0;
    private final Handler h = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        try { srAvail = SpeechRecognizer.isRecognitionAvailable(this); } catch (Throwable t) { srAvail = false; }

        if (Build.VERSION.SDK_INT >= 23) {
            if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 1);
            }
        }

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        if (Build.VERSION.SDK_INT >= 21) s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);

        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest r) {
                runOnUiThread(new Runnable() {
                    public void run() { r.grant(r.getResources()); }
                });
            }
        });

        web.addJavascriptInterface(new Bridge(), "EHFAZ_NATIVE");
        web.addJavascriptInterface(new SRBridge(), "EHFAZ_SR");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
        web.postDelayed(new Runnable() {
            public void run() { web.evaluateJavascript("window.EHFAZ_APP=true;", null); }
        }, 300);
    }

    private String keyPath(String key) {
        return key.replace(":", "_").replace("/", "_");
    }

    private File audioDir() {
        File d = new File(getFilesDir(), "audio");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** الجسر اللي البرنامج بيستخدمه: EHFAZ_DL / EHFAZ_LOCAL */
    public class Bridge {
        @JavascriptInterface
        public void EHFAZ_DL(final String key, final String url) {
            new Thread(new Runnable() {
                public void run() {
                    HttpURLConnection c = null;
                    File tmp = new File(audioDir(), keyPath(key) + ".part");
                    File out = new File(audioDir(), keyPath(key) + ".bin");
                    try {
                        c = (HttpURLConnection) new URL(url).openConnection();
                        c.setConnectTimeout(20000);
                        c.setReadTimeout(30000);
                        c.connect();
                        int total = c.getContentLength();
                        InputStream in = c.getInputStream();
                        FileOutputStream fo = new FileOutputStream(tmp);
                        byte[] buf = new byte[16384];
                        int n, done = 0, lastPct = -1;
                        while ((n = in.read(buf)) > 0) {
                            fo.write(buf, 0, n);
                            done += n;
                            if (total > 0) {
                                int pct = (int) (done * 100L / total);
                                if (pct != lastPct) { lastPct = pct; progress(key, pct); }
                            }
                        }
                        fo.close(); in.close();
                        if (out.exists()) out.delete();
                        tmp.renameTo(out);
                        done2(key, true, out.length());
                    } catch (Exception e) {
                        try { if (tmp.exists()) tmp.delete(); } catch (Exception e2) {}
                        done2(key, false, 0);
                    } finally {
                        if (c != null) c.disconnect();
                    }
                }
            }).start();
        }

        @JavascriptInterface
        public String EHFAZ_LOCAL(String key) {
            File f = new File(audioDir(), keyPath(key) + ".bin");
            if (f.exists() && f.length() > 1000) return "file://" + f.getAbsolutePath();
            return "";
        }
    }

    // ================= التسميع بالصوت =================

    /** جسر الصوت: EHFAZ_SR.available() / .start() / .stop() */
    public class SRBridge {
        @JavascriptInterface
        public boolean available() {
            return srAvail;
        }

        @JavascriptInterface
        public void start() {
            runOnUiThread(new Runnable() {
                public void run() { srStart(); }
            });
        }

        @JavascriptInterface
        public void stop() {
            runOnUiThread(new Runnable() {
                public void run() { srStop(); }
            });
        }
    }

    private boolean hasMicPermission() {
        if (Build.VERSION.SDK_INT < 23) return true;
        return checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private void srStart() {
        srWanted = true;
        srFails = 0;
        if (!srAvail) { srEmit("error", "no-language", null); srWanted = false; return; }
        if (!hasMicPermission()) {
            if (Build.VERSION.SDK_INT >= 23) {
                requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 2);
            }
            return;
        }
        srListen();
    }

    private void srListen() {
        if (!srWanted) return;
        try {
            if (sr == null) {
                sr = SpeechRecognizer.createSpeechRecognizer(this);
                sr.setRecognitionListener(new L());
            }
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-EG");
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-EG");
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
            i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, srPreferOffline);
            sr.startListening(i);
            srEmit("ready", null, null);
        } catch (Throwable t) {
            srEmit("error", "audio", null);
        }
    }

    private void srRestart(long ms) {
        h.postDelayed(new Runnable() {
            public void run() { srListen(); }
        }, ms);
    }

    private void srStop() {
        srWanted = false;
        h.removeCallbacksAndMessages(null);
        try { if (sr != null) { sr.cancel(); sr.destroy(); } } catch (Throwable t) {}
        sr = null;
    }

    private void srEmit(final String type, final String code, final String text) {
        final String js;
        try {
            JSONObject o = new JSONObject();
            o.put("type", type);
            if (code != null) o.put("code", code);
            if (text != null) o.put("text", text);
            js = "window.EHFAZ_SR_ON&&window.EHFAZ_SR_ON(" + o.toString() + ");";
        } catch (Throwable t) { return; }
        runOnUiThread(new Runnable() {
            public void run() {
                try { web.evaluateJavascript(js, null); } catch (Throwable t) {}
            }
        });
    }

    private class L implements RecognitionListener {
        public void onReadyForSpeech(Bundle p) {}
        public void onBeginningOfSpeech() {}
        public void onRmsChanged(float v) {}
        public void onBufferReceived(byte[] b) {}
        public void onEndOfSpeech() {}

        public void onPartialResults(Bundle p) {
            ArrayList<String> r = p == null ? null : p.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (r != null && r.size() > 0 && r.get(0) != null && r.get(0).length() > 0) {
                srEmit("partial", null, r.get(0));
            }
        }

        public void onResults(Bundle p) {
            srFails = 0;
            ArrayList<String> r = p == null ? null : p.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (r != null && r.size() > 0 && r.get(0) != null) {
                srEmit("final", null, r.get(0));
            }
            if (srWanted) srRestart(120);
        }

        public void onError(int code) {
            switch (code) {
                case SpeechRecognizer.ERROR_NO_MATCH:
                case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                    if (srWanted) srRestart(250);
                    return;
                case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                    if (srWanted) srRestart(600);
                    return;
                case SpeechRecognizer.ERROR_CLIENT:
                    srFails++;
                    if (srWanted && srFails < 6) { srRestart(400); return; }
                    srEmit("error", "audio", null);
                    srStop();
                    return;
                case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                    srEmit("error", "no-permission", null);
                    srStop();
                    return;
                case SpeechRecognizer.ERROR_AUDIO:
                    srEmit("error", "audio", null);
                    srStop();
                    return;
                case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED:
                    srEmit("error", "no-language", null);
                    srStop();
                    return;
                case SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE:
                    if (srPreferOffline) {          // الجهاز مش فيه حزمة أوفلاين → نجرّب أونلاين
                        srPreferOffline = false;
                        srFails++;
                        if (srWanted && srFails < 3) { srRestart(150); return; }
                    }
                    srEmit("error", "no-language", null);
                    srStop();
                    return;
                case SpeechRecognizer.ERROR_NETWORK:
                case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                case SpeechRecognizer.ERROR_SERVER:
                case SpeechRecognizer.ERROR_SERVER_DISCONNECTED:
                    if (srPreferOffline) {              // كان بيحاول أوفلاين → يجرّب أونلاين
                        srPreferOffline = false;
                        srFails++;
                        if (srWanted && srFails < 3) { srRestart(150); return; }
                    }
                    srEmit("error", "network", null);
                    srStop();
                    return;
                case SpeechRecognizer.ERROR_TOO_MANY_REQUESTS:
                    if (srWanted) srRestart(800);
                    return;
                default:
                    srFails++;
                    if (srWanted && srFails < 3) { srRestart(400); return; }
                    srEmit("error", "audio", null);
                    srStop();
                    return;
            }
        }

        public void onEvent(int t, Bundle p) {}
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        boolean granted = res != null && res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
        if (req == 2) {
            if (granted) srListen();
            else { srEmit("error", "no-permission", null); srWanted = false; }
        }
    }

    private void progress(final String key, final int pct) {
        runOnUiThread(new Runnable() {
            public void run() {
                web.evaluateJavascript("window.EHFAZ_DL_PROGRESS&&EHFAZ_DL_PROGRESS('" + key + "'," + pct + ");", null);
            }
        });
    }

    private void done2(final String key, final boolean ok, final long bytes) {
        runOnUiThread(new Runnable() {
            public void run() {
                web.evaluateJavascript("window.EHFAZ_DL_DONE&&EHFAZ_DL_DONE('" + key + "'," + ok + "," + bytes + ");", null);
            }
        });
    }

    @Override
    protected void onDestroy() {
        srStop();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}
