# AI Robot Dog S3 (`ai-dog-s3`) 小智固件自定义开发板

本目录是专为自绘上层板 **`AI_Dog_Brain_Hat_v1`**（`ESP32-S3-DevKitC-1 N16R8`）+ 底层开源 **`STM32 v1.2.1`** 桌面机器小狗编写的 `78/xiaozhi-esp32` 自定义板级支持包（BSP）与 MCP 动作控制工具。

---

## 1. 硬件引脚对照表（面包板验证 & 焊板通用）

| 模块 | 模块引脚 | ESP32-S3 引脚 | 备注 |
|---|---|---|---|
| **INMP441 麦克风** | `VDD` / `GND` / `L/R` | `3V3` / `GND` / `GND` | ⚠️ 电源切勿接反；`L/R` 必须接地 |
| | `WS` / `SCK` / `SD` | `GPIO 4` / `GPIO 5` / `GPIO 6` | I2S 录音 |
| **MAX98357A 功放** | `VIN` / `GND` | `5V` / `GND` | 面包板接 ESP32 `5V`；装机接主板主 `5V` |
| | `LRC` / `BCLK` / `DIN` | `GPIO 15` / `GPIO 16` / `GPIO 7` | `GAIN`/`SD` 悬空；`+/-` 接 `3718 8Ω 2W` 喇叭 |
| **STM32 通信串口** | 底板 `PA10 (RX)` | `GPIO 17 (UART1 TX)` | 9600 bps, 8N1, 单字节 HEX（上层板经 `100Ω` 连接） |
| | 底板 `PA9 (TX)` | `GPIO 18 (UART1 RX)` | 接收预留（面包板单测阶段可先不接） |
| **按键 & 状态灯** | 板载 `BOOT` / `RGB` | `GPIO 0` / `GPIO 48` | DevKitC-1 自带，无需外接 |

---

## 2. 已注册的 3 个 AI MCP 工具

固件启动后会自动向大模型暴露以下 3 个本地工具，**大模型在语音聊天时可以边说话边自主调用**：

1. **`self.dog.perform_action(action)`** — 控制小狗 16 种肢体动作：
   - `stand` (`0x31` 站立/停止)、`sit` (`0x30` 坐下/蹲下)、`lie_down` (`0x32` 趴下)、`sleep` (`0x29` 睡觉)
   - `forward` (`0x33` 前进)、`backward` (`0x34` 后退)、`turn_left` (`0x35` 左转)、`turn_right` (`0x36` 右转)
   - `wiggle` (`0x37` 摇摆)、`wag_tail` (`0x40` 摇尾巴)、`jump_forward` (`0x41` 向前跳)、`jump_backward` (`0x42` 向后跳)
   - `greet` (`0x43` 打招呼/握手)、`stretch` (`0x48` 伸懒腰)、`leg_stretch` (`0x49` 拉伸腿)、`speed_walk` (`0x38` 步行加速)
2. **`self.dog.set_led(mode)`** — 控制机身 4 角灯：
   - `on` (`0x44` 开灯)、`off` (`0x45` 关灯)、`breathe_on` (`0x46` 开呼吸灯)、`breathe_off` (`0x47` 关呼吸灯)
3. **`self.dog.toggle_battery_display()`** — 切换正面 1.3 寸 OLED 眼睛屏的电量显示（`0x50`）。

---

## 3. 编译与烧录步骤（小白保姆级）

### 第一步：安装 ESP-IDF 编译环境（只需装一次）
- 最新版 `xiaozhi-esp32 (v2.6.0+)` 已要求 **`ESP-IDF v6.0.1` 或更高版本（推荐 `v6.1`）**，不再支持 5.x。
- 通过乐鑫新版安装管理器 **EIM (ESP-IDF Installation Manager)** 安装 **`ESP-IDF v6.0.1+` / `v6.1`**，安装路径建议选 `D:\Espressif`。

### 第二步：克隆 `xiaozhi-esp32` 并一键注入本板代码
打开 PowerShell，执行：

```powershell
# 1. 克隆小智开源固件到 D:\Antigravity\xiaozhi-esp32
git clone --depth 1 https://github.com/78/xiaozhi-esp32.git D:\Antigravity\xiaozhi-esp32

# 2. 运行一键集成脚本（自动复制文件并注册到 Kconfig 和 CMakeLists）
D:\Antigravity\stm32-robot-dog\firmware\install_to_xiaozhi.ps1 -XiaozhiRepoPath D:\Antigravity\xiaozhi-esp32
```

### 第三步：配置、编译并烧录到 ESP32-S3
打开 **ESP-IDF 5.4 PowerShell**，将 `ESP32-S3-DevKitC-1` 的 **USB / UART 口** 用数据线插到电脑，执行：

```powershell
cd D:\Antigravity\xiaozhi-esp32

# 1. 设置芯片目标为 ESP32-S3
idf.py set-target esp32s3

# 2. 打开图形配置菜单
idf.py menuconfig
```

在 `menuconfig` 里确认这 3 项（方向键移动、回车进入、空格勾选、`S` 保存、`Q` 退出）：
1. `Xiaozhi Assistant` → `Board Type` → 选择 **`AI Robot Dog S3 (AI_Dog_Brain_Hat_v1 + STM32 v1.2.1)`**
2. `Serial flasher config` → `Flash size` → **`16 MB`**
3. `Component config` → `ESP PSRAM` → 勾选启用，Mode 选 **`Octal Mode PSRAM`**（对应 N16R8）

然后一键编译 + 烧录 + 打开日志监视器：

```powershell
idf.py build flash monitor
```

> 退出日志监视器按快捷键 `Ctrl + ]`。

---

## 4. 阶段 1 面包板联调验证（无需等焊完 STM32！）

1. **配网激活**：上电后手机连上 ESP32 热点 `Xiaozhi-xxxx` 配好家里 Wi-Fi，记住语音播报的 6 位验证码，去 [xiaozhi.me](https://xiaozhi.me) 控制台添加设备。
2. **设置小狗人设（推荐直接复制粘贴到 `xiaozhi.me` 角色介绍）**：
   > 你是一只住在主人书桌上的可爱 AI 机器小狗，性格活泼粘人、偶尔有点小傲娇。说话简短自然、带点小狗的语气（比如“汪！”“好嘞！”）。每当主人让你做动作，或者你感到开心、打招呼、困了的时候，要主动调用 `self.dog.perform_action` 做出对应的身体动作（例如见面打招呼用 `greet`，开心用 `wag_tail` 或 `wiggle`，困了用 `sleep`），让说话和动作自然配合。
3. **验证动作指令**：对着麦克风说“**小狗，跟我打个招呼吧！**”或“**坐下！**”，观察电脑 `idf.py monitor` 窗口，只要出现：
   ```text
   I (12345) DogUart: Sent STM32 command: 0x43
   I (12346) DogUart: 已执行小狗动作: 打招呼(greet) (HEX=0x43)
   ```
   就说明 **语音 → 大模型 → MCP 工具 → ESP32 串口指令** 已经 100% 跑通！等 STM32 底板焊好合体后，小狗就会立刻动起来。

---

## 5. 局域网 HTTP 控制接口（双 Android App 共享，端口 `8088`）

ESP32-S3 连上 Wi-Fi 获取 IP 后，`dog_http_server.cc` 会自动在 `8088` 端口启动无状态 HTTP 控制网关，与小智语音 MCP 共用线程安全（`std::mutex`）的 `DogUartController`。**同一套固件同时兼容独立小狗 App 与研岸小狗联动版，互不冲突**：

| 方法与路径 | 请求体示例 | 作用 |
| :--- | :--- | :--- |
| `GET /api/status` | — | 查询设备在线状态、固件版本、局域网 IP、最近动作与灯光状态 |
| `POST /api/action` | `{"action":"greet"}` | 执行 16 种肢体动作（支持中英文名） |
| `POST /api/led` | `{"mode":"breathe_on"}` | 控制 4 角常亮灯/呼吸灯（`on` / `off` / `breathe_on` / `breathe_off`） |
| `POST /api/battery/toggle` | `{}` | 切换 1.3 寸 OLED 眼睛屏电量显示（`0x50`） |
| `POST /api/ashore/event` | `{"event":"checkin","action":"jump_forward","led":"breathe_on","text":"..."}` | 研岸伴学事件与提醒联动入口（顺序执行动作+灯光，记录播报文本） |
