package com.sevtinge.hyperceiler.home.order;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.sevtinge.hyperceiler.R;
import com.sevtinge.hyperceiler.home.adapter.DraggableCardAdapter;
import com.sevtinge.hyperceiler.home.utils.HeaderManager;
import com.sevtinge.hyperceiler.utils.ScopeManager;

import java.util.Set;

import fan.bottomsheet.BottomSheetModal;

public class CustomOrderFragment extends Fragment {
    private BottomSheetModal modal;
    private OnCompleteCallBack callback;

    public void setBottomSheetModal(BottomSheetModal modal) { this.modal = modal; }
    public void setCompleteCallBack(OnCompleteCallBack callback) { this.callback = callback; }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        return createContent(inflater, container, () -> { if (modal != null) modal.dismiss(); }, callback);
    }

    public static View createContent(LayoutInflater inflater, ViewGroup container, Runnable dismiss, OnCompleteCallBack callback) {
        View root = inflater.inflate(R.layout.fragment_custom_order, container, false);
        var context = root.getContext();
        RecyclerView list = root.findViewById(R.id.recycler_view);
        var headers = HeaderManager.getCustomOrderHeaders(context, CustomOrderManager.getCustomOrderList());
        var adapter = new DraggableCardAdapter(context, headers);
        list.setLayoutManager(new LinearLayoutManager(context));
        list.setHasFixedSize(true);
        list.setAdapter(adapter);
        root.findViewById(R.id.cancel_button).setOnClickListener(v -> dismiss.run());
        View confirm = root.findViewById(R.id.confirm_button);
        confirm.setOnClickListener(v -> {
            if (!HeaderManager.isScopeSyncEnabled()) {
                HeaderManager.saveHeaderPreferences(adapter.getData());
                dismiss.run();
                if (callback != null) callback.refresh();
                return;
            }
            confirm.setEnabled(false);
            Set<String> current = HeaderManager.getCurrentScopeManagedPackages(adapter.getData());
            Set<String> target = HeaderManager.collectSelectedScopeManagedPackages(adapter.getData());
            ScopeManager.applyScopeDiffAsync(context, current, target, (success, message) -> {
                if (!root.isAttachedToWindow()) return;
                confirm.setEnabled(true);
                Set<String> updated = ScopeManager.peekNormalizedScopeSync();
                if (updated == null) updated = ScopeManager.normalizeScopePackages(target);
                HeaderManager.applyScopeStateToHeaders(adapter.getData(), updated);
                HeaderManager.saveHeaderPreferencesFromScopeState(adapter.getData(), updated);
                adapter.notifyDataSetChanged();
                if (success) {
                    dismiss.run();
                    if (callback != null) callback.refresh();
                } else {
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
                }
            });
        });
        return root;
    }
}
