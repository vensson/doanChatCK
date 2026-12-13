package doanchat;

import doanchat.controller.AuthController;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Client Application Launcher.
 * Run ServerMain.java FIRST, then run this class (Doanchat.java) for each Client instance.
 */
public class Doanchat {

    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
        }
        SwingUtilities.invokeLater(() -> new AuthController().show());
    }
}
