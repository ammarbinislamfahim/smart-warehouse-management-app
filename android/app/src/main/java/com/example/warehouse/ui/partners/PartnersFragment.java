package com.example.warehouse.ui.partners;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.example.warehouse.R;
import com.example.warehouse.data.WarehouseRepository;
import com.example.warehouse.model.Supplier;
import com.example.warehouse.model.WarehouseLocation;
import com.example.warehouse.ui.MainActivity;
import com.example.warehouse.ui.RefreshableFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.tabs.TabLayout;

/**
 * Tabbed Suppliers & Warehouse Hubs CRUD directory.
 */
public class PartnersFragment extends Fragment implements RefreshableFragment {
    private WarehouseRepository repo;
    private PartnerAdapter adapter;
    private boolean showWarehouses = false;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_partners, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        repo = new WarehouseRepository(requireContext());
        TabLayout tabs = view.findViewById(R.id.tab_partners);
        RecyclerView rv = view.findViewById(R.id.rv_partners);
        FloatingActionButton fab = view.findViewById(R.id.fab_add_partner);

        adapter = new PartnerAdapter();
        rv.setLayoutManager(new LinearLayoutManager(requireContext()));
        rv.setAdapter(adapter);

        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                showWarehouses = tab.getPosition() == 1;
                refreshData();
            }
            @Override public void onTabUnselected(TabLayout.Tab tab) {}
            @Override public void onTabReselected(TabLayout.Tab tab) {}
        });

        fab.setOnClickListener(v -> {
            if (showWarehouses) {
                WarehouseDialog.show(requireContext(), repo, null, this::notifySaved, this::notifyError);
            } else {
                SupplierDialog.show(requireContext(), repo, null, this::notifySaved, this::notifyError);
            }
        });

        refreshData();
    }

    private void notifySaved() {
        if (getActivity() instanceof MainActivity act) act.refreshAll();
        else refreshData();
        if (getView() != null) Snackbar.make(getView(), "Saved successfully", Snackbar.LENGTH_SHORT).show();
    }

    private void notifyError(String err) {
        if (getView() != null) Snackbar.make(getView(), "Error: " + err, Snackbar.LENGTH_LONG).show();
    }

    @Override
    public void refreshData() {
        if (repo == null || adapter == null) return;
        if (showWarehouses) {
            adapter.submitWarehouses(repo.getAllWarehouses(), repo.getUnitsByWarehouse());
        } else {
            adapter.submitSuppliers(repo.getAllSuppliers());
        }
    }

    private class PartnerAdapter extends RecyclerView.Adapter<PartnerAdapter.VH> {
        private final List<Supplier> suppliers = new ArrayList<>();
        private final List<WarehouseLocation> warehouses = new ArrayList<>();
        private Map<String, Integer> unitsByWh = java.util.Collections.emptyMap();

        void submitSuppliers(List<Supplier> list) {
            suppliers.clear();
            warehouses.clear();
            suppliers.addAll(list);
            notifyDataSetChanged();
        }

        void submitWarehouses(List<WarehouseLocation> list, Map<String, Integer> units) {
            suppliers.clear();
            warehouses.clear();
            warehouses.addAll(list);
            unitsByWh = units;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_partner, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            if (showWarehouses) {
                WarehouseLocation wh = warehouses.get(position);
                int used = unitsByWh.containsKey(wh.id()) ? unitsByWh.get(wh.id()) : 0;
                h.title.setText(wh.id() + " · " + wh.name());
                h.sub.setText("Manager: " + wh.managerName() + " · " + wh.address());
                h.meta.setText(String.format(Locale.US, "Utilization: %d / %d units · %s",
                        used, wh.capacity(), wh.active() ? "Active" : "Inactive"));
                h.editBtn.setOnClickListener(v -> WarehouseDialog.show(requireContext(), repo, wh,
                        PartnersFragment.this::notifySaved, PartnersFragment.this::notifyError));
                h.delBtn.setOnClickListener(v -> repo.deleteWarehouseAsync(wh.id(), (res, err) -> {
                    if (!isAdded()) return;
                    if (err != null) notifyError(err.getMessage());
                    else notifySaved();
                }));
            } else {
                Supplier s = suppliers.get(position);
                h.title.setText(s.id() + " · " + s.name());
                h.sub.setText(s.contactName() + " · " + s.phone() + " · " + s.email());
                h.meta.setText(String.format(Locale.US, "Lead time: %d day(s) · %s",
                        s.leadTimeDays(), s.notes()));
                h.editBtn.setOnClickListener(v -> SupplierDialog.show(requireContext(), repo, s,
                        PartnersFragment.this::notifySaved, PartnersFragment.this::notifyError));
                h.delBtn.setOnClickListener(v -> repo.deleteSupplierAsync(s.id(), (res, err) -> {
                    if (!isAdded()) return;
                    if (err != null) notifyError(err.getMessage());
                    else notifySaved();
                }));
            }
        }

        @Override
        public int getItemCount() {
            return showWarehouses ? warehouses.size() : suppliers.size();
        }

        class VH extends RecyclerView.ViewHolder {
            final TextView title;
            final TextView sub;
            final TextView meta;
            final MaterialButton editBtn;
            final MaterialButton delBtn;

            VH(@NonNull View itemView) {
                super(itemView);
                title = itemView.findViewById(R.id.tv_partner_title);
                sub = itemView.findViewById(R.id.tv_partner_sub);
                meta = itemView.findViewById(R.id.tv_partner_meta);
                editBtn = itemView.findViewById(R.id.btn_partner_edit);
                delBtn = itemView.findViewById(R.id.btn_partner_delete);
            }
        }
    }
}
