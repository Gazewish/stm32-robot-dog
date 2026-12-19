package com.aidog.companion.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.aidog.companion.MainActivity;
import com.aidog.companion.R;
import com.aidog.companion.db.DogDbHelper;
import com.aidog.companion.logic.DogAiEngine;
import com.aidog.companion.logic.DogBridgeClient;
import com.aidog.companion.logic.DogProtocol;
import com.aidog.companion.logic.DogSettings;
import com.aidog.companion.model.ChatMessage;
import com.aidog.companion.widget.DogOledView;
import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class ChatFragment extends Fragment implements DogBridgeClient.StateListener {

    private DogDbHelper db;
    private DogSettings settings;
    private DogBridgeClient bridge;
    private DogAiEngine aiEngine;

    private DogOledView miniOledView;
    private TextView tvBrainMode;
    private TextView tvActionState;
    private MaterialButton btnToggleTts;
    private RecyclerView rvMessages;
    private EditText etMessage;
    private MaterialButton btnSend;
    private ChatAdapter adapter;

    private final ActivityResultLauncher<Intent> voiceLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    ArrayList<String> matches = result.getData().getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
                    if (matches != null && !matches.isEmpty()) {
                        etMessage.setText(matches.get(0));
                        sendCurrentInput();
                    }
                }
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_chat, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        db = DogDbHelper.getInstance(requireContext());
        settings = new DogSettings(requireContext());
        bridge = DogBridgeClient.getInstance(requireContext());
        aiEngine = new DogAiEngine(requireContext());

        miniOledView = view.findViewById(R.id.miniOledView);
        tvBrainMode = view.findViewById(R.id.tvChatBrainMode);
        tvActionState = view.findViewById(R.id.tvChatActionState);
        btnToggleTts = view.findViewById(R.id.btnToggleTts);
        rvMessages = view.findViewById(R.id.rvMessages);
        etMessage = view.findViewById(R.id.etMessage);
        btnSend = view.findViewById(R.id.btnSend);

        adapter = new ChatAdapter();
        LinearLayoutManager lm = new LinearLayoutManager(requireContext());
        lm.setStackFromEnd(true);
        rvMessages.setLayoutManager(lm);
        rvMessages.setAdapter(adapter);

        setupQuickPrompts(view.findViewById(R.id.layoutQuickPrompts));
        updateTtsButton();

        btnToggleTts.setOnClickListener(v -> {
            settings.setTtsEnabled(!settings.isTtsEnabled());
            updateTtsButton();
        });

        view.findViewById(R.id.btnVoiceInput).setOnClickListener(v -> startVoiceInput());
        btnSend.setOnClickListener(v -> sendCurrentInput());
        etMessage.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendCurrentInput();
                return true;
            }
            return false;
        });

        bridge.addListener(this);
        refreshUi();
    }

    private void setupQuickPrompts(LinearLayout container) {
        String[] prompts = {
                "打个招呼", "我今天好累，哄哄我", "记住我喜欢喝美式咖啡",
                "你还记得什么", "向前跳一下", "开启呼吸灯", "查一下电量"
        };
        float density = getResources().getDisplayMetrics().density;
        for (String p : prompts) {
            MaterialButton chip = new MaterialButton(requireContext(), null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            chip.setText(p);
            chip.setTextSize(12f);
            chip.setInsetTop(0);
            chip.setInsetBottom(0);
            chip.setMinHeight((int) (32 * density));
            chip.setMinimumHeight((int) (32 * density));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, (int) (34 * density));
            lp.setMarginEnd((int) (6 * density));
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                etMessage.setText(p);
                sendCurrentInput();
            });
            container.addView(chip);
        }
    }

    private void startVoiceInput() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.CHINA.toString());
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "对小狗说点什么...");
        try {
            voiceLauncher.launch(intent);
        } catch (Exception e) {
            Toast.makeText(requireContext(), "当前设备未安装系统语音输入服务，请直接打字聊天", Toast.LENGTH_SHORT).show();
        }
    }

    private void sendCurrentInput() {
        String text = etMessage.getText().toString().trim();
        if (text.isEmpty()) return;
        etMessage.setText("");
        btnSend.setEnabled(false);

        db.addMessage("user", text, "", "");
        reloadMessages();

        aiEngine.chat(text, result -> {
            if (!isAdded()) return;
            btnSend.setEnabled(true);

            StringBuilder actionBadge = new StringBuilder();
            if (settings.isAutoActionEnabled()) {
                if (result.actionKey != null && !result.actionKey.isEmpty()) {
                    DogProtocol.CommandSpec spec = DogProtocol.findAction(result.actionKey);
                    if (spec != null) {
                        bridge.executeAction(spec.key, "chat", null);
                        actionBadge.append(spec.label).append(" (").append(spec.hexString()).append(")");
                    }
                }
                if (result.ledMode != null && !result.ledMode.isEmpty()) {
                    DogProtocol.CommandSpec led = DogProtocol.findLed(result.ledMode);
                    if (led != null) {
                        bridge.setLedMode(led.key, "chat", null);
                        if (actionBadge.length() > 0) actionBadge.append(" · ");
                        actionBadge.append(led.label);
                    }
                }
                if (result.toggleBattery) {
                    bridge.toggleBatteryDisplay("chat", null);
                    if (actionBadge.length() > 0) actionBadge.append(" · ");
                    actionBadge.append("切换 OLED 电量");
                }
            }

            String memoryBadge = "";
            if (settings.isAutoMemoryEnabled() && result.memoryContent != null && !result.memoryContent.isEmpty()) {
                db.addMemory(result.memoryCategory, result.memoryContent, 2, "auto");
                memoryBadge = "已存入长期记忆：" + result.memoryContent;
            }

            db.addMessage("assistant", result.replyText, actionBadge.toString(), memoryBadge);
            refreshUi();

            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).speakIfEnabled(result.replyText);
            }
        });
    }

    private void updateTtsButton() {
        btnToggleTts.setText(settings.isTtsEnabled() ? "🔊 朗读开" : "🔇 静音");
    }

    public void refreshUi() {
        if (!isAdded()) return;
        boolean hasKey = !settings.getLlmApiKey().isEmpty();
        int memCount = db.countMemories();
        tvBrainMode.setText((hasKey ? "云端大模型 (" + settings.getLlmModel() + ")" : "本地智能大脑")
                + " · 已载入 " + memCount + " 条记忆");
        onStateChanged(bridge.getState());
        reloadMessages();
    }

    private void reloadMessages() {
        List<ChatMessage> list = db.getRecentMessages(80);
        adapter.submit(list);
        if (!list.isEmpty()) {
            rvMessages.scrollToPosition(list.size() - 1);
        }
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (!hidden) refreshUi();
    }

    @Override
    public void onStateChanged(DogBridgeClient.DogState state) {
        if (!isAdded()) return;
        miniOledView.setDogVisual(state.expression, state.ledMode, "");
        String ledLabel = "breathe_on".equals(state.ledMode) ? "呼吸灯" : "on".equals(state.ledMode) ? "常亮灯" : "灯关";
        tvActionState.setText("当前姿态：" + state.lastActionLabel + " · " + ledLabel);
    }

    @Override
    public void onDestroyView() {
        bridge.removeListener(this);
        super.onDestroyView();
    }

    private static class ChatAdapter extends RecyclerView.Adapter<ChatAdapter.Holder> {
        private final List<ChatMessage> items = new ArrayList<>();

        void submit(List<ChatMessage> list) {
            items.clear();
            items.addAll(list);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_chat_message, parent, false);
            return new Holder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            ChatMessage m = items.get(position);
            if ("user".equals(m.role)) {
                h.layoutUser.setVisibility(View.VISIBLE);
                h.layoutDog.setVisibility(View.GONE);
                h.tvUserMsg.setText(m.content);
            } else {
                h.layoutUser.setVisibility(View.GONE);
                h.layoutDog.setVisibility(View.VISIBLE);
                h.tvDogMsg.setText(m.content);
                if (m.actionTag != null && !m.actionTag.isEmpty()) {
                    h.tvActionTag.setVisibility(View.VISIBLE);
                    h.tvActionTag.setText("🐾 动作联动：" + m.actionTag);
                } else {
                    h.tvActionTag.setVisibility(View.GONE);
                }
                if (m.memoryTag != null && !m.memoryTag.isEmpty()) {
                    h.tvMemoryTag.setVisibility(View.VISIBLE);
                    h.tvMemoryTag.setText("🧠 " + m.memoryTag);
                } else {
                    h.tvMemoryTag.setVisibility(View.GONE);
                }
            }
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        static class Holder extends RecyclerView.ViewHolder {
            final View layoutDog;
            final View layoutUser;
            final TextView tvDogMsg;
            final TextView tvUserMsg;
            final TextView tvActionTag;
            final TextView tvMemoryTag;

            Holder(@NonNull View v) {
                super(v);
                layoutDog = v.findViewById(R.id.layoutDogBubble);
                layoutUser = v.findViewById(R.id.layoutUserBubble);
                tvDogMsg = v.findViewById(R.id.tvDogMsg);
                tvUserMsg = v.findViewById(R.id.tvUserMsg);
                tvActionTag = v.findViewById(R.id.tvActionTag);
                tvMemoryTag = v.findViewById(R.id.tvMemoryTag);
            }
        }
    }
}
