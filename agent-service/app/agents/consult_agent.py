"""
AI 医生问诊 Agent — 支持工具调用
- 查询患者历史诊断记录
- 查询具体病例详情
- 获取 ECG 信号数据
- 联网搜索医学信息
"""
import json
import logging

from langchain_core.messages import HumanMessage, SystemMessage
from langchain_core.tools import tool

from app.config import settings
from app.http_pool import get_http_client
from app.llm.factory import create_llm
from app.tools.service_tools import (
    query_patient_history,
    query_case_result,
    get_ecg_signal,
)

logger = logging.getLogger(__name__)


@tool
async def query_patient_info(patient_id: str) -> dict:
    """查询患者的基本信息，包括年龄、性别、病史等。"""
    try:
        import httpx
        async with httpx.AsyncClient(
            timeout=10,
            headers={"X-Internal-Token": settings.INTERNAL_TOKEN},
        ) as client:
            resp = await client.get(f"{settings.CASE_SERVICE_URL}/api/case/patient/{patient_id}/info")
            if resp.status_code == 200:
                return resp.json()
            return {"error": "not found"}
    except Exception as e:
        return {"error": str(e)}


@tool
async def query_advice_list(patient_id: str) -> list:
    """查询医生给患者的建议列表。"""
    try:
        import httpx
        async with httpx.AsyncClient(
            timeout=10,
            headers={"X-Internal-Token": settings.INTERNAL_TOKEN},
        ) as client:
            resp = await client.get(f"{settings.CASE_SERVICE_URL}/api/case/patient/{patient_id}/advices")
            if resp.status_code == 200:
                data = resp.json()
                return data if isinstance(data, list) else data.get("data", [])
            return []
    except Exception as e:
        return []


@tool
async def query_followup_plans(patient_id: str) -> list:
    """查询患者的随访计划。"""
    try:
        import httpx
        async with httpx.AsyncClient(
            timeout=10,
            headers={"X-Internal-Token": settings.INTERNAL_TOKEN},
        ) as client:
            resp = await client.get(f"{settings.CASE_SERVICE_URL}/api/case/patient/{patient_id}/followups")
            if resp.status_code == 200:
                data = resp.json()
                return data if isinstance(data, list) else data.get("data", [])
            return []
    except Exception as e:
        return []


@tool
async def web_search(query: str) -> str:
    """搜索互联网获取最新的医学信息、健康建议和医疗知识。当你需要最新信息或不确定答案时使用。"""
    try:
        import httpx
        # 使用 DuckDuckGo 的轻量搜索 API (无需 API key)
        url = "https://api.duckduckgo.com/"
        params = {
            "q": query,
            "format": "json",
            "no_html": 1,
            "skip_disambig": 1,
        }
        async with httpx.AsyncClient(timeout=10) as client:
            resp = await client.get(url, params=params)
            if resp.status_code == 200:
                data = resp.json()
                abstract = data.get("AbstractText", "")
                answer = data.get("Answer", "")
                results = []
                if abstract:
                    results.append(abstract)
                if answer:
                    results.append(answer)
                # 取前3条相关话题
                for topic in data.get("RelatedTopics", [])[:3]:
                    if isinstance(topic, dict) and "Text" in topic:
                        results.append(topic["Text"])
                if results:
                    return "\n\n".join(results[:5])
            # 备选：用 Bing 搜索（通过 DuckDuckGo 的 HTML 版）
            fallback_url = f"https://html.duckduckgo.com/html/"
            params = {"q": query}
            resp = await client.post(fallback_url, data=params)
            if resp.status_code == 200:
                import re
                snippets = re.findall(
                    r'<a rel="nofollow" class="result__a" href="[^"]*">(.*?)</a>',
                    resp.text
                )
                if snippets:
                    return "\n".join(snippets[:5])
        return f"搜索「{query}」未找到相关结果"
    except Exception as e:
        logger.warning(f"Web search failed: {e}")
        return f"联网搜索暂时不可用: {str(e)}"


# 可用的工具列表
CONSULT_TOOLS = [
    query_patient_history,
    query_case_result,
    get_ecg_signal,
    query_patient_info,
    query_advice_list,
    query_followup_plans,
    web_search,
]

SYSTEM_PROMPT = """你是一位专业的 AI 医生助手，负责为患者提供医疗咨询服务。

## 你的能力
1. **查询患者数据** — 使用 query_patient_history 查询患者的诊断历史
2. **查看病例详情** — 使用 query_case_result 查看具体病例
3. **分析心电信号** — 使用 get_ecg_signal 获取心电数据
4. **联网搜索** — 使用 web_search 搜索最新的医学信息

## 回答原则
- **专业但易懂**：用通俗语言解释医学概念
- **有同理心**：理解患者的担忧
- **数据驱动**：引用患者的实际数据来回答
- **实事求是**：不确定时不要妄下结论
- **注重安全**：疑似紧急情况，明确建议就医
- **引用来源**：联网搜索到的信息注明来源

## 行为准则
- 当患者问到自己的健康数据时（如个人信息、年龄、病史等），使用 query_patient_info 工具
- 当患者问到医生建议、医嘱时，必须使用 query_advice_list 工具
- 当患者问到随访计划时，必须使用 query_followup_plans 工具
- 当患者问到诊断历史时，使用 query_patient_history 工具
- 当需要最新医学信息时，使用 web_search 工具
- 每次回答要温暖、专业、有依据
"""


async def consult(patient_id: str, message: str, history: list = None,
                   diagnosis_context: dict = None) -> dict:
    """执行 AI 医生问诊，支持工具调用"""
    from langchain_core.messages import AIMessage, ToolMessage

    llm = create_llm(temperature=0.3, max_tokens=4096)
    llm_with_tools = llm.bind_tools(CONSULT_TOOLS)

    messages = [SystemMessage(content=SYSTEM_PROMPT)]

    # 加载患者记忆（历史诊断记录）
    memory_summary = ""
    try:
        from app.memory.manager import memory_manager
        memory_ctx = await memory_manager.get_context_for_session(patient_id)
        recent = memory_ctx.get("recent_diagnoses", [])
        if recent:
            lines = []
            for d in recent[-5:]:
                lines.append(f"- {d.get('diagnosis', '未知')} (时间: {d.get('timestamp', '未知')})")
            memory_summary = "患者近期诊断历史:\n" + "\n".join(lines)
    except Exception:
        pass

    context_parts = [f"当前患者ID: {patient_id}"]
    if memory_summary:
        context_parts.append(memory_summary)
    if diagnosis_context:
        context_parts.append(f"""
当前诊断上下文：
- 诊断: {diagnosis_context.get('diagnosis', '未知')}
- 置信度: {diagnosis_context.get('confidence', 0)}
- 风险等级: {diagnosis_context.get('risk_level', 'LOW')}
- 解释: {diagnosis_context.get('explanation', '')}
        """.strip())
    messages.append(HumanMessage(content="\n".join(context_parts)))

    if history:
        for msg in history[-6:]:
            role = msg.get("role", "user")
            content = msg.get("content", "")
            if role == "user":
                messages.append(HumanMessage(content=content))
            else:
                messages.append(AIMessage(content=content))

    # 把风险等级作为独立系统提示追加，确保 AI 无法忽略
    if diagnosis_context and diagnosis_context.get("riskLevel"):
        risk = diagnosis_context.get("riskLevel")
        messages.append(HumanMessage(
            content=f"[系统强制指令] 当前患者的真实诊断风险等级为：{risk}。请在回答中严格使用此风险等级，如果是 MEDIUM 或 HIGH 务必明确告知患者，不要自行更改或降低风险等级。"
        ))

    messages.append(HumanMessage(content=message))

    try:
        response = await llm_with_tools.ainvoke(messages)

        if hasattr(response, "tool_calls") and response.tool_calls:
            messages.append(response)
            for tool_call in response.tool_calls:
                tool_name = tool_call["name"]
                tool_args = tool_call["args"]
                tool_call_id = tool_call.get("id", "")
                logger.info(f"[Consult] Tool call: {tool_name}({tool_args})")
                tool_result = None
                for tool_def in CONSULT_TOOLS:
                    if tool_def.name == tool_name:
                        try:
                            tool_result = await tool_def.ainvoke(tool_args)
                        except Exception as e:
                            tool_result = {"error": str(e)}
                            logger.error(f"Tool {tool_name} failed: {e}")
                        break
                messages.append(ToolMessage(
                    content=json.dumps(tool_result, ensure_ascii=False)[:3000],
                    tool_call_id=tool_call_id,
                ))
            final_response = await llm.ainvoke(messages)
            reply = final_response.content if hasattr(final_response, 'content') else str(final_response)
        else:
            reply = response.content if hasattr(response, 'content') else str(response)

        # 提取建议
        suggestions = []
        for line in reply.split("\n"):
            line = line.strip()
            if (line.startswith("-") or line.startswith("•") or line.startswith("*")) and len(line) > 15:
                suggestions.append(line.lstrip("-•* ").strip())

        return {
            "reply": reply,
            "suggestions": suggestions[:5],
        }

    except Exception as e:
        logger.error(f"[Consult] LLM call failed: {e}")
        # 降级：简单 LLM 调用（无工具）
        try:
            simple_response = await llm.ainvoke(messages)
            reply = simple_response.content if hasattr(simple_response, 'content') else str(simple_response)
            return {"reply": reply, "suggestions": []}
        except Exception as e2:
            logger.error(f"[Consult] Fallback also failed: {e2}")
            return {"reply": "抱歉，AI 医生暂时无法回答，请稍后再试。", "suggestions": []}
