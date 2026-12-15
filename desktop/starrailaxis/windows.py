"""Windows 窗口与进程工具（ctypes，无额外依赖）。

非 Windows 平台下这些函数返回空结果，方便在开发机上做逻辑测试。
"""

from __future__ import annotations

import subprocess
import sys
import webbrowser
from dataclasses import dataclass
from pathlib import Path

IS_WINDOWS = sys.platform == "win32"

# 崩坏：星穹铁道 PC 客户端进程名（官服 / 国际服 / B 服一致）
GAME_EXE_NAMES = ("starrail.exe",)

_apis = None


@dataclass(frozen=True)
class WindowInfo:
    hwnd: int
    title: str
    pid: int
    exe: str
    class_name: str = ""

    @property
    def exe_name(self) -> str:
        return Path(self.exe).name if self.exe else ""

    @property
    def exe_base(self) -> str:
        return self.exe_name.lower()

    def describe(self) -> str:
        exe = self.exe_name or "未知进程"
        return f"{self.title or '(无标题)'} · {exe} · PID {self.pid}"


class _WinApis:
    def __init__(self) -> None:
        import ctypes
        from ctypes import wintypes

        self.ctypes = ctypes
        self.wintypes = wintypes
        user32 = ctypes.WinDLL("user32", use_last_error=True)
        kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
        self.user32 = user32
        self.kernel32 = kernel32

        self.enum_proc = ctypes.WINFUNCTYPE(
            wintypes.BOOL, wintypes.HWND, wintypes.LPARAM
        )

        user32.EnumWindows.argtypes = [self.enum_proc, wintypes.LPARAM]
        user32.EnumWindows.restype = wintypes.BOOL
        user32.IsWindowVisible.argtypes = [wintypes.HWND]
        user32.IsWindowVisible.restype = wintypes.BOOL
        user32.IsWindow.argtypes = [wintypes.HWND]
        user32.IsWindow.restype = wintypes.BOOL
        user32.IsIconic.argtypes = [wintypes.HWND]
        user32.IsIconic.restype = wintypes.BOOL
        user32.GetWindowTextLengthW.argtypes = [wintypes.HWND]
        user32.GetWindowTextLengthW.restype = ctypes.c_int
        user32.GetWindowTextW.argtypes = [wintypes.HWND, wintypes.LPWSTR, ctypes.c_int]
        user32.GetWindowTextW.restype = ctypes.c_int
        user32.GetClassNameW.argtypes = [wintypes.HWND, wintypes.LPWSTR, ctypes.c_int]
        user32.GetClassNameW.restype = ctypes.c_int
        user32.GetWindowThreadProcessId.argtypes = [
            wintypes.HWND,
            ctypes.POINTER(wintypes.DWORD),
        ]
        user32.GetWindowThreadProcessId.restype = wintypes.DWORD
        user32.GetForegroundWindow.argtypes = []
        user32.GetForegroundWindow.restype = wintypes.HWND
        user32.ShowWindow.argtypes = [wintypes.HWND, ctypes.c_int]
        user32.ShowWindow.restype = wintypes.BOOL
        user32.SetForegroundWindow.argtypes = [wintypes.HWND]
        user32.SetForegroundWindow.restype = wintypes.BOOL
        user32.BringWindowToTop.argtypes = [wintypes.HWND]
        user32.BringWindowToTop.restype = wintypes.BOOL
        user32.AttachThreadInput.argtypes = [
            wintypes.DWORD,
            wintypes.DWORD,
            wintypes.BOOL,
        ]
        user32.AttachThreadInput.restype = wintypes.BOOL
        user32.keybd_event.argtypes = [
            wintypes.BYTE,
            wintypes.BYTE,
            wintypes.DWORD,
            ctypes.c_void_p,
        ]
        user32.keybd_event.restype = None

        kernel32.OpenProcess.argtypes = [wintypes.DWORD, wintypes.BOOL, wintypes.DWORD]
        kernel32.OpenProcess.restype = wintypes.HANDLE
        kernel32.CloseHandle.argtypes = [wintypes.HANDLE]
        kernel32.CloseHandle.restype = wintypes.BOOL
        kernel32.QueryFullProcessImageNameW.argtypes = [
            wintypes.HANDLE,
            wintypes.DWORD,
            wintypes.LPWSTR,
            ctypes.POINTER(wintypes.DWORD),
        ]
        kernel32.QueryFullProcessImageNameW.restype = wintypes.BOOL
        kernel32.GetCurrentThreadId.argtypes = []
        kernel32.GetCurrentThreadId.restype = wintypes.DWORD


def _api() -> _WinApis:
    global _apis
    if not IS_WINDOWS:
        raise OSError("窗口操作仅支持 Windows")
    if _apis is None:
        _apis = _WinApis()
    return _apis


def _process_path(pid: int) -> str:
    api = _api()
    ctypes = api.ctypes
    wintypes = api.wintypes
    PROCESS_QUERY_LIMITED_INFORMATION = 0x1000
    handle = api.kernel32.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, False, pid)
    if not handle:
        return ""
    try:
        size = wintypes.DWORD(32768)
        buffer = ctypes.create_unicode_buffer(size.value)
        if api.kernel32.QueryFullProcessImageNameW(
            handle, 0, buffer, ctypes.byref(size)
        ):
            return buffer.value
        return ""
    finally:
        api.kernel32.CloseHandle(handle)


def _window_info(hwnd: int) -> WindowInfo | None:
    api = _api()
    if not api.user32.IsWindow(hwnd):
        return None
    length = api.user32.GetWindowTextLengthW(hwnd)
    title_buffer = api.ctypes.create_unicode_buffer(max(length + 1, 1))
    api.user32.GetWindowTextW(hwnd, title_buffer, len(title_buffer))
    class_buffer = api.ctypes.create_unicode_buffer(256)
    api.user32.GetClassNameW(hwnd, class_buffer, len(class_buffer))
    pid = api.wintypes.DWORD()
    api.user32.GetWindowThreadProcessId(hwnd, api.ctypes.byref(pid))
    return WindowInfo(
        hwnd=int(hwnd),
        title=title_buffer.value,
        pid=int(pid.value),
        exe=_process_path(int(pid.value)),
        class_name=class_buffer.value,
    )


def list_windows() -> list[WindowInfo]:
    """列出所有有标题的可见顶层窗口。"""
    if not IS_WINDOWS:
        return []
    api = _api()
    result: list[WindowInfo] = []

    def callback(hwnd, _lparam):
        try:
            if not api.user32.IsWindowVisible(hwnd):
                return True
            length = api.user32.GetWindowTextLengthW(hwnd)
            if length <= 0:
                return True
            info = _window_info(int(hwnd))
            if info and info.title:
                result.append(info)
        except Exception:
            pass
        return True

    api.user32.EnumWindows(api.enum_proc(callback), 0)
    return result


def window_info(hwnd: int) -> WindowInfo | None:
    if not IS_WINDOWS:
        return None
    return _window_info(hwnd)


def _looks_like_game(info: WindowInfo) -> bool:
    if info.exe_base in GAME_EXE_NAMES:
        return True
    title = info.title.lower()
    return "星穹铁道" in info.title or "star rail" in title


def list_game_windows(keyword: str = "") -> list[WindowInfo]:
    """匹配游戏窗口。

    keyword 为空时按 StarRail.exe 进程名或窗口标题自动识别；
    填了 keyword 则按标题或进程路径做不区分大小写的包含匹配。
    """
    windows = list_windows()
    if keyword:
        key = keyword.lower()
        return [
            item
            for item in windows
            if key in item.title.lower() or key in item.exe.lower()
        ]
    return [item for item in windows if _looks_like_game(item)]


def find_game_window(keyword: str = "") -> WindowInfo | None:
    windows = list_game_windows(keyword)
    if not windows:
        return None
    # 优先真正的游戏进程，其次标题匹配项
    windows.sort(
        key=lambda item: (
            item.exe_base not in GAME_EXE_NAMES,
            item.title != "崩坏：星穹铁道",
        )
    )
    return windows[0]


def bring_to_front(hwnd: int) -> bool:
    """把目标窗口还原并置于前台。"""
    if not IS_WINDOWS:
        return False
    api = _api()
    try:
        if api.user32.IsIconic(hwnd):
            api.user32.ShowWindow(hwnd, 9)  # SW_RESTORE
        if api.user32.GetForegroundWindow() == hwnd:
            return True

        foreground = api.user32.GetForegroundWindow()
        current = api.kernel32.GetCurrentThreadId()
        target_thread = api.user32.GetWindowThreadProcessId(hwnd, None)
        foreground_thread = (
            api.user32.GetWindowThreadProcessId(foreground, None) if foreground else 0
        )
        attached: list[int] = []
        for thread_id in {target_thread, foreground_thread}:
            if thread_id and thread_id != current:
                if api.user32.AttachThreadInput(current, thread_id, True):
                    attached.append(thread_id)
        try:
            api.user32.BringWindowToTop(hwnd)
            api.user32.SetForegroundWindow(hwnd)
            if api.user32.GetForegroundWindow() != hwnd:
                # 很多系统要求在按下 Alt 后才允许切换前台
                VK_MENU = 0x12
                KEYEVENTF_KEYUP = 0x0002
                api.user32.keybd_event(VK_MENU, 0, 0, 0)
                api.user32.keybd_event(VK_MENU, 0, KEYEVENTF_KEYUP, 0)
                api.user32.SetForegroundWindow(hwnd)
        finally:
            for thread_id in attached:
                api.user32.AttachThreadInput(current, thread_id, False)
        return api.user32.GetForegroundWindow() == hwnd
    except Exception:
        return False


def launch_exe(path: str | Path) -> subprocess.Popen:
    exe = Path(path)
    if not exe.is_file():
        raise FileNotFoundError(f"找不到游戏程序：{exe}")
    return subprocess.Popen([str(exe)], cwd=str(exe.parent))


def detect_running_game_exe() -> str:
    window = find_game_window()
    return window.exe if window else ""


def open_url(url: str) -> bool:
    try:
        return bool(webbrowser.open(url))
    except Exception:
        return False
