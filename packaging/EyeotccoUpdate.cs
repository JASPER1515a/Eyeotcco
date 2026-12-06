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
            if(Size<1 || Size>512L*1024*1024) throw new InvalidDataException("Release size");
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
    enum EditorUse { Idle, Running, Locked, Unavailable, UpdaterLocked }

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

    static void WaitForEditor(string root, string version) {
        string installedUpdater = Path.Combine(root, "Eyeotcco.Update.exe");
        EditorUse previous = EditorUse.Idle;
        var uncertain = new Stopwatch();
        for (;;) {
            EditorUse state = EditorState(root);
            // A second bootstrap or another program may still hold the installed updater.
            // MSI can also replace a read-only target using its directory permissions, so
            // only a confirmed lock on this file should delay installation.
            if (state == EditorUse.Idle && File.Exists(installedUpdater) && QueryTargetUse(installedUpdater) == EditorUse.Locked)
                state = EditorUse.UpdaterLocked;
            if (state == EditorUse.Idle) return;
            if (state == EditorUse.Running) uncertain.Reset();
            else if (!uncertain.IsRunning) uncertain.Start();
            if (state != previous) {
                string reason = state == EditorUse.Running ? "Save your scores and close all Eyeotcco windows."
                    : state == EditorUse.Locked ? "Windows reports that files in this installation are still in use."
                    : state == EditorUse.UpdaterLocked ? "Windows reports that the installed Eyeotcco.Update.exe is still in use."
                    : "Windows could not determine whether this installation is in use.";
                WriteStatus("progress.txt", "Waiting to install " + version + ". " + reason);
                previous = state;
            }
            if (uncertain.Elapsed >= TimeSpan.FromMinutes(2)) {
                if (state == EditorUse.UpdaterLocked)
                    throw new IOException("Update " + version + " is downloaded. Windows still reports that Eyeotcco.Update.exe is in use. Let other installations finish, then reopen Eyeotcco to retry.");
                throw new IOException("Update " + version + " is downloaded. Windows could not confirm the editor was closed. Close Eyeotcco in all Windows sessions and reopen the installed editor to retry.");
            }
            Thread.Sleep(state == EditorUse.Running ? 1500 : 5000);
        }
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

    [STAThread]
    static int Main(string[] args) {
        if (args.Length == 1 && args[0] == "--default-apps") {
            OpenDefaultApps();
            return 0;
        }
        try {
            if (args.Length == 3 && args[0] == "--preserve-soundpack") {
                PreserveSoundpack(args[1], args[2]);
                return 0;
            }
            if(args.Length==3 && args[0]=="--verify") {
                var r=new Release(File.ReadAllBytes(args[1]));
                using(var f=File.OpenRead(args[2])) r.Verify(f);
                return 0;
            }
            if (MsiQueryProductState(Channel.ProductCode) != 5) {
                WriteStatus("progress.txt", "Skipped " + Channel.Version + ". This version is not registered as installed in this Windows account. Open the Start menu copy or install the latest MSI.");
                return 0;
            }
            Directory.CreateDirectory(State);
            string executable=Assembly.GetExecutingAssembly().Location;
            if(args.Length==0) {
                string worker=Path.Combine(State,"update-"+Channel.Version+".exe");
                using(var gate=new Mutex(false,@"Local\Eyeotcco.Stage."+Channel.ProductCode)) {
                    if(!Take(gate))return 0;
                    try {
                        if(!File.Exists(worker) || !SameFile(executable,worker)) {
                            string temp=worker+"."+Guid.NewGuid().ToString("N");
                            File.Copy(executable,temp);
                            try {if(File.Exists(worker)) File.Replace(temp,worker,null); else File.Move(temp,worker);}
                            finally {if(File.Exists(temp)) File.Delete(temp);}
                        }
                        Process.Start(new ProcessStartInfo(worker,"--worker \""+Path.GetDirectoryName(executable)+"\""){UseShellExecute=false});
                    } finally {gate.ReleaseMutex();}
                }
                return 0;
            }
            if(args.Length!=2 || args[0]!="--worker")return 1;
            using(var mutex=new Mutex(false,@"Local\Eyeotcco.StableUpdate")) {
                if(!Take(mutex))return 0;
                try {Run(args[1]);} finally {mutex.ReleaseMutex();}
            }
            return 0;
        } catch(Exception ex) {
            if(args.Length>0 && (args[0]=="--verify" || args[0]=="--preserve-soundpack"))return 1;
            string error = DateTime.UtcNow.ToString("o") + " " + ex.Message;
            WriteStatus("last-status.txt", error);
            WriteStatus("progress.txt", error);
            return 1;
        }
    }
    static bool Take(Mutex gate) {try{return gate.WaitOne(0);}catch(AbandonedMutexException){return true;}}
    static bool SameFile(string a,string b) {
        using(var sha=SHA256.Create()) using(var x=File.OpenRead(a)) using(var y=File.OpenRead(b))
            return x.Length==y.Length && Convert.ToBase64String(sha.ComputeHash(x))==Convert.ToBase64String(sha.ComputeHash(y));
    }
    static void Run(string root) {
        ServicePointManager.SecurityProtocol=SecurityProtocolType.Tls12;
        Release release;
        WriteStatus("progress.txt", "Checking for updates from " + Channel.Version);
        using(var manifest=new MemoryStream()) {Download("releases/latest/download/latest.txt",manifest,8192);release=new Release(manifest.ToArray());}
        if(release.Number<=Version.Parse(Channel.Version)) {
            WriteStatus("progress.txt", "Up to date " + Channel.Version);
            return;
        }
        string version=release.Number.ToString();
        string target=Path.Combine(State,"Eyeotcco-"+version+"-"+release.Hash.Substring(0,12)+".msi");
        if(File.Exists(target)) {
            try {using(var f=File.OpenRead(target))release.Verify(f);}
            catch(InvalidDataException) {File.Delete(target);}
        }
        if(!File.Exists(target)) {
            WriteStatus("progress.txt", "Downloading " + version);
            string temp=target+"."+Guid.NewGuid().ToString("N")+".tmp";
            try {
                using(var file=File.Create(temp))Download("releases/download/v"+version+"/Eyeotcco-"+version+"-x64.msi",file,release.Size);
                using(var file=File.OpenRead(temp))release.Verify(file);
                File.Move(temp,target);
            } finally {if(File.Exists(temp))File.Delete(temp);}
        }
        WaitForEditor(root, version);
        if (MsiQueryProductState(Channel.ProductCode) != 5) {
            WriteStatus("progress.txt", "Skipped " + Channel.Version + ". The installed version changed while the update was waiting.");
            return;
        }
        using(var guard=File.OpenRead(target)) {
            release.Verify(guard);
            string log = Path.Combine(State, "last-install.log");
            var start=new ProcessStartInfo(Path.Combine(Environment.SystemDirectory,"msiexec.exe"),
                "/i \""+target+"\" /passive /norestart /L*v \""+log+"\" MSIRESTARTMANAGERCONTROL=DisableShutdown MSIDISABLERMRESTART=1"){UseShellExecute=false};
            WriteStatus("progress.txt", "Installing " + version);
            using(var install=Process.Start(start)) {install.WaitForExit();if(install.ExitCode!=0 && install.ExitCode!=3010) throw new IOException("MSI "+install.ExitCode+". See last-install.log in the Updates folder.");}
        }
        WriteStatus("last-status.txt", "Updated " + version);
        WriteStatus("progress.txt", "Updated " + version);
    }
}
