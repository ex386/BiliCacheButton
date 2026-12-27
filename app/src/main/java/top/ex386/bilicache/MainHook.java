package top.ex386.bilicache;

import android.app.Application;
import android.app.Instrumentation;
import android.os.Bundle;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * LSPosed 模块：让哔哩哔哩 (tv.danmaku.bili) 播放页强制显示「缓存」按钮。
 *
 * 目标版本：7.52.0 (versionCode 7520200)
 * 只作用于 tv.danmaku.bili，不修改其他应用。
 *
 * Hook 点（均来自对 7.52.0 APK 的反编译结果）：
 *  1) tv.danmaku.bili.ui.video.data.network.a#x()          -> 旧播放页 canDownload 标志（决定点击是否弹出面板）
 *  2) tv.danmaku.bili.videopage.data.view.model.BiliVideoDetail#canDownload() -> 下载面板二次校验
 *  3) tv.danmaku.bili.ui.video.videodetail.function.MenuFuncSegment#H0()      -> 旧播放页菜单项白名单
 *  4) com.bilibili.ship.theseus.united.page.view.a#i()     -> 新播放页 Rights.canDownload
 *  5) com.bilibili.ship.theseus.united.page.view.n#a()     -> 新播放页 Rights 对象内的 canDownload
 *  6) com.bilibili.ship.theseus.united.page.toolbar.MenuService#t() -> 新播放页菜单项白名单
 */
public class MainHook implements IXposedHookLoadPackage {

    private static final String TAG = "BiliCacheBTN";
    private static final String TARGET_PKG = "tv.danmaku.bili";
    private static final String ITEM_ID = "VIDEO_DOWNLOAD";

    /** 已安装的 hook 标记，避免重复 hook（重试时使用） */
    private static final Set<String> DONE = new HashSet<>();
    private static volatile boolean retryHookInstalled = false;

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        if (!TARGET_PKG.equals(lpparam.packageName)) {
            return;
        }
        log("handleLoadPackage pkg=" + lpparam.packageName
                + " process=" + lpparam.processName
                + " isFirstApplication=" + lpparam.isFirstApplication);

        installHooks(lpparam.classLoader);

        // 兜底：某些环境（加固 / 延迟加载 / 多 dex）在 handleLoadPackage 阶段还取不到目标类，
        // 这里在 Application 创建时再试一次。失败不影响应用运行。
        if (!retryHookInstalled) {
            retryHookInstalled = true;
            try {
                XposedBridge.hookAllMethods(Instrumentation.class, "callApplicationOnCreate",
                        new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                try {
                                    Object app = param.args != null && param.args.length > 0 ? param.args[0] : null;
                                    if (app instanceof Application) {
                                        installHooks(app.getClass().getClassLoader());
                                    } else {
                                        installHooks(lpparam.classLoader);
                                    }
                                } catch (Throwable t) {
                                    log("retry install failed: " + t);
                                }
                            }
                        });
            } catch (Throwable t) {
                log("install retry hook failed: " + t);
            }
        }
    }

    private void installHooks(ClassLoader cl) {
        if (cl == null) {
            return;
        }

        // ---------- 旧播放页（VideoDetailsActivity 路径） ----------

        // 1) network.a#x()  == mRights.canDownload，H0() 与点击处理都读它
        hookReturnTrue(cl, "tv.danmaku.bili.ui.video.data.network.a", "x");

        // 2) BiliVideoDetail#canDownload()  -- 下载面板 download.e.c() 二次校验会用到
        hookReturnTrue(cl, "tv.danmaku.bili.videopage.data.view.model.BiliVideoDetail", "canDownload");

        // 3) 菜单项白名单：H0() 返回 ArrayList<String>
        hookWhitelist(cl, "tv.danmaku.bili.ui.video.videodetail.function.MenuFuncSegment", "H0");

        // ---------- 新播放页（UnitedBizDetailsActivity / theseus united 路径） ----------

        // 4) view.a#i()  == Rights.canDownload（新页点击前判断）
        hookReturnTrue(cl, "com.bilibili.ship.theseus.united.page.view.a", "i");

        // 5) view.n#a()  == Rights 对象里的 canDownload 字段
        hookReturnTrue(cl, "com.bilibili.ship.theseus.united.page.view.n", "a");

        // 6) 新播放页菜单项白名单：t() 返回 ArrayList<String>
        hookWhitelist(cl, "com.bilibili.ship.theseus.united.page.toolbar.MenuService", "t");
    }

    /**
     * 让无参布尔方法恒返回 true。
     */
    private void hookReturnTrue(ClassLoader cl, final String className, final String methodName) {
        String key = className + "#" + methodName;
        if (DONE.contains(key)) {
            return;
        }
        try {
            final Class<?> clazz = XposedHelpers.findClass(className, cl);
            XposedBridge.hookAllMethods(clazz, methodName, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (param.method != null
                                && param.method instanceof java.lang.reflect.Method
                                && ((java.lang.reflect.Method) param.method).getParameterTypes().length == 0) {
                            Object old = param.getResult();
                            if (old instanceof Boolean && ((Boolean) old)) {
                                return;
                            }
                            param.setResult(Boolean.TRUE);
                            log(className + "#" + methodName + " -> true (was " + old + ")");
                        }
                    } catch (Throwable t) {
                        log("setResult failed " + className + "#" + methodName + ": " + t);
                    }
                }
            });
            DONE.add(key);
            log("hooked " + key);
        } catch (Throwable t) {
            log("hook failed " + key + ": " + t);
        }
    }

    /**
     * 在菜单项白名单（ArrayList&lt;String&gt;）里补上 VIDEO_DOWNLOAD。
     */
    private void hookWhitelist(ClassLoader cl, final String className, final String methodName) {
        String key = className + "#" + methodName;
        if (DONE.contains(key)) {
            return;
        }
        try {
            final Class<?> clazz = XposedHelpers.findClass(className, cl);
            XposedBridge.hookAllMethods(clazz, methodName, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Object result = param.getResult();
                        if (!(result instanceof List)) {
                            return;
                        }
                        @SuppressWarnings("unchecked")
                        List<Object> list = (List<Object>) result;
                        if (list.contains(ITEM_ID)) {
                            return;
                        }
                        // 尽量插在 WATCH_LATER 之后，保持与原生顺序一致；否则插到最前
                        int idx = list.indexOf("WATCH_LATER");
                        if (idx >= 0 && idx + 1 <= list.size()) {
                            list.add(idx + 1, ITEM_ID);
                        } else {
                            list.add(0, ITEM_ID);
                        }
                        log(className + "#" + methodName + " injected " + ITEM_ID);
                    } catch (Throwable t) {
                        log("inject failed " + className + "#" + methodName + ": " + t);
                    }
                }
            });
            DONE.add(key);
            log("hooked " + key);
        } catch (Throwable t) {
            log("hook failed " + key + ": " + t);
        }
    }

    private static void log(String msg) {
        try {
            XposedBridge.log(TAG + ": " + msg);
        } catch (Throwable ignored) {
        }
        try {
            android.util.Log.i(TAG, msg);
        } catch (Throwable ignored) {
        }
    }
}
