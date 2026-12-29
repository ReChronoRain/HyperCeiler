/*
 * Offline compatibility check for the two OS4 Camera routes.
 * JDK 17+ with dexlib2 from the local jadx-1.5.6-all.jar.
 * java -cp <jar> CheckBrightnessTargets.java <camera.apk> [<camera.apk> ...]
 */
import com.android.tools.smali.dexlib2.AccessFlags;
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.FieldReference;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;

import java.io.File;
import java.util.*;

public class CheckBrightnessTargets {
    private static final String CAMERA = "Lcom/android/camera/Camera;";
    private static final String LEGACY = "Lcom/android/camera/ActivityBase;";

    private static String signature(MethodReference method) {
        return method.getName() + "(" + String.join("", method.getParameterTypes()) + ")" + method.getReturnType();
    }

    private static void check(File file) throws Exception {
        var apk = DexFileFactory.loadDexContainer(file, Opcodes.getDefault());
        var definitions = new HashMap<String, ClassDef>();
        var matches = new ArrayList<String>();
        for (String entry : apk.getDexEntryNames()) {
            for (var c : apk.getEntry(entry).getDexFile().getClasses()) {
                definitions.put(c.getType(), c);
                for (var method : c.getMethods()) {
                    if (!method.getParameterTypes().equals(List.of("I"))) continue;
                    var impl = method.getImplementation();
                    if (impl == null) continue;
                    var constants = new HashSet<Integer>();
                    boolean host = false, setsAttributes = false, brightness = false;
                    for (var op : impl.getInstructions()) {
                        if (op instanceof NarrowLiteralInstruction n) constants.add(n.getNarrowLiteral());
                        if (!(op instanceof ReferenceInstruction ref)) continue;
                        if (ref.getReference() instanceof MethodReference call) {
                            host |= call.getName().equals("getActivity") && call.getParameterTypes().isEmpty();
                            setsAttributes |= call.getDefiningClass().equals("Landroid/view/Window;")
                                && signature(call).equals("setAttributes(Landroid/view/WindowManager$LayoutParams;)V");
                        }
                        if (ref.getReference() instanceof FieldReference field) {
                            brightness |= op.getOpcode() == Opcode.IPUT
                                && field.getDefiningClass().equals("Landroid/view/WindowManager$LayoutParams;")
                                && field.getName().equals("screenBrightness") && field.getType().equals("F");
                        }
                    }
                    if (!constants.containsAll(Set.of(0, 204, Float.floatToIntBits(-1.0f)))) continue;
                    if (!host || !setsAttributes || !brightness || AccessFlags.STATIC.isSet(method.getAccessFlags())) {
                        throw new AssertionError("Unexpected fill-light candidate " + method);
                    }
                    matches.add(method.toString());
                }
            }
        }
        var camera = Objects.requireNonNull(definitions.get(CAMERA), "Camera");
        if (definitions.containsKey(LEGACY)) throw new AssertionError("Old ActivityBase present, use legacy test");
        var owner = Objects.requireNonNull(definitions.get(camera.getSuperclass()), "Camera parent");
        if (!owner.getType().startsWith("Lcom/android/camera/")) throw new AssertionError("Not camera-specific");
        var remaining = new HashSet<>(Set.of("onCreate(Landroid/os/Bundle;)V", "onStart()V", "onRestart()V", "onResume()V"));
        for (var method : owner.getMethods()) {
            if (!AccessFlags.STATIC.isSet(method.getAccessFlags()) && method.getImplementation() != null) {
                remaining.remove(signature(method));
            }
        }
        if (!remaining.isEmpty() || matches.size() != 1) throw new AssertionError(remaining + " " + matches);
        System.out.println("PASS Camera -> " + owner.getType() + ", 4 lifecycle methods, fill light " + matches.get(0));
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) throw new IllegalArgumentException("Specify local camera APKs");
        for (String path : args) check(new File(path));
    }
}
