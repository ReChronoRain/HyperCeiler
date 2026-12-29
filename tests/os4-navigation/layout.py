"""Exercise the real OS4 layout adapter on a JVM with small framework doubles."""
import subprocess
import tempfile
from pathlib import Path

PACKAGE = "com.sevtinge.hyperceiler.libhook.rules.systemui.navigation"
SOURCE = Path(__file__).resolve().parents[2] / "library/libhook/src/main/java" / PACKAGE.replace(".", "/")
STUBS = {
    "android/graphics/Point.java": "public class Point { public int x, y; }",
    "android/graphics/Insets.java": """
        public class Insets {
            public int left, top, right, bottom;
            public static Insets of(int l,int t,int r,int b) {
                Insets i = new Insets(); i.left=l; i.top=t; i.right=r; i.bottom=b; return i;
            }
        }""",
    "android/view/WindowManager.java": """
        public interface WindowManager {
            class LayoutParams {
                public static final int MATCH_PARENT=-1;
                public int width=-1, height=33, gravity=80;
                public Object[] providedInsets;
            }
        }""",
    "android/view/Gravity.java": "public class Gravity { public static final int VERTICAL_GRAVITY_MASK=112, BOTTOM=80; }",
    "android/view/WindowInsets.java": """
        public class WindowInsets { public static class Type { public static int navigationBars(){ return 2; } } }""",
    "android/view/Display.java": """
        public class Display {
            public static final int DEFAULT_DISPLAY=0;
            public int id, rotation;
            public int getDisplayId(){ return id; }
            public int getRotation(){ return rotation; }
            public void getRealSize(android.graphics.Point p){ p.x=1440; p.y=3200; }
        }""",
}
CHECK = """
import android.view.*;
import android.graphics.Insets;
public class LayoutTest {
    public static class Provider {
        public int type;
        public Insets value=Insets.of(0,0,0,33);
        Provider(int t){type=t;}
        public int getType(){return type;}
        public Insets getInsetsSize(){return value;}
        public Provider setInsetsSize(Insets i){value=i; return this;}
    }
    static void check(boolean b){ if (!b) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        for(int a=0;a<4;a++) for(int b=0;b<4;b++){
            boolean turn=(Math.abs(a-b)==1 || Math.abs(a-b)==3);
            check(NavigationBarLayout.landscape(1440,3200,a,b)==turn);
            check(NavigationBarLayout.landscape(3200,1440,a,b)!=turn);
        }
        check(!NavigationBarLayout.landscape(100,100,0,1));
        check(!NavigationBarLayout.landscape(200,300,0,-1));
        check(!NavigationBarLayout.landscape(200,300,0,5));
        for(int mode=0;mode<=14;mode++){
            Display d=new Display();
            WindowManager.LayoutParams l=new WindowManager.LayoutParams();
            Provider nav=new Provider(2), gesture=new Provider(16);
            l.providedInsets=new Object[]{gesture, null, nav};
            switch(mode){
                case 1: d.id=3; break;
                case 2: l.gravity=5; break;
                case 3: l.providedInsets=null; break;
                case 4: nav.type=4; break;
                case 5: gesture.type=2; break;
                case 6: nav.value=null; break;
                case 7: nav.value=Insets.of(1,0,0,0); break;
                case 8: l.width=48; break;
            }
            Insets old=nav.value;
            float density=mode==10?Float.NaN:523f/160;
            NavigationBarLayout.apply(l,d,mode==9?0:3,density,mode==11?-1:mode==13?0:16,
                mode==12?101:mode==14?10:24);
            check(gesture.value.bottom==33);
            if(mode==0 || mode>=13){
                check(l.height==(mode==14?33:78));
                check(nav.value.bottom==(mode==13?0:52));
            } else check(l.height==33 && old==nav.value);
        }
        System.out.println("OK navigation rotation, independent dimensions and provider guards");
    }
}
"""
with tempfile.TemporaryDirectory() as temp:
    root = Path(temp)
    for name, code in STUBS.items():
        file = root / name
        file.parent.mkdir(parents=True, exist_ok=True)
        package = ".".join(file.relative_to(root).parent.parts)
        file.write_text(f"package {package};\n{code}", encoding="utf8")
    (root / "LayoutTest.java").write_text(f"package {PACKAGE};\n{CHECK}", encoding="utf8")
    subprocess.run(["javac", "-d", root, SOURCE / "NavigationBarLayout.java", *root.rglob("*.java")], check=True)
    subprocess.run(["java", "-cp", root, PACKAGE + ".LayoutTest"], check=True)
