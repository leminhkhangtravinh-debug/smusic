package vn.taphoa.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.print.PrintManager;
import android.os.Bundle;
import android.webkit.*;

public class MainActivity extends Activity {
  private ValueCallback<Uri[]> picker;
  private WebView printView;

  @Override protected void onActivityResult(int req, int res, Intent data) {
    if (req == 1 && picker != null) {
      picker.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
      picker = null;
    }
  }

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    WebView w = new WebView(this);
    w.getSettings().setJavaScriptEnabled(true);
    w.getSettings().setDomStorageEnabled(true);
    w.setWebChromeClient(new WebChromeClient() {
      @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
        if (picker != null) picker.onReceiveValue(null);
        picker = cb;
        startActivityForResult(params.createIntent(), 1);
        return true;
      }
    });
    w.setWebViewClient(new WebViewClient() {
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        Uri u = r.getUrl();
        String sc = u.getScheme();
        String action = "tel".equals(sc) ? Intent.ACTION_DIAL : "sms".equals(sc) ? Intent.ACTION_SENDTO
            : "https".equals(sc) && "zalo.me".equals(u.getHost()) ? Intent.ACTION_VIEW : null;
        if (action != null) {
          try { startActivity(new Intent(action, u)); } catch (android.content.ActivityNotFoundException e) { }
        }
        return true;
      }
    });
    w.addJavascriptInterface(new Object() {
      @JavascriptInterface public void print(String html) {
        runOnUiThread(() -> {
          printView = new WebView(MainActivity.this);
          printView.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView v, String url) {
              PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
              pm.print("HoaDon", v.createPrintDocumentAdapter("HoaDon"), null);
            }
          });
          printView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
        });
      }
      @JavascriptInterface public void share(String text) {
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(i, "Chia sẻ"));
      }
    }, "Android");
    w.loadUrl("file:///android_asset/index.html");
    setContentView(w);
  }
}
