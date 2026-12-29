import com.android.tools.smali.dexlib2.AccessFlags;
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import java.io.File;
import java.util.*;
class CheckModeLabels {
    static final String TEXT="(ZZZLandroid/widget/TextView;)V";
    static final String STROKE="(ZZZLcom/android/camera/ui/StrokeAdaptiveTextView;)V";
    static final String ALT="Lcom/xiaomi/camera/main/ui/view/ModeSelectView;->m(ZLcom/xiaomi/camera/ui/widget/StrokeAdaptiveTextView;)V";
    static final Map<String,Boolean> A=Map.of("Lt9/z;->w"+TEXT,true,"LC9/d0;->w"+TEXT,false,ALT,false);
    static final Map<String,Boolean> B=Map.of("Lp9/D;->k"+STROKE,true,"Ly9/w;->k"+STROKE,false);
    public static void main(String[] args)throws Exception {
        for(String path:args){
            var apk=DexFileFactory.loadDexContainer(new File(path),Opcodes.getDefault());
            var seen=new HashSet<String>();
            for (String entry:apk.getDexEntryNames()) for (var cl:apk.getEntry(entry).getDexFile().getClasses()){
                for (var method:cl.getMethods()){
                    String name=method.toString();
                    if(!A.containsKey(name)&&!B.containsKey(name))continue;
                    boolean first=A.containsKey(name);
                    if(!seen.add(name)||method.getImplementation()==null||AccessFlags.STATIC.isSet(method.getAccessFlags()))
                        throw new AssertionError(name);
                    String getter=first?"Lcom/android/camera/data/data/w;->B()I":"Lcom/android/camera/data/data/v;->A()I";
                    var refs=new ArrayList<String>();
                    for(var i:method.getImplementation().getInstructions())
                        if(i instanceof ReferenceInstruction ref)refs.add(ref.getReference().toString());
                    boolean theme=(first?A:B).get(name);
                    if(theme!=refs.contains(getter)||!refs.contains("Landroid/widget/TextView;->setTextColor(I)V")
                        ||!(refs.contains("Landroid/view/View;->setSelected(Z)V")||refs.contains("Landroid/widget/TextView;->setSelected(Z)V")))throw new AssertionError(name);
                    if(theme && refs.indexOf(getter)>refs.indexOf("Landroid/widget/TextView;->setTextColor(I)V"))
                        throw new AssertionError("wrong order "+name);
                    System.out.println(name+" theme="+theme+" interface="+AccessFlags.INTERFACE.isSet(cl.getAccessFlags()));
                }
            }
            if(!seen.equals(A.keySet())&&!seen.equals(B.keySet()))throw new AssertionError("unexpected targets "+seen);
            System.out.println("PASS "+seen.size()+" exact mode formatters");
        }
    }
}
