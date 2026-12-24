"""Structured JSON logging with redaction of sensitive credentials and tokens."""

from __future__ import annotations

import json
import logging
import re
import sys
from datetime import UTC, datetime
from typing import Any

_REDACTED = "[REDACTED]"

_REDACT_PATTERNS: tuple[re.Pattern[str], ...] = (
    # Authorization headers
    re.compile(r"(?i)(Bearer\s+)[A-Za-z0-9._~+/=-]+"),
    re.compile(r"(?i)(X-API-Key['\"]?\s*[:=]\s*['\"]?)[A-Za-z0-9._~+/=-]+"),
    # Query parameters
    re.compile(r"(?i)([?&]token=)[^&\s\"']+"),
    re.compile(r"(?i)([?&]sig=)[^&\s\"']+"),
    # JSON / dict / key=value fields for sensitive keys
    re.compile(
        r"(?i)(['\"]?(?:authToken|auth_token|privateKey|private_key|linkCode|link_code|"
        r"password|api_token|SONOS_API_TOKEN)['\"]?\s*[:=]\s*['\"]?)[^'\"&,}\s]+"
    ),
)


def redact_sensitive(text: str) -> str:
    """Replace tokens, keys, signatures, and passwords in log text."""
    result = text
    for pattern in _REDACT_PATTERNS:
        result = pattern.sub(rf"\1{_REDACTED}", result)
    return result


class RedactionFilter(logging.Filter):
    """Logging filter that strips sensitive values from log messages and args."""

    def filter(self, record: logging.LogRecord) -> bool:
        try:
            rendered = record.getMessage()
            record.msg = redact_sensitive(rendered)
            record.args = ()
        except Exception:
            if isinstance(record.msg, str):
                record.msg = redact_sensitive(record.msg)
        return True


class JsonFormatter(logging.Formatter):
    """Minimal structured JSON log formatter."""

    def format(self, record: logging.LogRecord) -> str:
        payload: dict[str, Any] = {
            "ts": datetime.now(UTC).isoformat(),
            "level": record.levelname,
            "logger": record.name,
            "message": redact_sensitive(record.getMessage()),
        }
        if record.exc_info:
            payload["exception"] = redact_sensitive(self.formatException(record.exc_info))
        extra_fields = getattr(record, "extra_fields", None)
        if isinstance(extra_fields, dict):
            for key, value in extra_fields.items():
                payload[key] = redact_sensitive(str(value))
        return json.dumps(payload, ensure_ascii=False)


def configure_logging(level: str = "INFO") -> None:
    """Configure root and uvicorn loggers with JSON output and redaction filters."""
    root = logging.getLogger()
    root.setLevel(getattr(logging, level.upper(), logging.INFO))
    redactor = RedactionFilter()

    handler = logging.StreamHandler(sys.stdout)
    handler.setFormatter(JsonFormatter())
    handler.addFilter(redactor)

    root.handlers.clear()
    root.addHandler(handler)

    for uv_name in ("uvicorn", "uvicorn.error", "uvicorn.access"):
        uv_logger = logging.getLogger(uv_name)
        uv_logger.addFilter(redactor)
        for uv_handler in uv_logger.handlers:
            uv_handler.addFilter(redactor)
    # Suppress noisy access query strings containing tokens
    logging.getLogger("uvicorn.access").setLevel(logging.WARNING)
