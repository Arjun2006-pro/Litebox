"""Exercise the APK through the public launcher on a disposable Android emulator."""
import pathlib, re, subprocess as sp, time, xml.etree.ElementTree as ET

out=pathlib.Path("smoke")
out.mkdir(exist_ok=True)

def adb(*args):
    return sp.check_output(["adb",*args],timeout=100)

def screen(name):
    (out/(name+".png")).write_bytes(adb("exec-out","screencap","-p"))

def until(text, timeout=60, tap=True):
    deadline=time.monotonic()+timeout
    last=[]
    scrolled=False
    while time.monotonic()<deadline:
        result=adb("exec-out","uiautomator","dump","/dev/tty")
        if b"</hierarchy>" not in result:
            time.sleep(1)
            continue
        tree=ET.fromstring(result[:result.index(b"</hierarchy>")+12])
        labels=[el.get("text") for el in tree.iter("node") if el.get("text")]
        if labels!=last:
            print(labels, flush=True)
            last=labels
        if any("couldn’t start" in t for t in labels): raise RuntimeError(labels)
        for el in tree.iter("node"):
            if el.get("text")==text:
                if tap:
                    l,t,r,b=map(int,re.findall(r"\d+",el.get("bounds")))
                    adb("shell","input","tap",str((l+r)//2),str((t+b)//2))
                return
        # The emulator may retain landscape after the Activity unlocks rotation.
        if text=="Start Sandbox" and not scrolled and "Alpine Linux" in labels:
            import struct
            frame=adb("exec-out","screencap","-p")
            w,h=struct.unpack(">II",frame[16:24])
            adb("shell","input","swipe",str(w//2),str(h*8//10),str(w//2),str(h*3//10),"400")
            scrolled=True
        time.sleep(1)
    raise RuntimeError("Could not find "+text)

try:
    print(adb("install","-g","app/build/outputs/apk/debug/app-debug.apk"))
    adb("shell","settings","put","system","accelerometer_rotation","0")
    adb("shell","settings","put","system","user_rotation","1")
    adb("shell","am","start","-n","dev.litebox/.MainActivity")
    until("I understand")
    time.sleep(1)
    screen("home")
    until("Start Sandbox")
    until("Apps",240,False)
    time.sleep(12)
    screen("desktop")
    until("Apps")
    until("Text Editor")
    time.sleep(8)
    screen("editor")
    ps=adb("shell","ps","-A").decode()
    print("\n".join(line for line in ps.splitlines() if re.search("Xvnc|icewm|pcmanfm|mousepad|proot",line,re.I)))
    assert "mousepad" in ps.lower() and "pcmanfm" in ps.lower()
    import struct
    def dimensions(filename):
        return struct.unpack(">II",(out/filename).read_bytes()[16:24])
    width,height=dimensions("desktop.png")
    assert width>height,"Desktop did not switch to landscape"
    # The test AVD reports 640x320. Tap inside the editor before opening the IME.
    adb("shell","input","tap",str(int(width*.61)),str(int(height*.41)))
    until("Zoom")
    until("Fit",15,False)
    screen("zoom")
    until("Fit")
    until("Keyboard")
    time.sleep(1)
    adb("shell","input","text","LiteBox")
    time.sleep(2)
    screen("typed")
    until("Stop")
    until("Stop sandbox?",15,False)
    until("Stop")
    until("Start Sandbox",30,False)
    time.sleep(3)
    ps=adb("shell","ps","-A").decode()
    assert not any(p in ps for p in ["Xvnc","icewm-session","pcmanfm","mousepad","libproot.so"])
    print("Desktop and process cleanup verified")
finally:
    screen("last")
    log=adb("logcat","-d","-t","600").decode(errors="replace")
    print("\n".join(line for line in log.splitlines() if re.search("litebox|AndroidRuntime|proot|avc: denied",line))[-4700:])
