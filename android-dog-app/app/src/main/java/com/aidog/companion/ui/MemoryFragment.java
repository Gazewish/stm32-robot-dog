package com.aidog.companion.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.aidog.companion.MainActivity;
import com.aidog.companion.R;
import com.aidog.companion.db.DogDbHelper;
import com.aidog.companion.logic.DogSettings;
import com.aidog.companion.model.DogMemory;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MemoryFragment extends Fragment {

    private DogDbHelper db;
    private DogSettings settings;
    private TextView tvMemorySummary;
    private TextView tvPersonaPreview;
    private MemoryAdapter adapter;
    private String currentCategory = "all";

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_memory, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        db = DogDbHelper.getInstance(requireContext());
        settings = new DogSettings(requireContext());

        tvMemorySummary = view.findViewById(R.id.tvMemorySummary);
        tvPersonaPreview = view.findViewById(R.id.tvPersonaPreview);

        RecyclerView rv = view.findViewById(R.id.rvMemories);
        rv.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new MemoryAdapter(mem -> {
            db.deleteMemory(mem.id);
            refreshList();
        }, this::showEditMemoryDialog);
        rv.setAdapter(adapter);

        ChipGroup chipGroup = view.findViewById(R.id.chipGroupCategory);
        chipGroup.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            int id = checkedIds.get(0);
            if (id == R.id.chipProfile) currentCategory = "profile";
            else if (id == R.id.chipHabit) currentCategory = "habit";
            else if (id == R.id.chipEvent) currentCategory = "event";
            else if (id == R.id.chipMoment) currentCategory = "moment";
            else currentCategory = "all";
            refreshList();
        });

        view.findViewById(R.id.btnAddMemory).setOnClickListener(v -> showEditMemoryDialog(null));
        view.findViewById(R.id.btnEditPersona).setOnClickListener(v -> showPersonaDialog());

        refreshList();
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (!hidden) refreshList();
    }

    private void refreshList() {
        if (!isAdded()) return;
        int total = db.countMemories();
        tvMemorySummary.setText(settings.getDogName() + "的长期记忆库（" + total + " 条）");
        tvPersonaPreview.setText("称呼你「" + settings.getOwnerName() + "」· " + settings.getDogPersona());
        adapter.submit(db.getMemories(currentCategory));
    }

    private void showEditMemoryDialog(@Nullable DogMemory existing) {
        LinearLayout box = new LinearLayout(requireContext());
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(p, p, p, 0);

        String[] labels = {"主人画像", "偏好习惯", "重要事项", "互动回忆"};
        String[] keys = {"profile", "habit", "event", "moment"};
        Spinner spCat = new Spinner(requireContext());
        spCat.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_dropdown_item, labels));
        if (existing != null) {
            for (int i = 0; i < keys.length; i++) {
                if (keys[i].equals(existing.category)) spCat.setSelection(i);
            }
        }
        box.addView(spCat);

        EditText etContent = new EditText(requireContext());
        etContent.setHint("例如：我叫小明，晚上 11 点半准备睡觉，最爱喝冰美式");
        if (existing != null) etContent.setText(existing.content);
        box.addView(etContent);

        String[] impLabels = {"普通记忆 ★", "重要记忆 ★★", "核心置顶 ★★★"};
        Spinner spImp = new Spinner(requireContext());
        spImp.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_dropdown_item, impLabels));
        spImp.setSelection(existing != null ? Math.max(0, Math.min(2, existing.importance - 1)) : 1);
        box.addView(spImp);

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(existing == null ? "教小狗记住新事项" : "编辑长期记忆")
                .setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    String content = etContent.getText().toString().trim();
                    if (content.isEmpty()) {
                        Toast.makeText(requireContext(), "记忆内容不能为空", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String cat = keys[spCat.getSelectedItemPosition()];
                    int imp = spImp.getSelectedItemPosition() + 1;
                    if (existing == null) {
                        db.addMemory(cat, content, imp, "manual");
                    } else {
                        db.updateMemory(existing.id, cat, content, imp);
                    }
                    refreshList();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showPersonaDialog() {
        LinearLayout box = new LinearLayout(requireContext());
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(p, p, p, 0);

        EditText etDogName = new EditText(requireContext());
        etDogName.setHint("小狗名字（如 小墨 / 旺财）");
        etDogName.setText(settings.getDogName());
        box.addView(etDogName);

        EditText etOwnerName = new EditText(requireContext());
        etOwnerName.setHint("对你的称呼（如 主人 / 名字）");
        etOwnerName.setText(settings.getOwnerName());
        box.addView(etOwnerName);

        EditText etPersona = new EditText(requireContext());
        etPersona.setHint("性格与说话风格设定");
        etPersona.setMinLines(3);
        etPersona.setText(settings.getDogPersona());
        box.addView(etPersona);

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("调教小狗人设")
                .setView(box)
                .setPositiveButton("应用", (d, w) -> {
                    settings.setDogName(etDogName.getText().toString());
                    settings.setOwnerName(etOwnerName.getText().toString());
                    settings.setDogPersona(etPersona.getText().toString());
                    refreshList();
                    if (getActivity() instanceof MainActivity) {
                        ((MainActivity) getActivity()).refreshTopHeader();
                    }
                    Toast.makeText(requireContext(), "人设已更新，下次对话立即生效", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static class MemoryAdapter extends RecyclerView.Adapter<MemoryAdapter.Holder> {
        interface OnAction { void run(DogMemory m); }

        private final List<DogMemory> items = new ArrayList<>();
        private final OnAction onDelete;
        private final OnAction onEdit;
        private final SimpleDateFormat fmt = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA);

        MemoryAdapter(OnAction onDelete, OnAction onEdit) {
            this.onDelete = onDelete;
            this.onEdit = onEdit;
        }

        void submit(List<DogMemory> list) {
            items.clear();
            items.addAll(list);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_memory, parent, false);
            return new Holder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            DogMemory m = items.get(position);
            h.tvCategory.setText(m.categoryLabel());
            String stars = m.importance >= 3 ? "★★★" : (m.importance == 2 ? "★★" : "★");
            String src = "manual".equals(m.source) ? "手动教导" : "对话学习";
            h.tvMeta.setText(stars + " · " + src + " · " + fmt.format(new Date(m.createdAt)));
            h.tvContent.setText(m.content);
            h.btnDelete.setOnClickListener(v -> onDelete.run(m));
            h.itemView.setOnClickListener(v -> onEdit.run(m));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        static class Holder extends RecyclerView.ViewHolder {
            final TextView tvCategory;
            final TextView tvMeta;
            final TextView tvContent;
            final TextView btnDelete;

            Holder(@NonNull View v) {
                super(v);
                tvCategory = v.findViewById(R.id.tvMemCategory);
                tvMeta = v.findViewById(R.id.tvMemMeta);
                tvContent = v.findViewById(R.id.tvMemContent);
                btnDelete = v.findViewById(R.id.btnMemDelete);
            }
        }
    }
}
