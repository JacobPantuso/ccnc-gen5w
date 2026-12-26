#!/usr/bin/env python3
"""
Renames one DT_NEEDED entry of an ELF shared library in place, for a new name no longer than the old one:

    python3 -I jni/needed.py libvosk.so liblog.so libvc.so

build.sh uses it to point Vosk's libvosk.so at libvc.so (vc.c) instead of liblog.so: Android 4.4's linker only looks
up a library's symbols in its own DT_NEEDED list, so that is the one place the missing C library functions can go.
"""
import struct
import sys


def main(path, old, new):
    if len(new) > len(old):
        sys.exit("the new name must not be longer than the old one")
    data = bytearray(open(path, "rb").read())
    if data[:4] != b"\x7fELF":
        sys.exit(path + " is not an ELF file")
    is64 = data[4] == 2
    end = "<" if data[5] == 1 else ">"
    if is64:
        phoff, = struct.unpack_from(end + "Q", data, 0x20)
        phentsize, phnum = struct.unpack_from(end + "HH", data, 0x36)
    else:
        phoff, = struct.unpack_from(end + "I", data, 0x1C)
        phentsize, phnum = struct.unpack_from(end + "HH", data, 0x2A)

    loads, dyn = [], None
    for i in range(phnum):
        o = phoff + i * phentsize
        if is64:
            ptype, _, offset, vaddr, _, filesz, _, _ = struct.unpack_from(end + "IIQQQQQQ", data, o)
        else:
            ptype, offset, vaddr, _, filesz, _, _, _ = struct.unpack_from(end + "IIIIIIII", data, o)
        if ptype == 1:
            loads.append((vaddr, offset, filesz))
        elif ptype == 2:
            dyn = (offset, filesz)
    if dyn is None:
        sys.exit("no dynamic section")

    def file_offset(addr):
        for vaddr, offset, filesz in loads:
            if vaddr <= addr < vaddr + filesz:
                return offset + addr - vaddr
        sys.exit("address 0x%x is not in the file" % addr)

    size = 16 if is64 else 8
    fmt = end + ("qQ" if is64 else "iI")
    entries = [struct.unpack_from(fmt, data, dyn[0] + i) for i in range(0, dyn[1], size)]
    strtab = next(v for t, v in entries if t == 5)
    base = file_offset(strtab)

    def name_at(off):
        e = data.index(b"\0", base + off)
        return data[base + off:e].decode()

    needed = [v for t, v in entries if t == 1]
    names = [name_at(v) for v in needed]
    if new in names:
        print(path + " already needs " + new)
        return
    if old not in names:
        sys.exit("%s doesn't need %s (it needs %s)" % (path, old, ", ".join(names)))
    # the string could be shared (suffix merging) with another name: refuse if any other user overlaps it
    off = needed[names.index(old)]
    users = [v for t, v in entries if t in (1, 14, 15, 29) and v != off]   # NEEDED, SONAME, RPATH, RUNPATH
    vn = next((v for t, v in entries if t == 0x6ffffffe), None)              # DT_VERNEED
    if vn is not None:
        o, count = file_offset(vn), next(v for t, v in entries if t == 0x6fffffff)
        for _ in range(count):
            _, cnt, file_, aux, nxt = struct.unpack_from(end + "HHIII", data, o)
            users.append(file_)
            a = o + aux
            for _ in range(cnt):
                _, _, _, name, anext = struct.unpack_from(end + "IHHII", data, a)
                users.append(name)
                a += anext
            o += nxt
    for v in users:
        if v <= off + len(old) and off <= v + len(name_at(v)):
            sys.exit("the name %s shares its bytes with %s" % (old, name_at(v)))
    raw = new.encode() + b"\0" * (len(old) - len(new) + 1)
    data[base + off:base + off + len(raw)] = raw
    open(path, "wb").write(data)
    print("%s: %s -> %s" % (path, old, new))


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    main(*sys.argv[1:])
