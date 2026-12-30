package com.miui.server.greeze;

import java.util.Arrays;
import java.util.List;

class RunningProcess {
    int uid;
    RunningProcess(int uid) { this.uid = uid; }
}

public final class GreezeManagerService {
    private static volatile GreezeManagerService sInstance;
    public int thawed = -1, thaws, checks;
    public boolean denied;
    public int permissions, frozen;
    public List<?> floats;
    public int[] batch;
    public GreezeManagerService() { sInstance = this; }
    public Object process(int uid) { return new RunningProcess(uid); }
    public void thawUidAsync(int uid, int from, String reason) { thawed = uid; thaws++; }
    public boolean checkFreeformSmallWin(int uid) { return false; }
    public boolean isAppShowOnWindows(int uid) { return false; }
    public boolean checkVisible(int uid) { return false; }
    public boolean freezeAction(int uid, int mode, String r, boolean a, boolean b) { return true; }
    private void checkPermission() {
        permissions++;
        if (denied) throw new SecurityException("denied");
    }
    public String freezeUid(int uid, long t, int f, String r, int a) {
        checkPermission();
        frozen++;
        return "success";
    }
    public boolean freezeProcess(RunningProcess p, long t, int mode, String r) { return true; }
    public void freezeFloatWins(List<?> uids, String reason) {
        checks++;
        floats = uids;
    }
    public List<Integer> freezeUids(int[] uids, long t, int mode, String r, boolean f) {
        checks++;
        batch = uids;
        return Arrays.stream(uids).boxed().toList();
    }
}
