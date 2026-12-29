/* SPDX-License-Identifier: AGPL-3.0-or-later */
import com.android.tools.smali.dexlib2.*;
import com.android.tools.smali.dexlib2.iface.*;
import com.android.tools.smali.dexlib2.iface.instruction.*;
import com.android.tools.smali.dexlib2.iface.reference.*;
import java.io.File;
import java.util.*;
import static com.android.tools.smali.dexlib2.Opcode.*;

/**
 * Offline menu regression for MediaEditor 2.10.43.3.4. JDK 17+, JADX all-in-one jar.
 * Does not load any Android code. Inspect only the UI label branches and method shapes.
 */
public final class CheckFrameTabs {
    static final String OWNER="Lpt/a;->";
    static final String MENU="Ly60/m;->d(Lq80/f;Lqc/b;)Ljava/util/LinkedHashMap;";
    static final String STYLE="Lo70/a;-><init>()V";
    static final String BUILD="Ly60/e1;->a(Lk70/d;Ljava/lang/String;Lqc/b;Lq80/g;)Lg70/a;";
    static void require(boolean ok,String why) {
        if(!ok)throw new AssertionError(why);
    }
    static class Code {
        final List<Instruction> ins=new ArrayList<>();
        final List<Integer> pc=new ArrayList<>();
        Code(Method m) {
            int p=0;
            for(Instruction i:m.getImplementation().getInstructions()){
                ins.add(i);
                pc.add(p);
                p+=i.getCodeUnits();
            }
        }
        Opcode op(int i){return ins.get(i).getOpcode();}
        String ref(int i){return ins.get(i) instanceof ReferenceInstruction r?r.getReference().toString():"";}
        int a(int i){return ((OneRegisterInstruction)ins.get(i)).getRegisterA();}
        int target(int i){return pc.indexOf(pc.get(i)+((OffsetInstruction)ins.get(i)).getCodeOffset());}
        int unique(String text){
            int hit=-1;
            for(int i=0;i<ins.size();i++)if(ref(i).equals(text)){
                require(hit<0,"ambiguous menu label "+text);
                hit=i;
            }
            require(hit>=0,"missing menu label "+text);
            return hit;
        }
        int branch(String title,String method){
            int label=unique(title);
            List<Integer> candidates=new ArrayList<>();
            for(int i=0;i+2<label;i++){
                if(op(i)!=INVOKE_STATIC || !ref(i).equals(OWNER+method+"()Z"))continue;
                if(op(i+1)!=MOVE_RESULT || op(i+2)!=IF_EQZ || a(i+1)!=a(i+2))continue;
                if(target(i+2)>label)candidates.add(i);
            }
            require(candidates.size()==1,"expected isolated branch for "+title);
            return candidates.get(0);
        }
        Map<String,Integer> booleanCalls(){
            Map<String,Integer> result=new TreeMap<>();
            for(int i=0;i<ins.size();i++){
                String s=ref(i);
                if(s.startsWith(OWNER)&&s.endsWith(")Z"))result.merge(s.substring(OWNER.length()),1,Integer::sum);
            }
            return result;
        }
    }
    public static void main(String[] args)throws Exception {
        require(args.length==1,"one MediaEditor APK required");
        var apk=DexFileFactory.loadDexContainer(new File(args[0]),Opcodes.getDefault());
        Map<String,Code> blocks=new HashMap<>();
        Set<String> typed=new TreeSet<>();
        for(String entry:apk.getDexEntryNames())for(var cls:apk.getEntry(entry).getDexFile().getClasses()){
            if(!Set.of("Ly60/m;","Lo70/a;","Lpt/a;","Ly60/e1;").contains(cls.getType()))continue;
            for(Method m:cls.getMethods()){
                if(m.getImplementation()==null)continue;
                String signature=m.toString();
                if(Set.of(MENU,STYLE,BUILD).contains(signature)){
                    require(blocks.put(signature,new Code(m))==null,"duplicate UI method");
                }
                if(signature.startsWith(OWNER)&&m.getReturnType().equals("Z")){
                    boolean list=false;
                    for(Instruction i:m.getImplementation().getInstructions())
                        if(i instanceof ReferenceInstruction r && r.getReference() instanceof FieldReference f
                                && f.getType().equals("Ljava/util/List;"))list=true;
                    if(list){
                        require(AccessFlags.STATIC.isSet(m.getAccessFlags()),"nonstatic candidate");
                        typed.add(signature.substring(OWNER.length()));
                    }
                }
            }
        }
        require(blocks.size()==3,"unrecognized menu signatures");
        require(typed.equals(Set.of("a(Lqc/b;)Z","b()Z","c()Z","d(Lqc/b;)Z",
                "e()Z","f(Lqc/b;)Z","i()Z","j(Lqc/b;)Z")),"declared List boolean shape");
        Code labels=blocks.get(MENU),style=blocks.get(STYLE);
        Map<String,Integer> buildCalls=blocks.get(BUILD).booleanCalls();
        require(buildCalls.keySet().equals(Set.of("a(Lqc/b;)Z","d(Lqc/b;)Z","f(Lqc/b;)Z","j(Lqc/b;)Z")),
                "the four-argument caller must be separate from the no-argument menu calls");
        int leica=labels.branch("leica","b");
        int anchor=labels.unique("leica");
        require(labels.ins.get(anchor-4) instanceof NarrowLiteralInstruction title &&
                title.getNarrowLiteral()==0x7f140982 && labels.ref(anchor-3).endsWith("->getString(I)Ljava/lang/String;"),
                "Leica resource binding");
        require(labels.op(anchor+2)==INVOKE_DIRECT && labels.op(anchor+3)==INVOKE_INTERFACE
                && labels.target(leica+2)==anchor+4,"Leica menu insertion");
        int regular=labels.target(leica+2);
        require(labels.ref(regular).equals(OWNER+"b()Z")&&labels.ref(regular+6).equals(OWNER+"i()Z")
                &&labels.ref(regular+9).equals(OWNER+"e()Z"),"classic group is separate");
        require(labels.op(regular+5)==IF_NEZ && labels.op(regular+8)==IF_NEZ && labels.op(regular+11)==IF_EQZ &&
                labels.target(regular+5)==labels.target(regular+8)&&
                labels.target(regular+5)<labels.unique("classic") && labels.target(regular+11)>labels.unique("classic"),
                "classic menu disjunction");
        int poco=style.branch("POCO","c");
        int redmi=style.branch("Redmi","e");
        require(style.target(poco+2)==redmi,"style sections");
        labels.branch("classic_poco","c");
        System.out.println("PASS: one-argument candidates=4; no-argument candidates=4; "+
            "UI labels b=leica c=POCO e=Redmi; classic includes i, no standalone i mapping");
    }
}
