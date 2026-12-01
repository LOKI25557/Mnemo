import hmac
import logging
import os
import re
import time
from collections import defaultdict, deque
from typing import Deque, Dict, Optional

import httpx
from fastapi import Depends, FastAPI, File, Form, Header, HTTPException, Request, Response, UploadFile, status
from pydantic import BaseModel, Field, field_validator

# Zero sensitive body logging: configure minimalist operational logger
logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
logger = logging.getLogger("mnemo_elevenlabs_proxy")

ELEVENLABS_BASE_URL = "https://api.elevenlabs.io"
ALLOWED_TTS_MODELS = {
    "eleven_flash_v2_5",
    "eleven_multilingual_v2",
    "eleven_turbo_v2_5",
}
ALLOWED_OUTPUT_FORMATS = {
    "mp3_44100_128",
    "mp3_44100_64",
    "pcm_16000",
    "pcm_22050",
}
VOICE_ID_PATTERN = re.compile(r"^[A-Za-z0-9_-]{8,64}$")
AGENT_ID_PATTERN = re.compile(r"^[A-Za-z0-9_-]{8,96}$")

MAX_TEXT_CHARS = int(os.getenv("MAX_TTS_TEXT_CHARS", "1500"))
RATE_LIMIT_REQUESTS = int(os.getenv("RATE_LIMIT_REQUESTS", "30"))
RATE_LIMIT_WINDOW_SECONDS = int(os.getenv("RATE_LIMIT_WINDOW_SECONDS", "60"))
REQUEST_TIMEOUT_SECONDS = float(os.getenv("ELEVENLABS_TIMEOUT_SECONDS", "15.0"))

app = FastAPI(
    title="Mnemo ElevenLabs Authenticated Voice Proxy",
    version="1.0.0",
    docs_url=None,
    redoc_url=None,
)


class SlidingWindowRateLimiter:
    def __init__(self, max_requests: int, window_seconds: int) -> None:
        self.max_requests = max_requests
        self.window_seconds = window_seconds
        self._buckets: Dict[str, Deque[float]] = defaultdict(deque)

    def allow(self, key: str) -> bool:
        now = time.monotonic()
        bucket = self._buckets[key]
        cutoff = now - self.window_seconds
        while bucket and bucket[0] < cutoff:
            bucket.popleft()
        if len(bucket) >= self.max_requests:
            return False
        bucket.append(now)
        return True


rate_limiter = SlidingWindowRateLimiter(RATE_LIMIT_REQUESTS, RATE_LIMIT_WINDOW_SECONDS)


class TtsRequest(BaseModel):
    text: str = Field(..., min_length=1, max_length=MAX_TEXT_CHARS)
    voice_id: str = Field(default="cjVigY5qzO86Huf0OWal")
    model_id: str = Field(default="eleven_flash_v2_5")
    output_format: str = Field(default="mp3_44100_128")
    speed: float = Field(default=1.0, ge=0.7, le=1.2)

    @field_validator("text")
    @classmethod
    def validate_text_not_blank(cls, value: str) -> str:
        stripped = value.strip()
        if not stripped:
            raise ValueError("text cannot be blank")
        return stripped

    @field_validator("voice_id")
    @classmethod
    def validate_voice_id(cls, value: str) -> str:
        if not VOICE_ID_PATTERN.match(value):
            raise ValueError("invalid voice_id format")
        return value

    @field_validator("model_id")
    @classmethod
    def validate_model_id(cls, value: str) -> str:
        if value not in ALLOWED_TTS_MODELS:
            raise ValueError("unsupported model_id")
        return value

    @field_validator("output_format")
    @classmethod
    def validate_output_format(cls, value: str) -> str:
        if value not in ALLOWED_OUTPUT_FORMATS:
            raise ValueError("unsupported output_format")
        return value


class ConversationTokenRequest(BaseModel):
    agent_id: str = Field(default="agent_2701m8r6p4gae8xa1ksabq0nnktd")

    @field_validator("agent_id")
    @classmethod
    def validate_agent_id(cls, value: str) -> str:
        if not AGENT_ID_PATTERN.match(value):
            raise ValueError("invalid agent_id format")
        return value


def verify_bearer_token(
    request: Request,
    authorization: Optional[str] = Header(default=None),
) -> str:
    expected_token = os.getenv("PROXY_AUTH_TOKEN", "").strip()
    if not expected_token:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Proxy authentication is not configured.",
        )

    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Missing or invalid Bearer token.",
        )

    provided_token = authorization.removeprefix("Bearer ").strip()
    if not hmac.compare_digest(provided_token, expected_token):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Unauthorized.",
        )

    client_host = request.client.host if request.client else "unknown"
    if not rate_limiter.allow(client_host):
        raise HTTPException(
            status_code=status.HTTP_429_TOO_MANY_REQUESTS,
            detail="Rate limit exceeded.",
        )
    return client_host


def _get_elevenlabs_api_key() -> str:
    api_key = os.getenv("ELEVENLABS_API_KEY", "").strip()
    if not api_key:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="ElevenLabs API credentials are not configured on server.",
        )
    return api_key


@app.get("/health")
async def health() -> Dict[str, str]:
    configured = bool(os.getenv("ELEVENLABS_API_KEY", "").strip()) and bool(
        os.getenv("PROXY_AUTH_TOKEN", "").strip()
    )
    return {
        "status": "ok",
        "configured": "true" if configured else "false",
    }


@app.post("/v1/tts")
async def synthesize_tts(
    body: TtsRequest,
    _client: str = Depends(verify_bearer_token),
) -> Response:
    api_key = _get_elevenlabs_api_key()
    url = f"{ELEVENLABS_BASE_URL}/v1/text-to-speech/{body.voice_id}"
    headers = {
        "xi-api-key": api_key,
        "Content-Type": "application/json",
        "Accept": "audio/mpeg",
    }
    payload = {
        "text": body.text,
        "model_id": body.model_id,
        "voice_settings": {
            "stability": 0.5,
            "similarity_boost": 0.75,
            "speed": body.speed,
        },
    }

    try:
        async with httpx.AsyncClient(timeout=REQUEST_TIMEOUT_SECONDS) as client:
            upstream = await client.post(
                url,
                params={"output_format": body.output_format},
                headers=headers,
                json=payload,
            )
    except httpx.TimeoutException:
        raise HTTPException(
            status_code=status.HTTP_504_GATEWAY_TIMEOUT,
            detail="Voice provider timed out.",
        )
    except httpx.RequestError:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY,
            detail="Unable to reach voice provider.",
        )

    if upstream.status_code >= 400:
        logger.warning("Upstream TTS status=%d chars=%d", upstream.status_code, len(body.text))
        if upstream.status_code in (401, 403):
            raise HTTPException(status_code=status.HTTP_502_BAD_GATEWAY, detail="Upstream authentication failed.")
        if upstream.status_code == 429:
            raise HTTPException(status_code=status.HTTP_429_TOO_MANY_REQUESTS, detail="Voice quota exceeded.")
        if upstream.status_code == 404:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Voice ID not found.")
        raise HTTPException(status_code=status.HTTP_502_BAD_GATEWAY, detail="Upstream voice synthesis failed.")

    logger.info("TTS synthesized status=200 chars=%d bytes=%d", len(body.text), len(upstream.content))
    media_type = "audio/mpeg" if body.output_format.startswith("mp3") else "application/octet-stream"
    return Response(content=upstream.content, media_type=media_type)


@app.post("/v1/convai/conversation-token")
async def create_conversation_token(
    body: ConversationTokenRequest,
    _client: str = Depends(verify_bearer_token),
) -> Dict[str, str]:
    api_key = _get_elevenlabs_api_key()
    url = f"{ELEVENLABS_BASE_URL}/v1/convai/conversation/token"

    try:
        async with httpx.AsyncClient(timeout=REQUEST_TIMEOUT_SECONDS) as client:
            upstream = await client.get(
                url,
                params={"agent_id": body.agent_id},
                headers={"xi-api-key": api_key},
            )
    except httpx.TimeoutException:
        raise HTTPException(status_code=status.HTTP_504_GATEWAY_TIMEOUT, detail="Token request timed out.")
    except httpx.RequestError:
        raise HTTPException(status_code=status.HTTP_502_BAD_GATEWAY, detail="Unable to reach ElevenLabs.")

    if upstream.status_code >= 400:
        logger.warning("Upstream token request status=%d", upstream.status_code)
        raise HTTPException(status_code=status.HTTP_502_BAD_GATEWAY, detail="Failed to issue conversation token.")

    data = upstream.json()
    token = data.get("token")
    if not token:
        raise HTTPException(status_code=status.HTTP_502_BAD_GATEWAY, detail="Malformed token response.")

    logger.info("Issued short-lived ConvAI conversation token for agent")
    return {"token": token}


@app.post("/v1/stt")
async def transcribe_speech(
    file: UploadFile = File(...),
    model_id: str = Form(default="scribe_v2"),
    language_code: str = Form(default="en"),
    _client: str = Depends(verify_bearer_token),
) -> Dict[str, str]:
    api_key = _get_elevenlabs_api_key()
    audio_bytes = await file.read()
    if not audio_bytes or len(audio_bytes) > 10 * 1024 * 1024:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Audio upload must be between 1 byte and 10 MB.",
        )

    url = f"{ELEVENLABS_BASE_URL}/v1/speech-to-text"
    try:
        async with httpx.AsyncClient(timeout=REQUEST_TIMEOUT_SECONDS) as client:
            upstream = await client.post(
                url,
                headers={"xi-api-key": api_key},
                data={"model_id": model_id, "language_code": language_code},
                files={"file": (file.filename or "audio.wav", audio_bytes, file.content_type or "audio/wav")},
            )
    except httpx.TimeoutException:
        raise HTTPException(status_code=status.HTTP_504_GATEWAY_TIMEOUT, detail="STT request timed out.")
    except httpx.RequestError:
        raise HTTPException(status_code=status.HTTP_502_BAD_GATEWAY, detail="Unable to reach ElevenLabs STT.")

    if upstream.status_code >= 400:
        logger.warning("Upstream STT status=%d", upstream.status_code)
        raise HTTPException(status_code=status.HTTP_502_BAD_GATEWAY, detail="Upstream speech transcription failed.")

    data = upstream.json()
    return {"text": str(data.get("text", "")).strip()}
