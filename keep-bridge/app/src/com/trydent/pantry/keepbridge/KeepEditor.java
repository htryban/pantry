package com.trydent.pantry.keepbridge;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Edits a note with Keep's own code: the "note edit delegator" its widget uses to tick a box and its "add to list"
 * screen uses to add lines. That way Keep records, merges and uploads the edit like any other.
 *
 * Keep's class names are scrambled and change with every update, so nothing here is looked up by a scrambled
 * name. The widget receiver keeps its real name; the rest is found from there by the shape of the methods.
 */
final class KeepEditor {
    static final String WIDGET = "com.google.android.apps.keep.ui.widgets.singlenote.SingleNoteWidgetProvider";
    private static final long TIMEOUT_S = 8;

    private final Object delegator, source, coroutineContext;
    private final Method add, toggle, accountByName;
    private final Object accounts;
    private final Class<?> continuation;

    /** Call on the main thread, inside Keep. Throws when this version of Keep doesn't look as expected. */
    KeepEditor(Context ctx, ClassLoader cl) throws Exception {
        // A receiver gets its dependencies in onReceive; an action Keep doesn't know does nothing else.
        BroadcastReceiver widget = (BroadcastReceiver) cl.loadClass(WIDGET).getDeclaredConstructor().newInstance();
        widget.onReceive(ctx, new Intent(Bridge.ACTION_NOTHING));

        Object del = null;
        Method addM = null, toggleM = null;
        List<Field> fields = fields(widget.getClass());
        for (Field f : fields) {
            Method a = null, t = null;
            for (Method m : f.getType().getDeclaredMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 6 && p[1] == String.class && p[2] == List.class && isSource(p[3]) && p[4] == boolean.class && p[5].isInterface()) a = m;
                if (p.length == 5 && p[1] == String.class && p[2] == String.class && isSource(p[3]) && p[4].isInterface()) t = m;
            }
            if (a != null && t != null && f.get(widget) != null) {
                del = f.get(widget);
                addM = a;
                toggleM = t;
            }
        }
        if (del == null) throw new NoSuchMethodException("note editor");
        delegator = del;
        add = addM;
        toggle = toggleM;
        add.setAccessible(true);
        toggle.setAccessible(true);
        source = source(add.getParameterTypes()[3]);
        continuation = add.getParameterTypes()[5];

        Class<?> contextType = null;
        for (Method m : continuation.getMethods()) if (m.getParameterCount() == 0 && m.getReturnType() != void.class) contextType = m.getReturnType();
        Object scopeContext = null, accountsModel = null;
        Method byName = null;
        Class<?> accountType = add.getParameterTypes()[0];
        for (Field f : fields) {
            Object v = f.get(widget);
            if (v == null || !f.getType().isInterface()) continue;
            for (Method m : f.getType().getMethods()) {
                if (m.getParameterCount() != 0 || Modifier.isStatic(m.getModifiers())) continue;
                if (m.getReturnType() == contextType) {               // a coroutine scope
                    m.setAccessible(true);
                    scopeContext = m.invoke(v);
                } else if (m.getReturnType() == Object.class && f.getType().getMethods().length == 1 && accountsModel == null) { // a provider
                    m.setAccessible(true);
                    Object o = m.invoke(v);
                    Method n = o == null ? null : accountLookup(o.getClass(), accountType);
                    if (n != null) {
                        accountsModel = o;
                        byName = n;
                    }
                }
            }
        }
        if (scopeContext == null) throw new NoSuchMethodException("background scope");
        if (accountsModel == null) throw new NoSuchMethodException("accounts");
        coroutineContext = scopeContext;
        accounts = accountsModel;
        accountByName = byName;
    }

    /** Adds unchecked lines to the note. */
    void add(KeepNotes.Note n, List<String> texts) throws Exception {
        call(add, account(n), n.uuid, new ArrayList<>(texts), source, n.newItemsOnTop);
    }

    /** Ticks or unticks one line (Keep only has "the other way round", so check the current state first). */
    void toggle(KeepNotes.Note n, String itemId) throws Exception {
        call(toggle, account(n), n.uuid, itemId, source);
    }

    private Object account(KeepNotes.Note n) throws Exception {
        Object opt = accountByName.invoke(accounts, n.account, true);
        Method orElse = opt.getClass().getMethod("orElse", Object.class);
        Object a = orElse.invoke(opt, new Object[]{null});
        if (a == null) throw new IllegalStateException("account not found");
        return a;
    }

    /** Calls a Kotlin suspend function and waits for it. */
    private void call(Method m, Object... args) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        Object[] result = new Object[1];
        Object cont = Proxy.newProxyInstance(continuation.getClassLoader(), new Class<?>[]{continuation}, (proxy, method, a) -> {
            if (method.getDeclaringClass() == Object.class) {
                switch (method.getName()) {
                    case "hashCode": return System.identityHashCode(proxy);
                    case "equals": return proxy == a[0];
                    default: return "PantryContinuation";
                }
            }
            if (method.getParameterCount() == 0) return coroutineContext;
            result[0] = a[0];
            done.countDown();
            return null;
        });
        Object[] all = java.util.Arrays.copyOf(args, args.length + 1);
        all[args.length] = cont;
        Object r;
        try {
            r = m.invoke(delegator, all);
        } catch (InvocationTargetException e) {
            throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
        }
        if (r instanceof Enum && "COROUTINE_SUSPENDED".equals(((Enum<?>) r).name())) {
            if (!done.await(TIMEOUT_S, TimeUnit.SECONDS)) throw new java.util.concurrent.TimeoutException("edit");
            r = result[0];
        }
        // kotlin.Result.Failure: a small class whose only instance field is the Throwable
        if (r != null) {
            for (Field f : r.getClass().getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers()) && f.getType() == Throwable.class) {
                    f.setAccessible(true);
                    throw new IllegalStateException("edit failed", (Throwable) f.get(r));
                }
            }
        }
    }

    private static List<Field> fields(Class<?> c) {
        List<Field> out = new ArrayList<>();
        for (; c != null && c != BroadcastReceiver.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                f.setAccessible(true);
                out.add(f);
            }
        }
        return out;
    }

    private static Method accountLookup(Class<?> c, Class<?> accountType) {
        boolean returnsAccount = false;
        Method byName = null;
        for (Method m : c.getDeclaredMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (m.getReturnType() == accountType) returnsAccount = true;
            if (p.length == 2 && p[0] == String.class && p[1] == boolean.class && m.getReturnType().getSimpleName().equals("Optional")) byName = m;
        }
        if (!returnsAccount || byName == null) return null;
        byName.setAccessible(true);
        return byName;
    }

    /** The enum telling Keep where an edit came from; its constants keep their names. */
    private static boolean isSource(Class<?> c) { return c.isEnum() && source(c) != null; }

    private static Object source(Class<?> c) {
        for (Object o : c.getEnumConstants()) if (((Enum<?>) o).name().equals("ADD_TO_LIST_INTENT")) return o;
        return null;
    }
}
