# Quick Settings color hook signatures

This offline check compares 11 declared instance methods in a local `miui.systemui.plugin.apk` with the descriptors expected by the color hooks. It checks class ownership, argument order and return type. The script uses Python 3.8 or later and the standard library. Reading an APK directly also requires Android SDK Build Tools `dexdump`.

## Run

From this directory, use a local copy of the plugin. Omit `--dexdump` if the tool is already on the command search path.

```sh
python3 signatures.py --self-test
python3 signatures.py --dexdump "$DEXDUMP" miui.systemui.plugin.apk
```

To use an existing plain-text dump, include both direct and virtual methods. Keep private declarations. The default `dexdump` output is sufficient.

```sh
dexdump miui.systemui.plugin.apk | python3 signatures.py --text -
python3 signatures.py --text plugin.dump
```

## Interpret the result

| Status | Exit | Meaning |
| --- | --- | --- |
| `match` | 0 | Each expected method has one concrete instance declaration with the exact descriptor. |
| `legacy` | 1 | The old `updateIcon(State, boolean, boolean)` and no-argument `updateBackground()` occur together without `updateIconInternal` or further signature conflicts. This identifies a method pattern only. |
| `partial` | 1 | Some required names are absent and the remaining declarations match. |
| `mismatch` | 1 | A name has an incompatible descriptor or flags, an exact declaration is ambiguous, or a target class is duplicated. |
| `unrecognized` | 2 | The input contains no recognizable target declarations. File and tool failures also return 2. |

The JSON fields `missing` and `wrong` distinguish absent names from incompatible declarations. For example, `QSCardItemIconView.getIconView()` may have a compiler bridge returning `View`. The actual implementation must return `ImageView`. A bridge alone fails the check.

A match is static evidence only. Verify rendering on the actual panel separately, including active tile colors and background blending.

Run `python3 colors.py` with JDK 17 or newer to check the Java callbacks with synthetic tile states, isolated drawables, missing classes and incomplete views.
