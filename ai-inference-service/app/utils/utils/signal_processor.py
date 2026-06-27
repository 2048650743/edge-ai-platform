"""Signal processing and dynamic feature generation for ECG inference."""

import numpy as np
from typing import Tuple, Optional
from .rpeak_utils import detect_r_peaks_pantomkins, calculate_rr_intervals


class ECGSignalProcessor:
    """Process ECG signal and generate dynamic features for inference."""
    
    def __init__(
        self,
        target_patch_len: int = 256,
        dynamic_feature_dim: int = 12,
        default_fs: int = 360,
    ):
        """
        Initialize signal processor.
        
        Args:
            target_patch_len: Fixed patch length for dynamic features (default 256)
            dynamic_feature_dim: Dimension of dynamic features (default 12)
            default_fs: Default sampling frequency if not provided
        """
        self.target_patch_len = target_patch_len
        self.dynamic_feature_dim = dynamic_feature_dim
        self.default_fs = default_fs
    
    def generate_dynamic_features(
        self,
        signal: np.ndarray,
        fs: int,
    ) -> Tuple[np.ndarray, dict]:
        """
        Generate dynamic features from signal by detecting R-peaks.
        
        Args:
            signal: ECG signal, shape [length, channels] or [length]
            fs: Sampling frequency
            
        Returns:
            Tuple of:
                - dynamic_features: Shape [1, target_patch_len, dynamic_feature_dim]
                - metadata: Dictionary with info about detected R-peaks and RR intervals
        """
        # Ensure signal is 2D
        if signal.ndim == 1:
            signal = signal.reshape(-1, 1)
        
        # Use first channel for R-peak detection
        signal_1d = signal[:, 0] if signal.shape[1] > 0 else signal[:, 0]
        
        # Detect R-peaks
        r_peaks = detect_r_peaks_pantomkins(signal_1d, fs)
        
        # Calculate RR intervals
        mean_rr, std_rr, rr_intervals = calculate_rr_intervals(signal, fs)
        
        # Use fixed patch length (完全复刻MORTIS-main)
        target_patch_len = self.target_patch_len
        
        # Generate dynamic features
        if len(r_peaks) > 0:
            # Use the middle R-peak as reference
            r_peak_idx = r_peaks[len(r_peaks) // 2]
            r_peak_relative_loc = target_patch_len // 2
            
            # RR interval for current beat
            beat_idx = len(r_peaks) // 2
            if beat_idx < len(rr_intervals):
                current_rr = rr_intervals[beat_idx]
            else:
                current_rr = mean_rr
            
            prev_rr = rr_intervals[beat_idx - 1] if beat_idx > 0 and beat_idx - 1 < len(rr_intervals) else mean_rr
        else:
            r_peak_relative_loc = target_patch_len // 2
            current_rr = mean_rr
            prev_rr = mean_rr
        
        # Create base dynamic features
        base_feature_dim = self.dynamic_feature_dim - 1
        if base_feature_dim <= 0:
            base_feature_dim = 1
        
        dynamic = np.zeros((1, target_patch_len, self.dynamic_feature_dim), dtype=np.float32)
        base_features = dynamic[0, :, :-1]
        
        # Feature computation parameters
        time_interval_ds = 1000.0 / fs if fs > 0 else 0
        time_series_ms = np.arange(target_patch_len) * time_interval_ds
        
        # Local HRV calculation
        n_local_rr = 5
        if len(rr_intervals) > 1:
            local_rr_start = max(0, len(rr_intervals) - n_local_rr)
            local_rrs = rr_intervals[local_rr_start:]
            local_hrv = np.std(local_rrs) if len(local_rrs) > 1 else 0
        else:
            local_hrv = 0
        
        # Normalize values
        current_rr = max(current_rr, 1)
        prev_rr = max(prev_rr, 1)
        mean_rr_safe = max(mean_rr, 1)
        
        # Generate features for each time point
        num_base_features_to_fill = min(base_feature_dim, 11)
        
        for p in range(target_patch_len):
            feat_idx = 0
            
            # 1. Time within second (normalized)
            if feat_idx < num_base_features_to_fill:
                base_features[p, feat_idx] = (time_series_ms[p] % 1000) / 1000.0
                feat_idx += 1
            
            # 2. Relative position in patch
            if feat_idx < num_base_features_to_fill:
                base_features[p, feat_idx] = p / target_patch_len
                feat_idx += 1
            
            # 3. Cardiac phase (sine)
            if feat_idx < num_base_features_to_fill:
                dynamic_phase = (time_series_ms[p] % current_rr) / current_rr if current_rr > 0 else 0
                base_features[p, feat_idx] = np.sin(2 * np.pi * dynamic_phase)
                feat_idx += 1
            
            # 4. Cardiac phase (cosine)
            if feat_idx < num_base_features_to_fill:
                dynamic_phase = (time_series_ms[p] % current_rr) / current_rr if current_rr > 0 else 0
                base_features[p, feat_idx] = np.cos(2 * np.pi * dynamic_phase)
                feat_idx += 1
            
            # 5. Current RR normalized
            if feat_idx < num_base_features_to_fill:
                base_features[p, feat_idx] = current_rr / mean_rr_safe
                feat_idx += 1
            
            # 6. RR interval change
            if feat_idx < num_base_features_to_fill:
                base_features[p, feat_idx] = (current_rr - prev_rr) / mean_rr_safe
                feat_idx += 1
            
            # 7. Local HRV
            if feat_idx < num_base_features_to_fill:
                base_features[p, feat_idx] = local_hrv / mean_rr_safe
                feat_idx += 1
            
            # 8. Distance to R-peak (normalized)
            if feat_idx < num_base_features_to_fill:
                dist_to_r_samples = abs(p - r_peak_relative_loc)
                norm_dist = dist_to_r_samples / max(1, target_patch_len / 2.0)
                base_features[p, feat_idx] = norm_dist
                feat_idx += 1
            
            # 9. Is R-peak location
            if feat_idx < num_base_features_to_fill:
                base_features[p, feat_idx] = 1.0 if p == r_peak_relative_loc else 0.0
                feat_idx += 1
            
            # 10. Relative beat position (sine)
            if feat_idx < num_base_features_to_fill:
                rr_samples_in_patch = max(1, current_rr / time_interval_ds) if time_interval_ds > 0 else 1
                relative_pos_in_beat = (p - r_peak_relative_loc) / rr_samples_in_patch
                base_features[p, feat_idx] = np.sin(np.pi * relative_pos_in_beat)
                feat_idx += 1
            
            # 11. Relative beat position (cosine)
            if feat_idx < num_base_features_to_fill:
                rr_samples_in_patch = max(1, current_rr / time_interval_ds) if time_interval_ds > 0 else 1
                relative_pos_in_beat = (p - r_peak_relative_loc) / rr_samples_in_patch
                base_features[p, feat_idx] = np.cos(np.pi * relative_pos_in_beat)
                feat_idx += 1
        
        # Add time feature as the last dimension
        dynamic[0, :, -1] = time_series_ms / 1000.0
        
        metadata = {
            'r_peak_count': len(r_peaks),
            'mean_rr_ms': mean_rr,
            'std_rr_ms': std_rr,
            'current_rr_ms': current_rr,
            'prev_rr_ms': prev_rr,
            'local_hrv': local_hrv,
        }
        
        return dynamic, metadata
