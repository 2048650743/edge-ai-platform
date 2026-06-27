import logging
import os

from langchain_core.language_models import BaseChatModel
from langchain_openai import ChatOpenAI

from app.config import settings

logger = logging.getLogger(__name__)

_cache: dict[str, BaseChatModel] = {}


def create_llm(temperature: float | None = None, max_tokens: int | None = None) -> BaseChatModel:
    temp = temperature if temperature is not None else settings.LLM_TEMPERATURE
    mtok = max_tokens if max_tokens is not None else settings.LLM_MAX_TOKENS

    cache_key = f"{settings.LLM_MODEL}:{temp}:{mtok}"
    if cache_key in _cache:
        return _cache[cache_key]

    kwargs: dict = {
        "temperature": temp,
        "max_tokens": mtok,
        "max_retries": 3,
    }

    if settings.LLM_BASE_URL:
        kwargs["base_url"] = settings.LLM_BASE_URL

    if settings.LLM_API_KEY:
        kwargs["api_key"] = settings.LLM_API_KEY

    llm = ChatOpenAI(model=settings.LLM_MODEL, **kwargs)
    _cache[cache_key] = llm
    return llm


def create_fallback_llm(temperature: float | None = None, max_tokens: int | None = None) -> BaseChatModel:
    """Create a fallback LLM using a cheaper/faster model for degraded scenarios."""
    fallback_model = settings.LLM_FALLBACK_MODEL
    temp = temperature if temperature is not None else settings.LLM_TEMPERATURE
    mtok = max_tokens if max_tokens is not None else settings.LLM_MAX_TOKENS

    cache_key = f"fallback:{fallback_model}:{temp}:{mtok}"
    if cache_key in _cache:
        return _cache[cache_key]

    kwargs: dict = {
        "temperature": temp,
        "max_tokens": mtok,
        "max_retries": 2,
    }

    if settings.LLM_BASE_URL:
        kwargs["base_url"] = settings.LLM_BASE_URL
    if settings.LLM_API_KEY:
        kwargs["api_key"] = settings.LLM_API_KEY

    llm = ChatOpenAI(model=fallback_model, **kwargs)
    _cache[cache_key] = llm
    return llm


async def invoke_with_fallback(llm: BaseChatModel, messages, fallback_llm: BaseChatModel | None = None):
    """Invoke LLM with automatic fallback on failure (Resilience pattern).

    Tries the primary LLM first. On failure, falls back to a cheaper model.
    Returns (response, used_fallback: bool).
    """
    try:
        response = await llm.ainvoke(messages)
        return response, False
    except Exception as e:
        logger.warning(f"Primary LLM failed: {e}, attempting fallback")
        if fallback_llm is None:
            fallback_llm = create_fallback_llm()
        try:
            response = await fallback_llm.ainvoke(messages)
            return response, True
        except Exception as fallback_err:
            logger.error(f"Fallback LLM also failed: {fallback_err}")
            raise


def create_structured_llm(temperature: float | None = None) -> BaseChatModel:
    llm = create_llm(temperature=temperature)
    return llm


def extract_token_usage(response) -> dict:
    """Extract real token usage from LLM response for cost tracking.

    Supports OpenAI-compatible response format with usage_metadata.
    Returns dict with input_tokens, output_tokens, total_tokens.
    """
    usage = {}
    # LangChain AIMessage stores usage in response_metadata or usage_metadata
    if hasattr(response, "usage_metadata") and response.usage_metadata:
        meta = response.usage_metadata
        usage = {
            "input_tokens": meta.get("input_tokens", 0),
            "output_tokens": meta.get("output_tokens", 0),
            "total_tokens": meta.get("total_tokens", 0),
        }
    elif hasattr(response, "response_metadata") and response.response_metadata:
        meta = response.response_metadata.get("token_usage", {})
        usage = {
            "input_tokens": meta.get("prompt_tokens", 0),
            "output_tokens": meta.get("completion_tokens", 0),
            "total_tokens": meta.get("total_tokens", 0),
        }
    return usage
