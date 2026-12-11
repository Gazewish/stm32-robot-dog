#include "wifi_board.h"
#include "codecs/no_audio_codec.h"
#include "application.h"
#include "button.h"
#include "config.h"
#include "led/single_led.h"
#include "mcp_server.h"
#include "dog_uart_controller.h"
#include "dog_http_server.h"
#include "dog_cloud_client.h"

#include <expected>
#include <memory>
#include <string>
#include <esp_log.h>

#define TAG "AiDogS3Board"

class AiDogS3Board : public WifiBoard {
private:
    Button boot_button_;
    std::unique_ptr<DogUartController> dog_uart_;
    std::unique_ptr<DogHttpServer> dog_http_server_;
    std::unique_ptr<DogCloudClient> dog_cloud_client_;

    void InitializeButtons() {
        boot_button_.OnClick([this]() {
            auto& app = Application::GetInstance();
            if (app.GetDeviceState() == kDeviceStateStarting) {
                EnterWifiConfigMode();
                return;
            }
            app.ToggleChatState();
        });
    }

    void InitializeDogControllerAndMcpTools() {
        dog_uart_ = std::make_unique<DogUartController>(
            DOG_UART_PORT,
            DOG_UART_TX_GPIO,
            DOG_UART_RX_GPIO,
            DOG_UART_BAUD_RATE
        );

        auto& mcp_server = McpServer::GetInstance();

        // 工具 1：小狗肢体动作控制（对应 STM32 v1.2.1 底板 16 个动作指令）
        mcp_server.AddTool(
            "self.dog.perform_action",
            "控制桌面机器小狗执行肢体动作。当主人要求小狗做动作，或者你（作为机器小狗）想在说话时配合情绪做动作（例如开心时摇尾巴、见面时打招呼、困了趴下睡觉）时调用此工具。\n"
            "参数 action 可选值：\n"
            "- stand: 站立/停止当前动作\n"
            "- sit: 坐下/蹲下\n"
            "- lie_down: 趴下\n"
            "- sleep: 睡觉（放松趴下）\n"
            "- forward: 向前走几步\n"
            "- backward: 向后退几步\n"
            "- turn_left: 向左转\n"
            "- turn_right: 向右转\n"
            "- wiggle: 摇摆身体（撒娇/开心）\n"
            "- wag_tail: 摇尾巴（开/关切换）\n"
            "- jump_forward: 向前跳\n"
            "- jump_backward: 向后跳\n"
            "- greet: 打招呼/握手\n"
            "- stretch: 伸懒腰\n"
            "- leg_stretch: 拉伸腿\n"
            "- speed_walk: 切换步行速度档位",
            PropertyList({
                Property("action", kPropertyTypeString)
            }),
            [this](const PropertyList& properties) -> ToolResult {
                std::string action = properties["action"].value<std::string>();
                std::string result_msg;
                bool ok = dog_uart_->ExecuteAction(action, result_msg);
                if (!ok) {
                    return std::unexpected(result_msg);
                }
                return ReturnValue(result_msg);
            }
        );

        // 工具 2：小狗底板 4 角灯光 / 呼吸灯控制
        mcp_server.AddTool(
            "self.dog.set_led",
            "控制机器小狗机身 4 角氛围灯与呼吸灯。\n"
            "参数 mode 可选值：\n"
            "- on: 打开常亮灯光\n"
            "- off: 关闭灯光\n"
            "- breathe_on: 开启呼吸灯效果\n"
            "- breathe_off: 关闭呼吸灯效果",
            PropertyList({
                Property("mode", kPropertyTypeString)
            }),
            [this](const PropertyList& properties) -> ToolResult {
                std::string mode = properties["mode"].value<std::string>();
                std::string result_msg;
                bool ok = dog_uart_->SetLedMode(mode, result_msg);
                if (!ok) {
                    return std::unexpected(result_msg);
                }
                return ReturnValue(result_msg);
            }
        );

        // 工具 3：切换小狗 1.3 寸 OLED 眼睛屏上的电量显示
        mcp_server.AddTool(
            "self.dog.toggle_battery_display",
            "切换机器小狗正面 1.3 寸 OLED 眼睛屏幕上的电池电量显示（开/关切换）。当主人询问电量或想查看/隐藏电量图标时调用。",
            PropertyList(),
            [this](const PropertyList& /*properties*/) -> ToolResult {
                std::string result_msg;
                bool ok = dog_uart_->ToggleBatteryDisplay(result_msg);
                if (!ok) {
                    return std::unexpected(result_msg);
                }
                return ReturnValue(result_msg);
            }
        );

        ESP_LOGI(TAG, "Registered 3 MCP tools for AI Robot Dog (UART1 -> STM32)");

        // 启动局域网 HTTP 控制 + 实体喇叭播放服务（Wi-Fi 连网获取 IP 后自动监听 8088 端口）
        dog_http_server_ = std::make_unique<DogHttpServer>(dog_uart_.get(), GetAudioCodec(), DOG_HTTP_SERVER_PORT);
        dog_http_server_->RegisterNetworkLifecycle();

        // 启动阿里云公网中继客户端（主动出站长轮询 121.199.31.164:18095，支持云端 TTS 喇叭播报）
        dog_cloud_client_ = std::make_unique<DogCloudClient>(
            dog_uart_.get(), GetAudioCodec(), DOG_CLOUD_RELAY_URL, DOG_CLOUD_DEVICE_SECRET);
        dog_cloud_client_->RegisterNetworkLifecycle();
    }

public:
    AiDogS3Board() : boot_button_(BOOT_BUTTON_GPIO) {
        InitializeButtons();
        InitializeDogControllerAndMcpTools();
        ESP_LOGI(TAG, "AiDogS3Board initialized (AI_Dog_Brain_Hat_v1)");
    }

    virtual Led* GetLed() override {
        static SingleLed led(BUILTIN_LED_GPIO);
        return &led;
    }

    virtual AudioCodec* GetAudioCodec() override {
        static NoAudioCodecSimplex audio_codec(
            AUDIO_INPUT_SAMPLE_RATE,
            AUDIO_OUTPUT_SAMPLE_RATE,
            AUDIO_I2S_SPK_GPIO_BCLK,
            AUDIO_I2S_SPK_GPIO_LRCK,
            AUDIO_I2S_SPK_GPIO_DOUT,
            AUDIO_I2S_MIC_GPIO_SCK,
            AUDIO_I2S_MIC_GPIO_WS,
            AUDIO_I2S_MIC_GPIO_DIN
        );
        return &audio_codec;
    }
};

DECLARE_BOARD(AiDogS3Board);
