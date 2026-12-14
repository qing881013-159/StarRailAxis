# 任务编辑器

任务编辑器由“编辑”标签页承载，核心数据在 `app/.../editor/` 和 `app/.../ui/editor/`。

## 流程

1. 在编辑页点击“启动虚拟屏”。
2. 目标应用以 `StartApp` 启动在虚拟屏上，可触摸预览。
3. 点击“截图选区”，当前虚拟屏画面保存为 PNG。
4. 在截图上拖拽矩形选区，填写模板名称并保存。
5. 选区作为 `CLICK_TEMPLATE` 步骤追加到当前任务。
6. 可添加 `WAIT` 步骤，保存后点击“运行任务”。
7. 任务也可以从“自动任务”页的“我的任务”运行。

## 生成资源

运行或保存时，用户任务会生成：

```
user_task/
  templates/<uuid>.png
  resources/<task-id>/
    pipeline/task.json
    image/<uuid>.png
```

pipeline 以 `Start` 节点启动目标应用，之后按步骤串联：

- 模板步骤：`recognition: TemplateMatch`、`action: Click`
- 等待步骤：`recognition: DirectHit`、`action: DoNothing`、`post_delay`

`UserTaskRunPlan` 把该资源目录包装成 `RunPlan`，通过 `RunnerPort` 交给 MaaFramework 执行。
