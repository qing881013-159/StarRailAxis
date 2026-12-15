"""页面间共享的应用状态。"""

from __future__ import annotations

from dataclasses import dataclass

from .settings import AppSettings
from .store import UserTaskStore


@dataclass
class AppContext:
    settings: AppSettings
    store: UserTaskStore
    # 供页面之间传递“本次打开编辑器要选中的任务”
    pending_task_id: str | None = None
    pending_new_task: bool = False
    task_running: bool = False

    def save_settings(self) -> None:
        self.settings.save()

    def save_data(self, data) -> None:
        self.store.save(data)
