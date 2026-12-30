"""Convert docker export to a compressed rootfs with explicit entry types."""
from pathlib import PurePosixPath
import tarfile, zipfile, sys, shutil
with tarfile.open(sys.argv[1]) as t, zipfile.ZipFile(sys.argv[2],"w",compression=zipfile.ZIP_DEFLATED,compresslevel=6) as z:
    for entry in t:
        p = PurePosixPath(entry.name)
        if p.is_absolute() or ".." in p.parts:
            raise ValueError(p)
        if not p.parts or p.parts[0] in {"proc","sys","dev","tmp","run","media","mnt",".dockerenv"}:
            continue
        name = str(p)
        if name.startswith(("var/cache/apk/","usr/share/doc/","usr/share/man/","usr/share/locale/")):
            continue
        if name in ("etc/hosts","etc/hostname","etc/resolv.conf"): continue
        if entry.issym():
            z.writestr("l/"+name, entry.linkname.encode())
        elif entry.isdir():
            z.writestr("d/"+name,"")
        elif entry.isfile() or entry.islnk():
            with t.extractfile(entry) as f, z.open(("x/" if entry.mode & 0o111 else "f/")+name, "w") as out:
                shutil.copyfileobj(f,out)
    for d in ("dev","proc","sys","tmp","run","mnt","media"):
        z.writestr("d/"+d,"")
    z.writestr("f/etc/hosts","127.0.0.1 localhost litebox\n::1 localhost\n")
    z.writestr("f/etc/hostname","litebox\n")
    z.writestr("f/etc/resolv.conf","")
