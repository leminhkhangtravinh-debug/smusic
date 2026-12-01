package vn.slive.studio;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

/**
 * Mở trang chính thức của YouTube / Facebook / TikTok để người dùng tự đăng nhập,
 * rồi đọc khoá luồng đang hiện trên trang đó. App không bao giờ nhận hay lưu mật khẩu.
 */
public class AccountActivity extends Activity {
    private static final String SCAN = "(function(){try{var o={server:'',key:'',vals:[]};"
            + "var t=[];document.querySelectorAll('input,textarea').forEach(function(e){if(e.value){t.push(e.value);o.vals.push(e.value)}});"
            + "var all=t.join('\\n')+'\\n'+(document.body?document.body.innerText:'');"
            + "var s=all.match(/rtmps?:\\/\\/[^\\s\"'<>]+/i);if(s)o.server=s[0];"
            + "var yt=all.match(/\\b[a-z0-9]{4}(?:-[a-z0-9]{4}){4}\\b/i);"
            + "var fb=all.match(/\\bFB-\\d+-\\d+-[A-Za-z0-9_-]+/);"
            + "if(fb)o.key=fb[0];else if(yt)o.key=yt[0];"
            + "return JSON.stringify(o)}catch(e){return '{}'}})()";

    private WebView web;
    private Button use;
    private TextView status;
    private String id = "", foundServer = "", foundKey = "";
    private final Handler loop = new Handler(Looper.getMainLooper());
    private final Runnable scan = new Runnable() {
        @Override
        public void run() {
            if (web == null) return;
            web.evaluateJavascript(SCAN, v -> parse(v));
            loop.postDelayed(this, 1500);
        }
    };

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private Button button(String text, int color) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(14);
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(18));
        b.setBackground(g);
        b.setPadding(dp(14), 0, dp(14), 0);
        return b;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        id = getIntent().getStringExtra("id");
        String url = getIntent().getStringExtra("url");
        String title = getIntent().getStringExtra("title");

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#101014"));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(10), dp(30), dp(10), dp(8));
        Button close = button("✕ Đóng", Color.parseColor("#48484a"));
        close.setOnClickListener(v -> finish());
        use = button("Chờ thấy khoá…", Color.parseColor("#636366"));
        use.setEnabled(false);
        use.setOnClickListener(v -> done());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        lp.leftMargin = dp(8);
        bar.addView(close, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        bar.addView(use, lp);
        root.addView(bar);

        status = new TextView(this);
        status.setTextColor(Color.parseColor("#c7c7cc"));
        status.setTextSize(12.5f);
        status.setPadding(dp(14), 0, dp(14), dp(6));
        status.setText((title == null ? "" : title + ": ") + "đăng nhập trên trang chính thức, rồi mở trang có Khoá luồng. App tự nhận khoá khi thấy.");
        root.addView(status);

        web = new WebView(this);
        root.addView(web, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setSupportMultipleWindows(false);
        // Bỏ dấu "wv" để các trang đăng nhập hiển thị như trình duyệt thường
        s.setUserAgentString(s.getUserAgentString().replace("; wv", ""));
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient());
        web.loadUrl(url);
        loop.postDelayed(scan, 2000);
    }

    private void parse(String raw) {
        try {
            if (raw == null || raw.length() < 4) return;
            String json = new org.json.JSONTokener(raw).nextValue().toString();
            JSONObject o = new JSONObject(json);
            String server = o.optString("server", ""), key = o.optString("key", "");
            if (key.isEmpty() && "tiktok".equals(id) || "custom".equals(id)) {
                // TikTok không có dạng khoá cố định: lấy giá trị dài nhất trong các ô nhập
                org.json.JSONArray vals = o.optJSONArray("vals");
                String best = "";
                if (vals != null) for (int i = 0; i < vals.length(); i++) {
                    String v = vals.optString(i);
                    if (!v.startsWith("rtmp") && !v.contains(" ") && v.length() > best.length() && v.length() >= 16) best = v;
                }
                if (key.isEmpty()) key = best;
            }
            if (key.isEmpty()) return;
            foundKey = key;
            foundServer = server;
            String tail = key.length() > 4 ? key.substring(key.length() - 4) : key;
            use.setText("✓ Dùng khoá …" + tail);
            use.setEnabled(true);
            GradientDrawable g = new GradientDrawable();
            g.setColor(Color.parseColor("#30d158"));
            g.setCornerRadius(dp(18));
            use.setBackground(g);
        } catch (Exception ignored) {
        }
    }

    private void done() {
        Intent r = new Intent();
        r.putExtra("id", id);
        r.putExtra("server", foundServer);
        r.putExtra("key", foundKey);
        setResult(RESULT_OK, r);
        finish();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        loop.removeCallbacksAndMessages(null);
        if (web != null) {
            ((ViewGroup) web.getParent()).removeView(web);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
