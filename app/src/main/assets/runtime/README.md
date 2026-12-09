# Bundled proot runtime (arm64-v8a)

Files come from Termux `proot` 5.1.107.104 and its dependencies:

- `proot` - PTrace-based chroot, GPL-2.0-or-later;
- `loader`, `loader32` - proot loaders;
- `libtalloc.so.2`, `libandroid-shmem.so` - linked libraries.

The Termux build hard-codes `DT_RUNPATH`/`DT_RPATH` to
`/data/data/com.termux/files/usr/lib`, which does not exist in this app.
Android's linker does not reliably honour `LD_LIBRARY_PATH` for app data,
so `proot` and both libraries were patched with:

```text
RUNPATH: /data/data/com.termux/files/usr/lib -> $ORIGIN
```

`$ORIGIN` resolves to `files/runtime/arm64-v8a`, where all files are
extracted together. Re-apply the patch if the binaries are updated:

```text
python scripts/patch-runtime-runpath.py <assets/runtime/arm64-v8a> <out>
```

Keep this directory byte-exact (`.gitattributes` marks it binary).
