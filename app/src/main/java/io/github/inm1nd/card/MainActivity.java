package io.github.inm1nd.card;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.NfcAdapter;
import android.nfc.cardemulation.CardEmulation;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.core.content.FileProvider;
import androidx.webkit.WebViewAssetLoader;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One screen: the bundled card page in a WebView, plus the few things a WebView can't do on its own. */
public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";

    private WebView web;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private String apkUrl;
    private File pendingApk; // downloaded, waiting for the "install unknown apps" permission

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // The card is shown to people; the screen must not dim mid-conversation.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        WebViewAssetLoader assets = new WebViewAssetLoader.Builder()
                .addPathHandler("/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        web = new WebView(this);
        web.setBackgroundColor(0xFFEAE6DF);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return assets.shouldInterceptRequest(r.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (HOST.equals(r.getUrl().getHost())) return false;
                open(r.getUrl()); // mailto:, https:, tg: belong to their own apps
                return true;
            }
        });
        // Only our bundled page ever loads here (every other URL leaves via open()), so the bridge is not exposed to the web.
        web.addJavascriptInterface(new Bridge(), "Card");
        setContentView(web);
        web.loadUrl("https://" + HOST + "/www/index.html");
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Back from the "install unknown apps" settings screen: finish what the user started.
        if (pendingApk != null && getPackageManager().canRequestPackageInstalls()) install(pendingApk);
        if (NdefCardService.ndef != null) preferTag(true);
    }

    @Override
    protected void onPause() {
        super.onPause();
        preferTag(false);
    }

    @Override
    protected void onStop() {
        super.onStop();
        // The phone stops acting as a tag once the card is off screen.
        if (NdefCardService.ndef != null) {
            NdefCardService.ndef = null;
            emit("{\"type\":\"nfc\",\"state\":\"off\"}");
        }
    }

    /** Win over any other app (wallets) that also answers tag reads, while the card is on screen. */
    private void preferTag(boolean on) {
        NfcAdapter nfc = NfcAdapter.getDefaultAdapter(this);
        if (nfc == null) return;
        try {
            CardEmulation ce = CardEmulation.getInstance(nfc);
            if (on) ce.setPreferredService(this, new ComponentName(this, NdefCardService.class));
            else ce.unsetPreferredService(this);
        } catch (RuntimeException ignored) {
            // no HCE on this device; nfc() already told the page
        }
    }

    /** Returns on | off | disabled (NFC switched off; settings opened) | none (no NFC card emulation). */
    private String nfc(String kind, String data) {
        if ("off".equals(kind)) {
            NdefCardService.ndef = null;
            ui.post(() -> preferTag(false));
            return "off";
        }
        NfcAdapter nfc = NfcAdapter.getDefaultAdapter(this);
        if (nfc == null || !getPackageManager().hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)) return "none";
        if (!nfc.isEnabled()) {
            ui.post(() -> startActivity(new Intent(Settings.ACTION_NFC_SETTINGS)));
            return "disabled";
        }
        NdefRecord rec = "vcard".equals(kind)
                ? NdefRecord.createMime("text/vcard", data.getBytes(StandardCharsets.UTF_8))
                : NdefRecord.createUri(data);
        NdefCardService.ndef = new NdefMessage(rec).toByteArray();
        NdefCardService.onSent = () -> emit("{\"type\":\"nfc\",\"state\":\"sent\"}");
        ui.post(() -> preferTag(true));
        return "on";
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        web.evaluateJavascript("window.cardBack ? cardBack() : false", handled -> {
            if (!"true".equals(handled)) MainActivity.super.onBackPressed();
        });
    }

    private void open(Uri uri) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (ActivityNotFoundException e) {
            emit("{\"type\":\"toast\",\"text\":\"No app to open this\"}");
        }
    }

    private void emit(String json) {
        ui.post(() -> web.evaluateJavascript("window.onCard && onCard(" + json + ")", null));
    }

    private void emitError(String what, Exception e) {
        emit("{\"type\":\"update\",\"state\":\"error\",\"text\":" + JSONObject.quote(what + ": " + e.getMessage()) + "}");
    }

    private HttpURLConnection get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("User-Agent", "portfolio-card");
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setConnectTimeout(10_000);
        c.setReadTimeout(30_000);
        if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
        return c;
    }

    private static String read(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        return out.toString("UTF-8");
    }

    private File shared(String name) {
        File dir = new File(getCacheDir(), "shared");
        dir.mkdirs();
        return new File(dir, name);
    }

    private Uri uriFor(File f) {
        return FileProvider.getUriForFile(this, getPackageName() + ".files", f);
    }

    private void checkUpdate() {
        emit("{\"type\":\"update\",\"state\":\"checking\"}");
        try {
            HttpURLConnection c = get(BuildConfig.RELEASES_API);
            JSONObject rel = new JSONObject(read(c.getInputStream()));
            // Tags are v<versionCode>, so versions compare as integers.
            int latest = Integer.parseInt(rel.getString("tag_name").replaceAll("\\D", ""));
            JSONArray list = rel.getJSONArray("assets");
            apkUrl = null;
            for (int i = 0; i < list.length(); i++) {
                JSONObject a = list.getJSONObject(i);
                if (a.getString("name").endsWith(".apk")) apkUrl = a.getString("browser_download_url");
            }
            boolean newer = latest > BuildConfig.VERSION_CODE && apkUrl != null;
            emit("{\"type\":\"update\",\"state\":\"" + (newer ? "available" : "latest") + "\",\"version\":\"v" + latest
                    + "\",\"notes\":" + JSONObject.quote(rel.optString("body", "")) + "}");
        } catch (Exception e) {
            emitError("Check failed", e);
        }
    }

    private void download() {
        if (apkUrl == null) return;
        try {
            HttpURLConnection c = get(apkUrl); // follows GitHub's https redirect to the asset CDN
            long total = c.getContentLengthLong();
            File apk = shared("update.apk");
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(apk)) {
                byte[] buf = new byte[64 * 1024];
                long done = 0;
                int last = -1;
                for (int n; (n = in.read(buf)) > 0; ) {
                    out.write(buf, 0, n);
                    done += n;
                    int pct = total > 0 ? (int) (done * 100 / total) : -1;
                    if (pct != last && pct % 5 == 0) {
                        last = pct;
                        emit("{\"type\":\"update\",\"state\":\"downloading\",\"pct\":" + pct + "}");
                    }
                }
            }
            ui.post(() -> install(apk));
        } catch (Exception e) {
            emitError("Download failed", e);
        }
    }

    private void install(File apk) {
        if (!getPackageManager().canRequestPackageInstalls()) {
            pendingApk = apk;
            emit("{\"type\":\"update\",\"state\":\"permission\"}");
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            return;
        }
        pendingApk = null;
        emit("{\"type\":\"update\",\"state\":\"installing\"}");
        Intent i = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uriFor(apk), "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
    }

    private void shareCv() {
        try {
            File pdf = shared("Oleksandr-Zabolotnyi-CV.pdf");
            try (InputStream in = getAssets().open("cv.pdf"); OutputStream out = new FileOutputStream(pdf)) {
                byte[] buf = new byte[64 * 1024];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            }
            Intent send = new Intent(Intent.ACTION_SEND)
                    .setType("application/pdf")
                    .putExtra(Intent.EXTRA_STREAM, uriFor(pdf))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            ui.post(() -> startActivity(Intent.createChooser(send, "Send CV")));
        } catch (IOException e) {
            emit("{\"type\":\"toast\",\"text\":\"Could not attach the CV\"}");
        }
    }

    /** Called from card.js as window.Card.*. Runs on a WebView binder thread, so UI work is posted. */
    private class Bridge {
        @JavascriptInterface
        public String version() {
            return BuildConfig.VERSION_NAME;
        }

        @JavascriptInterface
        public void share(String text) {
            Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
            ui.post(() -> startActivity(Intent.createChooser(send, "Share")));
        }

        @JavascriptInterface
        public void shareCv() {
            io.execute(MainActivity.this::shareCv);
        }

        /** Full brightness while a QR is up, so another phone's camera reads it in a dark venue. */
        @JavascriptInterface
        public void bright(boolean on) {
            ui.post(() -> {
                WindowManager.LayoutParams lp = getWindow().getAttributes();
                lp.screenBrightness = on ? 1f : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
                getWindow().setAttributes(lp);
            });
        }

        @JavascriptInterface
        public String nfc(String kind, String data) {
            return MainActivity.this.nfc(kind, data);
        }

        @JavascriptInterface
        public void checkUpdate() {
            io.execute(MainActivity.this::checkUpdate);
        }

        @JavascriptInterface
        public void installUpdate() {
            io.execute(MainActivity.this::download);
        }
    }
}
