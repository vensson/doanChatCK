package doanchat.network;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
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
 * Real-time P2P UDP Video Streaming engine (~16 FPS).
 * Uses the real hardware device webcam on Windows via native DirectShow bridge (data/webcam_bridge.exe),
 * with seamless fallback to Virtual Camera or Live Screen Share if no webcam is free/available.
 */
public class VideoCallManager {

    public enum VideoSourceMode {
        DEVICE_WEBCAM("Camera thiết bị"),
        SCREEN_SHARE("Chia sẻ màn hình");

        private final String label;
        VideoSourceMode(String label) { this.label = label; }
        public String getLabel() { return label; }
    }

    private static final int FRAME_WIDTH = 320;
    private static final int FRAME_HEIGHT = 240;
    private static final int TARGET_FPS = 16;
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

    private volatile String localDisplayName;
    private volatile String localUserId;
    private final AtomicBoolean active = new AtomicBoolean(false);
    private final AtomicBoolean cameraEnabled = new AtomicBoolean(true);
    private final AtomicInteger frameSequence = new AtomicInteger(0);
    private final AtomicInteger sessionGeneration = new AtomicInteger(0);
    private volatile VideoSourceMode sourceMode = VideoSourceMode.DEVICE_WEBCAM;

    private DatagramSocket udpSocket;
    private volatile int localUdpPort;
    private volatile VideoFrameListener frameListener;
    private volatile InetAddress remoteAddress;
    private volatile int remoteVideoUdpPort;

    private volatile Process webcamProcess;
    private volatile BufferedImage latestWebcamFrame;
    private volatile byte[] latestWebcamJpeg;
    private volatile long lastWebcamFrameTime;
    private Robot screenRobot;

    public VideoCallManager(int requestedUdpPort, String localDisplayName, String localUserId) throws SocketException {
        this.localDisplayName = localDisplayName;
        this.localUserId = localUserId;
        this.udpSocket = new DatagramSocket(requestedUdpPort);
        this.udpSocket.setSoTimeout(300);
        this.localUdpPort = this.udpSocket.getLocalPort();
    }

    public void updateIdentity(String displayName, String userId) {
        if (displayName != null && !displayName.isBlank()) this.localDisplayName = displayName;
        if (userId != null && !userId.isBlank()) this.localUserId = userId;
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

    public VideoSourceMode getSourceMode() {
        return sourceMode;
    }

    public void setSourceMode(VideoSourceMode mode) {
        this.sourceMode = mode != null ? mode : VideoSourceMode.DEVICE_WEBCAM;
    }

    public synchronized void startLocalPreview() {
        this.remoteAddress = null;
        this.remoteVideoUdpPort = 0;
        int gen = sessionGeneration.incrementAndGet();
        active.set(true);
        cameraEnabled.set(true);
        startWebcamBridge(gen);

        Thread captureThread = new Thread(() -> captureAndSendLoop(gen), "VideoCall-Capture-" + gen);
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
        int gen = sessionGeneration.incrementAndGet();
        active.set(true);
        startWebcamBridge(gen);

        Thread receiveThread = new Thread(() -> receiveLoop(gen), "VideoCall-Receive-" + gen);
        receiveThread.setDaemon(true);
        receiveThread.start();

        Thread captureThread = new Thread(() -> captureAndSendLoop(gen), "VideoCall-Capture-" + gen);
        captureThread.setDaemon(true);
        captureThread.start();
    }

    private void startWebcamBridge(int myGen) {
        if (webcamProcess != null && webcamProcess.isAlive()) {
            return; // Keep existing hardware camera open seamlessly between preview -> connected
        }
        Path bridgeExe = resolveWebcamBridgeExe();
        if (bridgeExe == null) {
            return;
        }
        Thread readerThread = new Thread(() -> {
            Process proc = null;
            try {
                ProcessBuilder pb = new ProcessBuilder(bridgeExe.toAbsolutePath().toString(), "0");
                pb.redirectErrorStream(false);
                proc = pb.start();
                webcamProcess = proc;

                try (DataInputStream in = new DataInputStream(proc.getInputStream())) {
                    while (active.get() && proc.isAlive()) {
                        int frameLen = in.readInt();
                        if (frameLen <= 0 || frameLen > 500_000) {
                            break;
                        }
                        byte[] jpeg = new byte[frameLen];
                        in.readFully(jpeg);
                        BufferedImage img = ImageIO.read(new ByteArrayInputStream(jpeg));
                        if (img != null) {
                            latestWebcamJpeg = jpeg;
                            latestWebcamFrame = img;
                            lastWebcamFrameTime = System.currentTimeMillis();
                        }
                    }
                }
            } catch (Exception ignored) {
                // Webcam unavailable or locked by another app -> seamless fallback
            } finally {
                if (proc != null && proc.isAlive()) {
                    proc.destroyForcibly();
                }
                if (webcamProcess == proc) {
                    webcamProcess = null;
                }
                if (!active.get()) {
                    latestWebcamFrame = null;
                    latestWebcamJpeg = null;
                }
            }
        }, "WebcamBridge-Reader-" + myGen);
        readerThread.setDaemon(true);
        readerThread.start();
    }

    private Path resolveWebcamBridgeExe() {
        Path rel = Paths.get("data", "webcam_bridge.exe");
        if (Files.isRegularFile(rel)) return rel;
        Path abs = Paths.get("D:", "laptrinhmang", "Doanchat", "data", "webcam_bridge.exe");
        if (Files.isRegularFile(abs)) return abs;
        return null;
    }

    private void stopWebcamBridge() {
        Process proc = webcamProcess;
        webcamProcess = null;
        if (proc != null) {
            try {
                proc.getOutputStream().close();
            } catch (Exception ignored) {
            }
            proc.destroyForcibly();
        }
        latestWebcamFrame = null;
        latestWebcamJpeg = null;
    }

    private void captureAndSendLoop(int myGen) {
        int tick = 0;
        while (active.get() && sessionGeneration.get() == myGen) {
            long frameStart = System.currentTimeMillis();
            try {
                BufferedImage frameToDisplay;
                byte[] jpegToSend;

                boolean camOn = cameraEnabled.get();
                boolean hasFreshWebcam = camOn
                        && sourceMode == VideoSourceMode.DEVICE_WEBCAM
                        && latestWebcamFrame != null
                        && latestWebcamJpeg != null
                        && (System.currentTimeMillis() - lastWebcamFrameTime < 2500L);

                if (hasFreshWebcam) {
                    frameToDisplay = latestWebcamFrame;
                    jpegToSend = latestWebcamJpeg;
                } else {
                    if (!camOn) {
                        frameToDisplay = renderFallbackFrame(tick++, false);
                    } else if (sourceMode == VideoSourceMode.SCREEN_SHARE) {
                        BufferedImage screen = captureScaledScreen();
                        frameToDisplay = screen != null ? screen : renderFallbackFrame(tick++, true);
                    } else {
                        frameToDisplay = renderFallbackFrame(tick++, true);
                    }
                    jpegToSend = null;
                }

                VideoFrameListener listener = this.frameListener;
                if (listener != null && frameToDisplay != null) {
                    listener.onLocalFrame(frameToDisplay);
                }

                InetAddress targetAddr = this.remoteAddress;
                int targetPort = this.remoteVideoUdpPort;
                if (targetAddr != null && targetPort > 0 && udpSocket != null && !udpSocket.isClosed() && frameToDisplay != null) {
                    byte[] payload = (jpegToSend != null) ? jpegToSend : compressToJpeg(frameToDisplay);
                    sendChunkedFrame(payload, targetAddr, targetPort);
                }
            } catch (Exception ignored) {
                if (!active.get() || sessionGeneration.get() != myGen) break;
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

    private BufferedImage captureScaledScreen() {
        try {
            if (screenRobot == null) {
                screenRobot = new Robot();
            }
            Rectangle screenRect = new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
            BufferedImage full = screenRobot.createScreenCapture(screenRect);
            BufferedImage scaled = new BufferedImage(FRAME_WIDTH, FRAME_HEIGHT, BufferedImage.TYPE_INT_RGB);
            Graphics2D g2 = scaled.createGraphics();
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.drawImage(full, 0, 0, FRAME_WIDTH, FRAME_HEIGHT, null);
            g2.dispose();
            return scaled;
        } catch (Exception ex) {
            return null;
        }
    }

    private void sendChunkedFrame(byte[] jpegBytes, InetAddress targetAddr, int targetPort) throws IOException {
        int frameId = frameSequence.incrementAndGet();
        int totalChunks = (jpegBytes.length + MAX_CHUNK_PAYLOAD - 1) / MAX_CHUNK_PAYLOAD;
        if (totalChunks <= 0 || totalChunks > 256) return;

        for (int idx = 0; idx < totalChunks; idx++) {
            int offset = idx * MAX_CHUNK_PAYLOAD;
            int len = Math.min(MAX_CHUNK_PAYLOAD, jpegBytes.length - offset);
            byte[] packetData = new byte[HEADER_BYTES + len];
            ByteBuffer bb = ByteBuffer.wrap(packetData);
            bb.putInt(frameId);
            bb.putShort((short) idx);
            bb.putShort((short) totalChunks);
            System.arraycopy(jpegBytes, offset, packetData, HEADER_BYTES, len);

            udpSocket.send(new DatagramPacket(packetData, packetData.length, targetAddr, targetPort));
        }
    }

    private void receiveLoop(int myGen) {
        byte[] buffer = new byte[HEADER_BYTES + MAX_CHUNK_PAYLOAD + 64];
        Map<Integer, FrameAssembly> assemblies = new ConcurrentHashMap<>();
        int lastDeliveredFrameId = -1;

        while (active.get() && sessionGeneration.get() == myGen) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                udpSocket.receive(packet);
                int len = packet.getLength();
                if (len <= HEADER_BYTES) continue;

                ByteBuffer bb = ByteBuffer.wrap(packet.getData(), 0, len);
                int frameId = bb.getInt();
                int chunkIdx = Short.toUnsignedInt(bb.getShort());
                int totalChunks = Short.toUnsignedInt(bb.getShort());

                if (totalChunks <= 0 || chunkIdx >= totalChunks) continue;

                if (frameId < lastDeliveredFrameId - 50) {
                    lastDeliveredFrameId = -1;
                    assemblies.clear();
                } else if (frameId <= lastDeliveredFrameId) {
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

                if (assemblies.size() > 8) {
                    long now = System.currentTimeMillis();
                    assemblies.entrySet().removeIf(e -> now - e.getValue().createdAtMillis > 600);
                }
            } catch (SocketTimeoutException ignored) {
            } catch (IOException ex) {
                if (!active.get() || sessionGeneration.get() != myGen) break;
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

    private BufferedImage renderFallbackFrame(int tick, boolean camOn) {
        BufferedImage img = new BufferedImage(FRAME_WIDTH, FRAME_HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = img.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        if (!camOn) {
            g2.setColor(new Color(22, 33, 56));
            g2.fillRect(0, 0, FRAME_WIDTH, FRAME_HEIGHT);
            g2.setColor(new Color(51, 65, 85));
            g2.fillOval(FRAME_WIDTH / 2 - 34, FRAME_HEIGHT / 2 - 46, 68, 68);
            g2.setColor(Color.WHITE);
            g2.setFont(new Font("Segoe UI", Font.BOLD, 14));
            drawCentered(g2, "Camera đã tắt", FRAME_WIDTH / 2, FRAME_HEIGHT / 2 + 44);
            g2.dispose();
            return img;
        }

        float phase = (float) Math.sin(tick * 0.08);
        g2.setPaint(new GradientPaint(0, 0, new Color(18, 36, 74), FRAME_WIDTH, FRAME_HEIGHT,
                new Color(28 + (int) (16 * (phase + 1)), 74, 152)));
        g2.fillRect(0, 0, FRAME_WIDTH, FRAME_HEIGHT);

        int cx = FRAME_WIDTH / 2;
        int cy = FRAME_HEIGHT / 2 - 14;
        int pulse = (int) (10 * Math.sin(tick * 0.16));
        g2.setColor(new Color(56, 189, 248, 48));
        g2.fillOval(cx - 52 - pulse / 2, cy - 52 - pulse / 2, 104 + pulse, 104 + pulse);

        g2.setColor(new Color(0, 104, 255));
        g2.fillOval(cx - 36, cy - 36, 72, 72);
        String initial = (localDisplayName != null && !localDisplayName.isBlank())
                ? localDisplayName.substring(0, 1).toUpperCase() : "U";
        g2.setColor(Color.WHITE);
        g2.setFont(new Font("Segoe UI", Font.BOLD, 28));
        FontMetrics fm = g2.getFontMetrics();
        g2.drawString(initial, cx - fm.stringWidth(initial) / 2, cy + fm.getAscent() / 2 - 4);

        g2.setColor(new Color(226, 232, 240));
        g2.setFont(new Font("Consolas", Font.PLAIN, 11));
        g2.drawString(LocalTime.now().format(CLOCK_FMT), FRAME_WIDTH - 68, 22);

        g2.setColor(new Color(15, 23, 42, 170));
        g2.fillRoundRect(12, FRAME_HEIGHT - 36, FRAME_WIDTH - 24, 24, 10, 10);
        g2.setColor(Color.WHITE);
        g2.setFont(new Font("Segoe UI", Font.BOLD, 12));
        drawCentered(g2, localDisplayName + " (" + localUserId + ")", FRAME_WIDTH / 2, FRAME_HEIGHT - 20);

        g2.dispose();
        return img;
    }

    private void drawCentered(Graphics2D g2, String text, int x, int y) {
        FontMetrics fm = g2.getFontMetrics();
        g2.drawString(text, x - fm.stringWidth(text) / 2, y);
    }

    public synchronized void stopVideoCall() {
        active.set(false);
        sessionGeneration.incrementAndGet();
        this.remoteAddress = null;
        this.remoteVideoUdpPort = 0;
        stopWebcamBridge();
    }

    public synchronized void shutdown() {
        stopVideoCall();
        if (udpSocket != null && !udpSocket.isClosed()) {
            udpSocket.close();
        }
    }
}
