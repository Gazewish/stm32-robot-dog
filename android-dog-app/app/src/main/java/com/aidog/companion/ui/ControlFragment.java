package com.aidog.companion.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.aidog.companion.R;
import com.aidog.companion.logic.DogBridgeClient;
import com.aidog.companion.logic.DogProtocol;
import com.aidog.companion.widget.DogOledView;
import com.google.android.material.button.MaterialButton;

public class ControlFragment extends Fragment implements DogBridgeClient.StateListener {

    private DogBridgeClient bridge;
    private DogOledView oledStageView;
    private TextView tvFeedback;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_control, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        bridge = DogBridgeClient.getInstance(requireContext());
        oledStageView = view.findViewById(R.id.oledStageView);
        tvFeedback = view.findViewById(R.id.tvControlFeedback);

        bindAction(view.findViewById(R.id.btnForward), "forward");
        bindAction(view.findViewById(R.id.btnBackward), "backward");
        bindAction(view.findViewById(R.id.btnLeft), "turn_left");
        bindAction(view.findViewById(R.id.btnRight), "turn_right");
        bindAction(view.findViewById(R.id.btnStop), "stand");
        bindAction(view.findViewById(R.id.btnSpeedWalk), "speed_walk");

        // 10 个核心姿态与情绪动作动态网格
        String[] gridKeys = {
                "greet", "wag_tail", "wiggle", "sit", "lie_down",
                "sleep", "jump_forward", "jump_backward", "stretch", "leg_stretch"
        };
        GridLayout grid = view.findViewById(R.id.gridActions);
        float d = getResources().getDisplayMetrics().density;
        int m = Math.round(4 * d);
        for (String key : gridKeys) {
            DogProtocol.CommandSpec spec = DogProtocol.findAction(key);
            if (spec == null) continue;
            MaterialButton btn = new MaterialButton(requireContext(), null,
                    com.google.android.material.R.attr.materialButtonOutlinedStyle);
            btn.setText(spec.label + " " + spec.hexString());
            btn.setTextSize(12f);
            btn.setMaxLines(1);
            btn.setInsetTop(0);
            btn.setInsetBottom(0);
            btn.setCornerRadius(Math.round(12 * d));
            btn.setPadding(Math.round(8 * d), 0, Math.round(8 * d), 0);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = 0;
            lp.height = Math.round(42 * d);
            lp.setMargins(m, m, m, m);
            lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            btn.setLayoutParams(lp);
            bindAction(btn, spec.key);
            grid.addView(btn);
        }

        view.findViewById(R.id.btnLedOn).setOnClickListener(v -> sendLed("on"));
        view.findViewById(R.id.btnLedOff).setOnClickListener(v -> sendLed("off"));
        view.findViewById(R.id.btnBreatheOn).setOnClickListener(v -> sendLed("breathe_on"));
        view.findViewById(R.id.btnBreatheOff).setOnClickListener(v -> sendLed("breathe_off"));
        view.findViewById(R.id.btnBatteryToggle).setOnClickListener(v ->
                bridge.toggleBatteryDisplay("control", (ok, msg) -> tvFeedback.setText(msg)));

        view.findViewById(R.id.btnComboWelcome).setOnClickListener(v ->
                bridge.runCombo("开心迎接", new String[]{"greet", "wag_tail", "wiggle"}, "breathe_on",
                        (ok, msg) -> tvFeedback.setText(msg)));
        view.findViewById(R.id.btnComboMorning).setOnClickListener(v ->
                bridge.runCombo("早安拉伸", new String[]{"stretch", "leg_stretch", "stand"}, "on",
                        (ok, msg) -> tvFeedback.setText(msg)));
        view.findViewById(R.id.btnComboSleep).setOnClickListener(v ->
                bridge.runCombo("晚安休眠", new String[]{"lie_down", "sleep"}, "off",
                        (ok, msg) -> tvFeedback.setText(msg)));

        bridge.addListener(this);
        onStateChanged(bridge.getState());
    }

    private void bindAction(View v, String actionKey) {
        v.setOnClickListener(btn ->
                bridge.executeAction(actionKey, "control", (ok, msg) -> {
                    if (isAdded()) tvFeedback.setText(msg);
                }));
    }

    private void sendLed(String mode) {
        bridge.setLedMode(mode, "control", (ok, msg) -> {
            if (isAdded()) tvFeedback.setText(msg);
        });
    }

    @Override
    public void onStateChanged(DogBridgeClient.DogState state) {
        if (!isAdded()) return;
        String caption = (state.simMode ? "[模拟] " : "[真机] ") + state.lastActionLabel;
        oledStageView.setDogVisual(state.expression, state.ledMode, caption);
    }

    @Override
    public void onDestroyView() {
        bridge.removeListener(this);
        super.onDestroyView();
    }
}
