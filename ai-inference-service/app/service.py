import logging
import os
from datetime import datetime, timezone

from app.model_adapter import MortisAdapter

logger = logging.getLogger(__name__)
from app.schemas import InferenceRequest, InferenceResponse, RiskLevel


class InferenceService:
    def __init__(self) -> None:
        try:
            self._adapter = MortisAdapter()
            self._model_loaded = self._adapter.model_info.loaded
            self._model_version = self._adapter.model_info.version
        except Exception as e:
            logger.warning(f"Model not loaded (development mode): {e}")
            self._model_loaded = False
            self._model_version = "dev-no-model"
        self._confidence_threshold = float(os.getenv("CONFIDENCE_THRESHOLD", "0.75"))

    @property
    def model_loaded(self) -> bool:
        return self._model_loaded

    @property
    def model_version(self) -> str:
        return self._model_version

    def run(self, request: InferenceRequest) -> InferenceResponse:
        if not self._model_loaded:
            return InferenceResponse(
                requestId=request.request_id,
                predictedClass="N/A",
                predictedLabel="Model not loaded",
                confidence=0.0,
                rejected=True,
                riskLevel=RiskLevel.medium,
                latencyMs=0,
                modelVersion=self._model_version,
                timestamp=datetime.now(timezone.utc),
            )
        result = self._adapter.infer(signal=request.signal, sampling_rate=request.sampling_rate)
        confidence = float(result["confidence"])
        rejected = confidence < self._confidence_threshold
        predicted_class = str(result["predicted_class"])

        if rejected:
            risk_level = RiskLevel.medium
        elif predicted_class == "V":
            risk_level = RiskLevel.high
        elif predicted_class == "S":
            risk_level = RiskLevel.medium
        else:
            risk_level = RiskLevel.low

        return InferenceResponse(
            requestId=request.request_id,
            predictedClass=predicted_class,
            predictedLabel=str(result["predicted_label"]),
            confidence=confidence,
            rejected=rejected,
            riskLevel=risk_level,
            latencyMs=int(result["latency_ms"]),
            modelVersion=self.model_version,
            timestamp=datetime.now(timezone.utc),
        )
