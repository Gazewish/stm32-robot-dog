#ifndef _DOG_UART_CONTROLLER_H_
#define _DOG_UART_CONTROLLER_H_

#include <cstdint>
#include <mutex>
#include <string>
#include <driver/gpio.h>
#include <driver/uart.h>

/**
 * @brief STM32 v1.2.1 桌面宠物底板串口控制器
 *
 * 通过 UART1 (9600 8N1) 发送单字节 HEX 指令（0x29 ~ 0x50）驱动 STM32 舵机动作、
 * 4 角呼吸灯与 OLED 电量显示。
 * 所有动作名均支持英文标准名与中文别名，便于大模型 MCP 工具稳定调用。
 */
class DogUartController {
public:
    DogUartController(uart_port_t uart_port, gpio_num_t tx_gpio, gpio_num_t rx_gpio, int baud_rate);
    ~DogUartController();

    // 禁止拷贝
    DogUartController(const DogUartController&) = delete;
    DogUartController& operator=(const DogUartController&) = delete;

    /**
     * @brief 直接发送单字节原始指令到 STM32
     * @param cmd 单字节 HEX 指令（例如 0x43 表示打招呼）
     * @return true 发送成功；false 串口未初始化或写入失败
     */
    bool SendRawByte(uint8_t cmd);

    /**
     * @brief 按动作名称执行动作（支持英文和中文别名）
     * @param action 动作名，如 "greet", "sit", "forward", "wag_tail" 等
     * @param out_message 返回给大模型的执行结果说明
     * @return true 指令识别并发送成功；false 未知动作名或发送失败
     */
    bool ExecuteAction(const std::string& action, std::string& out_message);

    /**
     * @brief 控制底板 4 角灯光/呼吸灯
     * @param mode "on" / "off" / "breathe_on" / "breathe_off"
     * @param out_message 返回给大模型的执行结果说明
     */
    bool SetLedMode(const std::string& mode, std::string& out_message);

    /**
     * @brief 切换底板 1.3 寸 OLED 屏幕的电池电量显示（发送 0x50）
     */
    bool ToggleBatteryDisplay(std::string& out_message);

private:
    uart_port_t uart_port_;
    bool initialized_ = false;
    std::mutex mutex_;
};

#endif // _DOG_UART_CONTROLLER_H_
