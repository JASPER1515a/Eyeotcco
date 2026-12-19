import java.awt.*;
import java.nio.file.*;
import java.util.regex.Pattern;
import javax.swing.*;
import jp.fourthline.mabiicco.AppLanguage;
import jp.fourthline.mabiicco.tie.EyeotccoBrand;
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
        String notes = Files.readString(Path.of(args[0])).replace("\r", "");
        String version = ReleaseNotes.class.getPackage().getImplementationVersion();
        // A series heading can include the full version in parentheses, e.g. 1.6 Beta (1.6.0).
        var headingVersion = Pattern.compile("\\b\\d+\\.\\d+\\.\\d+\\b").matcher(notes.lines().findFirst().orElse(""));
        if (!headingVersion.find() || !headingVersion.group().equals(version))
            throw new AssertionError("Release heading does not match packaged version " + version);
        String expectedTitle = EyeotccoBrand.TITLE + " " + version + " · " + ReleaseNotes.TITLE;
        String expected = notes.split("## " + args[1] + "\n", 2)[1].split("\n## ", 2)[0].strip();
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
                                || !expectedTitle.equals(d.getTitle())) {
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
