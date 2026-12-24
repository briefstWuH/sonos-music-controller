"""Authentication, HMAC media signing, rate limiting, and SSRF/URL validators."""

from __future__ import annotations

import hashlib
import hmac
import ipaddress
import secrets
import socket
import threading
import time
from collections import defaultdict, deque
from collections.abc import Callable
from typing import Any
from urllib.parse import quote, urlencode, urlsplit

from fastapi import Request, WebSocket

from app.config import Settings
from app.errors import ApiError

_MEDIA_SIGNING_DOMAIN = b"sonos-music-controller-local-media-v1"
_EPHEMERAL_SECRET = secrets.token_bytes(32)
_METADATA_HOSTNAMES = frozenset(
    {
        "localhost",
        "localhost.localdomain",
        "metadata",
        "metadata.google.internal",
        "metadata.goog",
        "instance-data",
    }
)


def _derive_media_key(api_token: str) -> bytes:
    if api_token:
        return hmac.new(api_token.encode("utf-8"), _MEDIA_SIGNING_DOMAIN, hashlib.sha256).digest()
    return _EPHEMERAL_SECRET


def extract_api_token_from_headers_or_query(
    authorization: str | None,
    x_api_key: str | None,
    query_token: str | None,
) -> str | None:
    """Extract token from Bearer header, X-API-Key header, or ?token= query parameter."""
    if authorization:
        parts = authorization.strip().split(None, 1)
        if len(parts) == 2 and parts[0].lower() == "bearer" and parts[1].strip():
            return parts[1].strip()
    if x_api_key and x_api_key.strip():
        return x_api_key.strip()
    if query_token and query_token.strip():
        return query_token.strip()
    return None


def verify_api_token(provided: str | None, configured: str) -> None:
    """Constant-time token check; fails closed when configured token is empty."""
    if not configured:
        raise ApiError(
            503,
            "UNAUTHORIZED",
            "SONOS_API_TOKEN ist auf dem Server nicht konfiguriert.",
        )
    if not provided or not hmac.compare_digest(
        provided.encode("utf-8"), configured.encode("utf-8")
    ):
        raise ApiError(401, "UNAUTHORIZED", "Ungültiges oder fehlendes API-Token.")


def verify_request_token(request: Request, settings: Settings) -> None:
    """Authenticate an HTTP request via Authorization, X-API-Key, or ?token=."""
    provided = extract_api_token_from_headers_or_query(
        authorization=request.headers.get("authorization"),
        x_api_key=request.headers.get("x-api-key"),
        query_token=request.query_params.get("token"),
    )
    verify_api_token(provided, settings.SONOS_API_TOKEN)


def verify_websocket_token(websocket: WebSocket, settings: Settings) -> bool:
    """Return True if a WebSocket handshake presents a valid API token."""
    if not settings.SONOS_API_TOKEN:
        return False
    provided = extract_api_token_from_headers_or_query(
        authorization=websocket.headers.get("authorization"),
        x_api_key=websocket.headers.get("x-api-key"),
        query_token=websocket.query_params.get("token"),
    )
    return bool(
        provided
        and hmac.compare_digest(provided.encode("utf-8"), settings.SONOS_API_TOKEN.encode("utf-8"))
    )


def sign_media_url(
    track_id: str, settings: Settings, ttl_seconds: int | None = None
) -> tuple[int, str]:
    """Generate (exp, sig) HMAC-SHA256 parameters for a local media stream."""
    ttl = settings.SONOS_MEDIA_URL_TTL_SECONDS if ttl_seconds is None else ttl_seconds
    exp = int(time.time()) + max(1, int(ttl))
    message = f"{track_id}:{exp}".encode()
    key = _derive_media_key(settings.SONOS_API_TOKEN)
    sig = hmac.new(key, message, hashlib.sha256).hexdigest()
    return exp, sig


def build_signed_stream_url(track_id: str, settings: Settings) -> str:
    """Build LAN-reachable signed streaming URL for Sonos speakers."""
    exp, sig = sign_media_url(track_id, settings)
    safe_id = quote(track_id, safe="")
    query = urlencode({"exp": exp, "sig": sig})
    return f"{settings.lan_base_url}/api/v1/local-media/stream/{safe_id}?{query}"


def verify_media_signature(
    track_id: str, exp: int | None, sig: str | None, settings: Settings
) -> bool:
    """Verify HMAC-SHA256 signature and expiry for local media streaming."""
    if exp is None or not sig:
        return False
    if int(time.time()) > int(exp):
        return False
    message = f"{track_id}:{int(exp)}".encode()
    key = _derive_media_key(settings.SONOS_API_TOKEN)
    expected = hmac.new(key, message, hashlib.sha256).hexdigest()
    return hmac.compare_digest(sig.strip().lower(), expected)


class SlidingWindowRateLimiter:
    """Thread-safe in-memory sliding-window rate limiter keyed by client identifier."""

    def __init__(self, max_requests: int = 300, window_seconds: float = 60.0) -> None:
        self.max_requests = max(1, int(max_requests))
        self.window_seconds = max(0.1, float(window_seconds))
        self._hits: dict[str, deque[float]] = defaultdict(deque)
        self._lock = threading.Lock()

    def allow(self, key: str, now: float | None = None) -> bool:
        ts = time.monotonic() if now is None else now
        cutoff = ts - self.window_seconds
        with self._lock:
            bucket = self._hits[key]
            while bucket and bucket[0] <= cutoff:
                bucket.popleft()
            if len(bucket) >= self.max_requests:
                return False
            bucket.append(ts)
            # Periodic light cleanup to prevent unbounded key growth
            if len(self._hits) > 4096:
                stale = [k for k, dq in self._hits.items() if not dq or dq[-1] <= cutoff]
                for k in stale:
                    del self._hits[k]
            return True


def validate_ip_address(value: str) -> str:
    """Validate IPv4/IPv6 literal and return canonical string representation."""
    candidate = (value or "").strip()
    try:
        parsed = ipaddress.ip_address(candidate)
    except ValueError as exc:
        raise ApiError(422, "VALIDATION_ERROR", f"Ungültige IP-Adresse: {candidate}") from exc
    if parsed.is_unspecified or parsed.is_multicast:
        raise ApiError(422, "VALIDATION_ERROR", f"Nicht erlaubte IP-Adresse: {candidate}")
    return str(parsed)


def _is_forbidden_external_ip(ip_obj: ipaddress.IPv4Address | ipaddress.IPv6Address) -> bool:
    return (
        ip_obj.is_private
        or ip_obj.is_loopback
        or ip_obj.is_link_local
        or ip_obj.is_multicast
        or ip_obj.is_reserved
        or ip_obj.is_unspecified
    )


def _default_resolver(hostname: str) -> list[str]:
    infos = socket.getaddrinfo(hostname, None, type=socket.SOCK_STREAM)
    return list({info[4][0] for info in infos if info and info[4]})


def _host_matches_allowlist(host: str, allowlist: tuple[str, ...]) -> bool:
    candidate = host.lower().rstrip(".")
    for pattern in allowlist:
        rule = pattern.lower().rstrip(".")
        if not rule:
            continue
        if rule.startswith("*."):
            suffix = rule[1:]  # ".example.com"
            if candidate.endswith(suffix) and candidate != suffix[1:]:
                return True
        elif candidate == rule:
            return True
    return False


def validate_external_stream_url(
    url: str,
    *,
    resolver: Callable[[str], list[str]] | None = None,
) -> str:
    """Validate an external HTTP/HTTPS URL, blocking unsafe schemes and internal/metadata hosts."""
    candidate = (url or "").strip()
    if not candidate or len(candidate) > 2048:
        raise ApiError(400, "INVALID_STREAM_URL", "Ungültige Stream-URL.")
    parsed = urlsplit(candidate)
    scheme = parsed.scheme.lower()
    if scheme not in {"http", "https"}:
        raise ApiError(400, "INVALID_STREAM_URL", "Nur http:// und https:// URLs sind erlaubt.")
    if parsed.username or parsed.password:
        raise ApiError(400, "INVALID_STREAM_URL", "URLs mit Zugangsdaten sind nicht erlaubt.")
    host = (parsed.hostname or "").strip().lower().rstrip(".")
    if not host:
        raise ApiError(400, "INVALID_STREAM_URL", "Stream-URL enthält keinen Hostnamen.")
    if host in _METADATA_HOSTNAMES:
        raise ApiError(400, "INVALID_STREAM_URL", "Interne/Metadaten-Hosts sind nicht erlaubt.")

    # Direct IP literal check
    try:
        ip_obj = ipaddress.ip_address(host)
    except ValueError:
        ip_obj = None

    if ip_obj is not None:
        if _is_forbidden_external_ip(ip_obj):
            raise ApiError(400, "INVALID_STREAM_URL", "Interne IP-Adressen sind nicht erlaubt.")
        return candidate

    lookup = resolver or _default_resolver
    try:
        resolved_ips = lookup(host)
    except OSError as exc:
        raise ApiError(400, "INVALID_STREAM_URL", f"Host nicht auflösbar: {host}") from exc
    if not resolved_ips:
        raise ApiError(400, "INVALID_STREAM_URL", f"Host nicht auflösbar: {host}")
    for raw_ip in resolved_ips:
        try:
            addr = ipaddress.ip_address(raw_ip)
        except ValueError as exc:
            raise ApiError(
                400, "INVALID_STREAM_URL", f"Ungültige Ziel-IP für Host: {host}"
            ) from exc
        if _is_forbidden_external_ip(addr):
            raise ApiError(
                400,
                "INVALID_STREAM_URL",
                "URL zeigt auf eine interne oder gesperrte IP-Adresse.",
            )
    return candidate


def validate_artwork_url(
    url: str,
    *,
    allowed_speaker_ips: set[str],
    allowed_hosts: tuple[str, ...],
    resolver: Callable[[str], list[str]] | None = None,
) -> tuple[str, bool]:
    """Validate an artwork URL for SSRF safety.

    Returns (validated_url, is_speaker_url).
    Allows:
    - Known Sonos speaker LAN IPs on port 1400 with path starting with /getaa
    - Allowlisted external HTTPS image hosts whose DNS resolves to public IPs only.
    """
    candidate = (url or "").strip()
    if not candidate or len(candidate) > 2048:
        raise ApiError(400, "VALIDATION_ERROR", "Ungültige Cover-URL.")
    parsed = urlsplit(candidate)
    scheme = parsed.scheme.lower()
    if scheme not in {"http", "https"}:
        raise ApiError(400, "VALIDATION_ERROR", "Nur http/https Cover-URLs sind erlaubt.")
    if parsed.username or parsed.password:
        raise ApiError(400, "VALIDATION_ERROR", "Cover-URLs mit Zugangsdaten sind nicht erlaubt.")
    host = (parsed.hostname or "").strip().lower().rstrip(".")
    if not host:
        raise ApiError(400, "VALIDATION_ERROR", "Cover-URL enthält keinen Hostnamen.")
    if host in _METADATA_HOSTNAMES:
        raise ApiError(403, "UNAUTHORIZED", "Cover-Host ist nicht erlaubt.")

    # Check known Sonos speaker album art endpoint (e.g. http://192.168.1.50:1400/getaa?...)
    port = parsed.port
    if host in allowed_speaker_ips:
        if port == 1400 and parsed.path.startswith("/getaa"):
            return candidate, True
        raise ApiError(403, "UNAUTHORIZED", "Für Sonos-Geräte ist nur Port 1400 /getaa* erlaubt.")

    # Non-speaker URLs must be HTTPS on default port and match allowlist
    if scheme != "https":
        raise ApiError(403, "UNAUTHORIZED", "Externe Cover-URLs müssen HTTPS verwenden.")
    if port not in (None, 443):
        raise ApiError(403, "UNAUTHORIZED", "Nicht erlaubter Port für externe Cover-URL.")
    if not _host_matches_allowlist(host, allowed_hosts):
        raise ApiError(403, "UNAUTHORIZED", f"Cover-Host nicht auf der Allowlist: {host}")

    # Block IP literals and DNS resolution to private/loopback/link-local/metadata IPs
    try:
        ip_obj = ipaddress.ip_address(host)
    except ValueError:
        ip_obj = None
    if ip_obj is not None:
        if _is_forbidden_external_ip(ip_obj):
            raise ApiError(403, "UNAUTHORIZED", "Interne Cover-IP nicht erlaubt.")
        return candidate, False

    lookup = resolver or _default_resolver
    try:
        resolved_ips = lookup(host)
    except OSError as exc:
        raise ApiError(502, "UPNP_ERROR", f"Cover-Host nicht auflösbar: {host}") from exc
    if not resolved_ips:
        raise ApiError(502, "UPNP_ERROR", f"Cover-Host nicht auflösbar: {host}")
    for raw_ip in resolved_ips:
        addr = ipaddress.ip_address(raw_ip)
        if _is_forbidden_external_ip(addr):
            raise ApiError(403, "UNAUTHORIZED", "Cover-Host zeigt auf eine interne IP-Adresse.")
    return candidate, False


def wrap_artwork_url(raw_url: Any) -> str | None:
    """Normalize raw artwork value (str or dict) and wrap HTTP(S) URLs via /api/v1/artwork."""
    normalized = normalize_artwork_value(raw_url)
    if not normalized:
        return None
    if normalized.startswith("/api/v1/"):
        return normalized
    if normalized.startswith("/getaa"):
        return None
    parsed = urlsplit(normalized)
    if parsed.scheme.lower() in {"http", "https"} and parsed.hostname:
        return f"/api/v1/artwork?url={quote(normalized, safe='')}"
    return None


def normalize_artwork_value(raw_url: Any) -> str | None:
    """Handle SoCo SMAPI album_art_uri dicts ({'#text': ...}) and plain strings."""
    if raw_url is None:
        return None
    if isinstance(raw_url, dict):
        text = raw_url.get("#text") or raw_url.get("text") or raw_url.get("url")
        return str(text).strip() or None if text else None
    if isinstance(raw_url, str):
        cleaned = raw_url.strip()
        return cleaned or None
    return str(raw_url).strip() or None


def make_speaker_artwork_url(speaker_ip: str, raw_art: str | None) -> str | None:
    """Convert relative Sonos /getaa... artwork paths into absolute URLs before proxying."""
    cleaned = normalize_artwork_value(raw_art)
    if not cleaned:
        return None
    if cleaned.startswith("/"):
        if cleaned.startswith("/api/v1/"):
            return cleaned
        return f"http://{speaker_ip}:1400{cleaned}"
    return cleaned
