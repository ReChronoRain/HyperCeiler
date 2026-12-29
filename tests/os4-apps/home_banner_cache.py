# SPDX-License-Identifier: AGPL-3.0-or-later
"""编译首页提示栏实际的预取与缓存方法。验证成功、失败、延迟、失效和拒绝调度路径。"""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
home = root / 'app/src/main/java/com/sevtinge/hyperceiler/home'
code = (home / 'banner/HomePageBannerManager.java').read_text('utf8')
methods = code[code.index('    private static CompletableFuture<Boolean> pendingSignature;'):
               code.index('    private static List<BannerBean> buildBannerList(')]
assert 'if (!checkSignature(context))' in code
assert 'HomePageBannerManager.prepareSignature(activity);' in (home / 'task/AppInitializer.java').read_text('utf8')

template = """
import java.util.*;
import java.util.concurrent.*;

final class BannerTest {
    static final Object CACHE_LOCK = new Object();
    static final long BANNER_CACHE_TTL_MS = 300000;
    static List<BannerBean> sCachedBannerList;
    static long sCachedAtUptimeMs;
    static String sCachedSafeModeState;
    static String state = "";
    static int reads;
    static String getCurrentSafeModeState() { reads++; return state; }
    static final class SystemClock {
        static long now;
        static long uptimeMillis() { return now; }
    }
    static final class Context {
        Context getApplicationContext() { return app; }
    }
    static final Context page = new Context(), app = new Context();
    static final class SignUtils {
        static int calls;
        static boolean valid, crash;
        static Context last;
        static boolean isSignCheckPass(Context c) {
            calls++;
            last = c;
            if (crash) throw new IllegalStateException();
            return valid;
        }
    }
    static final class ThreadPoolManager {
        static final Queue<Runnable> queue = new ArrayDeque<>();
        static boolean reject;
        static Executor getInstance() {
            return r -> {
                if (reject) throw new RejectedExecutionException();
                queue.add(r);
            };
        }
    }
    record BannerBean(boolean valid) {}
    static List<BannerBean> buildBannerList(Context c) {
        return List.of(new BannerBean(checkSignature(c)));
    }

""" + methods + """
    static boolean read() { return getLocalBannerBeans(page).get(0).valid(); }
    public static void main(String[] args) {
        var queue = ThreadPoolManager.queue;
        for (boolean valid : new boolean[]{false, true}) {
            invalidateCache();
            SignUtils.valid = valid;
            int start = SignUtils.calls;
            prepareSignature(page);
            prepareSignature(page);
            assert queue.size() == 1;
            queue.remove().run();
            assert SignUtils.last == app;
            reads = 0;
            assert read() == valid && reads == 1;
            var same = getLocalBannerBeans(page);
            prepareSignature(page);
            assert queue.isEmpty() && same == getLocalBannerBeans(page);
            assert SignUtils.calls == start + 1 && !needsRefresh();
            try {
                same.clear();
                throw new AssertionError();
            } catch (UnsupportedOperationException expected) {}
            SignUtils.valid = !valid;
            state += "x";
            assert needsRefresh() && read() != valid && SignUtils.calls == start + 2;
            SystemClock.now += BANNER_CACHE_TTL_MS;
            assert needsRefresh() && read() != valid && SignUtils.calls == start + 3;
        }
        invalidateCache();
        SignUtils.valid = false;
        prepareSignature(page);
        assert !read() && SignUtils.last == page;
        SignUtils.valid = true;
        queue.remove().run();
        assert !read();
        invalidateCache();
        prepareSignature(page);
        queue.remove().run();
        invalidateCache();
        SignUtils.valid = false;
        assert !read();
        invalidateCache();
        SignUtils.crash = true;
        prepareSignature(page);
        queue.remove().run();
        SignUtils.crash = false;
        assert !read() && SignUtils.last == page;
        invalidateCache();
        ThreadPoolManager.reject = true;
        prepareSignature(page);
        assert queue.isEmpty() && !read() && SignUtils.last == page;
        System.out.println("提示栏预取、同步回退、异常、缓存失效与只读快照检查通过");
    }
}
"""
with tempfile.TemporaryDirectory() as directory:
    file = Path(directory) / 'BannerTest.java'
    file.write_text(template, encoding='utf8')
    subprocess.run(['javac', '-encoding', 'UTF-8', str(file)], check=True)
    subprocess.run(['java', '-ea', '-cp', directory, 'BannerTest'], check=True)
