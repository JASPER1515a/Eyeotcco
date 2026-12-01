// Atomic same-volume swap on APFS/HFS+. A failed swap leaves the old app in place.
ObjC.import("Foundation");
ObjC.bindFunction("renamex_np", ["int", ["char *", "char *", "unsigned int"]]);
function run(argv) {
    if (argv.length !== 2 || $.renamex_np(argv[0], argv[1], 2) !== 0) {
        throw Error("macOS could not exchange the two app bundles");
    }
}
