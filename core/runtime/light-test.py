"""Run the production relay parser and request loop with a fake SystemService."""
from pathlib import Path
from subprocess import run
from tempfile import TemporaryDirectory

src = Path(__file__).parent / "java/hmgapi/vehicle"
callbacks = (src / "CarCallbacks.java").read_text()
hub = (src / "Hub.java").read_text()
assert hub.index("new LocalServerSocket(SOCKET)") < hub.index("callbacks.ensure();")
assert "resetLight();" in callbacks.split("void onWake()")[1].split("}")[0]

def method(start):
    body = callbacks[callbacks.index(start):]
    return body[:body.index("\n    }") + 6]

fixture = """
class RelayTest {
    static class Hub {
        static Hub commands = new Hub();
        static Object system() { return commands; }
        static class CarServices { static byte[] light(byte[] b){return b;} }
        void lightReported(byte[] b){reports++;}
    }
    static class Points { static void call(Object... args){requests++;} }
    static int reports, requests;
    volatile byte[] sml;
""" + callbacks[callbacks.index("private static final int LIGHT_REQUEST_LIMIT"):callbacks.index("private volatile int lightRequests;")] + """
    private volatile int lightRequests;
""" + method("private void resetLight()") + method("void lightStatus(String hex)") + method("synchronized void ensureLight()") + """
    public static void main(String[] args){
        RelayTest t = new RelayTest();
        for(int i=0;i<10;i++) t.ensureLight();
        assert requests==3;
        t.resetLight();
        t.ensureLight();
        t.lightStatus("0000000000a20208");
        t.ensureLight();
        assert requests==4 && reports==0 && t.sml==null;
        t.resetLight();
        t.ensureLight();
        t.lightStatus("00ff0032001d080000");
        t.ensureLight();
        assert requests==5 && reports==1 && t.sml.length==9;
        t.resetLight();
        assert t.sml==null;
    }
}
"""
with TemporaryDirectory() as temp:
    path = Path(temp) / "RelayTest.java"
    path.write_text(fixture)
    run(["javac", "--release", "8", str(path)], check=True)
    run(["java", "-ea", "-cp", temp, "RelayTest"], check=True)
