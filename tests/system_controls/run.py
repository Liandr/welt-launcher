"""Test the real SystemControls against deterministic Binder/Android fakes, offline."""
from pathlib import Path
import subprocess, tempfile, json, hashlib
HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[1]
SRC=ROOT/'app/src/main/java/com/welt/launcher/SystemControls.java'
WORK=Path(tempfile.mkdtemp(prefix='system-controls-',dir=ROOT/'build'))
stubs={
'android/content/Context.java': """package android.content;
import android.content.pm.ApplicationInfo;
public final class Context {
private final String name;
private final ApplicationInfo info = new ApplicationInfo();
public Context(String name, int flags, int privateFlags) {
    this.name = name; info.flags = flags; info.privateFlags = privateFlags;
}
public static final String CONNECTIVITY_SERVICE = "connectivity";
public Object getSystemService(String service) {
    return CONNECTIVITY_SERVICE.equals(service) ? new android.net.ConnectivityManager() : null;
}
public String getPackageName() { return name; }
public ApplicationInfo getApplicationInfo() { return info; }
public java.io.File getFilesDir() { java.io.File dir = new java.io.File(System.getProperty("welt.files")); dir.mkdirs(); return dir; }
}
""",
# The networks of the device, as the test sets them: SystemControls reads the address ADB is reached at from them.
'android/net/ConnectivityManager.java': """package android.net;
import java.util.ArrayList;
import java.util.List;
public final class ConnectivityManager {
public static final List<Network> networks = new ArrayList<Network>();
public static boolean denied;
public Network[] getAllNetworks() {
    if (denied) throw new SecurityException("ACCESS_NETWORK_STATE");
    return networks.toArray(new Network[0]);
}
public NetworkCapabilities getNetworkCapabilities(Network network) { return network.capabilities; }
public LinkProperties getLinkProperties(Network network) { return network.link; }
}
""",
'android/net/Network.java': """package android.net;
public final class Network {
final NetworkCapabilities capabilities;
final LinkProperties link;
public Network(int transport, String... addresses) {
    capabilities = transport < 0 ? null : new NetworkCapabilities(transport);
    link = addresses == null ? null : new LinkProperties(addresses);
}
}
""",
'android/net/NetworkCapabilities.java': """package android.net;
public final class NetworkCapabilities {
public static final int TRANSPORT_CELLULAR = 0, TRANSPORT_WIFI = 1, TRANSPORT_ETHERNET = 3;
private final int transport;
NetworkCapabilities(int transport) { this.transport = transport; }
public boolean hasTransport(int type) { return type == transport; }
}
""",
'android/net/LinkProperties.java': """package android.net;
import java.util.ArrayList;
import java.util.List;
public final class LinkProperties {
private final List<LinkAddress> addresses = new ArrayList<LinkAddress>();
LinkProperties(String... texts) { for (String text : texts) addresses.add(new LinkAddress(text)); }
public List<LinkAddress> getLinkAddresses() { return addresses; }
}
""",
'android/net/LinkAddress.java': """package android.net;
import java.net.InetAddress;
public final class LinkAddress {
private final InetAddress address;
LinkAddress(String text) {
    try { address = InetAddress.getByName(text); }
    catch (java.net.UnknownHostException impossible) { throw new AssertionError(impossible); }
}
public InetAddress getAddress() { return address; }
}
""",
'android/util/Log.java': """package android.util;
public final class Log { public static int i(String tag, String text) { return 0; } }
""",
'android/content/pm/ApplicationInfo.java': """package android.content.pm;
public final class ApplicationInfo { public static final int FLAG_SYSTEM = 1; public int flags, privateFlags; }
""",
'android/os/Build.java': """package android.os;
public final class Build {
public static String MODEL = "CQ1301", DEVICE = "j6headunit";
public static final class VERSION { public static int SDK_INT = 23; }
}
""",
'android/os/SystemProperties.java': """package android.os;
public final class SystemProperties {
public static String status = "stopped", action;
public static String get(String key) {
    if (key.equals("service.adb.tcp.port") || key.equals("sys.usb.ffs.ready")) return "";
    if (!key.equals("init.svc.adbd")) throw new AssertionError("Unexpected read: " + key);
    return status;
}
public static void set(String key, String value) {
    if (!value.equals("adbd") || (!key.equals("ctl.start") && !key.equals("ctl.restart"))) {
        throw new AssertionError("Unexpected request: " + key + "=" + value);
    }
    action = key; status = "running";
}
}
""",
'com/welt/launcher/LauncherEdition.java': """package com.welt.launcher;
import android.content.Context;
final class LauncherEdition {
    static boolean isV2(Context context) { return "com.welt.launcher.v2".equals(context.getPackageName()); }
}
""",
'android/os/Handler.java': """package android.os;
public final class Handler {
private final Looper looper;
public Handler(Looper looper){this.looper=looper;}
public boolean post(Runnable task){return looper.post(task,0);}
public boolean postDelayed(Runnable task,long delay){return looper.post(task,delay);}
public void removeCallbacks(Runnable task){looper.remove(task);}
public void removeCallbacksAndMessages(Object token){}
}
""",
'android/os/IBinder.java': """package android.os;
public interface IBinder { boolean isBinderAlive(); boolean transact(int code,Parcel data,Parcel reply,int flags) throws Exception; }
""",
'android/os/Parcel.java': """package android.os;
import java.util.ArrayList;
public final class Parcel {
public static int active;
private final ArrayList<Object> values=new ArrayList<Object>(); private int position;
public static Parcel obtain(){active++;return new Parcel();}
public void recycle(){active--;}
public void writeInterfaceToken(String value){values.add(value);}
public void writeInt(int value){values.add(value);}
public int readInt(){return (Integer)values.get(position++);}
public String readString(){return (String)values.get(position++);}
public int dataSize(){return values.size()*4;}
public int dataAvail(){return (values.size()-position)*4;}
public void setDataPosition(int value){position=value/4;}
public void readException(){int value=readInt();if(value!=0)throw new SecurityException("denied");}
}
"""
}
paths=[]
for name,text in stubs.items():
 dest=WORK/name;dest.parent.mkdir(parents=True,exist_ok=True);dest.write_text(text,encoding='utf-8');paths.append(dest)
base=ROOT/'tests/vehicle/repository_reset/android/os'
paths += [base/(name+'.java') for name in ('Looper','HandlerThread','SystemClock')]
# The interface language: SystemControls words its messages through it.
paths += [SRC.with_name('Lang.java'), SRC.with_name('Translations.java')]
subprocess.run(['javac','--release','8','-encoding','UTF-8','-d',str(WORK),*map(str,paths),str(SRC),str(HERE/'SystemControlsTest.java')],check=True)
r=subprocess.run(['java','-Dwelt.files='+str(WORK/'files'),'-cp',str(WORK),'com.welt.launcher.SystemControlsTest'],capture_output=True,text=True,encoding='utf-8')
print(r.stdout.strip())
if r.returncode: print(r.stderr);r.check_returncode()
(HERE/'results.json').write_text(json.dumps({'passed':True,'result':r.stdout.strip(),'sourceSha256':hashlib.sha256(SRC.read_bytes()).hexdigest(),'deviceOperations':False},indent=2)+'\n',encoding='utf-8')
