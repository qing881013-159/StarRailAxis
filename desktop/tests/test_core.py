import json
from pathlib import Path

import pytest

from starrailaxis.models import (
    STEP_CLICK_TEMPLATE,
    STEP_SWIPE,
    STEP_WAIT,
    UserStep,
    UserTask,
    UserTaskData,
)
from starrailaxis.pipeline import PipelineError, build, describe_step
from starrailaxis.settings import AppSettings
from starrailaxis.store import UserTaskStore


def test_android_data_json_roundtrip(tmp_path: Path):
    android = {
        "tasks": [
            {
                "id": "t1",
                "name": "每日",
                "packageName": "com.miHoYo.hkrpg",
                "steps": [
                    {
                        "id": "s1",
                        "type": "CLICK_TEMPLATE",
                        "templateId": "x1",
                        "threshold": 0.75,
                    },
                    {"id": "s2", "type": "WAIT", "waitMs": 1500},
                    {
                        "id": "s3",
                        "type": "SWIPE",
                        "fromX": 0.1,
                        "fromY": 0.2,
                        "toX": 0.8,
                        "toY": 0.9,
                        "durationMs": 500,
                    },
                ],
                "createdAt": 123,
            }
        ],
        "templates": [
            {"id": "x1", "name": "开始", "fileName": "a.png", "createdAt": 99}
        ],
    }
    data = UserTaskData.from_dict(android)
    assert data.tasks[0].name == "每日"
    assert data.tasks[0].server == "star_rail"
    assert data.tasks[0].steps[1].wait_ms == 1500
    assert data.tasks[0].steps[2].duration_ms == 500
    assert data.templates[0].width == 0

    output = data.to_dict()
    assert output["tasks"][0]["steps"][0]["templateId"] == "x1"
    assert output["tasks"][0]["packageName"] == "com.miHoYo.hkrpg"
    assert "server" in output["tasks"][0]


def test_store_and_pipeline(tmp_path: Path):
    store = UserTaskStore(tmp_path)
    template = store.add_template("开始", b"fake-png", width=100, height=50)
    assert (tmp_path / "templates" / template.file_name).read_bytes() == b"fake-png"

    task = UserTask(
        name="测试",
        steps=[
            UserStep(
                id="s1",
                type=STEP_CLICK_TEMPLATE,
                template_id=template.id,
                threshold=0.9,
            ),
            UserStep(id="s2", type=STEP_WAIT, wait_ms=800),
            UserStep(
                id="s3",
                type=STEP_SWIPE,
                from_x=0.5,
                from_y=0.5,
                to_x=0.25,
                to_y=0.75,
                duration_ms=400,
            ),
        ],
    )
    data = UserTaskData(tasks=[task], templates=[template])
    store.save(data)
    assert store.load().tasks[0].steps[0].template_id == template.id

    resource = store.materialize_resource(task, data, (1280, 720))
    pipeline = json.loads(
        (resource / "pipeline" / "task.json").read_text(encoding="utf-8")
    )
    assert list(pipeline) == ["Start", "Step_0", "Step_1", "Step_2"]
    assert pipeline["Start"]["next"] == ["Step_0"]
    assert pipeline["Start"]["action"] == "DoNothing"
    assert pipeline["Step_0"]["recognition"] == "TemplateMatch"
    assert pipeline["Step_0"]["template"] == template.file_name
    assert pipeline["Step_0"]["threshold"] == 0.9
    assert pipeline["Step_0"]["action"] == "Click"
    assert pipeline["Step_1"]["post_delay"] == 800
    assert pipeline["Step_2"]["begin"] == [640, 360]
    assert pipeline["Step_2"]["end"] == [320, 540]
    assert (resource / "image" / template.file_name).is_file()


def test_pipeline_missing_template(tmp_path: Path):
    task = UserTask(steps=[UserStep(type=STEP_CLICK_TEMPLATE, template_id="missing")])
    with pytest.raises(PipelineError):
        build(task, UserTaskData())


def test_pipeline_empty_task():
    pipeline = build(UserTask(), UserTaskData())
    assert pipeline["Start"]["next"] == []


def test_describe_step():
    data = UserTaskData()
    assert describe_step(UserStep(type=STEP_WAIT, wait_ms=1000), data) == "等待 1000 ms"
    assert "滑动" in describe_step(UserStep(type=STEP_SWIPE), data)
    assert "模板丢失" in describe_step(
        UserStep(type=STEP_CLICK_TEMPLATE, template_id="x"), data
    )


def test_settings_roundtrip(tmp_path: Path):
    path = tmp_path / "settings.json"
    settings = AppSettings(
        target="global", game_paths={"global": "D:/StarRail.exe"}, auto_launch=False
    )
    settings.save(path)
    loaded = AppSettings.load(path)
    assert loaded.target == "global"
    assert loaded.game_paths == {"global": "D:/StarRail.exe"}
    assert loaded.auto_launch is False
    assert loaded.launch_timeout == 30


def test_android_cloud_task_infers_target():
    data = UserTaskData.from_dict(
        {
            "tasks": [
                {
                    "id": "t",
                    "name": "云任务",
                    "packageName": "com.miHoYo.cloudgames.hkrpg",
                    "steps": [],
                }
            ],
            "templates": [],
        }
    )
    assert data.tasks[0].server == "cloud_star_rail"
