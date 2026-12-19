package jp.fourthline.mabiicco.tie;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

/** A startup-only decision: read-only check, explicit consent, preparation, then handoff. */
public final class StartupUpdate {
    private StartupUpdate() {}
    /** The installer requires this exact exit; normal closing can never release an update. */
    public static final int INSTALL_EXIT_CODE = 73;

    enum Stage { CHECK, PREPARE, APPLY }
    enum Kind { AVAILABLE, CURRENT, UNSUPPORTED, PREPARED, STARTED, CANCELLED, FAILED }
    record Reply(Kind kind, String version, String preparationId) {
        static Reply of(Kind kind) { return new Reply(kind, "", ""); }
    }
    @FunctionalInterface interface Task { Reply run(BooleanSupplier cancelled) throws Exception; }
    @FunctionalInterface interface Backend {
        Reply invoke(Stage stage, String version, String preparationId, BooleanSupplier cancelled) throws Exception;
    }
    interface View {
        Reply perform(Stage stage, Task task);
        boolean confirm(String version);
        void failed(Stage stage);
    }

    static boolean validVersion(String version) {
        return version != null && version.matches("[0-9]{1,3}\\.[0-9]{1,3}\\.[0-9]{1,5}");
    }

    /** No fallback to old helpers: an unsupported reply can never start an installer. */
    static Reply parseReply(String output) {
        String line = output.endsWith("\r\n") ? output.substring(0, output.length() - 2)
                : output.endsWith("\n") ? output.substring(0, output.length() - 1) : output;
        if (line.indexOf('\r') >= 0 || line.indexOf('\n') >= 0) return Reply.of(Kind.FAILED);
        String[] fields = line.split("\\t", -1);
        if (fields.length < 2 || !fields[0].equals("EYEOTCCO_UPDATE_V1")) return Reply.of(Kind.FAILED);
        Kind kind;
        try { kind = Kind.valueOf(fields[1]); } catch (IllegalArgumentException error) { return Reply.of(Kind.FAILED); }
        if ((kind == Kind.CURRENT || kind == Kind.UNSUPPORTED) && fields.length == 2) return Reply.of(kind);
        if ((kind == Kind.AVAILABLE || kind == Kind.STARTED) && fields.length == 3 && validVersion(fields[2]))
            return new Reply(kind, fields[2], "");
        if (kind == Kind.PREPARED && fields.length == 4 && validVersion(fields[2]) && fields[3].matches("[0-9a-f]{32}"))
            return new Reply(kind, fields[2], fields[3]);
        return Reply.of(Kind.FAILED);
    }

    /** Returns true only after the confirmed installer has acknowledged this exact release. */
    static boolean run(Backend backend, View view, BooleanSupplier mayClose) {
        Reply check = view.perform(Stage.CHECK, cancelled -> backend.invoke(Stage.CHECK, "", "", cancelled));
        if (check.kind() != Kind.AVAILABLE || !validVersion(check.version())) return false;
        if (!view.confirm(check.version()) || !mayClose.getAsBoolean()) return false;
        Reply prepared = view.perform(Stage.PREPARE, cancelled -> backend.invoke(Stage.PREPARE, check.version(), "", cancelled));
        if (prepared.kind() == Kind.CANCELLED) return false;
        if (prepared.kind() != Kind.PREPARED || !prepared.version().equals(check.version())
                || !prepared.preparationId().matches("[0-9a-f]{32}")) {
            view.failed(Stage.PREPARE); return false;
        }
        // A cancelled/failed save must never leave an installation waiting for a later exit.
        if (!mayClose.getAsBoolean()) return false;
        Reply started = view.perform(Stage.APPLY, cancelled -> backend.invoke(Stage.APPLY,
                check.version(), prepared.preparationId(), cancelled));
        if (started.kind() == Kind.STARTED && started.version().equals(check.version())) return true;
        view.failed(Stage.APPLY);
        return false;
    }

    public static boolean checkBeforeOpening(Frame owner, BooleanSupplier mayClose) {
        if (!System.getProperty("os.name", "").startsWith("Windows") || System.getProperty("app.path") == null) return false;
        Path root = Path.of(System.getProperty("app.path")).toAbsolutePath().normalize();
        Path helper = root.resolve("Eyeotcco.Update.exe");
        if (!Files.isRegularFile(helper)) return false; // Portable tests do not join the MSI release channel.
        var result = new AtomicBoolean();
        Runnable show = () -> result.set(run(new ProcessBackend(helper), new SwingView(owner), mayClose));
        try {
            if (SwingUtilities.isEventDispatchThread()) show.run();
            else SwingUtilities.invokeAndWait(show);
        } catch (Exception error) {
            System.err.println("Eyeotcco: startup update check was not completed.");
        }
        return result.get();
    }

    static List<String> arguments(Stage stage, String version, String preparationId, long parentPid) {
        return switch (stage) {
            case CHECK -> List.of("--check");
            case PREPARE -> List.of("--prepare", version);
            case APPLY -> List.of("--apply", version, Long.toString(parentPid), preparationId);
        };
    }

    static final class ProcessBackend implements Backend {
        private final Path helper;
        ProcessBackend(Path helper) { this.helper = helper; }
        @Override public Reply invoke(Stage stage, String version, String preparationId, BooleanSupplier cancelled) throws Exception {
            var command = new ArrayList<String>(); command.add(helper.toString());
            command.addAll(arguments(stage, version, preparationId, ProcessHandle.current().pid()));
            Process process = new ProcessBuilder(command).directory(helper.getParent().toFile())
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            long timeout = stage == Stage.CHECK ? 8000 : stage == Stage.PREPARE ? 600000 : 15000;
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout);
            try {
                while (!process.waitFor(100, TimeUnit.MILLISECONDS)) {
                    if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new CancellationException();
                    if (System.nanoTime() >= deadline) throw new IOException("Update helper timed out");
                }
                if (cancelled.getAsBoolean()) return Reply.of(Kind.CANCELLED);
                if (process.exitValue() != 0) return Reply.of(Kind.FAILED);
                // The detached install worker must not keep us waiting for stdout EOF.
                // The helper flushes its single response before it exits.
                int available = process.getInputStream().available();
                if (available == 0 || available > 4096) return Reply.of(Kind.FAILED);
                byte[] output = process.getInputStream().readNBytes(available);
                return parseReply(new String(output, StandardCharsets.UTF_8));
            } finally {
                // These are only this invocation's query/preparation/bootstrap processes,
                // never an editor or Windows Installer process.
                if (process.isAlive()) process.destroyForcibly();
                process.getInputStream().close();
            }
        }
    }

    static String confirmationMessage(String version) {
        return text("An update is available!\nWould you like to update?", "업데이트가 있습니다!\n업데이트를 진행할까요?",
                "アップデートがあります！\n更新しますか？") + "\n\n" + text("New version: ", "새 버전: ", "新しいバージョン: ") + version;
    }

    static final class SwingView implements View {
        private final Frame owner;
        SwingView(Frame owner) { this.owner = owner; }
        @Override public boolean confirm(String version) {
            Object[] options = {text("OK", "확인", "確認"), text("Cancel", "취소", "キャンセル")};
            return JOptionPane.showOptionDialog(owner, confirmationMessage(version), text("Update", "업데이트 확인", "更新確認"),
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]) == 0;
        }
        @Override public void failed(Stage stage) {
            String message = stage == Stage.PREPARE
                    ? text("Could not prepare the update. Continuing with the current version.",
                            "업데이트를 준비하지 못했습니다. 현재 버전으로 계속합니다.", "更新を準備できませんでした。現在のバージョンを続行します。")
                    : text("Could not start the update. Continuing with the current version.",
                            "업데이트를 시작하지 못했습니다. 현재 버전으로 계속합니다.", "更新を開始できませんでした。現在のバージョンを続行します。");
            JOptionPane.showMessageDialog(owner, message, text("Update", "업데이트", "更新"), JOptionPane.WARNING_MESSAGE);
        }
        @Override public Reply perform(Stage stage, Task task) {
            boolean cancellable = stage != Stage.APPLY;
            var cancelled = new AtomicBoolean();
            var result = new AtomicReference<>(Reply.of(Kind.FAILED));
            var dialog = new JDialog(owner, text("Update", "업데이트", "更新"), true);
            dialog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
            JPanel content = new JPanel(new BorderLayout(12, 14));
            content.setBorder(BorderFactory.createEmptyBorder(20, 24, 16, 24));
            String message = switch (stage) {
                case CHECK -> text("Checking for updates…", "업데이트를 확인하고 있습니다…", "更新を確認しています…");
                case PREPARE -> text("Preparing the update…", "업데이트를 준비하고 있습니다…", "更新を準備しています…");
                case APPLY -> text("Starting the update…", "업데이트를 시작합니다…", "更新を開始しています…");
            };
            content.add(new JLabel(message), BorderLayout.NORTH);
            JProgressBar progress = new JProgressBar(); progress.setIndeterminate(true);
            progress.setPreferredSize(new java.awt.Dimension(340, 6)); content.add(progress, BorderLayout.CENTER);
            SwingWorker<Reply, Void> worker = new SwingWorker<>() {
                @Override protected Reply doInBackground() throws Exception { return task.run(cancelled::get); }
                @Override protected void done() {
                    if (!cancelled.get()) {
                        try { result.set(get()); } catch (Exception error) { result.set(Reply.of(Kind.FAILED)); }
                    }
                    dialog.dispose();
                }
            };
            Runnable cancel = () -> {
                if (!cancellable) return;
                cancelled.set(true); result.set(Reply.of(Kind.CANCELLED)); worker.cancel(true); dialog.dispose();
            };
            if (cancellable) {
                JButton button = new JButton(text("Cancel", "취소", "キャンセル"));
                button.addActionListener(event -> cancel.run());
                JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0)); buttons.add(button);
                content.add(buttons, BorderLayout.SOUTH);
                dialog.getRootPane().registerKeyboardAction(event -> cancel.run(), javax.swing.KeyStroke.getKeyStroke("ESCAPE"),
                        javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW);
            }
            dialog.addWindowListener(new WindowAdapter() { @Override public void windowClosing(WindowEvent event) { cancel.run(); } });
            dialog.setContentPane(content); dialog.pack(); dialog.setResizable(false); dialog.setLocationRelativeTo(owner);
            worker.execute(); dialog.setVisible(true);
            return result.get();
        }
    }
}
