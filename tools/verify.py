import zipfile,sys
abi = {"arm64":"arm64-v8a","armv7":"armeabi-v7a"}[sys.argv[2]]
with zipfile.ZipFile(sys.argv[1]) as apk:
    root = apk.getinfo("assets/rootfs.zip")
    for name in ("proot","loader","session","talloc","android-shmem"):
        assert apk.getinfo("lib/"+abi+"/lib"+name+".so").file_size > 0
    size = sum(f.compress_size for f in apk.infolist() if f != root)
    print(f"Size excluding rootfs: {size / 2**20:.2f} MiB")
    assert size < 30*2**20
    assert apk.testzip() is None
    with zipfile.ZipFile(apk.open(root)) as fs:
        assert fs.testzip() is None
        for i in ("usr/bin/Xvnc","usr/local/bin/litebox","bin/busybox","usr/bin/pcmanfm","usr/bin/mousepad"):
            assert fs.getinfo("x/"+i).file_size>0
