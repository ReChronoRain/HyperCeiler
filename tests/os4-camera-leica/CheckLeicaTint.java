/* SPDX-License-Identifier: AGPL-3.0-or-later */
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import com.android.tools.smali.dexlib2.iface.value.ArrayEncodedValue;
import com.android.tools.smali.dexlib2.iface.value.EncodedValue;
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue;
import java.io.File;
import java.lang.reflect.Modifier;
import java.util.*;

/**
 * Read-only DEX regression for original Camera 6.7.000620.4 and 6.6.000570.5.
 * Run under JDK 17+ with dexlib2 from jadx 1.5.6 on the classpath.
 * Usage: java -cp jadx-all.jar CheckLeicaTint.java CAMERA_67.apk CAMERA_66.apk
 */
public final class CheckLeicaTint {
    static final String COLOR = "->getColor(I)I";
    static final String APP = "Landroid/app/Application;" + COLOR;
    static final String CONTEXT = "Landroid/content/Context;" + COLOR;
    static final String GLOBAL = "Lcom/xiaomi/camera/basic/Global;->getApplication()Landroid/app/Application;";

    static void need(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static <T> T only(Collection<T> choices, String message) {
        need(choices.size() == 1, message + " count=" + choices.size());
        return choices.iterator().next();
    }

    static boolean theme(EncodedValue value) {
        return value instanceof StringEncodedValue s && s.getValue().contains("!isSupportThemeCV")
            || value instanceof ArrayEncodedValue a && a.getValue().stream().anyMatch(CheckLeicaTint::theme);
    }

    static Set<String> labels(Method m) {
        var labels = new HashSet<String>();
        if (m.getImplementation() != null) for (var i : m.getImplementation().getInstructions()) {
            if (i instanceof ReferenceInstruction r && r.getReference() instanceof StringReference s) {
                labels.add(s.getString());
            }
        }
        return labels;
    }

    static List<String> calls(Method m) {
        var calls = new ArrayList<String>();
        if (m.getImplementation() != null) for (var i : m.getImplementation().getInstructions()) {
            if (i instanceof ReferenceInstruction r && r.getReference() instanceof MethodReference member) {
                calls.add(member.toString());
            }
        }
        return calls;
    }

    static void verify(File apk, boolean is67) throws Exception {
        var dex = DexFileFactory.loadDexContainer(apk, Opcodes.getDefault());
        var classes = new HashMap<String,ClassDef>();
        for (String entry : dex.getDexEntryNames()) {
            for (var type : dex.getEntry(entry).getDexFile().getClasses()) {
                classes.put(type.getType(), type);
            }
        }
        var primary = new ArrayList<Method>();
        var fallback = new ArrayList<Method>();
        var cvLists = new ArrayList<Method>();
        for (var type : classes.values()) {
            boolean tint = false, sharpness = false;
            for (var m : type.getMethods()) {
                var strs = labels(m);
                tint |= strs.contains("pref_tint_color");
                sharpness |= strs.contains("pref_qc_camera_sharpness_key");
                if (!m.getReturnType().equals("Ljava/util/List;")) continue;
                for (var a : m.getAnnotations()) if (a.getElements().size() == 3 &&
                        a.getElements().stream().anyMatch(e -> theme(e.getValue()))) {
                    cvLists.add(m);
                }
            }
            if (!tint || (!is67 && !sharpness)) continue;
            for (var m : type.getMethods()) {
                if (!m.getReturnType().equals("I")) continue;
                if (!is67 && !(Modifier.isPublic(m.getAccessFlags()) && Modifier.isStatic(m.getAccessFlags()))) continue;
                var refs = calls(m);
                if (refs.contains(APP)) primary.add(m);
                if (!is67 && m.getParameterTypes().isEmpty() && refs.contains(CONTEXT) &&
                        refs.contains(GLOBAL)) fallback.add(m);
            }
        }

        need(primary.size() == (is67 ? 1 : 0), "unexpected original match count");
        Method tint = only(is67 ? primary : fallback, "tint");
        var refs = calls(tint);
        need(Collections.frequency(refs, is67 ? APP : CONTEXT) == 4, "color read count");
        var flags = refs.stream().filter(n -> n.endsWith("()Z")).distinct().toList();
        need(flags.size() == 2, "the unmarked boolean must not be selected");
        var marked = new ArrayList<String>();
        for (var f : flags) {
            var owner = classes.get(f.substring(0, f.indexOf("->")));
            need(owner != null, "boolean implementation missing");
            for (var m : owner.getMethods()) {
                if (m.toString().equals(f) && labels(m).contains("NoMadrid")) marked.add(f);
            }
        }
        String gate = only(marked, "marked boolean");
        need(gate.equals(flags.get(1)), "unexpected theme gate");
        var list = only(cvLists,"annotated theme list");
        var listLabels = labels(list);
        need(listLabels.containsAll(List.of("leica_default", "leica_mechanical", "leica_classical", "leica_advanced")), "shutter labels");
        String enabled = only(calls(list).stream().filter(n -> n.endsWith("()Z")).toList(), "theme flag");
        String base = enabled.substring(0, enabled.indexOf("->"));
        String signature = enabled.substring(enabled.indexOf("->"));
        // Explicitly distinguish each known CV gate from its unrelated neighbour.
        need(signature.equals(is67 ? "->v4()Z" : "->F3()Z"), "CV signature");
        String unrelated = base + (is67 ? "->u4()Z" : "->E3()Z");
        var aiCalls = Set.of("Lcom/android/camera/module/Camera2Module;->updateAiScene()V",
            "Lcom/android/camera/features/mode/capture/CaptureModule;->getAiSceneEnabled()Z",
            "Lcom/android/camera/features/mode/night/photo/NightModule;->needASD()Z");
        int matched = 0;
        for (String caller : aiCalls) {
            ClassDef owner = classes.get(caller.substring(0, caller.indexOf("->")));
            need(owner != null, "AI owner");
            for (var method : owner.getMethods()) {
                if (method.toString().equals(caller) && calls(method).contains(unrelated)) matched++;
            }
        }
        need(matched == aiCalls.size(), "unexpected AI callers");
        int overrides = 0;
        for (var type : classes.values()) {
            String parent = type.getSuperclass();
            for (int i = 0; i < 3 && parent != null && classes.containsKey(parent); i++) {
                if (parent.equals(base)) {
                    for (var m : type.getMethods()) if (m.toString().endsWith(signature)) overrides++;
                    break;
                }
                parent = classes.get(parent).getSuperclass();
            }
        }
        need(overrides > 0, "no device-specific implementation");
        System.out.printf(Locale.ROOT, "PASS 6.%s primary=%d fallback=%d tint=%s theme=%s shutter=%s overrides=%d aiCallers=%d%n",
                is67 ? "7" : "6", primary.size(), fallback.size(), tint, gate,
                enabled.substring(enabled.indexOf("->")+2), overrides, matched);
    }

    public static void main(String[] args) throws Exception {
        need(args.length == 2, "need Camera 6.7 and 6.6 APKs, in that order");
        verify(new File(args[0]), true);
        verify(new File(args[1]), false);
    }
}
