package com.android.server.wm;

import android.util.MiuiMultiWindowAdapter;
import android.util.MiuiMultiWindowUtils;
import com.miui.server.greeze.GreezeManagerService;
import dev.popsicle.freepin.FreePin;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedInterface.*;
import io.github.libxposed.api.XposedModuleInterface.*;

import java.lang.reflect.*;
import java.util.*;

public final class Smoke {
    private static final ClassLoader CL = Smoke.class.getClassLoader();
    private static int assertions;
    private final Map<Method, Hooker> hooks = new HashMap<>();
    private final List<String> logs = new ArrayList<>();
    private int deopts;

    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
        assertions++;
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(CL, new Class<?>[]{type}, handler));
    }

    private HookBuilder builder(Method target) {
        return proxy(HookBuilder.class, (p, m, a) -> switch (m.getName()) {
            case "setExceptionMode" -> {
                check(a[0] == ExceptionMode.PROTECTIVE, "protective interception");
                yield p;
            }
            case "intercept" -> {
                check(hooks.putIfAbsent(target, (Hooker) a[0]) == null, "duplicate " + target);
                yield null;
            }
            default -> throw new AssertionError(m);
        });
    }

    private Smoke(String pkg, String process, boolean first) {
        FreePin entry = new FreePin();
        // The framework bridge exists only in this JVM test harness.
        XposedInterface api = proxy(XposedInterface.class, (p, m, a) -> switch (m.getName()) {
            case "hook" -> builder((Method) a[0]);
            case "log" -> { logs.add((String) a[2]); yield null; }
            case "deoptimize" -> { deopts++; yield true; }
            default -> throw new AssertionError(m);
        });
        entry.attachFramework(api, () -> {});
        entry.onModuleLoaded(proxy(ModuleLoadedParam.class, (p,m,a) ->
                m.getName().equals("isSystemServer") ? pkg.equals("system") : process));
        for (int i = 0; i < 2; i++) {
            if ("system".equals(pkg)) {
                entry.onSystemServerStarting(() -> CL);
            } else {
                entry.onPackageReady(proxy(PackageReadyParam.class, (p,m,a) -> switch(m.getName()) {
                    case "getPackageName" -> pkg;
                    case "isFirstPackage" -> first;
                    case "getClassLoader" -> CL;
                    default -> throw new AssertionError(m);
                }));
            }
        }
        check(logs.stream().noneMatch(s -> s.contains(" skipped (")), "install failure " + logs);
    }

    // Call the real interceptor. proceed() invokes the fixture method, including any updated args.
    private Object call(Object receiver, String name, Object... args) throws Throwable {
        Class<?> owner = receiver instanceof Class<?> cls ? cls : receiver.getClass();
        Object instance = receiver instanceof Class<?> ? null : receiver;
        Method method = hooks.keySet().stream().filter(m -> m.getDeclaringClass() == owner
                && m.getName().equals(name) && m.getParameterCount() == args.length)
                .findFirst().orElseThrow(() -> new AssertionError(owner + "." + name));
        boolean[] called = {false};
        Chain chain = proxy(Chain.class, (p,m,a) -> switch (m.getName()) {
            case "getThisObject" -> instance;
            case "getArg" -> args[(int) a[0]];
            case "getArgs" -> Collections.unmodifiableList(Arrays.asList(args));
            case "getExecutable" -> method;
            case "proceed" -> {
                check(!called[0], "duplicate original call");
                called[0] = true;
                yield method.invoke(instance, a == null ? args : (Object[]) a[0]);
            }
            default -> throw new AssertionError(m);
        });
        return hooks.get(method).intercept(chain);
    }

    @SuppressWarnings("unchecked")
    private void testWindows() throws Throwable {
        MiuiFreeformServiceImpl service = new MiuiFreeformServiceImpl();
        List<String> first = (List<String>) call(service, "getFreeformBlackList");
        check(first.isEmpty(), "default list");
        first.add("caller owned");
        check(((List<?>) call(service, "getFreeformBlackList")).isEmpty(), "fresh list");
        check(((List<?>) call(service, "getFreeformBlackList", null, null, true)).isEmpty(), "second overload");
        for (String name : List.of("getFreeformBlackList", "getAbnormalFreeformBlackList",
                "getStartFromFreeformBlackList", "getForegroundPinAppBlackList")) {
            Object list = call(MiuiMultiWindowAdapter.class, name + "FromCloud", (Object) null);
            check(((List<?>) list).isEmpty(), "cloud " + name);
        }
        check((boolean) call(service, "inFreeformWhiteList", "com.android.settings"), "package gate");
        check(!(boolean) call(service, "inFreeformWhiteList", "unknown"), "invalid package");
        call(new ActivityTaskManagerService(), "retrieveSettings", (Object) null);
        check(MiuiMultiWindowAdapter.START_FROM_FREEFORM_BLACK_LIST_ACTIVITY.isEmpty(), "direct field");
        call(MiuiMultiWindowAdapter.class, "setStartFromFreeformBlackList", List.of("blocked"));
        check(MiuiMultiWindowAdapter.START_FROM_FREEFORM_BLACK_LIST_ACTIVITY.isEmpty(), "cloud refill");
        ActivityRecord r = new ActivityRecord();
        ActivityRecordImpl ar = new ActivityRecordImpl(r);
        String method = "supportsMultiWindowInDisplayAreaForFreeForm";
        TaskDisplayArea area = new TaskDisplayArea();
        check((boolean) call(ar, method, area), "resize");
        check(!(boolean) call(ar, method, (Object) null), "missing display");
        r.standard = false;
        check(!(boolean) call(ar, method, area), "nonstandard activity");
        r.standard = true;
        r.mAtmService.mSupportsMultiWindow = false;
        check(!(boolean) call(ar, method, area), "disabled multiwindow");
    }

    private void testPins() throws Throwable {
        int app = 10321, other = 10400, clone = 99910321;
        Task task = new Task();
        task.effectiveUid = other;
        task.top = new ActivityRecord();
        task.top.fixtureUid = app;
        MiuiFreeFormActivityStack a = new MiuiFreeFormActivityStack(task, 0);
        MiuiFreeFormActivityStack b = new MiuiFreeFormActivityStack(task, 1);
        GreezeManagerService g = new GreezeManagerService();
        String mode = "setStackFreeFormMode";
        String visible = "isAppShowOnWindows";
        check((boolean) call(new MiuiFreeFormGestureController(), "needForegroundPin", a), "foreground");
        check(!(boolean) call(g, visible, app), "query alone must not grant protection");
        call(a, mode, 0);
        check(!(boolean) call(g, "checkFreeformSmallWin", app), "unattached app");
        call(a, mode, 2);
        check(g.thawed == app && g.thaws == 1, "thaw on pin");
        check((boolean) call(g, visible, app), "normal pin");
        check((boolean) call(g, "checkFreeformSmallWin", app), "visible to Greeze");
        check(!(boolean) call(g, visible, clone), "secondary user");
        check(!(boolean) call(g, visible, other), "task UID differs from top");
        check(!(boolean) call(g, "freezeAction", app, 0, "mode", true, true), "veto app");
        check((boolean) call(g, "freezeAction", other, 0, "mode", true, true), "pass other");
        check("CASE_VISIBLE,".equals(call(g, "freezeUid", app, 1L, 1, "single", 1)), "single UID");
        check(g.permissions == 1 && g.frozen == 0, "no stale frozen marker");
        check("success".equals(call(g, "freezeUid", other, 1L, 1, "single", 1)), "pass other UID");
        check(g.permissions == 2 && g.frozen == 1, "normal freeze");
        g.denied = true;
        try {
            call(g, "freezeUid", app, 1L, 1, "single", 1);
            throw new AssertionError("permission denial lost");
        } catch (InvocationTargetException expected) {
            check(expected.getCause() instanceof SecurityException, "original permission denial");
        }
        g.denied = false;
        check(!(boolean) call(g, "freezeProcess", g.process(app), 1L, 1, "reason"), "PID owner");
        check((boolean) call(g, "freezeProcess", g.process(other), 1L, 1, "reason"), "other PID");
        int[] input = {app, other, app, clone, other};
        Object received = call(g, "freezeUids", input, 4L, 2, "batch", false);
        check(received.equals(List.of(other, clone, other)), "mixed array");
        check(Arrays.equals(input, new int[]{app, other, app, clone, other}), "array not mutated");
        call(g, "freezeUids", new int[]{app}, 1L, 2, "only", false);
        check(g.batch.length == 0 && g.checks == 2, "empty array still calls original");
        List<Integer> floats = List.of(app, other, app, clone);
        call(g, "freezeFloatWins", floats, "floatwindow");
        check(g.floats.equals(List.of(other, clone)) && floats.size() == 4, "immutable input");
        call(g, "freezeFloatWins", List.of(app), "floatwindow repeat");
        check(g.floats.isEmpty() && g.checks == 4, "repeat and permission path");
        call(a, mode, 3);
        check(g.thaws == 1, "no duplicate thaw for same stack");
        call(b, mode, 3);
        call(a, mode, -1);
        check((boolean) call(g, visible, app), "second stack retains protection");
        call(b, mode, 1);
        check(!(boolean) call(g, visible, app), "restored mini");
        check((boolean) call(g, "freezeProcess", g.process(app), 1L, 1, "again"), "revoked");
        call(g, "freezeUids", input, 3L, 2, "none", true);
        check(g.batch == input, "unchanged argument identity");
        task.top = null;
        task.effectiveUid = clone;
        call(a, mode, 2);
        check((boolean) call(g, visible, clone) && !(boolean) call(g, visible, app), "full UID fallback");
        call(a, mode, 0);
        check(!(boolean) call(g, visible, clone), "restored normal");
        task.effectiveUid = 1000;
        call(a, mode, 2);
        check(!(boolean) call(g, visible, 1000), "system UID");
        task.effectiveUid = -1;
        call(a, mode, 3);
        check(!(boolean) call(g, visible, -1), "invalid UID");
    }

    public static void main(String[] args) throws Throwable {
        Smoke one = new Smoke("system", "system_server", true);
        check(one.hooks.size() == 24 && one.deopts == 11, "unexpected server hooks " + one.logs);
        one.testWindows();
        one.testPins();
        for (String proc : List.of("com.miui.home", "com.android.systemui", "com.miui.securitycenter",
                "com.miui.securitycenter:ui", "com.miui.securitycenter.remote")) {
            String pkg = proc.startsWith("com.miui.securitycenter") ? "com.miui.securitycenter" : proc;
            Smoke client = new Smoke(pkg, proc, true);
            check(client.hooks.size() == 12 && client.deopts == 2, proc + client.logs);
            check((boolean) client.call(MiuiMultiWindowUtils.class, "isForceResizeable"), "client flag");
            check(((List<?>) client.call(MiuiMultiWindowUtils.class, "getFreeformBlackList", (Object) null))
                    .isEmpty(), "client list");
        }
        check(new Smoke("unrelated", "unrelated", true).hooks.isEmpty(), "scope");
        check(new Smoke("com.miui.home", "com.miui.home", false).hooks.isEmpty(), "secondary package");
        check(new Smoke("com.android.systemui", "com.android.systemui:screenshot", true)
                .hooks.isEmpty(), "unrelated service");
        System.out.println("PASS: " + assertions + " assertions, system " + one.hooks.size()
                + " hooks, 5 client processes x 12 hooks. Host simulation only.");
    }
}
