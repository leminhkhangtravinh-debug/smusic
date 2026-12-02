package vn.truongsinh.baohanh;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.print.PrintManager;
import android.webkit.*;
import com.google.zxing.integration.android.IntentIntegrator;
import com.google.zxing.integration.android.IntentResult;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private WebView web;
    private ValueCallback<Uri[]> picker;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (!"tel".equals(r.getUrl().getScheme())) return false;
                try { startActivity(new Intent(Intent.ACTION_DIAL, r.getUrl())); } catch (Exception ignored) {}
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (picker != null) picker.onReceiveValue(null);
                picker = cb;
                try { startActivityForResult(p.createIntent(), 1); }
                catch (Exception e) { picker = null; return false; }
                return true;
            }
        });
        web.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void scan() {
                runOnUiThread(() -> new IntentIntegrator(MainActivity.this)
                        .setPrompt("Đưa mã vào khung").setBeepEnabled(true)
                        .setOrientationLocked(false).initiateScan());
            }
            @JavascriptInterface
            public void print() {
                runOnUiThread(() -> ((PrintManager) getSystemService(Context.PRINT_SERVICE))
                        .print("Phieu bao hanh", web.createPrintDocumentAdapter("phieu"), null));
            }
        }, "AndroidApp");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        IntentResult scan = IntentIntegrator.parseActivityResult(req, res, data);
        if (scan != null) {
            if (scan.getContents() != null)
                web.evaluateJavascript("onScan(" + JSONObject.quote(scan.getContents()) + ")", null);
            return;
        }
        if (req == 1 && picker != null) {
            picker.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
            picker = null;
        }
    }
}
