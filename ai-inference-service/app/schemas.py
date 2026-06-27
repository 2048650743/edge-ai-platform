from datetime import datetime
from enum import Enum
from typing import List, Optional

from pydantic import BaseModel, Field


class RiskLevel(str, Enum):
    low = "LOW"
    medium = "MEDIUM"
    high = "HIGH"


class HealthResponse(BaseModel):
    status: str
    model_loaded: bool
    model_version: str


class InferenceMetadata(BaseModel):
    device_id: Optional[str] = Field(default=None, alias="deviceId")
    source: Optional[str] = None

    class Config:
        populate_by_name = True


class InferenceRequest(BaseModel):
    """
    Simplified inference request requiring only ECG signal data from .dat file.
    
    The API now performs automatic R-peak detection and dynamic feature generation,
    eliminating the need to upload reference files (.atr, .hea).
    """
    request_id: str = Field(alias="requestId", description="Unique request identifier")
    patient_id: str = Field(alias="patientId", description="Patient identifier")
    sampling_rate: int = Field(
        alias="samplingRate", 
        ge=1, 
        le=5000,
        description="Sampling frequency in Hz (e.g., 360 for MIT-BIH)"
    )
    # Signal data: shape [length, channels] where channels is typically 1-12
    signal: List[List[float]] = Field(
        min_length=64,
        description="ECG signal data from .dat file. Shape: [sample_count, num_channels]. "
                    "Minimum 64 samples required. Channels typically 1-12 depending on ECG type."
    )
    metadata: Optional[InferenceMetadata] = None

    class Config:
        populate_by_name = True


class InferenceResponse(BaseModel):
    request_id: str = Field(alias="requestId")
    predicted_class: str = Field(alias="predictedClass")
    predicted_label: str = Field(alias="predictedLabel")
    confidence: float
    rejected: bool
    risk_level: RiskLevel = Field(alias="riskLevel")
    latency_ms: int = Field(alias="latencyMs")
    model_version: str = Field(alias="modelVersion")
    timestamp: datetime

    class Config:
        populate_by_name = True
