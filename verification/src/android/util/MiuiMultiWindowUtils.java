package android.util;

import android.app.TaskInfo;
import android.content.Context;
import java.util.HashMap;
import java.util.List;

public final class MiuiMultiWindowUtils {
    public static List<String> getFreeformBlackList(Context c) { return List.of("blocked"); }
    public static List<String> getFreeformBlackList(Context c, HashMap<?,?> map, boolean f) { return List.of("blocked"); }
    public static boolean isForceResizeable() { return false; }
    public static boolean packageSupportFreeform(Context c, String name) { return false; }
    public static boolean isNormalFreeForm(Context c, String name, TaskInfo t) { return false; }
}
