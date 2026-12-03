package vn.truongsinh.baohanh;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.SharedPreferences;
import android.os.Build;
import android.provider.MediaStore;
import androidx.core.content.FileProvider;
import java.io.File;
import java.io.FileOutputStream;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.widget.Toast;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.pdf.PdfDocument;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.Layout;
import android.print.PrintAttributes;
import android.util.Base64;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import org.json.JSONArray;
import java.util.EnumMap;
import java.util.Map;
import android.provider.Settings;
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
    private byte[] pendingPdf;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(0xFFB0DEFE);
        getWindow().getDecorView().setSystemUiVisibility(android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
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
                runOnUiThread(() -> {
                    if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startScan();
                    else requestPermissions(new String[]{Manifest.permission.CAMERA}, 2);
                });
            }
            @JavascriptInterface
            public void scanPhoto() {
                runOnUiThread(() -> {
                    Intent pick = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
                    try { startActivityForResult(pick, 3); } catch (Exception e) { toast("Máy không mở được thư viện ảnh"); }
                });
            }
            @JavascriptInterface
            public String qr(String text) {
                try {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    qrBitmap(text, 360).compress(Bitmap.CompressFormat.PNG, 100, out);
                    return "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
                } catch (Exception e) { return ""; }
            }
            @JavascriptInterface
            public void pdf(String json) {
                runOnUiThread(() -> {
                    try {
                        JSONObject data = new JSONObject(json);
                        pendingPdf = makePdf(data);
                        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                                .setType("application/pdf").putExtra(Intent.EXTRA_TITLE, data.getString("file")), 4);
                    } catch (Exception e) { toast("Không tạo được file PDF"); }
                });
            }
            @JavascriptInterface
            public void share(String json) {
                runOnUiThread(() -> {
                    try { sharePdf(new JSONObject(json)); }
                    catch (Exception e) { toast("Không gửi được file PDF"); }
                });
            }
            @JavascriptInterface
            public void shareFile(String name, String base64) {
                runOnUiThread(() -> {
                    try { sendFile(name, Base64.decode(base64, Base64.DEFAULT)); }
                    catch (Exception e) { toast("Không gửi được file PDF"); }
                });
            }
            @JavascriptInterface
            public boolean backup(String name, String content) {
                try { writeBackup(name.replaceAll("[^A-Za-z0-9._-]", "_"), content.getBytes("UTF-8")); return true; }
                catch (Exception e) { return false; }
            }
            @JavascriptInterface
            public void printA4() {
                runOnUiThread(() -> ((PrintManager) getSystemService(Context.PRINT_SERVICE))
                        .print("Bien nhan bao hanh", web.createPrintDocumentAdapter("bien-nhan"),
                        new PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4.asLandscape()).build()));
            }
            @JavascriptInterface
            public void print() {
                runOnUiThread(() -> ((PrintManager) getSystemService(Context.PRINT_SERVICE))
                        .print("Phieu bao hanh", web.createPrintDocumentAdapter("phieu"),
                        new PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A5).build()));
            }
        }, "AndroidApp");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    // Nut/vuot Back cua dien thoai: lui mot man hinh trong app, o menu chinh thi thoat
    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.goBack ? goBack() : false", handled -> {
            if (!"true".equals(handled)) MainActivity.super.onBackPressed();
        });
    }

    private Bitmap qrBitmap(String text, int size) throws WriterException {
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
        hints.put(EncodeHintType.MARGIN, 2);
        BitMatrix bits = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints);
        Bitmap bmp = Bitmap.createBitmap(bits.getWidth(), bits.getHeight(), Bitmap.Config.ARGB_8888);
        for (int x = 0; x < bits.getWidth(); x++)
            for (int y = 0; y < bits.getHeight(); y++) bmp.setPixel(x, y, bits.get(x, y) ? Color.BLACK : Color.WHITE);
        return bmp;
    }

    // One A5 page (420 x 595 points)
    private byte[] makePdf(JSONObject data) throws Exception {
        PdfDocument doc = new PdfDocument();
        PdfDocument.Page page = doc.startPage(new PdfDocument.PageInfo.Builder(420, 595, 1).create());
        Canvas c = page.getCanvas();
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        String logo = data.optString("logo");
        if (logo.contains(",")) {
            byte[] raw = Base64.decode(logo.substring(logo.indexOf(',') + 1), Base64.DEFAULT);
            Bitmap bmp = BitmapFactory.decodeByteArray(raw, 0, raw.length);
            if (bmp != null) {
                float k = Math.min(150f / bmp.getWidth(), 56f / bmp.getHeight());
                c.drawBitmap(bmp, null, new RectF(24, 20, 24 + bmp.getWidth() * k, 20 + bmp.getHeight() * k), new Paint(Paint.FILTER_BITMAP_FLAG));
            }
        }
        paint.setColor(0xFF1E3A8A);
        float companyBottom = block(c, paint, data.getString("company"), 180, 24, 216, 9, true, Layout.Alignment.ALIGN_OPPOSITE);
        float y = Math.max(companyBottom, 76) + 6;
        c.drawRect(24, y, 396, y + 1.5f, paint);
        paint.setColor(Color.BLACK);
        y = block(c, paint, "PHIẾU BẢO HÀNH", 24, y + 8, 372, 16, true, Layout.Alignment.ALIGN_CENTER);
        y = block(c, paint, "Số: " + data.getString("code"), 24, y, 372, 9, false, Layout.Alignment.ALIGN_CENTER) + 6;
        JSONArray rows = data.getJSONArray("rows");
        for (int i = 0; i < rows.length(); i++) {
            JSONArray r = rows.getJSONArray(i);
            block(c, paint, r.getString(0), 24, y, 100, 9, false, Layout.Alignment.ALIGN_NORMAL);
            y = block(c, paint, r.getString(1), 128, y, 268, 9, false, Layout.Alignment.ALIGN_NORMAL) + 3;
        }
        float side = Math.max(70, Math.min(100, 431 - y));
        c.drawBitmap(qrBitmap(data.getString("qr"), 400), null, new RectF(210 - side / 2, y, 210 + side / 2, y + side), null);
        String[] titles = {"KHÁCH HÀNG", "NHÂN VIÊN"};
        String[] names = {data.getString("customer"), data.getString("staff")};
        Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        line.setStyle(Paint.Style.STROKE);
        line.setColor(0xFF999999);
        for (int i = 0; i < 2; i++) {
            float x = 24 + i * 191;
            c.drawRoundRect(new RectF(x, 438, x + 181, 564), 6, 6, line);
            block(c, paint, titles[i], x, 444, 181, 9, true, Layout.Alignment.ALIGN_CENTER);
            block(c, paint, "(Ký, ghi rõ họ tên)", x, 457, 181, 8, false, Layout.Alignment.ALIGN_CENTER);
            block(c, paint, names[i], x + 4, 538, 173, 10, true, Layout.Alignment.ALIGN_CENTER);
        }
        block(c, paint, "By Trường Sinh", 24, 572, 372, 7, false, Layout.Alignment.ALIGN_OPPOSITE);
        doc.finishPage(page);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc.writeTo(out);
        doc.close();
        return out.toByteArray();
    }

    // Draws wrapped text and returns the y position under it
    private float block(Canvas c, TextPaint paint, String value, float x, float y, int width, float size, boolean bold, Layout.Alignment align) {
        paint.setTextSize(size);
        paint.setFakeBoldText(bold);
        StaticLayout text = StaticLayout.Builder.obtain(value, 0, value.length(), paint, width).setAlignment(align).setMaxLines(4).build();
        c.save();
        c.translate(x, y);
        text.draw(c);
        c.restore();
        return y + text.getHeight();
    }

    private void sharePdf(JSONObject data) throws Exception {
        sendFile(data.getString("file"), makePdf(data));
    }

    private void sendFile(String name, byte[] bytes) throws Exception {
        File dir = new File(getCacheDir(), "phieu");
        dir.mkdirs();
        File file = new File(dir, name.replaceAll("[^A-Za-z0-9._-]", "_"));
        try (OutputStream out = new FileOutputStream(file)) { out.write(bytes); }
        Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", file);
        Intent send = new Intent(Intent.ACTION_SEND).setType("application/pdf")
                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri("", uri));
        try {
            startActivity(new Intent(send).setPackage("com.zing.zalo"));
        } catch (ActivityNotFoundException e) {
            toast("Máy chưa có Zalo, hãy chọn ứng dụng khác");
            startActivity(Intent.createChooser(send, "Gửi phiếu bảo hành"));
        }
    }

    // One file per day in Downloads (survives uninstall). Android 9 and older: app folder.
    private synchronized void writeBackup(String name, byte[] bytes) throws Exception {
        if (Build.VERSION.SDK_INT < 29) {
            try (OutputStream out = new FileOutputStream(new File(getExternalFilesDir(null), name))) { out.write(bytes); }
            return;
        }
        SharedPreferences prefs = getSharedPreferences("backup", MODE_PRIVATE);
        String saved = prefs.getString(name, null);
        if (saved != null) {
            try (OutputStream out = getContentResolver().openOutputStream(Uri.parse(saved), "wt")) {
                out.write(bytes);
                return;
            } catch (Exception gone) { /* file was deleted: create it again */ }
        }
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, name);
        values.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
        Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) { out.write(bytes); }
        prefs.edit().putString(name, uri.toString()).apply();
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    private void sendCode(String code) {
        web.evaluateJavascript("onScan(" + JSONObject.quote(code) + ")", null);
    }

    private String decode(Uri uri) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, o); }
        o.inSampleSize = 1;
        while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > 1600) o.inSampleSize *= 2;
        o.inJustDecodeBounds = false;
        Bitmap bmp;
        try (InputStream in = getContentResolver().openInputStream(uri)) { bmp = BitmapFactory.decodeStream(in, null, o); }
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        for (int turn = 0; turn < 2; turn++) {
            int w = bmp.getWidth(), h = bmp.getHeight();
            int[] px = new int[w * h];
            bmp.getPixels(px, 0, w, 0, 0, w, h);
            try {
                return new MultiFormatReader()
                        .decode(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(w, h, px))), hints).getText();
            } catch (NotFoundException e) {
                Matrix m = new Matrix();
                m.postRotate(90);
                bmp = Bitmap.createBitmap(bmp, 0, 0, w, h, m, true);
            }
        }
        return null;
    }

    private void startScan() {
        new IntentIntegrator(this).setPrompt("Đưa mã vào khung").setBeepEnabled(true)
                .setCaptureActivity(PortraitScanActivity.class).setOrientationLocked(false).initiateScan();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        if (req != 2) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) { startScan(); return; }
        new AlertDialog.Builder(this)
                .setMessage("App chưa được cấp quyền Camera. Mở Cài đặt, chọn Quyền, rồi bật Camera.")
                .setPositiveButton("Mở Cài đặt", (d, w) -> startActivity(new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null))))
                .setNegativeButton("Đóng", null).show();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == 4) {
            if (res == RESULT_OK && data != null && data.getData() != null && pendingPdf != null) {
                try (OutputStream out = getContentResolver().openOutputStream(data.getData())) {
                    out.write(pendingPdf);
                    toast("Đã lưu file PDF");
                } catch (Exception e) { toast("Không lưu được file PDF"); }
            }
            pendingPdf = null;
            return;
        }
        if (req == 3) {
            if (res != RESULT_OK || data == null || data.getData() == null) return;
            String code = null;
            try { code = decode(data.getData()); } catch (Exception | OutOfMemoryError ignored) {}
            if (code != null) sendCode(code);
            else toast("Không đọc được mã. Chụp gần hơn, rõ nét và đủ sáng.");
            return;
        }
        IntentResult scan = IntentIntegrator.parseActivityResult(req, res, data);
        if (scan != null) {
            if (scan.getContents() != null)
                sendCode(scan.getContents());
            return;
        }
        if (req == 1 && picker != null) {
            picker.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
            picker = null;
        }
    }
}
