package dev.popsicle.freepin;

import android.util.Log;

import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import io.github.libxposed.api.XposedInterface;

/** Resolve only named members with the ROM's exact signature, without running class initializers. */
final class Hooks {
    static final String WM = "com.android.server.wm.";
    private final XposedInterface api;
    private final ClassLoader loader;
    private int installed;
    private int skipped;

    Hooks(XposedInterface api, ClassLoader loader) {
        this.api = api;
        this.loader = loader;
    }

    interface Step {
        void run() throws ReflectiveOperationException;
    }

    void attempt(String what, Step step) {
        try {
            step.run();
        } catch (Throwable error) {
            skipped++;
            warn(what, error);
        }
    }

    Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    static Method method(Class<?> owner, String name, Class<?> result, Class<?>... args)
            throws ReflectiveOperationException {
        Method m = owner.getDeclaredMethod(name, args);
        if (m.getReturnType() != result || Modifier.isAbstract(m.getModifiers())) {
            throw new NoSuchMethodException(owner.getName() + "." + name + " signature mismatch");
        }
        m.setAccessible(true);
        return m;
    }

    static Field field(Class<?> owner, String name, Class<?> type) throws ReflectiveOperationException {
        Field f = owner.getDeclaredField(name);
        if (f.getType() != type) throw new NoSuchFieldException(owner.getName() + "." + name);
        f.setAccessible(true);
        return f;
    }

    void bind(Class<?> owner, String name, Class<?> result,
              XposedInterface.Hooker interceptor, Class<?>... args) {
        attempt(owner.getSimpleName() + "." + name, () -> {
            Method target = method(owner, name, result, args);
            api.hook(target).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(interceptor);
            installed++;
        });
    }

    // Callers of small inlinable ROM methods can already be compiled at boot.
    void deopt(Class<?> owner, String name, Class<?>... args) {
        try {
            Executable caller = "<init>".equals(name)
                    ? owner.getDeclaredConstructor(args) : owner.getDeclaredMethod(name, args);
            if (!api.deoptimize(caller)) info("deopt unavailable " + owner.getSimpleName() + "." + name);
        } catch (Throwable failure) {
            warn("deopt " + owner.getSimpleName() + "." + name, failure);
        }
    }

    void info(String message) {
        api.log(Log.INFO, "FreePin", message);
    }

    void warn(String message, Throwable error) {
        api.log(Log.WARN, "FreePin", message + " skipped (" + error.getClass().getSimpleName() + ")");
    }

    void summary(String where) {
        info(where + " API 102 hooks=" + installed + " skipped=" + skipped);
    }
}
