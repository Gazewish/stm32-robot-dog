<#
.SYNOPSIS
    一键将 ai-dog-s3 自定义开发板代码集成到 78/xiaozhi-esp32 源码仓库中。

.PARAMETER XiaozhiRepoPath
    你本地克隆的 xiaozhi-esp32 仓库根目录路径，例如：D:\Antigravity\xiaozhi-esp32

.EXAMPLE
    .\install_to_xiaozhi.ps1 -XiaozhiRepoPath D:\Antigravity\xiaozhi-esp32
#>
param(
    [Parameter(Mandatory = $true)]
    [string]$XiaozhiRepoPath
)

$ErrorActionPreference = "Stop"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$SourceBoardDir = Join-Path $ScriptDir "ai-dog-s3"
$TargetBoardDir = Join-Path $XiaozhiRepoPath "main\boards\ai-dog-s3"
$KconfigPath = Join-Path $XiaozhiRepoPath "main\Kconfig.projbuild"
$CMakePath = Join-Path $XiaozhiRepoPath "main\CMakeLists.txt"

if (-not (Test-Path $KconfigPath) -or -not (Test-Path $CMakePath)) {
    throw "未在 '$XiaozhiRepoPath' 找到 xiaozhi-esp32 的 main\Kconfig.projbuild 或 main\CMakeLists.txt，请确认路径正确。"
}

Write-Host "[1/3] 复制开发板目录到 $TargetBoardDir ..." -ForegroundColor Cyan
New-Item -ItemType Directory -Path $TargetBoardDir -Force | Out-Null
Copy-Item -Path (Join-Path $SourceBoardDir "*") -Destination $TargetBoardDir -Recurse -Force

Write-Host "[2/3] 注册 BOARD_TYPE_AI_DOG_S3 到 main/Kconfig.projbuild ..." -ForegroundColor Cyan
$KconfigContent = Get-Content -Path $KconfigPath -Raw -Encoding UTF8
if ($KconfigContent -notmatch "BOARD_TYPE_AI_DOG_S3") {
    Copy-Item $KconfigPath "$KconfigPath.bak" -Force
    $KconfigEntry = @"
    config BOARD_TYPE_AI_DOG_S3
        bool "AI Robot Dog S3 (AI_Dog_Brain_Hat_v1 + STM32 v1.2.1)"
        depends on IDF_TARGET_ESP32S3

"@
    # 插入到第一个 config BOARD_TYPE_BREAD_COMPACT_WIFI 之前
    if ($KconfigContent -match "(\s*config BOARD_TYPE_BREAD_COMPACT_WIFI\b)") {
        $KconfigContent = $KconfigContent -replace "(\s*config BOARD_TYPE_BREAD_COMPACT_WIFI\b)", "`r`n$KconfigEntry`$1"
        [System.IO.File]::WriteAllText($KconfigPath, $KconfigContent, (New-Object System.Text.UTF8Encoding $false))
        Write-Host "    已自动插入 Kconfig 选项（原文件已备份为 Kconfig.projbuild.bak）。" -ForegroundColor Green
    } else {
        Write-Warning "未自动定位到 BOARD_TYPE_BREAD_COMPACT_WIFI，请按 README.md 手动在 main/Kconfig.projbuild 中添加 BOARD_TYPE_AI_DOG_S3。"
    }
} else {
    Write-Host "    Kconfig.projbuild 中已存在 BOARD_TYPE_AI_DOG_S3，跳过。" -ForegroundColor Yellow
}

Write-Host "[3/3] 注册 ai-dog-s3 到 main/CMakeLists.txt ..." -ForegroundColor Cyan
$CMakeContent = Get-Content -Path $CMakePath -Raw -Encoding UTF8
if ($CMakeContent -notmatch "CONFIG_BOARD_TYPE_AI_DOG_S3") {
    Copy-Item $CMakePath "$CMakePath.bak" -Force
    $CMakeEntry = @"
elseif(CONFIG_BOARD_TYPE_AI_DOG_S3)
    set(BOARD_DIR "ai-dog-s3")
"@
    if ($CMakeContent -match "(elseif\(CONFIG_BOARD_TYPE_BREAD_COMPACT_ML307\))") {
        $CMakeContent = $CMakeContent -replace "(elseif\(CONFIG_BOARD_TYPE_BREAD_COMPACT_ML307\))", "$CMakeEntry`r`n`$1"
        [System.IO.File]::WriteAllText($CMakePath, $CMakeContent, (New-Object System.Text.UTF8Encoding $false))
        Write-Host "    已自动插入 CMakeLists.txt 映射（原文件已备份为 CMakeLists.txt.bak）。" -ForegroundColor Green
    } else {
        Write-Warning "未自动定位到 CONFIG_BOARD_TYPE_BREAD_COMPACT_ML307，请手动在 main/CMakeLists.txt 中添加 BOARD_DIR `"ai-dog-s3`"。"
    }
} else {
    Write-Host "    CMakeLists.txt 中已存在 CONFIG_BOARD_TYPE_AI_DOG_S3，跳过。" -ForegroundColor Yellow
}

$CMakeContent = Get-Content -Path $CMakePath -Raw -Encoding UTF8
if ($CMakeContent -notmatch "esp_http_server esp_http_client json") {
    $CMakeContent = $CMakeContent -replace "(if\(IDF_TARGET STREQUAL `"esp32s3`"\)\r?\n\s*list\(APPEND MAIN_PRIV_REQUIRES_EXTRA esp_driver_usb_serial_jtag\)\r?\nendif\(\))", "`$1`r`nif(CONFIG_BOARD_TYPE_AI_DOG_S3)`r`n    list(APPEND MAIN_PRIV_REQUIRES_EXTRA esp_http_server esp_http_client json)`r`nendif()"
    [System.IO.File]::WriteAllText($CMakePath, $CMakeContent, (New-Object System.Text.UTF8Encoding $false))
    Write-Host "    已自动向 CMakeLists.txt 注入 esp_http_server、esp_http_client 与 json 依赖。" -ForegroundColor Green
}

Write-Host "`n集成完成！接下来在 ESP-IDF 终端中执行：" -ForegroundColor Green
Write-Host "  cd $XiaozhiRepoPath"
Write-Host "  idf.py set-target esp32s3"
Write-Host "  idf.py menuconfig   # Xiaozhi Assistant -> Board Type -> 选择 AI Robot Dog S3"
Write-Host "  idf.py build flash monitor"
