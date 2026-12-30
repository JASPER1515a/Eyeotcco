import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.io.IOException;

import jp.fourthline.mabiicco.AppResource;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.midi.DLSLoader;
import jp.fourthline.mabiicco.midi.InstClass;
import jp.fourthline.mabiicco.midi.SoundEnv;
import jp.fourthline.mabiicco.ui.DLSSetupDialog;

/** Reopen real stored settings as the 1.4.1 / 1.5.2 user sees them after upgrading. */
public class SoundpackSelectionRegression {
    private static MabiIccoProperties reopen() throws Exception {
        var ctor = MabiIccoProperties.class.getDeclaredConstructor();
        ctor.setAccessible(true);
        return ctor.newInstance();
    }

    private static void save(Path home, String... entries) throws Exception {
        var config = new Properties();
        for (int i = 0; i < entries.length; i += 2) config.setProperty(entries[i], entries[i + 1]);
        try (var out = Files.newOutputStream(home.resolve(".mabiicco.config"))) { config.store(out, null); }
    }

    private static void expect(boolean internal, File... banks) throws Exception {
        var settings = reopen();
        if (settings.useDefaultSoundBank.get() != internal || !settings.getDlsFile().equals(List.of(banks))) {
            throw new AssertionError("Expected internal=" + internal + " and " + List.of(banks)
                    + ", found internal=" + settings.useDefaultSoundBank.get() + " and " + settings.getDlsFile());
        }
    }

    private static void expectLoadFailure(DLSLoader loader, File key) throws Exception {
        var instruments = new ArrayList<InstClass>();
        instruments.add(null);
        var byFile = new LinkedHashMap<File, List<InstClass>>();
        byFile.put(key, instruments);
        try {
            loader.load(null, instruments, byFile);
            throw new AssertionError("Invalid soundpack accepted");
        } catch (IOException expected) {
            if (instruments.size() != 1 || instruments.get(0) != null || byFile.size() != 1
                    || byFile.get(key) != instruments) throw new AssertionError("Failure changed the active soundpack");
        }
    }

    private static void checkLoader(Path home) throws Exception {
        File preferred = Files.createFile(home.resolve("Z-new.dls")).toFile();
        File prior = Files.createFile(home.resolve("A-prior.dls")).toFile();
        File spirit = Files.createFile(home.resolve("MSXspirit01.dls")).toFile();
        var loader = new DLSLoader(List.of(preferred, prior, spirit, preferred));
        if (!loader.getFileList().equals(List.of(preferred, prior, spirit))) {
            throw new AssertionError("Explicit DLS priority changed: " + loader.getFileList());
        }
        Files.delete(preferred.toPath());
        expectLoadFailure(loader, preferred);
        expectLoadFailure(new DLSLoader(List.of(preferred)), prior);
        expectLoadFailure(new DLSLoader(List.of(spirit)), prior);
    }

    public static void main(String[] args) throws Exception {
        Path home = Files.createTempDirectory("eyeotcco-pack-");
        File external = home.resolve("shared, pack/Eopneunbyeol.dls").toFile();
        File legacy = home.resolve("app/soundpack/Eopneunbyeol.dls").toFile();
        File custom = home.resolve("custom/Eopneunbyeol.dls").toFile();
        try {
            System.setProperty("user.home", home.toString());
            System.setProperty("eyeotcco.soundpack", external.toString());
            System.setProperty("eyeotcco.bundledSoundbank", legacy.toString());
            String files = "app.dls_file", internal = "function.use_default_soundbank";

            List<File> game = System.getProperty("os.name").startsWith("Windows")
                    ? new DLSLoader(Arrays.stream(AppResource.appText("default.dls_file").split(","))
                            .map(File::new).toList()).getFileList() : List.of();
            expect(game.isEmpty(), game.toArray(File[]::new));
            Files.createDirectories(legacy.toPath().getParent());
            Files.createFile(legacy.toPath());
            expect(false, legacy);
            Files.createDirectories(external.toPath().getParent());
            Files.createFile(external.toPath());
            expect(false, external);
            checkLoader(home);
            File withComma = home.resolve("my, pack/100%2C, 2.dls").toFile();
            reopen().setDlsFile(List.of(withComma, external, custom));
            expect(false, withComma, external, custom);
            File sori = Files.createFile(home.resolve("Sorisomun_Complete.dls")).toFile();
            System.setProperty("eyeotcco.sorisomunSoundbank", sori.toString());
            save(home, internal, "true", "function.sound_env", "OTHER", "ui.pc_mabinogi_editing", "true");
            if (!reopen().getDlsDefaultFile().equals(List.of(sori))) {
                throw new AssertionError("Reset should use packaged Sorisomun");
            }
            reopen().selectDlsFiles(List.of(sori, withComma, custom));
            expect(false, sori, withComma, custom);
            var changed = reopen();
            if (changed.soundEnv.get() != SoundEnv.MABINOGI || !changed.pcMabinogiEditing.get()) {
                throw new AssertionError("Explicit DLS selection must set DLS mode without changing PC mode");
            }
            save(home);
            save(home, files, "@bundled-soundbank");
            expect(false, external);
            save(home, files, legacy.toString());
            expect(false, external);
            save(home, files, external.toString());
            expect(false, external);
            save(home, files, "Nexon\\Mabinogi\\mp3\\MSXspirit01.dls,Nexon\\Mabinogi\\mp3\\MSXspirit02.dls");
            expect(false, external);
            save(home, files, "", internal, "true");
            expect(false, external);
            reopen().useDefaultSoundBank.set(true);
            expect(true, external);
            save(home, internal, "true");
            expect(true, external);
            save(home, files, custom.toString());
            expect(false, custom);
            save(home, files, custom + ",@bundled-soundbank", internal, "true");
            expect(true, custom, external);
            if (!java.awt.GraphicsEnvironment.isHeadless()) {
                Files.createDirectories(custom.toPath().getParent());
                Files.createFile(custom.toPath());
                File offline = home.resolve("offline.dls").toFile();
                var live = MabiIccoProperties.getInstance();
                live.setDlsFile(List.of(custom, offline));
                live.useDefaultSoundBank.set(true);
                var dialog = new DLSSetupDialog(null);
                var ok = DLSSetupDialog.class.getDeclaredMethod("onOK");
                ok.setAccessible(true);
                ok.invoke(dialog);
                expect(false, custom, offline);
            }
            save(home, files, "", internal, "true", "function.sound_env", "OTHER");
            expect(true);

            save(home);
            reopen().setDlsFile(List.of(external));
            Files.delete(external.toPath());
            expect(false, legacy);
            Files.delete(legacy.toPath());
            expect(game.isEmpty(), game.toArray(File[]::new));
            Files.createFile(external.toPath());
            expect(false, external);
        } finally {
            try (var paths = Files.walk(home)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }
}
