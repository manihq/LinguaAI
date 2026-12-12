"""Rate-limit bucketing: per user (API key + IP), the per-key cap, and X-Forwarded-For spoofing."""

import pytest
from starlette.requests import Request

from tests.conftest import make_settings
from app.middleware.rate_limit import api_key_bucket, client_ip, client_key, key_id

URL = "/api/v1/translate"
VALID = {"text": "How are you?", "source_language": "English", "target_language": "Tamil"}
APP_KEY = "linguaai-android-key-1234567890"


def make_request(peer: str = "10.0.0.9", headers: dict[str, str] | list[tuple[str, str]] | None = None) -> Request:
    items = headers.items() if isinstance(headers, dict) else (headers or [])
    return Request(
        {
            "type": "http",
            "method": "POST",
            "path": URL,
            "headers": [(k.lower().encode(), v.encode()) for k, v in items],
            "client": (peer, 50000),
        }
    )


# ---- Issue #1: one bucket per user, not per app ----


def test_same_api_key_from_different_ips_gets_separate_buckets():
    settings = make_settings(app_api_keys=APP_KEY)
    a = client_key(make_request("203.0.113.1", {"X-API-Key": APP_KEY}), settings)
    b = client_key(make_request("203.0.113.2", {"X-API-Key": APP_KEY}), settings)
    assert a != b


def test_bucket_uses_a_hash_of_the_full_key_never_the_key_or_its_suffix():
    first, second = "aaaaaaaa-shared", "bbbbbbbb-shared"  # same last characters
    settings = make_settings(app_api_keys=f"{first},{second}")
    key_a = client_key(make_request(headers={"X-API-Key": first}), settings)
    key_b = client_key(make_request(headers={"X-API-Key": second}), settings)
    assert key_a != key_b
    assert first not in key_a and "shared" not in key_a
    assert key_id(first) == key_id(first) and len(key_id(first)) == 12


def test_invalid_or_missing_key_buckets_by_ip_only():
    settings = make_settings(app_api_keys=APP_KEY)
    assert client_key(make_request("198.51.100.7", {"X-API-Key": "wrong"}), settings) == "ip:198.51.100.7"
    assert client_key(make_request("198.51.100.7"), settings) == "ip:198.51.100.7"
    assert api_key_bucket(make_request(headers={"X-API-Key": "wrong"}), settings) is None


def test_users_of_one_app_do_not_use_up_each_others_limit(build_client):
    client = build_client(app_api_keys=APP_KEY, rate_limit_per_minute=1, trusted_proxy_hops=1)

    def post(ip: str):
        return client.post(URL, json=VALID, headers={"X-API-Key": APP_KEY, "X-Forwarded-For": ip})

    assert post("203.0.113.1").status_code == 200
    assert post("203.0.113.2").status_code == 200, "a second user of the same app is not limited by the first"
    assert post("203.0.113.1").status_code == 429


def test_per_key_cap_limits_all_users_of_one_key_together(build_client):
    client = build_client(app_api_keys=APP_KEY, rate_limit_per_minute=10, rate_limit_per_key_per_minute=2, trusted_proxy_hops=1)

    def post(ip: str):
        return client.post(URL, json=VALID, headers={"X-API-Key": APP_KEY, "X-Forwarded-For": ip})

    assert post("203.0.113.1").status_code == 200
    assert post("203.0.113.2").status_code == 200
    response = post("203.0.113.3")
    assert response.status_code == 429
    assert response.json()["error"]["code"] == "RATE_LIMIT_EXCEEDED"


def test_per_key_cap_is_off_by_default(build_client):
    client = build_client(app_api_keys=APP_KEY, rate_limit_per_minute=1, trusted_proxy_hops=1)
    for i in range(5):
        response = client.post(URL, json=VALID, headers={"X-API-Key": APP_KEY, "X-Forwarded-For": f"203.0.113.{i}"})
        assert response.status_code == 200


# ---- Issue #2: X-Forwarded-For can't be used to pick a bucket ----


def test_forwarded_header_is_ignored_without_trusted_proxies():
    settings = make_settings()
    assert client_ip(make_request("10.0.0.9", {"X-Forwarded-For": "1.2.3.4"}), settings) == "10.0.0.9"


def test_one_trusted_proxy_uses_the_right_most_entry_not_the_client_supplied_one():
    settings = make_settings(trusted_proxy_hops=1)
    # The client sent "X-Forwarded-For: 6.6.6.6"; our proxy appended the real address.
    request = make_request("10.0.0.2", {"X-Forwarded-For": "6.6.6.6, 203.0.113.50"})
    assert client_ip(request, settings) == "203.0.113.50"


def test_two_trusted_proxies_count_from_the_right():
    settings = make_settings(trusted_proxy_hops=2)
    request = make_request("10.0.0.3", {"X-Forwarded-For": "6.6.6.6, 203.0.113.50, 10.0.0.2"})
    assert client_ip(request, settings) == "203.0.113.50"


def test_multiple_forwarded_headers_are_read_as_one_list():
    settings = make_settings(trusted_proxy_hops=1)
    request = make_request("10.0.0.2", [("X-Forwarded-For", "6.6.6.6"), ("X-Forwarded-For", "203.0.113.50")])
    assert client_ip(request, settings) == "203.0.113.50"


@pytest.mark.parametrize(
    ("header", "hops"),
    [(None, 1), ("", 1), ("not-an-ip", 1), ("203.0.113.50, garbage", 1), ("203.0.113.50", 2)],
)
def test_missing_short_or_invalid_header_falls_back_to_the_peer(header, hops):
    settings = make_settings(trusted_proxy_hops=hops)
    headers = {"X-Forwarded-For": header} if header is not None else None
    assert client_ip(make_request("10.0.0.2", headers), settings) == "10.0.0.2"


def test_ipv6_addresses_are_normalised():
    settings = make_settings(trusted_proxy_hops=1)
    request = make_request("10.0.0.2", {"X-Forwarded-For": "2001:DB8::0001"})
    assert client_ip(request, settings) == "2001:db8::1"


def test_spoofed_forwarded_headers_do_not_escape_the_limit(build_client):
    client = build_client(rate_limit_per_minute=2, trusted_proxy_hops=1)
    # Every request claims a new client address on the left; the proxy-added address on the right is the same.
    statuses = [
        client.post(URL, json=VALID, headers={"X-Forwarded-For": f"6.6.6.{i}, 203.0.113.50"}).status_code for i in range(3)
    ]
    assert statuses == [200, 200, 429]


def test_spoofing_without_trusted_proxies_does_not_help_either(build_client):
    client = build_client(rate_limit_per_minute=1)
    assert client.post(URL, json=VALID, headers={"X-Forwarded-For": "6.6.6.1"}).status_code == 200
    assert client.post(URL, json=VALID, headers={"X-Forwarded-For": "6.6.6.2"}).status_code == 429


def test_legacy_trust_proxy_headers_means_one_hop():
    assert make_settings(trust_proxy_headers=True).trusted_proxy_hops == 1
    assert make_settings(trust_proxy_headers=True, trusted_proxy_hops=2).trusted_proxy_hops == 2
    assert make_settings().trusted_proxy_hops == 0
