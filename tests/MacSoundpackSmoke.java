import java.awt.GraphicsEnvironment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import javax.sound.midi.MidiSystem;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.tie.SoundpackFirstRun;
import jp.fourthline.mabiicco.tie.SoundpackFirstRun.Choice;
import jp.fourthline.mabiicco.tie.TieLauncher;

/** Run in a separate, headless JVM with the extracted app's classpath and Eyeotcco.app as argument. */
public final class MacSoundpackSmoke {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static Properties read(Path file) throws Exception {
        Properties values = new Properties();
        try (var input = Files.newInputStream(file)) { values.load(input); }
        return values;
    }

    private static void checkBank(Path file) throws Exception {
        check(Files.isRegularFile(file) && !Files.isSymbolicLink(file), "Missing bundled soundbank " + file);
        var bank = MidiSystem.getSoundbank(file.toFile());
        check(bank != null && bank.getInstruments().length > 0, "Empty bank " + file);
    }

    public static void main(String[] args) throws Exception {
        check(args.length == 1 && GraphicsEnvironment.isHeadless(), "Use -Djava.awt.headless=true and an app path");
        Path bundle = Path.of(args[0]).toAbsolutePath().normalize();
        Path banks = bundle.resolve("Contents/Resources/soundpack");
        Path home = Files.createTempDirectory("eyeotcco-mac-home-");
        try {
            Path data = home.resolve("Library/Application Support/Eyeotcco");
            Path config = data.resolve("user-data/.mabiicco.config");
            System.setProperty("eyeotcco.bundle", bundle.toString());
            System.setProperty("user.home", home.toString());
            System.setProperty("app.path", data.toString());
            // On a headless first launch the real chooser cancels before the editor opens.
            TieLauncher.main(new String[0]);
            check(Path.of(System.getProperty("user.home")).equals(config.getParent()), "Wrong settings directory");
            check(!read(config).containsKey(SoundpackFirstRun.SEEN), "Cancellation recorded a choice");
            String version = SoundpackFirstRun.buildVersion();
            check(SoundpackFirstRun.BUILD.equals(version), "Chooser does not match packaged editor");
            check(SoundpackFirstRun.completeSelection(config, version, List.of(), () -> Choice.NEW_PACK),
                    "Could not select bundled soundpacks");
            byte[] saved = Files.readAllBytes(config);
            check(SoundpackFirstRun.initialize(config, home, data, config), "Repeated first-run prompt");
            check(Arrays.equals(saved, Files.readAllBytes(config)), "Restart rewrote preferences");

            var prefs = MabiIccoProperties.getInstance();
            Path mobile = banks.resolve("Sorisomun_Complete.dls");
            check(!prefs.useDefaultSoundBank.get() && prefs.getDlsFile().equals(List.of(mobile.toFile())),
                    "The bundled mobile soundbank was not selected");
            checkBank(mobile);
            var spirit = prefs.getPcDlsFiles();
            check(spirit.size() == 5, "Missing PC soundbanks");
            for (int i = 1; i <= 5; i++) {
                Path path = banks.resolve("Spirit/MSXspirit0" + i + ".dls");
                check(path.equals(spirit.get(i - 1).toPath()), "Unexpected PC soundbank path");
                checkBank(path);
            }

            Path upgrade = home.resolve("upgrade/user-data/.mabiicco.config");
            Files.createDirectories(upgrade.getParent());
            Files.writeString(upgrade, "ui.seenRelease=1.6.0\napp.dls_file=previous.dls\nui.language=ja\n");
            check(SoundpackFirstRun.completeSelection(upgrade, version, List.of(), () -> Choice.EXISTING),
                    "Could not retain existing soundpack");
            var retained = read(upgrade);
            check("previous.dls".equals(retained.getProperty("app.dls_file"))
                    && "ja".equals(retained.getProperty("ui.language"))
                    && "1.6.0".equals(retained.getProperty("ui.seenRelease"))
                    && "existing".equals(retained.getProperty(SoundpackFirstRun.SEEN)), "Lost upgrade settings");
            check(Files.notExists(bundle.resolve("Contents/Resources/user-data")), "Settings in app bundle");
            System.out.println("PASS macOS soundpack selection, restart, previous settings and six packaged DLS files");
        } finally {
            try (var files = Files.walk(home)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
            }
        }
    }
}
