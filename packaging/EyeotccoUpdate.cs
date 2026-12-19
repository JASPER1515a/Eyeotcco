using System;
using System.ComponentModel;
using System.Diagnostics;
using System.Globalization;
using System.IO;
using System.Net;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Windows.Forms;

[assembly: AssemblyTitle("Eyeotcco Update")]
[assembly: AssemblyVersion(Channel.Version)]
[assembly: AssemblyFileVersion(Channel.Version)]
internal static class EyeotccoUpdate {
    const string Upgrade = "{38CF098F-1B91-48FD-B01D-3CD7303DF87F}";
    const long MaximumReleaseSize = 1024L * 1024 * 1024;
    static readonly string State = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Eyeotcco", "Updates");
    [DllImport("msi.dll", CharSet=CharSet.Unicode)]
    static extern int MsiQueryProductState(string code);
    [DllImport("msi.dll", CharSet=CharSet.Unicode)]
    static extern uint MsiOpenDatabase(string path, IntPtr mode, out uint handle);
    [DllImport("msi.dll", CharSet=CharSet.Unicode)]
    static extern uint MsiDatabaseOpenView(uint db, string sql, out uint view);
    [DllImport("msi.dll")] static extern uint MsiViewExecute(uint view, uint record);
    [DllImport("msi.dll")] static extern uint MsiViewFetch(uint view, out uint record);
    [DllImport("msi.dll", CharSet=CharSet.Unicode)] static extern uint MsiRecordGetString(uint record,uint index,StringBuilder value,ref uint length);
    [DllImport("msi.dll")] static extern uint MsiCloseHandle(uint handle);
    [DllImport("kernel32.dll", SetLastError=true)]
    static extern Microsoft.Win32.SafeHandles.SafeProcessHandle OpenProcess(uint access, bool inheritHandle, int processId);
    [DllImport("kernel32.dll", CharSet=CharSet.Unicode, SetLastError=true)]
    static extern bool QueryFullProcessImageName(Microsoft.Win32.SafeHandles.SafeProcessHandle process, uint flags, StringBuilder path, ref int size);
    [StructLayout(LayoutKind.Sequential)]
    struct FileId { public ulong Volume, Low, High; }
    [DllImport("kernel32.dll")]
    static extern bool GetFileInformationByHandleEx(Microsoft.Win32.SafeHandles.SafeFileHandle file, int infoClass, out FileId id, uint size);
    [DllImport("rstrtmgr.dll", CharSet=CharSet.Unicode)]
    static extern int RmStartSession(out uint session, uint flags, StringBuilder key);
    [DllImport("rstrtmgr.dll", CharSet=CharSet.Unicode)]
    static extern int RmRegisterResources(uint session, uint fileCount, string[] files, uint appCount, IntPtr apps, uint serviceCount, IntPtr services);
    [DllImport("rstrtmgr.dll")]
    static extern int RmGetList(uint session, out uint needed, ref uint capacity, IntPtr processes, out uint rebootReasons);
    [DllImport("rstrtmgr.dll")]
    static extern int RmEndSession(uint session);

    static void Check(uint result) { if (result!=0) throw new InvalidDataException("Windows Installer: "+result); }
    static string Property(uint db,string name) {
        uint view=0,record=0;
        try {
            Check(MsiDatabaseOpenView(db,"SELECT `Value` FROM `Property` WHERE `Property`='"+name+"'",out view));
            Check(MsiViewExecute(view,0)); Check(MsiViewFetch(view,out record));
            uint n=255; var result=new StringBuilder(256); Check(MsiRecordGetString(record,1,result,ref n)); return result.ToString();
        } finally { if(record!=0) MsiCloseHandle(record); if(view!=0) MsiCloseHandle(view); }
    }
    internal sealed class Release {
        internal Version Number;
        internal long Size;
        internal string Hash;
        internal Release(byte[] bytes) {
            string[] lines=new UTF8Encoding(false,true).GetString(bytes).TrimEnd('\n').Split('\n');
            if(lines.Length!=5 || lines[0]!="Eyeotcco/x64/stable/1" ||
                !Regex.IsMatch(lines[1],@"^\d{1,3}\.\d{1,3}\.\d{1,5}$") ||
                !Regex.IsMatch(lines[3],"^[0-9a-f]{64}$")) throw new InvalidDataException("Release format");
            string signed=String.Join("\n",lines,0,4)+"\n";
            using(var rsa=new RSACryptoServiceProvider(new CspParameters { ProviderType=24 })) {
                rsa.PersistKeyInCsp=false;
                rsa.FromXmlString(Channel.PublicKey);
                if(!rsa.VerifyData(Encoding.UTF8.GetBytes(signed),"SHA256",Convert.FromBase64String(lines[4])))
                    throw new InvalidDataException("Release signature");
            }
            Number=Version.Parse(lines[1]);
            Size=Int64.Parse(lines[2],CultureInfo.InvariantCulture);
            if(Size<1 || Size>MaximumReleaseSize) throw new InvalidDataException("Release size");
            Hash=lines[3];
        }
        internal void Verify(FileStream stream) {
            if(stream.Length!=Size) throw new InvalidDataException("Package size");
            stream.Position=0; string hash;
            using(var sha=SHA256.Create()) hash=BitConverter.ToString(sha.ComputeHash(stream)).Replace("-","").ToLowerInvariant();
            if(hash!=Hash) throw new InvalidDataException("Package hash");
            uint db=0;
            try {
                Check(MsiOpenDatabase(stream.Name,IntPtr.Zero,out db));
                if(Property(db,"UpgradeCode")!=Upgrade || Property(db,"ProductVersion")!=Number.ToString() || Property(db,"Manufacturer")!="Eyeotcco")
                    throw new InvalidDataException("Package identity");
            } finally { if(db!=0) MsiCloseHandle(db); }
        }
    }
    static void Download(string relative,Stream dest,long cap) {
        var uri=new Uri(new Uri(Channel.Origin),relative);
        for(int i=0;i<6;i++) {
            if(uri.Scheme!="https" || !String.IsNullOrEmpty(uri.UserInfo)) throw new InvalidDataException("HTTPS required");
            var request=(HttpWebRequest)WebRequest.Create(uri);
            request.UserAgent="Eyeotcco-Update/"+Channel.Version;
            request.AllowAutoRedirect=false; request.Timeout=18000; request.ReadWriteTimeout=30000;
            using(var response=(HttpWebResponse)request.GetResponse()) {
                int code=(int)response.StatusCode;
                if(code>=300 && code<400) {uri=new Uri(uri,response.Headers["Location"]);continue;}
                if(code!=200 || response.ContentLength>cap) throw new InvalidDataException("Download response");
                using(var s=response.GetResponseStream()) {
                    byte[] buffer=new byte[81920]; int n; long total=0;
                    while((n=s.Read(buffer,0,buffer.Length))>0) {
                        total+=n;if(total>cap) throw new InvalidDataException("Download limit");dest.Write(buffer,0,n);
                    }
                }
                return;
            }
        }
        throw new InvalidDataException("Redirect limit");
    }
    internal enum EditorUse { Idle, Running, Locked, Unavailable, UpdaterLocked }

    static bool TryFileId(string path, out FileId id) {
        id = new FileId();
        try {
            using (var file = File.Open(path, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete)) {
                const int fileIdInfo = 18;
                return GetFileInformationByHandleEx(file.SafeFileHandle, fileIdInfo, out id, 24);
            }
        } catch (IOException) {
        } catch (UnauthorizedAccessException) {
        }
        return false;
    }

    // Windows denies write access to an executable mapped as an image. Open the existing
    // file without truncating or writing it, then immediately release the handle.
    static EditorUse QueryTargetUse(string exe) {
        try {
            using (File.Open(exe, FileMode.Open, FileAccess.Write, FileShare.ReadWrite | FileShare.Delete))
                return EditorUse.Idle;
        } catch (IOException ex) {
            int code = ex.HResult & 0xffff;
            if (code == 32 || code == 33) return EditorUse.Locked;
        } catch (UnauthorizedAccessException) {
        }
        // Read-only locations can still be checked with Restart Manager. Only query this path.
        uint session;
        if (!File.Exists(exe) || RmStartSession(out session, 0, new StringBuilder(33)) != 0)
            return EditorUse.Unavailable;
        try {
            if (RmRegisterResources(session, 1, new[] {exe}, 0, IntPtr.Zero, 0, IntPtr.Zero) != 0)
                return EditorUse.Unavailable;
            uint needed, capacity = 0, reasons;
            int result = RmGetList(session, out needed, ref capacity, IntPtr.Zero, out reasons);
            const int moreData = 234;
            if (result == moreData || (result == 0 && needed > 0)) return EditorUse.Locked;
            return result == 0 && reasons == 0 ? EditorUse.Idle : EditorUse.Unavailable;
        } finally { RmEndSession(session); }
    }

    static EditorUse EditorState(string root) {
        string exe = Path.GetFullPath(Path.Combine(root, "Eyeotcco.exe"));
        bool checkTarget = false;
        bool running = false;
        const uint queryLimitedInformation = 0x1000;
        foreach (var process in Process.GetProcessesByName("Eyeotcco")) using (process) {
            using (var handle = OpenProcess(queryLimitedInformation, false, process.Id)) {
                if (handle.IsInvalid) {
                    // ERROR_INVALID_PARAMETER means this PID exited between enumeration and lookup.
                    if (Marshal.GetLastWin32Error() != 87) checkTarget = true;
                    continue;
                }
                var path = new StringBuilder(32768);
                int size = path.Capacity;
                if (!QueryFullProcessImageName(handle, 0, path, ref size)) {
                    checkTarget = true;
                } else if (String.Equals(path.ToString(), exe, StringComparison.OrdinalIgnoreCase)) {
                    running = true;
                } else {
                    // A junction, short path or hard link may still refer to this installation.
                    FileId targetId, imageId;
                    if (!TryFileId(exe, out targetId) || !TryFileId(path.ToString(), out imageId)) checkTarget = true;
                    else if (targetId.Equals(imageId)) running = true;
                }
            }
        }
        if (running) return EditorUse.Running;
        return checkTarget ? QueryTargetUse(exe) : EditorUse.Idle;
    }

    static void WriteStatus(string name, string message) {
        try {
            Directory.CreateDirectory(State);
            File.WriteAllText(Path.Combine(State, name), message);
        } catch (IOException) {
        } catch (UnauthorizedAccessException) {
        }
    }
    static string DisplayLanguage(string root) {
        // The editor writes ui.language with java.util.Properties.store.
        string config = Path.Combine(root, "user-data", ".mabiicco.config");
        try {
            foreach (string line in File.ReadLines(config)) {
                Match setting = Regex.Match(line, @"^\s*ui\.language\s*[=:]\s*(en|ko|ja)\s*$");
                if (setting.Success) return setting.Groups[1].Value;
            }
        } catch (IOException) {
        } catch (UnauthorizedAccessException) {
        }
        return CultureInfo.CurrentUICulture.TwoLetterISOLanguageName;
    }
    static void OpenDefaultApps() {
        try {
            using (Process.Start(new ProcessStartInfo("ms-settings:defaultapps") {
                UseShellExecute = true,
                Verb = "open"
            })) {}
        } catch (Win32Exception) {
            string message;
            switch (DisplayLanguage(AppDomain.CurrentDomain.BaseDirectory)) {
                case "ko":
                    message = "Windows 설정을 열 수 없습니다. Windows 키와 I를 함께 누른 뒤 앱 > 기본 앱에서 .mmi를 검색하고 이엇꼬를 선택하세요.";
                    break;
                case "ja":
                    message = "Windows の設定を開けませんでした。Windows キーと I を同時に押し、「アプリ」→「既定のアプリ」で .mmi を検索して Eyeotcco を選択してください。";
                    break;
                default:
                    message = "Windows Settings could not be opened. Press Windows + I, go to Apps > Default apps, search for .mmi and select Eyeotcco.";
                    break;
            }
            MessageBox.Show(message, "Eyeotcco", MessageBoxButtons.OK, MessageBoxIcon.Information);
        }
    }

    // Copy the old MSI-owned DLS before RemoveExistingProducts deletes it. A
    // concurrent installation of the independent pack always takes precedence.
    static void PreserveSoundpack(string oldFile, string destination) {
        if (File.Exists(destination)) return;
        if (!File.Exists(oldFile)) {
            // INSTALLDIR on the incoming MSI may differ from the old installation.
            string command = Microsoft.Win32.Registry.GetValue(
                @"HKEY_CURRENT_USER\Software\Classes\Eyeotcco.MMI\shell\open\command", "", null) as string;
            Match match = Regex.Match(command ?? "", "^\"([^\"]+\\\\Eyeotcco\\.exe)\"", RegexOptions.IgnoreCase);
            if (match.Success) oldFile = Path.Combine(Path.GetDirectoryName(match.Groups[1].Value), "soundpack", "Eopneunbyeol.dls");
        }
        FileStream legacy;
        try { legacy = File.OpenRead(oldFile); }
        catch (DirectoryNotFoundException) { return; }
        catch (FileNotFoundException) { return; }
        using (legacy) {
            string directory = Path.GetDirectoryName(destination);
            Directory.CreateDirectory(directory);
            string temp = Path.Combine(directory, ".migrate-" + Guid.NewGuid().ToString("N"));
            try {
                using (var copy = new FileStream(temp, FileMode.CreateNew, FileAccess.Write, FileShare.None)) legacy.CopyTo(copy);
                try { File.Move(temp, destination); }
                catch (IOException) { if (!File.Exists(destination)) throw; }
            } finally { File.Delete(temp); }
        }
    }

    internal const string Protocol = "EYEOTCCO_UPDATE_V1";
    internal const int ParentWaitMilliseconds = 30000;
    internal const int AcceptedEditorExitCode = 73;

    // The production entry point always constructs RealOperations. The interface lets QA
    // exercise routing without any network, installer, registration or verification bypass.
    internal interface IOperations {
        bool Supported();
        string LatestVersion();
        string Prepare(string version);
        void Apply(string version, int parentPid, string preparation);
        void Worker(string root, string version, int parentPid, string preparation);
    }
    internal interface IConfirmedInstall {
        void VerifyPrepared();
        void RequireRegistered();
        int RemainingMilliseconds { get; }
        bool WaitForAcceptedParent(int milliseconds);
        int AcceptedExitCode { get; }
        EditorUse TargetState();
        void InstallAndRestart();
    }
    internal static void InstallConfirmed(IConfirmedInstall operation) {
        operation.VerifyPrepared();
        operation.RequireRegistered();
        int remaining = Math.Min(ParentWaitMilliseconds, operation.RemainingMilliseconds);
        if (remaining <= 0 || !operation.WaitForAcceptedParent(remaining))
            throw new IOException("The accepted editor did not close within 30 seconds. This update was cancelled.");
        if (operation.AcceptedExitCode != AcceptedEditorExitCode)
            throw new IOException("The editor did not acknowledge this update. An ordinary exit never installs it.");
        if (operation.TargetState() != EditorUse.Idle)
            throw new IOException("Another editor or a file in this installation is still in use. This update was cancelled.");
        operation.RequireRegistered();
        operation.VerifyPrepared();
        if (operation.RemainingMilliseconds <= 0)
            throw new IOException("The update confirmation expired. No later editor exit will install this update.");
        operation.InstallAndRestart();
    }
    static void Reply(TextWriter output, string status, params string[] fields) {
        output.WriteLine(Protocol + "\t" + status + (fields.Length == 0 ? "" : "\t" + String.Join("\t", fields)));
        output.Flush();
    }
    static string VersionArgument(string value) {
        if (!Regex.IsMatch(value ?? "", @"^\d{1,3}\.\d{1,3}\.\d{1,5}$") ||
            Version.Parse(value).ToString() != value)
            throw new InvalidDataException("Invalid offered version.");
        return value;
    }
    static string PreparationArgument(string value) {
        if (!Regex.IsMatch(value ?? "", "^[0-9a-f]{32}$")) throw new InvalidDataException("Invalid preparation identifier.");
        return value;
    }
    static int ParentArgument(string value) {
        int pid;
        if (!Int32.TryParse(value, NumberStyles.None, CultureInfo.InvariantCulture, out pid) || pid <= 0)
            throw new InvalidDataException("Invalid accepted editor process.");
        return pid;
    }
    internal static int Dispatch(string[] args, IOperations operations, TextWriter output) {
        // Older launchers may still invoke this helper with no arguments. That is a no-op,
        // and the former background --worker command can never reach the install path.
        if (args.Length == 0) return 0;
        if (args.Length == 1 && args[0] == "--check") {
            if (!operations.Supported()) { Reply(output, "UNSUPPORTED"); return 0; }
            string offered = operations.LatestVersion();
            if (offered == null) Reply(output, "CURRENT");
            else Reply(output, "AVAILABLE", VersionArgument(offered));
            return 0;
        }
        if (args.Length == 2 && args[0] == "--prepare") {
            string version = VersionArgument(args[1]);
            if (!operations.Supported()) throw new IOException("This is not the registered Eyeotcco installation.");
            string preparation = PreparationArgument(operations.Prepare(version));
            Reply(output, "PREPARED", version, preparation);
            return 0;
        }
        if (args.Length == 4 && args[0] == "--apply") {
            string version = VersionArgument(args[1]), preparation = PreparationArgument(args[3]);
            int parent = ParentArgument(args[2]);
            if (!operations.Supported()) throw new IOException("This is not the registered Eyeotcco installation.");
            operations.Apply(version, parent, preparation);
            Reply(output, "STARTED", version);
            return 0;
        }
        if (args.Length == 5 && args[0] == "--worker-confirmed") {
            operations.Worker(args[1], VersionArgument(args[2]), ParentArgument(args[3]), PreparationArgument(args[4]));
            return 0;
        }
        return 2;
    }

    static string RootPath(string root) {
        string full = Path.GetFullPath(root);
        return full.Length > Path.GetPathRoot(full).Length ? full.TrimEnd(Path.DirectorySeparatorChar) : full;
    }
    static bool SamePath(string a, string b) {
        return String.Equals(Path.GetFullPath(a), Path.GetFullPath(b), StringComparison.OrdinalIgnoreCase);
    }
    static bool SameImage(string a, string b) {
        if (SamePath(a, b)) return true;
        FileId first, second;
        return TryFileId(a, out first) && TryFileId(b, out second) && first.Equals(second);
    }
    static bool RegisteredRoot(string root) {
        if (MsiQueryProductState(Channel.ProductCode) != 5) return false;
        string exe = Path.Combine(root, "Eyeotcco.exe");
        if (!File.Exists(exe) || !File.Exists(Path.Combine(root, "Eyeotcco.Update.exe"))) return false;
        string command = Microsoft.Win32.Registry.GetValue(
            @"HKEY_CURRENT_USER\Software\Classes\Eyeotcco.MMI\shell\open\command", "", null) as string;
        Match match = Regex.Match(command ?? "", "^\"([^\"]+\\\\Eyeotcco\\.exe)\"", RegexOptions.IgnoreCase);
        return match.Success && SameImage(exe, match.Groups[1].Value);
    }
    static void RequireRegisteredRoot(string root) {
        if (!RegisteredRoot(root)) throw new IOException("The registered installation changed. This update was cancelled.");
    }
    static void NoLinks(string path) {
        for (string current = Path.GetFullPath(path); !String.IsNullOrEmpty(current); current = Path.GetDirectoryName(current))
            if ((File.Exists(current) || Directory.Exists(current)) &&
                (File.GetAttributes(current) & FileAttributes.ReparsePoint) != 0)
                throw new IOException("Update files cannot use linked folders or files.");
    }
    static string Job(string version, string preparation) {
        return Path.Combine(State, "confirmed-" + VersionArgument(version) + "-" + PreparationArgument(preparation));
    }
    static void JobStatus(string job, string message) {
        try { File.WriteAllText(Path.Combine(job, "progress.txt"), DateTime.UtcNow.ToString("o") + " " + message); }
        catch (IOException) {} catch (UnauthorizedAccessException) {}
    }
    static byte[] LatestManifest() {
        ServicePointManager.SecurityProtocol = SecurityProtocolType.Tls12;
        using (var manifest = new MemoryStream()) {
            Download("releases/latest/download/latest.txt", manifest, 8192);
            return manifest.ToArray();
        }
    }
    static void RequireNewer(string version) {
        if (Version.Parse(VersionArgument(version)) <= Version.Parse(Channel.Version))
            throw new InvalidDataException("The offered update is not newer than this installation.");
    }
    internal static void RequireOfferedRelease(Release release, string version) {
        RequireNewer(version);
        if (release.Number.ToString() != version)
            throw new IOException("The offered release changed. Check again at the next startup.");
    }
    static string ProcessImage(int pid) {
        using (var handle = OpenProcess(0x1000, false, pid)) {
            if (handle.IsInvalid) throw new IOException("Cannot verify the accepted editor process.");
            var result = new StringBuilder(32768); int size = result.Capacity;
            if (!QueryFullProcessImageName(handle, 0, result, ref size))
                throw new IOException("Cannot verify the accepted editor location.");
            return result.ToString();
        }
    }
    static long AcceptedParentStart(string root, int pid) {
        using (var process = Process.GetProcessById(pid)) {
            if (process.HasExited || !SameImage(ProcessImage(pid), Path.Combine(root, "Eyeotcco.exe")))
                throw new IOException("The confirmation does not belong to this editor.");
            return process.StartTime.ToUniversalTime().Ticks;
        }
    }
    static string Quote(string value) {
        var result = new StringBuilder("\""); int slashes = 0;
        foreach (char c in value) {
            if (c == '\\') { slashes++; continue; }
            result.Append('\\', c == '"' ? slashes * 2 + 1 : slashes); result.Append(c); slashes = 0;
        }
        result.Append('\\', slashes * 2); return result.Append('"').ToString();
    }
    static void DurableText(string path, string text) {
        using (var file = new FileStream(path, FileMode.CreateNew, FileAccess.Write, FileShare.None)) {
            byte[] bytes = new UTF8Encoding(false).GetBytes(text); file.Write(bytes, 0, bytes.Length); file.Flush(true);
        }
    }
    static long Number(string value) { return Int64.Parse(value, NumberStyles.None, CultureInfo.InvariantCulture); }
    sealed class Prepared {
        internal readonly string Directory;
        internal readonly Release Release;
        internal Prepared(string root, string version, string preparation) {
            RequireNewer(version);
            Directory = Job(version, preparation);
            NoLinks(Directory); NoLinks(Path.Combine(Directory, "prepared.txt"));
            NoLinks(Path.Combine(Directory, "manifest.txt")); NoLinks(Path.Combine(Directory, "package.msi"));
            string[] meta = File.ReadAllLines(Path.Combine(Directory, "prepared.txt"));
            if (meta.Length != 6 || meta[0] != "Eyeotcco/Prepared/1" || meta[1] != Channel.ProductCode ||
                !SamePath(meta[2], root) || meta[3] != version || meta[4] != preparation)
                throw new InvalidDataException("Prepared update does not match this request.");
            DateTime made = new DateTime(Number(meta[5]), DateTimeKind.Utc);
            if (made > DateTime.UtcNow.AddSeconds(5) || DateTime.UtcNow - made > TimeSpan.FromMinutes(15))
                throw new IOException("The prepared update expired. Check for updates again.");
            Release = new Release(File.ReadAllBytes(Path.Combine(Directory, "manifest.txt")));
            if (Release.Number.ToString() != version) throw new InvalidDataException("Prepared release changed.");
        }
        internal FileStream OpenVerified() {
            var file = new FileStream(Path.Combine(Directory, "package.msi"), FileMode.Open, FileAccess.Read, FileShare.Read);
            try { Release.Verify(file); return file; } catch { file.Dispose(); throw; }
        }
    }
    static void CleanupExpiredJobs() {
        if (!Directory.Exists(State)) return;
        string[] allowed = { "manifest.txt", "package.msi", "package.tmp", "prepared.txt", "accepted.txt",
            "consumed.txt", "worker-ready.txt", "worker-ready.tmp", "Eyeotcco.Update.exe", "progress.txt", "last-install.log" };
        foreach (string job in Directory.GetDirectories(State, "confirmed-*")) {
            try {
                if (!Regex.IsMatch(Path.GetFileName(job), @"^confirmed-\d{1,3}\.\d{1,3}\.\d{1,5}-[0-9a-f]{32}$") ||
                    Directory.GetCreationTimeUtc(job) > DateTime.UtcNow.AddDays(-1)) continue;
                NoLinks(job);
                if (Directory.GetDirectories(job).Length != 0) continue;
                string[] files = Directory.GetFiles(job);
                bool known = true;
                foreach (string file in files) { NoLinks(file); if (Array.IndexOf(allowed, Path.GetFileName(file)) < 0) known = false; }
                if (!known) continue;
                foreach (string file in files) File.Delete(file);
                Directory.Delete(job, false);
            } catch (IOException) {} catch (UnauthorizedAccessException) {}
        }
    }
    sealed class RealOperations : IOperations {
        readonly string root = RootPath(Path.GetDirectoryName(Assembly.GetExecutingAssembly().Location));
        public bool Supported() { return RegisteredRoot(root); }
        public string LatestVersion() {
            var release = new Release(LatestManifest());
            return release.Number > Version.Parse(Channel.Version) ? release.Number.ToString() : null;
        }
        public string Prepare(string version) {
            RequireNewer(version);
            byte[] manifest = LatestManifest(); var release = new Release(manifest);
            RequireOfferedRelease(release, version);
            RequireRegisteredRoot(root); NoLinks(State); Directory.CreateDirectory(State); CleanupExpiredJobs();
            string preparation = Guid.NewGuid().ToString("N"), job = Job(version, preparation);
            Directory.CreateDirectory(job); JobStatus(job, "Downloading " + version);
            DurableText(Path.Combine(job, "manifest.txt"), new UTF8Encoding(false, true).GetString(manifest));
            string package = Path.Combine(job, "package.tmp");
            try {
                using (var file = new FileStream(package, FileMode.CreateNew, FileAccess.Write, FileShare.None)) {
                    Download("releases/download/v" + version + "/Eyeotcco-" + version + "-x64.msi", file, release.Size);
                    file.Flush(true);
                }
                using (var file = File.OpenRead(package)) release.Verify(file);
                RequireRegisteredRoot(root);
                File.Move(package, Path.Combine(job, "package.msi"));
                DurableText(Path.Combine(job, "prepared.txt"), "Eyeotcco/Prepared/1\n" + Channel.ProductCode + "\n" +
                    root + "\n" + version + "\n" + preparation + "\n" + DateTime.UtcNow.Ticks.ToString(CultureInfo.InvariantCulture) + "\n");
                JobStatus(job, "Prepared " + version);
                return preparation;
            } catch { JobStatus(job, "Preparation cancelled or failed."); throw; }
            finally { if (File.Exists(package)) File.Delete(package); }
        }
        public void Apply(string version, int parentPid, string preparation) {
            RequireRegisteredRoot(root);
            var prepared = new Prepared(root, version, preparation);
            using (prepared.OpenVerified()) {}
            long parentStart = AcceptedParentStart(root, parentPid);
            string worker = Path.Combine(prepared.Directory, "Eyeotcco.Update.exe");
            File.Copy(Assembly.GetExecutingAssembly().Location, worker, false);
            if (!SameFile(worker, Assembly.GetExecutingAssembly().Location)) throw new IOException("Staged updater verification failed.");
            // Written once, immediately before launch. It cannot become a pending install on a later exit.
            DurableText(Path.Combine(prepared.Directory, "accepted.txt"), "Eyeotcco/Accepted/1\n" + root + "\n" + version + "\n" +
                preparation + "\n" + parentPid.ToString(CultureInfo.InvariantCulture) + "\n" + parentStart.ToString(CultureInfo.InvariantCulture) +
                "\n" + DateTime.UtcNow.Ticks.ToString(CultureInfo.InvariantCulture) + "\n");
            JobStatus(prepared.Directory, "Confirmation accepted for " + version);
            // A staged WinExe started through the shell does not retain the bootstrap's redirected pipes.
            using (var child = Process.Start(new ProcessStartInfo(worker, "--worker-confirmed " + Quote(root) + " " +
                version + " " + parentPid.ToString(CultureInfo.InvariantCulture) + " " + preparation) {
                UseShellExecute = true, WorkingDirectory = prepared.Directory
            })) {
                if (child == null) throw new IOException("Could not start the confirmed updater.");
                string ready = Path.Combine(prepared.Directory, "worker-ready.txt");
                var timeout = Stopwatch.StartNew();
                while (!File.Exists(ready) && !child.HasExited && timeout.ElapsedMilliseconds < 5000) Thread.Sleep(25);
                if (!File.Exists(ready) || File.ReadAllText(ready) != preparation + "\n" + parentStart.ToString(CultureInfo.InvariantCulture))
                    throw new IOException("The confirmed updater did not become ready. The editor will stay open.");
            }
        }
        public void Worker(string requestedRoot, string version, int parentPid, string preparation) {
            string targetRoot = RootPath(requestedRoot), job = Job(version, preparation);
            if (!SamePath(Assembly.GetExecutingAssembly().Location, Path.Combine(job, "Eyeotcco.Update.exe")))
                throw new IOException("Confirmed updates must run from their own preparation folder.");
            using (var mutex = new Mutex(false, @"Local\Eyeotcco.StableUpdate")) {
                if (!Take(mutex)) throw new IOException("Another Eyeotcco update is already active.");
                try {
                    using (var operation = new RealConfirmedInstall(targetRoot, version, parentPid, preparation))
                        InstallConfirmed(operation);
                } finally { mutex.ReleaseMutex(); }
            }
        }
    }
    sealed class RealConfirmedInstall : IConfirmedInstall, IDisposable {
        readonly string root, version, job;
        readonly int parentPid;
        readonly long parentStart;
        readonly DateTime expires;
        readonly Prepared prepared;
        readonly Process acceptedParent;
        FileStream package;
        internal RealConfirmedInstall(string root, string version, int parentPid, string preparation) {
            this.root = root; this.version = version; this.parentPid = parentPid;
            prepared = new Prepared(root, version, preparation); job = prepared.Directory;
            string accepted = Path.Combine(job, "accepted.txt"); NoLinks(accepted);
            string[] meta = File.ReadAllLines(accepted);
            if (meta.Length != 7 || meta[0] != "Eyeotcco/Accepted/1" || !SamePath(meta[1], root) ||
                meta[2] != version || meta[3] != preparation || Number(meta[4]) != parentPid)
                throw new InvalidDataException("No matching update confirmation.");
            parentStart = Number(meta[5]);
            DateTime acceptedAt = new DateTime(Number(meta[6]), DateTimeKind.Utc);
            if (acceptedAt > DateTime.UtcNow.AddSeconds(5)) throw new InvalidDataException("Invalid confirmation time.");
            expires = acceptedAt.AddMilliseconds(ParentWaitMilliseconds);
            if (RemainingMilliseconds <= 0) throw new IOException("The update confirmation expired.");
            acceptedParent = Process.GetProcessById(parentPid);
            // Retain the process handle before STARTED is emitted. Its exit code remains
            // available even if the acknowledged editor exits before verification finishes.
            IntPtr retained = acceptedParent.Handle;
            if (acceptedParent.HasExited || acceptedParent.StartTime.ToUniversalTime().Ticks != parentStart ||
                !SameImage(ProcessImage(parentPid), Path.Combine(root, "Eyeotcco.exe")))
                throw new IOException("The accepted editor process changed before the updater was ready.");
            DurableText(Path.Combine(job, "consumed.txt"), DateTime.UtcNow.ToString("o"));
            DurableText(Path.Combine(job, "worker-ready.tmp"), preparation + "\n" + parentStart.ToString(CultureInfo.InvariantCulture));
            File.Move(Path.Combine(job, "worker-ready.tmp"), Path.Combine(job, "worker-ready.txt"));
        }
        public int RemainingMilliseconds { get { return (int)Math.Max(0, Math.Min(ParentWaitMilliseconds, (expires - DateTime.UtcNow).TotalMilliseconds)); } }
        public void VerifyPrepared() {
            if (package == null) package = prepared.OpenVerified(); else prepared.Release.Verify(package);
        }
        public void RequireRegistered() { RequireRegisteredRoot(root); }
        public bool WaitForAcceptedParent(int milliseconds) {
            JobStatus(job, "Waiting briefly for the accepted editor to close.");
            return acceptedParent.WaitForExit(Math.Min(ParentWaitMilliseconds, milliseconds));
        }
        public int AcceptedExitCode { get { return acceptedParent.ExitCode; } }
        public EditorUse TargetState() {
            EditorUse editor = EditorState(root);
            if (editor != EditorUse.Idle) return editor;
            editor = QueryTargetUse(Path.Combine(root, "Eyeotcco.exe"));
            if (editor != EditorUse.Idle) return editor;
            string updater = Path.Combine(root, "Eyeotcco.Update.exe");
            if (QueryTargetUse(updater) != EditorUse.Idle) return EditorUse.UpdaterLocked;
            try { using (File.Open(Path.Combine(root, "app", "Eyeotcco.jar"), FileMode.Open, FileAccess.Read, FileShare.None)) {} }
            catch (IOException) { return EditorUse.Locked; }
            catch (UnauthorizedAccessException) { return EditorUse.Unavailable; }
            return EditorUse.Idle;
        }
        public void InstallAndRestart() {
            string log = Path.Combine(job, "last-install.log");
            JobStatus(job, "Installing " + version);
            var start = new ProcessStartInfo(Path.Combine(Environment.SystemDirectory, "msiexec.exe"),
                "/i " + Quote(package.Name) + " /passive /norestart /L*v " + Quote(log) +
                " MSIRESTARTMANAGERCONTROL=DisableShutdown MSIDISABLERMRESTART=1") { UseShellExecute = false };
            using (var install = Process.Start(start)) {
                if (install == null) throw new IOException("Windows Installer did not start.");
                install.WaitForExit();
                if (install.ExitCode != 0 && install.ExitCode != 3010)
                    throw new IOException("MSI " + install.ExitCode + ". See " + log);
            }
            JobStatus(job, "Updated " + version); WriteStatus("last-status.txt", "Updated " + version);
            Process.Start(new ProcessStartInfo(Path.Combine(root, "Eyeotcco.exe")) { UseShellExecute = false, WorkingDirectory = root });
        }
        public void Dispose() { if (package != null) package.Dispose(); acceptedParent.Dispose(); }
    }
    static void WorkerFailure(string root, string message) {
        string text;
        switch (DisplayLanguage(root)) {
            case "ko": text = "업데이트를 완료하지 못했습니다. 나중에 종료해도 자동 설치되지 않습니다.\n\n"; break;
            case "ja": text = "更新を完了できませんでした。後で終了しても自動インストールされません。\n\n"; break;
            default: text = "The update could not finish. Closing the editor later will not install it.\n\n"; break;
        }
        MessageBox.Show(text + message, "Eyeotcco Update", MessageBoxButtons.OK, MessageBoxIcon.Warning);
    }
    [STAThread]
    static int Main(string[] args) {
        if (args.Length == 1 && args[0] == "--default-apps") { OpenDefaultApps(); return 0; }
        try {
            if (args.Length == 3 && args[0] == "--preserve-soundpack") { PreserveSoundpack(args[1], args[2]); return 0; }
            if (args.Length == 3 && args[0] == "--verify") {
                var release = new Release(File.ReadAllBytes(args[1]));
                using (var file = File.OpenRead(args[2])) release.Verify(file);
                return 0;
            }
            return Dispatch(args, new RealOperations(), Console.Out);
        } catch (Exception ex) {
            if (args.Length > 0 && (args[0] == "--verify" || args[0] == "--preserve-soundpack")) return 1;
            try { Console.Error.WriteLine(ex.Message); Console.Error.Flush(); } catch (IOException) {}
            if (args.Length == 5 && args[0] == "--worker-confirmed") {
                WriteStatus("last-status.txt", DateTime.UtcNow.ToString("o") + " " + ex.Message);
                WorkerFailure(args[1], ex.Message);
            }
            return 1;
        }
    }
    static bool Take(Mutex gate) { try { return gate.WaitOne(0); } catch (AbandonedMutexException) { return true; } }
    static bool SameFile(string a, string b) {
        using (var sha = SHA256.Create()) using (var x = File.OpenRead(a)) using (var y = File.OpenRead(b))
            return x.Length == y.Length && Convert.ToBase64String(sha.ComputeHash(x)) == Convert.ToBase64String(sha.ComputeHash(y));
    }
}
