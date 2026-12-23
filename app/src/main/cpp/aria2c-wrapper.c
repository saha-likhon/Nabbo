/* Nabbo aria2c launcher (ships in the APK as libaria2c.so, a few KB).
 *
 * The real aria2c binary is NOT in the APK: Nabbo downloads the ~5 MB
 * aria2c pack once in the background (SHA-256 pinned in the app) and
 * extracts it under noBackupFilesDir/youtubedl-android/packages/aria2c/.
 * Android 10+ (targetSdk 29+) forbids execve() of files in the writable
 * app data directory (SELinux W^X), but executing the system dynamic
 * linker with the ELF as its argument is allowed -- the same mechanism
 * the official Termux Play build uses. This launcher, extracted by the
 * installer into nativeLibraryDir where exec is allowed, bridges yt-dlp's
 * --external-downloader call to that linker invocation.
 *
 * Real binary lookup, first hit wins:
 *   1. --nabbo-aria2c-bin=<path> as first argument (stripped, not forwarded)
 *   2. $NABBO_ARIA2C_BIN
 *   3. $HOME/../../aria2c/aria2c-bin  (youtubedl-android sets
 *      HOME=<noBackupFilesDir>/youtubedl-android/packages/python/usr)
 * Exit 127 with a message when the pack is absent, so yt-dlp fails fast
 * and Nabbo retries the download without aria2.
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <sys/stat.h>

static int is_file(const char *p) {
    struct stat st;
    return p && stat(p, &st) == 0 && S_ISREG(st.st_mode);
}

int main(int argc, char **argv) {
    const char *bin = NULL;
    int argi = 1;
    static char home_path[4096];

    if (argc > 1 && strncmp(argv[1], "--nabbo-aria2c-bin=", 19) == 0) {
        bin = argv[1] + 19;
        argi = 2;
    }
    if (!is_file(bin)) bin = getenv("NABBO_ARIA2C_BIN");
    if (!is_file(bin)) {
        const char *home = getenv("HOME");
        if (home && snprintf(home_path, sizeof(home_path),
                             "%s/../../aria2c/aria2c-bin", home) < (int)sizeof(home_path)) {
            bin = home_path;
        }
    }
    if (!is_file(bin)) {
        fprintf(stderr, "nabbo-aria2c: aria2c pack not installed yet\n");
        return 127;
    }

#if defined(__LP64__)
    const char *linker = "/system/bin/linker64";
#else
    const char *linker = "/system/bin/linker";
#endif
    char **nargv = malloc(sizeof(char *) * (argc - argi + 3));
    if (!nargv) return 127;
    nargv[0] = (char *)linker;
    nargv[1] = (char *)bin;
    int n = 2;
    for (int i = argi; i < argc; i++) nargv[n++] = argv[i];
    nargv[n] = NULL;
    execv(linker, nargv);
    fprintf(stderr, "nabbo-aria2c: cannot exec %s\n", linker);
    return 127;
}
