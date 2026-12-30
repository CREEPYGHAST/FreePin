package dev.popsicle.freepin;

import android.content.ContentResolver;
import android.content.Context;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import io.github.libxposed.api.XposedInterface.Hooker;

import static dev.popsicle.freepin.Hooks.WM;

/** Xiaomi freeform eligibility. The platform's split-screen and PiP checks are left alone. */
final class WindowPolicy {
    private static final String ADAPTER = "android.util.MiuiMultiWindowAdapter";
    private static final String UTILS = "android.util.MiuiMultiWindowUtils";
    private static final Hooker EMPTY = chain -> new ArrayList<String>();

    private static boolean validName(Object value) {
        return value instanceof String s && !s.isEmpty() && !"unknown".equals(s);
    }

    static void server(Hooks h) {
        h.attempt("framework lists", () -> lists(h));
        h.attempt("launch exclusion", () -> launchExclusion(h));
        h.attempt("service lists", () -> {
            Class<?> impl = h.type(WM + "MiuiFreeformServiceImpl");
            h.bind(impl, "getFreeformBlackList", List.class, EMPTY);
            h.bind(impl, "getFreeformBlackList", List.class, EMPTY,
                    Context.class, HashMap.class, boolean.class);
            h.bind(impl, "getAbnormalFreeformBlackList", List.class, EMPTY, boolean.class);
            // Used after task lookup, enterprise and App Lock checks in getTaskResizeableForFreeform.
            h.bind(impl, "inFreeformWhiteList", boolean.class,
                    c -> validName(c.getArg(0)) ? Boolean.TRUE : c.proceed(), String.class);
        });
        h.attempt("freeform activity size", () -> activitySize(h));
        h.attempt("task eligibility callers", () -> {
            Class<?> area = h.type(WM + "TaskDisplayArea");
            h.deopt(h.type(WM + "Task"), "supportsMultiWindowInDisplayAreaForFreeForm", area);
            h.deopt(h.type(WM + "ActivityTaskManagerServiceImpl"), "getTaskResizeableForFreeform", int.class);
            h.deopt(h.type(WM + "MiuiFreeFormManagerService"), "isNormalFreeForm",
                    h.type(WM + "Task"), String.class);
        });
    }

    static void client(Hooks h) {
        h.attempt("framework lists", () -> lists(h));
        h.attempt("client package eligibility", () -> {
            Class<?> utils = h.type(UTILS);
            h.bind(utils, "getFreeformBlackList", List.class, EMPTY, Context.class);
            h.bind(utils, "getFreeformBlackList", List.class, EMPTY,
                    Context.class, HashMap.class, boolean.class);
            // Xiaomi's suggestion list and normal-window size calculation consult this flag.
            h.bind(utils, "isForceResizeable", boolean.class, c -> true);
            h.bind(utils, "packageSupportFreeform", boolean.class,
                    c -> c.getArg(0) != null && validName(c.getArg(1)) ? Boolean.TRUE : c.proceed(),
                    Context.class, String.class);
            h.deopt(h.type(ADAPTER), "calFreeformSuggestionList", Context.class, List.class, HashMap.class);
            h.deopt(utils, "isNormalFreeForm", Context.class, String.class, h.type("android.app.TaskInfo"));
        });
    }

    private static void lists(Hooks h) throws ClassNotFoundException {
        Class<?> a = h.type(ADAPTER);
        for (String name : new String[]{"getFreeformBlackList", "getAbnormalFreeformBlackList",
                "getStartFromFreeformBlackList", "getForegroundPinAppBlackList"}) {
            if ("getAbnormalFreeformBlackList".equals(name)) {
                h.bind(a, name, List.class, EMPTY, boolean.class);
            } else {
                h.bind(a, name, List.class, EMPTY);
            }
            h.bind(a, name + "FromCloud", List.class, EMPTY, Context.class);
        }
    }

    private static void launchExclusion(Hooks h) throws ReflectiveOperationException {
        Class<?> a = h.type(ADAPTER);
        // addLaunchFreeformActivityOptionIfNeed reads this field directly. Clear the original
        // monitor-protected list only after ATMS has loaded settings, then reject cloud refills.
        Field list = Hooks.field(a, "START_FROM_FREEFORM_BLACK_LIST_ACTIVITY", List.class);
        h.bind(a, "setStartFromFreeformBlackList", void.class,
                c -> c.proceed(new Object[]{new ArrayList<String>()}), List.class);
        h.bind(h.type(WM + "ActivityTaskManagerService"), "retrieveSettings", void.class, c -> {
            Object result = c.proceed();
            if (list.get(null) instanceof List<?> entries) {
                synchronized (entries) {
                    entries.clear();
                }
            }
            return result;
        }, ContentResolver.class);
    }

    private static void activitySize(Hooks h) throws ReflectiveOperationException {
        Class<?> impl = h.type(WM + "ActivityRecordImpl");
        Class<?> record = h.type(WM + "ActivityRecord");
        Class<?> atms = h.type(WM + "ActivityTaskManagerService");
        Class<?> area = h.type(WM + "TaskDisplayArea");
        Field ar = Hooks.field(impl, "mAr", record);
        Field service = Hooks.field(record, "mAtmService", atms);
        Field multi = Hooks.field(atms, "mSupportsMultiWindow", boolean.class);
        Method standard = Hooks.method(h.type(WM + "ConfigurationContainer"),
                "isActivityTypeStandard", boolean.class);

        h.bind(impl, "supportsMultiWindowInDisplayAreaForFreeForm", boolean.class, c -> {
            Object original = c.proceed();
            if (!Boolean.FALSE.equals(original) || c.getArg(0) == null) return original;
            Object activity = ar.get(c.getThisObject());
            if (activity == null || !Boolean.TRUE.equals(standard.invoke(activity))) return original;
            Object manager = service.get(activity);
            return manager != null && multi.getBoolean(manager);
        }, area);
        h.deopt(record, "supportsFreeformInDisplayArea", area);
    }

    private WindowPolicy() {}
}
