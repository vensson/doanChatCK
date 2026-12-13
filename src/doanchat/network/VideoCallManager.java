package doanchat.network;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

/**
 * Real-time P2P UDP Video Streaming engine (~18 FPS).
 * Captures frames via a live animated virtual camera canvas (pure Java SE Graphics2D, 320x240),
 * compresses each frame to JPEG, chunks packets safely for LAN MTU (1200 bytes/chunk),
 * streams over UDP DatagramSocket, and reassembles remote frames for live display.
 */
public class VideoCallManager {

    private static final int FRAME_WIDTH = 320;
    private static final int FRAME_HEIGHT = 240;
    private static final int TARGET_FPS = 18;
    private static final long FRAME_INTERVAL_MS = 1000L / TARGET_FPS;
    private static final int MAX_CHUNK_PAYLOAD = 1200;
    private static final int HEADER_BYTES = 8; // frameId(4) + chunkIndex(2) + totalChunks(2)
    private static final float JPEG_QUALITY = 0.55f;
    private static final DateTimeFormatter CLOCK_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    public interface VideoFrameListener {
        void onLocalFrame(BufferedImage frame);
        void onRemoteFrame(BufferedImage frame);
    }

    private static final class FrameAssembly {
        final byte[][] chunks;
        final long createdAtMillis;
        int receivedCount;

        FrameAssembly(int totalChunks) {
            this.chunks = new byte[totalChunks][];
            this.createdAtMillis = System.currentTimeMillis();
        }
    }

    private final String localDisplayName;
    private final String localUserId;
    private final AtomicBoolean active = new AtomicBoolean(false);
    private final AtomicBoolean cameraEnabled = new AtomicBoolean(true);
    private final AtomicInteger frameSequence = new AtomicInteger(0);

    private DatagramSocket udpSocket;
    private volatile int localUdpPort;
    private volatile VideoFrameListener frameListener;
    private volatile InetAddress remoteAddress;
    private volatile int remoteVideoUdpPort;
    private Thread captureThread;
    private Thread receiveThread;

    public VideoCallManager(int requestedUdpPort, String localDisplayName, String localUserId) throws SocketException {
        this.localDisplayName = localDisplayName;
        this.localUserId = localUserId;
        this.udpSocket = new DatagramSocket(requestedUdpPort);
        this.udpSocket.setSoTimeout(300);
        this.localUdpPort = this.udpSocket.getLocalPort();
    }

    public int getLocalUdpPort() {
        return localUdpPort;
    }

    public void setFrameListener(VideoFrameListener listener) {
        this.frameListener = listener;
    }

    public boolean isActive() {
        return active.get();
    }

    public boolean isCameraEnabled() {
        return cameraEnabled.get();
    }

    public void setCameraEnabled(boolean enabled) {
        this.cameraEnabled.set(enabled);
    }

    /**
     * Starts local camera preview immediately (e.g. while ringing before remote peer accepts).
     */
    public synchronized void startLocalPreview() {
        this.remoteAddress = null;
        this.remoteVideoUdpPort = 0;
        if (active.get()) {
            return;
        }
        active.set(true);
        cameraEnabled.set(true);
        captureThread = new Thread(this::captureAndSendLoop, "VideoCall-Capture");
        captureThread.setDaemon(true);
        captureThread.start();
    }

    public synchronized void startVideoCall(String remoteIp, int remoteUdpPort) throws IOException {
        if (udpSocket == null || udpSocket.isClosed()) {
            udpSocket = new DatagramSocket(localUdpPort);
            udpSocket.setSoTimeout(300);
            localUdpPort = udpSocket.getLocalPort();
        }
        this.remoteAddress = InetAddress.getByName(remoteIp);
        this.remoteVideoUdpPort = remoteUdpPort;
        active.set(true);

        if (receiveThread == null || !receiveThread.isAlive()) {
            receiveThread = new Thread(this::receiveLoop, "VideoCall-Receive");
            receiveThread.setDaemon(true);
            receiveThread.start();
        }
        if (captureThread == null || !captureThread.isAlive()) {
            captureThread = new Thread(this::captureAndSendLoop, "VideoCall-Capture");
            captureThread.setDaemon(true);
            captureThread.start();
        }
    }

    private void captureAndSendLoop() {
        int tick = 0;
        while (active.get()) {
            long frameStart = System.currentTimeMillis();
            try {
                BufferedImage frame = renderCameraFrame(tick++, cameraEnabled.get());
                VideoFrameListener listener = this.frameListener;
                if (listener != null) {
                    listener.onLocalFrame(frame);
                }
                InetAddress targetAddr = this.remoteAddress;
                int targetPort = this.remoteVideoUdpPort;
                if (targetAddr != null && targetPort > 0 && udpSocket != null && !udpSocket.isClosed()) {
                    byte[] jpegBytes = compressToJpeg(frame);
                    sendChunkedFrame(jpegBytes, targetAddr, targetPort);
                }
            } catch (IOException ignored) {
                if (!active.get()) break;
            }
            long elapsed = System.currentTimeMillis() - frameStart;
            long sleepMs = FRAME_INTERVAL_MS - elapsed;
            if (sleepMs > 0) {
                try {
                    Thread.sleep(sleepMs);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }

    private void sendChunkedFrame(byte[] jpegBytes, InetAddress remoteAddress, int remoteUdpPort) throws IOException {
        int frameId = frameSequence.incrementAndGet();
        int totalChunks = (jpegBytes.length + MAX_CHUNK_PAYLOAD - 1) / MAX_CHUNK_PAYLOAD;
        if (totalChunks <= 0 || totalChunks > 256) {
            return;
        }
        for (int idx = 0; idx < totalChunks; idx++) {
            int offset = idx * MAX_CHUNK_PAYLOAD;
            int len = Math.min(MAX_CHUNK_PAYLOAD, jpegBytes.length - offset);
            byte[] packetData = new byte[HEADER_BYTES + len];
            ByteBuffer bb = ByteBuffer.wrap(packetData);
            bb.putInt(frameId);
            bb.putShort((short) idx);
            bb.putShort((short) totalChunks);
            System.arraycopy(jpegBytes, offset, packetData, HEADER_BYTES, len);

            DatagramPacket packet = new DatagramPacket(packetData, packetData.length, remoteAddress, remoteUdpPort);
            udpSocket.send(packet);
        }
    }

    private void receiveLoop() {
        byte[] buffer = new byte[HEADER_BYTES + MAX_CHUNK_PAYLOAD + 64];
        Map<Integer, FrameAssembly> assemblies = new ConcurrentHashMap<>();
        int lastDeliveredFrameId = -1;

        while (active.get()) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                udpSocket.receive(packet);
                int len = packet.getLength();
                if (len <= HEADER_BYTES) {
                    continue;
                }
                ByteBuffer bb = ByteBuffer.wrap(packet.getData(), 0, len);
                int frameId = bb.getInt();
                int chunkIdx = Short.toUnsignedInt(bb.getShort());
                int totalChunks = Short.toUnsignedInt(bb.getShort());

                if (frameId <= lastDeliveredFrameId || totalChunks <= 0 || chunkIdx >= totalChunks) {
                    continue;
                }

                FrameAssembly asm = assemblies.computeIfAbsent(frameId, k -> new FrameAssembly(totalChunks));
                if (asm.chunks.length == totalChunks && asm.chunks[chunkIdx] == null) {
                    byte[] payload = new byte[len - HEADER_BYTES];
                    System.arraycopy(packet.getData(), HEADER_BYTES, payload, 0, payload.length);
                    asm.chunks[chunkIdx] = payload;
                    asm.receivedCount++;

                    if (asm.receivedCount == totalChunks) {
                        assemblies.remove(frameId);
                        lastDeliveredFrameId = frameId;
                        BufferedImage decoded = reassembleAndDecode(asm);
                        VideoFrameListener listener = this.frameListener;
                        if (decoded != null && listener != null) {
                            listener.onRemoteFrame(decoded);
                        }
                    }
                }

                // Prune stale incomplete frames older than 600ms
                if (assemblies.size() > 8) {
                    long now = System.currentTimeMillis();
                    assemblies.entrySet().removeIf(e -> now - e.getValue().createdAtMillis > 600);
                }
            } catch (SocketTimeoutException ignored) {
            } catch (IOException ex) {
                if (!active.get()) break;
            }
        }
    }

    private BufferedImage reassembleAndDecode(FrameAssembly asm) {
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            for (byte[] chunk : asm.chunks) {
                if (chunk == null) return null;
                baos.write(chunk);
            }
            return ImageIO.read(new ByteArrayInputStream(baos.toByteArray()));
        } catch (IOException ex) {
            return null;
        }
    }

    private byte[] compressToJpeg(BufferedImage image) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(16_384);
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) {
            ImageIO.write(image, "jpg", baos);
            return baos.toByteArray();
        }
        ImageWriter writer = writers.next();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(baos)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(JPEG_QUALITY);
            }
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return baos.toByteArray();
    }

    /**
     * Generates a smooth 18 FPS live studio canvas frame (virtual webcam feed)
     * using pure Java 2D graphics when no external webcam driver is present.
     */
    private BufferedImage renderCameraFrame(int tick, boolean camOn) {
        BufferedImage img = new BufferedImage(FRAME_WIDTH, FRAME_HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = img.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        if (!camOn) {
            g2.setColor(new Color(15, 23, 42));
            g2.fillRect(0, 0, FRAME_WIDTH, FRAME_HEIGHT);
            g2.setColor(new Color(51, 65, 85));
            g2.fillOval(FRAME_WIDTH / 2 - 36, FRAME_HEIGHT / 2 - 46, 72, 72);
            g2.setColor(Color.WHITE);
            g2.setFont(new Font("Segoe UI", Font.BOLD, 14));
            drawCentered(g2, "Camera đã tắt", FRAME_WIDTH / 2, FRAME_HEIGHT / 2 + 46);
            g2.setFont(new Font("Segoe UI", Font.PLAIN, 12));
            g2.setColor(new Color(148, 163, 184));
            drawCentered(g2, localDisplayName + " (" + localUserId + ")", FRAME_WIDTH / 2, FRAME_HEIGHT / 2 + 66);
            g2.dispose();
            return img;
        }

        // Animated deep gradient background
        float phase = (float) Math.sin(tick * 0.08);
        Color topColor = new Color(18, 32, 68);
        Color bottomColor = new Color(30 + (int) (14 * (phase + 1)), 58, 118);
        g2.setPaint(new GradientPaint(0, 0, topColor, FRAME_WIDTH, FRAME_HEIGHT, bottomColor));
        g2.fillRect(0, 0, FRAME_WIDTH, FRAME_HEIGHT);

        // Subtle moving ambient light circles
        int cx = FRAME_WIDTH / 2;
        int cy = FRAME_HEIGHT / 2 - 14;
        int pulse = (int) (10 * Math.sin(tick * 0.16));
        g2.setColor(new Color(56, 189, 248, 42));
        g2.fillOval(cx - 54 - pulse / 2, cy - 54 - pulse / 2, 108 + pulse, 108 + pulse);

        // Avatar circle
        g2.setColor(new Color(37, 99, 235));
        g2.fillOval(cx - 38, cy - 38, 76, 76);
        String initial = (localDisplayName != null && !localDisplayName.isBlank())
                ? localDisplayName.substring(0, 1).toUpperCase() : "U";
        g2.setColor(Color.WHITE);
        g2.setFont(new Font("Segoe UI", Font.BOLD, 30));
        FontMetrics fm = g2.getFontMetrics();
        g2.drawString(initial, cx - fm.stringWidth(initial) / 2, cy + fm.getAscent() / 2 - 4);

        // Live animated waveform bars
        g2.setColor(new Color(56, 189, 248, 200));
        for (int i = 0; i < 9; i++) {
            int h = 6 + (int) (12 * Math.abs(Math.sin(tick * 0.25 + i * 0.7)));
            int bx = cx - 42 + i * 10;
            g2.fillRoundRect(bx, cy + 48 - h / 2, 5, h, 3, 3);
        }

        // Top-left LIVE badge
        g2.setColor(new Color(220, 38, 38));
        g2.fillRoundRect(12, 12, 52, 20, 10, 10);
        g2.setColor(Color.WHITE);
        g2.setFont(new Font("Segoe UI", Font.BOLD, 10));
        g2.drawString("● LIVE", 19, 25);

        // Top-right clock
        g2.setColor(new Color(226, 232, 240));
        g2.setFont(new Font("Consolas", Font.PLAIN, 11));
        g2.drawString(LocalTime.now().format(CLOCK_FMT), FRAME_WIDTH - 68, 25);

        // Bottom nameplate
        g2.setColor(new Color(15, 23, 42, 170));
        g2.fillRoundRect(12, FRAME_HEIGHT - 38, FRAME_WIDTH - 24, 26, 10, 10);
        g2.setColor(Color.WHITE);
        g2.setFont(new Font("Segoe UI", Font.BOLD, 12));
        drawCentered(g2, localDisplayName + " (" + localUserId + ")", FRAME_WIDTH / 2, FRAME_HEIGHT - 21);

        g2.dispose();
        return img;
    }

    private void drawCentered(Graphics2D g2, String text, int x, int y) {
        FontMetrics fm = g2.getFontMetrics();
        g2.drawString(text, x - fm.stringWidth(text) / 2, y);
    }

    public synchronized void stopVideoCall() {
        active.set(false);
        if (captureThread != null) {
            captureThread.interrupt();
            captureThread = null;
        }
        if (receiveThread != null) {
            receiveThread.interrupt();
            receiveThread = null;
        }
    }

    public synchronized void shutdown() {
        stopVideoCall();
        if (udpSocket != null && !udpSocket.isClosed()) {
            udpSocket.close();
        }
    }
}

