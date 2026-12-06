package com.academiaarcade.triviaquest;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

public class MainActivity extends AppCompatActivity {

    private static final String LATEST_RELEASE_API =
        "https://api.github.com/repos/misaramirez126-gif/trivia-quest-academia-android/releases/latest";

    private WebView webView;
    private File pendingApkFile = null;
    private String pendingVersion = null;
    private String pendingApkUrl = null;
    private String pendingNotes = null;
    private boolean pageLoaded = false;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().setStatusBarColor(Color.parseColor("#000000"));
        getWindow().setNavigationBarColor(Color.parseColor("#000000"));

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#000000"));
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setBuiltInZoomControls(false);

        webView.addJavascriptInterface(new AndroidUpdater(), "AndroidUpdater");
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                pageLoaded = true;
                maybeNotifyWebViewUpdate();
            }
        });
        webView.loadUrl("file:///android_asset/index.html");

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                webView.evaluateJavascript(
                    "(function(){var m=document.getElementById('ota-update-modal');if(m&&!m.classList.contains('hidden')){dismissOtaModal();return 'handled';}var a=document.getElementById('view-arena'),s=document.getElementById('view-summary');if((a&&!a.classList.contains('hidden'))||(s&&!s.classList.contains('hidden'))){showWorldMap();return 'handled';}return 'exit';})()",
                    value -> {
                        if (!"\"handled\"".equals(value)) {
                            setEnabled(false);
                            getOnBackPressedDispatcher().onBackPressed();
                        }
                    }
                );
            }
        });

        checkForOtaUpdate();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pendingApkFile != null && pendingApkFile.exists()) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || getPackageManager().canRequestPackageInstalls()) {
                File toInstall = pendingApkFile;
                pendingApkFile = null;
                installApk(toInstall);
            }
        }
    }

    private String getInstalledVersion() {
        try {
            PackageInfo pInfo = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pInfo.versionName != null ? pInfo.versionName : "0.0.0";
        } catch (Exception e) {
            return "0.0.0";
        }
    }

    private int compareSemver(String a, String b) {
        String[] pa = a.replaceFirst("^[vV]", "").split("\\.");
        String[] pb = b.replaceFirst("^[vV]", "").split("\\.");
        for (int i = 0; i < 3; i++) {
            int na = i < pa.length ? parseIntSafe(pa[i]) : 0;
            int nb = i < pb.length ? parseIntSafe(pb[i]) : 0;
            if (na > nb) return 1;
            if (na < nb) return -1;
        }
        return 0;
    }

    private int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return 0;
        }
    }

    private void checkForOtaUpdate() {
        new Thread(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(LATEST_RELEASE_API).openConnection();
                conn.setRequestMethod("GET");
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("User-Agent", "TriviaQuestAndroid");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);

                if (conn.getResponseCode() != 200) return;

                BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();

                JSONObject rel = new JSONObject(sb.toString());
                String tag = rel.optString("tag_name", "");
                String remoteVer = tag.replaceFirst("^[vV]", "");
                String currentVer = getInstalledVersion();

                if (compareSemver(remoteVer, currentVer) <= 0) return;

                JSONArray assets = rel.optJSONArray("assets");
                if (assets == null) return;
                String apkUrl = "";
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject asset = assets.getJSONObject(i);
                    String name = asset.optString("name", "");
                    if (name.endsWith(".apk")) {
                        apkUrl = asset.optString("browser_download_url", "");
                        break;
                    }
                }
                if (apkUrl.isEmpty()) return;

                pendingVersion = remoteVer;
                pendingApkUrl = apkUrl;
                pendingNotes = rel.optString("body", "");
                runOnUiThread(this::maybeNotifyWebViewUpdate);
            } catch (Exception ignored) {}
        }).start();
    }

    private void maybeNotifyWebViewUpdate() {
        if (!pageLoaded || pendingVersion == null || pendingApkUrl == null) return;
        try {
            String jsPayload = new JSONObject()
                .put("version", pendingVersion)
                .put("notes", pendingNotes != null ? pendingNotes : "")
                .put("apkUrl", pendingApkUrl)
                .put("isAndroid", true)
                .toString();
            webView.evaluateJavascript("if(typeof showOtaUpdatePrompt==='function'){showOtaUpdatePrompt(" + jsPayload + ");}", null);
        } catch (Exception ignored) {}
    }

    private void installApk(File apkFile) {
        Uri apkUri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", apkFile);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(apkUri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
    }

    public class AndroidUpdater {
        @JavascriptInterface
        public String getAppVersion() {
            return getInstalledVersion();
        }

        @JavascriptInterface
        public void startOtaUpdate(String apkUrl, String version) {
            new Thread(() -> {
                try {
                    File dir = new File(getExternalFilesDir(null), "updates");
                    if (!dir.exists()) dir.mkdirs();
                    File outApk = new File(dir, "trivia-quest-" + version + ".apk");
                    if (outApk.exists()) outApk.delete();

                    HttpURLConnection conn = (HttpURLConnection) new URL(apkUrl).openConnection();
                    conn.setInstanceFollowRedirects(true);
                    conn.setRequestProperty("User-Agent", "TriviaQuestAndroid");
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(30000);

                    int total = conn.getContentLength();
                    InputStream in = conn.getInputStream();
                    FileOutputStream out = new FileOutputStream(outApk);
                    byte[] buf = new byte[16384];
                    long downloaded = 0;
                    int len;
                    int lastPct = -1;

                    while ((len = in.read(buf)) != -1) {
                        out.write(buf, 0, len);
                        downloaded += len;
                        if (total > 0) {
                            int pct = (int) ((downloaded * 100L) / total);
                            if (pct != lastPct) {
                                lastPct = pct;
                                int finalPct = pct;
                                runOnUiThread(() -> webView.evaluateJavascript(
                                    "if(window.onOtaProgress)window.onOtaProgress(" + finalPct + ",'Descargando APK...');", null
                                ));
                            }
                        }
                    }
                    out.flush();
                    out.close();
                    in.close();

                    runOnUiThread(() -> {
                        webView.evaluateJavascript("if(window.onOtaProgress)window.onOtaProgress(100,'Instalando APK...');", null);
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !getPackageManager().canRequestPackageInstalls()) {
                            pendingApkFile = outApk;
                            Intent permIntent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()));
                            startActivity(permIntent);
                        } else {
                            installApk(outApk);
                        }
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> webView.evaluateJavascript(
                        "if(window.onOtaError)window.onOtaError('No se pudo descargar la actualización.');", null
                    ));
                }
            }).start();
        }
    }
}
