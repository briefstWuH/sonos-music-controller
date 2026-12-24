"""Application configuration loaded from environment variables and config.env."""

from __future__ import annotations

from pathlib import Path

from pydantic import Field, field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict

DEFAULT_CONFIG_DIR = Path.home() / ".config" / "sonos-music-controller"
DEFAULT_CONFIG_ENV = DEFAULT_CONFIG_DIR / "config.env"

DEFAULT_ALLOWED_ARTWORK_HOSTS = (
    "m.media-amazon.com,"
    "ssl-images-amazon.com,"
    "*.ssl-images-amazon.com,"
    "images-na.ssl-images-amazon.com,"
    "images-eu.ssl-images-amazon.com,"
    "*.media-amazon.com,"
    "cdn-profiles.tunein.com,"
    "*.radiotime.com,"
    "*.tunein.com,"
    "i.scdn.co,"
    "*.scdn.co,"
    "*.mzstatic.com,"
    "*.dzcdn.net,"
    "*.sndcdn.com"
)


class Settings(BaseSettings):
    """Runtime settings for Sonos Music Controller backend."""

    model_config = SettingsConfigDict(
        env_file=str(DEFAULT_CONFIG_ENV),
        env_file_encoding="utf-8",
        case_sensitive=True,
        extra="ignore",
    )

    SONOS_HOST: str = "0.0.0.0"
    SONOS_PORT: int = 8780
    SONOS_API_TOKEN: str = ""
    SONOS_CONFIG_DIR: Path = Field(default_factory=lambda: DEFAULT_CONFIG_DIR)
    SONOS_DB_PATH: Path = Field(default_factory=lambda: DEFAULT_CONFIG_DIR / "state.db")
    SONOS_LOCAL_MEDIA_DIR: Path = Field(default_factory=lambda: Path.home() / "Music")
    SONOS_DEFAULT_SPEAKER_IP: str = ""
    SONOS_LAN_HOST: str = "127.0.0.1"
    SONOS_APK_PATH: Path = Field(
        default_factory=lambda: Path(__file__).resolve().parents[2]
        / "deployment"
        / "artifacts"
        / "sonos-music-controller.apk"
    )
    SONOS_ALLOWED_ARTWORK_HOSTS: str = DEFAULT_ALLOWED_ARTWORK_HOSTS

    # Operational tuning
    SONOS_CALL_TIMEOUT_SECONDS: float = 10.0
    SONOS_DISCOVERY_TIMEOUT_SECONDS: int = 4
    SONOS_MEDIA_URL_TTL_SECONDS: int = 3600
    SONOS_RATE_LIMIT_REQUESTS: int = 300
    SONOS_RATE_LIMIT_WINDOW_SECONDS: float = 60.0
    SONOS_ENABLE_UPNP_EVENTS: bool = True
    SONOS_ENABLE_BACKGROUND_POLLING: bool = True
    SONOS_LOG_LEVEL: str = "INFO"
    APP_VERSION: str = "1.0.0"

    @field_validator(
        "SONOS_CONFIG_DIR",
        "SONOS_DB_PATH",
        "SONOS_LOCAL_MEDIA_DIR",
        "SONOS_APK_PATH",
        mode="before",
    )
    @classmethod
    def _expand_path(cls, value: str | Path) -> Path:
        return Path(str(value)).expanduser()

    @property
    def allowed_artwork_hosts(self) -> tuple[str, ...]:
        return tuple(
            host.strip().lower()
            for host in self.SONOS_ALLOWED_ARTWORK_HOSTS.split(",")
            if host.strip()
        )

    @property
    def lan_base_url(self) -> str:
        return f"http://{self.SONOS_LAN_HOST}:{self.SONOS_PORT}"
