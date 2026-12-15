"""用户任务存储与资源打包。"""

from __future__ import annotations

import json
import os
import shutil
import uuid
from pathlib import Path

from . import paths
from .models import UserTask, UserTaskData, UserTemplate, now_ms
from .pipeline import build as build_pipeline


class UserTaskStore:
    def __init__(self, root: Path | None = None) -> None:
        self.root = Path(root) if root is not None else paths.user_task_root()
        self.templates_dir = self.root / "templates"
        self.resources_dir = self.root / "resources"
        self.data_file = self.root / "data.json"

    def load(self) -> UserTaskData:
        if not self.data_file.is_file():
            return UserTaskData()
        try:
            raw = json.loads(self.data_file.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            return UserTaskData()
        if not isinstance(raw, dict):
            return UserTaskData()
        return UserTaskData.from_dict(raw)

    def save(self, data: UserTaskData) -> None:
        self.root.mkdir(parents=True, exist_ok=True)
        temp = self.data_file.with_suffix(".json.tmp")
        temp.write_text(
            json.dumps(data.to_dict(), ensure_ascii=False, indent=2), encoding="utf-8"
        )
        os.replace(temp, self.data_file)

    def template_path(self, template: UserTemplate) -> Path:
        return self.templates_dir / template.file_name

    def add_template(
        self, name: str, png: bytes, width: int = 0, height: int = 0
    ) -> UserTemplate:
        """写入一张模板图并登记到 data.json。"""
        self.templates_dir.mkdir(parents=True, exist_ok=True)
        file_name = f"{uuid.uuid4()}.png"
        (self.templates_dir / file_name).write_bytes(png)
        template = UserTemplate(
            name=name.strip() or "模板",
            file_name=file_name,
            created_at=now_ms(),
            width=max(0, int(width)),
            height=max(0, int(height)),
        )
        data = self.load()
        data.templates.append(template)
        self.save(data)
        return template

    def materialize_resource(
        self,
        task: UserTask,
        data: UserTaskData | None = None,
        resolution: tuple[int, int] = (1280, 720),
    ) -> Path:
        """生成 MaaFramework 可直接加载的 resource 目录并返回其路径。

        目录结构：
            pipeline/task.json   由步骤生成的节点
            image/<fileName>     用到的模板截图
        """
        data = data or self.load()
        resource_dir = self.resources_dir / task.id
        if resource_dir.exists():
            shutil.rmtree(resource_dir)
        pipeline_dir = resource_dir / "pipeline"
        image_dir = resource_dir / "image"
        pipeline_dir.mkdir(parents=True, exist_ok=True)
        image_dir.mkdir(parents=True, exist_ok=True)

        used_ids = [step.template_id for step in task.steps if step.template_id]
        for template_id in dict.fromkeys(used_ids):
            template = data.template_by_id(template_id)
            if template is None:
                raise FileNotFoundError(f"模板不存在：{template_id}")
            source = self.template_path(template)
            if not source.is_file():
                raise FileNotFoundError(f"模板文件缺失：{source.name}")
            shutil.copyfile(source, image_dir / template.file_name)

        pipeline = build_pipeline(task, data, resolution)
        (pipeline_dir / "task.json").write_text(
            json.dumps(pipeline, ensure_ascii=False, indent=2), encoding="utf-8"
        )
        return resource_dir

    def cleanup_resources(self) -> None:
        if self.resources_dir.is_dir():
            shutil.rmtree(self.resources_dir, ignore_errors=True)
