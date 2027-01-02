using System;
using System.Diagnostics;
using System.Globalization;
using System.IO;
using System.Net;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;

// Compiled into the MSI Binary table with generated InstallMediaConfiguration constants.
// The signed MSI authenticates those constants; no command-line hash/URL override exists.
internal static class InstallMedia {
    internal const int DownloadMilliseconds = 10 * 60 * 1000;
    internal const long MaximumMediaSize = 1024L * 1024 * 1024;

    internal sealed class Media {
        internal readonly string FileName, Sha256;
        internal readonly Uri Url;
        internal readonly long Size;
        internal Media(string fileName, string url, long size, string sha256) {
            // MSI's external Cabinet column requires an 8.3 local name; the remote asset can have a descriptive name.
            if (!Regex.IsMatch(fileName ?? "", @"^[A-Za-z0-9][A-Za-z0-9_-]{0,7}\.cab$") ||
                size < 1 || size > MaximumMediaSize || !Regex.IsMatch(sha256 ?? "", "^[a-f0-9]{64}$"))
                throw new InvalidDataException("Invalid embedded installation-media metadata.");
            Url = new Uri(url, UriKind.Absolute);
            RequireHttps(Url);
            if (Url.Host != "github.com" || !Url.AbsolutePath.StartsWith("/JASPER1515a/Eyeotcco/releases/download/v", StringComparison.Ordinal) ||
                !Url.AbsolutePath.EndsWith(".cab", StringComparison.Ordinal) || Url.Query.Length != 0 || Url.Fragment.Length != 0)
                throw new InvalidDataException("Invalid embedded installation-media location.");
            FileName = fileName; Size = size; Sha256 = sha256;
        }
    }

    internal static void RequireHttps(Uri uri) {
        if (!uri.IsAbsoluteUri || uri.Scheme != Uri.UriSchemeHttps || uri.UserInfo.Length != 0 || uri.Port != 443)
            throw new InvalidDataException("Installation media requires a valid HTTPS location.");
    }

    internal static Uri Redirect(Uri current, string location) {
        if (String.IsNullOrWhiteSpace(location)) throw new InvalidDataException("Missing media redirect.");
        var next = new Uri(current, location); RequireHttps(next); return next;
    }

    static void NoLinks(string path) {
        for (string current = Path.GetFullPath(path); !String.IsNullOrEmpty(current); current = Path.GetDirectoryName(current)) {
            try {
                if ((File.GetAttributes(current) & FileAttributes.ReparsePoint) != 0)
                    throw new IOException("Installation media cannot use linked files or folders.");
            } catch (FileNotFoundException) {} catch (DirectoryNotFoundException) {}
        }
    }

    internal static bool Matches(string path, Media media) {
        NoLinks(path);
        if (!File.Exists(path)) return false;
        using (var file = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.Read)) {
            if (file.Length != media.Size) return false;
            using (var sha = SHA256.Create()) {
                string actual = BitConverter.ToString(sha.ComputeHash(file)).Replace("-", "").ToLowerInvariant();
                return actual == media.Sha256;
            }
        }
    }

    // The signed helper contains the recipe and the hash of the COMPLETE
    // alternate CAB. No installed manifest, file or cached digest is trusted.
    static Stream Resource(string name) {
        return typeof(InstallMedia).Assembly.GetManifestResourceStream(name);
    }

    static bool MatchesLocal(string path) {
        using (var metadata = Resource("local.hash")) {
            if (metadata == null || !File.Exists(path)) return false;
            NoLinks(path);
            using (var reader = new BinaryReader(metadata))
            using (var file = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.Read, 262144))
            using (var hash = SHA256.Create()) {
                if (file.Length != reader.ReadInt64()) return false;
                return Convert.ToBase64String(hash.ComputeHash(file)) == Convert.ToBase64String(reader.ReadBytes(32));
            }
        }
    }

    static void ReadExactly(Stream file, byte[] buffer, int offset, int size) {
        while (size > 0) {
            int n = file.Read(buffer, offset, size);
            if (n <= 0) throw new EndOfStreamException();
            size -= n;
            offset += n;
        }
    }

    static void WriteBlock(BinaryWriter writer, byte[] block, int count) {
        writer.Write(0); // per-CFDATA checksum omitted; entire CAB checked below
        writer.Write((ushort)count);
        writer.Write((ushort)count);
        writer.Write(block, 0, count);
    }

    internal static bool Rebuild(string root, string temporary) {
        using (var resource = Resource("local.recipe")) {
            if (resource == null || !Directory.Exists(root)) return false;
            root = Path.GetFullPath(root).TrimEnd(Path.DirectorySeparatorChar) + Path.DirectorySeparatorChar;
            NoLinks(root);
            using (var stream = new System.IO.Compression.GZipStream(resource, System.IO.Compression.CompressionMode.Decompress))
            using (var reader = new BinaryReader(stream))
            using (var output = new FileStream(temporary, FileMode.CreateNew, FileAccess.Write, FileShare.None, 262144))
            using (var writer = new BinaryWriter(output)) {
                int header = reader.ReadInt32(), files = reader.ReadInt32();
                if (files <= 0 || files > 65535 || header != 44 + 42 * files) throw new InvalidDataException();
                writer.Write(reader.ReadBytes(header));
                byte[] block = new byte[32768];
                int used = 0;
                for (int i = 0; i < files; i++) {
                    int chars = reader.ReadInt32(), left = reader.ReadInt32();
                    if (chars < 0 || chars > 4096 || left < 0) throw new InvalidDataException();
                    FileStream local = null;
                    if (chars > 0) {
                        string name = Encoding.UTF8.GetString(reader.ReadBytes(chars));
                        string path = Path.GetFullPath(Path.Combine(root, name));
                        if (!path.StartsWith(root, StringComparison.OrdinalIgnoreCase) || name.Contains(":"))
                            throw new InvalidDataException();
                        NoLinks(path);
                        local = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.Read, 32768);
                    }
                    using (local) {
                        if (local != null && local.Length != left) throw new InvalidDataException();
                        Stream source = local == null ? (Stream)stream : local;
                        while (left > 0) {
                            int take = Math.Min(left, block.Length - used);
                            ReadExactly(source, block, used, take);
                            used += take;
                            left -= take;
                            if (used == block.Length) { WriteBlock(writer, block, used); used = 0; }
                        }
                    }
                }
                if (used != 0) WriteBlock(writer, block, used);
                if (stream.ReadByte() >= 0) throw new InvalidDataException();
                writer.Flush();
                output.Flush(true);
            }
            return MatchesLocal(temporary);
        }
    }

    static bool TryLocal(string temporary) {
        string root = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Programs", "Eyeotcco");
        try {
            if (new DriveInfo(Path.GetPathRoot(temporary)).AvailableFreeSpace < 3L * 1024 * 1024 * 1024) return false;
            return Rebuild(root, temporary);
        } catch (IOException) {} catch (InvalidDataException) {} catch (UnauthorizedAccessException) {}
          catch (ArgumentException) {} catch (NotSupportedException) {}
        return false;
    }

    // This seam is used only by offline QA. Main always passes Download, with normal TLS validation.
    internal static string Ensure(string sourceDirectory, Media media, Action<Uri, Stream, long> fetch) {
        if (String.IsNullOrWhiteSpace(sourceDirectory) || !Path.IsPathRooted(sourceDirectory) ||
            !Path.GetPathRoot(sourceDirectory).EndsWith(Path.DirectorySeparatorChar.ToString(), StringComparison.Ordinal))
            throw new IOException("An absolute installation source directory is required.");
        string directory = Path.GetFullPath(sourceDirectory);
        if (!Directory.Exists(directory)) throw new DirectoryNotFoundException("The installation source directory is unavailable.");
        NoLinks(directory);
        string target = Path.Combine(directory, media.FileName);
        string gate = target + ".download-lock";
        NoLinks(target); NoLinks(gate);
        if (Directory.Exists(target)) throw new IOException("The media destination is a directory.");
        // Offline/read-only sources need no writable lock or network when their cabinet already verifies.
        if (Matches(target, media) || MatchesLocal(target)) return target;
        using (var locked = new FileStream(gate, FileMode.OpenOrCreate, FileAccess.ReadWrite, FileShare.None)) {
            // Reuse valid offline media byte-for-byte, without touching its timestamp or downloading.
            if (Matches(target, media) || MatchesLocal(target)) return target;
            string temporary = Path.Combine(directory, "." + media.FileName + "." + Guid.NewGuid().ToString("N") + ".tmp");
            try {
                bool local = TryLocal(temporary);
                if (!local) {
                    if (File.Exists(temporary)) File.Delete(temporary);
                    using (var output = new FileStream(temporary, FileMode.CreateNew, FileAccess.Write, FileShare.None)) {
                        var bounded = new LimitedOutput(output, media.Size);
                        fetch(media.Url, bounded, media.Size);
                        if (bounded.Written != media.Size) throw new InvalidDataException("The installation-media download was incomplete.");
                        output.Flush(true);
                    }
                    if (!Matches(temporary, media)) throw new InvalidDataException("The installation-media SHA-256 did not match the signed MSI.");
                }
                NoLinks(target);
                if (File.Exists(target)) File.Replace(temporary, target, null);
                else File.Move(temporary, target);
                if (!(local ? MatchesLocal(target) : Matches(target, media))) throw new InvalidDataException("Published installation media failed verification.");
                return target;
            } finally { if (File.Exists(temporary)) File.Delete(temporary); }
        }
    }

    sealed class LimitedOutput : Stream {
        readonly Stream destination;
        readonly long limit;
        internal long Written { get; private set; }
        internal LimitedOutput(Stream destination, long limit) { this.destination = destination; this.limit = limit; }
        public override void Write(byte[] buffer, int offset, int count) {
            if (count < 0 || Written > limit - count) throw new InvalidDataException("The installation-media download exceeded its size limit.");
            destination.Write(buffer, offset, count); Written += count;
        }
        public override void Flush() { destination.Flush(); }
        public override bool CanRead { get { return false; } }
        public override bool CanSeek { get { return false; } }
        public override bool CanWrite { get { return true; } }
        public override long Length { get { return Written; } }
        public override long Position { get { return Written; } set { throw new NotSupportedException(); } }
        public override int Read(byte[] buffer, int offset, int count) { throw new NotSupportedException(); }
        public override long Seek(long offset, SeekOrigin origin) { throw new NotSupportedException(); }
        public override void SetLength(long value) { throw new NotSupportedException(); }
    }

    static int Remaining(Stopwatch clock) {
        long remaining = DownloadMilliseconds - clock.ElapsedMilliseconds;
        if (remaining <= 0) throw new TimeoutException("The installation-media download timed out after ten minutes.");
        return (int)remaining;
    }

    static void Download(Uri uri, Stream destination, long expectedSize) {
        ServicePointManager.SecurityProtocol = SecurityProtocolType.Tls12;
        var clock = Stopwatch.StartNew();
        for (int redirects = 0; redirects < 6; redirects++) {
            RequireHttps(uri);
            var request = (HttpWebRequest)WebRequest.Create(uri);
            request.UserAgent = "Eyeotcco-InstallMedia/1";
            request.AllowAutoRedirect = false;
            request.Timeout = Math.Min(18000, Remaining(clock));
            request.ReadWriteTimeout = Math.Min(30000, Remaining(clock));
            // Abort the actual request/response stream at the overall deadline, including stalled reads.
            using (var deadline = new Timer(delegate { request.Abort(); }, null, Remaining(clock), Timeout.Infinite)) {
                using (var response = (HttpWebResponse)request.GetResponse()) {
                    int status = (int)response.StatusCode;
                    if (status >= 300 && status < 400) { uri = Redirect(uri, response.Headers["Location"]); continue; }
                    if (status != 200 || (response.ContentLength >= 0 && response.ContentLength != expectedSize))
                        throw new InvalidDataException("Unexpected installation-media download response.");
                    using (var input = response.GetResponseStream()) {
                        byte[] buffer = new byte[81920]; int count;
                        while ((count = input.Read(buffer, 0, buffer.Length)) != 0) {
                            Remaining(clock); destination.Write(buffer, 0, count);
                        }
                    }
                    Remaining(clock);
                    return;
                }
            }
        }
        throw new InvalidDataException("Too many installation-media redirects.");
    }

    static void ReportFailure(Exception error) {
        string message = DateTime.UtcNow.ToString("o", CultureInfo.InvariantCulture) +
            " Installation media was not ready; installation stopped before removing the previous version. " + error.Message;
        try { Console.Error.WriteLine(message); Console.Error.Flush(); } catch (IOException) {}
        try {
            string directory = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Eyeotcco", "Updates");
            Directory.CreateDirectory(directory);
            File.WriteAllText(Path.Combine(directory, "install-media-error.txt"), message, new UTF8Encoding(false));
        } catch (IOException) {} catch (UnauthorizedAccessException) {}
    }

    [STAThread]
    static int Main(string[] args) {
        if (args.Length != 2 || args[0] != "--ensure") return 2;
        try {
            var media = new Media(InstallMediaConfiguration.FileName, InstallMediaConfiguration.Url,
                InstallMediaConfiguration.Size, InstallMediaConfiguration.Sha256);
            Ensure(args[1], media, Download);
            return 0;
        } catch (Exception error) { ReportFailure(error); return 1; }
    }
}
