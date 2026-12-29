// SPDX-License-Identifier: AGPL-3.0-or-later
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all.StatusBarIcon;
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class StatusBarIconTest {
    private static final String MIC = "system_ui_status_bar_icon_mic";
    private static final String NO_SIM = "system_ui_status_bar_icon_mobile_network_signal_no_card";
    private static final List<String> OTHER = List.of(
        "mute", "headset", "speakerphone", "privacy_mode", "microphone", "call_record");

    public static final class Manager {
        public static final ArrayList<String> RIGHT_BLOCK_LIST = new ArrayList<>();
        public static final ArrayList<String> CONTROL_CENTER_BLOCK_LIST = new ArrayList<>();
        public static final List<String> MINI_RIGHT_BLOCK_LIST = List.of("micphone");
    }

    public static final class Missing {
        public static final ArrayList<String> RIGHT_BLOCK_LIST = new ArrayList<>(List.of("micphone"));
    }

    public static final class Incompatible {
        public static Object RIGHT_BLOCK_LIST;
        public static Object CONTROL_CENTER_BLOCK_LIST;
    }

    private static void mode(int mode, boolean statusBlocked, boolean panelBlocked) {
        var bar = Manager.RIGHT_BLOCK_LIST;
        var panel = Manager.CONTROL_CENTER_BLOCK_LIST;
        for (int original = 1; original <= 3; original++) {
            bar.clear();
            panel.clear();
            bar.addAll(OTHER);
            panel.addAll(OTHER);
            if ((original & 1) != 0) bar.add("micphone");
            if ((original & 2) != 0) panel.add("micphone");
            PrefsBridge.prefs.put(MIC, mode);
            for (int repeat = 0; repeat < 2; repeat++) {
                new StatusBarIcon().init();
                boolean change = mode == 1 || mode == 2 || mode == 11 || mode == 12;
                var expectedBar = new ArrayList<>(OTHER);
                var expectedPanel = new ArrayList<>(OTHER);
                if (change ? statusBlocked : (original & 1) != 0) expectedBar.add("micphone");
                if (change ? panelBlocked : (original & 2) != 0) expectedPanel.add("micphone");
                assert bar.equals(expectedBar) && panel.equals(expectedPanel) : mode;
                assert Manager.MINI_RIGHT_BLOCK_LIST.equals(List.of("micphone"));
            }
        }
    }

    public static void main(String[] args) {
        BaseHook.manager = Manager.class;
        DeviceHelper.System.modern = true;
        mode(0, false, false);
        mode(1, false, false);
        mode(2, true, true);
        mode(11, true, false);
        mode(12, false, true);
        mode(777, false, false);
        var bar = Manager.RIGHT_BLOCK_LIST;
        var panel = Manager.CONTROL_CENTER_BLOCK_LIST;
        bar.remove("micphone");
        panel.remove("micphone");
        PrefsBridge.prefs.put(MIC, 1);
        PrefsBridge.prefs.put(NO_SIM, 2);
        new StatusBarIcon().init();
        assert bar.contains("no_sim") && panel.contains("no_sim");
        bar.remove("no_sim");
        panel.remove("no_sim");
        assert bar.equals(OTHER) && panel.equals(OTHER);
        PrefsBridge.prefs.clear();
        PrefsBridge.prefs.put(MIC, 1);
        BaseHook.manager = null;
        new StatusBarIcon().init();
        BaseHook.manager = Missing.class;
        new StatusBarIcon().init();
        assert Missing.RIGHT_BLOCK_LIST.equals(List.of("micphone"));
        BaseHook.manager = Incompatible.class;
        var left = new ArrayList<>(List.of("micphone"));
        Incompatible.RIGHT_BLOCK_LIST = left;
        for (Object right : new Object[]{null, left, "bad", new ArrayList<>(List.of(5)),
                                        Collections.unmodifiableList(left)}) {
            Incompatible.CONTROL_CENTER_BLOCK_LIST = right;
            new StatusBarIcon().init();
            assert left.equals(List.of("micphone"));
        }
        var alternateBar = new java.util.LinkedList<>(OTHER);
        var alternatePanel = new java.util.concurrent.CopyOnWriteArrayList<>(List.of("micphone"));
        Incompatible.RIGHT_BLOCK_LIST = alternateBar;
        Incompatible.CONTROL_CENTER_BLOCK_LIST = alternatePanel;
        new StatusBarIcon().init();
        assert alternateBar.equals(OTHER) && alternatePanel.isEmpty();
        DeviceHelper.System.modern = false;
        BaseHook.manager = Manager.class;
        new StatusBarIcon().init();
        assert !bar.contains("speakerphone") && !panel.contains("speakerphone");
        System.out.println("PASS OS4 external microphone slot, placement modes, no-SIM, ROM guards and legacy path");
    }
}
