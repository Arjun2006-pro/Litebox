"""Fetch Android PRoot and its runtime libraries from signed Termux indexes."""
import hashlib
import lzma
import gzip
import pathlib
import re
import shutil
import subprocess
import sys
import tempfile

Path = pathlib.Path
REV = "bd7dec0e6ca891bf121165ec85e669b2d3490166"
MIRRORS = ["https://packages.termux.dev/apt/termux-main",
           "https://packages-cf.termux.dev/apt/termux-main",
           "https://mirror.albony.xyz/termux/termux-main"]
arch, destination = sys.argv[1:]
dest = Path(destination).absolute()
dest.mkdir(exist_ok=True, parents=True)

def fetch(url):
    return subprocess.check_output(["curl", "--retry", "2", "--connect-timeout", "12",
                                    "--max-time", "100", "-fsSL", url])

def checked(data, digest):
    if hashlib.sha256(data).hexdigest() != digest:
        raise ValueError("Package checksum mismatch")
    return data

def index(url, work):
    release = work / "InRelease"
    release.write_bytes(fetch(url + "/dists/stable/InRelease"))
    subprocess.run(["gpgv", "--keyring", str(work / "trusted.gpg"), str(release)], check=True)
    entries = dict((p, h) for h, p in re.findall(
        r"^ ([a-f0-9]{64})\s+\d+\s+(\S+)$", release.read_text(), re.M))
    for ext, unpack in [(".xz", lzma.decompress), (".gz", gzip.decompress), ("", lambda x: x)]:
        name = "main/binary-" + arch + "/Packages" + ext
        if name in entries:
            return unpack(checked(fetch(url + "/dists/stable/" + name), entries[name])).decode()
    raise ValueError("Missing signed package list")

with tempfile.TemporaryDirectory() as wd:
    work = Path(wd)
    base = "https://raw.githubusercontent.com/termux/termux-packages/" + REV + "/packages/termux-keyring/"
    (work / "trusted.gpg").write_bytes(b"".join(fetch(base + key + ".gpg")
        for key in ("termux-autobuilds","grimler","agnostic-apollo","landfillbaby","mradityaalok","2096779623","thunder-coding","kcubeterm")))
    for mirror in MIRRORS:
        try:
            packages = index(mirror, work)
            break
        except Exception as e:
            print(mirror, e, flush=True)
    else:
        raise RuntimeError("Could not authenticate Termux repository")
    installed = []
    for name in ("libtalloc", "libandroid-shmem", "proot"):
        para = next(p for p in packages.split("\n\n") if ("Package: "+name) in p.splitlines())
        fields = dict(line.split(": ", 1) for line in para.splitlines() if ": " in line and not line.startswith(" "))
        pkg = work / (name + ".deb")
        pkg.write_bytes(checked(fetch(mirror + "/" + fields["Filename"]), fields["SHA256"]))
        subprocess.run(["dpkg-deb", "-x", pkg, work], check=True)
        installed.append(" ".join([name,fields["Version"],fields["SHA256"]]))
    usr = work / "data/data/com.termux/files/usr"
    for source, target in [("bin/proot","libproot.so"), ("libexec/proot/loader","libloader.so"),
                           ("lib/libtalloc.so*","libtalloc.so"), ("lib/libandroid-shmem.so*","libandroid-shmem.so")]:
        shutil.copyfile(next(usr.glob(source)), dest / target)
    for lib in dest.glob("*.so"):
        lib.chmod(0o755)
        if lib.name == "libloader.so":
            continue
        for dependency in subprocess.check_output(["patchelf","--print-needed",lib],text=True).splitlines():
            short = dependency.split(".so")[0] + ".so"
            if dependency != short and (dest/short).exists():
                subprocess.run(["patchelf","--replace-needed",dependency,short,lib],check=True)
            elif not (dest/dependency).exists() and dependency not in {
                "libc.so","libm.so","liblog.so","libdl.so","libandroid.so","libz.so"}:
                raise RuntimeError("Unhandled shared library: " + dependency)
        subprocess.run(["readelf","-d",lib],check=True)
    print("\n".join(installed))
    (dest.parents[1]/"assets"/"native.txt").write_text("\n".join(installed)+"\n")
