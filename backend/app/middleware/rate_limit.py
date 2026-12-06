"""In-memory sliding-window rate limiter keyed by API key or client IP.

Good for a single instance. When running several replicas, put a shared limiter (API gateway, Redis) in front.
"""

import asyncio
import math
import time
from collections import defaultdict, deque

from fastapi import Request

from app.config import Settings
from app.core.exceptions import RateLimitError


class SlidingWindowRateLimiter:
    def __init__(self, limit_per_minute: int, window_seconds: float = 60.0, clock=time.monotonic) -> None:
        self.limit = limit_per_minute
        self.window = window_seconds
        self._clock = clock
        self._hits: dict[str, deque[float]] = defaultdict(deque)
        self._lock = asyncio.Lock()

    async def check(self, key: str) -> None:
        if self.limit <= 0:
            return
        async with self._lock:
            now = self._clock()
            hits = self._hits[key]
            while hits and now - hits[0] >= self.window:
                hits.popleft()
            if len(hits) >= self.limit:
                retry_after = math.ceil(self.window - (now - hits[0]))
                raise RateLimitError(retry_after_seconds=max(1, retry_after))
            hits.append(now)
            if len(self._hits) > 10_000:
                self._evict(now)

    def _evict(self, now: float) -> None:
        for key in [k for k, v in self._hits.items() if not v or now - v[-1] >= self.window]:
            del self._hits[key]


def client_key(request: Request, settings: Settings) -> str:
    api_key = request.headers.get("x-api-key")
    if api_key and api_key in settings.api_keys:
        return f"key:{api_key[-6:]}"
    if settings.trust_proxy_headers:
        forwarded = request.headers.get("x-forwarded-for")
        if forwarded:
            return f"ip:{forwarded.split(',')[0].strip()}"
    return f"ip:{request.client.host if request.client else 'unknown'}"
