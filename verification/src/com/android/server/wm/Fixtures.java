package com.android.server.wm;

import android.content.ContentResolver;
import android.content.Context;
import java.util.HashMap;
import java.util.List;

// Host fixtures. Only the surface exercised by FreePin is modeled here.
class ConfigurationContainer {
    boolean standard = true;
    public boolean isActivityTypeStandard() { return standard; }
}
class ActivityRecord extends ConfigurationContainer {
    final ActivityTaskManagerService mAtmService = new ActivityTaskManagerService();
    int fixtureUid;
    int getUid() { return fixtureUid; }
    boolean supportsFreeformInDisplayArea(TaskDisplayArea area) { return false; }
}
class ActivityRecordImpl {
    private final ActivityRecord mAr;
    ActivityRecordImpl(ActivityRecord record) { mAr = record; }
    boolean supportsMultiWindowInDisplayAreaForFreeForm(TaskDisplayArea area) { return false; }
}
class ActivityTaskManagerService {
    boolean mSupportsMultiWindow = true;
    public void retrieveSettings(ContentResolver resolver) {}
}
class ActivityTaskManagerServiceImpl {
    public boolean getTaskResizeableForFreeform(int id) { return false; }
}
class TaskDisplayArea {}
class TaskFragment {
    ActivityRecord top;
    ActivityRecord getTopNonFinishingActivity() { return top; }
}
class Task extends TaskFragment {
    int effectiveUid;
    boolean supportsMultiWindowInDisplayAreaForFreeForm(TaskDisplayArea area) { return false; }
}
class MiuiFreeFormActivityStack {
    Task mTask;
    int mode;
    public MiuiFreeFormActivityStack(Task t, int mode) { mTask = t; this.mode = mode; }
    boolean inPinMode() { return mode == 2 || mode == 3; }
    public void setStackFreeFormMode(int mode) { this.mode = mode; }
}
class MiuiFreeFormManagerService {
    public void setMiuiFreeformMode(int id, int mode) {}
    public void removeFreeFormActivityStack(Task t, boolean flag) {}
    public void addFreeFormActivityStack(Task t, int mode, String name) {}
    public void activeFreeformTask(int id) {}
    public boolean isNormalFreeForm(Task t, String name) { return false; }
    public boolean shouldForegroundPin(int id) { return false; }
}
class MiuiFreeFormGestureController {
    public boolean needForegroundPin(MiuiFreeFormActivityStack stack) { return false; }
}
class MiuiFreeformServiceImpl {
    public List<String> getFreeformBlackList() { return List.of("blocked"); }
    public List<String> getFreeformBlackList(Context c, HashMap<?, ?> map, boolean f) { return List.of("blocked"); }
    public List<String> getAbnormalFreeformBlackList(boolean f) { return List.of("blocked"); }
    public boolean inFreeformWhiteList(String pkg) { return false; }
}
