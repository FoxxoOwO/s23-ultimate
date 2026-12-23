package com.s23.enhancements;

import android.content.Context;
import android.os.Binder;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.inputmethod.EditorInfo;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Inside Samsung One UI Home ({@code com.sec.android.app.launcher}), lets pressing Enter / Search
 * on the keyboard in Finder immediately open the first matching result.
 */
public final class FinderEnterHook {

    private static final String TAG = "S23Enhancer";
    public static final String PREF_ENABLED = PrefKeys.LAUNCHER_FINDER_ENTER_OPENS_FIRST;

    private static final String FINDER_SEARCH_VIEW_TOKEN = "FinderSearchView";
    private static final String APP_ICON_VIEW_TOKEN = "AppIconView";
    private static final long DEBOUNCE_MS = 250L;
    private static final long KEY_PAIR_TIMEOUT_MS = 1500L;

    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);
    private static volatile long sLastTriggerMs;
    private static volatile long sConsumedEnterDownMs;

    private static final class ScoredView {
        View view;
        int y = Integer.MAX_VALUE;
        int x = Integer.MAX_VALUE;

        void consider(View candidate) {
            int[] loc = new int[2];
            candidate.getLocationOnScreen(loc);
            if (loc[1] < y || (loc[1] == y && loc[0] < x)) {
                y = loc[1];
                x = loc[0];
                view = candidate;
            }
        }
    }

    private FinderEnterHook() {
    }

    /** Pure-JVM check: true for IME actions that represent submitting a search query. */
    public static boolean isSubmitAction(int actionCode) {
        return actionCode == EditorInfo.IME_ACTION_SEARCH
                || actionCode == EditorInfo.IME_ACTION_GO
                || actionCode == EditorInfo.IME_ACTION_DONE
                || actionCode == EditorInfo.IME_NULL;
    }

    /** Pure-JVM check: true for hardware/soft enter key codes. */
    public static boolean isEnterKeyCode(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER;
    }

    /** Pure-JVM check: identifies One UI's Finder search bar class name. */
    public static boolean isFinderSearchViewClassName(String className) {
        return className != null && className.contains(FINDER_SEARCH_VIEW_TOKEN);
    }

    /** Backwards-compatible 2-arg filter overload. */
    public static boolean isIgnoredClickTarget(String className, String contentDesc) {
        return isIgnoredClickTarget(className, contentDesc, null);
    }

    /**
     * Pure-JVM filter to skip header/control buttons inside Finder's results list (e.g.
     * "More", "Expand", "Collapse", "Clear", "Settings", "Menu").
     */
    public static boolean isIgnoredClickTarget(String className, String contentDesc, String labelText) {
        if (className != null) {
            String c = className.toLowerCase(Locale.ROOT);
            if (c.contains("header") || c.contains("title") || c.contains("scrollbar")) {
                return true;
            }
        }
        return isIgnoredLabel(contentDesc) || isIgnoredLabel(labelText);
    }

    private static boolean isIgnoredLabel(String raw) {
        if (raw == null || raw.isEmpty()) return false;
        String d = raw.trim().toLowerCase(Locale.ROOT);
        return d.equals("more") || d.equals("více") || d.equals("vice")
                || d.contains("expand") || d.contains("rozbalit")
                || d.contains("collapse") || d.contains("sbalit")
                || d.contains("clear") || d.contains("vymazat")
                || d.contains("delete") || d.contains("smazat")
                || d.equals("search") || d.equals("hledat")
                || d.equals("settings") || d.equals("nastavení")
                || d.equals("menu") || d.contains("more options")
                || d.contains("další možnosti");
    }

    private static boolean isEnabled(HookEntry entry, Context ctx) {
        if (ctx != null) {
            long token = Binder.clearCallingIdentity();
            try {
                int v = Settings.Global.getInt(
                        ctx.getContentResolver(), SettingsMirror.PREFIX + PREF_ENABLED, -1);
                if (v >= 0) return v != 0;
            } catch (Throwable ignored) {
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }
        return entry.isPref(PREF_ENABLED, false);
    }

    public static void install(HookEntry entry, ClassLoader cl) {
        if (!INSTALLED.compareAndSet(false, true)) return;
        try {
            Method onEditorAction = HookEntry.findMethod(TextView.class, "onEditorAction", int.class);
            if (onEditorAction != null) {
                entry.hook(onEditorAction).intercept(chain -> {
                    Object self = chain.getThisObject();
                    if (self instanceof TextView && chain.getArgs().size() > 0
                            && chain.getArg(0) instanceof Integer) {
                        int actionCode = (Integer) chain.getArg(0);
                        TextView tv = (TextView) self;
                        if (isSubmitAction(actionCode) && handleEnter(entry, tv)) {
                            return null;
                        }
                    }
                    return chain.proceed();
                });
            }

            Method dispatchKey = HookEntry.findMethod(View.class, "dispatchKeyEvent", KeyEvent.class);
            if (dispatchKey != null) {
                entry.hook(dispatchKey).intercept(chain -> {
                    Object self = chain.getThisObject();
                    if (self instanceof TextView && chain.getArgs().size() > 0
                            && chain.getArg(0) instanceof KeyEvent) {
                        KeyEvent ev = (KeyEvent) chain.getArg(0);
                        if (isEnterKeyCode(ev.getKeyCode())) {
                            int action = ev.getAction();
                            long now = SystemClock.elapsedRealtime();
                            if (action == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) {
                                if (handleEnter(entry, (TextView) self)) {
                                    sConsumedEnterDownMs = now;
                                    return Boolean.TRUE;
                                }
                            } else if (action == KeyEvent.ACTION_DOWN
                                    && ev.getRepeatCount() > 0
                                    && sConsumedEnterDownMs > 0L
                                    && now - sConsumedEnterDownMs < KEY_PAIR_TIMEOUT_MS) {
                                return Boolean.TRUE;
                            } else if (action == KeyEvent.ACTION_UP
                                    && sConsumedEnterDownMs > 0L
                                    && now - sConsumedEnterDownMs < KEY_PAIR_TIMEOUT_MS) {
                                sConsumedEnterDownMs = 0L;
                                return Boolean.TRUE;
                            }
                        }
                    }
                    return chain.proceed();
                });
            }
            Log.i(TAG, "FinderEnterHook installed");
        } catch (Throwable t) {
            Log.w(TAG, "FinderEnterHook install failed: " + t);
        }
    }

    private static boolean handleEnter(HookEntry entry, TextView tv) {
        if (tv == null) return false;
        CharSequence text = tv.getText();
        if (text == null || text.toString().trim().isEmpty()) return false;
        if (!isInsideFinderSearchView(tv)) return false;
        if (!isEnabled(entry, tv.getContext())) return false;

        long now = SystemClock.elapsedRealtime();
        if (now - sLastTriggerMs < DEBOUNCE_MS) return true;

        View root = tv.getRootView();
        if (!(root instanceof ViewGroup)) return false;

        View resultsList = findResultsRecyclerView((ViewGroup) root, tv);
        if (resultsList == null) return false;

        View target = findFirstResultClickTarget(resultsList);
        if (target == null) return false;

        sLastTriggerMs = now;
        Log.i(TAG, "FinderEnterHook: clicking first result "
                + target.getClass().getSimpleName()
                + " for query len=" + text.length());
        return target.performClick();
    }

    private static boolean isInsideFinderSearchView(View v) {
        ViewParent p = v.getParent();
        int depth = 0;
        while (p != null && depth < 12) {
            if (isFinderSearchViewClassName(p.getClass().getName())) {
                return true;
            }
            p = p.getParent();
            depth++;
        }
        return false;
    }

    private static boolean hasHeaderAncestor(View v, View stopAt) {
        ViewParent p = v.getParent();
        int depth = 0;
        while (p instanceof View && p != stopAt && depth < 5) {
            String name = p.getClass().getName().toLowerCase(Locale.ROOT);
            if (name.contains("header") || name.contains("title")) {
                return true;
            }
            p = p.getParent();
            depth++;
        }
        return false;
    }

    private static ViewGroup findResultsRecyclerView(ViewGroup root, View searchInput) {
        int inputY = screenY(searchInput);
        ViewGroup preferredBelow = null;
        ViewGroup preferredAny = null;
        ViewGroup fallbackBelow = null;
        ViewGroup fallbackAny = null;
        ArrayDeque<View> queue = new ArrayDeque<>();
        queue.add(root);
        while (!queue.isEmpty()) {
            View cur = queue.poll();
            if (!(cur instanceof ViewGroup) || !cur.isShown() || cur.getAlpha() <= 0.1f) continue;
            ViewGroup vg = (ViewGroup) cur;
            if (vg.getWidth() > 0 && vg.getHeight() > 0
                    && vg.getChildCount() > 0 && !isAncestorOf(vg, searchInput)) {
                String name = vg.getClass().getName();
                boolean below = screenY(vg) >= inputY;
                if (name.contains("EnterAnimateRecyclerView")
                        || name.contains("AnimatableRecyclerView")) {
                    if (below && preferredBelow == null) preferredBelow = vg;
                    if (preferredAny == null) preferredAny = vg;
                } else if (name.contains("RecyclerView")) {
                    if (below && fallbackBelow == null) fallbackBelow = vg;
                    if (fallbackAny == null) fallbackAny = vg;
                }
            }
            for (int i = 0; i < vg.getChildCount(); i++) {
                View child = vg.getChildAt(i);
                if (child instanceof ViewGroup && child.isShown() && child.getAlpha() > 0.1f) {
                    queue.add(child);
                }
            }
        }
        if (preferredBelow != null) return preferredBelow;
        if (preferredAny != null) return preferredAny;
        if (fallbackBelow != null) return fallbackBelow;
        return fallbackAny;
    }

    private static boolean isAncestorOf(ViewGroup parent, View target) {
        ViewParent p = target.getParent();
        while (p != null) {
            if (p == parent) return true;
            p = p.getParent();
        }
        return false;
    }

    private static View findFirstResultClickTarget(View resultsRoot) {
        if (!(resultsRoot instanceof ViewGroup)) return null;
        ViewGroup rv = (ViewGroup) resultsRoot;
        ScoredView bestAppIcon = new ScoredView();
        collectBestAppIcon(rv, rv, 0, bestAppIcon);

        ScoredView bestCompositeRow = new ScoredView();
        ScoredView bestAnyRow = new ScoredView();
        collectBestRow(rv, rv, 0, bestCompositeRow, bestAnyRow);

        ScoredView bestRow = bestCompositeRow.view != null ? bestCompositeRow : bestAnyRow;
        if (bestAppIcon.view != null && bestAppIcon.y <= bestRow.y) {
            return bestAppIcon.view;
        }
        if (bestRow.view != null) {
            return bestRow.view;
        }
        return bestAppIcon.view;
    }

    private static void collectBestAppIcon(View v, View root, int depth, ScoredView best) {
        if (v == null || depth > 7 || !v.isShown() || v.getAlpha() <= 0.5f) return;
        if (v.getWidth() <= 0 || v.getHeight() <= 0) return;
        if (v.getClass().getName().contains(APP_ICON_VIEW_TOKEN)) {
            View clickable = null;
            if (v.isClickable() && v.isEnabled()) {
                clickable = v;
            } else {
                ViewParent p = v.getParent();
                int steps = 0;
                while (p instanceof View && steps < 3) {
                    View pv = (View) p;
                    if (pv.isClickable() && pv.isEnabled()) {
                        clickable = pv;
                        break;
                    }
                    p = p.getParent();
                    steps++;
                }
            }
            if (clickable != null && !hasHeaderAncestor(clickable, root)) {
                best.consider(clickable);
            }
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                collectBestAppIcon(vg.getChildAt(i), root, depth + 1, best);
            }
        }
    }

    private static void collectBestRow(View v, View root, int depth,
                                       ScoredView bestComposite, ScoredView bestAny) {
        if (v == null || depth > 6 || !v.isShown() || v.getAlpha() <= 0.5f) return;
        if (v.getWidth() <= 0 || v.getHeight() <= 0) return;
        if (depth > 0 && v.isClickable() && v.isEnabled() && !hasHeaderAncestor(v, root)) {
            String cls = v.getClass().getName();
            CharSequence descCs = v.getContentDescription();
            String desc = descCs != null ? descCs.toString() : null;
            String label = (v instanceof TextView && ((TextView) v).getText() != null)
                    ? ((TextView) v).getText().toString() : null;
            if (!isIgnoredClickTarget(cls, desc, label)) {
                if (v instanceof ViewGroup) {
                    bestComposite.consider(v);
                } else {
                    bestAny.consider(v);
                }
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                collectBestRow(vg.getChildAt(i), root, depth + 1, bestComposite, bestAny);
            }
        }
    }

    private static int screenY(View v) {
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        return loc[1];
    }
}
