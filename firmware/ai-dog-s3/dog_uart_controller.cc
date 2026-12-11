#include "dog_uart_controller.h"

#include <algorithm>
#include <cctype>
#include <unordered_map>
#include <esp_log.h>

#define TAG "DogUart"

namespace {

// ----------------------------------------------------------------------------
// STM32 v1.2.1 底板 USART1 (9600 8N1) 已核实单字节 HEX 协议表
// 核自开源源码 Voice.c / PetAction.c：
//   0x29: 睡觉 (放松趴下)        0x40: 摇尾巴 (开/关切换)
//   0x30: 蹲下 / 坐下            0x41: 向前跳
//   0x31: 站立 / 停止持续运动    0x42: 向后跳
//   0x32: 趴下                   0x43: 打招呼 / 握手
//   0x33: 前进                   0x44: 开启 4 角灯光
//   0x34: 后退                   0x45: 关闭 4 角灯光
//   0x35: 左转                   0x46: 开启呼吸灯
//   0x36: 右转                   0x47: 关闭呼吸灯
//   0x37: 摇摆                   0x48: 伸懒腰
//   0x38: 步行加速 (循环)        0x49: 拉伸腿
//   0x39: 摇摆加速 (原码缺break会顺带切摇尾，默认不暴露给LLM)
//   0x50: OLED 电量显示开/关切换
// ----------------------------------------------------------------------------

struct ActionEntry {
    uint8_t cmd;
    const char* label;
};

std::string NormalizeKey(const std::string& input) {
    std::string out;
    out.reserve(input.size());
    for (unsigned char c : input) {
        if (c == ' ' || c == '-') {
            out.push_back('_');
        } else {
            out.push_back(static_cast<char>(std::tolower(c)));
        }
    }
    return out;
}

const std::unordered_map<std::string, ActionEntry>& GetMotionActionMap() {
    static const std::unordered_map<std::string, ActionEntry> kMap = {
        // 睡觉
        {"sleep",          {0x29, "睡觉(sleep)"}},
        {"睡觉",           {0x29, "睡觉(sleep)"}},
        // 蹲下 / 坐下
        {"sit",            {0x30, "坐下(sit)"}},
        {"squat",          {0x30, "蹲下(squat)"}},
        {"坐下",           {0x30, "坐下(sit)"}},
        {"蹲下",           {0x30, "蹲下(squat)"}},
        // 站立 / 停止
        {"stand",          {0x31, "站立(stand)"}},
        {"stop",           {0x31, "站立停止(stop)"}},
        {"站立",           {0x31, "站立(stand)"}},
        {"停止",           {0x31, "站立停止(stop)"}},
        // 趴下
        {"lie_down",       {0x32, "趴下(lie_down)"}},
        {"lie",            {0x32, "趴下(lie_down)"}},
        {"趴下",           {0x32, "趴下(lie_down)"}},
        // 前进 / 后退 / 左转 / 右转
        {"forward",        {0x33, "前进(forward)"}},
        {"walk_forward",   {0x33, "前进(forward)"}},
        {"前进",           {0x33, "前进(forward)"}},
        {"backward",       {0x34, "后退(backward)"}},
        {"walk_backward",  {0x34, "后退(backward)"}},
        {"后退",           {0x34, "后退(backward)"}},
        {"turn_left",      {0x35, "左转(turn_left)"}},
        {"left",           {0x35, "左转(turn_left)"}},
        {"左转",           {0x35, "左转(turn_left)"}},
        {"turn_right",     {0x36, "右转(turn_right)"}},
        {"right",          {0x36, "右转(turn_right)"}},
        {"右转",           {0x36, "右转(turn_right)"}},
        // 摇摆 / 加速
        {"wiggle",         {0x37, "摇摆(wiggle)"}},
        {"shake",          {0x37, "摇摆(wiggle)"}},
        {"摇摆",           {0x37, "摇摆(wiggle)"}},
        {"speed_walk",     {0x38, "步行加速(speed_walk)"}},
        {"步行加速",       {0x38, "步行加速(speed_walk)"}},
        // 摇尾巴
        {"wag_tail",       {0x40, "摇尾巴(wag_tail)"}},
        {"tail",           {0x40, "摇尾巴(wag_tail)"}},
        {"摇尾巴",         {0x40, "摇尾巴(wag_tail)"}},
        // 跳跃
        {"jump_forward",   {0x41, "向前跳(jump_forward)"}},
        {"jump",           {0x41, "向前跳(jump_forward)"}},
        {"向前跳",         {0x41, "向前跳(jump_forward)"}},
        {"jump_backward",  {0x42, "向后跳(jump_backward)"}},
        {"向后跳",         {0x42, "向后跳(jump_backward)"}},
        // 打招呼 / 握手
        {"greet",          {0x43, "打招呼(greet)"}},
        {"handshake",      {0x43, "握手打招呼(greet)"}},
        {"hello",          {0x43, "打招呼(greet)"}},
        {"打招呼",         {0x43, "打招呼(greet)"}},
        {"握手",           {0x43, "握手打招呼(greet)"}},
        // 伸懒腰 / 拉伸腿
        {"stretch",        {0x48, "伸懒腰(stretch)"}},
        {"伸懒腰",         {0x48, "伸懒腰(stretch)"}},
        {"leg_stretch",    {0x49, "拉伸腿(leg_stretch)"}},
        {"拉伸腿",         {0x49, "拉伸腿(leg_stretch)"}},
    };
    return kMap;
}

const std::unordered_map<std::string, ActionEntry>& GetLedModeMap() {
    static const std::unordered_map<std::string, ActionEntry> kMap = {
        {"on",           {0x44, "开启4角灯光(on)"}},
        {"开灯",         {0x44, "开启4角灯光(on)"}},
        {"off",          {0x45, "关闭4角灯光(off)"}},
        {"关灯",         {0x45, "关闭4角灯光(off)"}},
        {"breathe_on",   {0x46, "开启呼吸灯(breathe_on)"}},
        {"呼吸灯开",     {0x46, "开启呼吸灯(breathe_on)"}},
        {"breathe_off",  {0x47, "关闭呼吸灯(breathe_off)"}},
        {"呼吸灯关",     {0x47, "关闭呼吸灯(breathe_off)"}},
    };
    return kMap;
}

} // namespace

DogUartController::DogUartController(uart_port_t uart_port, gpio_num_t tx_gpio, gpio_num_t rx_gpio, int baud_rate)
    : uart_port_(uart_port) {
    uart_config_t uart_config = {};
    uart_config.baud_rate = baud_rate;
    uart_config.data_bits = UART_DATA_8_BITS;
    uart_config.parity = UART_PARITY_DISABLE;
    uart_config.stop_bits = UART_STOP_BITS_1;
    uart_config.flow_ctrl = UART_HW_FLOWCTRL_DISABLE;
    uart_config.source_clk = UART_SCLK_DEFAULT;

    esp_err_t err = uart_driver_install(uart_port_, 256, 0, 0, nullptr, 0);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "uart_driver_install failed: %s", esp_err_to_name(err));
        return;
    }

    err = uart_param_config(uart_port_, &uart_config);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "uart_param_config failed: %s", esp_err_to_name(err));
        return;
    }

    err = uart_set_pin(uart_port_, tx_gpio, rx_gpio, UART_PIN_NO_CHANGE, UART_PIN_NO_CHANGE);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "uart_set_pin failed: %s", esp_err_to_name(err));
        return;
    }

    initialized_ = true;
    ESP_LOGI(TAG, "STM32 UART initialized on port=%d (TX=GPIO%d, RX=GPIO%d, %d 8N1)",
             uart_port_, tx_gpio, rx_gpio, baud_rate);
}

DogUartController::~DogUartController() {
    if (initialized_) {
        uart_driver_delete(uart_port_);
    }
}

bool DogUartController::SendRawByte(uint8_t cmd) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!initialized_) {
        ESP_LOGE(TAG, "UART not initialized, cannot send 0x%02X", cmd);
        return false;
    }
    int written = uart_write_bytes(uart_port_, reinterpret_cast<const char*>(&cmd), 1);
    if (written != 1) {
        ESP_LOGE(TAG, "Failed to write byte 0x%02X to UART%d", cmd, uart_port_);
        return false;
    }
    ESP_LOGI(TAG, "Sent STM32 command: 0x%02X", cmd);
    return true;
}

bool DogUartController::ExecuteAction(const std::string& action, std::string& out_message) {
    const auto& map = GetMotionActionMap();
    auto it = map.find(NormalizeKey(action));
    if (it == map.end()) {
        // 兼容直接传中文未转小写的查找
        it = map.find(action);
    }
    if (it == map.end()) {
        out_message = "不支持的动作: " + action;
        ESP_LOGW(TAG, "%s", out_message.c_str());
        return false;
    }

    if (!SendRawByte(it->second.cmd)) {
        out_message = "串口发送失败，请检查 ESP32 GPIO17/18 与 STM32 连接";
        return false;
    }

    out_message = std::string("已执行小狗动作: ") + it->second.label;
    ESP_LOGI(TAG, "%s (HEX=0x%02X)", out_message.c_str(), it->second.cmd);
    return true;
}

bool DogUartController::SetLedMode(const std::string& mode, std::string& out_message) {
    const auto& map = GetLedModeMap();
    auto it = map.find(NormalizeKey(mode));
    if (it == map.end()) {
        it = map.find(mode);
    }
    if (it == map.end()) {
        out_message = "不支持的灯光模式: " + mode + "（可选: on, off, breathe_on, breathe_off）";
        ESP_LOGW(TAG, "%s", out_message.c_str());
        return false;
    }

    if (!SendRawByte(it->second.cmd)) {
        out_message = "灯光指令串口发送失败";
        return false;
    }

    out_message = std::string("已切换灯光状态: ") + it->second.label;
    ESP_LOGI(TAG, "%s (HEX=0x%02X)", out_message.c_str(), it->second.cmd);
    return true;
}

bool DogUartController::ToggleBatteryDisplay(std::string& out_message) {
    if (!SendRawByte(0x50)) {
        out_message = "电量显示切换指令发送失败";
        return false;
    }
    out_message = "已切换小狗眼睛屏幕的电量显示状态";
    ESP_LOGI(TAG, "%s (HEX=0x50)", out_message.c_str());
    return true;
}
