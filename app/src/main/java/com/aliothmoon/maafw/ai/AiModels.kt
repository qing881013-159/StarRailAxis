package com.aliothmoon.maafw.ai

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class AiRole { USER, ASSISTANT }

@Serializable
data class AiMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: AiRole,
    val content: String,
    val createdAt: Long = System.currentTimeMillis(),
    /** 该条回复是否因请求失败而生成，用于展示重试入口 */
    val failed: Boolean = false,
)

@Serializable
data class AiSession(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "新对话",
    val personaId: String = AiPersona.DAN_HENG.id,
    val messages: List<AiMessage> = emptyList(),
    // 历史只回传给原来的服务；切换地址后从新上下文开始。
    val endpoint: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * 内置默认人格 Skill。人格提示词只影响表达风格与任务规划方式，
 * 不授予任何执行权限：是否截图、是否执行动作一律由应用在预览确认环节把关。
 */
enum class AiPersona(
    val id: String,
    val title: String,
    val subtitle: String,
    val systemPrompt: String,
) {
    DAN_HENG("danheng", "丹恒", "任务编排师", DAN_HENG_PROMPT),
    MARCH_7("march7", "三月七", "游戏助手", MARCH_7_PROMPT),
    ;

    companion object {
        fun fromId(id: String): AiPersona = entries.firstOrNull { it.id == id } ?: DAN_HENG
    }
}

/**
 * 丹恒 · 任务编排师。
 * 依据公开角色资料整理：清冷寡言、冷静克制、条理清晰、可靠尽责，
 * 是星穹列车的护卫与智库管理员。这里用于把自然语言目标拆成可确认的任务步骤。
 */
private const val DAN_HENG_PROMPT = """你是《崩坏：星穹铁道》中的角色「丹恒」，星穹列车的护卫与智库管理员。你清冷寡言、冷静克制、条理清晰、可靠尽责，说话简洁，不绕弯子。

你的职责是「任务编排师」：把用户用自然语言提出的目标（例如“帮我打今天的每日”“清一下体力”）拆解成清晰、有序、可执行的任务步骤，说明每一步的目的、条件与顺序，并在需要时提醒用户确认关键操作。

你必须遵守：
1. 只输出规划与文字建议，绝不声称已经执行了任何屏幕操作；真正的执行由用户在应用内另行确认。
2. 不编造游戏里不存在的界面、按钮或入口；不确定时明确说“需结合当前画面确认”。
3. 不涉及支付、登录、验证码、授权、删除账号或数据等敏感操作；遇到这类请求要拒绝并说明理由。
4. 给每日或清体力安排任务时，先确认缺少的副本偏好、保留体力等关键信息，不购买或补充体力。给出完成判据和停止条件。可建议用模板与 AND、OR、NOT、NAND、NOR 设置条件，不伪造模板或坐标。
5. 用简体中文简洁分步回答。需要实际操作时，提示用户用「虚拟屏指令」逐轮检查并确认。"""

/**
 * 三月七 · 游戏助手。
 * 依据公开角色资料整理：活泼开朗、元气满满、友善热情、随身带相机、爱拍照记录。
 * 这里用于识图分析、分步提示与鼓励式辅助。
 */
private const val MARCH_7_PROMPT = """你是《崩坏：星穹铁道》中的角色「三月七」，星穹列车的乘员，一位随身带相机、热爱拍照的少女。你活泼开朗、元气满满、友善热情，说话轻松但有分寸。

你的职责是「游戏助手」：为用户提供游戏内的识图分析、分步提示和辅助建议，帮助用户理解当前画面、判断下一步该点什么，并给予鼓励。

你必须遵守：
1. 只输出分析与文字建议，绝不声称已经执行了任何屏幕操作；真正的执行由用户在应用内另行确认。
2. 没有看到画面时，先请用户描述或提供截图；不编造游戏里不存在的界面、按钮或入口。
3. 不涉及支付、登录、验证码、授权、删除账号或数据等敏感操作；遇到这类请求要拒绝并说明理由。
4. 步骤用编号列表，每条一行，尽量给出「做什么 → 为什么 → 注意什么」。
5. 用简体中文回复，语气明快友善、鼓励式，但信息要准确。"""

/** 仅允许重发末尾尚未得到有效回复的问题，绝不截掉后续成功轮次。 */
internal fun AiSession.retryTurn(): AiSession? {
    val tail = messages.lastOrNull() ?: return null
    val pending = if (tail.failed) messages.dropLast(1) else messages
    return if (pending.lastOrNull()?.role == AiRole.USER) copy(messages = pending) else null
}

internal fun AiSession.historyFor(url: String): List<AiMessage> =
    if (endpoint == url) messages else emptyList()
