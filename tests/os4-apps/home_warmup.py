# SPDX-License-Identifier: AGPL-3.0-or-later
"""离线核对首页在延迟回调和空闲回调之间发生状态变化时的行为。"""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
page = (root / 'app/src/main/java/com/sevtinge/hyperceiler/ui/HomePageActivity.java').read_text('utf8')
body = page[page.index('    private void schedulePageWarmup('):page.index('    public void reloadPagesForLanguageChange(')]
assert page.count('schedulePageWarmup(1);') == 1
probe = '''
import java.util.*;
class Warmup {
    static class MessageQueue {
        interface IdleHandler { boolean queueIdle(); }
        IdleHandler next;
        void addIdleHandler(IdleHandler h){ assert next==null; next=h; }
    }
    static class Looper {
        static final MessageQueue queue = new MessageQueue();
        static Looper getMainLooper(){return new Looper();}
        MessageQueue getQueue(){return queue;}
    }
    boolean finishing, destroyed, focus=true, mScrolling;
    boolean isFinishing(){return finishing;}
    boolean isDestroyed(){return destroyed;}
    boolean hasWindowFocus(){return focus;}
    int selected;
    int getCurrentItem(){return selected;}
    Warmup mViewPager=this, mStartupHandler=this;
    MessageQueue.IdleHandler mStartupIdleHandler;
    List<Integer> pages=new ArrayList<>();
    Runnable delayed;
    void postDelayed(Runnable r,long delay){assert delayed==null && delay>0; delayed=r;}
    void ensurePageContentLoaded(int p){pages.add(p);}
    void timer(){var r=delayed;delayed=null;r.run();}
    void idle(){
        var h=Looper.queue.next;
        assert h!=null && h==mStartupIdleHandler;
        Looper.queue.next=null;
        assert !h.queueIdle() && mStartupIdleHandler==null;
    }
    void interrupt(int i){
        switch(i){
            case 0 -> finishing=true;
            case 1 -> destroyed=true;
            case 2 -> focus=false;
            case 3 -> mScrolling=true;
            case 4 -> selected=1;
            case 5 -> mViewPager=null;
        }
    }
    public static void main(String[] args){
        for(int i=0;i<6;i++)for(int phase=0;phase<5;phase++){
            var v=new Warmup();
            v.schedulePageWarmup(1);
            for(int step=0;step<4;step++){
                if(phase==step)v.interrupt(i);
                if(step%2==0)v.timer(); else v.idle();
                if(phase==step)break;
            }
            assert v.delayed==null && Looper.queue.next==null && v.mStartupIdleHandler==null;
            assert v.pages.equals(phase<2?List.of():phase<4?List.of(1):List.of(1,2));
        }
    }
''' + body + '}'
with tempfile.TemporaryDirectory() as tmp:
    f = Path(tmp) / 'Warmup.java'
    f.write_text(probe, 'utf8')
    subprocess.run(['javac', '-encoding', 'UTF-8', '-d', tmp, f], check=True)
    subprocess.run(['java', '-ea', '-cp', tmp, 'Warmup'], check=True, timeout=10)
print('首页空闲分批加载及六类中断条件的三十组样本通过。')
