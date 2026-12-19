package com.aidog.companion;

import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentTransaction;

import com.aidog.companion.logic.DogBridgeClient;
import com.aidog.companion.logic.DogSettings;
import com.aidog.companion.ui.ChatFragment;
import com.aidog.companion.ui.ControlFragment;
import com.aidog.companion.ui.DeviceFragment;
import com.aidog.companion.ui.MemoryFragment;
import com.google.android.material.bottomnavigation.BottomNavigationView;

import java.util.Locale;

public class MainActivity extends AppCompatActivity implements DogBridgeClient.StateListener {

    private DogSettings settings;
    private DogBridgeClient bridge;
    private TextToSpeech tts;
    private boolean ttsReady = false;

    private TextView tvTopTitle;
    private TextView tvTopSubtitle;
    private TextView tvModeBadge;

    private Fragment chatFragment;
    private Fragment memoryFragment;
    private Fragment controlFragment;
    private Fragment deviceFragment;
    private Fragment activeFragment;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // 适配 Android 15+ Edge-to-Edge 状态栏与底部手势条，避免顶部标题被状态栏遮挡
        android.view.View header = findViewById(R.id.layoutTopHeader);
        BottomNavigationView bottomNav = findViewById(R.id.bottomNav);
        final int headerPadL = header.getPaddingLeft();
        final int headerPadT = header.getPaddingTop();
        final int headerPadR = header.getPaddingRight();
        final int headerPadB = header.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.rootMain), (v, insets) -> {
            Insets sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            header.setPadding(headerPadL, headerPadT + sysBars.top, headerPadR, headerPadB);
            bottomNav.setPadding(0, 0, 0, sysBars.bottom);
            return insets;
        });

        settings = new DogSettings(this);
        bridge = DogBridgeClient.getInstance(this);

        tvTopTitle = findViewById(R.id.tvTopTitle);
        tvTopSubtitle = findViewById(R.id.tvTopSubtitle);
        tvModeBadge = findViewById(R.id.tvModeBadge);

        initTts();
        initFragments();

        bottomNav.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            if (id == R.id.nav_chat) {
                switchTo(chatFragment);
                return true;
            } else if (id == R.id.nav_memory) {
                switchTo(memoryFragment);
                return true;
            } else if (id == R.id.nav_control) {
                switchTo(controlFragment);
                return true;
            } else if (id == R.id.nav_device) {
                switchTo(deviceFragment);
                return true;
            }
            return false;
        });

        bridge.addListener(this);
        onStateChanged(bridge.getState());
    }

    private void initTts() {
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(Locale.SIMPLIFIED_CHINESE);
                ttsReady = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED;
                tts.setPitch(1.12f);
                tts.setSpeechRate(1.05f);
            }
        });
    }

    public void speakIfEnabled(String text) {
        if (!settings.isTtsEnabled() || !ttsReady || tts == null || text == null || text.isEmpty()) {
            return;
        }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "dog_reply_" + System.currentTimeMillis());
    }

    public void refreshTopHeader() {
        onStateChanged(bridge.getState());
    }

    private void initFragments() {
        chatFragment = new ChatFragment();
        memoryFragment = new MemoryFragment();
        controlFragment = new ControlFragment();
        deviceFragment = new DeviceFragment();
        activeFragment = chatFragment;

        getSupportFragmentManager().beginTransaction()
                .add(R.id.fragmentContainer, deviceFragment, "device").hide(deviceFragment)
                .add(R.id.fragmentContainer, controlFragment, "control").hide(controlFragment)
                .add(R.id.fragmentContainer, memoryFragment, "memory").hide(memoryFragment)
                .add(R.id.fragmentContainer, chatFragment, "chat")
                .commit();
    }

    private void switchTo(Fragment target) {
        if (target == activeFragment) return;
        FragmentTransaction tx = getSupportFragmentManager().beginTransaction();
        tx.hide(activeFragment).show(target).commit();
        activeFragment = target;
    }

    @Override
    public void onStateChanged(DogBridgeClient.DogState state) {
        tvTopTitle.setText(settings.getDogName() + " · AI 桌面小狗");
        String mode = state.simMode ? "模拟模式" : "真机 " + state.deviceIp;
        tvTopSubtitle.setText(mode + " · " + state.lastActionLabel);
        if (state.simMode) {
            tvModeBadge.setText("● 模拟在线");
        } else if (state.online) {
            tvModeBadge.setText("● 真机在线");
        } else {
            tvModeBadge.setText("○ 待连接");
        }
    }

    @Override
    protected void onDestroy() {
        bridge.removeListener(this);
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }
}
