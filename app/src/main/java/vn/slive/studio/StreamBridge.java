package vn.slive.studio;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.util.Base64;
import android.webkit.JavascriptInterface;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.ByteBuffer;
import java.util.LinkedHashMap;
import java.util.Map;

/** Cầu nối giữa trang web (hình đã mã hoá, tiếng PCM) và các kết nối RTMP. */
public class StreamBridge {
    private final Map<String, RtmpPublisher> targets = new LinkedHashMap<>();
    private byte[] videoConfig, audioConfig;

    private MediaCodec aac;
    private int sampleRate;
    private long audioBaseUs = -1, samplesIn;
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();

    @JavascriptInterface
    public synchronized void start(String id, String server, String key, int width, int height, int kbps) {
        RtmpPublisher old = targets.remove(id);
        if (old != null) old.close();
        RtmpPublisher p = new RtmpPublisher(server, key, width, height, kbps);
        if (videoConfig != null) p.setVideoConfig(videoConfig);
        if (audioConfig != null) p.setAudioConfig(audioConfig);
        targets.put(id, p);
    }

    @JavascriptInterface
    public synchronized void videoConfig(String base64) {
        videoConfig = Base64.decode(base64, Base64.DEFAULT);
        for (RtmpPublisher p : targets.values()) p.setVideoConfig(videoConfig);
    }

    @JavascriptInterface
    public synchronized void video(double timeMs, boolean key, String base64) {
        byte[] data = Base64.decode(base64, Base64.DEFAULT);
        for (RtmpPublisher p : targets.values()) p.video((long) timeMs, key, data);
    }

    /** PCM 16 bit, 2 kênh, xen kẽ. */
    @JavascriptInterface
    public synchronized void audio(double timeMs, int rate, String base64) {
        if (targets.isEmpty()) return;
        try {
            if (aac == null || rate != sampleRate) openEncoder(rate);
            if (audioBaseUs < 0) audioBaseUs = (long) (timeMs * 1000);
            byte[] pcm = Base64.decode(base64, Base64.DEFAULT);
            int off = 0;
            int tries = 0;
            while (off < pcm.length && tries < 20) {
                int i = aac.dequeueInputBuffer(5000);
                if (i < 0) {
                    tries++;
                    drain();
                    continue;
                }
                ByteBuffer b = aac.getInputBuffer(i);
                b.clear();
                int n = Math.min(b.remaining() & ~3, pcm.length - off);
                b.put(pcm, off, n);
                aac.queueInputBuffer(i, 0, n, audioBaseUs + samplesIn * 1000000L / sampleRate, 0);
                samplesIn += n / 4;
                off += n;
                drain();
            }
            drain();
        } catch (Exception e) {
            closeEncoder();
        }
    }

    private void openEncoder(int rate) throws Exception {
        closeEncoder();
        sampleRate = rate;
        MediaFormat f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 2);
        f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        f.setInteger(MediaFormat.KEY_BIT_RATE, 128000);
        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
        aac = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        aac.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        aac.start();
    }

    private void drain() {
        while (true) {
            int i = aac.dequeueOutputBuffer(info, 0);
            if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED || i == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) continue;
            if (i < 0) return;
            ByteBuffer b = aac.getOutputBuffer(i);
            byte[] data = new byte[info.size];
            b.position(info.offset);
            b.get(data);
            if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                audioConfig = data;
                for (RtmpPublisher p : targets.values()) p.setAudioConfig(data);
            } else if (data.length > 0) {
                for (RtmpPublisher p : targets.values()) p.audio(info.presentationTimeUs / 1000, data);
            }
            aac.releaseOutputBuffer(i, false);
        }
    }

    private void closeEncoder() {
        if (aac != null) {
            try { aac.stop(); } catch (Exception ignored) { }
            aac.release();
            aac = null;
        }
        audioBaseUs = -1;
        samplesIn = 0;
        audioConfig = null;
    }

    @JavascriptInterface
    public synchronized String status() {
        JSONArray all = new JSONArray();
        for (Map.Entry<String, RtmpPublisher> e : targets.entrySet()) {
            try {
                RtmpPublisher p = e.getValue();
                all.put(new JSONObject().put("id", e.getKey()).put("state", p.state()).put("message", p.message())
                        .put("kbps", p.kbpsNow()).put("dropped", p.dropped()));
            } catch (Exception ignored) {
            }
        }
        return all.toString();
    }

    @JavascriptInterface
    public synchronized void stop() {
        for (RtmpPublisher p : targets.values()) p.close();
        targets.clear();
        closeEncoder();
        videoConfig = null;
    }
}
