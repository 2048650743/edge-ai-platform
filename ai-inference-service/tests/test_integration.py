import sys
import pytest
from unittest.mock import MagicMock, patch
from datetime import datetime, timezone

sys.modules["nacos"] = MagicMock()
sys.modules["torch"] = MagicMock()
sys.modules["torch.nn"] = MagicMock()
sys.modules["torch.nn.functional"] = MagicMock()
sys.modules["scipy"] = MagicMock()
sys.modules["scipy.signal"] = MagicMock()

mock_adapter = MagicMock()
mock_adapter.model_info.loaded = True
mock_adapter.model_info.version = "mortis-test"
sys.modules["app.model_adapter"] = MagicMock()
sys.modules["app.model_adapter"].MortisAdapter.return_value = mock_adapter

from app.schemas import InferenceResponse, RiskLevel
from app.main import app, service
from fastapi.testclient import TestClient


def _make_signal(length=1000, channels=1):
    return [[float(i % 10)] * channels for i in range(length)]


@pytest.fixture
def client():
    original_run = service.run
    service.run = MagicMock(return_value=InferenceResponse(
        request_id="REQ-001",
        predicted_class="N",
        predicted_label="Normal",
        confidence=0.95,
        rejected=False,
        risk_level=RiskLevel.low,
        latency_ms=50,
        model_version="mortis-test",
        timestamp=datetime.now(timezone.utc),
    ))
    yield TestClient(app)
    service.run = original_run


class TestHealthEndpoint:

    def test_health_returns_ok(self, client):
        response = client.get("/health")
        assert response.status_code == 200
        data = response.json()
        assert data["status"] == "ok"


class TestInferenceEndpoint:

    def test_normal_inference(self, client):
        response = client.post("/v1/inference/ecg", json={
            "requestId": "REQ-001",
            "patientId": "P-001",
            "samplingRate": 360,
            "signal": _make_signal(),
        })
        assert response.status_code == 200
        data = response.json()
        assert data["requestId"] == "REQ-001"
        assert data["predictedClass"] == "N"
        assert data["riskLevel"] == "LOW"

    def test_missing_required_field(self, client):
        response = client.post("/v1/inference/ecg", json={
            "requestId": "REQ-001",
            "samplingRate": 360,
            "signal": _make_signal(),
        })
        assert response.status_code == 422

    def test_invalid_sampling_rate(self, client):
        response = client.post("/v1/inference/ecg", json={
            "requestId": "REQ-001",
            "patientId": "P-001",
            "samplingRate": 0,
            "signal": _make_signal(),
        })
        assert response.status_code == 422

    def test_signal_too_short(self, client):
        response = client.post("/v1/inference/ecg", json={
            "requestId": "REQ-001",
            "patientId": "P-001",
            "samplingRate": 360,
            "signal": [[1.0]] * 10,
        })
        assert response.status_code == 422
