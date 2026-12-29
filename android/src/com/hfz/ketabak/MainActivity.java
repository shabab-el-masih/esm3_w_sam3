package com.hfz.ketabak;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class MainActivity extends Activity {

    private WebView web;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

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
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}
