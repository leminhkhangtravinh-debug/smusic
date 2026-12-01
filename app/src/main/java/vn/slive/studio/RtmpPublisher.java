package vn.slive.studio;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Đẩy luồng H.264 + AAC lên máy chủ RTMP / RTMPS. Chỉ dùng thư viện Java chuẩn. */
public class RtmpPublisher {
    private static final int OUT_CHUNK = 4096;
    private static final int MAX_QUEUE_BYTES = 6 * 1024 * 1024;

    private static final class Msg {
        final int csid, type, time;
        final byte[] data;
        final boolean droppable;
        Msg(int csid, int type, int time, byte[] data, boolean droppable) {
            this.csid = csid; this.type = type; this.time = time; this.data = data;
            this.droppable = droppable;
        }
    }

    private static final class Chunk {
        int time, delta, length, type, stream;
        boolean extended;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    }

    private volatile String state = "connecting";
    private volatile boolean closed;
    private Socket socket;
    private DataInputStream in;
    private OutputStream out;
    private int inChunk = 128;
    private long received, acked, window = 2500000;
    private int streamId;
    private final Map<Integer, Chunk> chunks = new HashMap<>();
    private final LinkedBlockingDeque<Msg> queue = new LinkedBlockingDeque<>();
    private final AtomicInteger queuedBytes = new AtomicInteger();
    private boolean needKey = true;
    private byte[] videoConfig, audioConfig;

    private volatile String message = "";
    private final int kbps;
    private int dropped;
    private long sentBytes, rateFrom = System.currentTimeMillis(), lastSent;
    private int rate;

    /** "connecting", "live", "idle" hoặc "error". */
    public String state() { return state; }
    public String message() { return message; }
    public synchronized int dropped() { return dropped; }

    /** Tốc độ gửi thực tế trong khoảng một giây gần nhất. */
    public synchronized int kbpsNow() {
        long now = System.currentTimeMillis();
        if (now - rateFrom >= 900) {
            rate = (int) ((sentBytes - lastSent) * 8 / (now - rateFrom));
            lastSent = sentBytes;
            rateFrom = now;
        }
        return rate;
    }

    public RtmpPublisher(final String server, final String key, final int width, final int height, int kbps) {
        this.kbps = kbps;
        new Thread(() -> {
            try {
                connect(server.trim(), key.trim(), width, height);
            } catch (Exception e) {
                fail(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            }
        }, "rtmp-read").start();
    }

    public void close() {
        if (closed) return;
        closed = true;
        state = "idle";
        queue.clear();
        closeSocket();
    }

    private void fail(String why) {
        if (closed) return;
        closed = true;
        message = why;
        state = "error";
        queue.clear();
        closeSocket();
    }

    private void closeSocket() {
        try { if (socket != null) socket.close(); } catch (IOException ignored) { }
    }

    /* ===== Kết nối ===== */
    private void connect(String server, String key, int width, int height) throws Exception {
        while (server.endsWith("/")) server = server.substring(0, server.length() - 1);
        URI uri = URI.create(server);
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        boolean tls = scheme.equals("rtmps");
        if (!tls && !scheme.equals("rtmp")) throw new IOException("Địa chỉ máy chủ phải bắt đầu bằng rtmp:// hoặc rtmps://");
        String host = uri.getHost();
        if (host == null) throw new IOException("Địa chỉ máy chủ không đúng");
        int port = uri.getPort() > 0 ? uri.getPort() : (tls ? 443 : 1935);
        String app = uri.getRawPath() == null ? "" : uri.getRawPath().replaceFirst("^/+", "");
        if (uri.getRawQuery() != null) app += "?" + uri.getRawQuery();

        Socket plain = new Socket();
        socket = plain;
        plain.connect(new InetSocketAddress(host, port), 10000);
        plain.setSoTimeout(15000);
        plain.setTcpNoDelay(true);
        if (tls) {
            SSLSocket secure = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(plain, host, port, true);
            SSLParameters p = secure.getSSLParameters();
            p.setEndpointIdentificationAlgorithm("HTTPS"); // bắt buộc kiểm tra đúng tên máy chủ
            secure.setSSLParameters(p);
            secure.startHandshake();
            socket = secure;
        }
        if (closed) { closeSocket(); return; }
        in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        out = new BufferedOutputStream(socket.getOutputStream(), 32768);

        byte[] c1 = new byte[1536];
        new Random().nextBytes(c1);
        for (int i = 0; i < 8; i++) c1[i] = 0;
        out.write(3);
        out.write(c1);
        out.flush();
        if (in.readByte() != 3) throw new IOException("Máy chủ không phải RTMP");
        byte[] s1 = new byte[1536];
        in.readFully(s1);
        out.write(s1);
        out.flush();
        in.readFully(new byte[1536]);

        send(2, 1, 0, 0, int32(OUT_CHUNK), 128);
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("app", app);
        info.put("type", "nonprivate");
        info.put("flashVer", "FMLE/3.0 (compatible; S-Live)");
        info.put("tcUrl", server);
        command(0, "connect", 1, info);
        await(1);
        command(0, "releaseStream", 2, null, key);
        command(0, "FCPublish", 3, null, key);
        command(0, "createStream", 4, (Object) null);
        List<Object> made = await(4);
        if (made.size() < 4 || !(made.get(3) instanceof Double)) throw new IOException("Máy chủ không tạo được luồng");
        streamId = ((Double) made.get(3)).intValue();
        command(streamId, "publish", 5, null, key, "live");
        await(5);

        ByteArrayOutputStream meta = new ByteArrayOutputStream();
        amf(meta, "@setDataFrame");
        amf(meta, "onMetaData");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("width", (double) width);
        m.put("height", (double) height);
        m.put("framerate", 30.0);
        m.put("videocodecid", 7.0);
        m.put("audiocodecid", 10.0);
        m.put("videodatarate", (double) kbps);
        m.put("audiodatarate", 128.0);
        amf(meta, m);
        send(4, 18, 0, streamId, meta.toByteArray(), OUT_CHUNK);

        socket.setSoTimeout(0);
        synchronized (this) {
            if (closed) return;
            state = "live";
            needKey = true;
        }
        Thread writer = new Thread(this::writeLoop, "rtmp-write");
        writer.start();
        while (!closed) read();
    }

    /** Đọc đến khi máy chủ trả lời lệnh có số thứ tự txn (5 là publish). */
    private List<Object> await(int txn) throws IOException {
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until) {
            List<Object> r = read();
            if (r == null || r.isEmpty()) continue;
            String name = String.valueOf(r.get(0));
            double id = r.size() > 1 && r.get(1) instanceof Double ? (Double) r.get(1) : -1;
            if (txn == 5 && name.equals("onStatus") && code(r).equals("NetStream.Publish.Start")) return r;
            if (txn != 5 && name.equals("_result") && id == txn) return r;
            if (name.equals("_error") && (id == txn || txn == 5)) throw new IOException("Máy chủ từ chối: " + code(r));
        }
        throw new IOException("Máy chủ không phản hồi");
    }

    private static String code(List<Object> r) {
        for (Object o : r) {
            if (o instanceof Map && ((Map<?, ?>) o).get("code") != null) return String.valueOf(((Map<?, ?>) o).get("code"));
        }
        return "";
    }

    /* ===== Đọc ===== */
    private int u8() throws IOException { received++; return in.readUnsignedByte(); }
    private int u24() throws IOException { return (u8() << 16) | (u8() << 8) | u8(); }
    private int u32() throws IOException { return (u8() << 24) | u24(); }

    /** Đọc một đoạn; trả về nội dung nếu vừa nhận xong một lệnh AMF. */
    private List<Object> read() throws IOException {
        int first = u8(), fmt = first >> 6, csid = first & 63;
        if (csid == 0) csid = 64 + u8();
        else if (csid == 1) csid = 64 + u8() + (u8() << 8);
        Chunk c = chunks.get(csid);
        if (c == null) { c = new Chunk(); chunks.put(csid, c); }
        boolean fresh = c.buffer.size() == 0;
        if (fmt < 3) {
            int t = u24();
            if (fmt < 2) { c.length = u24(); c.type = u8(); }
            if (fmt == 0) c.stream = Integer.reverseBytes(u32());
            c.extended = t == 0xFFFFFF;
            if (c.extended) t = u32();
            if (fmt == 0) { c.time = t; c.delta = 0; } else { c.delta = t; c.time += t; }
        } else {
            if (c.extended) u32();
            if (fresh) c.time += c.delta;
        }
        int n = Math.min(inChunk, c.length - c.buffer.size());
        if (n < 0 || c.length > 1 << 22) throw new IOException("Dữ liệu từ máy chủ bị lỗi");
        byte[] part = new byte[n];
        in.readFully(part);
        received += n;
        c.buffer.write(part, 0, n);
        if (received - acked >= window / 2) {
            acked = received;
            control(3, int32((int) received));
        }
        if (c.buffer.size() < c.length) return null;
        byte[] d = c.buffer.toByteArray();
        c.buffer.reset();

        if (c.type == 1 && d.length >= 4) inChunk = Math.max(1, toInt(d, 0) & 0x7FFFFFFF);
        else if (c.type == 5 && d.length >= 4) window = Math.max(10000, toInt(d, 0) & 0xFFFFFFFFL);
        else if (c.type == 4 && d.length >= 6 && d[1] == 6) {
            byte[] pong = d.clone();
            pong[1] = 7;
            control(4, pong);
        } else if (c.type == 20 || c.type == 17) {
            List<Object> r = parse(d, c.type == 17 ? 1 : 0);
            if ("live".equals(state) && !r.isEmpty() && "onStatus".equals(r.get(0))) {
                String code = code(r);
                if (code.contains("Failed") || code.contains("BadName") || code.contains("Rejected") || code.contains("Unpublish")) {
                    throw new IOException("Máy chủ ngắt: " + code);
                }
            }
            return r;
        }
        return null;
    }

    /* ===== Ghi ===== */
    private final Object writeLock = new Object();

    private void send(int csid, int type, int time, int stream, byte[] data, int chunk) throws IOException {
        synchronized (writeLock) { write(csid, type, time, stream, data, chunk); }
    }

    private void write(int csid, int type, int time, int stream, byte[] data, int chunk) throws IOException {
        boolean ext = (time & 0xFFFFFFFFL) >= 0xFFFFFF;
        out.write(csid);
        write24(out, ext ? 0xFFFFFF : time);
        write24(out, data.length);
        out.write(type);
        out.write(int32(Integer.reverseBytes(stream)));
        if (ext) out.write(int32(time));
        for (int at = 0; at < data.length; at += chunk) {
            if (at > 0) {
                out.write(0xC0 | csid);
                if (ext) out.write(int32(time));
            }
            out.write(data, at, Math.min(chunk, data.length - at));
        }
        out.flush();
    }

    private void control(int type, byte[] data) throws IOException { send(2, type, 0, 0, data, OUT_CHUNK); }

    private void command(int stream, String name, int txn, Object... args) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        amf(b, name);
        amf(b, (double) txn);
        for (Object a : args) amf(b, a);
        send(3, 20, 0, stream, b.toByteArray(), OUT_CHUNK);
    }

    private void writeLoop() {
        try {
            while (!closed) {
                Msg m = queue.poll(300, java.util.concurrent.TimeUnit.MILLISECONDS);
                if (m == null) continue;
                queuedBytes.addAndGet(-m.data.length);
                send(m.csid, m.type, m.time, streamId, m.data, OUT_CHUNK);
                synchronized (this) { sentBytes += m.data.length; }
            }
        } catch (Exception e) {
            fail("Mất kết nối khi đang gửi");
        }
    }

    private void enqueue(Msg m) {
        queuedBytes.addAndGet(m.data.length);
        queue.add(m);
    }

    /** Cấu hình H.264 (AVCDecoderConfigurationRecord). */
    public synchronized void setVideoConfig(byte[] avcC) {
        videoConfig = avcC.clone();
        videoSent = false;
        needKey = true;
    }

    /** Một khung H.264 dạng AVCC (mỗi NAL có 4 byte độ dài đứng trước). */
    public synchronized void video(long timeMs, boolean keyFrame, byte[] avcc) {
        if (closed || !"live".equals(state) || videoConfig == null) return;
        if (queuedBytes.get() > Math.max(512 * 1024, kbps * 125 * 2)) {
            // Mạng chậm quá 2 giây: bỏ hình đang chờ, đợi khung khoá kế tiếp
            needKey = true;
            for (Msg m : queue) if (m.droppable && queue.remove(m)) { queuedBytes.addAndGet(-m.data.length); dropped++; }
        }
        if (needKey && !keyFrame) { dropped++; return; }
        needKey = false;
        if (!videoSent) {
            enqueue(new Msg(6, 9, (int) timeMs, tag(0x17, 0, videoConfig), false));
            videoSent = true;
        }
        enqueue(new Msg(6, 9, (int) timeMs, tag(keyFrame ? 0x17 : 0x27, 1, avcc), true));
    }

    private static byte[] tag(int head, int kind, byte[] data) {
        byte[] r = new byte[data.length + 5];
        r[0] = (byte) head;
        r[1] = (byte) kind;
        System.arraycopy(data, 0, r, 5, data.length);
        return r;
    }

    /** Cấu hình AAC (AudioSpecificConfig). */
    public synchronized void setAudioConfig(byte[] asc) {
        audioConfig = asc.clone();
        audioSent = false;
    }

    /** Một khung AAC thô (không có phần đầu ADTS). */
    public synchronized void audio(long timeMs, byte[] aac) {
        if (closed || !"live".equals(state) || audioConfig == null) return;
        if (queuedBytes.get() > MAX_QUEUE_BYTES) { fail("Mạng quá yếu, không gửi kịp"); return; }
        if (!audioSent) {
            enqueue(new Msg(5, 8, (int) timeMs, join((byte) 0, audioConfig), false));
            audioSent = true;
        }
        enqueue(new Msg(5, 8, (int) timeMs, join((byte) 1, aac), false));
    }

    private boolean videoSent, audioSent;

    private static byte[] join(byte kind, byte[] data) {
        byte[] r = new byte[data.length + 2];
        r[0] = (byte) 0xAF;
        r[1] = kind;
        System.arraycopy(data, 0, r, 2, data.length);
        return r;
    }

    /* ===== AMF0 ===== */
    private static void amf(ByteArrayOutputStream b, Object v) {
        if (v == null) b.write(5);
        else if (v instanceof Double) {
            b.write(0);
            long bits = Double.doubleToLongBits((Double) v);
            for (int s = 56; s >= 0; s -= 8) b.write((int) (bits >>> s));
        } else if (v instanceof String) {
            b.write(2);
            text(b, (String) v);
        } else if (v instanceof Map) {
            b.write(3);
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                text(b, (String) e.getKey());
                amf(b, e.getValue());
            }
            write24(b, 9);
        }
    }

    private static void text(ByteArrayOutputStream b, String s) {
        byte[] u = s.getBytes(StandardCharsets.UTF_8);
        b.write(u.length >> 8);
        b.write(u.length);
        b.write(u, 0, u.length);
    }

    private static List<Object> parse(byte[] d, int from) {
        List<Object> r = new ArrayList<>();
        int[] at = {from};
        try {
            while (at[0] < d.length) r.add(value(d, at));
        } catch (RuntimeException ignored) {
            // Kiểu dữ liệu không cần dùng: giữ phần đã đọc được
        }
        return r;
    }

    private static Object value(byte[] d, int[] at) {
        int type = d[at[0]++] & 255;
        switch (type) {
            case 0: {
                long bits = 0;
                for (int i = 0; i < 8; i++) bits = (bits << 8) | (d[at[0]++] & 255);
                return Double.longBitsToDouble(bits);
            }
            case 1: return d[at[0]++] != 0;
            case 2: return string(d, at);
            case 3:
            case 8: {
                if (type == 8) at[0] += 4;
                Map<String, Object> m = new LinkedHashMap<>();
                while (true) {
                    String k = string(d, at);
                    if (k.isEmpty() && d[at[0]] == 9) { at[0]++; return m; }
                    m.put(k, value(d, at));
                }
            }
            case 5:
            case 6: return null;
            default: throw new IllegalStateException();
        }
    }

    private static String string(byte[] d, int[] at) {
        int n = ((d[at[0]] & 255) << 8) | (d[at[0] + 1] & 255);
        String s = new String(d, at[0] + 2, n, StandardCharsets.UTF_8);
        at[0] += 2 + n;
        return s;
    }

    private static byte[] int32(int v) {
        return new byte[]{(byte) (v >>> 24), (byte) (v >>> 16), (byte) (v >>> 8), (byte) v};
    }

    private static int toInt(byte[] d, int a) {
        return ((d[a] & 255) << 24) | ((d[a + 1] & 255) << 16) | ((d[a + 2] & 255) << 8) | (d[a + 3] & 255);
    }

    private static void write24(OutputStream o, int v) {
        try {
            o.write(v >>> 16);
            o.write(v >>> 8);
            o.write(v);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
