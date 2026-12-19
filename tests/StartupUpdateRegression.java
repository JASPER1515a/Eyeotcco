package jp.fourthline.mabiicco.tie;

import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import jp.fourthline.mabiicco.AppLanguage;
import jp.fourthline.mabiicco.Laf;
import jp.fourthline.mabiicco.tie.StartupUpdate.Kind;
import jp.fourthline.mabiicco.tie.StartupUpdate.Reply;
import jp.fourthline.mabiicco.tie.StartupUpdate.Stage;

/** No real helper, network, installer, editor process or visible window is used. */
public final class StartupUpdateRegression {
    private static final String VERSION = "1.6.2";
    private static final String TOKEN = "0123456789abcdef0123456789abcdef";
    private static final String PREFIX = "EYEOTCCO_UPDATE_V1\t";
    private static int checks, scenarios;
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        checks++;
    }
    private static Reply available() { return new Reply(Kind.AVAILABLE, VERSION, ""); }
    private static Reply prepared() { return new Reply(Kind.PREPARED, VERSION, TOKEN); }
    private static Reply started() { return new Reply(Kind.STARTED, VERSION, ""); }

    private static final class Scenario implements StartupUpdate.Backend, StartupUpdate.View {
        final List<String> trace = new ArrayList<>();
        final EnumMap<Stage, Reply> replies = new EnumMap<>(Stage.class);
        final ArrayDeque<Boolean> guards = new ArrayDeque<>(List.of(true, true));
        boolean consent = true;
        Stage throwsAt;
        Scenario() {
            replies.put(Stage.CHECK, available()); replies.put(Stage.PREPARE, prepared()); replies.put(Stage.APPLY, started());
        }
        @Override public Reply invoke(Stage stage, String version, String token, BooleanSupplier cancelled) throws Exception {
            trace.add(stage.name());
            check(!cancelled.getAsBoolean(), "fixture unexpectedly cancelled");
            if (stage == Stage.CHECK) check(version.isEmpty() && token.isEmpty(), "check must not carry install parameters");
            if (stage == Stage.PREPARE) check(version.equals(VERSION) && token.isEmpty(), "prepare must use the confirmed release");
            if (stage == Stage.APPLY) check(version.equals(VERSION) && token.equals(TOKEN), "apply must use the exact prepared release and token");
            if (throwsAt == stage) throw new IOException("offline fixture");
            return replies.get(stage);
        }
        @Override public Reply perform(Stage stage, StartupUpdate.Task task) {
            try { return task.run(() -> false); }
            catch (Exception error) { return Reply.of(Kind.FAILED); }
        }
        @Override public boolean confirm(String version) {
            trace.add("confirm"); check(version.equals(VERSION), "confirmation version differs from check"); return consent;
        }
        @Override public void failed(Stage stage) { trace.add("failed:" + stage); }
        boolean mayClose() {
            trace.add("guard");
            check(!guards.isEmpty(), "unexpected repeated close guard");
            return guards.removeFirst();
        }
    }
    private static void run(String name, Scenario scenario, boolean expected, String... trace) {
        scenarios++;
        boolean result = StartupUpdate.run(scenario, scenario, scenario::mayClose);
        check(result == expected, name + " returned " + result);
        check(scenario.trace.equals(Arrays.asList(trace)), name + " unexpected flow: " + scenario.trace);
    }
    private static Scenario prepareReply(Reply reply) {
        var scenario = new Scenario(); scenario.replies.put(Stage.PREPARE, reply); return scenario;
    }
    private static void flows() {
        for (Kind kind : new Kind[]{Kind.CURRENT, Kind.UNSUPPORTED, Kind.CANCELLED, Kind.FAILED}) {
            var scenario = new Scenario(); scenario.replies.put(Stage.CHECK, Reply.of(kind));
            run("check " + kind, scenario, false, "CHECK");
        }
        var invalidCheck = new Scenario();
        invalidCheck.replies.put(Stage.CHECK, new Reply(Kind.AVAILABLE, "1.6.2-test", ""));
        run("invalid available version", invalidCheck, false, "CHECK");
        var offline = new Scenario(); offline.throwsAt = Stage.CHECK;
        run("offline check", offline, false, "CHECK");
        for (String action : new String[]{"Cancel button", "confirmation window close"}) {
            var declined = new Scenario(); declined.consent = false;
            run(action, declined, false, "CHECK", "confirm");
        }
        var saveCancelled = new Scenario(); saveCancelled.guards.clear(); saveCancelled.guards.add(false);
        run("first save guard cancels", saveCancelled, false, "CHECK", "confirm", "guard");
        var lateSaveCancelled = new Scenario(); lateSaveCancelled.guards.clear(); lateSaveCancelled.guards.addAll(List.of(true, false));
        run("second save guard cancels", lateSaveCancelled, false, "CHECK", "confirm", "guard", "PREPARE", "guard");
        run("prepare cancelled", prepareReply(Reply.of(Kind.CANCELLED)), false, "CHECK", "confirm", "guard", "PREPARE");
        for (Reply reply : new Reply[]{Reply.of(Kind.FAILED), new Reply(Kind.PREPARED, "1.6.3", TOKEN),
                new Reply(Kind.PREPARED, VERSION, "bad-token")}) {
            run("invalid preparation " + reply, prepareReply(reply), false, "CHECK", "confirm", "guard", "PREPARE", "failed:PREPARE");
        }
        var prepareFailed = new Scenario(); prepareFailed.throwsAt = Stage.PREPARE;
        run("preparation exception", prepareFailed, false, "CHECK", "confirm", "guard", "PREPARE", "failed:PREPARE");
        run("confirmed exact handoff", new Scenario(), true, "CHECK", "confirm", "guard", "PREPARE", "guard", "APPLY");
        for (Reply reply : new Reply[]{Reply.of(Kind.FAILED), Reply.of(Kind.CANCELLED), Reply.of(Kind.CURRENT),
                new Reply(Kind.STARTED, "1.6.3", "")}) {
            var wrongAck = new Scenario(); wrongAck.replies.put(Stage.APPLY, reply);
            run("unacknowledged install " + reply, wrongAck, false, "CHECK", "confirm", "guard", "PREPARE", "guard", "APPLY", "failed:APPLY");
        }
        var applyFailed = new Scenario(); applyFailed.throwsAt = Stage.APPLY;
        run("apply exception", applyFailed, false, "CHECK", "confirm", "guard", "PREPARE", "guard", "APPLY", "failed:APPLY");
    }
    private static void protocol() {
        check(StartupUpdate.parseReply(PREFIX + "CURRENT").equals(Reply.of(Kind.CURRENT)), "current reply");
        check(StartupUpdate.parseReply(PREFIX + "UNSUPPORTED\r\n").equals(Reply.of(Kind.UNSUPPORTED)), "unsupported reply with CRLF");
        check(StartupUpdate.parseReply(PREFIX + "AVAILABLE\t" + VERSION + "\n").equals(available()), "available reply with LF");
        check(StartupUpdate.parseReply(PREFIX + "PREPARED\t" + VERSION + "\t" + TOKEN).equals(prepared()), "prepared reply");
        check(StartupUpdate.parseReply(PREFIX + "STARTED\t" + VERSION).equals(started()), "started reply");
        for (String invalid : new String[]{"", "Up to date 1.6.1", "Downloading 1.6.2", "Updated 1.6.2",
                "EYEOTCCO_UPDATE_V0\tAVAILABLE\t" + VERSION, PREFIX + "UNKNOWN", PREFIX + "CURRENT\textra",
                PREFIX + "CURRENT\t", " " + PREFIX + "CURRENT", PREFIX + "AVAILABLE\t1.6",
                PREFIX + "AVAILABLE\t1.6.2-beta", PREFIX + "AVAILABLE\t1.6.999999", PREFIX + "AVAILABLE\t-1.6.2",
                PREFIX + "AVAILABLE\t1.6.2\textra", PREFIX + "PREPARED\t" + VERSION,
                PREFIX + "PREPARED\t" + VERSION + "\t" + TOKEN.toUpperCase(java.util.Locale.ROOT),
                PREFIX + "PREPARED\t" + VERSION + "\t" + TOKEN.substring(1),
                PREFIX + "PREPARED\t" + VERSION + "\t" + TOKEN + "x",
                PREFIX + "STARTED\t1.6.2\t" + TOKEN, PREFIX + "CURRENT\n" + PREFIX + "AVAILABLE\t" + VERSION,
                PREFIX + "AVAILABLE\t1.6.2\nignored", PREFIX + "CURRENT\n\n"}) {
            check(StartupUpdate.parseReply(invalid).kind() == Kind.FAILED, "accepted malformed reply: " + invalid.replace("\n", "\\n"));
        }
        check(!StartupUpdate.validVersion(null) && !StartupUpdate.validVersion("1.2"), "invalid version guard");
        check(StartupUpdate.arguments(Stage.CHECK, "", "", 1234).equals(List.of("--check")), "explicit query arguments");
        check(StartupUpdate.arguments(Stage.PREPARE, VERSION, "", 1234).equals(List.of("--prepare", VERSION)), "explicit prepare arguments");
        check(StartupUpdate.arguments(Stage.APPLY, VERSION, TOKEN, 1234).equals(List.of("--apply", VERSION, "1234", TOKEN)), "exact apply arguments");
        for (Stage stage : Stage.values()) check(!StartupUpdate.arguments(stage, VERSION, TOKEN, 1234).isEmpty(), "legacy no-args fallback forbidden");
        check(StartupUpdate.INSTALL_EXIT_CODE == 73 && StartupUpdate.INSTALL_EXIT_CODE != 0, "install exit must differ from ordinary quit code 0");
    }
    private static void layout(Container parent) {
        parent.doLayout();
        for (Component child : parent.getComponents()) if (child instanceof Container nested) layout(nested);
    }
    /** Paint an actual confirmation pane without creating a window or taking keyboard focus. */
    private static void confirmationPreview(Path output) throws Exception {
        String message = StartupUpdate.confirmationMessage(VERSION);
        check(message.contains("업데이트가 있습니다!") && message.contains("업데이트를 진행할까요?") && message.contains(VERSION), "requested Korean confirmation text");
        check(Laf.DARK.update() != null, "preview look and feel");
        var pane = new JOptionPane(message, JOptionPane.QUESTION_MESSAGE, JOptionPane.OK_CANCEL_OPTION,
                null, new Object[]{"확인", "취소"}, "확인");
        pane.setSize(pane.getPreferredSize()); layout(pane);
        var image = new BufferedImage(pane.getWidth(), pane.getHeight(), BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try { pane.paint(graphics); } finally { graphics.dispose(); }
        check(image.getWidth() > 200 && image.getHeight() > 70, "confirmation pane laid out");
        if (output != null) {
            Files.createDirectories(output.toAbsolutePath().getParent());
            ImageIO.write(image, "png", output.toFile());
        }
    }
    public static void main(String[] args) throws Exception {
        Path home = Files.createTempDirectory("eyeotcco-startup-update-");
        System.setProperty("user.home", home.toString());
        Path config = home.resolve(".mabiicco.config");
        Files.writeString(config, "ui.language=ko\n"); AppLanguage.initialize(config);
        flows(); protocol();
        SwingUtilities.invokeAndWait(() -> {
            try { confirmationPreview(args.length == 0 ? null : Path.of(args[0])); }
            catch (Exception error) { throw new RuntimeException(error); }
        });
        System.out.println("StartupUpdateRegression: " + checks + " checks / " + scenarios + " flow scenarios passed; no helper, downloads, installs or visible windows.");
    }
}
