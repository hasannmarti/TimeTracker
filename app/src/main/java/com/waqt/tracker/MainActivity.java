package com.waqt.tracker;

import android.Manifest;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.webkit.WebViewAssetLoader;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends AppCompatActivity {

    private static final String APP_HOST = "appassets.androidplatform.net";
    private static final String START_URL = "https://" + APP_HOST + "/assets/index.html";
    private static final String ALARM_ACTION = "com.waqt.tracker.ALARM";

    private WebView webView;
    private WebViewAssetLoader assetLoader;

    private ValueCallback<Uri[]> filePathCallback;
    private ActivityResultLauncher<Intent> fileChooser;

    private String pendingBackup;
    private ActivityResultLauncher<String> createFile;

    /** JavaScript bridge exposed to the page as window.AndroidBridge. */
    public class Bridge {

        @JavascriptInterface
        public void saveBackup(String fileName, String text) {
            runOnUiThread(() -> {
                pendingBackup = text;
                createFile.launch(fileName);
            });
        }

        /** Shows or updates the notification; endMs > 0 makes it count down to that time. */
        @JavascriptInterface
        public void updateNotice(String title, String sub, long endMs) {
            sendToService(TimerService.ACTION_UPDATE, title, sub, endMs, null, true);
        }

        /** Rings at atMs even if the phone is locked or the app is closed. */
        @JavascriptInterface
        public void setAlarm(long atMs, String label) {
            scheduleAlarm(atMs, label);
        }

        @JavascriptInterface
        public void clearAlarm() {
            cancelAlarm();
        }

        @JavascriptInterface
        public void ring(String label) {
            sendToService(TimerService.ACTION_RING, null, null, 0L, label, true);
        }

        @JavascriptInterface
        public void stopRing() {
            sendToService(TimerService.ACTION_STOP_RING, null, null, 0L, null, false);
        }

        @JavascriptInterface
        public void stopAll() {
            cancelAlarm();
            sendToService(TimerService.ACTION_STOP, null, null, 0L, null, false);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Android 13+ asks permission before any notification can be shown.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                   != PackageManager.PERMISSION_GRANTED) {
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> { })
                    .launch(Manifest.permission.POST_NOTIFICATIONS);
        }

        fileChooser = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (filePathCallback != null) {
                        filePathCallback.onReceiveValue(
                                WebChromeClient.FileChooserParams.parseResult(result.getResultCode(), result.getData()));
                        filePathCallback = null;
                    }
                });

        createFile = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("application/json"),
                uri -> {
                    String text = pendingBackup;
                    pendingBackup = null;
                    if (uri == null || text == null) return;
                    try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                        if (out == null) throw new IOException("no output stream");
                        out.write(text.getBytes(StandardCharsets.UTF_8));
                        Toast.makeText(this, "تم حفظ النسخة الاحتياطية", Toast.LENGTH_LONG).show();
                    } catch (Exception e) {
                        Toast.makeText(this, "تعذر حفظ الملف", Toast.LENGTH_LONG).show();
                    }
                });

        assetLoader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        webView = new WebView(this);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);

        webView.addJavascriptInterface(new Bridge(), "AndroidBridge");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return assetLoader.shouldInterceptRequest(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !APP_HOST.equals(request.getUrl().getHost());
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                filePathCallback = callback;
                try {
                    fileChooser.launch(params.createIntent());
                } catch (ActivityNotFoundException e) {
                    filePathCallback = null;
                    return false;
                }
                return true;
            }
        });

        setContentView(webView);

        // Back button: let the page close dialogs or return to the home screen first.
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                webView.evaluateJavascript(
                        "(function(){try{return !!(window.onAndroidBack && window.onAndroidBack());}catch(e){return false;}})()",
                        value -> {
                            if (!"true".equals(value)) {
                                setEnabled(false);
                                getOnBackPressedDispatcher().onBackPressed();
                            }
                        });
            }
        });

        webView.loadUrl(START_URL);
    }

    private void sendToService(String action, String title, String sub, long endMs,
                               String label, boolean asForeground) {
        Intent i = new Intent(this, TimerService.class).setAction(action);
        if (title != null) i.putExtra(TimerService.EXTRA_TITLE, title);
        if (sub != null) i.putExtra(TimerService.EXTRA_SUB, sub);
        i.putExtra(TimerService.EXTRA_END, endMs);
        if (label != null) i.putExtra(TimerService.EXTRA_LABEL, label);
        try {
            if (asForeground) {
                ContextCompat.startForegroundService(this, i);
            } else {
                startService(i);
            }
        } catch (RuntimeException e) {
            // Android refuses to start the service while the app is in the background.
            // The next change on screen sends the update again.
        }
    }

    private PendingIntent alarmPending(boolean create) {
        Intent i = new Intent(this, AlarmReceiver.class).setAction(ALARM_ACTION);
        int flags = PendingIntent.FLAG_IMMUTABLE
                | (create ? PendingIntent.FLAG_UPDATE_CURRENT : PendingIntent.FLAG_NO_CREATE);
        return PendingIntent.getBroadcast(this, 7, i, flags);
    }

    private void scheduleAlarm(long atMs, String label) {
        Intent labelled = new Intent(this, AlarmReceiver.class).setAction(ALARM_ACTION)
                .putExtra(TimerService.EXTRA_LABEL, label);
        PendingIntent withLabel = PendingIntent.getBroadcast(this, 7, labelled,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent show = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
        am.setAlarmClock(new AlarmManager.AlarmClockInfo(atMs, show), withLabel);
    }

    private void cancelAlarm() {
        PendingIntent pi = alarmPending(false);
        if (pi != null) {
            AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            am.cancel(pi);
            pi.cancel();
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
