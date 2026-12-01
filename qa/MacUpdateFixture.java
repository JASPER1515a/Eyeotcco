import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Native macOS integration fixture. Compiled into a temporary test directory. */
public final class MacUpdateFixture {
    @FunctionalInterface interface Checked { void run() throws Exception; }
    private static void check(boolean pass, String error) {
        if (!pass) throw new AssertionError(error);
    }
    private static void rejects(Checked action, String error) throws Exception {
        try { action.run(); } catch (Exception expected) { return; }
        throw new AssertionError(error);
    }
    private static byte[] descriptor(KeyPair keys, String arch, String digest, long size) throws Exception {
        String body = "Eyeotcco/macos/" + arch + "/stable/1\n1.5.3\n" + size + "\n" + digest + "\n";
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(keys.getPrivate());
        signer.update(body.getBytes(StandardCharsets.US_ASCII));
        return (body + Base64.getEncoder().encodeToString(signer.sign()) + "\n").getBytes(StandardCharsets.US_ASCII);
    }
    private static void signedFixture(Path root, Path zip, String arch) throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(3072);
        KeyPair keys = gen.generateKeyPair();
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(zip)));
        byte[] signed = descriptor(keys, arch, digest, Files.size(zip));
        var release = MacUpdate.verify(signed, arch, keys.getPublic());
        check(release.version().equals("1.5.3") && release.size() == Files.size(zip) && release.sha256().equals(digest), "wrong signed fields");
        check(MacUpdate.newer("1.5.10", "1.5.9"), "patch comparison must be numeric");
        check(!MacUpdate.newer("1.5.2", "1.5.2") && !MacUpdate.newer("1.4.99", "1.5.2"), "equal version or rollback accepted");
        byte[] mutated = signed.clone();
        int versionIndex = new String(mutated, StandardCharsets.US_ASCII).indexOf("1.5.3");
        mutated[versionIndex + 4] = '4';
        rejects(() -> MacUpdate.verify(mutated, arch, keys.getPublic()), "changed signed bytes accepted");
        String wrongArch = arch.equals("arm64") ? "x86_64" : "arm64";
        rejects(() -> MacUpdate.verify(signed, wrongArch, keys.getPublic()), "cross-architecture signature accepted");
        KeyPair other = gen.generateKeyPair();
        rejects(() -> MacUpdate.verify(signed, arch, other.getPublic()), "descriptor accepted an unrelated key");
        MacUpdate.checkFile(zip, release);
        byte[] changed = Files.readAllBytes(zip);
        changed[0] ^= 1;
        Path broken = root.resolve("tampered.zip");
        Files.write(broken, changed);
        rejects(() -> MacUpdate.checkFile(broken, release), "equal-size corrupted package accepted");
        Files.write(broken, java.util.Arrays.copyOf(changed, changed.length - 1));
        rejects(() -> MacUpdate.checkFile(broken, release), "short package accepted");
        check(MacUpdateArchive.validate(zip).endsWith("Eyeotcco.app"), "no bundle found in ditto archive");
        Path unsafe = root.resolve("traversal.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(unsafe))) {
            out.putNextEntry(new ZipEntry("Eyeotcco.app/Contents/../../outside"));
            out.write(0);
            out.closeEntry();
        }
        rejects(() -> MacUpdateArchive.validate(unsafe), "unsafe ZIP pathname accepted");
        System.out.println("PASS native ditto ZIP, release signature, architecture, SHA-256, size, monotonic version and ZIP path checks");
    }
    private static Process start(String mode, Path root, String name, Path exchange) throws IOException {
        return new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            "-cp", System.getProperty("java.class.path"), MacUpdateFixture.class.getName(),
            mode, root.toString(), name, exchange.toString()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
    }
    private static void ready(Path marker, Process child) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (!Files.exists(marker)) {
            check(child.isAlive(), "helper exited before " + marker);
            check(System.nanoTime() < deadline, "timed out waiting for " + marker);
            Thread.sleep(25);
        }
    }
    private static void finish(Process p) throws Exception {
        check(p.waitFor(20, TimeUnit.SECONDS) && p.exitValue() == 0, "child failed or did not exit");
    }
    private static void worker(String mode, Path root, String name, Path script) throws Exception {
        Path data = root.resolve("state");
        if (mode.equals("reader")) {
            try (FileChannel ignored = MacUpdate.editorLock(data)) {
                Files.createFile(root.resolve(name));
                System.in.read();
            }
        } else {
            Files.createFile(root.resolve(name));
            try (FileChannel ignored = MacUpdate.exclusive(data)) {
                MacUpdate.exchange(script, root.resolve("Installed.app"), root.resolve("Candidate.app"));
            }
        }
    }
    private static void exchangeFixture(Path root, Path script) throws Exception {
        Path data = Files.createDirectory(root.resolve("state"));
        Path prefs = data.resolve("user-preferences");
        Files.writeString(prefs, "my instrument and editor settings");
        Path installed = Files.createDirectory(root.resolve("Installed.app"));
        Path candidate = Files.createDirectory(root.resolve("Candidate.app"));
        Files.writeString(installed.resolve("build"), "original");
        Files.writeString(candidate.resolve("build"), "updated");
        Path firstReady = root.resolve("first.ready");
        Path secondReady = root.resolve("second.ready");
        Process first = start("reader", root, firstReady.getFileName().toString(), script);
        Process second = null, writer = null;
        try {
            ready(firstReady, first);
            second = start("reader", root, secondReady.getFileName().toString(), script);
            ready(secondReady, second);
            writer = start("writer", root, "writer.ready", script);
            ready(root.resolve("writer.ready"), writer);
            check(!writer.waitFor(500, TimeUnit.MILLISECONDS), "update ran while two editors were using the bundle");
            first.getOutputStream().close();
            finish(first);
            check(!writer.waitFor(500, TimeUnit.MILLISECONDS), "update ran while the second editor was open");
            check(Files.readString(installed.resolve("build")).equals("original"), "installed bundle changed early");
            second.getOutputStream().close();
            finish(second);
            finish(writer);
            check(Files.readString(installed.resolve("build")).equals("updated"), "candidate was not installed");
            check(Files.readString(candidate.resolve("build")).equals("original"), "atomic swap did not retain original");
            check(Files.readString(prefs).equals("my instrument and editor settings"), "settings changed");
        } finally {
            for (Process child : new Process[] {writer, second, first}) {
                if (child != null && child.isAlive()) child.destroyForcibly();
            }
        }
        Path readOnly = Files.createDirectory(root.resolve("read-only"));
        Path roApp = Files.createDirectory(readOnly.resolve("Eyeotcco.app"));
        var permissions = Files.getPosixFilePermissions(readOnly);
        Files.setPosixFilePermissions(readOnly, PosixFilePermissions.fromString("r-xr-xr-x"));
        try {
            check(!Files.isWritable(readOnly), "fixture must run as an unprivileged user");
            check(MacUpdate.stageLocation(roApp) == null, "attempted to edit a non-writable app location");
        } finally { Files.setPosixFilePermissions(readOnly, permissions); }
        System.out.println("PASS two editor processes delay exclusive replacement, atomic bundle exchange, settings preservation and read-only fallback");
    }
    public static void main(String[] args) throws Exception {
        if (args[0].equals("verify-file")) {
            signedFixture(Path.of(args[1]), Path.of(args[2]), args[3]);
            return;
        }
        if (args[0].equals("reader") || args[0].equals("writer")) {
            worker(args[0], Path.of(args[1]), args[2], Path.of(args[3]));
            return;
        }
        Path root = Path.of(args[0]);
        signedFixture(root, Path.of(args[3]), args[1]);
        exchangeFixture(root, Path.of(args[2]));
    }
}
