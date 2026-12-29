// SPDX-License-Identifier: AGPL-3.0-or-later
// From the project root: java tests/os4-apps/HotReloadManagerHost.java
// Optionally add --source <HotReloadManager.java> --baseline <old source> --linear.
// No Android SDK, device, service, system processes, or real-time sleeps are used.
import javax.tools.ToolProvider;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

public class HotReloadManagerHost {
    static final String RELATIVE =
        "library/core/src/main/java/com/sevtinge/hyperceiler/utils/HotReloadManager.java";
    static final String UTILS = "com.sevtinge.hyperceiler.utils";
    static final String SERVICE = "io.github.libxposed.service";

    public static void main(String[] args) throws Exception {
        Path source = Path.of(RELATIVE), baseline = null;
        boolean linear = false;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--source" -> source = Path.of(args[++i]);
                case "--baseline" -> baseline = Path.of(args[++i]);
                case "--linear" -> linear = true;
                default -> throw new IllegalArgumentException(args[i]);
            }
        }
        String before = baseline == null ? null : run(baseline, false);
        String after = run(source, linear);
        if (before != null && !before.equals(after))
            throw new AssertionError("Observable batch results or request order changed");
        System.out.println(before == null ? "PASS black-box checks" : "PASS identical public result traces");
    }

    private static String run(Path source, boolean linear) throws Exception {
        if (!Files.isRegularFile(source)) throw new FileNotFoundException(source.toString());
        System.out.println("source sha256=" + digest(Files.readAllBytes(source)));
        Path dir = Files.createTempDirectory("manager-host-");
        try {
            List<String> args = new ArrayList<>(List.of("--release", "17", "-encoding", "UTF-8",
                "-proc:none", "-classpath", dir.toString(), "-d", dir.toString()));
            for (var entry : files().entrySet()) {
                String path = entry.getKey();
                String pkg = path.substring(0, path.lastIndexOf('.'));
                Path file = dir.resolve(path.replace('.', '/') + ".java");
                Files.createDirectories(file.getParent());
                Files.writeString(file, "package " + pkg + ";\n" + entry.getValue());
                args.add(file.toString());
            }
            args.add(source.toString());
            var compiler = Objects.requireNonNull(ToolProvider.getSystemJavaCompiler(), "JDK required");
            if (compiler.run(null, null, null, args.toArray(String[]::new)) != 0)
                throw new AssertionError("Could not compile the actual production file");
            try (var loader = new URLClassLoader(new URL[]{dir.toUri().toURL()},
                                                ClassLoader.getPlatformClassLoader())) {
                var method = loader.loadClass(UTILS + ".Replay").getMethod("run", boolean.class);
                String trace = (String) method.invoke(null, linear);
                System.out.println("trace sha256=" + digest(trace.getBytes(StandardCharsets.UTF_8)));
                return trace;
            }
        } finally {
            try (var paths = Files.walk(dir)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    static String digest(byte[] payload) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload));
    }

    static Map<String,String> files() {
        var files = new LinkedHashMap<String,String>();
        for (String annotation : List.of("MainThread", "NonNull", "Nullable"))
            files.put("androidx.annotation." + annotation, "public @interface " + annotation + " {}");
        files.put("android.content.Context", "public class Context {public String getString(int n){return \"scope\";}}");
        files.put("android.os.Bundle", "public class Bundle {}");
        files.put("android.os.Looper", "public class Looper {public static Looper getMainLooper(){return new Looper();}}");
        files.put("android.text.TextUtils", "public class TextUtils {public static boolean isEmpty(CharSequence s){return s==null || s.length()==0;}}");
        files.put("com.sevtinge.hyperceiler.core.R",
            "public class R {public static class string { public static int settings_hot_reload_system_scope; }}");
        files.put("com.sevtinge.hyperceiler.common.log.AndroidLog", """
            public class AndroidLog {
                public static void w(String t, String m, Throwable... ignored) {}
                public static void d(String t, String m) {}
            }
            """);
        files.put(UTILS + ".PackagesUtils",
            "class PackagesUtils {static String getAppLabel(android.content.Context c,String name){return name;}}");
        files.put("android.os.Handler", """
            import java.util.*;
            public final class Handler {
                record Job(long time, int order, Runnable runnable) {}
                static int sequence;
                static long now;
                static final Queue<Job> queue = new PriorityQueue<>(
                    Comparator.comparingLong(Job::time).thenComparingInt(Job::order));
                public static boolean dispatching;
                public Handler(Looper looper) {}
                public boolean post(Runnable r) {return postDelayed(r,0);}
                public boolean postDelayed(Runnable r,long delay) {
                    if (delay!=0 && delay!=15000) throw new AssertionError("timeout changed");
                    queue.add(new Job(now+delay,sequence++,r));
                    return true;
                }
                public void removeCallbacks(Runnable r){queue.removeIf(j -> j.runnable==r);}
                public static void tick(long delta) {
                    long end=now+delta;
                    while(!queue.isEmpty() && queue.peek().time<=end){
                        var j=queue.remove();
                        now=j.time;
                        dispatching=true;
                        try { j.runnable.run(); } finally { dispatching=false; }
                    }
                    now=end;
                }
                public static boolean idle(){return queue.isEmpty();}
            }
            """);
        files.put(UTILS + ".ScopeManager", """
            import java.util.*;
            import io.github.libxposed.service.XposedService;
            final class ScopeManager {
                static XposedService service;
                static XposedService getService(){return service;}
                static List<String> getScopeSync(){return List.of();}
                // Same normalization as ScopeManager.kt for these ASCII fixtures.
                static String normalizeScopePackageName(String p){
                    return p==null || p.isBlank() ? null : p.strip().toLowerCase(Locale.ROOT);
                }
                static LinkedHashSet<String> normalizeScopePackages(Collection<String> pkgs) {
                    var normalized=new LinkedHashSet<String>();
                    if(pkgs!=null)for(String p:pkgs) {
                        String n=normalizeScopePackageName(p);
                        if(n!=null)normalized.add(n);
                    }
                    return normalized;
                }
                static boolean isSystemScopePackage(String p){return "system".equals(p);}
                static boolean isScopePackageInstalled(android.content.Context c, String p){return true;}
            }
            """);
        files.put(SERVICE + ".HookedTarget", """
            public final class HookedTarget {
                public static long names,pids,uids,states;
                public enum State {ACTIVE, UNKNOWN}
                public final String id,name;
                public final int pid,uid;
                public HookedTarget(String id,String name,int uid,int pid){
                    this.id=id; this.name=name; this.uid=uid; this.pid=pid;
                }
                public String getProcessName(){names++;return name;}
                public int getUid(){uids++;return uid;}
                public int getPid(){pids++;return pid;}
                public State getState(){states++;return State.ACTIVE;}
                public static void reset(){names=pids=uids=states=0;}
            }
            """);
        files.put(SERVICE + ".HotReloadResult", """
            public record HotReloadResult(Status status,String message) {
                public enum Status {SUCCEEDED,FAILED,UNSUPPORTED,IN_PROGRESS,PROCESS_DIED}
            }
            """);
        files.put(SERVICE + ".XposedService", """
            import java.util.*;
            import java.util.function.BiConsumer;
            public final class XposedService {
                public static final int API_102=102;
                public int version=102, queries;
                public List<HookedTarget> input=new ArrayList<>();
                public final List<HookedTarget> submitted=new ArrayList<>();
                public final List<BiConsumer<HookedTarget,HotReloadResult>> callbacks=new ArrayList<>();
                public Runnable api=()->{}, query=()->{};
                public boolean immediate;
                public final Map<String,RuntimeException> errors=new HashMap<>();
                public int getApiVersion(){api.run();return version;}
                public List<HookedTarget> getRunningTargets(){queries++; query.run(); return input;}
                public void hotReloadModule(HookedTarget t,android.os.Bundle b,
                                            BiConsumer<HookedTarget,HotReloadResult> callback) {
                    if(b!=null)throw new AssertionError("unexpected extras");
                    submitted.add(t);
                    callbacks.add(callback);
                    if(errors.containsKey(t.id))throw errors.get(t.id);
                    if(immediate)callback.accept(t,new HotReloadResult(HotReloadResult.Status.SUCCEEDED,null));
                }
            }
            """);
        files.put(UTILS + ".Replay", REPLAY);
        return files;
    }

    static final String REPLAY = """
        import java.util.*;
        import android.os.Handler;
        import io.github.libxposed.service.*;
        import io.github.libxposed.service.HotReloadResult.Status;
        import com.sevtinge.hyperceiler.utils.HotReloadManager.*;
        import static com.sevtinge.hyperceiler.utils.HotReloadManager.*;
        import static com.sevtinge.hyperceiler.utils.HotReloadManager.ResultCode.*;

        public class Replay {
            static final StringBuilder trace=new StringBuilder();
            static int cases;
            static void check(boolean ok){if(!ok)throw new AssertionError("case "+cases);}
            static void eq(Object expected,Object actual){
                if(!Objects.equals(expected,actual))
                    throw new AssertionError("case "+cases+" expected "+expected+" got "+actual);
            }
            static HookedTarget t(String id,String name,int uid,int pid){
                return new HookedTarget(id,name,uid,pid);
            }
            static XposedService service(HookedTarget... input){
                check(Handler.idle());
                XposedService s=new XposedService();
                s.input=new ArrayList<>(Arrays.asList(input));
                ScopeManager.service=s;
                return s;
            }
            static void emit(XposedService s,int i,HookedTarget target,Status code,String message){
                s.callbacks.get(i).accept(target,new HotReloadResult(code,message));
            }
            static void ok(XposedService s,int i){
                emit(s,i,s.submitted.get(i),Status.SUCCEEDED,null);
            }
            static class Batch implements HotReloadBatchCallback {
                BatchResult result;
                public void onCompleted(BatchResult r){
                    check(Handler.dispatching && result==null);
                    result=r;
                }
                BatchResult verify(int count,List<String> missing,boolean timeout,ResultCode failure,
                                   List<HookedTarget> targets,List<ResultCode> codes){
                    var r=Objects.requireNonNull(result);
                    eq(count,r.getSelectedAppCount());
                    eq(missing,r.getNoRunningTargetPackages());
                    eq(timeout,r.isTimedOut());
                    eq(failure,r.getBatchFailureCode());
                    eq(targets.size(),r.getRequestedTargetCount());
                    eq(targets.size(),codes.size());
                    eq(targets.size(),r.getTargetResults().size());
                    int success=0;
                    TargetResult firstFailure=null;
                    trace.append(count).append(missing).append(timeout).append(failure).append(r.getBatchFailureMessage());
                    for(int i=0;i<targets.size();i++){
                        var item=r.getTargetResults().get(i);
                        check(targets.get(i)==item.getTarget());
                        eq(codes.get(i),item.getCode());
                        check(!item.getMessage().isBlank());
                        if(item.getCode()==SUCCEEDED)success++;
                        else if(firstFailure==null)firstFailure=item;
                        trace.append('|').append(item.getTarget().id).append(':').append(item.getCode())
                            .append(':').append(item.getMessage());
                    }
                    eq(firstFailure,r.getFirstFailedTargetResult());
                    eq(success,r.getSucceededTargetCount());
                    eq(targets.size()-success,r.getFailedTargetCount());
                    try {r.getTargetResults().clear();throw new AssertionError();}
                    catch(UnsupportedOperationException expected){}
                    try {r.getNoRunningTargetPackages().add("extra");throw new AssertionError();}
                    catch(UnsupportedOperationException expected){}
                    trace.append(';');
                    return r;
                }
            }
            static Batch submit(Collection<String> names,XposedService s,int queries,List<HookedTarget> expected){
                cases++;
                int base=s.submitted.size();
                Batch b=new Batch();
                hotReloadPackages(names,b);
                check(b.result==null);
                eq(queries,s.queries);
                eq(expected,s.submitted.subList(base,s.submitted.size()));
                trace.append("#").append(cases).append(" q=").append(s.queries);
                for(var target:expected)trace.append(" ->").append(target.id);
                return b;
            }
            static void emptyCases(){
                for(int i=0;i<10;i++){
                    var s=service();
                    Collection<String> names=List.of(" One ", "two","ONE");
                    List<String> missing=List.of();
                    int selected=2,queries=0;
                    ResultCode failure=null;
                    switch(i){
                        case 0->{names=Arrays.asList(null,"","  ");selected=0;}
                        case 1->{ScopeManager.service=null;failure=SERVICE_UNAVAILABLE;}
                        case 2->{s.version=101;failure=UNSUPPORTED;}
                        case 3->{s.api=()->{throw new UnsupportedOperationException();};failure=UNSUPPORTED;}
                        case 4->{s.api=()->{throw new IllegalStateException("bad version");};failure=SERVICE_ERROR;}
                        case 5->{s.query=()->{throw new UnsupportedOperationException("bad query");};queries=1;failure=UNSUPPORTED;}
                        case 6->{s.query=()->{throw new SecurityException("bad query");};queries=1;failure=SERVICE_ERROR;}
                        case 7->{s.input=null;queries=1;failure=SERVICE_ERROR;}
                        case 8->{queries=1;missing=List.of("one","two");}
                        case 9->{s.input.add(t("u","unknown:child",1,1));queries=1;missing=List.of("one","two");}
                    }
                    var b=submit(names,s,queries,List.of());
                    Handler.tick(0);
                    var r=b.verify(selected,missing,false,failure,List.of(),List.of());
                    if(failure==null)eq(null,r.getBatchFailureMessage());else check(!r.getBatchFailureMessage().isBlank());
                    check(Handler.idle());
                }
            }

            static void aliasesAndCallbacks(){
                var a=t("S","system",1,1);
                var b=t("SS","system_server",1,2);
                var android=t("A","android",1,3);
                var c=t("CS","system:child",2,1);
                var d=t("CSS","system_server:child",2,2);
                var n=t("N","org.sample:child:deep",3,1);
                var child=t("C","org.sample:child",3,1);
                var other=t("O","org.sample:child",4,1);
                var parent=t("P","org.sample",3,1);
                var leading=t("L",":orphan",5,3);
                var upper=t("U","ORG.SAMPLE",6,1);
                var nil=t("Z",null,0,2);
                var dup=t("D","org.sample:child",3,1);
                var all=List.of(android,c,b,d,a,n,child,parent,leading,other,upper,nil,dup);
                var s=service(all.toArray(HookedTarget[]::new));
                var order=List.of(child,other,b,d,a,c,n,parent,leading);
                var keys=Arrays.asList(" Org.Sample:Child ","SYSTEM_SERVER","missing","system",
                    "org.sample","org.sample:child:deep","org.sample:child",":orphan","bad",null,"");
                var batch=submit(keys,s,1,order);
                s.input.clear(); // Caller retains its original snapshot.
                emit(s,0,null,Status.FAILED,"ignored");
                emit(s,0,t("x",child.name,55,child.pid),Status.FAILED,"ignored");
                emit(s,0,t("x",child.name,child.uid,55),Status.FAILED,"ignored");
                emit(s,0,t("x","unknown",child.uid,child.pid),Status.FAILED,"ignored");
                var clone=t("copy",other.name,other.uid,other.pid);
                for(int i=order.size()-1;i>0;i--){
                    var value=i==1?clone:order.get(i);
                    emit(s,i,value,Status.values()[i%5],i==1?" explicit detail ":"  ");
                    emit(s,i,value,Status.SUCCEEDED,"duplicate");
                }
                Handler.tick(0);
                check(batch.result==null);
                ok(s,0);
                check(batch.result==null);
                Handler.tick(0);
                check(Handler.idle());
                var delivered=new ArrayList<>(order);
                delivered.set(1,clone);
                var r=batch.verify(8,List.of("missing","bad"),false,null,delivered,List.of(
                    SUCCEEDED,FAILED,UNSUPPORTED,IN_PROGRESS,PROCESS_DIED,SUCCEEDED,FAILED,UNSUPPORTED,IN_PROGRESS));
                eq(" explicit detail ",r.getTargetResults().get(1).getMessage());
                eq("Hot reload completed.",r.getTargetResults().get(0).getMessage());
                check(r.getTargetResults().get(6).getMessage().contains("Target state: ACTIVE."));
                ok(s,0);Handler.tick(15001);
                for(String p:List.of("system","system_server","android","org.sample:child","org.sample","orphan")){
                    var svc=service(all.toArray(HookedTarget[]::new));
                    svc.immediate=true;
                    List<HookedTarget> matches=switch(p){
                        case "system"->List.of(c,b,a);
                        case "system_server"->List.of(b,d,a);
                        case "android"->List.of(android);
                        case "org.sample"->List.of(n,child,parent,other);
                        case "org.sample:child"->List.of(child,other);
                        default->List.of();
                    };
                    var request=submit(List.of(p),svc,1,matches);
                    Handler.tick(0);
                    request.verify(1,matches.isEmpty()?List.of(p):List.of(),false,null,matches,
                        Collections.nCopies(matches.size(),SUCCEEDED));
                    check(Handler.idle());
                }
            }
            static void timeoutAndRaces(){
                var a=t("A","a",8,42);
                var b=t("B","b",8,43);
                var c=t("C","a:child",8,44);
                var s=service(a,b,c);
                var first=submit(List.of("a","b","lost"),s,1,List.of(a,c,b));
                Handler.tick(500);
                var next=submit(List.of("b","a"),s,2,List.of(b,a,c));
                ok(s,2);ok(s,1);
                ok(s,4);ok(s,3);
                Handler.tick(14499);
                check(first.result==null&&next.result==null);
                Handler.tick(1);
                var r=first.verify(3,List.of("lost"),true,null,List.of(a,c,b),List.of(TIMED_OUT,SUCCEEDED,SUCCEEDED));
                check(r.getFirstFailedTargetResult().getMessage().contains("Timed out"));
                ok(s,0); // Late response for the first request cannot complete the second.
                Handler.tick(0);
                check(next.result==null);
                ok(s,5);Handler.tick(0);
                next.verify(2,List.of(),false,null,List.of(b,a,c),Collections.nCopies(3,SUCCEEDED));
                check(Handler.idle());
                var none=service(a,b);
                var allTimed=submit(List.of("b","a"),none,1,List.of(b,a));
                Handler.tick(14999);check(allTimed.result==null);
                Handler.tick(1);
                allTimed.verify(2,List.of(),true,null,List.of(b,a),List.of(TIMED_OUT,TIMED_OUT));
                ok(none,1);Handler.tick(30000);check(Handler.idle());
            }
            static void failures(){
                var a=t("A","same",3,3);
                var b=t("B","same",4,3);
                var c=t("C","same:child",5,3);
                var d=t("D","same",6,3);
                var s=service(a,b,c,d);
                s.errors.put(a.id,new UnsupportedOperationException("compatibility"));
                s.errors.put(b.id,new SecurityException("invalid"));
                s.errors.put(c.id,new IllegalStateException("broken"));
                var f=submit(List.of("same"),s,1,List.of(a,b,c,d));
                ok(s,3);
                Handler.tick(0);
                var receipt=f.verify(1,List.of(),false,null,List.of(a,b,c,d),
                    List.of(UNSUPPORTED,INVALID_TARGET,SERVICE_ERROR,SUCCEEDED));
                eq("IllegalStateException: broken",receipt.getTargetResults().get(2).getMessage());
                var lost=service(a,b);
                lost.query=()->ScopeManager.service=null;
                var missing=submit(List.of("same"),lost,1,List.of());
                Handler.tick(0);
                missing.verify(1,List.of(),false,null,List.of(a,b),List.of(SERVICE_UNAVAILABLE,SERVICE_UNAVAILABLE));
            }
            static void singles(boolean linear){
                var x=t("X","system_server",1,1);
                var y=t("Y","android",1,2);
                var z=t("Z","system:child",2,1);
                var k=t("K","system_server:child",2,2);
                var dup=t("dup","system_server",1,1);
                var s=service(x,y,z,k,dup);s.immediate=true;
                var input=getRunningTargets();
                try{input.clear();throw new AssertionError();}catch(UnsupportedOperationException expected){}
                s.input.clear();eq(5,input.size());s.input.addAll(input);
                List<String> log=new ArrayList<>();
                HotReloadCallback cb=(target,code,detail)->{
                    check(Handler.dispatching);
                    log.add((target==null?"none":target.id)+":"+code);
                };
                HookedTarget.reset();
                check(hotReloadByPackage("system",cb));
                eq(List.of(x,z,dup),s.submitted);eq(2,s.queries);
                check(log.isEmpty());Handler.tick(0);
                eq(List.of("X:SUCCEEDED","Z:SUCCEEDED","dup:SUCCEEDED"),log);
                System.out.printf("single targets=5 names=%d uid=%d pid=%d state=%d%n",
                    HookedTarget.names,HookedTarget.uids,HookedTarget.pids,HookedTarget.states);
                if(linear)check(HookedTarget.names<=5 && HookedTarget.pids==0);
                check(!hotReloadByPackage("missing",cb));
                Handler.tick(0);
                eq("none:NO_MATCHING_TARGET",log.get(3));
                s.submitted.clear();
                check(hotReloadAll(cb));
                eq(input,s.submitted);
                Handler.tick(0);
                s.input.clear();
                check(!hotReloadByPackage("android",cb));Handler.tick(0);
                eq("none:SERVICE_UNAVAILABLE",log.get(log.size()-1));
                eq(5,s.queries);
                trace.append(log);
            }
            static String key(HookedTarget t){return t.uid+":"+t.pid+":"+t.name;}
            static boolean match(String name,String process){
                if(process==null)return false;
                if(process.equals(name))return true;
                if((name.equals("system")||name.equals("system_server"))
                    &&(process.equals("system")||process.equals("system_server")))return true;
                return process.indexOf(':')>0&&process.substring(0,process.indexOf(':')).equals(name);
            }
            static void scale(int size,boolean linear,boolean timed){
                var s=service();
                List<String> names=new ArrayList<>();
                for(int i=0;i<size;i++){
                    String name="pkg."+i;
                    names.add(name);names.add(" "+name.toUpperCase(Locale.ROOT)+" ");
                    names.add(name+":child1");
                    if(i%8==0)names.add("absent."+i);
                    for(int j=0;j<4;j++)s.input.add(t("t"+i+"-"+j,
                        j==0?name:name+":child"+j,1000+i,i*10+j));
                    s.input.add(t("repeat"+i,name,1000+i,i*10));
                    s.input.add(t("other"+i,"unselected."+i,5000+i,i*10));
                }
                Collections.shuffle(names,new Random(7325));
                Collections.shuffle(s.input,new Random(75));
                var normalized=ScopeManager.normalizeScopePackages(names);
                var expected=new LinkedHashMap<String,HookedTarget>();
                var missing=new ArrayList<String>();
                // Independent reference implementation, reading the raw fixture, never counted getters.
                for(String selected:normalized){
                    boolean any=false;
                    for(var target:s.input)if(match(selected,target.name)){
                        any=true;expected.putIfAbsent(key(target),target);
                    }
                    if(!any)missing.add(selected);
                }
                var order=new ArrayList<>(expected.values());
                eq(4*size,order.size());
                HookedTarget.reset();
                var request=submit(names,s,1,order);
                long selectNames=HookedTarget.names,selectUid=HookedTarget.uids;
                var codes=new ArrayList<>(Collections.nCopies(order.size(),SUCCEEDED));
                for(int i=order.size()-1;i>=0;i--){
                    if(timed&&i%8==0){codes.set(i,TIMED_OUT);continue;}
                    ok(s,i);
                    if(i%10==0)ok(s,i);
                }
                Handler.tick(0);
                if(timed){check(request.result==null);Handler.tick(15000);}
                request.verify(normalized.size(),missing,timed,null,order,codes);
                check(Handler.idle());
                eq(1,s.queries);
                System.out.printf("batch selected=%d running=%d submitted=%d timeout=%b query=%d "
                    +"selectNames=%d selectUid=%d names=%d uid=%d pid=%d state=%d%n",
                    normalized.size(),s.input.size(),order.size(),timed,s.queries,
                    selectNames,selectUid,HookedTarget.names,HookedTarget.uids,HookedTarget.pids,HookedTarget.states);
                if(linear){
                    check(selectNames<=3L*s.input.size());
                    check(selectUid<=2L*s.input.size());
                    check(HookedTarget.names<=5L*s.input.size());
                    check(HookedTarget.uids<=4L*s.input.size()&&HookedTarget.pids<=4L*s.input.size());
                }
            }
            public static String run(boolean linear){
                emptyCases();aliasesAndCallbacks();timeoutAndRaces();failures();singles(linear);
                scale(16,linear,false);scale(128,linear,false);scale(128,linear,true);
                check(Handler.idle());
                System.out.println("PASS "+cases+" batch scenarios and individual submission controls");
                return trace.toString();
            }
        }
        """;
}
