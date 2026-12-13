package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.awt.Dimension;
import java.awt.Frame;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import javax.swing.*;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.tie.EyeotccoBrand;

/** Use the release file packaged with this build, including on an offline first launch. */
public final class ReleaseNotes {
    public static final String TITLE = text("What's new", "업데이트 내역", "更新内容");
    private ReleaseNotes() {}

    static String content() throws IOException {
        try (var in = ReleaseNotes.class.getResourceAsStream("/eyeotcco/RELEASE.md")) {
            if (in == null) throw new IOException("RELEASE.md");
            String source = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "");
            String heading = "## " + text("English", "한국어", "日本語") + "\n";
            int start = source.indexOf(heading);
            if (start < 0) throw new IOException("Missing section in RELEASE.md");
            return source.substring(start + heading.length()).split("\n## ", 2)[0].strip();
        }
    }

    static boolean shouldShow(String version, String seenVersion, boolean startup) {
        return !startup || (version != null && !version.equals(seenVersion));
    }

    public static void show(Frame owner, boolean startup) {
        String version = ReleaseNotes.class.getPackage().getImplementationVersion();
        var seen = MabiIccoProperties.getInstance().seenRelease;
        if (!shouldShow(version, seen.get(), startup)) return;
        try {
            String notes = content();
            JTextArea area = new JTextArea(notes);
            area.setEditable(false);
            area.setLineWrap(true);
            area.setWrapStyleWord(true);
            area.setFont(UIManager.getFont("Label.font").deriveFont(14f));
            area.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
            area.setCaretPosition(0);
            JScrollPane scroll = new JScrollPane(area);
            scroll.setPreferredSize(new Dimension(Math.min(670, Math.max(320, owner.getWidth() - 90)),
                    Math.min(530, Math.max(240, owner.getHeight() - 155))));
            JOptionPane.showMessageDialog(owner, scroll, EyeotccoBrand.TITLE + " " + version + " · " + TITLE,
                    JOptionPane.PLAIN_MESSAGE);
            if (version != null) seen.set(version);
        } catch (IOException e) {
            if (!startup) JOptionPane.showMessageDialog(owner, e.getMessage(), TITLE, JOptionPane.ERROR_MESSAGE);
        }
    }
}
