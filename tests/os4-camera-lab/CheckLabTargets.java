/* SPDX-License-Identifier: AGPL-3.0-or-later */
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;

import java.io.File;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/** Usage: java -cp <dexlib2> CheckLabTargets.java <camera-6.7.apk> <camera-6.6.apk> */
public class CheckLabTargets {
    private static final String ACTIVITY = "Lcom/android/camera/CameraPreferenceActivity;->";
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("camera 6.7 and 6.6 APKs required");
        verify(args[0], "LVr/g;", "LVa/d;", "A", "As");
        verify(args[1], "Lur/g;", "LQa/b;", "z", "yq");
    }

    static void verify(String apk, String props, String flags, String field, String tabs) throws Exception {
        String property = props + "->c(Ljava/lang/String;Z)Z";
        String builder = ACTIVITY + tabs + "(Landroid/os/Bundle;)V";
        String cached = flags + "->" + field + ":Z";
        var dex = DexFileFactory.loadDexContainer(new File(apk), Opcodes.getDefault());
        int readers = 0, entries = 0, fields = 0, writes = 0;
        for (String entry : dex.getDexEntryNames()) {
            for (var type : dex.getEntry(entry).getDexFile().getClasses()) {
                var name = type.getType();
                if (!name.equals(props) && !name.equals(flags) && !ACTIVITY.equals(name + "->")) continue;
                for (var f : type.getStaticFields()) {
                    if (f.toString().equals(cached) && Modifier.isFinal(f.getAccessFlags())
                        && Modifier.isPublic(f.getAccessFlags())) fields++;
                }
                for (var method : type.getMethods()) {
                    String id = method.toString();
                    var impl = method.getImplementation();
                    if (impl == null) continue;
                    var refs = new ArrayList<String>();
                    for (var instruction : impl.getInstructions()) {
                        if (!(instruction instanceof ReferenceInstruction r)) continue;
                        String ref = r.getReference().toString();
                        if (instruction.getOpcode() == Opcode.SPUT_BOOLEAN && cached.equals(ref)) {
                            if (!id.equals(flags + "-><clinit>()V") || refs.size() < 2 ||
                                !refs.subList(refs.size() - 2, refs.size()).equals(List.of("camera.lab.options", property))) {
                                throw new AssertionError("unrecognized write to " + cached);
                            }
                            writes++;
                        }
                        if (id.equals(builder) && !Modifier.isStatic(method.getAccessFlags())
                            && instruction.getOpcode() == Opcode.SGET_BOOLEAN && cached.equals(ref)) entries++;
                        refs.add(ref);
                    }
                    if (id.equals(property) && Modifier.isStatic(method.getAccessFlags())
                        && refs.contains("getBoolean")) readers++;
                }
            }
        }
        if (readers != 1 || entries != 1 || fields != 1 || writes != 1) {
            throw new AssertionError(List.of(readers, entries, fields, writes));
        }
        System.out.println("PASS camera.lab.options -> " + property + " -> " + cached + " -> " + builder);
    }
}
