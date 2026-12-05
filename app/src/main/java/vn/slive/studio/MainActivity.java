package vn.slive.studio;

import android.Manifest;
import android.app.Activity;
import android.content.ContentResolver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    // Trang trong app được phục vụ qua một địa chỉ https nội bộ để camera và mic hoạt động
    private static final String HOST = "appassets.androidplatform.net";
    private static final int PICK = 1;
    private static final int PERMS = 2;
    private static final int ACCOUNT = 3;

    private WebView web;
    private final StreamBridge stream = new StreamBridge();
    private ValueCallback<Uri[]> fileCallback;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        web.addJavascriptInterface(new Saver(), "AndroidSave");
        web.addJavascriptInterface(stream, "AndroidStream");
        web.addJavascriptInterface(new Account(), "AndroidAccount");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri url = request.getUrl();
                if (HOST.equals(url.getHost()) && "/index.html".equals(url.getPath())) {
                    try {
                        return new WebResourceResponse("text/html", "utf-8", getAssets().open("index.html"));
                    } catch (IOException e) {
                        return null;
                    }
                }
                return null;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                // Không cho trang chuyển sang địa chỉ khác, vì cầu nối lưu file chỉ dành cho app
                return !HOST.equals(request.getUrl().getHost());
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(() -> {
                    if (HOST.equals(request.getOrigin().getHost())) request.grant(request.getResources());
                    else request.deny();
                });
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                String[] types = params.getAcceptTypes();
                intent.setType(types.length == 1 && types[0].contains("/") ? types[0] : "*/*");
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                try {
                    startActivityForResult(intent, PICK);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });

        List<String> need = new ArrayList<>();
        for (String p : new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) need.add(p);
        }
        if (need.isEmpty()) load();
        else requestPermissions(need.toArray(new String[0]), PERMS);
    }

    private void load() {
        web.loadUrl("https://" + HOST + "/index.html");
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        if (code == PERMS) load();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.evaluateJavascript("window.slResume&&window.slResume()", null);
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (code == ACCOUNT) {
            if (result == RESULT_OK && data != null) {
                try {
                    org.json.JSONObject o = new org.json.JSONObject();
                    o.put("id", data.getStringExtra("id"));
                    o.put("server", data.getStringExtra("server"));
                    o.put("key", data.getStringExtra("key"));
                    web.evaluateJavascript("window.slAccount&&window.slAccount(" + o + ")", null);
                } catch (Exception ignored) {
                }
            }
            return;
        }
        if (code != PICK || fileCallback == null) return;
        Uri[] uris = null;
        if (result == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                uris = new Uri[data.getClipData().getItemCount()];
                for (int i = 0; i < uris.length; i++) uris[i] = data.getClipData().getItemAt(i).getUri();
            } else if (data.getData() != null) {
                uris = new Uri[]{data.getData()};
            }
        }
        fileCallback.onReceiveValue(uris);
        fileCallback = null;
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        // Nút quay lại: thoát chế độ toàn màn hình, nếu không thì đưa app xuống nền (không mất phiên live)
        web.evaluateJavascript("window.appBack && window.appBack()", value -> {
            if (!"true".equals(value)) moveTaskToBack(true);
        });
    }

    @Override
    protected void onDestroy() {
        stream.stop();
        web.destroy();
        super.onDestroy();
    }

    /** Đăng nhập trên trang chính thức để lấy khoá luồng; không nhận mật khẩu. */
    private class Account {
        @JavascriptInterface
        public void open(String id, String title, String url) {
            if (url == null || !url.startsWith("https://")) return;
            runOnUiThread(() -> {
                Intent i = new Intent(MainActivity.this, AccountActivity.class);
                i.putExtra("id", id).putExtra("title", title).putExtra("url", url);
                startActivityForResult(i, ACCOUNT);
            });
        }

        @JavascriptInterface
        public boolean openApp(String id, String fallback) {
            final String[] pk = "youtube".equals(id) ? new String[]{"com.google.android.youtube"}
                    : "facebook".equals(id) ? new String[]{"com.facebook.katana", "com.facebook.lite"}
                    : new String[]{"com.ss.android.ugc.trill", "com.zhiliaoapp.musically", "com.ss.android.ugc.aweme"};
            for (String p : pk) {
                Intent i = getPackageManager().getLaunchIntentForPackage(p);
                if (i != null) {
                    runOnUiThread(() -> { try { startActivity(i); } catch (Exception ignored) { } });
                    return true;
                }
            }
            if (fallback != null && fallback.startsWith("https://")) browser(fallback);
            return false;
        }

        @JavascriptInterface
        public void browser(String url) {
            if (url == null || !url.startsWith("https://")) return;
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception ignored) {
                }
            });
        }

        @JavascriptInterface
        public String clipboard() {
            final String[] out = {""};
            final Object lock = new Object();
            runOnUiThread(() -> {
                try {
                    ClipboardManager m = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    ClipData d = m.getPrimaryClip();
                    if (d != null && d.getItemCount() > 0 && d.getItemAt(0).getText() != null) out[0] = d.getItemAt(0).getText().toString();
                } catch (Exception ignored) {
                }
                synchronized (lock) { lock.notifyAll(); }
            });
            synchronized (lock) {
                try { lock.wait(800); } catch (InterruptedException ignored) { }
            }
            return out[0];
        }

        @JavascriptInterface
        public void logout() {
            runOnUiThread(() -> {
                android.webkit.CookieManager.getInstance().removeAllCookies(null);
                android.webkit.WebStorage.getInstance().deleteAllData();
            });
        }
    }

    /** Ghi video quay được vào thư mục Tải xuống, nhận từng đoạn từ trang web. */
    private class Saver {
        private Uri uri;
        private OutputStream out;

        @JavascriptInterface
        public synchronized boolean begin(String name, String mime) {
            try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                ContentResolver r = getContentResolver();
                uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) return false;
                out = r.openOutputStream(uri);
                return out != null;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public synchronized boolean write(String base64) {
            try {
                out.write(Base64.decode(base64, Base64.DEFAULT));
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public synchronized void end() {
            try {
                if (out != null) out.close();
                if (uri != null) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    getContentResolver().update(uri, v, null, null);
                }
            } catch (Exception ignored) {
            }
            out = null;
            uri = null;
        }
    }
}
