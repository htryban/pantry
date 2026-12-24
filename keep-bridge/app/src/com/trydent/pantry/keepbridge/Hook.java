package com.trydent.pantry.keepbridge;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Runs inside Google Keep. Pantry can't reach Keep's notes from outside, so its requests are sent to Keep's
 * widget receiver (which any app may address, and which starts Keep when needed) and answered here.
 * Every other broadcast goes to Keep untouched. Log tag: PantryKeep.
 */
public class Hook extends XposedModule {
    private static final String TAG = "PantryKeep";
    private Bridge bridge;

    @Override
    public void onPackageReady(PackageReadyParam param) {
        if (!"com.google.android.keep".equals(param.getPackageName()) || bridge != null) return;
        ClassLoader cl = param.getClassLoader();
        try {
            Class<?> widget = cl.loadClass(KeepEditor.WIDGET);
            Method onReceive = widget.getMethod("onReceive", Context.class, Intent.class);
            bridge = new Bridge(cl, (m, t) -> log(Log.WARN, TAG, m, t));
            hook(onReceive).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Intent i = (Intent) chain.getArg(1);
                if (i == null || !Bridge.ACTION.equals(i.getAction()) || !widget.isInstance(chain.getThisObject())) return chain.proceed();
                bridge.onRequest((BroadcastReceiver) chain.getThisObject(), (Context) chain.getArg(0), i);
                return null;
            });
            log(Log.INFO, TAG, "ready");
        } catch (Throwable t) {
            log(Log.WARN, TAG, "not installed", t);
        }
    }
}
