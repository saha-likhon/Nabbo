# Native bundle overrides (ARM ABIs)

These files replace the matching native libraries from the
youtubedl-android 0.18.1 AARs for the shipped ARM ABIs
(`packaging.jniLibs.pickFirsts` in `app/build.gradle.kts`).

## FFmpeg: core-only bundle

`libffmpeg.so`, `libffprobe.so`, `libffmpeg.zip.so` come from the
youtubedl-android ffmpeg 0.14.0 AAR native bundle (FFmpeg 5.1,
GPL-3.0). Its zip contains only the core libraries
(libavcodec/libavformat/libavfilter/libavutil/libswscale/libswresample/
libavdevice/libpostproc) with libx264, libvpx, libaom, libdav1d,
libmp3lame, libopus, libwebp, freetype/fribidi and mbedtls linked in
statically. The 0.18.1 AAR instead ships a full Termux FFmpeg bundle
(~34 MiB in the arm64 APK) with dozens of external encoder/filter
libraries Nabbo never calls.

Trade-off, stated plainly: no libx265/SVT-AV1/rav1e encoders, no
libass subtitle burn-in, no samplerate/soxr/rubberband/vidstab/vmaf
filters, no SRT/SSH/ZMQ protocols. Merge/remux, audio extraction and
conversion (mp3/aac/m4a/opus/vorbis/flac/wav), thumbnail conversion and
embedding, metadata, subtitle embedding, HLS/DASH, VP9/AV1 decoding and
x264 clip re-encoding are covered by the core bundle. Fetching is
unaffected: FFmpeg is not initialised on the fetching path.

## Python: pruned bundle

`libpython.zip.so` is the 0.18.1 library bundle with two removals:
`usr/lib/quickjs/libquickjs.a` (a static archive; the runtime uses the
separate `libqjs.so`) and CPython's `_test*` extension modules.
Python 3.12, QuickJS and yt-dlp are otherwise unchanged.

## aria2c: launcher only, pack downloads on demand

`libaria2c.so` here is NOT aria2c. It is a ~6 KB launcher compiled from
`app/src/main/cpp/aria2c-wrapper.c` (NDK clang, API 26, 16 KB page size).
The real aria2c 1.37.0 binary plus its libraries (~5 MB) download once in
the background from Nabbo's GitHub release (`aria2c-pack-v1` tag),
SHA-256-pinned in `engine/Aria2Pack.kt`, extracted to
`noBackupFilesDir/youtubedl-android/packages/aria2c/`. Android 10+
(targetSdk 29+) forbids execve() from the writable app data dir (SELinux
W^X); the launcher in nativeLibraryDir bridges yt-dlp's
--external-downloader call to `/system/bin/linker64 <pack>/aria2c-bin`,
the same mechanism the official Termux Play build uses. Pack source:
io.github.junkfood02.youtubedl-android:aria2c 0.18.1 (Maven Central,
AAR SHA-256 1dc1fff42d18b42ba9a60a5688530d7f14dda8bf9450178b18ccd84a1bff4311),
repacked as aria2c-bin + usr/lib/*. aria2 is GPL-2.0-or-later.
Rebuild launcher: $NDK/aarch64-linux-android26-clang -O2 -s
-Wl,-z,max-page-size=16384 -o libaria2c.so aria2c-wrapper.c (armv7a likewise).
