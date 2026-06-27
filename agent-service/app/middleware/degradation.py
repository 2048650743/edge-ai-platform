import logging
import functools
from typing import Any, Callable

from app.middleware.rate_limiter import rate_limiter, sliding_limiter, circuit_breaker

logger = logging.getLogger(__name__)


class ServiceDegradation:
    def __init__(self):
        self._fallbacks: dict[str, Callable] = {}

    def register_fallback(self, service_name: str, fallback_fn: Callable):
        self._fallbacks[service_name] = fallback_fn

    async def execute_with_protection(
        self,
        service_name: str,
        fn: Callable,
        *args,
        **kwargs,
    ) -> Any:
        if not await circuit_breaker.is_available(service_name):
            logger.warning(f"Service {service_name} circuit breaker is OPEN, using fallback")
            fallback = self._fallbacks.get(service_name)
            if fallback:
                return await fallback(*args, **kwargs)
            raise ServiceUnavailableError(f"Service {service_name} is unavailable (circuit open)")

        try:
            result = await fn(*args, **kwargs)
            await circuit_breaker.record_success(service_name)
            return result
        except Exception as e:
            await circuit_breaker.record_failure(service_name)
            logger.error(f"Service {service_name} call failed: {e}")

            fallback = self._fallbacks.get(service_name)
            if fallback:
                logger.info(f"Using fallback for {service_name}")
                return await fallback(*args, **kwargs)
            raise


class ServiceUnavailableError(Exception):
    pass


degradation = ServiceDegradation()


def with_rate_limit(key_prefix: str = "agent"):
    def decorator(func: Callable) -> Callable:
        @functools.wraps(func)
        async def wrapper(*args, **kwargs):
            identifier = f"{key_prefix}:{func.__name__}"
            if not await rate_limiter.is_allowed(identifier):
                raise RateLimitExceededError(f"Rate limit exceeded for {identifier}")
            if not await sliding_limiter.is_allowed(identifier):
                raise RateLimitExceededError(f"Sliding window rate limit exceeded for {identifier}")
            return await func(*args, **kwargs)
        return wrapper
    return decorator


class RateLimitExceededError(Exception):
    pass
