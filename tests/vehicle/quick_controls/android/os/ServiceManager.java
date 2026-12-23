package android.os;

import java.util.HashMap;
import java.util.Map;

/** Host-only registry; names resolve solely to in-memory recording binders. */
public final class ServiceManager {
    public static final Map<String, IBinder> SERVICES = new HashMap<String, IBinder>();
    public static IBinder checkService(String name) { return SERVICES.get(name); }
}
