"""In-memory sliding-window rate limiter keyed by client IP (and API key, when one is used).

Good for a single instance. When running several replicas, put a shared limiter (API gateway, Redis) in front.
"""

import asyncio
import hashlib
import ipaddress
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


def key_id(api_key: str) -> str:
    """Short, stable id for an API key: never the key itself, and unique per key (unlike its last characters)."""
    return hashlib.sha256(api_key.encode()).hexdigest()[:12]


def client_ip(request: Request, settings: Settings) -> str:
    """The caller's IP address.

    Without trusted proxies this is the TCP peer. Behind ``TRUSTED_PROXY_HOPS`` proxies, each proxy appends the
    address it received the request from to ``X-Forwarded-For``, so the client is the N-th entry from the right.
    Entries further left were written by the client and can be anything, so they are never used.
    """
    peer = request.client.host if request.client else "unknown"
    hops = settings.trusted_proxy_hops
    if hops <= 0:
        return peer
    forwarded = [part.strip() for header in request.headers.getlist("x-forwarded-for") for part in header.split(",")]
    forwarded = [part for part in forwarded if part]
    if len(forwarded) < hops:
        # The request didn't come through all of our proxies; don't trust any of the header.
        return peer
    candidate = forwarded[-hops]
    try:
        return str(ipaddress.ip_address(candidate))
    except ValueError:
        return peer


def client_key(request: Request, settings: Settings) -> str:
    """Rate-limit bucket for one user.

    A valid API key identifies the client *app*, which every install shares, so it is combined with the user's IP:
    users of the same app don't share a bucket, and the same IP using two apps (keys) gets one bucket per app.
    """
    ip = client_ip(request, settings)
    api_key = request.headers.get("x-api-key")
    if api_key and api_key in settings.api_keys:
        return f"key:{key_id(api_key)}:ip:{ip}"
    return f"ip:{ip}"


def api_key_bucket(request: Request, settings: Settings) -> str | None:
    """Bucket shared by every user of one API key (for the optional per-key cost cap), or None without a valid key."""
    api_key = request.headers.get("x-api-key")
    if api_key and api_key in settings.api_keys:
        return f"key:{key_id(api_key)}"
    return None
