#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Round-trip Dock profiles through the production JVM writer and native decoder.
Run with Python 3, a JDK 21+ and a C++20 compiler. No Android SDK or device required.
"""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile

# Framework types used only by HomeRecentsHapticPrefs.cursor(), outside this test.
ANDROID = {
    "android.content.SharedPreferences": "interface SharedPreferences { java.util.Map<String,?> getAll(); }",
    "android.database.Cursor": "interface Cursor {}",
    "android.os.Bundle": "class Bundle { public void putInt(String key,int value) {} }",
    "android.database.MatrixCursor": """class MatrixCursor implements Cursor {
        public MatrixCursor(String[] columns) {}
        public void addRow(Object[] row) {}
        public void setExtras(android.os.Bundle extras) {}
    }""",
}

WRITER = r"""
import java.io.*;
import java.util.*;
import com.sevtinge.hyperceiler.home.runtime.HomeLocalWire;
import com.sevtinge.hyperceiler.libhook.provider.HomeDockPrefs;
import com.sevtinge.hyperceiler.libhook.provider.HomeRecentsHapticPrefs;
import com.sevtinge.hyperceiler.libhook.rules.home.dock.DockWindowPolicy;

public final class WriteDock {
    public static void main(String[] args) throws IOException {
        var values = new HashMap<String,Object>();
        String modeKey = "prefs_key_home_dock_add_blur";
        String colorKey = "prefs_key_home_dock_bg_color";
        assert HomeDockPrefs.profile(values).mode() == 1;
        values.put("prefs_key_home_dock_bg_custom_enable", true);
        values.put("prefs_key_home_dock_bg_height", 175);
        values.put("prefs_key_home_dock_bg_margin_horizontal", 27);
        values.put("prefs_key_home_dock_bg_margin_bottom", 19);
        values.put("prefs_key_home_dock_bg_radius", 46);
        values.put("prefs_key_home_other_home_mode", "2");
        values.put("prefs_key_home_dock_unlock_style", "ripple");
        for (int raw : new int[]{Integer.MIN_VALUE, -1, 0, 1, 2, 3, 4, 5, 99, Integer.MAX_VALUE}) {
            int want = raw == 3 || raw == 4 ? raw : 1;
            assert DockWindowPolicy.normalizeBackgroundMode(raw) == want : raw;
            for (Object stored : List.of(raw, Integer.toString(raw))) {
                values.put(modeKey, stored);
                assert HomeDockPrefs.profile(values).mode() == want : stored;
            }
        }
        String opacityKey = "prefs_key_home_dock_bg_opacity";
        values.put(opacityKey, "invalid");
        for (int mode : new int[]{1,3,4}) {
            values.put(modeKey, mode);
            assert (HomeDockPrefs.profile(values) == null) == (mode == 4);
        }
        // The right column is fixed expected ARGB, including half-up ties and clamping.
        Object[][] samples = {
            {0,null,0}, {0x00112233,null,0x00112233}, {0x7f55aaee,null,0x7f55aaee},
            {0x8034c9ef,null,0x8034c9ef}, {0xffffffff,null,0xffffffff},
            {0x7f55aaee,"50",0x4055aaee}, {0xff334455,50,0x80334455},
            {0x8034c9ef,33,0x2a34c9ef}, {0x88334455,-1,0x00334455}, {0xfeabcdef,115,0xfeabcdef}
        };
        var feedback = new HomeRecentsHapticPrefs.Profile(false, true, 2, 63);
        var cards = Set.of("example.card");
        byte[][] waves = { {10,20,30,40} };
        byte[] layout = {0x48,0x43,0x4c,0x34,1,2,3};
        long seq = 0;
        try (var out = new DataOutputStream(new FileOutputStream(args[0]))) {
            for (int version = 5; version <= 8; version++) {
                for (int mode : new int[]{1,3,4}) {
                    for (var sample : samples) {
                        int argb = (int) sample[0];
                        if (sample[1] == null) values.remove(opacityKey);
                        else values.put(opacityKey, sample[1]);
                        values.put(modeKey, Integer.toString(mode));
                        values.put(colorKey, argb);
                        var dock = HomeDockPrefs.profile(values);
                        assert dock.enabled() && dock.mode() == mode;
                        assert dock.color() == (mode == 4 ? (int)sample[2] : argb);
                        assert values.get(colorKey).equals(argb);
                        HomeLocalWire.writeSnapshot(out, layout, feedback, cards, dock, waves, ++seq, version);
                    }
                }
                HomeLocalWire.writeSnapshot(out, layout, feedback, cards, null, waves, ++seq, version);
            }
        }
    }
}
"""

READER = r"""
#include <cassert>
#include <fstream>
#include <iterator>
#include "home_local_config_protocol.h"

using namespace home_local_config;
int main(int argc, char** argv) {
    assert(argc == 2);
    std::ifstream input(argv[1], std::ios::binary);
    const std::vector<uint8_t> stream{std::istreambuf_iterator<char>(input), {}};
    constexpr uint32_t colors[] = {0,0x00112233u,0x7f55aaeeu,0x8034c9efu,0xffffffffu,
                                   0x7f55aaeeu,0xff334455u,0x8034c9efu,0x88334455u,0xfeabcdefu};
    constexpr uint32_t solid[] = {0,0x00112233u,0x7f55aaeeu,0x8034c9efu,0xffffffffu,
                                  0x4055aaeeu,0x80334455u,0x2a34c9efu,0x00334455u,0xfeabcdefu};
    constexpr int modes[] = {1,3,4};
    const std::vector<uint8_t> wave{10,20,30,40}, layout{0x48,0x43,0x4c,0x34,1,2,3};
    static_assert(std::size(colors)==std::size(solid));
    constexpr int samples = std::size(colors), count = samples * std::size(modes) + 1;
    Decoder decoder;
    int frames = 0;
    auto publish = [&](const uint8_t* payload, size_t size, uint64_t seq, uint32_t version) {
        const int row = frames % count;
        assert(version == 5u + frames / count && seq == uint64_t(frames + 1));
        Snapshot s;
        assert(read_snapshot(version, {payload,size}, s));
        ++frames;
        assert(s.cards && s.cards->contains("example.card"));
        assert(s.profile.close && !s.profile.enabled && s.profile.type == 2 && s.profile.strength == 63);
        assert(bool(s.haptic_waves) == (version >= 7));
        if (s.haptic_waves) assert(s.haptic_waves->waves[0] == wave);
        assert(std::ranges::equal(s.layout,layout));
        const auto& dock = s.dock;
        if (row == count-1) {
            assert(!dock.available && !dock.enabled);
            return true;
        }
        const int requested = modes[row / samples];
        const int expected = requested == 4 && version < 8 ? 1 : requested;
        const uint32_t color = (requested == 4 ? solid : colors)[row % samples];
        assert(dock.available && dock.enabled && dock.mode == expected && dock.color == color);
        assert(dock.height == 175 && dock.margin == 27 && dock.bottom == 19 &&
               dock.radius == 46 && dock.night == 2 && dock.style == 4);
        assert(dock.tint(false) == (expected == 4 ? color : expected == 3 ? 0x18ffffffu : 0x66ffffffu));
        assert(dock.tint(true) == (expected == 4 ? color : expected == 3 ? 0x18505050u : 0x66505050u));
        assert(dock.blur_radius() == (expected == 4 ? 0 : 120));

        // Mutate only the mode word after profile, one card and Dock available/flags.
        // Unsupported wire values must not replace the last good snapshot.
        if (row == 2*samples) {
            std::vector<uint8_t> copy(payload,payload+size);
            const size_t offset = kProfileSize + 4 + 4 + sizeof("example.card")-1 + 8;
            assert(offset+4 <= size && word(copy.data()+offset) == uint32_t(expected));
            auto previous = s.dock;
            for (uint32_t bad : {0u,2u,4u,5u,0xffffffffu}) {
                if (bad == 4 && version >= 8) continue;
                put_word(copy.data()+offset,bad);
                assert(!read_snapshot(version,copy,s));
                assert(s.dock == previous && std::ranges::equal(s.layout,layout));
            }
        }
        return true;
    };
    // Fragment headers and payloads across non-aligned reads, including frame boundaries.
    for (size_t pos=0; pos<stream.size(); pos+=17)
        assert(decoder.feed(stream.data()+pos,std::min<size_t>(17,stream.size()-pos),publish));
    assert(frames == count * 4);
}
"""


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[2])
    root = parser.parse_args().root.resolve()
    package = Path("com/sevtinge/hyperceiler")
    app = root / "app/src/main"
    lib = root / "library/libhook/src/main/java" / package / "libhook"
    real = [app / "java" / package / "home/runtime/HomeLocalWire.java",
            lib / "provider/HomeDockPrefs.java", lib / "provider/HomeRecentsHapticPrefs.java"]
    real += [lib / "rules/home/dock" / (name + ".java")
             for name in ("DockWindowPolicy", "DockGlassPreset", "DockUnlockReveal")]
    with tempfile.TemporaryDirectory(prefix="dock-color-") as temp:
        work = Path(temp)
        for full_name, body in ANDROID.items():
            pkg, name = full_name.rsplit(".", 1)
            (work / (name + ".java")).write_text(f"package {pkg}; public {body}\n", encoding="utf-8")
        (work / "WriteDock.java").write_text(WRITER, encoding="utf-8")
        (work / "read.cpp").write_text(READER, encoding="utf-8")
        def run(*command):
            subprocess.run(command, cwd=work, check=True, timeout=60)
        run("javac", "-encoding", "UTF-8", "-d", work, *real, *work.glob("*.java"))
        run("java", "-ea", "-cp", work, "WriteDock", "frames.bin")
        run(os.environ.get("CXX", "g++"), "-std=c++20", "-I", app / "cpp/targets/home",
            "read.cpp", "-o", "read_dock")
        run(work / "read_dock", "frames.bin")
    print("PASS 124 JVM-to-C++ Dock frames v5-8, old-mode fallback, ARGB and rounded opacity, glass/default blur and malformed modes")


if __name__ == "__main__":
    main()
