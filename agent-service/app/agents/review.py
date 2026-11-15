import logging
import json as json_lib
from datetime import datetime

from langchain_core.messages import HumanMessage, SystemMessage

from app.agents.state import DiagnosisState
from app.config import settings
from app.llm.factory import create_llm
from app.schemas import AgentStep, AgentStatus, ReviewDecision

logger = logging.getLogger(__name__)

REVIEW_SYSTEM_PROMPT = """你是一名医疗审核智能体，负责为AI诊断结果生成摘要，供医生审核确认。

你的职责是：
1. 评估AI诊断结果和解释
2. 生成简洁的诊断摘要，帮助医生快速了解AI的诊断结论
3. 标注需要医生重点关注的部分

请以JSON格式返回结果：
{
    "reviewer_comment": "诊断摘要，供医生审核参考"
}"""


async def review_node(state: DiagnosisState) -> dict:
    logger.info(f"[Review Agent] Processing request {state['request_id']}")

    confidence = state.get("analysis_confidence", 0) or 0
    threshold = settings.CONFIDENCE_THRESHOLD_FOR_REVIEW

    step_record = {
        "step": AgentStep.REVIEW,
        "status": AgentStatus.RUNNING,
        "started_at": datetime.now().isoformat(),
    }

    # 高置信度：自动通过，无需人工终审，直接进入随访
    if confidence >= threshold:
        comment = f"置信度 {confidence:.2f} ≥ {threshold}，自动通过"
        step_record["status"] = AgentStatus.COMPLETED
        step_record["completed_at"] = datetime.now().isoformat()
        step_record["output_data"] = {"auto_approved": True, "confidence": confidence}
        logger.info(f"[Review Agent] Auto-approved request {state['request_id']} (confidence={confidence:.2f})")
        return {
            "current_step": AgentStep.FOLLOWUP,
            "status": AgentStatus.RUNNING,
            "review_approved": True,
            "review_requires_human": False,
            "review_reviewer_comment": comment,
            "messages": [HumanMessage(content=comment)],
            "step_history": state.get("step_history", []) + [step_record],
        }

    # 低置信度：生成审核摘要后挂起，等待医生裁决
    # （interrupt_before=["wait_human"] 触发中断，医生通过 review 接口 resume）
    try:
        llm = create_llm(temperature=0.0)

        context_block = f"""预测类别：{state.get('analysis_predicted_class', '未知')}
预测标签：{state.get('analysis_predicted_label', '未知')}
置信度：{confidence}
风险等级：{state.get('analysis_risk_level', '未知')}
诊断解释摘要：{state.get('explanation_summary', '无')}
临床意义：{state.get('explanation_clinical_significance', '无')}"""

        messages = [
            SystemMessage(content=REVIEW_SYSTEM_PROMPT),
            HumanMessage(content=f"请为该诊断结果生成审核摘要：\n\n{context_block}"),
        ]

        response = await llm.ainvoke(messages)
        content = response.content if hasattr(response, 'content') else str(response)
        json_str = content
        if "```json" in json_str:
            json_str = content.split("```json")[1].split("```")[0].strip()
        elif "```" in json_str:
            json_str = content.split("```")[1].split("```")[0].strip()
        result_dict = json_lib.loads(json_str)
        reviewer_comment = result_dict.get("reviewer_comment", "AI诊断完成，等待医生审核")
        step_record["output_data"] = result_dict

    except Exception as e:
        # fail-safe：摘要生成失败也不允许跳过人工审核，低置信度案例必须由医生终审
        logger.error(f"[Review Agent] Summary generation failed, still waiting for human review: {e}")
        reviewer_comment = f"AI审核摘要生成失败（{e}），请医生直接审核原始诊断结论"
        step_record["output_data"] = {"requires_human": True, "summary_error": str(e)}

    step_record["status"] = AgentStatus.COMPLETED
    step_record["completed_at"] = datetime.now().isoformat()

    return {
        "current_step": AgentStep.REVIEW,
        "status": AgentStatus.WAITING_HUMAN,
        "review_approved": False,
        "review_requires_human": True,
        "review_reviewer_comment": reviewer_comment,
        "messages": [HumanMessage(content=str(reviewer_comment))],
        "step_history": state.get("step_history", []) + [step_record],
    }
