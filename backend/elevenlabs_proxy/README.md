# Mnemo ElevenLabs Authenticated Voice Proxy

Minimal stateless FastAPI proxy for secure ElevenLabs TTS and private Conversational AI token issuance.

## Security Design
- API key (`ELEVENLABS_API_KEY`) is read strictly from environment variables and never embedded in Android APKs.
- All `/v1/*` endpoints require a constant-time verified `Authorization: Bearer <PROXY_AUTH_TOKEN>` header.
- Input validation enforces strict text length limits, allowlisted models, and valid voice/agent IDs.
- Sliding-window per-client rate limiting prevents abuse.
- Zero persistent storage and zero sensitive request-body logging.
- Always deploy behind HTTPS in non-local environments.

## Local Run
```powershell
cd backend/elevenlabs_proxy
python -m venv .venv
.venv\Scripts\Activate.ps1
pip install -r requirements.txt
$env:ELEVENLABS_API_KEY="<your-key>"
$env:PROXY_AUTH_TOKEN="<your-bearer-token>"
uvicorn main:app --host 0.0.0.0 --port 8000
```
