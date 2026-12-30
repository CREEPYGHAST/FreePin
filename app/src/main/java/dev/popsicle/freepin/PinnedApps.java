package dev.popsicle.freepin;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Window manager writes, Greeze reads. Never call Android services while holding this lock.
 * Use stack identity so two pins from one UID cannot clear each other. A discarded stack
 * cannot keep a task alive or leave a permanent exemption.
 */
final class PinnedApps {
    private static final class Entry extends WeakReference<Object> {
        final int uid;
        Entry(Object stack, int uid) {
            super(stack);
            this.uid = uid;
        }
    }

    private final ArrayList<Entry> active = new ArrayList<>(3);

    static boolean appUid(int uid) {
        int appId = uid % 100_000;
        return appId >= 10_000 && appId <= 19_999;
    }

    // Returns true for a new grant or a revocation, false on repeated mode notifications.
    synchronized boolean update(Object stack, int uid) {
        if (stack == null) return false;
        boolean removed = false;
        for (int i = active.size() - 1; i >= 0; i--) {
            Entry entry = active.get(i);
            Object previous = entry.get();
            if (previous == null) {
                active.remove(i);
            } else if (previous == stack) {
                if (entry.uid == uid) return false;
                active.remove(i);
                removed = true;
            }
        }
        if (!appUid(uid)) return removed;
        active.add(new Entry(stack, uid));
        return true;
    }

    synchronized boolean contains(int uid) {
        if (!appUid(uid)) return false;
        for (int i = active.size() - 1; i >= 0; i--) {
            Entry entry = active.get(i);
            if (entry.get() == null) active.remove(i);
            else if (entry.uid == uid) return true;
        }
        return false;
    }

    // Preserve the caller's input and the ordering/duplicates of all unrelated entries.
    synchronized int[] filter(int[] input) {
        if (input == null || active.isEmpty()) return input;
        int[] out = null;
        int kept = 0;
        for (int uid : input) {
            if (contains(uid)) {
                if (out == null) out = input.clone();
            } else {
                if (out != null) out[kept] = uid;
                kept++;
            }
        }
        return out == null ? input : Arrays.copyOf(out, kept);
    }

    List<?> filter(List<?> input) {
        if (input == null) return null;
        synchronized (this) {
            if (active.isEmpty()) return input;
        }
        ArrayList<Object> out = new ArrayList<>(input.size());
        boolean changed = false;
        for (Object item : input) {
            if (item instanceof Integer uid && contains(uid)) changed = true;
            else out.add(item);
        }
        return changed ? out : input;
    }
}
