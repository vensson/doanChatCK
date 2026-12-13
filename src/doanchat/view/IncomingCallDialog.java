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
import java.awt.GridLayout;
import java.awt.Toolkit;
import javax.swing.BorderFactory;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;

/**
 * Prominent, solid Light-Theme Incoming Call Dialog centered over the chat window
 * so the Accept / Reject buttons are always 100% visible and clickable.
 */
public class IncomingCallDialog extends JDialog {

    public IncomingCallDialog(JFrame owner, String callerDisplayName, String callerUserId,
                              String callerIp, CallType callType,
                              Runnable onAccept, Runnable onReject) {
        super(owner, (callType == CallType.VIDEO ? "Cuộc gọi VIDEO đến" : "Cuộc gọi THOẠI đến"), false);
        setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        setAlwaysOnTop(true);
        setResizable(false);

        JPanel root = new JPanel(new BorderLayout(14, 14));
        root.setBackground(Color.WHITE);
        root.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(CustomComponents.ACCENT_BLUE, 2),
                new EmptyBorder(18, 22, 18, 22)
        ));

        JPanel infoRow = new JPanel(new BorderLayout(14, 0));
        infoRow.setOpaque(false);

        AvatarCircle avatar = new AvatarCircle(callerDisplayName, callerUserId, 56, true, true);
        infoRow.add(avatar, BorderLayout.WEST);

        JPanel textCol = new JPanel(new GridLayout(3, 1, 0, 3));
        textCol.setOpaque(false);

        JLabel typeLbl = new JLabel(
                callType == CallType.VIDEO ? "Cuộc gọi VIDEO đang đến..." : "Cuộc gọi THOẠI đang đến...",
                CustomComponents.createVectorIcon(
                        callType == CallType.VIDEO ? IconType.VIDEO : IconType.PHONE,
                        CustomComponents.CALL_GREEN, 16),
                JLabel.LEFT
        );
        typeLbl.setFont(new Font("Segoe UI", Font.BOLD, 13));
        typeLbl.setForeground(CustomComponents.CALL_GREEN);

        JLabel nameLbl = new JLabel(callerDisplayName + " (" + callerUserId + ")");
        nameLbl.setFont(new Font("Segoe UI", Font.BOLD, 16));
        nameLbl.setForeground(CustomComponents.TEXT_PRIMARY);

        JLabel ipLbl = new JLabel("Kết nối trực tiếp P2P từ LAN: " + callerIp);
        ipLbl.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        ipLbl.setForeground(CustomComponents.TEXT_MUTED);

        textCol.add(typeLbl);
        textCol.add(nameLbl);
        textCol.add(ipLbl);
        infoRow.add(textCol, BorderLayout.CENTER);
        root.add(infoRow, BorderLayout.CENTER);

        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 14, 4));
        btnRow.setOpaque(false);

        RoundedButton acceptBtn = new RoundedButton("Chấp nhận cuộc gọi",
                CustomComponents.CALL_GREEN, CustomComponents.CALL_GREEN_HOVER, Color.WHITE, 12);
        acceptBtn.setIcon(CustomComponents.createVectorIcon(IconType.CHECK, Color.WHITE, 15));
        acceptBtn.setPreferredSize(new Dimension(180, 42));
        acceptBtn.setFont(new Font("Segoe UI", Font.BOLD, 13));

        RoundedButton rejectBtn = new RoundedButton("Từ chối",
                CustomComponents.DANGER_RED, CustomComponents.DANGER_RED_HOVER, Color.WHITE, 12);
        rejectBtn.setIcon(CustomComponents.createVectorIcon(IconType.CLOSE, Color.WHITE, 15));
        rejectBtn.setPreferredSize(new Dimension(130, 42));
        rejectBtn.setFont(new Font("Segoe UI", Font.BOLD, 13));

        acceptBtn.addActionListener(e -> {
            dispose();
            if (onAccept != null) onAccept.run();
        });
        rejectBtn.addActionListener(e -> {
            dispose();
            if (onReject != null) onReject.run();
        });

        btnRow.add(acceptBtn);
        btnRow.add(rejectBtn);
        root.add(btnRow, BorderLayout.SOUTH);

        setContentPane(root);
        pack();
        setMinimumSize(new Dimension(410, 195));
        setLocationRelativeTo(owner);
        Toolkit.getDefaultToolkit().beep();
    }

    public void closeDialog() {
        dispose();
    }
}
