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
import android.os.Build;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.TextView;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.R;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.util.List;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/**
 * Restores legacy VPN types in Settings VPN editor.
 */
public class MoreVpnTypes extends BaseHook {
    private static final int ART_FINAL_STATIC_BLOCK_SDK = 37;
    private static final int MAX_VPN_TYPE = 8;
    private static final int FONT_LEVEL_LARGE = 2;
    private static final String CLASS_VPN_PROFILE = "com.android.internal.net.VpnProfile";
    private static final String FIELD_VPN_TYPES = "VPN_TYPES";
    private static final String FIELD_TYPE = "mType";
    private static final String FIELD_PROFILE = "mProfile";
    private static final String FIELD_IPSEC_IDENTIFIER = "mIpsecIdentifier";
    private static final String FIELD_IPSEC_SECRET = "mIpsecSecret";
    private static final String FIELD_IPSEC_USER_CERT = "mIpsecUserCert";
    private static final String FIELD_IPSEC_CA_CERT = "mIpsecCaCert";
    private static final String FIELD_IPSEC_SERVER_CERT = "mIpsecServerCert";
    private static final String FIELD_L2TP_SECRET = "mL2tpSecret";
    private static final String FIELD_MPPE = "mMppe";
    private static final String METHOD_SET_TYPES = "setTypesByFeature";
    private static final String METHOD_CONVERT_INDEX = "convertVpnProfileConstantToTypeIndex";
    private static final String METHOD_ON_ITEM_SELECTED = "onItemSelected";
    private static final String METHOD_VALIDATE = "validate";
    private static final String METHOD_GET_PROFILE = "getProfile";
    private static final String METHOD_IS_LEGACY = "isLegacyType";

    @Override
    public void init() {
        Class<?> vpnProfileClass = findClassIfExists(CLASS_VPN_PROFILE);
        findAndHookMethod(CLASS_VPN_PROFILE, METHOD_IS_LEGACY, int.class, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                int type = (int) param.getArgs()[0];
                if (type >= 0 && type <= 5) {
                    param.setResult(true);
                }
            }
        });

        Class<?> editFragment = findClassIfExists("com.android.settings.vpn2.MiuiVpnEditFragment");
        Class<?> configDialog = findClassIfExists("com.android.settings.vpn2.ConfigDialog");
        Class<?> miuiSpinner = findClassIfExists("miuix.appcompat.widget.Spinner");
        if (canUseStaticFieldMutation(editFragment, configDialog)) {
            if (!canHookTypeSpinner(editFragment, miuiSpinner)
                || !canHookTypeSpinner(configDialog, Spinner.class)) return;
            if (editFragment == null && configDialog == null) return;
            setVpnTypes(editFragment);
            setVpnTypes(configDialog);
            hookTypeSpinner(editFragment, miuiSpinner, true);
            hookTypeSpinner(configDialog, Spinner.class, false);
            return;
        }
        hookEditFragmentWithoutFieldMutation(editFragment, miuiSpinner, vpnProfileClass);
    }

    private boolean canUseStaticFieldMutation(Class<?> editFragment, Class<?> configDialog) {
        if (Build.VERSION.SDK_INT >= ART_FINAL_STATIC_BLOCK_SDK) return false;
        return canSetVpnTypes(editFragment) && canSetVpnTypes(configDialog);
    }

    private boolean canSetVpnTypes(Class<?> clazz) {
        return clazz == null || findFieldIfExists(clazz, FIELD_VPN_TYPES) != null;
    }

    private void setVpnTypes(Class<?> clazz) {
        if (clazz != null) {
            setStaticObjectField(clazz, FIELD_VPN_TYPES, List.of(0, 1, 2, 3, 4, 5, 6, 7, 8));
        }
    }

    private boolean canHookTypeSpinner(Class<?> clazz, Class<?> spinnerClass) {
        return clazz == null || (spinnerClass != null
            && findMethodExactIfExists(clazz, METHOD_SET_TYPES, spinnerClass) != null);
    }

    private boolean canHookEditFragmentMethods(Class<?> editFragment, Class<?> miuiSpinner) {
        if (editFragment == null || miuiSpinner == null) return false;
        Object[] checks = {
            findMethodExactIfExists(editFragment, METHOD_SET_TYPES, miuiSpinner),
            findMethodExactIfExists(editFragment, METHOD_CONVERT_INDEX, int.class),
            findMethodExactIfExists(
                editFragment, METHOD_ON_ITEM_SELECTED, AdapterView.class, View.class, int.class, long.class),
            findMethodExactIfExists(editFragment, METHOD_VALIDATE, boolean.class),
            findMethodExactIfExists(editFragment, METHOD_GET_PROFILE)
        };
        for (Object method : checks) {
            if (method == null) return false;
        }
        return true;
    }

    private void hookEditFragmentWithoutFieldMutation(
        Class<?> editFragment, Class<?> miuiSpinner, Class<?> vpnProfileClass
    ) {
        if (vpnProfileClass == null || !canHookEditFragmentMethods(editFragment, miuiSpinner)) {
            XposedLog.w(TAG, getPackageName(), "MiuiVpnEditFragment hooks unavailable on this build");
            return;
        }
        hookTypeSpinner(editFragment, miuiSpinner, true);
        hookConvertIndex(editFragment);
        hookOnItemSelected(editFragment);
        hookValidate(editFragment, vpnProfileClass);
        hookGetProfile(editFragment, vpnProfileClass);
    }

    private void hookConvertIndex(Class<?> editFragment) {
        findAndHookMethod(editFragment, METHOD_CONVERT_INDEX, int.class, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                int type = (int) param.getArgs()[0];
                param.setResult(type >= 0 && type <= MAX_VPN_TYPE ? type : 0);
            }
        });
    }

    private void hookOnItemSelected(Class<?> editFragment) {
        findAndHookMethod(editFragment, METHOD_ON_ITEM_SELECTED,
            AdapterView.class, View.class, int.class, long.class, new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    Object self = param.getThisObject();
                    Object parent = param.getArgs()[0];
                    int position = (int) param.getArgs()[2];
                    if (parent == getObjectField(self, FIELD_TYPE)) {
                        callMethod(self, "changeType", position);
                    }
                    maybeApplyLargeFontScale(self, parent);
                    boolean valid = Boolean.TRUE.equals(
                        callMethod(self, METHOD_VALIDATE, getBooleanField(self, "mEditing")));
                    callMethod(self, "onEditStateChange", valid);
                    param.setResult(null);
                }
            });
    }

    private void maybeApplyLargeFontScale(Object self, Object parent) {
        Context context = (Context) callMethod(self, "getContext");
        Class<?> uiUtils = findClassIfExists("miuix.core.util.MiuixUIUtils");
        if (context == null || uiUtils == null) return;
        Object fontLevel = callStaticMethod(uiUtils, "getFontLevel", context);
        if (Integer.valueOf(FONT_LEVEL_LARGE).equals(fontLevel)) {
            callMethod(self, "applyFontScaleLarge", parent);
        }
    }

    private void hookValidate(Class<?> editFragment, Class<?> vpnProfileClass) {
        findAndHookMethod(editFragment, METHOD_VALIDATE, boolean.class, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Object self = param.getThisObject();
                boolean editing = (boolean) param.getArgs()[0];
                int type = getSelectedPosition(self, FIELD_TYPE);
                param.setResult(validateForType(self, vpnProfileClass, type, editing));
            }
        });
    }

    private boolean validateForType(Object self, Class<?> vpnProfileClass, int type, boolean editing) {
        boolean requiresCreds = Boolean.TRUE.equals(
            callMethod(self, "requiresUsernamePassword", type));
        if (!editing && requiresCreds) {
            return hasText(self, "mUsername") && hasText(self, "mPassword");
        }
        boolean textValid = hasText(self, "mName") && hasText(self, "mServer");
        if (!textValid) return false;
        boolean addressesValid = validateAddresses(self, "mDnsServers", false)
            && validateAddresses(self, "mRoutes", true);
        if (!addressesValid) return false;
        boolean legacy = Boolean.TRUE.equals(callStaticMethod(vpnProfileClass, METHOD_IS_LEGACY, type));
        if (!legacy && !hasText(self, FIELD_IPSEC_IDENTIFIER)) return false;
        return validateTypeCredentials(self, type);
    }

    private boolean validateTypeCredentials(Object self, int type) {
        return switch (type) {
            case 0, 5, 6 -> true;
            case 1, 3, 7 -> hasText(self, FIELD_IPSEC_SECRET);
            case 2, 4, 8 -> getSelectedPosition(self, FIELD_IPSEC_USER_CERT) != 0;
            default -> false;
        };
    }

    private void hookGetProfile(Class<?> editFragment, Class<?> vpnProfileClass) {
        findAndHookMethod(editFragment, METHOD_GET_PROFILE, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                param.setResult(buildProfile(param.getThisObject(), vpnProfileClass));
            }
        });
    }

    private Object buildProfile(Object self, Class<?> vpnProfileClass) {
        Object existing = getObjectField(self, FIELD_PROFILE);
        String key = (String) getObjectField(existing, "key");
        Object profile = newInstance(vpnProfileClass, key);
        int type = getSelectedPosition(self, FIELD_TYPE);
        setObjectField(profile, "name", getFieldText(self, "mName"));
        setIntField(profile, "type", type);
        setObjectField(profile, "server", getFieldText(self, "mServer").trim());
        setObjectField(profile, "username", getFieldText(self, "mUsername"));
        setObjectField(profile, "password", getFieldText(self, "mPassword"));
        populateAddressingFields(self, profile, vpnProfileClass, type);
        populateTypeSpecificFields(self, profile, type);
        setBooleanField(profile, "saveLogin", true);
        return profile;
    }

    private void populateAddressingFields(
        Object self, Object profile, Class<?> vpnProfileClass, int type
    ) {
        boolean legacy = Boolean.TRUE.equals(callStaticMethod(vpnProfileClass, METHOD_IS_LEGACY, type));
        if (legacy) {
            setObjectField(profile, "searchDomains", getFieldText(self, "mSearchDomains").trim());
            setObjectField(profile, "dnsServers", getFieldText(self, "mDnsServers").trim());
            setObjectField(profile, "routes", getFieldText(self, "mRoutes").trim());
        } else {
            setObjectField(profile, "ipsecIdentifier", getFieldText(self, FIELD_IPSEC_IDENTIFIER));
        }
    }

    private void populateTypeSpecificFields(Object self, Object profile, int type) {
        switch (type) {
            case 0 -> setBooleanField(profile, "mppe",
                Boolean.TRUE.equals(callMethod(getObjectField(self, FIELD_MPPE), "isChecked")));
            case 1 -> {
                setObjectField(profile, "l2tpSecret", getFieldText(self, FIELD_L2TP_SECRET));
                setPskFields(self, profile);
            }
            case 2 -> {
                setObjectField(profile, "l2tpSecret", getFieldText(self, FIELD_L2TP_SECRET));
                setUserAndServerCertFields(self, profile);
            }
            case 3, 7 -> setPskFields(self, profile);
            case 4, 8 -> setUserAndServerCertFields(self, profile);
            case 5, 6 -> setServerCertFields(self, profile);
            default -> {
            }
        }
    }

    private void setPskFields(Object self, Object profile) {
        setObjectField(profile, "ipsecIdentifier", getFieldText(self, FIELD_IPSEC_IDENTIFIER));
        setObjectField(profile, "ipsecSecret", getFieldText(self, FIELD_IPSEC_SECRET));
    }

    private void setUserAndServerCertFields(Object self, Object profile) {
        setSelectedCert(self, profile, FIELD_IPSEC_USER_CERT, "ipsecUserCert");
        setServerCertFields(self, profile);
    }

    private void setServerCertFields(Object self, Object profile) {
        setSelectedCert(self, profile, FIELD_IPSEC_CA_CERT, "ipsecCaCert");
        setSelectedCert(self, profile, FIELD_IPSEC_SERVER_CERT, "ipsecServerCert");
    }

    private void setSelectedCert(Object self, Object profile, String spinnerField, String profileField) {
        Spinner spinner = (Spinner) getObjectField(self, spinnerField);
        if (spinner.getSelectedItemPosition() != 0) {
            setObjectField(profile, profileField, spinner.getSelectedItem());
        }
    }

    private boolean validateAddresses(Object self, String fieldName, boolean allowEmpty) {
        return Boolean.TRUE.equals(callMethod(self, "validateAddresses", getFieldText(self, fieldName), allowEmpty));
    }

    private boolean hasText(Object self, String fieldName) {
        TextView view = (TextView) getObjectField(self, fieldName);
        return view.getText().length() != 0;
    }

    private String getFieldText(Object self, String fieldName) {
        TextView view = (TextView) getObjectField(self, fieldName);
        return view.getText().toString();
    }

    private int getSelectedPosition(Object self, String fieldName) {
        Spinner spinner = (Spinner) getObjectField(self, fieldName);
        return spinner.getSelectedItemPosition();
    }

    private void hookTypeSpinner(Class<?> clazz, Class<?> spinnerClass, boolean useMiuiLayout) {
        if (clazz == null) return;

        findAndHookMethod(clazz, METHOD_SET_TYPES, spinnerClass, new IMethodHook() {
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
