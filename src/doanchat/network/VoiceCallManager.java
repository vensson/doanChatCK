package doanchat.network;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;

/**
 * Real-time Peer-to-Peer UDP Voice Call engine using Java Sound API.
 * Captures PCM audio via TargetDataLine (microphone) and plays incoming UDP audio via SourceDataLine (speaker).
 */
public class VoiceCallManager {

    // 16kHz, 16-bit signed PCM, mono, little-endian -> ~32 KB/s on LAN, crisp voice quality
    private static final float SAMPLE_RATE = 16000.0f;
    private static final int SAMPLE_SIZE_BITS = 16;
    private static final int CHANNELS = 1;
    private static final boolean SIGNED = true;
    private static final boolean BIG_ENDIAN = false;
    private static final int PACKET_BYTES = 640; // 20ms frame at 16kHz 16-bit mono

    public interface VoiceStatusListener {
        void onVoiceWarning(String warning);
    }

    private final AudioFormat audioFormat;
    private final AtomicBoolean active = new AtomicBoolean(false);
    private final AtomicBoolean muted = new AtomicBoolean(false);

    private DatagramSocket udpSocket;
    private TargetDataLine microphone;
    private SourceDataLine speaker;
    private Thread captureThread;
    private Thread playbackThread;
    private volatile int localUdpPort;
    private volatile VoiceStatusListener statusListener;

    public VoiceCallManager(int requestedUdpPort) throws SocketException {
        this.audioFormat = new AudioFormat(SAMPLE_RATE, SAMPLE_SIZE_BITS, CHANNELS, SIGNED, BIG_ENDIAN);
        this.udpSocket = new DatagramSocket(requestedUdpPort);
        this.udpSocket.setSoTimeout(500);
        this.localUdpPort = this.udpSocket.getLocalPort();
    }

    public void setStatusListener(VoiceStatusListener statusListener) {
        this.statusListener = statusListener;
    }

    public int getLocalUdpPort() {
        return localUdpPort;
    }

    public boolean isActive() {
        return active.get();
    }

    public boolean isMuted() {
        return muted.get();
    }

    public void setMuted(boolean muted) {
        this.muted.set(muted);
    }

    /**
     * Starts full-duplex UDP audio streaming directly with the remote peer.
     */
    public synchronized void startCall(String remoteIp, int remoteUdpPort) throws IOException {
        if (active.get()) {
            stopCall();
        }
        if (udpSocket == null || udpSocket.isClosed()) {
            udpSocket = new DatagramSocket(localUdpPort);
            udpSocket.setSoTimeout(500);
            localUdpPort = udpSocket.getLocalPort();
        }

        InetAddress remoteAddress = InetAddress.getByName(remoteIp);
        active.set(true);
        muted.set(false);

        // Open speaker line (playback)
        try {
            DataLine.Info speakerInfo = new DataLine.Info(SourceDataLine.class, audioFormat);
            if (AudioSystem.isLineSupported(speakerInfo)) {
                speaker = (SourceDataLine) AudioSystem.getLine(speakerInfo);
                speaker.open(audioFormat, PACKET_BYTES * 8);
                speaker.start();
            } else {
                notifyWarning("Không tìm thấy thiết bị loa hỗ trợ PCM 16kHz.");
            }
        } catch (LineUnavailableException | SecurityException ex) {
            notifyWarning("Không thể mở loa: " + ex.getMessage());
            speaker = null;
        }

        // Open microphone line (capture)
        try {
            DataLine.Info micInfo = new DataLine.Info(TargetDataLine.class, audioFormat);
            if (AudioSystem.isLineSupported(micInfo)) {
                microphone = (TargetDataLine) AudioSystem.getLine(micInfo);
                microphone.open(audioFormat, PACKET_BYTES * 8);
                microphone.start();
            } else {
                notifyWarning("Không tìm thấy micro hỗ trợ PCM 16kHz (chế độ chỉ nghe).");
            }
        } catch (LineUnavailableException | SecurityException ex) {
            notifyWarning("Không thể mở micro: " + ex.getMessage());
            microphone = null;
        }

        playbackThread = new Thread(this::receiveAudioLoop, "VoiceCall-Playback");
        playbackThread.setDaemon(true);
        playbackThread.start();

        captureThread = new Thread(() -> captureAudioLoop(remoteAddress, remoteUdpPort), "VoiceCall-Capture");
        captureThread.setDaemon(true);
        captureThread.start();
    }

    private void captureAudioLoop(InetAddress remoteAddress, int remoteUdpPort) {
        byte[] buffer = new byte[PACKET_BYTES];
        while (active.get()) {
            if (microphone == null) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    break;
                }
                continue;
            }
            int bytesRead = microphone.read(buffer, 0, buffer.length);
            if (bytesRead > 0 && !muted.get() && active.get()) {
                try {
                    DatagramPacket packet = new DatagramPacket(buffer, bytesRead, remoteAddress, remoteUdpPort);
                    udpSocket.send(packet);
                } catch (IOException ex) {
                    if (!active.get()) {
                        break;
                    }
                }
            }
        }
    }

    private void receiveAudioLoop() {
        byte[] buffer = new byte[PACKET_BYTES * 2];
        while (active.get()) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                udpSocket.receive(packet);
                if (speaker != null && packet.getLength() > 0 && active.get()) {
                    speaker.write(packet.getData(), 0, packet.getLength());
                }
            } catch (SocketTimeoutException ignored) {
                // Allows periodic check of active flag
            } catch (IOException ex) {
                if (!active.get()) {
                    break;
                }
            }
        }
    }

    /**
     * Stops the current voice call and releases audio hardware while keeping the UDP port bound for future calls.
     */
    public synchronized void stopCall() {
        active.set(false);
        if (microphone != null) {
            try {
                microphone.stop();
                microphone.close();
            } catch (Exception ignored) {
            }
            microphone = null;
        }
        if (speaker != null) {
            try {
                speaker.stop();
                speaker.flush();
                speaker.close();
            } catch (Exception ignored) {
            }
            speaker = null;
        }
        if (captureThread != null) {
            captureThread.interrupt();
            captureThread = null;
        }
        if (playbackThread != null) {
            playbackThread.interrupt();
            playbackThread = null;
        }
    }

    /**
     * Fully shuts down the VoiceCallManager including its UDP DatagramSocket.
     */
    public synchronized void shutdown() {
        stopCall();
        if (udpSocket != null && !udpSocket.isClosed()) {
            udpSocket.close();
        }
    }

    private void notifyWarning(String warning) {
        VoiceStatusListener listener = this.statusListener;
        if (listener != null) {
            listener.onVoiceWarning(warning);
        }
    }
}

