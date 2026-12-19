package jp.fourthline.mabiicco.tie;

import java.io.InputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;

/** Separate local edition: keep the original application's settings and history intact. */
public final class TieLauncher {
    private TieLauncher() {}

    public static void main(String[] args) throws Exception {
        Path originalHome = Path.of(System.getProperty("user.home"));
        Path appRoot = Path.of(System.getProperty("app.path", ".")).toAbsolutePath().normalize();
        String platform = System.getProperty("os.name", "");
        configureSoundbank(originalHome, appRoot, platform);
        Path settingsHome = appRoot.resolve("user-data");
        Files.createDirectories(settingsHome);
        Path ownConfig = settingsHome.resolve(".mabiicco.config");
        if (!Files.exists(ownConfig)) {
            Properties own = new Properties();
            Path originalConfig = originalHome.resolve(".mabiicco.config");
            if (Files.isRegularFile(originalConfig)) {
                Properties previous = new Properties();
                try (InputStream in = Files.newInputStream(originalConfig)) {
                    previous.load(in);
                }
                for (String key : new String[] {"app.dls_file", "function.sound_env",
                        "function.use_default_soundbank", "eyeotcco.soundbank.explicitMode",
                        "ui.pc_mabinogi_editing", "ui.scale_disable"}) {
                    String value = previous.getProperty(key);
                    if (value != null) own.setProperty(key, value);
                }
            }
            own.setProperty("window.maximize", "false");
            own.setProperty("window.width", "1200");
            own.setProperty("window.height", "850");
            own.setProperty("window.x", "80");
            own.setProperty("window.y", "80");
            own.setProperty("function.mml_optimize_level", "LV3");
            own.setProperty("ui.laf", "LIGHT");
            if (SoundpackFirstRun.BUILD.equals(SoundpackFirstRun.buildVersion())) {
                own.setProperty(SoundpackFirstRun.SEEDED, "true");
            }
            try (OutputStream out = Files.newOutputStream(ownConfig)) {
                own.store(out, "Eyeotcco: independent local settings (MMI compatible)");
            }
        }
        System.setProperty("user.home", settingsHome.toString());
        jp.fourthline.mabiicco.AppLanguage.initialize(ownConfig);
        Path installedConfig = platform.startsWith("Windows")
                ? windowsDataDirectory(originalHome).resolve("Programs/Eyeotcco/user-data/.mabiicco.config")
                : platform.startsWith("Mac")
                ? originalHome.resolve("Library/Application Support/Eyeotcco/user-data/.mabiicco.config")
                : originalHome.resolve(".local/share/Eyeotcco/user-data/.mabiicco.config");
        if (!SoundpackFirstRun.initialize(ownConfig, originalHome, appRoot, installedConfig)) return;
        System.setProperty("mabiicco.splash", "true");
        TiePreviewMenu.loadSettings();
        AtomicBoolean startupReturned = new AtomicBoolean(false);
        TiePreviewMenu.startHook(startupReturned);
        try { jp.fourthline.mabiicco.MabiIcco.main(args); }
        finally { startupReturned.set(true); }
    }

    private static void configureSoundbank(Path home, Path appRoot, String platform) {
        // Resolve the real account directory before user.home is changed to the editor settings folder.
        Path data;
        Path legacy = appRoot.resolve("soundpack/Eopneunbyeol.dls");
        Path soundpackDirectory = appRoot.resolve("soundpack");
        if (platform.startsWith("Windows")) {
            data = windowsDataDirectory(home);
        } else if (platform.startsWith("Mac")) {
            data = home.resolve("Library/Application Support");
            String bundle = System.getProperty("eyeotcco.bundle");
            if (bundle != null) {
                soundpackDirectory = Path.of(bundle, "Contents/Resources/soundpack");
                legacy = soundpackDirectory.resolve("Eopneunbyeol.dls");
            }
        } else {
            String xdg = System.getenv("XDG_DATA_HOME");
            data = xdg != null && !xdg.isBlank() && Path.of(xdg).isAbsolute() ? Path.of(xdg) : home.resolve(".local/share");
        }
        System.setProperty("eyeotcco.soundpack", data.resolve("Eyeotcco/SoundPacks/Eopneunbyeol/Eopneunbyeol.dls").toString());
        if (System.getProperty("eyeotcco.bundledSoundbank") == null) {
            System.setProperty("eyeotcco.bundledSoundbank", legacy.toString());
        }
        if (System.getProperty("eyeotcco.sorisomunSoundbank") == null) {
            System.setProperty("eyeotcco.sorisomunSoundbank", soundpackDirectory.resolve("Sorisomun_Complete.dls").toString());
        }
        if (System.getProperty("eyeotcco.spiritSoundbankDirectory") == null) {
            System.setProperty("eyeotcco.spiritSoundbankDirectory", soundpackDirectory.resolve("Spirit").toString());
        }
    }

    private static Path windowsDataDirectory(Path home) {
        String local = System.getenv("LOCALAPPDATA");
        return local == null || local.isBlank() ? home.resolve("AppData/Local") : Path.of(local);
    }

}
