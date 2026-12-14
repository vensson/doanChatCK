package doanchat.view;

import doanchat.model.CallType;
import doanchat.view.CustomComponents.AvatarCircle;
import doanchat.view.CustomComponents.IconType;
import doanchat.view.CustomComponents.RoundedButton;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;

/**
 * Bright, clean Voice & Video Call Window.
 * In Video mode, shows live remote peer UDP video full-size + local self-view PiP bottom-right.
 */
public class CallWindow extends JFrame {

    public interface CallControlListener {
        void onToggleMic();
        void onToggleCamera();
        void onToggleVideoSource();
        void onEndCall();
    }

    private final CallType callType;
    private final String remoteDisplayName;
    private final String remoteUserId;
    private final CallControlListener controlListener;

    private JLabel statusLabel;
    private JLabel timerLabel;
    private RoundedButton micButton;
    private RoundedButton cameraButton;
    private RoundedButton sourceButton;
    private VideoCanvasPanel videoCanvas;

    private volatile BufferedImage remoteFrame;
    private volatile BufferedImage localFrame;

    public CallWindow(String remoteDisplayName, String remoteUserId, CallType callType,
                      CallControlListener controlListener) {
        super((callType == CallType.VIDEO ? "Video Call — " : "Voice Call — ") + remoteDisplayName);
        this.remoteDisplayName = remoteDisplayName;
        this.remoteUserId = remoteUserId;
        this.callType = callType;
        this.controlListener = controlListener;
        initUI();
    }

    private void initUI() {
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setSize(callType == CallType.VIDEO ? 780 : 460, callType == CallType.VIDEO ? 580 : 420);
        setLocationRelativeTo(null);
        getContentPane().setBackground(CustomComponents.BG_DARKEST);
        setLayout(new BorderLayout());

        // Top Light Header
        JPanel topBar = new JPanel(new BorderLayout(10, 0));
        topBar.setBackground(Color.WHITE);
        topBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, CustomComponents.BORDER_SUBTLE),
                new EmptyBorder(12, 18, 12, 18)
        ));

        JPanel leftInfo = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        leftInfo.setOpaque(false);
        JLabel icon = new JLabel(CustomComponents.createVectorIcon(
                callType == CallType.VIDEO ? IconType.VIDEO : IconType.PHONE,
                CustomComponents.ACCENT_BLUE, 20));
        JLabel peerLbl = new JLabel(remoteDisplayName + " (" + remoteUserId + ")");
        peerLbl.setFont(new Font("Segoe UI", Font.BOLD, 15));
        peerLbl.setForeground(CustomComponents.TEXT_PRIMARY);

        statusLabel = new JLabel("Đang kết nối...");
        statusLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        statusLabel.setForeground(CustomComponents.CALL_GREEN);

        leftInfo.add(icon);
        leftInfo.add(peerLbl);
        leftInfo.add(statusLabel);

        timerLabel = new JLabel("00:00");
        timerLabel.setFont(new Font("Consolas", Font.BOLD, 15));
        timerLabel.setForeground(CustomComponents.ACCENT_BLUE);

        topBar.add(leftInfo, BorderLayout.WEST);
        topBar.add(timerLabel, BorderLayout.EAST);
        add(topBar, BorderLayout.NORTH);

        // Center Stage
        if (callType == CallType.VIDEO) {
            videoCanvas = new VideoCanvasPanel();
            add(videoCanvas, BorderLayout.CENTER);
        } else {
            JPanel voiceStage = new JPanel();
            voiceStage.setLayout(new BoxLayout(voiceStage, BoxLayout.Y_AXIS));
            voiceStage.setBackground(CustomComponents.BG_DARKEST);
            voiceStage.setBorder(new EmptyBorder(50, 20, 40, 20));

            AvatarCircle bigAvatar = new AvatarCircle(remoteDisplayName, remoteUserId, 110, true, true);
            bigAvatar.setAlignmentX(CENTER_ALIGNMENT);

            JLabel bigName = new JLabel(remoteDisplayName);
            bigName.setFont(new Font("Segoe UI", Font.BOLD, 22));
            bigName.setForeground(CustomComponents.TEXT_PRIMARY);
            bigName.setAlignmentX(CENTER_ALIGNMENT);

            JLabel handle = new JLabel(remoteUserId + "  •  Âm thanh P2P UDP 16kHz");
            handle.setFont(new Font("Segoe UI", Font.PLAIN, 13));
            handle.setForeground(CustomComponents.TEXT_MUTED);
            handle.setAlignmentX(CENTER_ALIGNMENT);

            voiceStage.add(Box.createVerticalGlue());
            voiceStage.add(bigAvatar);
            voiceStage.add(Box.createVerticalStrut(16));
            voiceStage.add(bigName);
            voiceStage.add(Box.createVerticalStrut(6));
            voiceStage.add(handle);
            voiceStage.add(Box.createVerticalGlue());
            add(voiceStage, BorderLayout.CENTER);
        }

        // Bottom Light Control Bar
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.CENTER, 16, 12));
        controls.setBackground(Color.WHITE);
        controls.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, CustomComponents.BORDER_SUBTLE));

        micButton = new RoundedButton("Tắt Mic",
                CustomComponents.BG_INPUT, CustomComponents.BG_HOVER, CustomComponents.TEXT_PRIMARY, 12);
        micButton.setIcon(CustomComponents.createVectorIcon(IconType.MIC, CustomComponents.TEXT_PRIMARY, 15));
        micButton.setBorderColor(CustomComponents.BORDER_SUBTLE);
        micButton.setPreferredSize(new Dimension(130, 42));
        micButton.addActionListener(e -> {
            if (controlListener != null) controlListener.onToggleMic();
        });
        controls.add(micButton);

        if (callType == CallType.VIDEO) {
            cameraButton = new RoundedButton("Tắt Camera",
                    CustomComponents.BG_INPUT, CustomComponents.BG_HOVER, CustomComponents.TEXT_PRIMARY, 12);
            cameraButton.setIcon(CustomComponents.createVectorIcon(IconType.CAMERA, CustomComponents.TEXT_PRIMARY, 15));
            cameraButton.setBorderColor(CustomComponents.BORDER_SUBTLE);
            cameraButton.setPreferredSize(new Dimension(138, 42));
            cameraButton.addActionListener(e -> {
                if (controlListener != null) controlListener.onToggleCamera();
            });
            controls.add(cameraButton);

            sourceButton = new RoundedButton("Chia sẻ màn hình",
                    CustomComponents.CHIP_BG, CustomComponents.CHIP_HOVER, CustomComponents.ACCENT_BLUE, 12);
            sourceButton.setIcon(CustomComponents.createVectorIcon(IconType.VIDEO, CustomComponents.ACCENT_BLUE, 15));
            sourceButton.setBorderColor(CustomComponents.CHIP_BORDER);
            sourceButton.setPreferredSize(new Dimension(165, 42));
            sourceButton.addActionListener(e -> {
                if (controlListener != null) controlListener.onToggleVideoSource();
            });
            controls.add(sourceButton);
        }

        RoundedButton endBtn = new RoundedButton("Kết thúc",
                CustomComponents.DANGER_RED, CustomComponents.DANGER_RED_HOVER, Color.WHITE, 12);
        endBtn.setIcon(CustomComponents.createVectorIcon(IconType.CLOSE, Color.WHITE, 15));
        endBtn.setPreferredSize(new Dimension(135, 42));
        endBtn.addActionListener(e -> {
            if (controlListener != null) controlListener.onEndCall();
        });
        controls.add(endBtn);

        add(controls, BorderLayout.SOUTH);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (controlListener != null) controlListener.onEndCall();
            }
        });
    }

    public void setCallStatus(String text) {
        statusLabel.setText(text);
    }

    public void setDurationText(String mmss) {
        timerLabel.setText(mmss);
    }

    public void setMicMuted(boolean muted) {
        micButton.setText(muted ? "Bật Mic" : "Tắt Mic");
        micButton.setColors(
                muted ? new Color(254, 243, 199) : CustomComponents.BG_INPUT,
                muted ? new Color(253, 230, 138) : CustomComponents.BG_HOVER
        );
    }

    public void setCameraEnabled(boolean enabled) {
        if (cameraButton != null) {
            cameraButton.setText(enabled ? "Tắt Camera" : "Bật Camera");
            cameraButton.setColors(
                    enabled ? CustomComponents.BG_INPUT : new Color(254, 243, 199),
                    enabled ? CustomComponents.BG_HOVER : new Color(253, 230, 138)
            );
        }
    }

    public void setScreenShareActive(boolean screenShare) {
        if (sourceButton != null) {
            sourceButton.setText(screenShare ? "Về Camera" : "Chia sẻ màn hình");
        }
    }

    public void updateRemoteFrame(BufferedImage frame) {
        this.remoteFrame = frame;
        if (videoCanvas != null) {
            SwingUtilities.invokeLater(videoCanvas::repaint);
        }
    }

    public void updateLocalFrame(BufferedImage frame) {
        this.localFrame = frame;
        if (videoCanvas != null) {
            SwingUtilities.invokeLater(videoCanvas::repaint);
        }
    }

    private class VideoCanvasPanel extends JPanel {
        VideoCanvasPanel() {
            setBackground(new Color(226, 234, 245));
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int w = getWidth();
            int h = getHeight();

            // Main large screen: Remote peer video
            BufferedImage rf = remoteFrame;
            if (rf != null) {
                g2.drawImage(rf, 14, 14, w - 28, h - 28, null);
                g2.setColor(CustomComponents.BORDER_SUBTLE);
                g2.drawRoundRect(14, 14, w - 29, h - 29, 12, 12);
            } else {
                g2.setColor(new Color(20, 32, 58));
                g2.fillRoundRect(14, 14, w - 28, h - 28, 16, 16);
                g2.setColor(Color.WHITE);
                g2.setFont(new Font("Segoe UI", Font.BOLD, 16));
                String waitMsg = "Đang chờ " + remoteDisplayName + " chấp nhận & phát Video UDP...";
                int sw = g2.getFontMetrics().stringWidth(waitMsg);
                g2.drawString(waitMsg, (w - sw) / 2, h / 2);
            }

            // Picture-in-Picture (bottom-right corner): Local self-view
            int pipW = Math.min(220, Math.max(150, w / 4));
            int pipH = (pipW * 3) / 4;
            int pipX = w - pipW - 28;
            int pipY = h - pipH - 28;

            g2.setColor(Color.WHITE);
            g2.fillRoundRect(pipX - 3, pipY - 3, pipW + 6, pipH + 6, 12, 12);

            BufferedImage lf = localFrame;
            if (lf != null) {
                g2.drawImage(lf, pipX, pipY, pipW, pipH, null);
            } else {
                g2.setColor(new Color(30, 41, 59));
                g2.fillRect(pipX, pipY, pipW, pipH);
            }
            g2.setColor(CustomComponents.ACCENT_BLUE);
            g2.drawRoundRect(pipX - 1, pipY - 1, pipW + 1, pipH + 1, 10, 10);

            g2.setColor(new Color(0, 104, 255, 210));
            g2.fillRoundRect(pipX + 6, pipY + 6, 72, 20, 8, 8);
            g2.setColor(Color.WHITE);
            g2.setFont(new Font("Segoe UI", Font.BOLD, 10));
            g2.drawString("Camera Tôi", pipX + 12, pipY + 20);

            g2.dispose();
        }
    }
}
