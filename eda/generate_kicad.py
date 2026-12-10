"""
Generator & Automated DRC Verifier for AI-Dog Brain Hat (KiCad 7.0 -> EasyEDA Pro)
Board: 78.0 mm x 54.0 mm, 2-layer PCB (matches STM32 desktop pet v1.2.1 footprint)
Integrates:
  - ESP32-S3-DevKitC-1 (N16R8, 44-pin, 25.4mm row spacing)
  - INMP441 I2S Mic header (1x6P, clearly labeled)
  - MAX98357A I2S Amp header (1x7P, standard order, GAIN/SD floating)
  - STM32 v1.2.1 UART1 link (1x4P, GPIO17/18 via 100R R1/R2)
  - Power upgrade: TPS61088 5V 3A+ boost headers + heavy 5V bus to bottom board
  - Anti-brownout isolation: 1N5822 Schottky diode (D1) + 2x 680uF (C1,C2) for ESP32-S3
  - 680uF (C5) bulk cap on main 5V bus + 100nF decoupling (C3,C4) + power LED
"""

import json
import math
import os
import uuid
import zipfile
from collections import defaultdict

OUT_DIR = r"D:\Antigravity\stm32-robot-dog\eda\ai-dog-brain-hat"
ZIP_PATH = r"D:\Antigravity\stm32-robot-dog\eda\ai-dog-brain-hat-kicad.zip"
BOM_PATH = r"D:\Antigravity\stm32-robot-dog\eda\ai-dog-brain-hat-bom.csv"
PNG_PATH = r"D:\Antigravity\stm32-robot-dog\eda\ai-dog-brain-hat-preview.png"

os.makedirs(OUT_DIR, exist_ok=True)

# Deterministic UUIDs for reproducible builds
_uid_counter = 0


def uid():
    global _uid_counter
    _uid_counter += 1
    return str(uuid.uuid5(uuid.NAMESPACE_DNS, f"ai-dog-brain-hat-v1-{_uid_counter}"))


# ==============================================================================
# 1. NET DEFINITIONS
# ==============================================================================
NETS = [
    "",                  # 0: unconnected
    "GND",               # 1
    "V5_MAIN",           # 2: 5V 3A+ from TPS61088 -> MAX98357A, Bottom v1.2.1, D1 anode
    "V5_ESP",            # 3: ~4.65V isolated after 1N5822 + 2x680uF -> ESP32-S3 5V
    "3V3",               # 4: ESP32-S3 onboard 3.3V out -> INMP441 VDD
    "I2S_MIC_WS",        # 5: GPIO4
    "I2S_MIC_SCK",       # 6: GPIO5
    "I2S_MIC_SD",        # 7: GPIO6
    "I2S_AMP_DIN",       # 8: GPIO7
    "I2S_AMP_LRC",       # 9: GPIO15
    "I2S_AMP_BCLK",      # 10: GPIO16
    "ESP_TX_RAW",        # 11: GPIO17 -> R1 (100R)
    "ESP_RX_RAW",        # 12: GPIO18 -> R2 (100R)
    "UART_TX_TO_STM",    # 13: R1 -> J_STM Pin 3 (to STM32 PA10 RX)
    "UART_RX_FROM_STM",  # 14: R2 -> J_STM Pin 4 (from STM32 PA9 TX)
    "LED_A",             # 15: R3 -> LED1 anode
]
NET_ID = {name: i for i, name in enumerate(NETS)}

BOARD_W = 78.0
BOARD_H = 54.0


# ==============================================================================
# 2. FOOTPRINT / PAD GEOMETRY MODEL (Used for PCB generation + DRC + Preview)
# ==============================================================================
class Pad:
    def __init__(self, num, ptype, shape, x, y, sx, sy, drill, layers, net_name):
        self.num = str(num)
        self.ptype = ptype      # "thru_hole" or "smd" or "np_thru_hole"
        self.shape = shape      # "rect", "circle", "oval", "roundrect"
        self.x = round(x, 3)    # local offset before footprint rotation/translation
        self.y = round(y, 3)
        self.sx = sx
        self.sy = sy
        self.drill = drill
        self.layers = layers
        self.net_name = net_name
        # Absolute coordinates filled when added to Footprint
        self.ax = 0.0
        self.ay = 0.0


class Footprint:
    def __init__(self, ref, value, fp_name, x, y, angle=0, pads=None, silk_lines=None, silk_circles=None, ref_pos=(0, -2.5), val_pos=(0, 2.5)):
        self.ref = ref
        self.value = value
        self.fp_name = fp_name
        self.x = round(x, 3)
        self.y = round(y, 3)
        self.angle = angle
        self.pads = pads or []
        self.silk_lines = silk_lines or []
        self.silk_circles = silk_circles or []
        self.ref_pos = ref_pos
        self.val_pos = val_pos
        rad = math.radians(-angle)  # KiCad PCB rotation is CCW in Y-down -> standard (x cos a + y sin a, -x sin a + y cos a)
        ca, sa = math.cos(rad), math.sin(rad)
        for p in self.pads:
            p.ax = round(self.x + p.x * ca - p.y * sa, 3)
            p.ay = round(self.y + p.x * sa + p.y * ca, 3)


def make_header(ref, value, x, y, n_pins, net_map, heavy=False, pitch=2.54, angle=0, ref_pos=(0, -2.4), val_pos=(0, 2.4)):
    pads = []
    drill = 1.2 if heavy else 1.0
    size = 2.1 if heavy else 1.7
    for i in range(n_pins):
        pin_num = i + 1
        net = net_map.get(pin_num, "")
        shape = "rect" if pin_num == 1 else "circle"
        pads.append(Pad(pin_num, "thru_hole", shape, i * pitch, 0.0, size, size, drill, "*.Cu *.Mask", net))
    x0, x1 = -1.27, (n_pins - 1) * pitch + 1.27
    y0, y1 = -1.27, 1.27
    silk = [((x0, y0), (x1, y0)), ((x1, y0), (x1, y1)), ((x1, y1), (x0, y1)), ((x0, y1), (x0, y0))]
    return Footprint(ref, value, f"Connector_PinHeader_2.54mm:PinHeader_1x{n_pins:02d}_P2.54mm_Vertical",
                     x, y, angle=angle, pads=pads, silk_lines=silk, ref_pos=ref_pos, val_pos=val_pos)


def make_0805(ref, value, fp_name, x, y, net1, net2, angle=0, ref_pos=(0, -1.8), val_pos=(0, 1.8)):
    pads = [
        Pad(1, "smd", "roundrect", -0.95, 0.0, 1.0, 1.3, 0.0, "F.Cu F.Paste F.Mask", net1),
        Pad(2, "smd", "roundrect", 0.95, 0.0, 1.0, 1.3, 0.0, "F.Cu F.Paste F.Mask", net2),
    ]
    silk = [((-0.3, -0.85), (0.3, -0.85)), ((-0.3, 0.85), (0.3, 0.85))]
    return Footprint(ref, value, fp_name, x, y, angle=angle, pads=pads, silk_lines=silk, ref_pos=ref_pos, val_pos=val_pos)


def make_radial_cap(ref, value, x, y, net_pos, net_neg, angle=0, ref_pos=(0, -5.2), val_pos=(0, 5.2)):
    # 8mm diameter, 3.5mm pitch (680uF 10V/16V)
    pads = [
        Pad(1, "thru_hole", "rect", -1.75, 0.0, 1.9, 1.9, 0.9, "*.Cu *.Mask", net_pos),
        Pad(2, "thru_hole", "circle", 1.75, 0.0, 1.9, 1.9, 0.9, "*.Cu *.Mask", net_neg),
    ]
    circles = [((0.0, 0.0), 4.1)]
    silk = [((-3.1, -1.3), (-2.3, -1.3)), ((-2.7, -1.7), (-2.7, -0.9))]  # '+' mark
    return Footprint(ref, value, "Capacitor_THT:CP_Radial_D8.0mm_P3.50mm",
                     x, y, angle=angle, pads=pads, silk_lines=silk, silk_circles=circles, ref_pos=ref_pos, val_pos=val_pos)


def make_do201ad(ref, value, x, y, net_k, net_a, angle=0, ref_pos=(0, -3.8), val_pos=(0, 3.8)):
    # 1N5822 Schottky diode, 12.70mm pitch, Pin 1 = Cathode (K, band), Pin 2 = Anode (A)
    pads = [
        Pad(1, "thru_hole", "rect", -6.35, 0.0, 2.4, 2.4, 1.3, "*.Cu *.Mask", net_k),
        Pad(2, "thru_hole", "circle", 6.35, 0.0, 2.4, 2.4, 1.3, "*.Cu *.Mask", net_a),
    ]
    silk = [
        ((-4.6, -2.6), (4.6, -2.6)), ((4.6, -2.6), (4.6, 2.6)),
        ((4.6, 2.6), (-4.6, 2.6)), ((-4.6, 2.6), (-4.6, -2.6)),
        ((-3.2, -2.6), (-3.2, 2.6)), ((-2.8, -2.6), (-2.8, 2.6)),  # cathode band
    ]
    return Footprint(ref, value, "Diode_THT:D_DO-201AD_P12.70mm_Horizontal",
                     x, y, angle=angle, pads=pads, silk_lines=silk, ref_pos=ref_pos, val_pos=val_pos)


def make_mounting_hole(ref, x, y):
    pads = [Pad(1, "np_thru_hole", "circle", 0.0, 0.0, 2.7, 2.7, 2.7, "*.Cu *.Mask", "")]
    circles = [((0.0, 0.0), 2.5)]
    return Footprint(ref, "M2.5", "MountingHole:MountingHole_2.7mm_M2.5",
                     x, y, angle=0, pads=pads, silk_circles=circles, ref_pos=(0, -3.2), val_pos=(0, 3.2))


# ==============================================================================
# 3. PLACEMENT (78.0 mm x 54.0 mm) — Carefully Verified Clearances
# ==============================================================================
FOOTPRINTS = []

# 4x M2.5 mounting holes
FOOTPRINTS.append(make_mounting_hole("H1", 3.5, 3.5))
FOOTPRINTS.append(make_mounting_hole("H2", 74.5, 3.5))
FOOTPRINTS.append(make_mounting_hole("H3", 3.5, 50.5))
FOOTPRINTS.append(make_mounting_hole("H4", 74.5, 50.5))

# ESP32-S3-DevKitC-1 (44-pin N16R8):
# Top view rotated 90 deg CCW -> Antenna LEFT (Pin 1 @ x=8.0), USB RIGHT (Pin 22 @ x=61.34)
# U1_J3 at y=6.50, U1_J1 at y=31.90 (exact 25.40mm / 1000 mil row spacing)
J3_NETS = {1: "GND", 22: "GND"}
J1_NETS = {
    1: "3V3",
    2: "3V3",
    4: "I2S_MIC_WS",
    5: "I2S_MIC_SCK",
    6: "I2S_MIC_SD",
    7: "I2S_AMP_DIN",
    8: "I2S_AMP_LRC",
    9: "I2S_AMP_BCLK",
    10: "ESP_TX_RAW",
    11: "ESP_RX_RAW",
    21: "V5_ESP",
    22: "GND",
}
FOOTPRINTS.append(make_header("U1_J3", "ESP32-S3-J3", 8.00, 6.50, 22, J3_NETS, ref_pos=(26.0, -2.8), val_pos=(26.0, 2.8)))
FOOTPRINTS.append(make_header("U1_J1", "ESP32-S3-J1", 8.00, 31.90, 22, J1_NETS, ref_pos=(26.0, -2.8), val_pos=(26.0, 2.8)))

# Anti-brownout Schottky diode D1 (1N5822, horizontal, 5.3mm tall -> fits cleanly under raised DevKitC!)
# Pin 1 (Cathode, V5_ESP) at x=43.65, y=24.0; Pin 2 (Anode, V5_MAIN) at x=56.35, y=24.0 (4.99mm clear of GND spine at x=61.34!)
FOOTPRINTS.append(make_do201ad("D1", "1N5822", 50.00, 24.00, "V5_ESP", "V5_MAIN", ref_pos=(0, -3.8), val_pos=(0, 3.8)))

# Passive 0805 parts (cleanly spaced with zero silkscreen/courtyard overlaps)
FOOTPRINTS.append(make_0805("C4", "100nF", "Capacitor_SMD:C_0805_2012Metric", 10.50, 38.50, "3V3", "GND"))
FOOTPRINTS.append(make_0805("R1", "100R", "Resistor_SMD:R_0805_2012Metric", 31.00, 37.50, "ESP_TX_RAW", "UART_TX_TO_STM"))
FOOTPRINTS.append(make_0805("R2", "100R", "Resistor_SMD:R_0805_2012Metric", 36.20, 37.50, "ESP_RX_RAW", "UART_RX_FROM_STM"))
FOOTPRINTS.append(make_0805("R3", "2K", "Resistor_SMD:R_0805_2012Metric", 41.20, 37.50, "V5_ESP", "LED_A"))
FOOTPRINTS.append(make_0805("LED1", "PWR_LED", "LED_SMD:LED_0805_2012Metric", 41.20, 41.50, "LED_A", "GND"))
FOOTPRINTS.append(make_0805("C3", "100nF", "Capacitor_SMD:C_0805_2012Metric", 54.50, 34.80, "V5_ESP", "GND"))

# 3x Bulk radial caps 680uF (8mm dia, 100% open sky — NOT under ESP32-S3!)
# Placed at y=41.0, x=50.0 (C1, V5_ESP), x=59.5 (C2, V5_ESP), x=69.0 (C5, V5_MAIN)
FOOTPRINTS.append(make_radial_cap("C1", "680uF/10V", 50.00, 41.00, "V5_ESP", "GND"))
FOOTPRINTS.append(make_radial_cap("C2", "680uF/10V", 59.50, 41.00, "V5_ESP", "GND"))
FOOTPRINTS.append(make_radial_cap("C5", "680uF/10V", 69.00, 41.00, "V5_MAIN", "GND"))

# Bottom row interface headers (y = 49.50, completely clear of ESP32-S3 & USB cable!)
# 1. J_MIC (1x6P): Pin 1=3V3, 2=GND, 3=GND(L/R), 4=WS(GPIO4), 5=SCK(GPIO5), 6=SD(GPIO6)
FOOTPRINTS.append(make_header(
    "J_MIC", "INMP441_MIC", 8.00, 49.50, 6,
    {1: "3V3", 2: "GND", 3: "GND", 4: "I2S_MIC_WS", 5: "I2S_MIC_SCK", 6: "I2S_MIC_SD"},
    ref_pos=(6.35, -2.5), val_pos=(6.35, 2.5)
))

# 2. J_AMP (1x7P): Pin 1=LRC(GPIO15), 2=BCLK(GPIO16), 3=DIN(GPIO7), 4=NC(GAIN), 5=NC(SD), 6=GND, 7=V5_MAIN
FOOTPRINTS.append(make_header(
    "J_AMP", "MAX98357A", 25.00, 49.50, 7,
    {1: "I2S_AMP_LRC", 2: "I2S_AMP_BCLK", 3: "I2S_AMP_DIN", 4: "", 5: "", 6: "GND", 7: "V5_MAIN"},
    ref_pos=(7.62, -2.5), val_pos=(7.62, 2.5)
))

# 3. J_STM (1x4P): Pin 1=V5_MAIN, 2=GND, 3=UART_TX_TO_STM, 4=UART_RX_FROM_STM
FOOTPRINTS.append(make_header(
    "J_STM", "TO_STM32_U8", 44.50, 49.50, 4,
    {1: "V5_MAIN", 2: "GND", 3: "UART_TX_TO_STM", 4: "UART_RX_FROM_STM"},
    ref_pos=(3.81, -2.5), val_pos=(3.81, 2.5)
))

# 4. Power headers (heavy 1.2mm drill pads)
# J_V5_BOT (1x2P): Heavy 5V out to bottom board U6 +/-
FOOTPRINTS.append(make_header(
    "J_V5_BOT", "5V_TO_BOT", 56.50, 49.50, 2,
    {1: "V5_MAIN", 2: "GND"}, heavy=True, ref_pos=(1.27, -2.6), val_pos=(1.27, 2.6)
))
# J_V5_IN (1x2P): 5V 3A+ IN from TPS61088 OUT+ / OUT-
FOOTPRINTS.append(make_header(
    "J_V5_IN", "TPS61088_5V", 62.50, 49.50, 2,
    {1: "V5_MAIN", 2: "GND"}, heavy=True, ref_pos=(1.27, -2.6), val_pos=(1.27, 2.6)
))
# J_V5_AUX (1x2P): Spare 5V / GND output (zero single-pin nets!)
FOOTPRINTS.append(make_header(
    "J_V5_AUX", "5V_AUX", 68.50, 49.50, 2,
    {1: "V5_MAIN", 2: "GND"}, heavy=True, ref_pos=(1.27, -2.6), val_pos=(1.27, 2.6)
))

# Lookup pad absolute coordinate helper
FP_MAP = {fp.ref: fp for fp in FOOTPRINTS}


def pad_xy(ref, pin):
    for p in FP_MAP[ref].pads:
        if p.num == str(pin):
            return (p.ax, p.ay)
    raise KeyError(f"{ref}.{pin} not found")


# ==============================================================================
# 4. EXPLICIT 2-LAYER ROUTING (F.Cu & B.Cu) — Zero Crossings, Verified Clearances
# ==============================================================================
SEGMENTS = []  # list of (x1, y1, x2, y2, width, layer, net)
VIAS = []      # list of (x, y, size, drill, net)


def add_track(pts, width, layer, net):
    for i in range(len(pts) - 1):
        x1, y1 = round(pts[i][0], 3), round(pts[i][1], 3)
        x2, y2 = round(pts[i + 1][0], 3), round(pts[i + 1][1], 3)
        if abs(x1 - x2) > 1e-4 or abs(y1 - y2) > 1e-4:
            SEGMENTS.append((x1, y1, x2, y2, width, layer, net))


def add_via(x, y, net, size=1.0, drill=0.55):
    VIAS.append((round(x, 3), round(y, 3), size, drill, net))


# --- Print exact coordinates for verification while designing routes ---
# U1_J1 pins (y = 31.90):
#   Pin 1 (3V3)       : (8.00, 31.90)
#   Pin 2 (3V3)       : (10.54, 31.90)
#   Pin 4 (GPIO4 WS)  : (15.62, 31.90)
#   Pin 5 (GPIO5 SCK) : (18.16, 31.90)
#   Pin 6 (GPIO6 SD)  : (20.70, 31.90)
#   Pin 7 (GPIO7 DIN) : (23.24, 31.90)
#   Pin 8 (GPIO15 LRC): (25.78, 31.90)
#   Pin 9 (GPIO16 BCK): (28.32, 31.90)
#   Pin 10(GPIO17 TX) : (30.86, 31.90)
#   Pin 11(GPIO18 RX) : (33.40, 31.90)
#   Pin 21(5V V5_ESP) : (58.80, 31.90)
#   Pin 22(GND)       : (61.34, 31.90)
#
# J_MIC (y = 49.50):
#   1 (3V3): 8.00, 2 (GND): 10.54, 3 (GND): 13.08, 4 (WS): 15.62, 5 (SCK): 18.16, 6 (SD): 20.70
# J_AMP (y = 49.50):
#   1 (LRC): 25.00, 2 (BCLK): 27.54, 3 (DIN): 30.08, 4 (NC): 32.62, 5 (NC): 35.16, 6 (GND): 37.70, 7 (V5_MAIN): 40.24
# J_STM (y = 49.50):
#   1 (V5_MAIN): 44.50, 2 (GND): 47.04, 3 (UART_TX): 49.58, 4 (UART_RX): 52.12
# J_V5_BOT (y = 49.50): 1 (V5_MAIN): 56.50, 2 (GND): 59.04
# J_BST_OUT (y = 49.50): 1 (V5_MAIN): 62.50, 2 (GND): 65.04
# J_BST_IN (y = 49.50): 1 (B5V_SW): 68.50, 2 (GND): 71.04

# 1) 3V3 (F.Cu, 0.5mm): U1_J1.1 & .2 -> C4.1 (9.55, 38.50) -> J_MIC.1 (8.00, 49.50)
add_track([pad_xy("U1_J1", 2), pad_xy("U1_J1", 1)], 0.5, "F.Cu", "3V3")
add_track([pad_xy("U1_J1", 1), (8.00, 38.50), pad_xy("C4", 1)], 0.5, "F.Cu", "3V3")
add_track([(8.00, 38.50), pad_xy("J_MIC", 1)], 0.5, "F.Cu", "3V3")

# 2) I2S_MIC (F.Cu, 0.3mm): STRAIGHT VERTICAL LINES! (x = 15.62, 18.16, 20.70!)
add_track([pad_xy("U1_J1", 4), pad_xy("J_MIC", 4)], 0.3, "F.Cu", "I2S_MIC_WS")
add_track([pad_xy("U1_J1", 5), pad_xy("J_MIC", 5)], 0.3, "F.Cu", "I2S_MIC_SCK")
add_track([pad_xy("U1_J1", 6), pad_xy("J_MIC", 6)], 0.3, "F.Cu", "I2S_MIC_SD")

# 3) I2S_AMP (0.3mm):
#    LRC (U1_J1.8 @ 25.78 -> J_AMP.1 @ 25.00) on F.Cu
#    BCLK (U1_J1.9 @ 28.32 -> J_AMP.2 @ 27.54) on F.Cu
#    DIN (U1_J1.7 @ 23.24 -> J_AMP.3 @ 30.08) crosses under LRC/BCLK on B.Cu!
add_track([pad_xy("U1_J1", 8), (25.78, 43.00), (25.00, 43.78), pad_xy("J_AMP", 1)], 0.3, "F.Cu", "I2S_AMP_LRC")
add_track([pad_xy("U1_J1", 9), (28.32, 43.00), (27.54, 43.78), pad_xy("J_AMP", 2)], 0.3, "F.Cu", "I2S_AMP_BCLK")
add_track([pad_xy("U1_J1", 7), (23.24, 41.50), (30.08, 41.50), pad_xy("J_AMP", 3)], 0.3, "B.Cu", "I2S_AMP_DIN")

# 4) UART1 to STM32 (0.3mm):
#    ESP_TX_RAW: U1_J1.10 (30.86, 31.90) -> R1.1 (30.05, 37.50) on F.Cu
#    ESP_RX_RAW: U1_J1.11 (33.40, 31.90) -> R2.1 (35.25, 37.50) on F.Cu
add_track([pad_xy("U1_J1", 10), (30.86, 35.00), (30.05, 35.81), pad_xy("R1", 1)], 0.3, "F.Cu", "ESP_TX_RAW")
add_track([pad_xy("U1_J1", 11), (33.40, 35.00), (35.25, 35.00), pad_xy("R2", 1)], 0.3, "F.Cu", "ESP_RX_RAW")

#    UART_TX_TO_STM: R1.2 (31.95, 37.50) -> via (31.95, 44.50) -> B.Cu -> J_STM.3 (49.58, 49.50)
add_track([pad_xy("R1", 2), (31.95, 44.50)], 0.3, "F.Cu", "UART_TX_TO_STM")
add_via(31.95, 44.50, "UART_TX_TO_STM")
add_track([(31.95, 44.50), (49.58, 44.50), pad_xy("J_STM", 3)], 0.3, "B.Cu", "UART_TX_TO_STM")

#    UART_RX_FROM_STM: R2.2 (37.15, 37.50) -> via (37.15, 43.20) -> B.Cu -> (52.12, 43.20) -> J_STM.4 (52.12, 49.50)
add_track([pad_xy("R2", 2), (37.15, 43.20)], 0.3, "F.Cu", "UART_RX_FROM_STM")
add_via(37.15, 43.20, "UART_RX_FROM_STM")
add_track([(37.15, 43.20), (52.12, 43.20), pad_xy("J_STM", 4)], 0.3, "B.Cu", "UART_RX_FROM_STM")

# 5) V5_ESP (Isolated 4.65V for ESP32-S3, 0.8mm F.Cu):
#    D1.1 (Cathode, 43.65, 24.00) -> (43.65, 28.00) -> (58.80, 28.00) -> U1_J1.21 (58.80, 31.90)
#    U1_J1.21 -> (58.80, 37.50) -> C2.1 (57.75, 41.00)
#    Branch at y=37.50 to C1.1 (48.25, 41.00), and branch ABOVE R3 at y=35.00 to C3.1 (54.25, 35.00) and R3.1 (40.25, 37.50)!
add_track([pad_xy("D1", 1), (43.65, 28.00), (58.80, 28.00), pad_xy("U1_J1", 21)], 0.8, "F.Cu", "V5_ESP")
add_track([pad_xy("U1_J1", 21), (58.80, 37.50), (57.75, 38.55), pad_xy("C2", 1)], 0.8, "F.Cu", "V5_ESP")
add_track([(58.80, 37.50), (53.55, 37.50), (48.25, 37.50), pad_xy("C1", 1)], 0.8, "F.Cu", "V5_ESP")
add_track([(53.55, 37.50), pad_xy("C3", 1)], 0.5, "F.Cu", "V5_ESP")
add_track([pad_xy("C3", 1), (40.25, 34.80), pad_xy("R3", 1)], 0.4, "F.Cu", "V5_ESP")

#    LED_A: R3.2 (42.15, 37.50) -> LED1.1 (40.25, 41.50)
add_track([pad_xy("R3", 2), (42.15, 39.50), (40.25, 39.50), pad_xy("LED1", 1)], 0.3, "F.Cu", "LED_A")

# 6) V5_MAIN (Heavy 1.2mm 5V 3A+ power bus on F.Cu):
#    Connects: J_V5_IN.1 (62.50, 49.50), J_V5_BOT.1 (56.50, 49.50), J_V5_AUX.1 (68.50, 49.50),
#              C5.1 (67.25, 41.00), D1.2 (Anode, 56.35, 24.00), J_STM.1 (44.50, 49.50), J_AMP.7 (40.24, 49.50)
add_track([pad_xy("J_V5_IN", 1), (62.50, 46.20), (56.50, 46.20), pad_xy("J_V5_BOT", 1)], 1.2, "F.Cu", "V5_MAIN")
add_track([(62.50, 46.20), (67.25, 46.20), (68.50, 46.20), pad_xy("J_V5_AUX", 1)], 1.2, "F.Cu", "V5_MAIN")
add_track([(67.25, 46.20), pad_xy("C5", 1)], 1.2, "F.Cu", "V5_MAIN")
add_track([pad_xy("C5", 1), (67.25, 24.00), pad_xy("D1", 2)], 1.0, "F.Cu", "V5_MAIN")
add_track([(56.50, 46.20), (44.50, 46.20), pad_xy("J_STM", 1)], 1.0, "F.Cu", "V5_MAIN")
add_track([(44.50, 46.20), (40.24, 46.20), pad_xy("J_AMP", 7)], 0.8, "F.Cu", "V5_MAIN")

# 7) GND (Explicit B.Cu heavy backbone + F.Cu SMD stubs -> vias to B.Cu):
#    Bottom GND bus on B.Cu along y = 52.20 (1.2mm, below all y=49.50 headers!):
add_track([
    pad_xy("J_MIC", 2), (10.54, 52.20),
    (13.08, 52.20), (37.70, 52.20), (47.04, 52.20),
    (59.04, 52.20), (65.04, 52.20), (71.04, 52.20),
    pad_xy("J_V5_AUX", 2)
], 1.2, "B.Cu", "GND")
add_track([pad_xy("J_MIC", 3), (13.08, 52.20)], 0.8, "B.Cu", "GND")
add_track([pad_xy("J_AMP", 6), (37.70, 52.20)], 1.0, "B.Cu", "GND")
add_track([pad_xy("J_STM", 2), (47.04, 52.20)], 1.0, "B.Cu", "GND")
add_track([pad_xy("J_V5_BOT", 2), (59.04, 52.20)], 1.2, "B.Cu", "GND")
add_track([pad_xy("J_V5_IN", 2), (65.04, 52.20)], 1.2, "B.Cu", "GND")

#    Mid-board GND bus on B.Cu along y = 37.80 (completely clear of C1.1/C2.1/C5.1 at y=41.00!):
add_track([(44.00, 37.80), (51.75, 37.80), (61.25, 37.80), (70.75, 37.80)], 1.0, "B.Cu", "GND")
add_track([pad_xy("C1", 2), (51.75, 37.80)], 1.0, "B.Cu", "GND")
add_track([pad_xy("C2", 2), (61.25, 37.80)], 1.0, "B.Cu", "GND")
add_track([pad_xy("C5", 2), (70.75, 37.80)], 1.0, "B.Cu", "GND")
#    Right vertical GND spine from C5.2 (70.75, 41.00) down to J_V5_AUX.2 (71.04, 49.50)
add_track([pad_xy("C5", 2), (70.75, 45.00), (71.04, 45.29), pad_xy("J_V5_AUX", 2)], 1.2, "B.Cu", "GND")

#    Connect U1_J1.22 (61.34, 31.90) & U1_J3.22 (61.34, 6.50) & U1_J3.1 (8.00, 6.50) on B.Cu!
add_track([(61.25, 37.80), (61.34, 37.71), (61.34, 34.80), pad_xy("U1_J1", 22)], 1.0, "B.Cu", "GND")
add_track([pad_xy("U1_J1", 22), pad_xy("U1_J3", 22)], 1.0, "B.Cu", "GND")
add_track([pad_xy("U1_J3", 1), (8.00, 3.20), (61.34, 3.20), pad_xy("U1_J3", 22)], 0.8, "B.Cu", "GND")

#    SMD GND vias (1.0mm pad / 0.55mm drill -> satisfies EasyEDA Pro default >= 19.7mil rule!):
#      C4.2 (11.45, 38.50) -> via (11.45, 41.50) -> B.Cu -> (10.54, 42.41) -> J_MIC.2 (10.54, 49.50)
add_track([pad_xy("C4", 2), (11.45, 41.50)], 0.4, "F.Cu", "GND")
add_via(11.45, 41.50, "GND")
add_track([(11.45, 41.50), (10.54, 42.41), pad_xy("J_MIC", 2)], 0.6, "B.Cu", "GND")

#      LED1.2 (42.15, 41.50) -> via (44.00, 41.50) -> B.Cu UP to (44.00, 37.80)
add_track([pad_xy("LED1", 2), (44.00, 41.50)], 0.4, "F.Cu", "GND")
add_via(44.00, 41.50, "GND")
add_track([(44.00, 41.50), (44.00, 37.80)], 0.6, "B.Cu", "GND")

#      C3.2 (55.45, 34.80) -> via (56.90, 34.80) -> B.Cu -> (61.34, 34.80) -> touches U1_J1.22 spine!
add_track([pad_xy("C3", 2), (56.90, 34.80)], 0.4, "F.Cu", "GND")
add_via(56.90, 34.80, "GND")
add_track([(56.90, 34.80), (61.34, 34.80)], 0.6, "B.Cu", "GND")


# ==============================================================================
# 5. AUTOMATED ELECTRICAL & GEOMETRIC DRC VERIFIER
# ==============================================================================
def seg_to_pt_dist(x1, y1, x2, y2, px, py):
    dx, dy = x2 - x1, y2 - y1
    l2 = dx * dx + dy * dy
    if l2 < 1e-9:
        return math.hypot(px - x1, py - y1)
    t = max(0.0, min(1.0, ((px - x1) * dx + (py - y1) * dy) / l2))
    return math.hypot(px - (x1 + t * dx), py - (y1 + t * dy))


def seg_to_seg_dist(a1, a2, b1, b2):
    # Check intersection first
    def ccw(p1, p2, p3):
        return (p3[1] - p1[1]) * (p2[0] - p1[0]) - (p2[1] - p1[1]) * (p3[0] - p1[0])

    c1, c2 = ccw(a1, a2, b1), ccw(a1, a2, b2)
    c3, c4 = ccw(b1, b2, a1), ccw(b1, b2, a2)
    if (c1 * c2 < 0) and (c3 * c4 < 0):
        return 0.0
    return min(
        seg_to_pt_dist(a1[0], a1[1], a2[0], a2[1], b1[0], b1[1]),
        seg_to_pt_dist(a1[0], a1[1], a2[0], a2[1], b2[0], b2[1]),
        seg_to_pt_dist(b1[0], b1[1], b2[0], b2[1], a1[0], a1[1]),
        seg_to_pt_dist(b1[0], b1[1], b2[0], b2[1], a2[0], a2[1]),
    )


def run_drc():
    errors = []

    # Collect all copper objects: pads, vias, segments
    all_pads = []
    for fp in FOOTPRINTS:
        for p in fp.pads:
            all_pads.append((fp.ref, p))

    # 1. Connectivity check (every net with >=2 pads must form a single connected component)
    net_pads = defaultdict(list)
    for ref, p in all_pads:
        if p.net_name:
            net_pads[p.net_name].append((ref, p))

    for net, plist in net_pads.items():
        if len(plist) < 2:
            continue
        # Build graph of nodes (pads + segment endpoints + vias) on this net
        nodes = []  # (x, y, layer_set, label)
        for ref, p in plist:
            lset = {"F.Cu", "B.Cu"} if p.ptype == "thru_hole" else {"F.Cu"}
            nodes.append((p.ax, p.ay, lset, f"{ref}.{p.num}"))
        for vx, vy, vs, vd, vnet in VIAS:
            if vnet == net:
                nodes.append((vx, vy, {"F.Cu", "B.Cu"}, f"VIA({vx},{vy})"))
        adj = defaultdict(set)
        # Connect segment endpoints
        net_segs = [s for s in SEGMENTS if s[6] == net]
        seg_node_start = len(nodes)
        for idx, (x1, y1, x2, y2, w, lay, _) in enumerate(net_segs):
            i1 = len(nodes)
            nodes.append((x1, y1, {lay}, f"S{idx}a"))
            i2 = len(nodes)
            nodes.append((x2, y2, {lay}, f"S{idx}b"))
            adj[i1].add(i2)
            adj[i2].add(i1)
        # Connect nodes that touch on a common layer (<= 0.05mm) or lie on a segment of same layer
        for i in range(len(nodes)):
            x1, y1, l1, _ = nodes[i]
            for j in range(i + 1, len(nodes)):
                x2, y2, l2, _ = nodes[j]
                if (l1 & l2) and math.hypot(x1 - x2, y1 - y2) <= 0.12:
                    adj[i].add(j)
                    adj[j].add(i)
        # Also connect pads/vias lying directly along any segment of same net & layer
        for idx, (x1, y1, x2, y2, w, lay, _) in enumerate(net_segs):
            s_i = seg_node_start + 2 * idx
            for i in range(seg_node_start):
                nx, ny, lset, _ = nodes[i]
                if lay in lset and seg_to_pt_dist(x1, y1, x2, y2, nx, ny) <= 0.15:
                    adj[i].add(s_i)
                    adj[s_i].add(i)
        # BFS from node 0
        seen = set()
        stack = [0]
        while stack:
            u = stack.pop()
            if u in seen:
                continue
            seen.add(u)
            stack.extend(adj[u] - seen)
        for k in range(len(plist)):
            if k not in seen:
                errors.append(f"UNCONNECTED PAD on net {net}: {nodes[k][3]} ({nodes[k][0]}, {nodes[k][1]})")

    # 2. Clearance check: segment-to-segment (different nets, same layer)
    MIN_CLR = 0.18  # JLCPCB min is 0.127mm (5 mil); we enforce >= 0.18mm!
    for i in range(len(SEGMENTS)):
        x1, y1, x2, y2, w1, l1, n1 = SEGMENTS[i]
        for j in range(i + 1, len(SEGMENTS)):
            x3, y3, x4, y4, w2, l2, n2 = SEGMENTS[j]
            if l1 != l2 or n1 == n2:
                continue
            d = seg_to_seg_dist((x1, y1), (x2, y2), (x3, y3), (x4, y4))
            clr = d - (w1 + w2) / 2.0
            if clr < MIN_CLR:
                errors.append(f"SEG-SEG CLEARANCE {clr:.3f}mm on {l1}: {n1} ({x1},{y1})-({x2},{y2}) vs {n2} ({x3},{y3})-({x4},{y4})")

    # 3. Clearance check: segment-to-pad (different nets, same layer)
    for x1, y1, x2, y2, w, lay, n1 in SEGMENTS:
        for ref, p in all_pads:
            if p.ptype == "np_thru_hole":
                continue
            p_layers = {"F.Cu", "B.Cu"} if p.ptype == "thru_hole" else {"F.Cu"}
            if lay not in p_layers:
                continue
            if p.net_name == n1 and n1 != "":
                continue
            pr = max(p.sx, p.sy) / 2.0
            d = seg_to_pt_dist(x1, y1, x2, y2, p.ax, p.ay)
            clr = d - w / 2.0 - pr
            if clr < MIN_CLR:
                errors.append(f"SEG-PAD CLEARANCE {clr:.3f}mm on {lay}: seg {n1} vs {ref}.{p.num} ({p.net_name or 'NC'}) at ({p.ax},{p.ay})")

    # 4. Clearance check: via-to-pad & via-to-segment (different nets)
    for vx, vy, vs, vd, vn in VIAS:
        vr = vs / 2.0
        for ref, p in all_pads:
            if p.ptype == "np_thru_hole":
                continue
            if p.net_name == vn and vn != "":
                continue
            pr = max(p.sx, p.sy) / 2.0
            clr = math.hypot(vx - p.ax, vy - p.ay) - vr - pr
            if clr < MIN_CLR:
                errors.append(f"VIA-PAD CLEARANCE {clr:.3f}mm: via {vn} ({vx},{vy}) vs {ref}.{p.num}")
        for x1, y1, x2, y2, w, lay, sn in SEGMENTS:
            if sn == vn:
                continue
            clr = seg_to_pt_dist(x1, y1, x2, y2, vx, vy) - vr - w / 2.0
            if clr < MIN_CLR:
                errors.append(f"VIA-SEG CLEARANCE {clr:.3f}mm on {lay}: via {vn} ({vx},{vy}) vs seg {sn}")

    # 5. Pad-to-pad overlap (different footprints)
    for i in range(len(all_pads)):
        r1, p1 = all_pads[i]
        for j in range(i + 1, len(all_pads)):
            r2, p2 = all_pads[j]
            if r1 == r2:
                continue
            d = math.hypot(p1.ax - p2.ax, p1.ay - p2.ay)
            min_d = (max(p1.sx, p1.sy) + max(p2.sx, p2.sy)) / 2.0 + 0.20
            if d < min_d:
                errors.append(f"PAD-PAD TOO CLOSE ({d:.2f}mm < {min_d:.2f}mm): {r1}.{p1.num} vs {r2}.{p2.num}")

    return errors


# ==============================================================================
# 6. KICAD 7.0 FILE GENERATORS (.kicad_pro, .kicad_sch, .kicad_pcb)
# ==============================================================================
def write_kicad_pro():
    pro = {
        "board": {
            "design_settings": {
                "defaults": {"board_outline_line_width": 0.15, "copper_line_width": 0.25},
                "rules": {
                    "min_clearance": 0.15,
                    "min_copper_edge_clearance": 0.3,
                    "min_track_width": 0.15,
                    "min_via_annular_width": 0.15,
                    "min_via_diameter": 0.6
                }
            }
        },
        "meta": {"filename": "ai-dog-brain-hat.kicad_pro", "version": 1},
        "net_settings": {
            "classes": [{
                "clearance": 0.2,
                "name": "Default",
                "track_width": 0.3,
                "via_diameter": 1.0,
                "via_drill": 0.55
            }]
        },
        "schematic": {"legacy_lib_dir": "", "legacy_lib_list": []}
    }
    with open(os.path.join(OUT_DIR, "ai-dog-brain-hat.kicad_pro"), "w", encoding="utf-8") as f:
        json.dump(pro, f, indent=2)


def make_sch_conn_symbol(lib_id, n_pins):
    # Generic 1xN connector symbol in KiCad 7 lib_symbols format, pins on left pointing right
    h = (n_pins - 1) * 2.54
    y_top = h / 2.0 + 1.27
    y_bot = -h / 2.0 - 1.27
    lines = [
        f'    (symbol "{lib_id}" (pin_names (offset 1.016)) (in_bom yes) (on_board yes)',
        f'      (property "Reference" "J" (at 0 {y_top + 1.27:.2f} 0) (effects (font (size 1.27 1.27))))',
        f'      (property "Value" "{lib_id.split(":")[1]}" (at 0 {y_bot - 1.27:.2f} 0) (effects (font (size 1.27 1.27))))',
        f'      (property "Footprint" "" (at 0 0 0) (effects (font (size 1.27 1.27)) hide))',
        f'      (property "Datasheet" "" (at 0 0 0) (effects (font (size 1.27 1.27)) hide))',
        f'      (symbol "{lib_id.split(":")[1]}_0_1"',
        f'        (rectangle (start -1.27 {y_bot:.2f}) (end 2.54 {y_top:.2f}) (stroke (width 0.254) (type default)) (fill (type background)))',
        f'      )',
        f'      (symbol "{lib_id.split(":")[1]}_1_1"',
    ]
    for i in range(n_pins):
        py = h / 2.0 - i * 2.54
        lines.append(
            f'        (pin passive line (at -3.81 {py:.2f} 0) (length 2.54) (name "Pin_{i+1}" (effects (font (size 1.0 1.0)))) (number "{i+1}" (effects (font (size 1.0 1.0)))))'
        )
    lines.append('      )')
    lines.append('    )')
    return "\n".join(lines)


def make_sch_2pin_symbol(lib_id, ref_prefix, val_name, p1_name="1", p2_name="2"):
    short = lib_id.split(":")[1]
    return "\n".join([
        f'    (symbol "{lib_id}" (pin_numbers hide) (pin_names (offset 0.5)) (in_bom yes) (on_board yes)',
        f'      (property "Reference" "{ref_prefix}" (at 2.54 1.27 0) (effects (font (size 1.27 1.27))))',
        f'      (property "Value" "{val_name}" (at 2.54 -1.27 0) (effects (font (size 1.27 1.27))))',
        f'      (property "Footprint" "" (at 0 0 0) (effects (font (size 1.27 1.27)) hide))',
        f'      (property "Datasheet" "" (at 0 0 0) (effects (font (size 1.27 1.27)) hide))',
        f'      (symbol "{short}_0_1"',
        f'        (rectangle (start -1.27 -2.54) (end 1.27 2.54) (stroke (width 0.254) (type default)) (fill (type background)))',
        f'      )',
        f'      (symbol "{short}_1_1"',
        f'        (pin passive line (at 0 5.08 270) (length 2.54) (name "{p1_name}" (effects (font (size 1.0 1.0)))) (number "1" (effects (font (size 1.0 1.0)))))',
        f'        (pin passive line (at 0 -5.08 90) (length 2.54) (name "{p2_name}" (effects (font (size 1.0 1.0)))) (number "2" (effects (font (size 1.0 1.0)))))',
        f'      )',
        f'    )',
    ])


SCH_UUIDS = {}


def write_kicad_sch():
    lines = [
        '(kicad_sch (version 20230121) (generator eeschema)',
        f'  (uuid "{uid()}")',
        '  (paper "A3")',
        '  (title_block',
        '    (title "AI-Dog Brain Hat v1.0 (ESP32-S3 + 5V3A + Anti-Brownout)")',
        '    (date "2026-12-04")',
        '    (rev "1.0")',
        '    (comment 1 "Stacks on STM32 Desktop Pet v1.2.1 (78x54mm)")',
        '  )',
        '  (lib_symbols',
        make_sch_conn_symbol("Connector_Generic:Conn_01x22", 22),
        make_sch_conn_symbol("Connector_Generic:Conn_01x07", 7),
        make_sch_conn_symbol("Connector_Generic:Conn_01x06", 6),
        make_sch_conn_symbol("Connector_Generic:Conn_01x04", 4),
        make_sch_conn_symbol("Connector_Generic:Conn_01x02", 2),
        make_sch_2pin_symbol("Device:D_Schottky", "D", "1N5822", "K", "A"),
        make_sch_2pin_symbol("Device:C_Polarized", "C", "680uF", "+", "-"),
        make_sch_2pin_symbol("Device:C", "C", "100nF", "1", "2"),
        make_sch_2pin_symbol("Device:R", "R", "100R", "1", "2"),
        make_sch_2pin_symbol("Device:LED", "LED", "LED", "A", "K"),
        make_sch_conn_symbol("Mechanical:MountingHole", 1),
        '  )',
    ]

    # Helper to place a connector instance in schematic + wire stubs + net labels on every connected pin!
    def place_sch_conn(ref, val, lib_id, fp_name, sx, sy, n_pins, net_map):
        h = (n_pins - 1) * 2.54
        suid = uid()
        SCH_UUIDS[ref] = suid
        lines.append(f'  (symbol (lib_id "{lib_id}") (at {sx:.2f} {sy:.2f} 0) (unit 1)')
        lines.append('    (in_bom yes) (on_board yes) (dnp no)')
        lines.append(f'    (uuid "{suid}")')
        lines.append(f'    (property "Reference" "{ref}" (at {sx:.2f} {sy - h/2 - 3.81:.2f} 0) (effects (font (size 1.27 1.27))))')
        lines.append(f'    (property "Value" "{val}" (at {sx:.2f} {sy + h/2 + 3.81:.2f} 0) (effects (font (size 1.27 1.27))))')
        lines.append(f'    (property "Footprint" "{fp_name}" (at {sx:.2f} {sy:.2f} 0) (effects (font (size 1.27 1.27)) hide))')
        lines.append(f'    (property "Datasheet" "" (at {sx:.2f} {sy:.2f} 0) (effects (font (size 1.27 1.27)) hide))')
        for i in range(n_pins):
            lines.append(f'    (pin "{i+1}" (uuid "{uid()}"))')
        lines.append('  )')
        for i in range(n_pins):
            pin_num = i + 1
            pin_lib_y = h / 2.0 - i * 2.54
            px = sx - 3.81
            py = sy - pin_lib_y
            net = net_map.get(pin_num, "")
            if net:
                wx = px - 7.62
                lines.append(f'  (wire (pts (xy {px:.2f} {py:.2f}) (xy {wx:.2f} {py:.2f})) (stroke (width 0) (type default)) (uuid "{uid()}"))')
                lines.append(f'  (label "{net}" (at {wx:.2f} {py:.2f} 0) (effects (font (size 1.27 1.27)) (justify left bottom)) (uuid "{uid()}"))')
            else:
                lines.append(f'  (no_connect (at {px:.2f} {py:.2f}) (uuid "{uid()}"))')

    def place_sch_2pin(ref, val, lib_id, fp_name, sx, sy, net1, net2):
        suid = uid()
        SCH_UUIDS[ref] = suid
        lines.append(f'  (symbol (lib_id "{lib_id}") (at {sx:.2f} {sy:.2f} 0) (unit 1)')
        lines.append('    (in_bom yes) (on_board yes) (dnp no)')
        lines.append(f'    (uuid "{suid}")')
        lines.append(f'    (property "Reference" "{ref}" (at {sx + 2.54:.2f} {sy - 1.27:.2f} 0) (effects (font (size 1.27 1.27)) (justify left)))')
        lines.append(f'    (property "Value" "{val}" (at {sx + 2.54:.2f} {sy + 1.27:.2f} 0) (effects (font (size 1.27 1.27)) (justify left)))')
        lines.append(f'    (property "Footprint" "{fp_name}" (at {sx:.2f} {sy:.2f} 0) (effects (font (size 1.27 1.27)) hide))')
        lines.append(f'    (property "Datasheet" "" (at {sx:.2f} {sy:.2f} 0) (effects (font (size 1.27 1.27)) hide))')
        lines.append(f'    (pin "1" (uuid "{uid()}"))')
        lines.append(f'    (pin "2" (uuid "{uid()}"))')
        lines.append('  )')
        # Pin 1 is at lib (0, +5.08) -> sch (sx, sy - 5.08)
        # Pin 2 is at lib (0, -5.08) -> sch (sx, sy + 5.08)
        p1y = sy - 5.08
        p2y = sy + 5.08
        lines.append(f'  (wire (pts (xy {sx:.2f} {p1y:.2f}) (xy {sx:.2f} {p1y - 5.08:.2f})) (stroke (width 0) (type default)) (uuid "{uid()}"))')
        lines.append(f'  (label "{net1}" (at {sx:.2f} {p1y - 5.08:.2f} 0) (effects (font (size 1.27 1.27)) (justify left bottom)) (uuid "{uid()}"))')
        lines.append(f'  (wire (pts (xy {sx:.2f} {p2y:.2f}) (xy {sx:.2f} {p2y + 5.08:.2f})) (stroke (width 0) (type default)) (uuid "{uid()}"))')
        lines.append(f'  (label "{net2}" (at {sx:.2f} {p2y + 5.08:.2f} 0) (effects (font (size 1.27 1.27)) (justify left bottom)) (uuid "{uid()}"))')

    # Place every single component matching FOOTPRINTS 1-to-1!
    place_sch_conn("U1_J1", "ESP32-S3-J1", "Connector_Generic:Conn_01x22", FP_MAP["U1_J1"].fp_name, 55.88, 101.60, 22, J1_NETS)
    place_sch_conn("U1_J3", "ESP32-S3-J3", "Connector_Generic:Conn_01x22", FP_MAP["U1_J3"].fp_name, 114.30, 101.60, 22, J3_NETS)

    place_sch_conn("J_MIC", "INMP441_MIC", "Connector_Generic:Conn_01x06", FP_MAP["J_MIC"].fp_name, 177.80, 63.50, 6,
                   {1: "3V3", 2: "GND", 3: "GND", 4: "I2S_MIC_WS", 5: "I2S_MIC_SCK", 6: "I2S_MIC_SD"})
    place_sch_conn("J_AMP", "MAX98357A", "Connector_Generic:Conn_01x07", FP_MAP["J_AMP"].fp_name, 177.80, 114.30, 7,
                   {1: "I2S_AMP_LRC", 2: "I2S_AMP_BCLK", 3: "I2S_AMP_DIN", 4: "", 5: "", 6: "GND", 7: "V5_MAIN"})
    place_sch_conn("J_STM", "TO_STM32_U8", "Connector_Generic:Conn_01x04", FP_MAP["J_STM"].fp_name, 177.80, 165.10, 4,
                   {1: "V5_MAIN", 2: "GND", 3: "UART_TX_TO_STM", 4: "UART_RX_FROM_STM"})

    place_sch_conn("J_V5_IN", "TPS61088_5V", "Connector_Generic:Conn_01x02", FP_MAP["J_V5_IN"].fp_name, 241.30, 50.80, 2,
                   {1: "V5_MAIN", 2: "GND"})
    place_sch_conn("J_V5_BOT", "5V_TO_BOT", "Connector_Generic:Conn_01x02", FP_MAP["J_V5_BOT"].fp_name, 241.30, 76.20, 2,
                   {1: "V5_MAIN", 2: "GND"})
    place_sch_conn("J_V5_AUX", "5V_AUX", "Connector_Generic:Conn_01x02", FP_MAP["J_V5_AUX"].fp_name, 241.30, 101.60, 2,
                   {1: "V5_MAIN", 2: "GND"})

    place_sch_2pin("D1", "1N5822", "Device:D_Schottky", FP_MAP["D1"].fp_name, 279.40, 63.50, "V5_ESP", "V5_MAIN")
    place_sch_2pin("C1", "680uF/10V", "Device:C_Polarized", FP_MAP["C1"].fp_name, 304.80, 63.50, "V5_ESP", "GND")
    place_sch_2pin("C2", "680uF/10V", "Device:C_Polarized", FP_MAP["C2"].fp_name, 330.20, 63.50, "V5_ESP", "GND")
    place_sch_2pin("C5", "680uF/10V", "Device:C_Polarized", FP_MAP["C5"].fp_name, 355.60, 63.50, "V5_MAIN", "GND")
    place_sch_2pin("C3", "100nF", "Device:C", FP_MAP["C3"].fp_name, 279.40, 114.30, "V5_ESP", "GND")
    place_sch_2pin("C4", "100nF", "Device:C", FP_MAP["C4"].fp_name, 304.80, 114.30, "3V3", "GND")
    place_sch_2pin("R1", "100R", "Device:R", FP_MAP["R1"].fp_name, 279.40, 152.40, "ESP_TX_RAW", "UART_TX_TO_STM")
    place_sch_2pin("R2", "100R", "Device:R", FP_MAP["R2"].fp_name, 304.80, 152.40, "ESP_RX_RAW", "UART_RX_FROM_STM")
    place_sch_2pin("R3", "2K", "Device:R", FP_MAP["R3"].fp_name, 330.20, 152.40, "V5_ESP", "LED_A")
    place_sch_2pin("LED1", "PWR_LED", "Device:LED", FP_MAP["LED1"].fp_name, 355.60, 152.40, "LED_A", "GND")

    for i, hname in enumerate(["H1", "H2", "H3", "H4"]):
        place_sch_conn(hname, "M2.5", "Mechanical:MountingHole", FP_MAP[hname].fp_name, 241.30 + i * 25.40, 190.50, 1, {})

    lines.append('  (sheet_instances (path "/" (page "1")))')
    lines.append(')')

    with open(os.path.join(OUT_DIR, "ai-dog-brain-hat.kicad_sch"), "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")


def write_kicad_pcb():
    lines = [
        '(kicad_pcb (version 20221018) (generator pcbnew)',
        '  (general (thickness 1.6))',
        '  (paper "A4")',
        '  (layers',
        '    (0 "F.Cu" signal)',
        '    (31 "B.Cu" signal)',
        '    (32 "B.Adhes" user "B.Adhesive")',
        '    (33 "F.Adhes" user "F.Adhesive")',
        '    (34 "B.Paste" user)',
        '    (35 "F.Paste" user)',
        '    (36 "B.SilkS" user "B.Silkscreen")',
        '    (37 "F.SilkS" user "F.Silkscreen")',
        '    (38 "B.Mask" user)',
        '    (39 "F.Mask" user)',
        '    (40 "Dwgs.User" user "User.Drawings")',
        '    (41 "Cmts.User" user "User.Comments")',
        '    (44 "Edge.Cuts" user)',
        '    (46 "B.CrtYd" user "B.Courtyard")',
        '    (47 "F.CrtYd" user "F.Courtyard")',
        '    (48 "B.Fab" user)',
        '    (49 "F.Fab" user)',
        '  )',
        '  (setup',
        '    (pad_to_mask_clearance 0.05)',
        '    (pcbplotparams (layerselection 0x00010fc_ffffffff) (plot_on_all_layers_selection 0x0000000_00000000))',
        '  )',
    ]

    for i, name in enumerate(NETS):
        lines.append(f'  (net {i} "{name}")')

    # Board outline (Edge.Cuts)
    corners = [(0, 0), (BOARD_W, 0), (BOARD_W, BOARD_H), (0, BOARD_H)]
    for i in range(4):
        x1, y1 = corners[i]
        x2, y2 = corners[(i + 1) % 4]
        lines.append(f'  (gr_line (start {x1:.2f} {y1:.2f}) (end {x2:.2f} {y2:.2f}) (stroke (width 0.15) (type solid)) (layer "Edge.Cuts") (tstamp "{uid()}"))')

    # Silkscreen board title & directional guides
    silk_texts = [
        ("AI-DOG BRAIN HAT v1.0", 34.0, 15.0, 1.4, 0.25),
        ("<-- ESP32-S3 ANT (NO COPPER)", 24.0, 19.0, 0.9, 0.15),
        ("USB -->", 60.0, 19.0, 0.9, 0.15),
        ("3V3 G G WS CK SD", 14.3, 52.3, 0.75, 0.14),
        ("LR CK DI NC NC G 5V", 32.6, 52.3, 0.75, 0.14),
        ("5V G TX RX", 48.3, 52.3, 0.75, 0.14),
        ("5V G", 57.8, 52.3, 0.75, 0.14),
        ("5V G", 63.8, 52.3, 0.75, 0.14),
        ("5V G", 69.8, 52.3, 0.75, 0.14),
    ]
    for txt, tx, ty, sz, th in silk_texts:
        lines.append(f'  (gr_text "{txt}" (at {tx:.2f} {ty:.2f}) (layer "F.SilkS") (tstamp "{uid()}") (effects (font (size {sz:.2f} {sz:.2f}) (thickness {th:.2f}))))')

    # Antenna keepout dashed box on F.SilkS
    lines.append(f'  (gr_rect (start 2.0 8.5) (end 12.0 29.5) (stroke (width 0.12) (type dash)) (fill none) (layer "F.SilkS") (tstamp "{uid()}"))')

    # Footprints (with exact /<sch_uuid> path linking PCB to schematic!)
    for fp in FOOTPRINTS:
        lines.append(f'  (footprint "{fp.fp_name}" (layer "F.Cu") (tstamp "{uid()}") (at {fp.x:.3f} {fp.y:.3f} {fp.angle})')
        if fp.ref in SCH_UUIDS:
            lines.append(f'    (path "/{SCH_UUIDS[fp.ref]}")')
        lines.append(f'    (fp_text reference "{fp.ref}" (at {fp.ref_pos[0]:.2f} {fp.ref_pos[1]:.2f}) (layer "F.SilkS") (tstamp "{uid()}") (effects (font (size 0.9 0.9) (thickness 0.15))))')
        lines.append(f'    (fp_text value "{fp.value}" (at {fp.val_pos[0]:.2f} {fp.val_pos[1]:.2f}) (layer "F.Fab") (tstamp "{uid()}") (effects (font (size 0.8 0.8) (thickness 0.12))))')
        for (lx1, ly1), (lx2, ly2) in fp.silk_lines:
            lines.append(f'    (fp_line (start {lx1:.2f} {ly1:.2f}) (end {lx2:.2f} {ly2:.2f}) (stroke (width 0.12) (type solid)) (layer "F.SilkS") (tstamp "{uid()}"))')
        for (cx, cy), r in fp.silk_circles:
            lines.append(f'    (fp_circle (center {cx:.2f} {cy:.2f}) (end {cx + r:.2f} {cy:.2f}) (stroke (width 0.12) (type solid)) (fill none) (layer "F.SilkS") (tstamp "{uid()}"))')
        for p in fp.pads:
            nid = NET_ID[p.net_name] if p.net_name else 0
            net_str = f'(net {nid} "{p.net_name}")' if p.net_name else ''
            drill_str = f'(drill {p.drill:.2f})' if p.drill > 0 else ''
            rr_str = '(roundrect_rratio 0.25)' if p.shape == "roundrect" else ''
            lines.append(f'    (pad "{p.num}" {p.ptype} {p.shape} (at {p.x:.3f} {p.y:.3f}) (size {p.sx:.2f} {p.sy:.2f}) {drill_str} (layers {p.layers}) {rr_str} {net_str} (tstamp "{uid()}"))')
        lines.append('  )')

    # Copper tracks
    for x1, y1, x2, y2, w, lay, net in SEGMENTS:
        lines.append(f'  (segment (start {x1:.3f} {y1:.3f}) (end {x2:.3f} {y2:.3f}) (width {w:.2f}) (layer "{lay}") (net {NET_ID[net]}) (tstamp "{uid()}"))')

    # Vias
    for vx, vy, vs, vd, net in VIAS:
        lines.append(f'  (via (at {vx:.3f} {vy:.3f}) (size {vs:.2f}) (drill {vd:.2f}) (layers "F.Cu" "B.Cu") (net {NET_ID[net]}) (tstamp "{uid()}"))')

    # Bottom GND copper pour zone (x >= 13.0 to keep antenna zone completely copper-free!)
    lines.extend([
        f'  (zone (net {NET_ID["GND"]}) (net_name "GND") (layer "B.Cu") (tstamp "{uid()}") (hatch edge 0.5)',
        '    (connect_pads (clearance 0.3))',
        '    (min_thickness 0.25)',
        '    (fill yes (thermal_gap 0.3) (thermal_bridge_width 0.4))',
        '    (polygon (pts (xy 13.0 1.0) (xy 77.0 1.0) (xy 77.0 53.0) (xy 13.0 53.0)))',
        '  )',
        ')',
    ])

    with open(os.path.join(OUT_DIR, "ai-dog-brain-hat.kicad_pcb"), "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")


def write_bom():
    rows = [
        ("位号", "规格与型号", "数量", "采购来源", "备注"),
        ("U1_J1, U1_J3", "2.54mm 1x22P 单排母座 (可用 2x1x20P+2P 或 40P 裁切)", "2", "立创商城", "插接 ESP32-S3-DevKitC-1 N16R8"),
        ("J_MIC", "2.54mm 1x6P 单排母座/排针", "1", "立创商城", "接 INMP441 麦克风"),
        ("J_AMP", "2.54mm 1x7P 单排母座", "1", "立创商城", "直插 MAX98357A 功放"),
        ("J_STM", "2.54mm 1x4P 单排针 (或 XH2.54-4P)", "1", "立创商城", "连底板 v1.2.1 的 U8 串口 (PA9/PA10)"),
        ("J_V5_BOT, J_V5_IN, J_V5_AUX", "2.54mm 1x2P 粗排针/焊盘 (1.2mm 孔)", "3", "立创商城", "直接焊 22AWG 粗线接 TPS61088 输出、底板 U6 5V 及备用 5V"),
        ("D1", "肖特基二极管 1N5822 (DO-201AD 直插 3A 40V)", "1", "立创商城", "防舵机拉低电压导致 ESP32 重启"),
        ("C1, C2, C5", "铝电解电容 680uF 10V/16V (直插 8x12mm 脚距3.5mm)", "3", "立创商城", "C1/C2 给 ESP32 储能，C5 给主 5V 滤波"),
        ("C3, C4", "贴片电容 100nF (0.1uF) 0805", "2", "立创商城", "电源去耦"),
        ("R1, R2", "贴片电阻 100R 0805", "2", "立创商城", "UART 串口限流保护"),
        ("R3", "贴片电阻 2K 0805", "1", "立创商城", "电源 LED 限流"),
        ("LED1", "贴片发光二极管 0805", "1", "立创商城", "V5_ESP 电源指示灯"),
    ]
    with open(BOM_PATH, "w", encoding="utf-8-sig") as f:
        for r in rows:
            f.write(",".join(f'"{c}"' for c in r) + "\n")


def render_preview():
    from PIL import Image, ImageDraw
    SCALE = 14  # pixels per mm -> 1092 x 756 px
    PAD = 30
    W = int(BOARD_W * SCALE) + PAD * 2
    H = int(BOARD_H * SCALE) + PAD * 2
    img = Image.new("RGB", (W, H), (22, 26, 30))
    draw = ImageDraw.Draw(img)

    def px(x, y):
        return (int(round(PAD + x * SCALE)), int(round(PAD + y * SCALE)))

    # Board substrate (dark green)
    draw.rectangle([px(0, 0), px(BOARD_W, BOARD_H)], fill=(15, 58, 38), outline=(235, 200, 50), width=2)
    # B.Cu GND zone tint (x >= 13)
    draw.rectangle([px(13.0, 1.0), px(77.0, 53.0)], fill=(18, 66, 52))
    # Antenna keepout box
    draw.rectangle([px(2.0, 8.5), px(12.0, 29.5)], outline=(240, 220, 80), width=1)

    # B.Cu traces (blue)
    for x1, y1, x2, y2, w, lay, net in SEGMENTS:
        if lay == "B.Cu":
            draw.line([px(x1, y1), px(x2, y2)], fill=(70, 150, 255), width=max(2, int(round(w * SCALE))))

    # F.Cu traces (red)
    for x1, y1, x2, y2, w, lay, net in SEGMENTS:
        if lay == "F.Cu":
            draw.line([px(x1, y1), px(x2, y2)], fill=(235, 75, 75), width=max(2, int(round(w * SCALE))))

    # Silkscreen outlines & circles
    for fp in FOOTPRINTS:
        for (lx1, ly1), (lx2, ly2) in fp.silk_lines:
            draw.line([px(fp.x + lx1, fp.y + ly1), px(fp.x + lx2, fp.y + ly2)], fill=(235, 235, 235), width=1)
        for (cx, cy), r in fp.silk_circles:
            c1 = px(fp.x + cx - r, fp.y + cy - r)
            c2 = px(fp.x + cx + r, fp.y + cy + r)
            draw.ellipse([c1, c2], outline=(235, 235, 235), width=1)

    # Pads
    for fp in FOOTPRINTS:
        for p in fp.pads:
            rx, ry = p.sx * SCALE / 2.0, p.sy * SCALE / 2.0
            cx, cy = px(p.ax, p.ay)
            if p.ptype == "np_thru_hole":
                draw.ellipse([cx - rx, cy - ry, cx + rx, cy + ry], fill=(22, 26, 30), outline=(220, 220, 220), width=2)
                continue
            col = (230, 190, 80) if p.ptype == "thru_hole" else (240, 130, 90)
            if p.shape in ("rect", "roundrect"):
                draw.rectangle([cx - rx, cy - ry, cx + rx, cy + ry], fill=col)
            else:
                draw.ellipse([cx - rx, cy - ry, cx + rx, cy + ry], fill=col)
            if p.drill > 0:
                dr = p.drill * SCALE / 2.0
                draw.ellipse([cx - dr, cy - dr, cx + dr, cy + dr], fill=(22, 26, 30))

    # Vias
    for vx, vy, vs, vd, net in VIAS:
        cx, cy = px(vx, vy)
        vr, dr = vs * SCALE / 2.0, vd * SCALE / 2.0
        draw.ellipse([cx - vr, cy - vr, cx + vr, cy + vr], fill=(210, 210, 210))
        draw.ellipse([cx - dr, cy - dr, cx + dr, cy + dr], fill=(22, 26, 30))

    # Reference labels
    for fp in FOOTPRINTS:
        lx, ly = px(fp.x + fp.ref_pos[0], fp.y + fp.ref_pos[1])
        draw.text((lx - 12, ly - 5), fp.ref, fill=(255, 255, 255))

    draw.text((PAD + 10, 6), "AI-DOG BRAIN HAT v1.0 (78x54mm, 2-Layer) | RED=F.Cu  BLUE=B.Cu  YELLOW=PADS", fill=(230, 230, 230))
    img.save(PNG_PATH)


def check_sexp_balance(path):
    with open(path, "r", encoding="utf-8") as f:
        s = f.read()
    depth = 0
    in_str = False
    esc = False
    for ch in s:
        if esc:
            esc = False
            continue
        if ch == "\\":
            esc = True
            continue
        if ch == '"':
            in_str = not in_str
            continue
        if not in_str:
            if ch == "(":
                depth += 1
            elif ch == ")":
                depth -= 1
                if depth < 0:
                    return False, depth
    return depth == 0 and not in_str, depth


def package_zip():
    with zipfile.ZipFile(ZIP_PATH, "w", zipfile.ZIP_DEFLATED) as zf:
        for fn in ["ai-dog-brain-hat.kicad_pro", "ai-dog-brain-hat.kicad_sch", "ai-dog-brain-hat.kicad_pcb"]:
            full = os.path.join(OUT_DIR, fn)
            zf.write(full, arcname=os.path.join("ai-dog-brain-hat", fn))


if __name__ == "__main__":
    drc_errors = run_drc()
    print(f"DRC Errors: {len(drc_errors)}")
    for e in drc_errors:
        print("  [ERROR]", e)

    write_kicad_pro()
    write_kicad_sch()
    write_kicad_pcb()
    write_bom()
    package_zip()

    for fn in ["ai-dog-brain-hat.kicad_sch", "ai-dog-brain-hat.kicad_pcb"]:
        ok, d = check_sexp_balance(os.path.join(OUT_DIR, fn))
        print(f"S-Expr check {fn}: ok={ok}, depth={d}")

    try:
        render_preview()
        print(f"Preview saved: {PNG_PATH}")
    except Exception as ex:
        print(f"Preview skipped: {ex}")
