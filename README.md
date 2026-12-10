# 桌面 AI 语音机器小狗 (stm32-robot-dog)

基于 **STM32 v1.2.1** 开源四足运动底盘与自绘 **ESP32-S3 (`AI_Dog_Brain_Hat_v1`)** 语音大脑扩展板的桌面 AI 机器小狗项目，接入小智语音平台与自定义 MCP 动作工具。

## 项目结构

- `eda/`：`AI_Dog_Brain_Hat_v1` KiCad 原理图/PCB 工程、生成脚本与预览图
- `bom/`：立创商城元器件 BOM 采购清单
- `docs/`：总体软硬件架构设计文档与新手焊接组装指南
- `firmware/`：ESP32-S3 自定义开发板（`ai-dog-s3`）BSP、UART1 动作控制驱动与一键集成脚本
