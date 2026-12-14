package app.bocado;

import android.Manifest;
import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;

/** Muestra la app web empaquetada (index.html) y la conecta con widgets, avisos y archivos. */
public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";
    private static final String URL = "https://" + HOST + "/index.html";
    private static final int RC_FILE = 1, RC_SAVE = 2, RC_NOTIF = 3;
    private static WeakReference<MainActivity> live;

    private WebView web;
    private boolean loaded, waitNotif;
    private ValueCallback<Uri[]> fileCb;
    private String saveText;

    /** Pide a la app web que recoja los vasos sumados desde un widget o un aviso. */
    static void pull() {
        MainActivity a = live == null ? null : live.get();
        if (a != null) a.runOnUiThread(() -> a.js("window.nativePull&&nativePull()"));
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        live = new WeakReference<>(this);
        Rx.channel(this);
        web = new WebView(this);
        web.setBackgroundColor(getColor(R.color.green));
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        web.addJavascriptInterface(new Bridge(), "BocadoNative");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (!HOST.equals(u.getHost())) return null;
                String p = u.getPath();
                if (p == null || p.equals("/")) p = "/index.html";
                try {
                    return new WebResourceResponse(p.endsWith(".html") ? "text/html" : "application/octet-stream", "utf-8", getAssets().open(p.substring(1)));
                } catch (IOException e) {
                    return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", new HashMap<>(), new ByteArrayInputStream(new byte[0]));
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (HOST.equals(u.getHost())) return false;
                if ("https".equals(u.getScheme()) || "http".equals(u.getScheme())) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, u));
                    } catch (ActivityNotFoundException e) {
                        // Sin navegador instalado no hay dónde abrir el enlace.
                    }
                }
                return true;
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                loaded = true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                boolean img = false;
                for (String t : p.getAcceptTypes()) if (t != null && t.startsWith("image/")) img = true;
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(img ? "image/*" : "*/*");
                Intent ch = Intent.createChooser(pick, img ? "Foto de tu comida" : "Elige tu respaldo");
                if (img) {
                    PhotoProvider.file(MainActivity.this).delete();
                    Intent cam = new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, PhotoProvider.URI)
                            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    cam.setClipData(ClipData.newRawUri("", PhotoProvider.URI));
                    ch.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{cam});
                }
                try {
                    startActivityForResult(ch, RC_FILE);
                } catch (ActivityNotFoundException e) {
                    fileCb = null;
                    return false;
                }
                return true;
            }
        });
        String go = go(getIntent());
        web.loadUrl(go == null ? URL : URL + "#" + go);
    }

    private static String go(Intent in) {
        String g = in == null ? null : in.getStringExtra("go");
        if (in != null) in.removeExtra("go");
        return g != null && g.matches("[a-z]{1,12}") ? g : null;
    }

    private void js(String code) {
        if (web != null && loaded) web.evaluateJavascript(code, null);
    }

    @Override
    protected void onNewIntent(Intent in) {
        super.onNewIntent(in);
        String g = go(in);
        if (g == null) return;
        if (loaded) js("location.hash='#" + g + "'");
        else web.loadUrl(URL + "#" + g);
    }

    @Override
    protected void onStart() {
        super.onStart();
        web.onResume();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (waitNotif) {
            waitNotif = false;
            js("window.nativeNotif&&nativeNotif(" + Rx.enabled(this) + ")");
        }
        js("window.nativePull&&nativePull()");
    }

    @Override
    protected void onStop() {
        super.onStop();
        web.onPause();
    }

    @Override
    protected void onDestroy() {
        if (live != null && live.get() == this) live = null;
        if (fileCb != null) fileCb.onReceiveValue(null);
        web.destroy();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (!loaded) {
            moveTaskToBack(true);
            return;
        }
        web.evaluateJavascript("window.nativeBack?nativeBack():false", v -> {
            if (!"true".equals(v)) moveTaskToBack(true);
        });
    }

    @Override
    protected void onActivityResult(int rc, int res, Intent data) {
        super.onActivityResult(rc, res, data);
        if (rc == RC_FILE) {
            Uri[] r = null;
            if (res == RESULT_OK) {
                if (data != null && data.getData() != null) r = new Uri[]{data.getData()};
                else if (PhotoProvider.file(this).length() > 0) r = new Uri[]{PhotoProvider.URI};
            }
            if (fileCb != null) fileCb.onReceiveValue(r);
            fileCb = null;
        } else if (rc == RC_SAVE) {
            String t = saveText;
            saveText = null;
            if (res != RESULT_OK || data == null || data.getData() == null || t == null) return;
            boolean ok = true;
            try (OutputStream o = getContentResolver().openOutputStream(data.getData())) {
                o.write(t.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                ok = false;
            }
            js("window.nativeSaved&&nativeSaved(" + ok + ")");
        }
    }

    @Override
    public void onRequestPermissionsResult(int rc, String[] p, int[] r) {
        super.onRequestPermissionsResult(rc, p, r);
        if (rc == RC_NOTIF) js("window.nativeNotif&&nativeNotif(" + (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) + ")");
    }

    /** Lo que la app web puede pedirle al teléfono. Solo se carga contenido empaquetado en la app. */
    private final class Bridge {
        @JavascriptInterface
        public void sync(String json) {
            Store.setSnap(MainActivity.this, json);
            Widgets.updateAll(MainActivity.this);
            Rx.schedule(MainActivity.this);
        }

        @JavascriptInterface
        public String takeWater() {
            return Store.takeWater(MainActivity.this);
        }

        @JavascriptInterface
        public boolean notifOk() {
            return Rx.enabled(MainActivity.this);
        }

        @JavascriptInterface
        public void askNotif() {
            runOnUiThread(() -> {
                if (Rx.enabled(MainActivity.this)) {
                    js("window.nativeNotif&&nativeNotif(true)");
                    return;
                }
                boolean asked = Store.sp(MainActivity.this).getBoolean("asked", false);
                if (Build.VERSION.SDK_INT >= 33 && (!asked || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
                    Store.sp(MainActivity.this).edit().putBoolean("asked", true).apply();
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, RC_NOTIF);
                } else {
                    // Ya se negó antes: solo se puede activar desde los ajustes del teléfono.
                    waitNotif = true;
                    startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
                }
            });
        }

        @JavascriptInterface
        public void hello() {
            runOnUiThread(() -> Rx.hello(MainActivity.this));
        }

        @JavascriptInterface
        public void saveFile(String name, String text) {
            runOnUiThread(() -> {
                saveText = text;
                try {
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/json").putExtra(Intent.EXTRA_TITLE, name), RC_SAVE);
                } catch (ActivityNotFoundException e) {
                    saveText = null;
                    js("window.nativeSaved&&nativeSaved(false)");
                }
            });
        }

        /** Abre el escáner de Google Play Services; no necesita permiso de cámara. */
        @JavascriptInterface
        public void scan() {
            runOnUiThread(() -> {
                try {
                    GmsBarcodeScannerOptions o = new GmsBarcodeScannerOptions.Builder()
                            .setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E)
                            .enableAutoZoom().build();
                    GmsBarcodeScanning.getClient(MainActivity.this, o).startScan()
                            .addOnSuccessListener(b -> {
                                String c = b.getRawValue() == null ? "" : b.getRawValue().replaceAll("[^0-9]", "");
                                js("window.nativeScan&&nativeScan('" + c + "')");
                            })
                            .addOnFailureListener(e -> js("window.nativeScan&&nativeScan('err')"));
                } catch (Throwable t) {
                    js("window.nativeScan&&nativeScan('err')");
                }
            });
        }

        @JavascriptInterface
        public boolean pinWidget(String which) {
            AppWidgetManager m = AppWidgetManager.getInstance(MainActivity.this);
            if (m == null || !m.isRequestPinAppWidgetSupported()) return false;
            Class<?> c = "agua".equals(which) ? WaterWidget.class : DayWidget.class;
            runOnUiThread(() -> m.requestPinAppWidget(new ComponentName(MainActivity.this, c), null, null));
            return true;
        }
    }
}
