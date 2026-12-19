using System;
using System.Collections.Generic;
using System.IO;

// This metadata is compiled only into the offline fixture, never into the packaged updater.
internal static partial class Channel {
    internal const string Version = "1.5.99";
    internal const string ProductCode = "{EF777E30-A495-4CDF-AD54-1FF510A6211B}";
}

internal static class WindowsUpdateProtocolFixture {
    const string Id = "0123456789abcdef0123456789abcdef";
    static int checks;
    static void Check(bool condition, string message) { checks++; if (!condition) throw new Exception(message); }
    static void Reject(Action action, string message) {
        try { action(); } catch (Exception) { checks++; return; }
        throw new Exception(message);
    }
    sealed class Operations : EyeotccoUpdate.IOperations {
        internal bool Registered = true;
        internal string Offered = "1.6.2";
        internal int SupportCalls, CheckCalls, PrepareCalls, ApplyCalls, WorkerCalls;
        internal string Version, Preparation, Root;
        internal int Parent;
        public bool Supported() { SupportCalls++; return Registered; }
        public string LatestVersion() { CheckCalls++; return Offered; }
        public string Prepare(string version) { PrepareCalls++; Version = version; return Id; }
        public void Apply(string version, int parent, string preparation) { ApplyCalls++; Version = version; Parent = parent; Preparation = preparation; }
        public void Worker(string root, string version, int parent, string preparation) { WorkerCalls++; Root = root; Version = version; Parent = parent; Preparation = preparation; }
        internal bool NoInstallWork { get { return PrepareCalls == 0 && ApplyCalls == 0 && WorkerCalls == 0; } }
    }
    sealed class Install : EyeotccoUpdate.IConfirmedInstall {
        internal int Remaining = 30000, WaitCalls, WaitLimit, VerifyCalls, RegisteredCalls, Installs;
        internal bool Exited = true, BadVerification, RegistrationChanged;
        internal int Exit = EyeotccoUpdate.AcceptedEditorExitCode;
        internal EyeotccoUpdate.EditorUse State = EyeotccoUpdate.EditorUse.Idle;
        internal readonly List<string> Steps = new List<string>();
        public int RemainingMilliseconds { get { return Remaining; } }
        public int AcceptedExitCode { get { return Exit; } }
        public void VerifyPrepared() { VerifyCalls++; Steps.Add("verify"); if (BadVerification) throw new InvalidDataException("package rejected"); }
        public void RequireRegistered() { RegisteredCalls++; Steps.Add("registration"); if (RegistrationChanged && RegisteredCalls > 1) throw new IOException("registration changed"); }
        public bool WaitForAcceptedParent(int timeout) { WaitCalls++; WaitLimit = timeout; Steps.Add("accepted parent"); return Exited; }
        public EyeotccoUpdate.EditorUse TargetState() { Steps.Add("target state"); return State; }
        public void InstallAndRestart() { Installs++; Steps.Add("install and restart"); }
    }
    static string Dispatch(Operations operations, params string[] args) {
        var output = new StringWriter(); int code = EyeotccoUpdate.Dispatch(args, operations, output);
        Check(code == 0, "protocol exit code"); return output.ToString().TrimEnd('\r', '\n');
    }
    static void ProtocolChecks() {
        var operations = new Operations();
        Check(Dispatch(operations) == "" && operations.SupportCalls == 0 && operations.NoInstallWork, "no arguments must be a no-op");
        foreach (string[] args in new[] { new[] {"--worker", "C:\\old"}, new[] {"--cancel"}, new[] {"--apply"}, new[] {"--worker-confirmed"} }) {
            operations = new Operations(); var output = new StringWriter();
            Check(EyeotccoUpdate.Dispatch(args, operations, output) != 0 && operations.SupportCalls == 0 && operations.NoInstallWork, "legacy/invalid invocation must not update");
        }
        operations = new Operations { Registered = false };
        Check(Dispatch(operations, "--check") == "EYEOTCCO_UPDATE_V1\tUNSUPPORTED" && operations.CheckCalls == 0 && operations.NoInstallWork, "portable check must not download");
        operations = new Operations { Offered = null };
        Check(Dispatch(operations, "--check") == "EYEOTCCO_UPDATE_V1\tCURRENT" && operations.CheckCalls == 1 && operations.NoInstallWork, "current check is read-only");
        operations = new Operations();
        Check(Dispatch(operations, "--check") == "EYEOTCCO_UPDATE_V1\tAVAILABLE\t1.6.2" && operations.NoInstallWork, "available check must not prepare or install");
        // Cancel is represented by making no prepare/apply request after the offer.
        Check(operations.PrepareCalls == 0 && operations.ApplyCalls == 0, "cancelled offer must have no install work");
        operations = new Operations();
        Check(Dispatch(operations, "--prepare", "1.6.2") == "EYEOTCCO_UPDATE_V1\tPREPARED\t1.6.2\t" + Id, "prepare response");
        Check(operations.PrepareCalls == 1 && operations.ApplyCalls == 0 && operations.WorkerCalls == 0, "preparation must not start installation");
        operations = new Operations();
        Check(Dispatch(operations, "--apply", "1.6.2", "123", Id) == "EYEOTCCO_UPDATE_V1\tSTARTED\t1.6.2", "apply response");
        Check(operations.ApplyCalls == 1 && operations.Parent == 123 && operations.Preparation == Id && operations.Version == "1.6.2", "apply must bind exact request");
        operations = new Operations();
        Check(Dispatch(operations, "--worker-confirmed", "C:\\Eyeotcco", "1.6.2", "123", Id) == "" && operations.WorkerCalls == 1, "only explicit confirmed worker dispatches");
        foreach (string[] args in new[] {
            new[] {"--prepare", "1.6.2.0"}, new[] {"--prepare", "1.06.2"},
            new[] {"--apply", "1.6.2", "0", Id}, new[] {"--apply", "1.6.2", "123", "../old"}
        }) {
            operations = new Operations(); var invalid = operations;
            Reject(() => EyeotccoUpdate.Dispatch(args, invalid, new StringWriter()), "invalid request accepted");
            Check(operations.NoInstallWork, "invalid inputs must not create install work");
        }
    }
    static void ConfirmedChecks() {
        var install = new Install(); EyeotccoUpdate.InstallConfirmed(install);
        Check(install.Installs == 1 && install.WaitCalls == 1 && install.WaitLimit == 30000 && install.VerifyCalls == 2, "confirmed install requires bounded wait and re-verification");
        Check(String.Join(",", install.Steps) == "verify,registration,accepted parent,target state,registration,verify,install and restart", "confirmed order");
        foreach (int exitCode in new[] { 0, 1, -1, 72, 74 }) {
            install = new Install { Exit = exitCode }; var ordinary = install;
            Reject(() => EyeotccoUpdate.InstallConfirmed(ordinary), "ordinary/crash exit installed");
            Check(install.Installs == 0 && install.WaitCalls == 1, "exit 73 acknowledgement required");
        }
        foreach (EyeotccoUpdate.EditorUse state in new[] { EyeotccoUpdate.EditorUse.Running, EyeotccoUpdate.EditorUse.Locked, EyeotccoUpdate.EditorUse.Unavailable, EyeotccoUpdate.EditorUse.UpdaterLocked }) {
            install = new Install { State = state }; var busy = install;
            Reject(() => EyeotccoUpdate.InstallConfirmed(busy), "busy/uncertain target installed");
            Check(install.Installs == 0 && install.WaitCalls == 1, "busy state must abort without waiting until later");
        }
        install = new Install { Exited = false }; var timeout = install;
        Reject(() => EyeotccoUpdate.InstallConfirmed(timeout), "wait timeout accepted");
        Check(install.Installs == 0 && install.WaitCalls == 1 && install.WaitLimit <= 30000, "timeout never retries");
        install = new Install { Remaining = 0 }; var stale = install;
        Reject(() => EyeotccoUpdate.InstallConfirmed(stale), "expired consent accepted");
        Check(install.Installs == 0 && install.WaitCalls == 0, "expired consent never waits for an ordinary exit");
        install = new Install { Remaining = 950 }; EyeotccoUpdate.InstallConfirmed(install);
        Check(install.WaitLimit == 950, "use remaining confirmation window");
        install = new Install { Remaining = 120000 }; EyeotccoUpdate.InstallConfirmed(install);
        Check(install.WaitLimit == 30000, "wait capped at 30 seconds");
        install = new Install { BadVerification = true }; var bad = install;
        Reject(() => EyeotccoUpdate.InstallConfirmed(bad), "unverified package installed");
        Check(install.Installs == 0 && install.WaitCalls == 0, "verification precedes waiting");
        install = new Install { RegistrationChanged = true }; var changed = install;
        Reject(() => EyeotccoUpdate.InstallConfirmed(changed), "changed installation accepted");
        Check(install.Installs == 0, "registration rechecked immediately before installation");
    }
    static int Main(string[] args) {
        try {
            ProtocolChecks(); ConfirmedChecks();
            // Git may check the signed LF feed out as CRLF; recreate its published bytes.
            byte[] manifest = System.Text.Encoding.UTF8.GetBytes(File.ReadAllText(args[0]).Replace("\r\n", "\n"));
            var release = new EyeotccoUpdate.Release(manifest);
            EyeotccoUpdate.RequireOfferedRelease(release, "1.6.0"); checks++;
            Reject(() => EyeotccoUpdate.RequireOfferedRelease(release, "1.6.2"), "changed release may not substitute an unoffered version");
            byte[] changed = (byte[])manifest.Clone(); changed[0] ^= 1;
            Reject(() => new EyeotccoUpdate.Release(changed), "malformed manifest accepted");
            Console.WriteLine("PASS " + checks + " Windows update protocol checks; no network, MSI execution or verification bypass");
            return 0;
        } catch (Exception error) { Console.Error.WriteLine(error); return 1; }
    }
}
