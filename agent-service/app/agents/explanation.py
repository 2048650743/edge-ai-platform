import logging
import json as json_lib
from datetime import datetime

from langchain_core.messages import HumanMessage, SystemMessage

from app.agents.state import DiagnosisState
from app.llm.factory import create_llm
from app.schemas import AgentStep, AgentStatus, ExplanationResult

logger = logging.getLogger(__name__)

EXPLANATION_SYSTEM_PROMPT = """你是一名心电图解释智能体，专门生成患者友好且临床准确的诊断结果解释。

你的职责是：
1. 生成清晰的诊断摘要
2. 提供详细的临床发现，参考医学知识
3. 解释临床发现的意义
4. 提供可执行的建议

你可以使用RAG（检索增强生成）医学知识库，它提供基于循证医学的参考文献。请使用检索到的知识来支持你的解释。

⚠️ 置信度强制规则（最高优先级）：
- 下方"置信度"字段的值是深度学习模型的精确输出，必须原样使用
- 如果置信度是 0.977，必须写"97.7%"，绝对不能写"75%"、"80%"、"约80%"或其他任何数字
- 禁止编造、四舍五入、估算或修改置信度数值
- 禁止使用"大约"、"约"、"左右"等模糊词汇修饰置信度

解释心电图发现时：
- 使用精确的医学术语，同时提供通俗易懂的解释
- 在相关时引用具体的心电图特征（如ST段、QRS波群、T波）
- 始终引用你使用的知识库参考文献
- 在提建议时考虑患者的病史

"summary"字段必须是一段完整的描述（至少80个汉字），包含：
1. 确切的诊断名称和预测类别
2. 以百分比表示的确切置信度（必须使用下方提供的精确数值）
3. 确切的风险等级
4. 该状况的简要描述
5. 一个具体的下一步建议

"clinical_significance"字段必须解释为什么这个发现对患者重要。
"recommendations"字段必须包含2-5条可执行的具体建议。

请以JSON格式返回结果：
{
    "summary": "诊断摘要（必须包含正确的置信度百分比）",
    "detailed_findings": "详细临床发现",
    "knowledge_references": ["参考文献1", "参考文献2"],
    "clinical_significance": "临床意义",
    "recommendations": ["建议1", "建议2"]
}"""


async def explanation_node(state: DiagnosisState) -> dict:
    logger.info(f"[Explanation Agent] Processing request {state['request_id']}")

    step_record = {
        "step": AgentStep.EXPLANATION,
        "status": AgentStatus.RUNNING,
        "started_at": datetime.now().isoformat(),
    }

    try:
        from app.rag.retriever import MedicalRetriever
        retriever = MedicalRetriever()

        query = f"ECG {state.get('analysis_predicted_class', '')} {state.get('analysis_predicted_label', '')} diagnosis clinical significance"
        knowledge_context = await retriever.aretrieve(query)

        llm = create_llm(temperature=0.2)

        debate_outcome = state.get("debate_outcome", "N/A")
        debate_note = ""
        if debate_outcome == "SKIPPED":
            debate_note = "\nNote: Multi-agent debate was skipped due to an error. Exercise extra caution in your explanation."
        elif debate_outcome == "MODIFIED":
            debate_note = f"\nNote: Multi-agent debate modified the diagnosis. Updated risk level: {state.get('analysis_risk_level', 'Unknown')}, Updated confidence: {state.get('analysis_confidence', 0)}"

        context_block = f"""患者ID：{state['patient_id']}
预测类别：{state.get('analysis_predicted_class', '未知')}
预测标签：{state.get('analysis_predicted_label', '未知')}
置信度：{state.get('analysis_confidence', 0)}
风险等级：{state.get('analysis_risk_level', '未知')}
是否拒绝（低置信度）：{state.get('analysis_rejected', False)}
分诊紧急程度：{state.get('triage_urgency', '未知')}
分诊类别：{state.get('triage_category', '未知')}
辩论结论：{debate_outcome}{debate_note}
患者历史摘要：{state.get('long_term_memory_summary', '无既往病史记录')}

检索到的医学知识：
{knowledge_context}"""

        messages = [
            SystemMessage(content=EXPLANATION_SYSTEM_PROMPT),
            HumanMessage(content=f"请为该心电图诊断生成一份综合解释报告：\n\n{context_block}"),
        ]

        response = await llm.ainvoke(messages)
        content = response.content if hasattr(response, 'content') else str(response)
        json_str = content
        if "```json" in json_str:
            json_str = content.split("```json")[1].split("```")[0].strip()
        elif "```" in json_str:
            json_str = content.split("```")[1].split("```")[0].strip()
        result_dict = json_lib.loads(json_str)

        # 强制用模型的置信度替换 LLM 幻觉的值
        correct_confidence = state.get("analysis_confidence", 0)
        correct_confidence_pct = f"{correct_confidence * 100:.1f}%"
        summary = result_dict.get("summary", "")
        if summary and correct_confidence > 0:
            import re
            # 替换各种置信度格式：85.0%, 85%, 0.85, 约85% 等
            summary = re.sub(r'(置信度[为是]?\s*)\d+\.?\d*%', f'\g<1>' + correct_confidence_pct, summary)
            summary = re.sub(r'\d+\.?\d*%[^。\n]*置信度', correct_confidence_pct, summary)
            summary = re.sub(r'置信度[^\d]*\d+\.?\d*%', f'置信度{correct_confidence_pct}', summary)
            result_dict["summary"] = summary

        step_record["status"] = AgentStatus.COMPLETED
        step_record["completed_at"] = datetime.now().isoformat()
        step_record["output_data"] = result_dict

        refs = result_dict.get("knowledge_references", [])
        logger.info(f"[Explanation Agent] Generated explanation with {len(refs)} references")

        return {
            "current_step": AgentStep.REVIEW,
            "explanation_summary": result_dict.get("summary", ""),
            "explanation_detailed_findings": result_dict.get("detailed_findings", ""),
            "explanation_knowledge_references": refs,
            "explanation_clinical_significance": result_dict.get("clinical_significance", ""),
            "explanation_recommendations": result_dict.get("recommendations", []),
            "messages": [HumanMessage(content=str(result_dict))],
            "step_history": state.get("step_history", []) + [step_record],
        }

    except Exception as e:
        logger.error(f"[Explanation Agent] Error: {e}")
        step_record["status"] = AgentStatus.FAILED
        step_record["completed_at"] = datetime.now().isoformat()
        step_record["error"] = str(e)
        return {
            "current_step": AgentStep.REVIEW,
            "explanation_summary": f"Explanation generation failed: {str(e)}",
            "explanation_detailed_findings": "",
            "explanation_knowledge_references": [],
            "explanation_clinical_significance": "",
            "explanation_recommendations": [],
            "step_history": state.get("step_history", []) + [step_record],
        }
