#include <libgen.h>
#include <limits.h>
#include <mach-o/dyld.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

/* Finder invokes this Mach-O entry point. Its ad hoc signature survives normal
 * ZIP extraction because it is embedded in the executable. */
int main(int argc, char **argv) {
    char executable[PATH_MAX];
    char resolved[PATH_MAX];
    uint32_t capacity = sizeof(executable);
    if (_NSGetExecutablePath(executable, &capacity) != 0 || !realpath(executable, resolved)) {
        fputs("Cannot locate the Eyeotcco app bundle.\n", stderr);
        return 1;
    }
    char *script = NULL;
    if (asprintf(&script, "%s/../Resources/Eyeotcco-launch.sh", dirname(resolved)) < 0) {
        return 1;
    }
    char **args = calloc((size_t)argc + 2, sizeof(*args));
    if (args == NULL) {
        return 1;
    }
    args[0] = "/bin/sh";
    args[1] = script;
    memcpy(args + 2, argv + 1, (size_t)argc * sizeof(*args));
    execv(args[0], args);
    perror("Cannot start Eyeotcco");
    return 1;
}
