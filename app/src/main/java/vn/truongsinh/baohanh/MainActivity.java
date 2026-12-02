package vn.truongsinh.baohanh;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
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
            public void print() {
                runOnUiThread(() -> ((PrintManager) getSystemService(Context.PRINT_SERVICE))
                        .print("Phieu bao hanh", web.createPrintDocumentAdapter("phieu"), null));
            }
        }, "AndroidApp");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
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
        paint.setTextSize(15);
        paint.setFakeBoldText(true);
        c.drawText("PHIẾU BẢO HÀNH", 30, 36, paint);
        paint.setTextSize(11);
        c.drawText(data.getString("shop"), 30, 54, paint);
        float y = 66;
        JSONArray rows = data.getJSONArray("rows");
        for (int i = 0; i < rows.length(); i++) {
            JSONArray r = rows.getJSONArray(i);
            paint.setTextSize(10);
            paint.setFakeBoldText(false);
            c.drawText(r.getString(0), 30, y + 10, paint);
            String value = r.getString(1);
            StaticLayout text = StaticLayout.Builder.obtain(value, 0, value.length(), paint, 250).setMaxLines(3).build();
            c.save();
            c.translate(140, y);
            text.draw(c);
            c.restore();
            y += Math.max(text.getHeight(), 13) + 4;
        }
        int side = 130;
        float top = Math.min(y + 6, 400);
        c.drawBitmap(qrBitmap(data.getString("qr"), 390), null, new RectF(145, top, 145 + side, top + side), null);
        c.drawText("Khách hàng ký", 40, 560, paint);
        c.drawText("Cửa hàng ký", 310, 560, paint);
        doc.finishPage(page);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc.writeTo(out);
        doc.close();
        return out.toByteArray();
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
