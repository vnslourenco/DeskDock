"""Small public API smoke test. No credentials, no polling or bulk downloads."""
import json, math, struct, time, urllib.request, urllib.parse
def request(url):
    req=urllib.request.Request(url,headers={"User-Agent":"DeskDock/3.9.8 integration-test (https://github.com/vnslourenco/DeskDock)","Cache-Control":"no-cache","Accept":"*/*"})
    with urllib.request.urlopen(req,timeout=25) as response:
        return response.read(2_000_000)
data=json.loads(request("https://api.librewxr.net/public/weather-maps.json"))
host=data["host"].rstrip("/")
assert host=="https://api.librewxr.net",host
now=int(time.time())
future=sorted({int(f["time"]):f["path"] for f in data["radar"]["nowcast"] if now<int(f["time"])<=now+3600}.items())
assert future, "No future frames available"
print("Live future timestamps UTC:", [time.strftime("%Y-%m-%d %H:%M:%S",time.gmtime(t)) for t,_ in future],flush=True)
lat,lon,z=-23.4809,-46.7261,9
n=1<<z
x=int((lon+180)/360*n)
y=int((1-math.asinh(math.tan(math.radians(lat)))/math.pi)/2*n)
t,path=future[0]
assert path.startswith("/") and not path.startswith("//") and ".." not in path and "?" not in path and "#" not in path
url=f"{host}{path}/512/{z}/{x}/{y}/2/1_1.png"
png=request(url)
assert png.startswith(b"\x89PNG\r\n\x1a\n"),"Response is not PNG"
w,h=struct.unpack(">II",png[16:24])
assert w==512 and h==512,(w,h)
print(f"Live Pirituba forecast tile OK: z={z} x={x} y={y}, {w}x{h}, {len(png)} bytes. This verifies transport and format, not forecast accuracy.",flush=True)
