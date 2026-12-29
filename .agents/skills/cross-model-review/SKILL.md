---
name: cross-model-review
description: >-
  Mandatory cross-model code review workflow between codex (gpt-6.3-astra)
  and antigravity_2 (gemini-4-neon) in T3 Code. Activate automatically in the
  main conversation after non-trivial code changes (before commit or final
  handoff) so the peer model reviews the diff with medium effort, and the
  author critically evaluates findings and applies valid fixes. Skip when
  running as a review subagent, for pure doc/comment edits, or when the user
  explicitly skips review.
---

# 跨模型交叉审阅（Cross-Model Review）

本工作流用于在 T3 Code 中自动协同用户的两个收藏模型进行双向交叉审阅：由执笔方（Role A）完成代码修改与本地自检后，委派对方模型（Role B）以只读身份审阅，再由 Role A 结合真实代码独立判断、采纳合理意见并修正。

## 1. 双向模型映射（审阅推理强度统一为 `medium`）

| 当前执笔方（Role A） | 审阅方（Role B） | `delegate_task.target` |
| :--- | :--- | :--- |
| `codex` / `gpt-6.3-astra` | `antigravity_2` / `gemini-4-neon` | `{"providerInstanceId": "antigravity_2", "model": "gemini-4-neon", "options": {"thought_level": "medium"}}` |
| `antigravity_2` / `gemini-4-neon`（或 `antigravity` 同模型） | `codex` / `gpt-6.3-astra` | `{"providerInstanceId": "codex", "model": "gpt-6.3-astra", "options": {"reasoningEffort": "medium"}}` |

- 初审和复审都按上表选取与执笔方不同的模型。只有用户明确指定时才更换审阅模型。
- 每条主线程首次发起委派前，先调用一次 `orchestrator_capabilities`，根据 `inheritedProviderInstanceId` / `inheritedModel` 确认当前身份及对方 Provider 可用（`canRunCrossProviderChildTask: true`）。
- 若目标 Provider 或模型不可用，如实向用户说明原因；**严禁**静默改用其他模型、原模型自审或回退到普通同 Provider subagent。

## 2. 触发范围、防递归与轮次上限

### 必须触发
- 主对话中完成了实质代码修改（生产源码、测试、构建配置、脚本、数据结构/Schema、清单或影响行为的配置文件）后，在最终本地 commit 或向用户交付之前触发。

### 必须跳过（满足任一条即不触发）
1. **防递归铁律**：当前会话本身是被委派的审阅子任务（`role: "review"` 或任务要求为只读审阅）时，**禁止修改任何文件，禁止再次发起交叉审阅或任何新的委派**。
2. **非代码改动**：纯问答、只读调研、纯方案讨论、纯文档/注释或不影响行为的单处文案笔误修改。
3. **用户显式跳过**：用户在当前指令中明确声明“跳过审阅 / 不需要交叉审阅 / skip review”。
4. **达到轮次上限**：默认 **1 轮** 审阅；仅当第 1 轮暴露出高危/重大问题并引发较大范围修复或重构时，才可针对修复结果追加 **最多 1 轮复审**（硬上限共 **2 轮**）。小范围修改不发起复审。

## 3. 执行步骤（Role A 执笔方）

### 步骤 1：先完成本地自检
在调用审阅前，先按本仓库 `AGENTS.md` 执行必要的编译、测试、Lint 或架构边界检查，确保送审改动本身可编译并通过基础验证。

### 步骤 2：发起只读交叉审阅（`delegate_task`）
固定使用以下关键参数：
- `role`: `"review"`
- `mode`: `"async"`
- `isolation`: `"shared"`（必须使用 `shared`，确保只读审阅方能直接读取当前未提交的工作区与 `git diff`；不要用 `worktree`，否则未提交改动不可见）
- `title`: `"交叉审阅：<简短任务摘要>"`
- `target`: 按第 1 节表格填写对方模型的 `providerInstanceId`、`model` 与 `medium` 推理选项
- `task`: 按第 4 节模板编写审阅简报（严禁包含密钥或凭据）

**调用方式**：
- 若当前会话工具列表中已提供 `delegate_task`（如 Codex），直接调用该工具。
- 若当前会话工具列表未直接暴露 `delegate_task`（如 Antigravity ACP）且环境变量 `T3_ACP_MCP_NODE` 存在，下方示例仅用于 Gemini 执笔并委派 Astra 审阅，通过终端调用 ACP fallback（建议用 `python3` 生成 JSON 避免转义错误）：

```bash
PAYLOAD=$(python3 - <<'PY'
import json, uuid

payload = {
    "title": "交叉审阅：<简短任务摘要>",
    "role": "review",
    "mode": "async",
    "isolation": "shared",
    "clientRequestId": f"cross-review-{uuid.uuid4().hex[:12]}",
    "target": {
        "providerInstanceId": "codex",
        "model": "gpt-6.3-astra",
        "options": {"reasoningEffort": "medium"},
    },
    "task": """<按第 4 节模板填写审阅简报>""",
}
print(json.dumps(payload, ensure_ascii=False))
PY
)
ELECTRON_RUN_AS_NODE=1 "$T3_ACP_MCP_NODE" ${T3_ACP_MCP_ENTRYPOINT:+"$T3_ACP_MCP_ENTRYPOINT"} acp-mcp-call delegate_task "$PAYLOAD"
```

**等待结果（严禁轮询）**：
- 严格遵循 `delegate_task` 返回的 `next` 指示。仅在要求结束回合时简短告知用户审阅已委派，随后结束回合等待系统自动唤醒。
- 严禁调用 `sleep` 或循环轮询 `task_status`。

### 步骤 3：独立审慎地评估审阅意见并修正
被审阅结果唤醒后，Role A **必须回到真实代码逐条核实**，做到不盲从、不防御性拒收：

1. **采纳并修改**：
   - 确凿的逻辑错误、边界条件/空值漏洞、并发/竞态、生命周期/资源泄漏、回归风险；
   - 违反本仓库 `AGENTS.md` 架构边界、性能热路径约定或兼容性约束；
   - 确有必要补充的关键测试或错误处理。
2. **不采纳（记录客观依据）**：
   - 审阅方误读上下文导致的误报；
   - 与用户当前明确需求或仓库既有规则相冲突的建议；
   - 超出本次任务范围的过度重构，或无实质收益的纯风格偏好。
3. **复验与复审控制**：
   - 落盘修正后，重新运行受影响的构建、测试与检查项，确保全部通过。
   - 若本次修复仅涉及局部/小范围修改，直接进入步骤 4；仅当涉及重大逻辑改动且当前为第 1 轮时，可新建一次 `delegate_task`（携带变更摘要、上轮意见与本次修复说明；严禁对旧审阅线程使用 `t3_thread_send`）执行最多 1 轮复审。

### 步骤 4：提交与交付汇报
- 若仓库约定要求本地 commit（且当前适合提交），在审阅修正与复验全部通过后再完成 commit。
- 最终回复用户时，简要列出：
  1. 本次改动与本地验证结果；
  2. 交叉审阅模型（以及返回的线程 `link`，如有请原样保留）；
  3. 关键审阅意见的逐条判断（`已采纳并修改` / `未采纳及理由`）；
  4. 修正后的复验结果。

## 4. 审阅简报模板（传给 Role B 的 `task`）

```text
你是只读代码审阅者（Reviewer）。
【铁律】禁止修改任何文件，禁止执行写操作或 git commit，禁止发起任何新的子代理、委派或交叉审阅。只阅读代码与 diff 并输出审阅结论。

## 任务背景与约束
- 目标：<一句话说明本次修改要解决的问题>
- 关键约束：<摘录与本次改动相关的用户要求或 AGENTS.md 红线>

## 改动范围与本地验证
- 改动文件：<列出主要修改的文件路径>
- 查看方式：请在当前工作区运行 `git status --short` 与 `git diff`（若含新文件请直接读取；若已提交请查看 `<base>..<head>`）
- 执笔方已跑验证：<列出已执行的编译/测试/lint 命令及结果>

## 审阅重点
1. 正确性与边界条件（空值、状态机、并发/竞态、生命周期、错误处理）
2. 回归风险与仓库既有架构/性能/兼容约定（核对 AGENTS.md）
3. 遗漏的关键测试或资源/内存泄漏风险
4. 忽略无实质收益的纯代码风格偏好

## 输出格式要求
1. 总体结论：`PASS` / `PASS_WITH_COMMENTS` / `CHANGES_REQUESTED`
2. 问题清单按严重程度分组：`P0 阻断`、`P1 重要`、`P2 建议`。每条包含：
   - 位置：`文件路径:行号`
   - 问题：具体缺陷与触发条件
   - 建议：最小、可验证的修复方向
3. 若未发现实质性问题，请直接写“未发现实质性问题”，不要强行凑意见。
```
