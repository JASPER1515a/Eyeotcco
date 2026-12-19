using System;
using System.IO;
using System.Security.Cryptography;
using System.Text;

// Offline test metadata only. Production packaging generates its own constants from the final CAB.
internal static class InstallMediaConfiguration {
    internal const string FileName = "eyeot161.cab";
    internal const string Url = "https://github.com/JASPER1515a/Eyeotcco/releases/download/v1.6.1/Eyeotcco-fixture.cab";
    internal const long Size = 1;
    internal const string Sha256 = "0000000000000000000000000000000000000000000000000000000000000000";
}

internal static class InstallMediaFixture {
    static int checks;
    static void Check(bool condition, string message) { checks++; if (!condition) throw new Exception(message); }
    static void Reject(Action action, string message) {
        try { action(); } catch (Exception) { checks++; return; }
        throw new Exception(message);
    }
    static string Hash(byte[] bytes) {
        using (var sha = SHA256.Create()) return BitConverter.ToString(sha.ComputeHash(bytes)).Replace("-", "").ToLowerInvariant();
    }
    static int Main(string[] args) {
        string root = Path.Combine(Path.GetFullPath(args[0]), "media-fixture-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(root);
        try {
            byte[] bytes = Encoding.UTF8.GetBytes("Offline verified CAB fixture payload, including real SHA-256 checks.");
            var media = new InstallMedia.Media(InstallMediaConfiguration.FileName, InstallMediaConfiguration.Url, bytes.Length, Hash(bytes));
            int fetched = 0;
            Action<Uri, Stream, long> good = delegate(Uri uri, Stream output, long size) {
                fetched++; Check(uri == media.Url && size == bytes.Length, "exact trusted metadata must reach downloader");
                output.Write(bytes, 0, bytes.Length);
            };
            string target = InstallMedia.Ensure(root, media, good);
            Check(fetched == 1 && InstallMedia.Matches(target, media), "downloaded bytes must verify and publish");
            Check(Directory.GetFiles(root, "*.tmp").Length == 0, "successful download must leave no temporary media");
            DateTime stamp = new DateTime(2020, 1, 2, 3, 4, 5, DateTimeKind.Utc);
            File.SetLastWriteTimeUtc(target, stamp);
            InstallMedia.Ensure(root, media, delegate { throw new Exception("valid cached media downloaded again"); });
            Check(File.GetLastWriteTimeUtc(target) == stamp && fetched == 1, "valid media must retain bytes and timestamp without network");

            byte[] wrong = (byte[])bytes.Clone(); wrong[0] ^= 1; File.WriteAllBytes(target, wrong);
            Reject(() => InstallMedia.Ensure(root, media, delegate(Uri uri, Stream output, long size) { output.Write(wrong, 0, wrong.Length); }), "wrong SHA-256 accepted");
            Check(Hash(File.ReadAllBytes(target)) == Hash(wrong), "failed verification must preserve existing file");
            Check(Directory.GetFiles(root, "*.tmp").Length == 0, "hash failure must clean its temporary file");
            Reject(() => InstallMedia.Ensure(root, media, delegate(Uri uri, Stream output, long size) { output.Write(bytes, 0, bytes.Length - 1); }), "truncated download accepted");
            Reject(() => InstallMedia.Ensure(root, media, delegate(Uri uri, Stream output, long size) { output.Write(bytes, 0, bytes.Length); output.WriteByte(0); }), "oversize download accepted");
            Reject(() => InstallMedia.Ensure(root, media, delegate(Uri uri, Stream output, long size) { output.Write(bytes, 0, 5); throw new IOException("offline transport failure"); }), "transport failure ignored");
            Check(Hash(File.ReadAllBytes(target)) == Hash(wrong) && Directory.GetFiles(root, "*.tmp").Length == 0, "all failed transfers must preserve old file and remove partials");
            InstallMedia.Ensure(root, media, good);
            Check(InstallMedia.Matches(target, media), "verified retry must atomically replace corrupt existing media");
            File.WriteAllBytes(target, wrong);
            using (var gate = new FileStream(target + ".download-lock", FileMode.Open, FileAccess.ReadWrite, FileShare.None)) {
                Reject(() => InstallMedia.Ensure(root, media, good), "concurrent media mutation was allowed");
            }
            int before = fetched;
            Reject(() => InstallMedia.Ensure("relative", media, good), "relative source accepted");
            Reject(() => InstallMedia.Ensure("", media, good), "empty source accepted");
            Reject(() => InstallMedia.Ensure(Path.Combine(root, "missing"), media, good), "missing source accepted");
            Check(fetched == before, "invalid paths must not download");
            Reject(() => new InstallMedia.Media("../bad.cab", media.Url.ToString(), media.Size, media.Sha256), "traversal filename accepted");
            Reject(() => new InstallMedia.Media("too-long-local.cab", media.Url.ToString(), media.Size, media.Sha256), "non-8.3 MSI cabinet name accepted");
            Reject(() => new InstallMedia.Media(media.FileName, "http://github.com/a", media.Size, media.Sha256), "insecure source accepted");
            Reject(() => new InstallMedia.Media(media.FileName, media.Url.ToString(), 0, media.Sha256), "zero size accepted");
            Reject(() => new InstallMedia.Media(media.FileName, media.Url.ToString(), InstallMedia.MaximumMediaSize + 1, media.Sha256), "unbounded size accepted");
            Reject(() => new InstallMedia.Media(media.FileName, media.Url.ToString(), media.Size, "invalid"), "invalid hash accepted");
            Reject(() => InstallMedia.Redirect(media.Url, "http://example.com/payload.cab"), "HTTPS downgrade accepted");
            Reject(() => InstallMedia.Redirect(media.Url, "https://user:password@example.com/payload.cab"), "credential-bearing redirect accepted");
            Reject(() => InstallMedia.Redirect(media.Url, "file:///C:/payload.cab"), "local file redirect accepted");
            Reject(() => InstallMedia.Redirect(media.Url, null), "missing redirect accepted");
            Check(InstallMedia.Redirect(media.Url, "https://release-assets.githubusercontent.com/payload.cab").Scheme == "https", "valid HTTPS release asset redirect rejected");
            Check(InstallMedia.DownloadMilliseconds == 600000, "production download must have ten-minute bound");
            File.Delete(target);
            Reject(() => InstallMedia.Ensure(root, media, delegate(Uri uri, Stream output, long size) { throw new IOException("offline failure before publish"); }), "initial download failure ignored");
            Check(!File.Exists(target) && Directory.GetFiles(root, "*.tmp").Length == 0, "initial failed fetch must leave no published media");
            InstallMedia.Ensure(root, media, good);
            File.Delete(target + ".download-lock");
            File.SetAttributes(target, FileAttributes.ReadOnly);
            try {
                InstallMedia.Ensure(root, media, delegate { throw new Exception("read-only cached media downloaded again"); });
                Check(!File.Exists(target + ".download-lock") && InstallMedia.Matches(target, media), "valid read-only media must require neither a lock file nor download");
            } finally { File.SetAttributes(target, FileAttributes.Normal); }
            Console.WriteLine("PASS " + checks + " installation-media checks; real local file/hash/atomic-publish tests, no network or MSI execution");
            return 0;
        } catch (Exception error) { Console.Error.WriteLine(error); return 1; }
        finally {
            // Only immediate files created in this unique fixture directory are removed.
            foreach (string file in Directory.GetFiles(root)) File.Delete(file);
            Directory.Delete(root, false);
        }
    }
}
