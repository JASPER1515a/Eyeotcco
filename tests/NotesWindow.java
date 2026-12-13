import java.awt.*;
import java.nio.file.*;
import javax.swing.*;
import jp.fourthline.mabiicco.AppLanguage;
import jp.fourthline.mabiicco.ui.ReleaseNotes;

/** Probe the actual modal release dialog, with a separate JVM for each launch. */
public final class NotesWindow {
    static JTextArea find(Component c) {
        if (c instanceof JTextArea t) return t;
        if (c instanceof Container p) for (var child : p.getComponents()) {
            var hit = find(child);
            if (hit != null) return hit;
        }
        return null;
    }
    public static void main(String[] args) throws Exception {
        AppLanguage.initialize(Path.of(System.getProperty("user.home"), ".mabiicco.config"));
        String expected = Files.readString(Path.of(args[0])).replace("\r", "")
                .split("## " + args[1] + "\n", 2)[1].split("\n## ", 2)[0].strip();
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            frame.setSize(1060, 710);
            frame.setVisible(true);
            boolean[] opened = {false};
            Timer t = new Timer(75, e -> {
                for (Window w : Window.getWindows()) {
                    if (w instanceof JDialog d && d.isShowing()) {
                        JTextArea text = find(d);
                        if (text == null || !text.getText().equals(expected) || text.isEditable()
                                || !d.getTitle().contains("1.6.0")) {
                            System.err.println("Unexpected release notes UI in " + d.getTitle());
                            System.exit(2);
                        }
                        opened[0] = true;
                        d.dispose();
                    }
                }
            });
            try {
                t.start();
                ReleaseNotes.show(frame, !args[2].equals("manual"));
                if (opened[0] == args[2].equals("second")) throw new AssertionError(args[2]);
                System.out.println("PASS " + args[1] + " " + args[2] + " dialog shown=" + opened[0]);
            } finally {
                t.stop();
                frame.dispose();
            }
        });
    }
}
