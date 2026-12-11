#ifndef _BOARD_CONFIG_H_
#define _BOARD_CONFIG_H_

#include <driver/gpio.h>
#include <driver/uart.h>

// ============================================================================
// AI_Dog_Brain_Hat_v1 (ESP32-S3-DevKitC-1 N16R8) 硬件引脚定义
// 严格对应自绘上层扩展板 PCB 走线与 STM32 v1.2.1 底板接口
// ============================================================================

// --- 音频采样率 ---
#define AUDIO_INPUT_SAMPLE_RATE  16000
#define AUDIO_OUTPUT_SAMPLE_RATE 24000

// --- 独立双工 I2S 模式 (INMP441 麦克风 + MAX98357A 功放各自独立总线) ---
#define AUDIO_I2S_METHOD_SIMPLEX

// INMP441 数字麦克风 (VDD=3.3V, GND=GND, L/R=GND 左声道)
#define AUDIO_I2S_MIC_GPIO_WS   GPIO_NUM_4
#define AUDIO_I2S_MIC_GPIO_SCK  GPIO_NUM_5
#define AUDIO_I2S_MIC_GPIO_DIN  GPIO_NUM_6

// MAX98357A 数字功放 (VIN=主5V, GND=GND, GAIN/SD悬空)
#define AUDIO_I2S_SPK_GPIO_LRCK GPIO_NUM_15
#define AUDIO_I2S_SPK_GPIO_BCLK GPIO_NUM_16
#define AUDIO_I2S_SPK_GPIO_DOUT GPIO_NUM_7

// --- 板载按键与状态灯 ---
// ESP32-S3-DevKitC-1 板载 BOOT 按键（短按打断/唤醒对话，开机按住重置 Wi-Fi）
#define BOOT_BUTTON_GPIO        GPIO_NUM_0
// ESP32-S3-DevKitC-1 N16R8 板载 WS2812 RGB LED（状态指示）
#define BUILTIN_LED_GPIO        GPIO_NUM_48

// --- STM32 v1.2.1 底板通信串口 (接底板 USART1: PA10 RX / PA9 TX) ---
// 经上层板 100Ω 保护电阻 R1/R2 连接，协议为 9600 bps, 8N1, 单字节 HEX 指令
#define DOG_UART_PORT           UART_NUM_1
#define DOG_UART_TX_GPIO        GPIO_NUM_17
#define DOG_UART_RX_GPIO        GPIO_NUM_18
#define DOG_UART_BAUD_RATE      9600

// --- 局域网 HTTP 手机控制网关端口（供独立小狗 App 与研岸联动版共享） ---
#define DOG_HTTP_SERVER_PORT    8088

// --- 阿里云公网中继 + 云端 TTS 地址（参考 rpi-face-access 云端中继，穿透校园网/4G/5G） ---
#define DOG_CLOUD_RELAY_URL     "http://121.199.31.164:18095"
#define DOG_CLOUD_DEVICE_SECRET "dog-secret-2026"

#endif // _BOARD_CONFIG_H_
