// SPDX-License-Identifier: AGPL-3.0-or-later
// java -cp /path/to/jadx-1.5.6-all.jar CheckBatteryTargets.java /path/to/MIUISecurityCenter.apk
import com.android.tools.smali.dexlib2.AccessFlags;
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import java.io.File;
import java.util.HashSet;
import java.util.Set;

/** Verify the surface temperature and charge count paths against actual OS4 DEX instructions. */
public class CheckBatteryTargets {
    private static final String BATTERY = "Lcom/miui/powercenter/BatteryFragment;";
    private static final String CHARGE = "Lcom/miui/powercenter/nightcharge/ChargeProtectFragment";
    private static final Set<String> HANDLERS = Set.of(CHARGE + "$c;", CHARGE + "$d;");

    private static void require(boolean result, String label) {
        if (!result) throw new AssertionError(label);
    }

    public static void main(String[] args) throws Exception {
        var apk = DexFileFactory.loadDexContainer(new File(args[0]), Opcodes.getDefault());
        var handlers = new HashSet<String>();
        var temperatures = new HashSet<String>();
        var counts = new HashSet<String>();
        boolean create = false, destroy = false;
        for (var entry : apk.getDexEntryNames()) {
            for (var owner : apk.getEntry(entry).getDexFile().getClasses()) {
                var name = owner.getType();
                boolean handler = HANDLERS.contains(name) && "Landroid/os/Handler;".equals(owner.getSuperclass());
                if (!handler && !name.equals(BATTERY) && !name.equals(CHARGE + ";")) continue;
                if (handler) {
                    int references = 0;
                    for (var field : owner.getInstanceFields()) {
                        if (field.getType().equals("Ljava/lang/ref/WeakReference;")) references++;
                    }
                    require(references == 1, name + " owner reference count " + references);
                }
                for (var method : owner.getMethods()) {
                    var body = method.getImplementation();
                    if (body == null) continue;
                    var flags = method.getAccessFlags();
                    boolean isStatic = AccessFlags.STATIC.isSet(flags);
                    boolean isPrivate = AccessFlags.PRIVATE.isSet(flags);
                    String signature = method.getName() + "(" + String.join("", method.getParameterTypes()) + ")" + method.getReturnType();
                    if (handler && !isStatic && signature.equals("handleMessage(Landroid/os/Message;)V")) handlers.add(name);
                    var numbers = new HashSet<Integer>();
                    var strings = new HashSet<String>();
                    var calls = new HashSet<String>();
                    for (var instruction : body.getInstructions()) {
                        if (instruction instanceof NarrowLiteralInstruction value) numbers.add(value.getNarrowLiteral());
                        if (!(instruction instanceof ReferenceInstruction ref)) continue;
                        if (ref.getReference() instanceof StringReference text) strings.add(text.getString());
                        if (ref.getReference() instanceof MethodReference callee) calls.add(callee.toString());
                    }
                    if (name.equals(CHARGE + ";")) {
                        if (signature.equals("onCreatePreferences(Landroid/os/Bundle;Ljava/lang/String;)V")) {
                            create = strings.containsAll(Set.of("reference_current_temp", "reference_toady_charge_time"));
                        }
                        if (signature.equals("onDestroy()V")) destroy = true;
                    }
                    if (!isPrivate || AccessFlags.SYNTHETIC.isSet(flags)) continue;
                    if (!handler && isStatic && signature.endsWith("(Landroid/content/Context;)Ljava/lang/String;")
                        && numbers.containsAll(Set.of(10, 31, 43, 46))
                        && calls.contains("Ljava/lang/Math;->abs(I)I")
                        && calls.contains("Landroid/content/Context;->getString(I)Ljava/lang/String;")) {
                        temperatures.add(name + "->" + signature);
                    }
                    if (handler && !isStatic && signature.endsWith("()V") && !method.getName().equals("<init>")
                        && calls.contains("Landroid/content/res/Resources;->getQuantityString(II[Ljava/lang/Object;)Ljava/lang/String;")
                        && calls.contains("Lmiuix/preference/TextPreference;->setText(Ljava/lang/String;)V")) {
                        counts.add(name + "->" + signature);
                    }
                }
            }
        }
        System.out.println("Temperature targets " + temperatures);
        System.out.println("Charge handlers " + handlers + ", charge counts " + counts);
        for (var owner : Set.of(BATTERY, CHARGE + ";")) {
            require(temperatures.stream().filter(t -> t.startsWith(owner + "->")).count() == 1, owner);
        }
        require(handlers.size() == 1 && counts.size() == 1
            && counts.iterator().next().startsWith(handlers.iterator().next() + "->"), "Charge count");
        require(create && destroy, "Missing fragment lifecycle or preference keys");
        System.out.println("PASS static DEX checks for two labels, lifecycle, retained preference keys and charge count");
    }
}
