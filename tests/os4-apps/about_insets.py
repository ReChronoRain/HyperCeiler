# SPDX-License-Identifier: AGPL-3.0-or-later
"""检查关于页初始边距与可跳过的背景初始化解耦，并回放提前退出和重复分发。"""
from pathlib import Path
import tempfile
import subprocess

root = Path(__file__).resolve().parents[2]
source = (root/'app/src/main/java/com/sevtinge/hyperceiler/about/AboutSettingsFragment.java').read_text('utf8')
start = source.index('mRootView = inflater.inflate(')
init = 'mViewInitPadding = new ViewUtils.RelativePadding(mRootView);'
assert source.count(init) == 1 and start < source.index(init) < source.index('super.onCreateView(', start)
destroy = source[source.index('public void onDestroyView()'):]
assert 'mRootView = null;' in destroy and 'mViewInitPadding = null;' in destroy
offset = source.index('public void onContentInsetChanged(')
method = source[offset:source.index('@Override', offset)]
code = """
class Parent {
    static class Rect { int left = 3, right = 7, top = 11; }
    public void onContentInsetChanged(Rect rect) {}
}
class Check extends Parent {
    static class Root { int left = 2, right = 4, bottom = 1; boolean rtl; }
    static class ViewUtils {
        static boolean isLayoutRtl(Root r) { return r.rtl; }
        static class RelativePadding {
            int start, end, bottom;
            RelativePadding(Root r) { start = r.left; end = r.right; bottom = r.bottom; }
            RelativePadding(RelativePadding r) { start = r.start; end = r.end; bottom = r.bottom; }
            void applyToView(Root r) { r.left = start; r.right = end; r.bottom = bottom; }
        }
    }
    int calls;
    void setRecyclerViewPadding() { calls++; }
    Root mRootView;
    ViewUtils.RelativePadding mViewInitPadding;
    void create() { mRootView = new Root(); """ + init + """ }
""" + method + """
    public static void main(String[] args) {
        Check page = new Check();
        page.onContentInsetChanged(new Rect());
        page.mRootView = new Root();
        page.onContentInsetChanged(new Rect());
        page.create();
        page.onContentInsetChanged(null);
        assert page.calls == 0;
        for (int i = 0; i < 3; i++) page.onContentInsetChanged(new Rect());
        assert page.mRootView.left == 5 && page.mRootView.right == 11 && page.mRootView.bottom == 11;
        page.mRootView.rtl = true;
        page.onContentInsetChanged(new Rect());
        assert page.mRootView.left == 9 && page.mRootView.right == 7;
        page.mRootView = null;
        page.mViewInitPadding = null;
        page.onContentInsetChanged(new Rect());
        page.create();
        page.onContentInsetChanged(new Rect());
        assert page.mRootView.left == 5 && page.calls == 5;
    }
}
"""
with tempfile.TemporaryDirectory() as folder:
    f = Path(folder) / 'Check.java'
    f.write_text(code, encoding='utf8')
    subprocess.run(['javac', '-encoding', 'UTF-8', str(f)], check=True)
    subprocess.run(['java', '-ea', '-cp', folder, 'Check'], check=True)
print('关于页提前退出、空回调、重复分发、反向布局和重建检查通过')
