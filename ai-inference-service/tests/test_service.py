import pytest
from unittest.mock import patch, MagicMock
from datetime import datetime, timezone

from app.schemas import InferenceRequest, InferenceResponse, RiskLevel, InferenceMetadata
from app.service import InferenceService


@pytest.fixture
def mock_adapter():
    with patch("app.service.MortisAdapter") as adapter_cls:
        adapter_instance = MagicMock()
        adapter_instance.model_info.loaded = True
        adapter_instance.model_info.version = "mortis-test"
        adapter_cls.return_value = adapter_instance
        yield adapter_instance


@pytest.fixture
def service(mock_adapter):
    with patch.dict("os.environ", {"CONFIDENCE_THRESHOLD": "0.75"}):
        return InferenceService()


def _make_signal(length=1000, channels=1):
    return [[float(i % 10)] * channels for i in range(length)]


class TestInferenceServiceProperties:

    def test_model_loaded(self, service):
        assert service.model_loaded is True

    def test_model_version(self, service):
        assert service.model_version == "mortis-test"


class TestInferenceServiceRun:

    def test_normal_high_confidence_normal_class(self, service, mock_adapter):
        mock_adapter.infer.return_value = {
            "predicted_class": "N",
            "predicted_label": "Normal",
            "confidence": 0.95,
            "latency_ms": 50,
        }
        req = InferenceRequest(
            requestId="REQ-001",
            patientId="P-001",
            samplingRate=360,
            signal=_make_signal(),
        )
        resp = service.run(req)
        assert resp.request_id == "REQ-001"
        assert resp.predicted_class == "N"
        assert resp.predicted_label == "Normal"
        assert resp.confidence == 0.95
        assert resp.rejected is False
        assert resp.risk_level == RiskLevel.low
        assert resp.latency_ms == 50

    def test_normal_ventricular_tachycardia_high_risk(self, service, mock_adapter):
        mock_adapter.infer.return_value = {
            "predicted_class": "V",
            "predicted_label": "Ventricular Tachycardia",
            "confidence": 0.88,
            "latency_ms": 60,
        }
        req = InferenceRequest(
            requestId="REQ-002",
            patientId="P-001",
            samplingRate=360,
            signal=_make_signal(),
        )
        resp = service.run(req)
        assert resp.predicted_class == "V"
        assert resp.risk_level == RiskLevel.high
        assert resp.rejected is False

    def test_normal_supraventricular_medium_risk(self, service, mock_adapter):
        mock_adapter.infer.return_value = {
            "predicted_class": "S",
            "predicted_label": "Supraventricular Tachycardia",
            "confidence": 0.82,
            "latency_ms": 55,
        }
        req = InferenceRequest(
            requestId="REQ-003",
            patientId="P-001",
            samplingRate=360,
            signal=_make_signal(),
        )
        resp = service.run(req)
        assert resp.predicted_class == "S"
        assert resp.risk_level == RiskLevel.medium

    def test_low_confidence_rejected(self, service, mock_adapter):
        mock_adapter.infer.return_value = {
            "predicted_class": "N",
            "predicted_label": "Normal",
            "confidence": 0.50,
            "latency_ms": 40,
        }
        req = InferenceRequest(
            requestId="REQ-004",
            patientId="P-001",
            samplingRate=360,
            signal=_make_signal(),
        )
        resp = service.run(req)
        assert resp.rejected is True
        assert resp.risk_level == RiskLevel.medium

    def test_confidence_at_threshold_not_rejected(self, service, mock_adapter):
        mock_adapter.infer.return_value = {
            "predicted_class": "N",
            "predicted_label": "Normal",
            "confidence": 0.75,
            "latency_ms": 45,
        }
        req = InferenceRequest(
            requestId="REQ-005",
            patientId="P-001",
            samplingRate=360,
            signal=_make_signal(),
        )
        resp = service.run(req)
        assert resp.rejected is False


class TestInferenceRequestValidation:

    def test_valid_request(self):
        req = InferenceRequest(
            requestId="REQ-001",
            patientId="P-001",
            samplingRate=360,
            signal=_make_signal(),
        )
        assert req.request_id == "REQ-001"
        assert req.sampling_rate == 360

    def test_sampling_rate_too_high(self):
        with pytest.raises(Exception):
            InferenceRequest(
                requestId="REQ-001",
                patientId="P-001",
                samplingRate=6000,
                signal=_make_signal(),
            )

    def test_sampling_rate_zero(self):
        with pytest.raises(Exception):
            InferenceRequest(
                requestId="REQ-001",
                patientId="P-001",
                samplingRate=0,
                signal=_make_signal(),
            )

    def test_signal_too_short(self):
        with pytest.raises(Exception):
            InferenceRequest(
                requestId="REQ-001",
                patientId="P-001",
                samplingRate=360,
                signal=[[1.0]] * 10,
            )

    def test_metadata_optional(self):
        req = InferenceRequest(
            requestId="REQ-001",
            patientId="P-001",
            samplingRate=360,
            signal=_make_signal(),
            metadata=InferenceMetadata(deviceId="ECG-001", source="MOBILE"),
        )
        assert req.metadata is not None
        assert req.metadata.device_id == "ECG-001"

    def test_alias_field_names(self):
        req = InferenceRequest(
            **{
                "requestId": "REQ-001",
                "patientId": "P-001",
                "samplingRate": 360,
                "signal": _make_signal(),
            }
        )
        assert req.request_id == "REQ-001"
