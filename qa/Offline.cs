using System;
using System.IO;
internal class Offline {
    static int Main(string[] args) {
        if (args.Length != 2 || File.Exists(args[1])) return 2;
        if (!InstallMedia.Rebuild(args[0], args[1])) throw new InvalidDataException("Rebuild hash mismatch.");
        return 0;
    }
}
