/*
 * Offline DEX check for BlackLeica. Requires JDK 17+ and the dexlib2 bundled in JADX 1.5.6.
 * java -cp /path/to/jadx-1.5.6-all.jar CheckLeicaTargets.java /path/to/com.android.camera.apk
 */
import com.android.tools.smali.dexlib2.AccessFlags;
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

public class CheckLeicaTargets {
    private record Getter(String owner, String name, String result) {
        static Getter of(MethodReference method) {
            return new Getter(method.getDefiningClass(), method.getName(), method.getReturnType());
        }
    }

    private static Getter unique(Set<Getter> getters, String label) {
        if (getters.size() != 1) throw new AssertionError(label + " targets: " + getters);
        return getters.iterator().next();
    }

    public static void main(String[] args) throws Exception {
        var apk = DexFileFactory.loadDexContainer(new File(args[0]), Opcodes.getDefault());
        var color = new HashSet<Getter>();
        var mode = new HashSet<Getter>();
        var initType = new HashSet<Getter>();
        var initParams = new HashSet<Getter>();

        for (String entry : apk.getDexEntryNames()) {
            for (var owner : apk.getEntry(entry).getDexFile().getClasses()) {
                for (Method method : owner.getMethods()) {
                    if (!method.getParameterTypes().isEmpty()) continue;
                    String name = method.getName();
                    String result = method.getReturnType();
                    boolean getter = AccessFlags.STATIC.isSet(method.getAccessFlags())
                        && (result.equals("Z") || result.equals("Ljava/lang/String;"));
                    if (!getter && !name.equals("initType") && !name.equals("initParams")) continue;
                    var body = method.getImplementation();
                    if (body == null) continue;
                    var strings = new HashSet<String>();
                    var calls = new HashSet<Getter>();
                    for (var instruction : body.getInstructions()) {
                        if (!(instruction instanceof ReferenceInstruction ref)) continue;
                        if (ref.getReference() instanceof StringReference str) strings.add(str.getString());
                        if (ref.getReference() instanceof MethodReference callee
                            && callee.getParameterTypes().isEmpty()) calls.add(Getter.of(callee));
                    }
                    if (getter && result.equals("Z") && strings.contains("pref_watermark_cv_background_color_key")) {
                        color.add(Getter.of(method));
                    }
                    if (getter && result.equals("Ljava/lang/String;")
                        && strings.containsAll(Set.of("pref_camera_watermark_type_key", "watermark_off"))) {
                        mode.add(Getter.of(method));
                    }
                    if (name.equals("initType")) initType.addAll(calls);
                    if (name.equals("initParams")
                        && strings.containsAll(Set.of("versionNumColor", "#FF000000", "#FFFFFFFF"))) {
                        initParams.addAll(calls);
                    }
                }
            }
        }

        color.retainAll(initType);
        color.retainAll(initParams);
        Getter background = unique(color, "MIVI frame and text color");
        mode.removeIf(m -> !m.owner.equals(background.owner));
        System.out.println("PASS " + background + " and " + unique(mode, "watermark type"));
        System.out.println("Static match only. Test saved Leica photos and unchanged film mode on device.");
    }
}
