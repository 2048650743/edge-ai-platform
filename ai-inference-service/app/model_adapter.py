import importlib
import os
import sys
import time
from collections import Counter
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Dict, List

import numpy as np
import torch
import torch.nn.functional as torch_f
from scipy import signal as scipy_signal

from app.utils.rpeak_utils import detect_r_peaks_pantomkins

# Ensure app/ directory is in sys.path for model checkpoint unpickling
_app_dir = os.path.dirname(os.path.abspath(__file__))
if _app_dir not in sys.path:
    sys.path.insert(0, _app_dir)


@dataclass
class ModelInfo:
    loaded: bool
    version: str


class MortisAdapter:
    def __init__(self) -> None:
        self._model_info = ModelInfo(
            loaded=False,
            version=os.getenv("MODEL_VERSION", "mortis-main"),
        )
        self._model: Any = None
        self._configs: Any = None
        self._preprocessor: Any = None
        self._device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
        # 心搏级五分类（AAMI / MIT-BIH）。S/V 是异位搏动（早搏），不是心动过速诊断。
        self._label_map: Dict[str, str] = {
            "N": "Normal Sinus Rhythm",
            "S": "Supraventricular Ectopic",
            "V": "Ventricular Ectopic",
            "F": "Fusion Beat",
            "Q": "Unclassified",
        }
        self._load()

    @property
    def model_info(self) -> ModelInfo:
        return self._model_info

    def _load(self) -> None:
        checkpoint_path = os.getenv("MODEL_PATH", "").strip()
        if not checkpoint_path:
            # 默认使用项目内的 checkpoint
            default_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "checkpoints", "best_model.pth")
            checkpoint_path = str(default_path)
            if not os.path.exists(default_path) or os.path.getsize(default_path) == 0:
                raise RuntimeError("MODEL_PATH is not configured and default checkpoint not found.")

        checkpoint_file = Path(checkpoint_path)
        if not checkpoint_file.exists() or checkpoint_file.stat().st_size == 0:
            raise RuntimeError(f"MODEL_PATH is invalid or empty: {checkpoint_path}")

        try:
            config_module = importlib.import_module("app.configs")
            model_module = importlib.import_module("app.models.model")
            preprocessing_module = importlib.import_module("app.data.preprocessing")
        except ModuleNotFoundError as exc:
            missing = getattr(exc, "name", "") or ""
            if missing and not missing.startswith("app"):
                raise
            config_module = importlib.import_module("configs")
            model_module = importlib.import_module("models.model")
            preprocessing_module = importlib.import_module("data.preprocessing")

        checkpoint = torch.load(str(checkpoint_file), map_location=self._device, weights_only=False)
        configs_dict = checkpoint.get("configs_dict")
        if not isinstance(configs_dict, dict):
            raise RuntimeError("Checkpoint missing configs_dict, not a standard MORTIS checkpoint.")

        configs = config_module.Config()
        configs.__dict__.update(configs_dict)
        configs.device = "cuda" if torch.cuda.is_available() else "cpu"
        if hasattr(configs, "update_calculated_params"):
            configs.update_calculated_params()

        model = model_module.TSTModel(configs).to(self._device)
        state_dict = checkpoint.get("model_state_dict")
        if not isinstance(state_dict, dict):
            raise RuntimeError("Checkpoint missing model_state_dict.")
        model.load_state_dict(state_dict)
        model.eval()

        preprocessor = preprocessing_module.ECGPreprocessor(
            use_wavelet=getattr(configs, "preprocess_use_wavelet", True),
            wavelet_config={
                "wavelet": getattr(configs, "preprocess_wavelet_name", "bior3.7"),
                "level": getattr(configs, "preprocess_wavelet_level", 3),
                "threshold_scale": getattr(configs, "preprocess_wavelet_threshold_scale", 0.7),
            },
            use_highpass=getattr(configs, "preprocess_use_highpass", False),
            highpass_config={
                "cutoff": getattr(configs, "preprocess_highpass_cutoff", 0.5),
                "order": getattr(configs, "preprocess_highpass_order", 2),
            },
            use_notch=getattr(configs, "preprocess_use_notch", False),
            notch_config={
                "freq": getattr(configs, "preprocess_notch_freq", 60.0),
                "q": getattr(configs, "preprocess_notch_q", 30.0),
            },
            use_median=getattr(configs, "preprocess_use_median", True),
            median_kernel_ms=getattr(configs, "preprocess_median_kernel_ms", 50),
            normalization_method=getattr(configs, "normalization_method", "minmax"),
        )

        self._configs = configs
        self._model = model
        self._preprocessor = preprocessor
        self._model_info.loaded = True

    def _map_class_index(self, index: int) -> str:
        names = getattr(self._configs, "disease_category_names", None)
        if isinstance(names, dict):
            mapped = names.get(index)
            if isinstance(mapped, str):
                return mapped
        if index == 0:
            return "N"
        if index == 1:
            return "S"
        if index == 2:
            return "V"
        if index == 3:
            return "F"
        return "Q"

    def _extract_patch(self, signal: np.ndarray, r_peak_loc: int, patch_len: int) -> np.ndarray:
        samples_before_r = patch_len // 3
        samples_after_r = patch_len - samples_before_r

        start = r_peak_loc - samples_before_r
        end = r_peak_loc + samples_after_r

        patch = np.zeros((patch_len, signal.shape[1] if signal.ndim > 1 else 1), dtype=np.float32)

        valid_start = max(0, start)
        valid_end = min(len(signal), end)
        len_valid = valid_end - valid_start

        if len_valid > 0:
            start_in_patch = max(0, -start)
            end_in_patch = start_in_patch + len_valid
            if signal.ndim > 1:
                patch[start_in_patch:end_in_patch, :] = signal[valid_start:valid_end, :]
            else:
                patch[start_in_patch:end_in_patch, 0] = signal[valid_start:valid_end]

        return patch

    def _generate_dynamic_features_for_patch(
        self,
        fs: float,
        patch_len: int,
        dynamic_feature_dim: int,
        mean_rr: float,
        current_rr: float,
        prev_rr: float,
        local_hrv: float,
    ) -> np.ndarray:
        r_peak_relative_loc = patch_len // 2

        base_feature_dim = dynamic_feature_dim - 1
        if base_feature_dim <= 0:
            base_feature_dim = 1

        base_features = np.zeros((patch_len, base_feature_dim), dtype=np.float32)

        time_interval_ds = 1000.0 / fs if fs > 0 else 0
        time_series_ms = np.arange(patch_len) * time_interval_ds

        current_rr = max(current_rr, 1)
        prev_rr = max(prev_rr, 1)
        mean_rr_safe = max(mean_rr, 1)

        num_base_features_to_fill = min(base_feature_dim, 11)

        for p in range(patch_len):
            feat_idx = 0

            if feat_idx < num_base_features_to_fill:
                base_features[p, feat_idx] = (time_series_ms[p] % 1000) / 1000.0
                feat_idx += 1

            if feat_idx < num_base_features_to_fill:
                base_features[p, feat_idx] = p / patch_len
                feat_idx += 1

            if feat_idx < num_base_features_to_fill:
                dynamic_phase = (time_series_ms[p] % current_rr) / current_rr if current_rr > 0 else 0
                base_features[p, feat_idx] = np.sin(2 * np.pi * dynamic_phase)
                feat_idx += 1

            if feat_idx < num_base_features_to_fill:
                dynamic_phase = (time_series_ms[p] % current_rr) / current_rr if current_rr > 0 else 0
                base_features[p, feat_idx] = np.cos(2 * np.pi * dynamic_phase)
                feat_idx += 1

            if feat_idx < num_base_features_to_fill:
                base_features[p, feat_idx] = current_rr / mean_rr_safe
                feat_idx += 1

            if feat_idx < num_base_features_to_fill:
                base_features[p, feat_idx] = (current_rr - prev_rr) / mean_rr_safe
                feat_idx += 1

            if feat_idx < num_base_features_to_fill:
                base_features[p, feat_idx] = local_hrv / mean_rr_safe
                feat_idx += 1

            if feat_idx < num_base_features_to_fill:
                dist_to_r_samples = abs(p - r_peak_relative_loc)
                norm_dist = dist_to_r_samples / max(1, patch_len / 2.0)
                base_features[p, feat_idx] = norm_dist
                feat_idx += 1

            if feat_idx < num_base_features_to_fill:
                base_features[p, feat_idx] = 1.0 if p == r_peak_relative_loc else 0.0
                feat_idx += 1

            if feat_idx < num_base_features_to_fill:
                rr_samples_in_patch = max(1, current_rr / time_interval_ds) if time_interval_ds > 0 else 1
                relative_pos_in_beat = (p - r_peak_relative_loc) / rr_samples_in_patch
                base_features[p, feat_idx] = np.sin(np.pi * relative_pos_in_beat)
                feat_idx += 1

            if feat_idx < num_base_features_to_fill:
                rr_samples_in_patch = max(1, current_rr / time_interval_ds) if time_interval_ds > 0 else 1
                relative_pos_in_beat = (p - r_peak_relative_loc) / rr_samples_in_patch
                base_features[p, feat_idx] = np.cos(np.pi * relative_pos_in_beat)
                feat_idx += 1

        return base_features

    def infer(self, signal: List[List[float]], sampling_rate: int) -> Dict[str, float | str]:
        start = time.perf_counter()
        if not self._model_info.loaded or self._model is None or self._configs is None or self._preprocessor is None:
            raise RuntimeError("MORTIS model is not loaded.")
        if sampling_rate <= 0:
            raise ValueError("sampling_rate must be positive.")

        arr = np.asarray(signal, dtype=np.float32)
        if arr.size == 0:
            raise ValueError("Empty signal is not allowed.")
        if arr.ndim != 2:
            raise ValueError("Signal must be 2D, expected [L, C] or [C, L].")

        expected_channels = int(getattr(self._configs, "enc_in", 0) or 0)
        if expected_channels <= 0:
            expected_channels = arr.shape[1]

        if arr.shape[1] == expected_channels:
            channel_signal = arr
        elif arr.shape[0] == expected_channels:
            channel_signal = arr.T
        else:
            raise ValueError(
                f"Input tensor shape {arr.shape} does not match expected channel count {expected_channels}. "
                "Expected [L, C] or [C, L]."
            )

        input_fs = int(sampling_rate)
        model_fs = float(getattr(self._configs, "fs", input_fs) or input_fs)
        downsample_factor = int(getattr(self._configs, "downsample_factor", 1) or 1)
        if downsample_factor <= 0:
            downsample_factor = 1

        target_patch_len = int(getattr(self._configs, "patch_len", 64))
        dynamic_feature_dim = int(getattr(self._configs, "dynamic_feature_dim", 12))
        orig_patch_len = target_patch_len * downsample_factor
        downsampled_fs = model_fs / downsample_factor if model_fs > 0 else float(input_fs)

        mean_rr_global = float(getattr(self._configs, "mean_rr", 800.0) or 800.0)
        mean_rr_global = max(mean_rr_global, 1.0)

        processed = self._preprocessor.preprocess_signal(channel_signal, fs=input_fs)
        signal_1d = processed[:, 0]
        r_peaks = detect_r_peaks_pantomkins(signal_1d, input_fs)

        num_patches = int(getattr(self._configs, "num_consecutive_patches", 10))
        if len(r_peaks) < num_patches:
            return {
                "predicted_class": "Q",
                "predicted_label": self._label_map["Q"],
                "confidence": 0.0,
                "latency_ms": int((time.perf_counter() - start) * 1000),
            }

        rr_intervals_samples = np.diff(r_peaks)
        rr_intervals_ms = rr_intervals_samples / input_fs * 1000.0
        first_rr = rr_intervals_ms[0] if len(rr_intervals_ms) > 0 else mean_rr_global
        rr_intervals_ms = np.insert(rr_intervals_ms, 0, first_rr)

        all_patches = []
        all_base_features = []

        for i, r_peak_loc in enumerate(r_peaks):
            patch_orig = self._extract_patch(processed, int(r_peak_loc), orig_patch_len)
            if downsample_factor > 1:
                patch = np.array(
                    [scipy_signal.resample(patch_orig[:, ch], target_patch_len) for ch in range(patch_orig.shape[1])],
                    dtype=np.float32,
                ).T
            else:
                patch = patch_orig
                if patch.shape[0] != target_patch_len:
                    continue

            if i < len(rr_intervals_ms):
                current_rr = rr_intervals_ms[i]
            else:
                current_rr = mean_rr_global
            prev_rr = rr_intervals_ms[i - 1] if i > 0 and i - 1 < len(rr_intervals_ms) else mean_rr_global

            n_local_rr = 5
            if len(rr_intervals_ms) > 0:
                local_rr_start = max(0, i - n_local_rr)
                local_rrs = rr_intervals_ms[local_rr_start:min(i + 1, len(rr_intervals_ms))]
                local_hrv = float(np.std(local_rrs)) if len(local_rrs) > 1 else 0.0
            else:
                local_hrv = 0.0

            base_dynamic = self._generate_dynamic_features_for_patch(
                downsampled_fs,
                target_patch_len,
                dynamic_feature_dim,
                mean_rr_global,
                current_rr,
                prev_rr,
                local_hrv,
            )

            all_patches.append(patch)
            all_base_features.append(base_dynamic)

        if len(all_patches) < num_patches:
            return {
                "predicted_class": "Q",
                "predicted_label": self._label_map["Q"],
                "confidence": 0.0,
                "latency_ms": int((time.perf_counter() - start) * 1000),
            }

        all_predictions = []
        all_confidences = []

        use_two_stage = bool(getattr(self._configs, "use_two_stage_classifier", False))
        normal_label_index = int(getattr(self._configs, "normal_label_index", 0) or 0)
        reverse_map = getattr(self._configs, "stage2_to_abnormal_fine_map", {}) or {}

        for i in range(len(all_patches) - num_patches + 1):
            group_patches = all_patches[i:i + num_patches]
            group_base_features = all_base_features[i:i + num_patches]

            group_dynamic_features_final_list = []
            for j in range(num_patches):
                time_feat_1d = np.full((target_patch_len, 1), fill_value=j / num_patches, dtype=np.float32)
                patch_dynamic_features_final = np.concatenate((group_base_features[j], time_feat_1d), axis=1)
                group_dynamic_features_final_list.append(patch_dynamic_features_final)

            combined_patch = np.concatenate(group_patches, axis=0)
            combined_dynamic_features = np.concatenate(group_dynamic_features_final_list, axis=0)

            x_tensor = torch.from_numpy(combined_patch.astype(np.float32)).unsqueeze(0).to(self._device)
            d_tensor = torch.from_numpy(combined_dynamic_features.astype(np.float32)).unsqueeze(0).to(self._device)

            with torch.no_grad():
                outputs1, outputs2, _ = self._model(x_tensor, d_tensor)

            if use_two_stage and outputs1 is not None and outputs2 is not None:
                probs_stage1 = torch_f.softmax(outputs1, dim=1)
                pred_stage1 = int(torch.argmax(probs_stage1, dim=1).item())

                if pred_stage1 == 0:
                    final_idx = normal_label_index
                    confidence = float(probs_stage1[0, 0].item())
                else:
                    probs_stage2 = torch_f.softmax(outputs2, dim=1)
                    pred_stage2 = int(torch.argmax(probs_stage2, dim=1).item())
                    final_idx = int(reverse_map.get(pred_stage2, normal_label_index))
                    confidence = float(probs_stage1[0, 1].item()) * float(probs_stage2[0, pred_stage2].item())
                
                all_predictions.append(final_idx)
                all_confidences.append(confidence)
            else:
                if outputs1 is not None:
                    probs = torch_f.softmax(outputs1, dim=1)
                    final_idx = int(torch.argmax(probs, dim=1).item())
                    confidence = float(torch.max(probs).item())
                    all_predictions.append(final_idx)
                    all_confidences.append(confidence)
        
        if len(all_predictions) == 0:
            return {
                "predicted_class": "Q",
                "predicted_label": self._label_map["Q"],
                "confidence": 0.0,
                "latency_ms": int((time.perf_counter() - start) * 1000),
            }

        abnormal_preds = [p for p in all_predictions if p != normal_label_index]

        if len(abnormal_preds) > 0:
            pred_counts: Dict[int, int] = {}
            for p in abnormal_preds:
                pred_counts[p] = pred_counts.get(p, 0) + 1
            max_count = max(pred_counts.values())
            candidates = [p for p, c in pred_counts.items() if c == max_count]
            if len(candidates) == 1:
                final_prediction = candidates[0]
            else:
                first_occurrence = {p: abnormal_preds.index(p) for p in candidates}
                final_prediction = min(first_occurrence, key=first_occurrence.get)
            conf_for_pred = [c for p, c in zip(all_predictions, all_confidences) if p == final_prediction]
            avg_confidence = float(np.mean(conf_for_pred))
        else:
            final_prediction = normal_label_index
            avg_confidence = float(np.mean(all_confidences))

        predicted_class = self._map_class_index(final_prediction)

        if predicted_class not in self._label_map:
            predicted_class = "Q"

        return {
            "predicted_class": predicted_class,
            "predicted_label": self._label_map[predicted_class],
            "confidence": float(np.clip(avg_confidence, 0.0, 0.999)),
            "latency_ms": int((time.perf_counter() - start) * 1000),
        }
