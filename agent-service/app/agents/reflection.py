"""自我反思智能体：评估分析结果并决定是否重试。

该智能体实现了自我反思模式，Agent评估自己的输出质量，如果结果不满意可以触发重试并提供纠正反馈。

流程：
    分析 → 反思 → (通过 → 辩论) 或 (重试 → 带反馈重新分析)
    最多重试2次以防止无限循环。
"""

import json
import logging
import re
from datetime import datetime
from typing import Any, Dict, Optional

from langchain_core.messages import AIMessage, HumanMessage, SystemMessage
from pydantic import BaseModel, Field

from app.agents.state import DiagnosisState
from app.llm.factory import create_llm
from app.schemas import AgentStep, AgentStatus

logger = logging.getLogger(__name__)


class ReflectionVerdict(BaseModel):
    """反思决策的结构化输出。"""
    passed: bool = Field(description="分析结果是否通过质量检查")
    confidence_score: float = Field(ge=0, le=1, description="反思决策的置信度")
    issues: list[str] = Field(default_factory=list, description="发现的问题列表")
    feedback: str = Field(default="", description="重试的纠正反馈")
    retry_recommended: bool = Field(default=False, description="是否建议重试")


def _coerce_verdict(raw: Any) -> ReflectionVerdict:
    """把 json_mode 的返回（dict / JSON 字符串）解析成 ReflectionVerdict。

    json_mode 下 langchain 不会自动做 Pydantic 校验，且模型偶尔会带 ```json 围栏。
    """
    if isinstance(raw, ReflectionVerdict):
        return raw
    if isinstance(raw, dict):
        return ReflectionVerdict.model_validate(raw)
    text = str(raw).strip()
    if text.startswith("```"):
        text = re.sub(r"^```[a-zA-Z]*\s*", "", text)
        text = re.sub(r"\s*```$", "", text).strip()
    return ReflectionVerdict.model_validate_json(text)


REFLECTION_SYSTEM_PROMPT = """你是一名自我反思智能体，负责评估心电图诊断分析的质量。

你的职责是严格审查分析结果，判断其是否足够可靠以继续下一步。

检查以下问题：
1. **低置信度**：模型置信度 < 0.6 表明预测不可靠
2. **缺少临床上下文**：没有提供临床解释或鉴别诊断
3. **不一致**：风险等级与预测类别不匹配（例如，室性早搏被评为低风险）
4. **推理不完整**：分析没有使用可用工具（推理、知识图谱、患者历史）
5. **矛盾发现**：模型预测与知识图谱结果矛盾

风险等级一致性规则：
- N（正常）→ 预期低风险
- S（室上性早搏）→ 预期中风险或高风险
- V（室性早搏）→ 预期高风险
- F（融合）→ 预期高风险
- Q（未知）→ 预期高风险（未知是危险的）

请以JSON格式返回评估结果：
{
    "passed": true/false,
    "confidence_score": 0.0-1.0,
    "issues": ["发现的问题列表，通过时为空"],
    "feedback": "重试的具体纠正指导，通过时为空",
    "retry_recommended": true/false
}

请严格但公正地评估。单一轻微问题不应触发重试。只有在发现可能影响患者安全的重大质量问题时才建议重试。"""


async def reflection_node(state: DiagnosisState) -> dict:
    """Review analysis results and decide whether to retry or proceed."""
    logger.info(f"[Reflection Agent] Reviewing analysis for request {state['request_id']}")

    retry_count = state.get("reflection_retry_count", 0)
    max_retries = 2

    step_record = {
        "step": AgentStep.REFLECTION,
        "status": AgentStatus.RUNNING,
        "started_at": datetime.now().isoformat(),
    }

    try:
        llm = create_llm(temperature=0.0)
        # DeepSeek 仅支持 response_format={"type":"json_object"}，不支持 json_schema；
        # langchain 默认（json_schema）会让本步稳定返回 400
        # "This response_format type is unavailable now"，故显式用 json_mode。
        structured_llm = llm.with_structured_output(ReflectionVerdict, method="json_mode")

        # Build reflection context
        analysis_context = f"""分析结果：
- 预测类别：{state.get('analysis_predicted_class', '未知')}
- 预测标签：{state.get('analysis_predicted_label', '未知')}
- 置信度：{state.get('analysis_confidence', 0)}
- 风险等级：{state.get('analysis_risk_level', '未知')}
- 模型是否拒绝：{state.get('analysis_rejected', False)}
- 模型版本：{state.get('analysis_model_version', '未知')}

历史重试次数：{retry_count}/{max_retries}

步骤历史摘要："""

        for step in state.get("step_history", []):
            step_name = step.get("step", "unknown")
            step_status = step.get("status", "unknown")
            output = step.get("output_data", {})
            tool_calls = output.get("tool_calls", []) if isinstance(output, dict) else []
            analysis_context += f"\n- {step_name}: {step_status}, 工具调用次数={len(tool_calls)}"

        messages = [
            SystemMessage(content=REFLECTION_SYSTEM_PROMPT),
            HumanMessage(content=f"请评估该心电图分析结果：\n\n{analysis_context}"),
        ]

        raw_verdict = await structured_llm.ainvoke(messages)
        verdict = _coerce_verdict(raw_verdict)

        logger.info(
            f"[Reflection Agent] Verdict: passed={verdict.passed}, "
            f"confidence={verdict.confidence_score}, "
            f"issues={verdict.issues}, "
            f"retry_recommended={verdict.retry_recommended}, "
            f"retry_count={retry_count}"
        )

        step_record["status"] = AgentStatus.COMPLETED
        step_record["completed_at"] = datetime.now().isoformat()
        step_record["output_data"] = {
            "passed": verdict.passed,
            "confidence_score": verdict.confidence_score,
            "issues": verdict.issues,
            "feedback": verdict.feedback,
            "retry_recommended": verdict.retry_recommended,
            "retry_count": retry_count,
        }

        # Decision: retry or proceed
        should_retry = (
            not verdict.passed
            and verdict.retry_recommended
            and retry_count < max_retries
        )

        if should_retry:
            logger.info(
                f"[Reflection Agent] Retrying analysis (attempt {retry_count + 1}/{max_retries}). "
                f"Feedback: {verdict.feedback}"
            )
            return {
                "current_step": AgentStep.ANALYSIS,  # Route back to analysis
                "reflection_passed": False,
                "reflection_feedback": verdict.feedback,
                "reflection_issues": verdict.issues,
                "reflection_retry_count": retry_count + 1,
                "reflection_verdict": verdict.confidence_score,
                "step_history": state.get("step_history", []) + [step_record],
            }
        else:
            if not verdict.passed and retry_count >= max_retries:
                logger.warning(
                    f"[Reflection Agent] Max retries ({max_retries}) reached, proceeding with current result. "
                    f"Remaining issues: {verdict.issues}"
                )

            return {
                "current_step": AgentStep.DEBATE,  # Proceed to debate
                "reflection_passed": True,
                "reflection_feedback": verdict.feedback if not verdict.passed else "",
                "reflection_issues": verdict.issues,
                "reflection_retry_count": retry_count,
                "reflection_verdict": verdict.confidence_score,
                "step_history": state.get("step_history", []) + [step_record],
            }

    except Exception as e:
        logger.error(f"[Reflection Agent] Error: {e}")
        # On reflection failure, proceed anyway (fail-open)
        step_record["status"] = AgentStatus.FAILED
        step_record["completed_at"] = datetime.now().isoformat()
        step_record["error"] = str(e)
        return {
            "current_step": AgentStep.DEBATE,
            "reflection_passed": True,  # Fail-open: proceed on reflection error
            "reflection_feedback": f"Reflection failed: {e}",
            "reflection_retry_count": retry_count,
            "step_history": state.get("step_history", []) + [step_record],
        }
