import os
import unittest
from unittest.mock import AsyncMock, MagicMock, patch

from fastapi.testclient import TestClient

from main import app, rate_limiter


class ElevenLabsProxyTests(unittest.TestCase):
    def setUp(self) -> None:
        rate_limiter._buckets.clear()
        self.client = TestClient(app)

    def test_health_reports_unconfigured_when_env_missing(self) -> None:
        with patch.dict(os.environ, {}, clear=True):
            res = self.client.get("/health")
            self.assertEqual(res.status_code, 200)
            self.assertEqual(res.json(), {"status": "ok", "configured": "false"})

    def test_tts_rejects_missing_auth(self) -> None:
        with patch.dict(os.environ, {"PROXY_AUTH_TOKEN": "secret-token", "ELEVENLABS_API_KEY": "el-key"}):
            res = self.client.post("/v1/tts", json={"text": "Hello"})
            self.assertEqual(res.status_code, 401)

    def test_tts_rejects_wrong_token(self) -> None:
        with patch.dict(os.environ, {"PROXY_AUTH_TOKEN": "secret-token", "ELEVENLABS_API_KEY": "el-key"}):
            res = self.client.post(
                "/v1/tts",
                headers={"Authorization": "Bearer wrong-token"},
                json={"text": "Hello"},
            )
            self.assertEqual(res.status_code, 401)

    def test_tts_rejects_oversized_text(self) -> None:
        with patch.dict(os.environ, {"PROXY_AUTH_TOKEN": "secret-token", "ELEVENLABS_API_KEY": "el-key"}):
            res = self.client.post(
                "/v1/tts",
                headers={"Authorization": "Bearer secret-token"},
                json={"text": "a" * 2000},
            )
            self.assertEqual(res.status_code, 422)

    def test_tts_success_with_mocked_upstream(self) -> None:
        mock_response = MagicMock()
        mock_response.status_code = 200
        mock_response.content = b"FAKE_MP3_BYTES"

        mock_client = AsyncMock()
        mock_client.post.return_value = mock_response
        mock_client.__aenter__.return_value = mock_client
        mock_client.__aexit__.return_value = None

        with patch.dict(os.environ, {"PROXY_AUTH_TOKEN": "secret-token", "ELEVENLABS_API_KEY": "el-key"}):
            with patch("main.httpx.AsyncClient", return_value=mock_client):
                res = self.client.post(
                    "/v1/tts",
                    headers={"Authorization": "Bearer secret-token"},
                    json={"text": "Hello from Mnemo", "voice_id": "cjVigY5qzO86Huf0OWal"},
                )

        self.assertEqual(res.status_code, 200)
        self.assertEqual(res.content, b"FAKE_MP3_BYTES")
        self.assertTrue(res.headers["content-type"].startswith("audio/mpeg"))

    def test_conversation_token_with_mocked_upstream(self) -> None:
        mock_response = MagicMock()
        mock_response.status_code = 200
        mock_response.json.return_value = {"token": "conv_tok_123"}

        mock_client = AsyncMock()
        mock_client.get.return_value = mock_response
        mock_client.__aenter__.return_value = mock_client
        mock_client.__aexit__.return_value = None

        with patch.dict(os.environ, {"PROXY_AUTH_TOKEN": "secret-token", "ELEVENLABS_API_KEY": "el-key"}):
            with patch("main.httpx.AsyncClient", return_value=mock_client):
                res = self.client.post(
                    "/v1/convai/conversation-token",
                    headers={"Authorization": "Bearer secret-token"},
                    json={"agent_id": "agent_2701m8r6p4gae8xa1ksabq0nnktd"},
                )

        self.assertEqual(res.status_code, 200)
        self.assertEqual(res.json(), {"token": "conv_tok_123"})

    def test_stt_success_with_mocked_upstream(self) -> None:
        mock_response = MagicMock()
        mock_response.status_code = 200
        mock_response.json.return_value = {"text": "Call Dad"}

        mock_client = AsyncMock()
        mock_client.post.return_value = mock_response
        mock_client.__aenter__.return_value = mock_client
        mock_client.__aexit__.return_value = None

        with patch.dict(os.environ, {"PROXY_AUTH_TOKEN": "secret-token", "ELEVENLABS_API_KEY": "el-key"}):
            with patch("main.httpx.AsyncClient", return_value=mock_client):
                res = self.client.post(
                    "/v1/stt",
                    headers={"Authorization": "Bearer secret-token"},
                    files={"file": ("speech.wav", b"RIFF0000WAVEfmt ", "audio/wav")},
                    data={"model_id": "scribe_v2", "language_code": "en"},
                )

        self.assertEqual(res.status_code, 200)
        self.assertEqual(res.json(), {"text": "Call Dad"})


if __name__ == "__main__":
    unittest.main()
