package doanchat.view;

import doanchat.model.ChatMessage;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JPopupMenu;
import javax.swing.JProgressBar;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.border.EmptyBorder;

/**
 * Modern Bright Light Flat UI components & custom-drawn Graphics2D vector icons
 * inspired by Zalo & Telegram Light.
 */
public final class CustomComponents {

    // Bright, Clean Light Flat Theme Palette (Zalo / Telegram Light)
    public static final Color BG_DARKEST = new Color(244, 247, 252);    // Main chat canvas (#F4F7FC)
    public static final Color BG_SIDEBAR = Color.WHITE;                  // Crisp white sidebar (#FFFFFF)
    public static final Color BG_SURFACE = Color.WHITE;                  // White cards & headers
    public static final Color BG_HOVER = new Color(241, 245, 252);       // Soft sky hover
    public static final Color BG_SELECTED = new Color(232, 242, 255);    // Ice-blue selected item
    public static final Color BG_INPUT = new Color(245, 248, 252);       // Soft input background
    public static final Color BORDER_SUBTLE = new Color(224, 231, 241);  // Clean light border
    public static final Color TEXT_PRIMARY = new Color(23, 33, 51);      // Crisp dark navy text
    public static final Color TEXT_MUTED = new Color(105, 119, 140);     // Soft slate secondary text
    public static final Color ACCENT_BLUE = new Color(0, 104, 255);      // Vibrant Zalo/Telegram blue
    public static final Color ACCENT_BLUE_HOVER = new Color(0, 86, 214);
    public static final Color BUBBLE_OUTGOING = new Color(0, 104, 255);
    public static final Color BUBBLE_INCOMING = Color.WHITE;
    public static final Color CHIP_BG = new Color(237, 245, 255);
    public static final Color CHIP_HOVER = new Color(219, 234, 254);
    public static final Color CHIP_BORDER = new Color(179, 212, 255);
    public static final Color ONLINE_GREEN = new Color(34, 197, 94);
    public static final Color CALL_GREEN = new Color(22, 163, 74);
    public static final Color CALL_GREEN_HOVER = new Color(21, 128, 61);
    public static final Color DANGER_RED = new Color(239, 68, 68);
    public static final Color DANGER_RED_HOVER = new Color(220, 38, 38);
    public static final Color WARNING_AMBER = new Color(217, 119, 6);
    public static final Color BANNER_WARN_BG = new Color(255, 248, 230);
    public static final Color BANNER_WARN_BORDER = new Color(253, 224, 138);

    private static final Color[] AVATAR_PALETTE = {
            new Color(0, 104, 255),
            new Color(16, 185, 129),
            new Color(124, 58, 237),
            new Color(236, 72, 153),
            new Color(245, 158, 11),
            new Color(14, 165, 233)
    };

    private CustomComponents() {
    }

    public static Color avatarColorFor(String key) {
        if (key == null || key.isEmpty()) return AVATAR_PALETTE[0];
        return AVATAR_PALETTE[Math.abs(key.toLowerCase().hashCode()) % AVATAR_PALETTE.length];
    }

    // ==================== Vector Icon Factory ====================

    public enum IconType {
        LOGO, PHONE, VIDEO, FILE, SEND, GROUP_ADD, USER_ADD, SEARCH, BLOCK, LOGOUT, MIC, CAMERA, BELL, CHECK, CLOSE
    }

    public static Icon createVectorIcon(IconType type, Color color, int size) {
        return new Icon() {
            @Override public int getIconWidth() { return size; }
            @Override public int getIconHeight() { return size; }

            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.translate(x, y);
                g2.setColor(color);
                g2.setStroke(new BasicStroke(Math.max(1.6f, size / 10f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

                int s = size;
                switch (type) {
                    case LOGO -> {
                        g2.setPaint(new GradientPaint(0, 0, new Color(0, 104, 255), s, s, new Color(56, 189, 248)));
                        g2.fillRoundRect(1, 1, s - 2, s - 5, s / 2, s / 2);
                        Polygon tail = new Polygon(new int[]{s / 4, s / 4 + 6, s / 4 - 2}, new int[]{s - 6, s - 6, s - 1}, 3);
                        g2.fillPolygon(tail);
                        g2.setColor(Color.WHITE);
                        int dot = Math.max(3, s / 7);
                        g2.fillOval(s / 4, s / 2 - dot / 2 - 1, dot, dot);
                        g2.fillOval(s / 2 - dot / 2, s / 2 - dot / 2 - 1, dot, dot);
                        g2.fillOval(3 * s / 4 - dot, s / 2 - dot / 2 - 1, dot, dot);
                    }
                    case PHONE -> {
                        g2.drawArc(3, 3, s - 6, s - 6, 200, 140);
                        g2.fillRoundRect(3, s - 7, 5, 5, 2, 2);
                        g2.fillRoundRect(s - 8, 3, 5, 5, 2, 2);
                    }
                    case VIDEO -> {
                        g2.fillRoundRect(2, s / 4, (int) (s * 0.58), s / 2, 4, 4);
                        Polygon lens = new Polygon(
                                new int[]{(int) (s * 0.62), s - 2, s - 2},
                                new int[]{s / 2, s / 4 + 1, 3 * s / 4 - 1}, 3);
                        g2.fillPolygon(lens);
                    }
                    case FILE -> {
                        g2.drawRoundRect(3, 2, s - 6, s - 4, 3, 3);
                        g2.drawLine(6, s / 2, s - 6, s / 2);
                        g2.drawLine(6, s / 2 + 3, s - 8, s / 2 + 3);
                    }
                    case SEND -> {
                        Polygon plane = new Polygon(
                                new int[]{2, s - 2, 2, 5},
                                new int[]{3, s / 2, s - 3, s / 2}, 4);
                        g2.fillPolygon(plane);
                    }
                    case GROUP_ADD -> {
                        g2.fillOval(3, 3, s / 3, s / 3);
                        g2.drawArc(1, s / 2, s / 2, s / 2, 0, 180);
                        g2.drawLine(s - 5, 4, s - 5, 10);
                        g2.drawLine(s - 8, 7, s - 2, 7);
                    }
                    case USER_ADD -> {
                        g2.fillOval(4, 2, s / 3, s / 3);
                        g2.drawArc(2, s / 2, s / 2 + 1, s / 2, 0, 180);
                        g2.drawLine(s - 4, 4, s - 4, 10);
                        g2.drawLine(s - 7, 7, s - 1, 7);
                    }
                    case SEARCH -> {
                        int d = (int) (s * 0.58);
                        g2.drawOval(2, 2, d, d);
                        g2.drawLine(d + 1, d + 1, s - 2, s - 2);
                    }
                    case BLOCK -> {
                        g2.drawOval(2, 2, s - 4, s - 4);
                        g2.drawLine(4, 4, s - 4, s - 4);
                    }
                    case LOGOUT -> {
                        g2.drawRoundRect(2, 3, s / 2, s - 6, 3, 3);
                        g2.drawLine(s / 2, s / 2, s - 2, s / 2);
                        g2.drawLine(s - 5, s / 2 - 3, s - 2, s / 2);
                        g2.drawLine(s - 5, s / 2 + 3, s - 2, s / 2);
                    }
                    case MIC -> {
                        g2.fillRoundRect(s / 2 - 3, 2, 6, s / 2, 5, 5);
                        g2.drawArc(s / 2 - 6, s / 3, 12, 9, 180, 180);
                        g2.drawLine(s / 2, s - 4, s / 2, s - 2);
                    }
                    case CAMERA -> {
                        g2.drawRoundRect(2, 4, s - 4, s - 7, 4, 4);
                        g2.drawOval(s / 2 - 3, s / 2 - 2, 6, 6);
                    }
                    case BELL -> {
                        g2.drawArc(3, 3, s - 6, s - 6, 0, 180);
                        g2.drawLine(2, s - 5, s - 2, s - 5);
                        g2.fillOval(s / 2 - 2, s - 4, 4, 3);
                    }
                    case CHECK -> {
                        g2.drawLine(3, s / 2, s / 2 - 1, s - 4);
                        g2.drawLine(s / 2 - 1, s - 4, s - 3, 4);
                    }
                    case CLOSE -> {
                        g2.drawLine(4, 4, s - 4, s - 4);
                        g2.drawLine(s - 4, 4, 4, s - 4);
                    }
                }
                g2.dispose();
            }
        };
    }

    /**
     * Clean vector illustration panel shown when no conversation is selected.
     */
    public static class EmptyChatIllustration extends JPanel {
        public EmptyChatIllustration() {
            setOpaque(false);
            setPreferredSize(new Dimension(240, 170));
            setMaximumSize(new Dimension(260, 180));
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int cx = getWidth() / 2;
            int cy = getHeight() / 2;

            // Soft circular backdrop
            g2.setColor(new Color(224, 238, 255));
            g2.fillOval(cx - 72, cy - 68, 144, 144);

            // Back bubble
            g2.setColor(new Color(147, 197, 253));
            g2.fillRoundRect(cx - 58, cy - 36, 86, 52, 18, 18);

            // Front main bubble
            g2.setPaint(new GradientPaint(cx - 10, cy - 10, ACCENT_BLUE, cx + 65, cy + 40, new Color(56, 189, 248)));
            g2.fillRoundRect(cx - 20, cy - 14, 90, 56, 18, 18);

            // Message lines inside front bubble
            g2.setColor(Color.WHITE);
            g2.fillRoundRect(cx - 6, cy + 2, 54, 6, 4, 4);
            g2.fillRoundRect(cx - 6, cy + 16, 36, 6, 4, 4);

            // Floating green online badge
            g2.setColor(Color.WHITE);
            g2.fillOval(cx + 50, cy - 26, 26, 26);
            g2.setColor(ONLINE_GREEN);
            g2.fillOval(cx + 55, cy - 21, 16, 16);

            g2.dispose();
        }
    }

    public static class RoundedPanel extends JPanel {
        private final int radius;
        private Color fillColor;
        private Color borderColor;

        public RoundedPanel(int radius, Color fillColor) {
            this(radius, fillColor, null);
        }

        public RoundedPanel(int radius, Color fillColor, Color borderColor) {
            this.radius = radius;
            this.fillColor = fillColor;
            this.borderColor = borderColor;
            setOpaque(false);
        }

        public void setFillColor(Color fillColor) {
            this.fillColor = fillColor;
            repaint();
        }

        public void setBorderColor(Color borderColor) {
            this.borderColor = borderColor;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (fillColor != null) {
                g2.setColor(fillColor);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), radius, radius);
            }
            if (borderColor != null) {
                g2.setColor(borderColor);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, radius, radius);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    public static class AvatarCircle extends JPanel {
        private String initial;
        private Color circleColor;
        private boolean showStatusDot;
        private boolean online;
        private final int diameter;

        public AvatarCircle(String label, String colorSeed, int diameter, boolean showStatusDot, boolean online) {
            this.initial = extractInitial(label);
            this.circleColor = avatarColorFor(colorSeed);
            this.diameter = diameter;
            this.showStatusDot = showStatusDot;
            this.online = online;
            setOpaque(false);
            setPreferredSize(new Dimension(diameter + 4, diameter + 4));
            setMinimumSize(new Dimension(diameter + 4, diameter + 4));
            setMaximumSize(new Dimension(diameter + 4, diameter + 4));
        }

        public void update(String label, String colorSeed, boolean showStatusDot, boolean online) {
            this.initial = extractInitial(label);
            this.circleColor = avatarColorFor(colorSeed);
            this.showStatusDot = showStatusDot;
            this.online = online;
            repaint();
        }

        private static String extractInitial(String s) {
            if (s == null || s.isBlank()) return "?";
            String cleaned = s.trim();
            if ((cleaned.startsWith("@") || cleaned.startsWith("#")) && cleaned.length() > 1) {
                cleaned = cleaned.substring(1);
            }
            return cleaned.substring(0, 1).toUpperCase();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int x = 2;
            int y = (getHeight() - diameter) / 2;

            g2.setColor(circleColor);
            g2.fillOval(x, y, diameter, diameter);

            g2.setColor(Color.WHITE);
            g2.setFont(new Font("Segoe UI", Font.BOLD, Math.max(12, diameter * 42 / 100)));
            FontMetrics fm = g2.getFontMetrics();
            int tx = x + (diameter - fm.stringWidth(initial)) / 2;
            int ty = y + (diameter - fm.getHeight()) / 2 + fm.getAscent();
            g2.drawString(initial, tx, ty);

            if (showStatusDot) {
                int dotSize = Math.max(9, diameter / 4);
                int dx = x + diameter - dotSize + 1;
                int dy = y + diameter - dotSize + 1;
                g2.setColor(Color.WHITE);
                g2.fillOval(dx - 2, dy - 2, dotSize + 4, dotSize + 4);
                g2.setColor(online ? ONLINE_GREEN : new Color(156, 163, 175));
                g2.fillOval(dx, dy, dotSize, dotSize);
            }
            g2.dispose();
        }
    }

    public static class RoundedButton extends JButton {
        private Color normalBg;
        private Color hoverBg;
        private Color borderCol;
        private final int radius;
        private boolean hovered = false;

        public RoundedButton(String text, Color normalBg, Color hoverBg, Color fg, int radius) {
            super(text);
            this.normalBg = normalBg;
            this.hoverBg = hoverBg;
            this.radius = radius;
            setForeground(fg);
            setFont(new Font("Segoe UI", Font.BOLD, 12));
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setIconTextGap(6);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(new EmptyBorder(7, 13, 7, 13));

            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hovered = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { hovered = false; repaint(); }
            });
        }

        public void setColors(Color normalBg, Color hoverBg) {
            this.normalBg = normalBg;
            this.hoverBg = hoverBg;
            repaint();
        }

        public void setBorderColor(Color borderCol) {
            this.borderCol = borderCol;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Color fill = !isEnabled() ? new Color(226, 232, 240) : (hovered ? hoverBg : normalBg);
            g2.setColor(fill);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), radius, radius);
            if (borderCol != null) {
                g2.setColor(borderCol);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, radius, radius);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    public static class RoundedTextField extends JTextField {
        private final String placeholder;

        public RoundedTextField(String placeholder) {
            this.placeholder = placeholder;
            setOpaque(false);
            setFont(new Font("Segoe UI", Font.PLAIN, 13));
            setForeground(TEXT_PRIMARY);
            setCaretColor(ACCENT_BLUE);
            setBorder(new EmptyBorder(8, 12, 8, 12));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(isEnabled() ? BG_INPUT : new Color(238, 242, 247));
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 11, 11);
            g2.setColor(isFocusOwner() ? ACCENT_BLUE : BORDER_SUBTLE);
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 11, 11);
            g2.dispose();
            super.paintComponent(g);

            if (getText().isEmpty() && !isFocusOwner() && placeholder != null) {
                Graphics2D gp = (Graphics2D) g.create();
                gp.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                gp.setColor(TEXT_MUTED);
                gp.setFont(getFont());
                FontMetrics fm = gp.getFontMetrics();
                gp.drawString(placeholder, 12, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
                gp.dispose();
            }
        }
    }

    public static class RoundedPasswordField extends JPasswordField {
        private final String placeholder;

        public RoundedPasswordField(String placeholder) {
            this.placeholder = placeholder;
            setOpaque(false);
            setFont(new Font("Segoe UI", Font.PLAIN, 13));
            setForeground(TEXT_PRIMARY);
            setCaretColor(ACCENT_BLUE);
            setBorder(new EmptyBorder(8, 12, 8, 12));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(BG_INPUT);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 11, 11);
            g2.setColor(isFocusOwner() ? ACCENT_BLUE : BORDER_SUBTLE);
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 11, 11);
            g2.dispose();
            super.paintComponent(g);

            if (getPassword().length == 0 && !isFocusOwner() && placeholder != null) {
                Graphics2D gp = (Graphics2D) g.create();
                gp.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                gp.setColor(TEXT_MUTED);
                gp.setFont(getFont());
                FontMetrics fm = gp.getFontMetrics();
                gp.drawString(placeholder, 12, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
                gp.dispose();
            }
        }
    }

    public static class ChatBubble extends JPanel {
        public ChatBubble(ChatMessage msg, boolean isGroupChat) {
            this(msg, isGroupChat, null);
        }

        public ChatBubble(ChatMessage msg, boolean isGroupChat, java.util.function.Consumer<ChatMessage> onRecall) {
            super(new BorderLayout());
            setOpaque(false);

            if (msg.isSystemNotice()) {
                JPanel center = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 2));
                center.setOpaque(false);
                RoundedPanel pill = new RoundedPanel(14, new Color(233, 240, 250), BORDER_SUBTLE);
                pill.setLayout(new FlowLayout(FlowLayout.CENTER, 10, 4));
                JLabel lbl = new JLabel(msg.getContent() + "  •  " + msg.getFormattedTime());
                lbl.setFont(new Font("Segoe UI", Font.ITALIC, 11));
                lbl.setForeground(TEXT_MUTED);
                pill.add(lbl);
                center.add(pill);
                add(center, BorderLayout.CENTER);
                setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
                return;
            }

            boolean incoming = msg.isIncoming();
            JPanel stack = new JPanel();
            stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));
            stack.setOpaque(false);

            if (incoming && isGroupChat) {
                JLabel senderLbl = new JLabel(msg.getSenderDisplayName() + " (" + msg.getSenderUserId() + ")");
                senderLbl.setFont(new Font("Segoe UI", Font.BOLD, 11));
                senderLbl.setForeground(ACCENT_BLUE);
                senderLbl.setBorder(new EmptyBorder(0, 6, 3, 4));
                senderLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
                stack.add(senderLbl);
            }

            Color bg;
            Color fg;
            Color borderCol;
            if (msg.isRecalled()) {
                bg = new Color(238, 242, 247);
                fg = TEXT_MUTED;
                borderCol = BORDER_SUBTLE;
            } else {
                bg = incoming ? BUBBLE_INCOMING : BUBBLE_OUTGOING;
                fg = incoming ? TEXT_PRIMARY : Color.WHITE;
                borderCol = incoming ? BORDER_SUBTLE : null;
            }
            RoundedPanel bubble = new RoundedPanel(16, bg, borderCol);
            bubble.setLayout(new BorderLayout(8, 4));
            bubble.setBorder(new EmptyBorder(9, 13, 9, 13));

            if (msg.isFileMessage()) {
                JPanel fileBox = new JPanel(new BorderLayout(10, 2));
                fileBox.setOpaque(false);

                JLabel iconLbl = new JLabel(createVectorIcon(IconType.FILE, Color.WHITE, 18));
                iconLbl.setOpaque(true);
                iconLbl.setBackground(incoming ? ACCENT_BLUE : new Color(0, 74, 190));
                iconLbl.setBorder(new EmptyBorder(8, 9, 8, 9));

                JPanel meta = new JPanel();
                meta.setLayout(new BoxLayout(meta, BoxLayout.Y_AXIS));
                meta.setOpaque(false);

                JLabel nameLbl = new JLabel(msg.getFileName());
                nameLbl.setFont(new Font("Segoe UI", Font.BOLD, 13));
                nameLbl.setForeground(fg);

                JLabel sizeLbl = new JLabel(ChatMessage.formatFileSize(msg.getFileSize())
                        + (msg.getLocalFilePath() != null ? "  •  Nhấn để mở thư mục" : ""));
                sizeLbl.setFont(new Font("Segoe UI", Font.PLAIN, 11));
                sizeLbl.setForeground(incoming ? TEXT_MUTED : new Color(219, 234, 254));

                meta.add(nameLbl);
                meta.add(sizeLbl);
                fileBox.add(iconLbl, BorderLayout.WEST);
                fileBox.add(meta, BorderLayout.CENTER);
                bubble.add(fileBox, BorderLayout.CENTER);

                if (msg.getLocalFilePath() != null) {
                    bubble.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                    bubble.addMouseListener(new MouseAdapter() {
                        @Override
                        public void mouseClicked(MouseEvent e) {
                            try {
                                File f = new File(msg.getLocalFilePath());
                                File target = f.exists() ? f.getParentFile() : null;
                                if (target != null && Desktop.isDesktopSupported()) {
                                    Desktop.getDesktop().open(target);
                                }
                            } catch (Exception ignored) {
                            }
                        }
                    });
                }
            } else {
                JTextArea textArea = new JTextArea(msg.getContent());
                textArea.setEditable(false);
                textArea.setOpaque(false);
                textArea.setLineWrap(true);
                textArea.setWrapStyleWord(true);
                textArea.setFont(new Font("Segoe UI", msg.isRecalled() ? Font.ITALIC : Font.PLAIN, 13));
                textArea.setForeground(fg);

                FontMetrics fm = textArea.getFontMetrics(textArea.getFont());
                int textWidth = fm.stringWidth(msg.getContent());
                int targetWidth = Math.min(410, Math.max(52, textWidth + 12));
                textArea.setSize(new Dimension(targetWidth, Short.MAX_VALUE));
                Dimension pref = textArea.getPreferredSize();
                textArea.setPreferredSize(new Dimension(targetWidth, pref.height));
                bubble.add(textArea, BorderLayout.CENTER);

                if (!incoming && !msg.isRecalled() && onRecall != null) {
                    attachRecallMenu(textArea, msg, onRecall);
                }
            }

            if (!incoming && !msg.isRecalled() && onRecall != null) {
                bubble.setToolTipText("Nhấn chuột phải để thu hồi (gỡ) tin nhắn");
                attachRecallMenu(bubble, msg, onRecall);
            }

            bubble.setAlignmentX(incoming ? Component.LEFT_ALIGNMENT : Component.RIGHT_ALIGNMENT);

            String metaText = (incoming ? msg.getSenderDisplayName() : "Tôi") + "  •  " + msg.getFormattedTime();
            JLabel timeLbl = new JLabel(metaText);
            timeLbl.setFont(new Font("Segoe UI", Font.PLAIN, 10));
            timeLbl.setForeground(TEXT_MUTED);
            timeLbl.setBorder(new EmptyBorder(3, 6, 0, 6));
            timeLbl.setAlignmentX(incoming ? Component.LEFT_ALIGNMENT : Component.RIGHT_ALIGNMENT);

            stack.add(bubble);
            stack.add(timeLbl);

            add(stack, incoming ? BorderLayout.WEST : BorderLayout.EAST);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, stack.getPreferredSize().height + 8));
        }

        private static void attachRecallMenu(Component target, ChatMessage msg,
                                             java.util.function.Consumer<ChatMessage> onRecall) {
            JPopupMenu menu = new JPopupMenu();
            JMenuItem recallItem = new JMenuItem("Thu hồi (Gỡ tin nhắn)");
            recallItem.setFont(new Font("Segoe UI", Font.PLAIN, 12));
            recallItem.setForeground(DANGER_RED);
            recallItem.addActionListener(e -> onRecall.accept(msg));
            menu.add(recallItem);

            target.addMouseListener(new MouseAdapter() {
                private void maybeShow(MouseEvent e) {
                    if (e.isPopupTrigger()) {
                        menu.show(e.getComponent(), e.getX(), e.getY());
                    }
                }
                @Override public void mousePressed(MouseEvent e) { maybeShow(e); }
                @Override public void mouseReleased(MouseEvent e) { maybeShow(e); }
            });
        }
    }

    public static class ProgressDialog extends JDialog {
        private final JLabel statusLabel;
        private final JLabel detailLabel;
        private final JProgressBar progressBar;
        private final RoundedButton cancelButton;

        public ProgressDialog(JFrame owner, String title, String fileName, Runnable onCancel) {
            super(owner, title, false);
            setSize(410, 180);
            setResizable(false);
            setLocationRelativeTo(owner);
            setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);

            JPanel root = new JPanel(new BorderLayout(0, 10));
            root.setBackground(Color.WHITE);
            root.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(BORDER_SUBTLE),
                    new EmptyBorder(16, 18, 16, 18)
            ));

            JPanel top = new JPanel();
            top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
            top.setOpaque(false);

            statusLabel = new JLabel("Đang truyền tệp: " + fileName);
            statusLabel.setFont(new Font("Segoe UI", Font.BOLD, 13));
            statusLabel.setForeground(TEXT_PRIMARY);

            detailLabel = new JLabel("Đang kết nối P2P TCP...");
            detailLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
            detailLabel.setForeground(TEXT_MUTED);

            top.add(statusLabel);
            top.add(Box.createVerticalStrut(4));
            top.add(detailLabel);

            progressBar = new JProgressBar(0, 100);
            progressBar.setStringPainted(true);
            progressBar.setFont(new Font("Segoe UI", Font.BOLD, 12));
            progressBar.setForeground(ACCENT_BLUE);
            progressBar.setBackground(BG_INPUT);
            progressBar.setPreferredSize(new Dimension(360, 24));

            JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
            footer.setOpaque(false);
            cancelButton = new RoundedButton("Hủy truyền", DANGER_RED, DANGER_RED_HOVER, Color.WHITE, 10);
            cancelButton.addActionListener(e -> {
                if (onCancel != null) onCancel.run();
                dispose();
            });
            footer.add(cancelButton);

            root.add(top, BorderLayout.NORTH);
            root.add(progressBar, BorderLayout.CENTER);
            root.add(footer, BorderLayout.SOUTH);
            setContentPane(root);
        }

        public void updateProgress(long transferred, long total) {
            int pct = total > 0 ? (int) Math.min(100, (transferred * 100L) / total) : 100;
            progressBar.setValue(pct);
            progressBar.setString(pct + "%");
            detailLabel.setText(ChatMessage.formatFileSize(transferred) + " / " + ChatMessage.formatFileSize(total));
        }

        public void setStatusText(String text) {
            statusLabel.setText(text);
        }

        public void hideCancel() {
            cancelButton.setVisible(false);
        }
    }
}
