/*
 * This file is part of HyperCeiler.
 *
 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */

package com.sevtinge.hyperceiler.libhook.rules.systemsettings;

import static com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool.getModuleRes;

import android.content.Context;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.Spinner;
import android.widget.TextView;

import com.sevtinge.hyperceiler.libhook.R;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.util.Objects;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class MoreVpnTypes extends BaseHook {
    private static final int MAX_VPN_TYPE = 8;

    @Override
    public void init() {
        Class<?> vpnProfileClass = findClassIfExists("com.android.internal.net.VpnProfile");
        if (vpnProfileClass != null) {
            findAndHookMethod(vpnProfileClass, "isLegacyType", int.class, new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    int type = (int) param.getArgs()[0];
                    if (type >= 0 && type <= 5) {
                        param.setResult(true);
                    }
                }
            });
        }

        Class<?> editFragment = findClassIfExists("com.android.settings.vpn2.MiuiVpnEditFragment");
        Class<?> configDialog = findClassIfExists("com.android.settings.vpn2.ConfigDialog");
        Class<?> miuiSpinner = findClassIfExists("miuix.appcompat.widget.Spinner");
        if (editFragment == null && configDialog == null) return;

        if (editFragment != null && miuiSpinner != null
            && findMethodExactIfExists(editFragment, "setTypesByFeature", miuiSpinner) != null) {
            hookTypeSpinner(editFragment, miuiSpinner, true);
            hookVpnTypeMethods(editFragment, vpnProfileClass, true);
        }
        if (configDialog != null
            && findMethodExactIfExists(configDialog, "setTypesByFeature", Spinner.class) != null) {
            hookTypeSpinner(configDialog, Spinner.class, false);
            hookVpnTypeMethods(configDialog, vpnProfileClass, false);
        }
    }

    private void hookVpnTypeMethods(Class<?> clazz, Class<?> vpnProfileClass, boolean isEditFragment) {
        hookConvertVpnType(clazz);
        hookOnItemSelected(clazz, isEditFragment);
        hookValidate(clazz, isEditFragment);
        hookGetProfile(clazz, vpnProfileClass);
    }

    private void hookConvertVpnType(Class<?> clazz) {
        if (findMethodExactIfExists(clazz, "convertVpnProfileConstantToTypeIndex", int.class) == null) {
            return;
        }
        findAndHookMethod(clazz, "convertVpnProfileConstantToTypeIndex", int.class, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                int type = (int) param.getArgs()[0];
                param.setResult(type >= 0 && type <= MAX_VPN_TYPE ? type : 0);
            }
        });
    }

    private void hookOnItemSelected(Class<?> clazz, boolean isEditFragment) {
        if (findMethodExactIfExists(clazz, "onItemSelected", AdapterView.class, View.class, int.class, long.class) == null) {
            return;
        }
        findAndHookMethod(clazz, "onItemSelected", AdapterView.class, View.class, int.class, long.class, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Object thiz = param.getThisObject();
                Object adapterView = param.getArgs()[0];
                Object mType = getObjectField(thiz, "mType");
                if (!Objects.equals(adapterView, mType)) return;

                int position = (int) param.getArgs()[2];
                int type = position >= 0 && position <= MAX_VPN_TYPE ? position : 0;
                callMethod(thiz, "changeType", type);
                if (isEditFragment) {
                    boolean editing = getBooleanField(thiz, "mEditing");
                    boolean valid = (boolean) callMethod(thiz, "validate", editing);
                    callMethod(thiz, "onEditStateChange", valid);
                } else {
                    callMethod(thiz, "updateUiControls");
                }
                param.setResult(null);
            }
        });
    }

    private void hookValidate(Class<?> clazz, boolean isEditFragment) {
        if (findMethodExactIfExists(clazz, "validate", boolean.class) == null) {
            return;
        }
        findAndHookMethod(clazz, "validate", boolean.class, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Object thiz = param.getThisObject();
                boolean editing = (boolean) param.getArgs()[0];
                param.setResult(validateWithAllTypes(thiz, editing, isEditFragment));
            }
        });
    }

    private void hookGetProfile(Class<?> clazz, Class<?> vpnProfileClass) {
        if (vpnProfileClass == null || findMethodExactIfExists(clazz, "getProfile") == null) {
            return;
        }
        findAndHookMethod(clazz, "getProfile", new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Object thiz = param.getThisObject();
                param.setResult(buildProfileWithAllTypes(thiz, vpnProfileClass));
            }
        });
    }

    private boolean validateWithAllTypes(Object thiz, boolean editing, boolean isEditFragment) {
        if (!isEditFragment && !isLockdownProfileValid(thiz)) {
            return false;
        }

        Spinner typeSpinner = (Spinner) getObjectField(thiz, "mType");
        int type = typeSpinner.getSelectedItemPosition();

        if (!editing && (boolean) callMethod(thiz, "requiresUsernamePassword", type)) {
            return getTextLength(thiz, "mUsername") != 0 && getTextLength(thiz, "mPassword") != 0;
        }

        return hasValidBaseFields(thiz) && hasValidTypeCredentials(thiz, type);
    }

    private boolean isLockdownProfileValid(Object thiz) {
        CheckBox alwaysOn = (CheckBox) getObjectField(thiz, "mAlwaysOnVpn");
        if (alwaysOn == null || !alwaysOn.isChecked()) {
            return true;
        }
        Object profile = callMethod(thiz, "getProfile");
        return profile == null || (boolean) callMethod(profile, "isValidLockdownProfile");
    }

    private boolean hasValidBaseFields(Object thiz) {
        return getTextLength(thiz, "mName") != 0
            && getTextLength(thiz, "mServer") != 0
            && (boolean) callMethod(thiz, "validateAddresses", getTextString(thiz, "mDnsServers"), false)
            && (boolean) callMethod(thiz, "validateAddresses", getTextString(thiz, "mRoutes"), true);
    }

    private boolean hasValidTypeCredentials(Object thiz, int type) {
        if (type >= 6 && type <= MAX_VPN_TYPE && getTextLength(thiz, "mIpsecIdentifier") == 0) {
            return false;
        }

        return switch (type) {
            case 0, 5, 6 -> true;
            case 1, 3, 7 -> getTextLength(thiz, "mIpsecSecret") != 0;
            case 2, 4, 8 -> ((Spinner) getObjectField(thiz, "mIpsecUserCert")).getSelectedItemPosition() != 0;
            default -> false;
        };
    }

    private Object buildProfileWithAllTypes(Object thiz, Class<?> vpnProfileClass) {
        Object existing = getObjectField(thiz, "mProfile");
        String key = (String) getObjectField(existing, "key");
        Object profile = newInstance(vpnProfileClass, key);

        setObjectField(profile, "name", getTextString(thiz, "mName"));
        int type = ((Spinner) getObjectField(thiz, "mType")).getSelectedItemPosition();
        if (type < 0 || type > MAX_VPN_TYPE) type = 0;
        setIntField(profile, "type", type);
        setObjectField(profile, "server", getTextString(thiz, "mServer").trim());
        setObjectField(profile, "username", getTextString(thiz, "mUsername"));
        setObjectField(profile, "password", getTextString(thiz, "mPassword"));

        if (type <= 5) {
            setObjectField(profile, "searchDomains", getTextString(thiz, "mSearchDomains").trim());
            setObjectField(profile, "dnsServers", getTextString(thiz, "mDnsServers").trim());
            setObjectField(profile, "routes", getTextString(thiz, "mRoutes").trim());
        } else {
            setObjectField(profile, "ipsecIdentifier", getTextString(thiz, "mIpsecIdentifier"));
        }

        switch (type) {
            case 0 -> setBooleanField(profile, "mppe", isChecked(getObjectField(thiz, "mMppe")));
            case 1 -> {
                setObjectField(profile, "l2tpSecret", getTextString(thiz, "mL2tpSecret"));
                setObjectField(profile, "ipsecIdentifier", getTextString(thiz, "mIpsecIdentifier"));
                setObjectField(profile, "ipsecSecret", getTextString(thiz, "mIpsecSecret"));
            }
            case 2 -> {
                setObjectField(profile, "l2tpSecret", getTextString(thiz, "mL2tpSecret"));
                setCertFromSpinner(thiz, profile, "mIpsecUserCert", "ipsecUserCert");
                setCertFromSpinner(thiz, profile, "mIpsecCaCert", "ipsecCaCert");
                setCertFromSpinner(thiz, profile, "mIpsecServerCert", "ipsecServerCert");
            }
            case 3 -> {
                setObjectField(profile, "ipsecIdentifier", getTextString(thiz, "mIpsecIdentifier"));
                setObjectField(profile, "ipsecSecret", getTextString(thiz, "mIpsecSecret"));
            }
            case 4 -> {
                setCertFromSpinner(thiz, profile, "mIpsecUserCert", "ipsecUserCert");
                setCertFromSpinner(thiz, profile, "mIpsecCaCert", "ipsecCaCert");
                setCertFromSpinner(thiz, profile, "mIpsecServerCert", "ipsecServerCert");
            }
            case 5 -> {
                setCertFromSpinner(thiz, profile, "mIpsecCaCert", "ipsecCaCert");
                setCertFromSpinner(thiz, profile, "mIpsecServerCert", "ipsecServerCert");
            }
            case 6 -> {
                setCertFromSpinner(thiz, profile, "mIpsecCaCert", "ipsecCaCert");
                setCertFromSpinner(thiz, profile, "mIpsecServerCert", "ipsecServerCert");
            }
            case 7 -> setObjectField(profile, "ipsecSecret", getTextString(thiz, "mIpsecSecret"));
            case 8 -> {
                setCertFromSpinner(thiz, profile, "mIpsecUserCert", "ipsecUserCert");
                setCertFromSpinner(thiz, profile, "mIpsecCaCert", "ipsecCaCert");
                setCertFromSpinner(thiz, profile, "mIpsecServerCert", "ipsecServerCert");
            }
            default -> {
            }
        }

        setBooleanField(profile, "saveLogin", true);
        return profile;
    }

    private void setCertFromSpinner(Object thiz, Object profile, String spinnerField, String profileField) {
        Spinner spinner = (Spinner) getObjectField(thiz, spinnerField);
        if (spinner != null && spinner.getSelectedItemPosition() != 0) {
            Object selected = spinner.getSelectedItem();
            if (selected instanceof String cert) {
                setObjectField(profile, profileField, cert);
            }
        }
    }

    private String getTextString(Object thiz, String fieldName) {
        TextView view = (TextView) getObjectField(thiz, fieldName);
        CharSequence text = view != null ? view.getText() : null;
        return text != null ? text.toString() : "";
    }

    private int getTextLength(Object thiz, String fieldName) {
        return getTextString(thiz, fieldName).length();
    }

    private boolean isChecked(Object view) {
        return view != null && (boolean) callMethod(view, "isChecked");
    }

    private void hookTypeSpinner(Class<?> clazz, Class<?> spinnerClass, boolean useMiuiLayout) {
        if (clazz == null) return;

        findAndHookMethod(clazz, "setTypesByFeature", spinnerClass, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                if (!(param.getArgs()[0] instanceof Spinner spinner)) return;

                Context context = (Context) callMethod(param.getThisObject(), "getContext");
                String[] vpnTypes = getModuleRes(context).getStringArray(
                    R.array.hook_system_settings_vpn_types);

                ArrayAdapter<String> adapter;
                if (useMiuiLayout) {
                    int itemLayout = context.getResources().getIdentifier(
                        "miuix_appcompat_simple_spinner_layout_integrated", "layout", "com.android.settings");
                    int dropDownLayout = context.getResources().getIdentifier(
                        "miuix_appcompat_simple_spinner_dropdown_item", "layout", "com.android.settings");
                    if (itemLayout == 0 || dropDownLayout == 0) {
                        itemLayout = android.R.layout.simple_spinner_item;
                        dropDownLayout = android.R.layout.simple_spinner_dropdown_item;
                    }
                    adapter = new ArrayAdapter<>(context, itemLayout, android.R.id.text1, vpnTypes);
                    adapter.setDropDownViewResource(dropDownLayout);
                } else {
                    adapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_item, vpnTypes);
                    adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                }
                spinner.setAdapter(adapter);
            }
        });
    }
}
