/*
 * JDK 17+ and dexlib2 from JADX 1.5.6.
 * java -cp <jadx-1.5.6-all.jar> CheckColorTargets.java <camera.apk> [<camera.apk> ...]
 */
import com.android.tools.smali.dexlib2.AccessFlags;
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import java.io.File;
import java.util.*;

public class CheckColorTargets {
    private static final String DRAW = "Lcom/android/camera/customization/BGTintTextView;->onDraw(Landroid/graphics/Canvas;)V";
    private static final Set<String> CALLERS = Set.of(
        DRAW,
        "Lcom/android/camera/ui/ColorActivateTextView;->setActivated(Z)V",
        "Lcom/android/camera/ui/CommonFunctionTip;->setActive(Z)V",
        "Lcom/android/camera/ui/PictureStyleView;->onDraw(Landroid/graphics/Canvas;)V"
    );
    private static final Set<String> OLD = Set.of(
        "Lcom/android/camera/fragment/FragmentMasterFilter;",
        "Lcom/android/camera/fragment/FragmentBottomPopupTips;",
        "Lcom/android/camera/fragment/aiwatermark/holder/WatermarkHolder;",
        "Lcom/android/camera2/compat/theme/common/MiThemeOperationBottom;"
    );
    static void check(File file) throws Exception {
        var dex = DexFileFactory.loadDexContainer(file, Opcodes.getDefault());
        Set<String> intersection = null;
        var pending = new HashSet<>(CALLERS);
        var old = new HashSet<>(OLD);
        var definitions = new HashSet<String>();
        for (String name : dex.getDexEntryNames()) {
            for (var type : dex.getEntry(name).getDexFile().getClasses()) {
                old.remove(type.getType());
                for (var method : type.getMethods()) {
                    if (AccessFlags.STATIC.isSet(method.getAccessFlags()) && method.getParameterTypes().isEmpty()
                        && "I".equals(method.getReturnType()) && method.getImplementation() != null) {
                        definitions.add(method.toString());
                    }
                    if (!pending.remove(method.toString())) continue;
                    var candidates = new HashSet<String>();
                    boolean setColor = false;
                    for (var op : method.getImplementation().getInstructions()) {
                        if (!(op instanceof ReferenceInstruction ref)
                            || !(ref.getReference() instanceof MethodReference callee)) continue;
                        if (!candidates.isEmpty() && callee.toString().equals("Landroid/graphics/Paint;->setColor(I)V")) {
                            setColor = true;
                        }
                        if ((op.getOpcode() == Opcode.INVOKE_STATIC || op.getOpcode() == Opcode.INVOKE_STATIC_RANGE)
                            && callee.getParameterTypes().isEmpty() && "I".equals(callee.getReturnType())) {
                            candidates.add(callee.toString());
                        }
                    }
                    if (DRAW.equals(method.toString()) && (candidates.size() != 1 || !setColor)) {
                        throw new AssertionError("Unverified tint consumer");
                    }
                    if (intersection == null) intersection = candidates;
                    else intersection.retainAll(candidates);
                }
            }
        }
        if (!pending.isEmpty() || intersection == null || intersection.size() != 1
            || !definitions.containsAll(intersection) || !old.equals(OLD)) {
            throw new AssertionError("Missing " + pending + ", getters " + intersection + ", missing old targets " + old);
        }
        System.out.println("PASS 4 UI callers, one tint getter " + intersection.iterator().next()
            + ", 4 old caller classes absent");
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) throw new IllegalArgumentException("Specify local camera APKs");
        for (String arg : args) check(new File(arg));
    }
}
