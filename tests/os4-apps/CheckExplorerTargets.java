// SPDX-License-Identifier: AGPL-3.0-or-later
// Read-only inspection of File Explorer's filename labels and Android's native selection actions.
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.FieldReference;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

public class CheckExplorerTargets {
    private static final String VIEW = "Lcom/android/fileexplorer/view/";
    private static final String TEXT = "Landroid/widget/TextView;";
    private static final String EDITOR = "Landroid/widget/Editor;";
    private static final String MENU = "Landroid/widget/Editor$TextActionModeCallback;";
    private static final String UTILS = "Lcom/android/fileexplorer/util/TextViewUtils;";
    private static final Map<String, ClassDef> owners = new HashMap<>();

    private static void read(String path) throws Exception {
        var container = DexFileFactory.loadDexContainer(new File(path), Opcodes.getDefault());
        for (var entry : container.getDexEntryNames()) {
            for (var def : container.getEntry(entry).getDexFile().getClasses()) {
                String name = def.getType();
                if (name.startsWith(VIEW) || name.equals(UTILS) || name.equals(TEXT)
                    || name.equals(EDITOR) || name.equals(MENU)) owners.put(name, def);
            }
        }
    }

    // Look for ordered instruction references in the exact overload, without running any target code.
    private static void inspect(String type, String signature, String... expected) {
        ClassDef owner = owners.get(type);
        if (owner == null) throw new AssertionError("Missing " + type);
        for (var method : owner.getMethods()) {
            String key = method.getName() + "(" + String.join("", method.getParameterTypes()) + ")" + method.getReturnType();
            if (!signature.equals(key) || method.getImplementation() == null) continue;
            var steps = new ArrayList<String>();
            for (var instruction : method.getImplementation().getInstructions()) {
                if (instruction instanceof ReferenceInstruction ref) {
                    if (ref.getReference() instanceof MethodReference call) {
                        steps.add(call.getDefiningClass() + "->" + call.getName());
                    }
                    if (ref.getReference() instanceof FieldReference field && field.getType().equals(TEXT)
                        && instruction.getOpcode().name.equals("iput-object")) steps.add(field.getName());
                }
                if (instruction instanceof NarrowLiteralInstruction literal) {
                    if (literal.getNarrowLiteral() == 16908321) steps.add("android.R.id.copy");
                    if (literal.getNarrowLiteral() == 16908319) steps.add("android.R.id.selectAll");
                }
            }
            var it = steps.iterator();
            for (String target : expected) {
                while (true) {
                    if (!it.hasNext()) throw new AssertionError(type + " " + signature + " missing " + target + " in " + steps);
                    String actual = it.next();
                    if (actual.equals(target) || actual.endsWith("->" + target)) break;
                }
            }
            return;
        }
        throw new AssertionError(type + " " + signature);
    }

    public static void main(String[] args) throws Exception {
        read(args[0]);
        for (String item : Set.of("FileListItem", "FileGridItem", "DocsGridItemWithFav", "ListItemView", "GridItemView")) {
            inspect(VIEW + item + ";", "onFinishInflate()V", "findViewById",
                item.endsWith("ItemView") ? "mFileName" : "mFileNameTextView");
        }
        if (!(VIEW + "FileGridItem;").equals(owners.get(VIEW + "FileGridItemWithFav;").getSuperclass()))
            throw new AssertionError("Download grid no longer inherits FileGridItem");
        inspect(VIEW + "FileGridItemWithFav;", "onFinishInflate()V", VIEW + "FileGridItem;->onFinishInflate");
        inspect(VIEW + "FileGridItem;",
            "onBind(Landroid/content/Context;Lcom/android/fileexplorer/model/FileInfo;ZZLjava/lang/String;)V",
            "setText", "textViewEllipsize");
        inspect(UTILS, "ellipsize(Landroid/widget/TextView;)V", "getLineCount", "setText");
        System.out.println("PASS: five Explorer filename layouts, inherited Download grid binding and line-count check");

        owners.clear();
        read(args[1]);
        inspect(TEXT, "setSingleLine(Z)V", "applySingleLine");
        inspect(TEXT, "applySingleLine(ZZZZ)V", "setLines", "setHorizontallyScrolling", "setTransformationMethod");
        inspect(TEXT, "setTextIsSelectable(Z)V", "setLongClickable", "setMovementMethod", "setText");
        inspect(TEXT, "onInitializeAccessibilityNodeInfoInternal(Landroid/view/accessibility/AccessibilityNodeInfo;)V",
            "isTextSelectable", "hasOnLongClickListeners",
            "Landroid/view/accessibility/AccessibilityNodeInfo;->setLongClickable", "removeAction");
        inspect(TEXT, "performLongClick()Z", "Landroid/view/View;->performLongClick", EDITOR + "->performLongClick");
        inspect(EDITOR, "performLongClick(Z)Z", "selectCurrentWordAndStartDrag");
        inspect(EDITOR, "checkField()Z", "canSelectText", "requestFocus");
        inspect(MENU, "populateMenuWithItems(Landroid/view/Menu;)V", "canCopy", "add", "updateSelectAllItem");
        inspect(MENU, "updateSelectAllItem(Landroid/view/Menu;)V", "canSelectAllText", "android.R.id.selectAll", "add");
        inspect(TEXT, "onTextContextMenuItem(I)Z", "android.R.id.selectAll", "selectAllText",
            "android.R.id.copy", "getTransformedText", "setPrimaryClip");
        System.out.println("PASS: native touch selection, separate accessibility flags and Select All / Copy DEX references");
        System.out.println("Static checks do not prove focus, touch delivery or clipboard contents on a device.");
    }
}
