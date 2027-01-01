/*
 * This file is part of HyperCeiler.

 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.

 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.

 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.

 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.libhook.rules.various.clipboard;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.dexkit.IDexKit;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.base.BaseData;

import java.lang.reflect.Method;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

public class SoGouClipboard extends BaseHook {
    private final ClipboardWriteScope writeScope = new ClipboardWriteScope();
    private Method mSogouMethod;

    @Override
    protected boolean useDexKit() {
        return true;
    }

    @Override
    protected boolean initDexKit() {
        // 改动日志 (2026.12.06)：
        // com.sohu.inputmethod.sogou.xiaomi 10.32.21.202609081832 里 "sogou_clipboard_tmp" 仍在
        // （com.sohu.inputmethod.clipboard.p），但旧锚点依赖的数字常量 150（小米定制版）/ 80064（通用版）
        // 已随版本漂移消失，旧查询在该版本 0 命中，requiredMember 抛 NoResultException 导致整条规则被跳过
        // （设备日志 modules_2026-12-05T23:23:30.053718.log 23:23:46 / 23:34:58）。
        // 目标语义：剪贴板条目写入前会先 queryBuilder.list() 读出现有条目，超过阈值（旧版 150，本版 0x2710=10000）
        // 就删掉最旧一条；Hook 期间让 list() 返回 null，即跳过这次数量裁剪，等价于“解除剪贴板数量限制”。
        // 因此：先用旧查询 optional 兜底（兼容仍保留 150/80064 的旧版，命中即用），旧版/本版都不会因为
        // 旧查询 0 命中而中断；再改用结构不变量定位本版目标：
        //   含 "sogou_clipboard_tmp" 的类里，唯一“调用 QueryBuilder#list() + AbstractDao#insertOrReplace +
        //   返回 void”的方法（本版为 p.H(Lcom/sohu/inputmethod/clipboard/c;)V；该判空后裁剪逻辑见其 smali：
        //   if-eqz p0, :cond_69，list() 返回 null 时安全跳过，不会 NPE）。
        // 已用 /root/tools/dexq.py 在本版反汇编上离线复算：旧查询 0 命中，新查询全 APK 1 命中且唯一。
        mSogouMethod = optionalMember("sogou", new IDexKit() {
            @Override
            public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                return bridge.findMethod(FindMethod.create()
                    .matcher(MethodMatcher.create()
                        .declaredClass(ClassMatcher.create()
                            .usingStrings("sogou_clipboard_tmp"))
                        .usingNumbers("com.sohu.inputmethod.sogou.xiaomi".equals(getPackageName()) ? 150 : 80064)
                    )).singleOrNull();
            }
        });

        if (mSogouMethod == null) {
            mSogouMethod = optionalMember("sogou_trim", new IDexKit() {
                @Override
                public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                    return bridge.findMethod(FindMethod.create()
                        .matcher(MethodMatcher.create()
                            .declaredClass(ClassMatcher.create()
                                .usingStrings("sogou_clipboard_tmp"))
                            .addInvoke("Lorg/greenrobot/greendao/query/QueryBuilder;->list()Ljava/util/List;")
                            .addInvoke("Lorg/greenrobot/greendao/AbstractDao;->insertOrReplace(Ljava/lang/Object;)J")
                            .returnType(void.class)
                        )).singleOrNull();
                }
            });
        }
        return mSogouMethod != null;
    }

    @Override
    public void init() {
        // 改动日志 (2026.12.06)：旧/新查询都未命中时 mSogouMethod 为 null（initDexKit 已返回 false，这里再判空防御）。
        if (mSogouMethod == null) return;
        hookMethod(mSogouMethod, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                writeScope.enter();
            }

            @Override
            public void after(HookParam param) {
                writeScope.exit();
            }
        });
        findAndHookMethod("org.greenrobot.greendao.query.QueryBuilder",
            "list", new IMethodHook()  {
                    @Override
                    public void before(HookParam param) {
                        // 同进程其他线程的查询不得受剪贴板写入影响。
                        if (writeScope.active()) {
                            param.setResult(null);

                        }
                    }
                }
        );
    }
}
