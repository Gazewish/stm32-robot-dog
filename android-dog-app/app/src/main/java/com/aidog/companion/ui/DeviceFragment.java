package com.aidog.companion.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.aidog.companion.MainActivity;
import com.aidog.companion.R;
import com.aidog.companion.db.DogDbHelper;
import com.aidog.companion.logic.DogBridgeClient;
import com.aidog.companion.logic.DogSettings;
import com.aidog.companion.model.CommandLog;
import com.google.android.material.switchmaterial.SwitchMaterial;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class DeviceFragment extends Fragment {

    private DogSettings settings;
    private DogBridgeClient bridge;
    private DogDbHelper db;

    private SwitchMaterial swSimMode;
    private EditText etDogIp;
    private EditText etDogPort;
    private TextView tvHardwareStatus;

    private EditText etLlmBaseUrl;
    private EditText etLlmModel;
    private EditText etLlmApiKey;
    private SwitchMaterial swAutoMemory;
    private SwitchMaterial swAutoAction;
    private TextView tvCommandLogs;

    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm:ss", Locale.CHINA);

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_device, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        settings = new DogSettings(requireContext());
        bridge = DogBridgeClient.getInstance(requireContext());
        db = DogDbHelper.getInstance(requireContext());

        swSimMode = view.findViewById(R.id.swSimMode);
        etDogIp = view.findViewById(R.id.etDogIp);
        etDogPort = view.findViewById(R.id.etDogPort);
        tvHardwareStatus = view.findViewById(R.id.tvHardwareStatus);

        etLlmBaseUrl = view.findViewById(R.id.etLlmBaseUrl);
        etLlmModel = view.findViewById(R.id.etLlmModel);
        etLlmApiKey = YOUR_SECRET_HERE;
        swAutoMemory = view.findViewById(R.id.swAutoMemory);
        swAutoAction = view.findViewById(R.id.swAutoAction);
        tvCommandLogs = view.findViewById(R.id.tvCommandLogs);

        loadForm();

        view.findViewById(R.id.btnPresetHotspot).setOnClickListener(v -> {
            swSimMode.setChecked(false);
            etDogIp.setText("192.168.43.100");
            etDogPort.setText("8088");
        });
        view.findViewById(R.id.btnPresetCloud).setOnClickListener(v -> {
            swSimMode.setChecked(false);
            etDogIp.setText("121.199.31.164");
            etDogPort.setText("18095");
        });

        view.findViewById(R.id.btnSaveHardware).setOnClickListener(v -> {
            settings.setSimMode(swSimMode.isChecked());
            settings.setDogIp(etDogIp.getText().toString());
            int port = 8088;
            try {
                port = Integer.parseInt(etDogPort.getText().toString().trim());
            } catch (Exception ignored) {}
            settings.setDogPort(port);
            bridge.syncStateFromSettings();
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).refreshTopHeader();
            }
            Toast.makeText(requireContext(), "硬件连接配置已保存", Toast.LENGTH_SHORT).show();
            refreshLogs();
        });

        view.findViewById(R.id.btnPingDevice).setOnClickListener(v -> {
            tvHardwareStatus.setText("正在探测设备...");
            bridge.pingDevice((ok, msg) -> {
                if (isAdded()) tvHardwareStatus.setText((ok ? "✅ " : "⚠️ ") + msg);
            });
        });

        view.findViewById(R.id.btnPresetDeepSeek).setOnClickListener(v -> {
            etLlmBaseUrl.setText("https://api.deepseek.com/v1");
            etLlmModel.setText("deepseek-chat");
        });
        view.findViewById(R.id.btnPresetQwen).setOnClickListener(v -> {
            etLlmBaseUrl.setText("https://dashscope.aliyuncs.com/compatible-mode/v1");
            etLlmModel.setText("qwen-plus");
        });
        view.findViewById(R.id.btnPresetOpenAi).setOnClickListener(v -> {
            etLlmBaseUrl.setText("https://api.openai.com/v1");
            etLlmModel.setText("gpt-4o-mini");
        });

        view.findViewById(R.id.btnSaveAiConfig).setOnClickListener(v -> {
            settings.setLlmBaseUrl(etLlmBaseUrl.getText().toString());
            settings.setLlmModel(etLlmModel.getText().toString());
            settings.setLlmApiKey(etLlmApiKey.getText().toString());
            settings.setAutoMemoryEnabled(swAutoMemory.isChecked());
            settings.setAutoActionEnabled(swAutoAction.isChecked());
            Toast.makeText(requireContext(), "AI 大脑配置已保存", Toast.LENGTH_SHORT).show();
        });

        view.findViewById(R.id.btnClearLogs).setOnClickListener(v -> {
            db.clearLogs();
            refreshLogs();
        });

        refreshLogs();
    }

    private void loadForm() {
        swSimMode.setChecked(settings.isSimMode());
        etDogIp.setText(settings.getDogIp());
        etDogPort.setText(String.valueOf(settings.getDogPort()));
        etLlmBaseUrl.setText(settings.getLlmBaseUrl());
        etLlmModel.setText(settings.getLlmModel());
        etLlmApiKey.setText(settings.getLlmApiKey());
        swAutoMemory.setChecked(settings.isAutoMemoryEnabled());
        swAutoAction.setChecked(settings.isAutoActionEnabled());
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (!hidden) refreshLogs();
    }

    private void refreshLogs() {
        if (!isAdded()) return;
        List<CommandLog> logs = db.getRecentLogs(25);
        if (logs.isEmpty()) {
            tvCommandLogs.setText("暂无指令记录（去「对话」或「遥控」发一条指令试试）");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (CommandLog l : logs) {
            sb.append(timeFmt.format(new Date(l.timestamp)))
                    .append(" [").append(l.modeLabel).append("] ")
                    .append(l.commandName).append(" (").append(l.hexCode).append(") ")
                    .append(l.success ? "OK" : "FAIL")
                    .append("\n");
        }
        tvCommandLogs.setText(sb.toString().trim());
    }
}
