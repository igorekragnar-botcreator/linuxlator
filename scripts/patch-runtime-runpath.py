"""Replace a Termux RPATH/RUNPATH with $ORIGIN in bundled ARM64 ELF files."""
import shutil
import struct
import sys
from pathlib import Path

OLD = b"/data/data/com.termux/files/usr/lib"
NEW = b"$ORIGIN"


def patch(path: Path) -> bool:
    data = bytearray(path.read_bytes())
    if data[:4] != b"\x7fELF" or data[4] != 2 or data[5] != 1:
        print(f"skip (not ELF64 LE): {path}")
        return False
    phoff = struct.unpack_from("<Q", data, 32)[0]
    phentsize = struct.unpack_from("<H", data, 54)[0]
    phnum = struct.unpack_from("<H", data, 56)[0]
    loads, dynamic = [], None
    for i in range(phnum):
        o = phoff + i * phentsize
        typ = struct.unpack_from("<I", data, o)[0]
        off, va, _pa, fs, _ms, _al = struct.unpack_from("<QQQQQQ", data, o + 8)
        if typ == 1:
            loads.append((off, va, fs))
        elif typ == 2:
            dynamic = (off, fs)
    if dynamic is None:
        print(f"skip (no dynamic): {path}")
        return False

    def vaddr_to_off(vaddr: int):
        for off, va, size in loads:
            if va <= vaddr < va + size:
                return off + (vaddr - va)
        return None

    o, size = dynamic
    strtab = strsz = None
    entries = []
    for i in range(size // 16):
        tag, val = struct.unpack_from("<qQ", data, o + i * 16)
        if tag == 0:
            break
        if tag in (5, 10, 15, 29):
            entries.append((tag, val))
    for tag, val in entries:
        if tag == 5:
            strtab = val
        elif tag == 10:
            strsz = val
    if strtab is None or strsz is None:
        print(f"skip (no dynstr): {path}")
        return False
    str_off = vaddr_to_off(strtab)
    changed = False
    for tag, val in entries:
        if tag not in (15, 29):
            continue
        start = str_off + val
        end = data.find(b"\0", start)
        if end < 0 or end - start > strsz:
            continue
        current = bytes(data[start:end])
        if current != OLD:
            print(f"{path.name}: {current!r} (untouched)")
            continue
        data[start:start + len(OLD)] = NEW + b"\0" * (len(OLD) - len(NEW))
        print(f"{path.name}: RUNPATH -> {NEW.decode()}")
        changed = True
    if changed:
        path.write_bytes(data)
    return changed


if __name__ == "__main__":
    src = Path(sys.argv[1])
    dst = Path(sys.argv[2])
    dst.mkdir(parents=True, exist_ok=True)
    for name in ("proot", "loader", "loader32", "libtalloc.so.2", "libandroid-shmem.so"):
        s = src / name
        if not s.exists():
            continue
        d = dst / name
        shutil.copy2(s, d)
        patch(d)
