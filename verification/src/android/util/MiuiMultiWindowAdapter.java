package android.util;

import android.content.Context;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class MiuiMultiWindowAdapter {
    public static List<String> START_FROM_FREEFORM_BLACK_LIST_ACTIVITY = new ArrayList<>(List.of("blocked"));
    public static void setStartFromFreeformBlackList(List<String> list) {
        START_FROM_FREEFORM_BLACK_LIST_ACTIVITY.clear();
        START_FROM_FREEFORM_BLACK_LIST_ACTIVITY.addAll(list);
    }
    public static List<String> getFreeformBlackList() { return List.of("blocked"); }
    public static List<String> getFreeformBlackListFromCloud(Context c) { return List.of("blocked"); }
    public static List<String> getAbnormalFreeformBlackList(boolean f) { return List.of("blocked"); }
    public static List<String> getAbnormalFreeformBlackListFromCloud(Context c) { return List.of("blocked"); }
    public static List<String> getStartFromFreeformBlackList() { return List.of("blocked"); }
    public static List<String> getStartFromFreeformBlackListFromCloud(Context c) { return List.of("blocked"); }
    public static List<String> getForegroundPinAppBlackList() { return List.of("blocked"); }
    public static List<String> getForegroundPinAppBlackListFromCloud(Context c) { return List.of("blocked"); }
    public static Map<?,?> calFreeformSuggestionList(Context c, List<?> l, HashMap<?,?> m) { return Map.of(); }
}
