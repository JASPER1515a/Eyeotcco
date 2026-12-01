import java.io.*;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.*;

/** macOS-only launch supervisor and authenticated, after-quit update worker. */
public final class MacUpdate {
    private static final String ORIGIN = "https://github.com/JASPER1515a/Eyeotcco/releases/";
    private static final String IDENTIFIER = "io.github.jasper1515a.eyeotcco";
    private static final long MAX_BYTES = 512L * 1024 * 1024;
    private static FileChannel session; // Swing remains live after the editor main method returns.
    record Release(String version, long size, String sha256) {}

    public static void main(String[] args) throws Exception {
        if (System.getProperty("eyeotcco.bundle") == null && args.length == 3 && args[0].equals("--worker")) {
            Path data = Path.of(args[2]);
            try { update(Path.of(args[1]), data); }
            catch (Exception e) { status(data, "Update pending: " + e.getMessage()); }
            return;
        }
        Path installed = Path.of(System.getProperty("eyeotcco.bundle")).toRealPath();
        Path data = Path.of(System.getProperty("app.path"));
        Files.createDirectories(data);
        session = editorLock(data);
        try {
            new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin/java").toString(),
                "-cp", helpers(installed).toString(), "MacUpdate", "--worker", installed.toString(),
                data.toString()).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException e) { status(data, "Update check: " + e.getMessage()); }
        Class.forName("jp.fourthline.mabiicco.tie.TieLauncher").getMethod("main", String[].class)
            .invoke(null, (Object)args);
    }

    static FileChannel editorLock(Path data) throws IOException { return lock(data, true); }
    static FileChannel exclusive(Path data) throws IOException { return lock(data, false); }
    private static FileChannel lock(Path data, boolean shared) throws IOException {
        FileChannel channel = FileChannel.open(data.resolve("editors.lock"),
            StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
        try { channel.lock(0, Long.MAX_VALUE, shared); return channel; }
        catch (IOException | RuntimeException e) { channel.close(); throw e; }
    }

    static Release verify(byte[] descriptor, String arch, PublicKey key) throws GeneralSecurityException, IOException {
        if (descriptor.length > 4096 || !(arch.equals("arm64") || arch.equals("x86_64"))) throw new IOException("Invalid feed");
        String[] fields = new String(descriptor, StandardCharsets.US_ASCII).split("\n", -1);
        if (fields.length != 6 || !fields[5].isEmpty() || !fields[0].equals("Eyeotcco/macos/"+arch+"/stable/1")
            || !fields[2].matches("[1-9][0-9]{0,8}") || !fields[3].matches("[0-9a-f]{64}"))
            throw new IOException("Invalid release descriptor");
        components(fields[1]);
        long size = Long.parseLong(fields[2]);
        if (size > MAX_BYTES) throw new IOException("Update too large");
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(key);
        verifier.update((String.join("\n",Arrays.copyOf(fields,4))+"\n").getBytes(StandardCharsets.US_ASCII));
        if (!verifier.verify(Base64.getDecoder().decode(fields[4]))) throw new SignatureException("Invalid update signature");
        return new Release(fields[1], size, fields[3]);
    }

    private static int[] components(String version) {
        if (!version.matches("(0|[1-9][0-9]{0,4})(\\.(0|[1-9][0-9]{0,4})){2}")) throw new IllegalArgumentException("Invalid version");
        int[] values = Arrays.stream(version.split("\\.")).mapToInt(Integer::parseInt).toArray();
        for (int v : values) if (v > 65535) throw new IllegalArgumentException("Version out of range");
        return values;
    }
    static boolean newer(String a, String b) { return Arrays.compare(components(a), components(b)) > 0; }
    private static Path helpers(Path app) { return app.resolve("Contents/Resources/updater"); }
    private static void status(Path data, String message) {
        try { Files.writeString(data.resolve("last-update.txt"), Instant.now()+" "+message+"\n"); }
        catch (IOException ignored) {}
    }
    static void checkFile(Path path, Release release) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) != release.size()) throw new IOException("Wrong ZIP size");
        try (InputStream in = Files.newInputStream(path)) {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            in.transferTo(new DigestOutputStream(OutputStream.nullOutputStream(), hash));
            if (!HexFormat.of().formatHex(hash.digest()).equals(release.sha256())) throw new IOException("Wrong ZIP digest");
        } catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }

    private static String run(String... args) throws IOException {
        Process p = new ProcessBuilder(args).redirectErrorStream(true).start();
        byte[] result = p.getInputStream().readAllBytes();
        try { if (p.waitFor() != 0) throw new IOException(Path.of(args[0]).getFileName()+" failed"); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException(e); }
        return new String(result, StandardCharsets.UTF_8).trim();
    }
    private static void get(String url, Path output, long limit) throws IOException {
        run("/usr/bin/curl","-q","--fail","--silent","--show-error","--location","--proto","=https",
            "--proto-redir","=https","--connect-timeout","15","--max-time","300",
            "--max-filesize",Long.toString(limit),"--output",output.toString(),url);
        if (Files.size(output) > limit) throw new IOException("Download exceeded limit");
    }
    private static String info(Path app, String name) throws IOException {
        return run("/usr/libexec/PlistBuddy","-c","Print :"+name,app.resolve("Contents/Info.plist").toString());
    }
    static Path stageLocation(Path installed) throws IOException {
        try { return Files.createTempDirectory(installed.getParent(),".eyeotcco-update-"); }
        catch (FileSystemException e) { return null; }
    }
    static void exchange(Path script, Path oldApp, Path newApp) throws IOException {
        run("/usr/bin/osascript","-l","JavaScript",script.toString(),oldApp.toString(),newApp.toString());
    }
    private static void removeTree(Path dir) throws IOException {
        Files.walkFileTree(dir,new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult visitFile(Path p,BasicFileAttributes attrs) throws IOException {
                Files.delete(p); return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path p, IOException failure) throws IOException {
                if(failure != null) throw failure;
                Files.delete(p); return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void update(Path installed, Path data) throws Exception {
        Path cache = data.resolve("updates");
        Files.createDirectories(cache);
        try (FileChannel gate = FileChannel.open(cache.resolve("update.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock work = gate.tryLock()) {
            if (work == null) return;
            String arch = switch (System.getProperty("os.arch")) {
                case "aarch64","arm64" -> "arm64";
                case "x86_64","amd64" -> "x86_64";
                default -> throw new IOException("Unsupported Mac architecture");
            };
            Path temp = Files.createTempDirectory(cache,"download-");
            try {
                Path feed = temp.resolve("feed");
                get(ORIGIN+"latest/download/latest-macos-"+arch+".txt",feed,4096);
                PublicKey key = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(
                    Files.readAllBytes(helpers(installed).resolve("update-public.der"))));
                Release release = verify(Files.readAllBytes(feed),arch,key);
                if (!newer(release.version(),info(installed,"CFBundleVersion"))) return;
                if (!IDENTIFIER.equals(info(installed,"CFBundleIdentifier"))) throw new IOException("Unexpected existing app");
                String name = "Eyeotcco-"+release.version()+"-macOS-"+arch+".zip";
                Path zip = cache.resolve(name);
                boolean cached = false;
                if (Files.exists(zip)) try { checkFile(zip, release); cached = true; } catch (IOException ignored) {}
                if (!cached) {
                    Path part = temp.resolve("update.zip");
                    get(ORIGIN+"download/v"+release.version()+"/"+name,part,release.size());
                    checkFile(part,release);
                    run("/usr/bin/xattr","-w","com.apple.quarantine","0081;"+Long.toHexString(Instant.now().getEpochSecond())+";Eyeotcco;",part.toString());
                    Files.move(part,zip,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                }
                String relative = MacUpdateArchive.validate(zip);
                Path stage = stageLocation(installed);
                if (stage == null) { manual(data,zip); return; }
                try {
                    run("/usr/bin/ditto","-x","-k",zip.toString(),stage.toString());
                    Path candidate = stage.resolve(relative);
                    if (!IDENTIFIER.equals(info(candidate,"CFBundleIdentifier"))
                        || !release.version().equals(info(candidate,"CFBundleVersion"))
                        || !"Eyeotcco".equals(info(candidate,"CFBundleExecutable"))) throw new IOException("Wrong app in archive");
                    Path java = candidate.resolve("Contents/runtime/bin/java");
                    if (!Files.isExecutable(java)) throw new IOException("Runtime missing");
                    run("/usr/bin/lipo","-verify_arch",arch,java.toString());
                    run("/usr/bin/codesign","--verify","--deep","--strict",candidate.toString());
                    String quarantine = run("/usr/bin/xattr","-p","com.apple.quarantine",zip.toString());
                    run("/usr/bin/xattr","-w","com.apple.quarantine",quarantine,candidate.toString());
                    status(data,"Downloaded "+release.version()+"; will install after all editor windows close.");
                    try (FileChannel unused = exclusive(data)) {
                        if (!newer(release.version(),info(installed,"CFBundleVersion"))) return;
                        try { exchange(helpers(installed).resolve("exchange.js"),installed,candidate); }
                        catch (IOException e) { manual(data,zip); return; }
                        status(data,"Installed "+release.version());
                    }
                    Files.deleteIfExists(zip);
                } finally { removeTree(stage); }
            } finally { removeTree(temp); }
        }
    }
    private static void manual(Path data, Path zip) throws IOException {
        status(data,"Replace the app manually using "+zip);
        Path marker = zip.resolveSibling(zip.getFileName()+".shown");
        if (!Files.exists(marker)) {
            run("/usr/bin/open","-R",zip.toString());
            Files.createFile(marker);
        }
    }
}
