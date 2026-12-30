package dev.popsicle.freepin;

import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedModule;

/** API 102 entry point. There is one module object per process. */
public final class FreePin extends XposedModule {
    private static final Set<String> CLIENTS = Set.of(
            "com.android.systemui", "com.miui.securitycenter", "com.miui.home");
    private final AtomicBoolean installed = new AtomicBoolean();
    private String process;
    private boolean server;

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        process = param.getProcessName();
        server = param.isSystemServer();
    }

    @Override
    public void onSystemServerStarting(SystemServerStartingParam param) {
        if (!installed.compareAndSet(false, true)) return;
        Hooks h = new Hooks(this, param.getClassLoader());
        h.attempt("server window policy", () -> WindowPolicy.server(h));
        h.attempt("foreground pin", () -> PinProtection.foreground(h));
        h.attempt("pin tracking", () -> PinProtection.install(h));
        h.summary("system");
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        String pkg = param.getPackageName();
        if (server || !param.isFirstPackage() || !CLIENTS.contains(pkg)) return;
        // DockWindowManagerService and DockMonitorService live in distinct processes.
        boolean sidebar = "com.miui.securitycenter".equals(pkg)
                && ("com.miui.securitycenter:ui".equals(process)
                || "com.miui.securitycenter.remote".equals(process));
        if (!pkg.equals(process) && !sidebar) return;
        if (!installed.compareAndSet(false, true)) return;
        Hooks h = new Hooks(this, param.getClassLoader());
        h.attempt("client window policy", () -> WindowPolicy.client(h));
        h.summary(process);
    }
}
