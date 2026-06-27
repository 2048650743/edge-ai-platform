import logging
import time
from typing import Optional

import redis.asyncio as redis

from app.config import settings
from app.redis_pool import get_shared_redis

logger = logging.getLogger(__name__)


async def _get_redis() -> redis.Redis:
    return await get_shared_redis()


class TokenBucketRateLimiter:
    def __init__(self, capacity: int = 100, refill_rate: float = 10.0):
        self.capacity = capacity
        self.refill_rate = refill_rate

    async def is_allowed(self, key: str) -> bool:
        r = await _get_redis()
        now = time.time()
        bucket_key = f"ratelimit:{key}"

        try:
            lua_script = """
            local key = KEYS[1]
            local capacity = tonumber(ARGV[1])
            local refill_rate = tonumber(ARGV[2])
            local now = tonumber(ARGV[3])
            local requested = tonumber(ARGV[4])

            local bucket = redis.call('HMGET', key, 'tokens', 'last_refill')
            local tokens = tonumber(bucket[1])
            local last_refill = tonumber(bucket[2])

            if tokens == nil then
                tokens = capacity
                last_refill = now
            end

            local elapsed = now - last_refill
            tokens = math.min(capacity, tokens + elapsed * refill_rate)

            if tokens >= requested then
                tokens = tokens - requested
                redis.call('HMSET', key, 'tokens', tokens, 'last_refill', now)
                redis.call('EXPIRE', key, 120)
                return 1
            else
                redis.call('HMSET', key, 'tokens', tokens, 'last_refill', now)
                redis.call('EXPIRE', key, 120)
                return 0
            end
            """

            result = await r.eval(lua_script, 1, bucket_key, self.capacity, self.refill_rate, now, 1)
            return result == 1
        except Exception as e:
            logger.warning(f"Rate limiter error, allowing request: {e}")
            return True


class SlidingWindowRateLimiter:
    def __init__(self, max_requests: int = 50, window_seconds: int = 60):
        self.max_requests = max_requests
        self.window_seconds = window_seconds

    async def is_allowed(self, identifier: str) -> bool:
        r = await _get_redis()
        now = time.time()
        window_start = now - self.window_seconds
        key = f"sliding:{identifier}"

        try:
            pipe = r.pipeline()
            pipe.zremrangebyscore(key, 0, window_start)
            pipe.zcard(key)
            pipe.zadd(key, {str(now): now})
            pipe.expire(key, self.window_seconds + 10)
            results = await pipe.execute()

            current_count = results[1]
            if current_count >= self.max_requests:
                return False
            return True
        except Exception as e:
            logger.warning(f"Sliding window rate limiter error: {e}")
            return True


class CircuitBreaker:
    CLOSED = "closed"
    OPEN = "open"
    HALF_OPEN = "half_open"

    def __init__(self, failure_threshold: int = 5, recovery_timeout: int = 30, half_open_max: int = 3):
        self.failure_threshold = failure_threshold
        self.recovery_timeout = recovery_timeout
        self.half_open_max = half_open_max

    async def get_state(self, service_name: str) -> str:
        r = await _get_redis()
        key = f"circuit:{service_name}"

        try:
            data = await r.hgetall(key)
            if not data:
                return self.CLOSED

            state = data.get("state", self.CLOSED)
            failures = int(data.get("failures", 0))
            last_failure = float(data.get("last_failure", 0))

            if state == self.OPEN:
                if time.time() - last_failure > self.recovery_timeout:
                    await r.hset(key, "state", self.HALF_OPEN)
                    return self.HALF_OPEN
                return self.OPEN

            return state
        except Exception as e:
            logger.warning(f"Circuit breaker error: {e}")
            return self.CLOSED

    async def record_success(self, service_name: str) -> None:
        r = await _get_redis()
        key = f"circuit:{service_name}"
        try:
            await r.hset(key, mapping={"state": self.CLOSED, "failures": 0})
            await r.expire(key, 300)
        except Exception as e:
            logger.warning(f"Circuit breaker record_success error: {e}")

    async def record_failure(self, service_name: str) -> None:
        r = await _get_redis()
        key = f"circuit:{service_name}"
        try:
            pipe = r.pipeline()
            pipe.hincrby(key, "failures", 1)
            pipe.hset(key, "last_failure", str(time.time()))
            results = await pipe.execute()

            failures = results[0]
            if failures >= self.failure_threshold:
                await r.hset(key, "state", self.OPEN)
                logger.warning(f"Circuit breaker OPEN for {service_name}")

            await r.expire(key, 300)
        except Exception as e:
            logger.warning(f"Circuit breaker record_failure error: {e}")

    async def is_available(self, service_name: str) -> bool:
        state = await self.get_state(service_name)
        return state != self.OPEN


rate_limiter = TokenBucketRateLimiter(capacity=200, refill_rate=20.0)
sliding_limiter = SlidingWindowRateLimiter(max_requests=50, window_seconds=60)
circuit_breaker = CircuitBreaker(failure_threshold=5, recovery_timeout=30)
