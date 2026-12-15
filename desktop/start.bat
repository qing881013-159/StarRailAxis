@echo off
chcp 65001 >nul
cd /d "%~dp0"
setlocal

where py >nul 2>nul
if errorlevel 1 goto try_python
set "PY=py -3"
goto check_venv

:try_python
where python >nul 2>nul
if errorlevel 1 (
    echo [错误] 未找到 Python。请安装 64 位 Python 3.10 或更高版本，安装时勾选 "Add Python to PATH"。
    pause
    exit /b 1
)
set "PY=python"

:check_venv
if not exist ".venv\Scripts\python.exe" (
    echo 正在创建虚拟环境...
    %PY% -m venv .venv
    if errorlevel 1 (
        echo [错误] 创建虚拟环境失败。
        pause
        exit /b 1
    )
    echo 正在安装依赖，首次安装需要几分钟，请保持网络通畅...
    ".venv\Scripts\python.exe" -m pip install --upgrade pip
    ".venv\Scripts\python.exe" -m pip install -r requirements.txt
    if errorlevel 1 (
        echo [错误] 依赖安装失败。请检查网络后重试。
        pause
        exit /b 1
    )
)

echo 正在启动 StarRailAxis...
".venv\Scripts\python.exe" run.py
if errorlevel 1 (
    echo.
    echo 程序异常退出，请查看上面的报错信息。
    pause
)
