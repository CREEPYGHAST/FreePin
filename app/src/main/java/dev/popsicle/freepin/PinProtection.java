package dev.popsicle.freepin;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedInterface.Chain;

import static dev.popsicle.freepin.Hooks.WM;

/** Targeted to the window stack and Greeze implementation on popsicle OS4.0.8.0.XPBCNXM. */
final class PinProtection {
    private static final String STACK = WM + "MiuiFreeFormActivityStack";
    private static final String MANAGER = WM + "MiuiFreeFormManagerService";
    private static final String GREEZE = "com.miui.server.greeze.";
    private final Hooks h;
    private final PinnedApps pinned = new PinnedApps();
    private final AtomicBoolean firstBlock = new AtomicBoolean();
    private final AtomicBoolean warnedLookup = new AtomicBoolean();
    private Field singleton;
    private Method thaw;

    private PinProtection(Hooks h) {
        this.h = h;
    }

    static void foreground(Hooks h) throws ReflectiveOperationException {
        // See HChenX/ForegroundPin for the HyperOS decision point. Let shouldForegroundPin
        // store mIsForegroundPin itself and let the shell clear it on unpin.
        Class<?> controller = h.type(WM + "MiuiFreeFormGestureController");
        AtomicBoolean first = new AtomicBoolean();
        h.bind(controller, "needForegroundPin", boolean.class, c -> {
            if (c.getArg(0) == null) return c.proceed();
            if (first.compareAndSet(false, true)) h.info("foreground pin selected");
            return true;
        }, h.type(STACK));
        h.deopt(h.type(MANAGER), "shouldForegroundPin", int.class);
    }

    static void install(Hooks h) throws ReflectiveOperationException {
        PinProtection protection = new PinProtection(h);
        Class<?> service = h.type(GREEZE + "GreezeManagerService");
        h.attempt("async thaw", () -> {
            protection.singleton = Hooks.field(service, "sInstance", service);
            protection.thaw = Hooks.method(service, "thawUidAsync", void.class,
                    int.class, int.class, String.class);
        });
        protection.track();
        protection.guard(service);
    }

    private void track() throws ReflectiveOperationException {
        Class<?> stack = h.type(STACK);
        Class<?> task = h.type(WM + "Task");
        Class<?> activity = h.type(WM + "ActivityRecord");
        Field owner = Hooks.field(stack, "mTask", task);
        Field effective = Hooks.field(task, "effectiveUid", int.class);
        Method top = Hooks.method(h.type(WM + "TaskFragment"), "getTopNonFinishingActivity", activity);
        Method uidOf = Hooks.method(activity, "getUid", int.class);
        Method inPin = Hooks.method(stack, "inPinMode", boolean.class);

        h.bind(stack, "setStackFreeFormMode", void.class, c -> {
            Object result = c.proceed();
            Object window = c.getThisObject();
            int uid = -1;
            try {
                // The ROM tests modes 2 and 3 here. Restoration and removal (-1) both revoke.
                if (Boolean.TRUE.equals(inPin.invoke(window))) {
                    Object t = owner.get(window);
                    if (t != null) {
                        // This ROM's stack.getUid() usually returns mUserId. Use the actual
                        // ActivityRecord UID, with the task owner as the no-activity fallback.
                        Object r = top.invoke(t);
                        uid = r == null ? effective.getInt(t) : (int) uidOf.invoke(r);
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException failure) {
                if (warnedLookup.compareAndSet(false, true)) h.warn("pin owner", failure);
            }
            if (pinned.update(window, uid)) {
                if (PinnedApps.appUid(uid)) {
                    requestThaw(uid);
                    h.info("pin protection entered");
                } else {
                    h.info("pin protection left");
                }
            }
            return result;
        }, int.class);

        h.attempt("pin mode callers", () -> {
            Class<?> manager = h.type(MANAGER);
            h.deopt(stack, "<init>", task, int.class);
            h.deopt(manager, "setMiuiFreeformMode", int.class, int.class);
            h.deopt(manager, "removeFreeFormActivityStack", task, boolean.class);
            h.deopt(manager, "addFreeFormActivityStack", task, int.class, String.class);
            h.deopt(manager, "activeFreeformTask", int.class);
        });
    }

    // Greeze already queues this operation for ordinary freeform modes 0/1. Use the same
    // asynchronous route on entry to 2/3, including a freeze racing with the animation.
    private void requestThaw(int uid) {
        if (thaw == null) return;
        try {
            Object service = singleton.get(null);
            if (service != null) thaw.invoke(service, uid, 1000, "freeform_mode");
        } catch (ReflectiveOperationException | RuntimeException failure) {
            if (warnedLookup.compareAndSet(false, true)) h.warn("async thaw", failure);
        }
    }

    private void guard(Class<?> service) {
        // Only change eligibility inside the Xiaomi freezer. No global process/visibility spoofing.
        h.bind(service, "checkFreeformSmallWin", boolean.class,
                c -> pinned.contains((int) c.getArg(0)) ? Boolean.TRUE : c.proceed(), int.class);
        h.bind(service, "isAppShowOnWindows", boolean.class,
                c -> pinned.contains((int) c.getArg(0)) ? Boolean.TRUE : c.proceed(), int.class);
        h.deopt(service, "checkVisible", int.class);

        // Keep permission checks, return types and processing of other UIDs in the original
        // batch methods. Both methods on the target build accept an empty input.
        h.bind(service, "freezeFloatWins", void.class, c -> {
            List<?> original = (List<?>) c.getArg(0);
            return batch(c, original, pinned.filter(original));
        }, List.class, String.class);
        h.bind(service, "freezeUids", List.class, c -> {
            int[] original = (int[]) c.getArg(0);
            return batch(c, original, pinned.filter(original));
        }, int[].class, long.class, int.class, String.class, boolean.class);

        // This separate CPU-limit path can mark the app frozen and proxy its Binder calls
        // even if individual PID operations failed. Preserve the ROM's own permission gate.
        h.attempt("single UID freeze", () -> {
            Method permission = Hooks.method(service, "checkPermission", void.class);
            h.bind(service, "freezeUid", String.class, c -> {
                if (!pinned.contains((int) c.getArg(0))) return c.proceed();
                try {
                    permission.invoke(c.getThisObject());
                } catch (ReflectiveOperationException failure) {
                    // Have the original method perform and propagate its own denial.
                    return c.proceed();
                }
                noteBlock();
                return "CASE_VISIBLE,";
            }, int.class, long.class, int.class, String.class, int.class);
        });

        // freezeAction can skip visible-window checks for special power modes. The common
        // per-process operation also receives requests from freezePids and freezeUid.
        h.bind(service, "freezeAction", boolean.class,
                c -> veto((int) c.getArg(0)) ? Boolean.FALSE : c.proceed(),
                int.class, int.class, String.class, boolean.class, boolean.class);
        h.attempt("Greeze process path", () -> {
            Class<?> process = h.type(GREEZE + "RunningProcess");
            Field uid = Hooks.field(process, "uid", int.class);
            h.bind(service, "freezeProcess", boolean.class, c -> {
                Object target = c.getArg(0);
                if (target != null && veto(uid.getInt(target))) return false;
                return c.proceed();
            }, process, long.class, int.class, String.class);
        });
    }

    private Object batch(Chain chain, Object original, Object filtered) throws Throwable {
        if (original == filtered) return chain.proceed();
        Object[] args = chain.getArgs().toArray();
        args[0] = filtered;
        noteBlock();
        return chain.proceed(args);
    }

    private boolean veto(int uid) {
        if (!pinned.contains(uid)) return false;
        noteBlock();
        return true;
    }

    private void noteBlock() {
        if (firstBlock.compareAndSet(false, true)) h.info("skipped freeze for pinned app");
    }
}
