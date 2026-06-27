"""R-peak detection utilities using Pan-Tompkins algorithm."""

import numpy as np
from scipy import signal as sp_signal


def detect_r_peaks_pantomkins(signal: np.ndarray, fs: int) -> np.ndarray:
    """
    Detect R-peaks using Pan-Tompkins algorithm.
    
    Args:
        signal: ECG signal (1D array)
        fs: Sampling frequency in Hz
        
    Returns:
        Array of R-peak indices
    """
    if signal is None or len(signal) == 0:
        return np.array([])
    
    # Band-pass filtering (5-15 Hz for QRS complex)
    lowcut = 5.0
    highcut = 15.0
    order = 1
    nyquist = 0.5 * fs
    
    try:
        low = lowcut / nyquist
        high = highcut / nyquist
        # Ensure filter parameters are valid
        if low <= 0 or high >= 1 or low >= high:
            return np.array([])
        
        b, a = sp_signal.butter(order, [low, high], btype='band')
        filtered_signal = sp_signal.filtfilt(b, a, signal)
    except (ValueError, RuntimeError):
        return np.array([])
    
    # Differentiation
    diff_signal = np.diff(filtered_signal)
    
    # Squaring
    squared_signal = diff_signal ** 2
    
    # Moving average integration
    window_size = int(0.15 * fs)
    if window_size < 1:
        window_size = 1
    integrated_signal = np.convolve(
        squared_signal, 
        np.ones(window_size) / window_size, 
        mode='same'
    )
    
    # Peak detection
    min_peak_height_factor = 0.3
    max_val = np.max(integrated_signal)
    min_peak_height = min_peak_height_factor * max_val if max_val > 0 else 0.1
    min_peak_distance = int(0.2 * fs)
    if min_peak_distance < 1:
        min_peak_distance = 1
    
    try:
        if integrated_signal is None or len(integrated_signal) < min_peak_distance:
            peaks = np.array([])
        else:
            peaks, _ = sp_signal.find_peaks(
                integrated_signal, 
                height=min_peak_height, 
                distance=min_peak_distance
            )
    except Exception:
        return np.array([])
    
    # Refine peak positions to local maxima in filtered signal
    r_peaks = []
    search_radius = int(0.1 * fs)
    if search_radius < 1:
        search_radius = 1
    
    for peak_idx in peaks:
        start = max(0, peak_idx - search_radius)
        end = min(len(filtered_signal), peak_idx + search_radius)
        if start >= end:
            continue
        try:
            local_max_idx = start + np.argmax(filtered_signal[start:end])
            r_peaks.append(local_max_idx)
        except (ValueError, IndexError):
            continue
    
    return np.array(r_peaks)


def calculate_rr_intervals(signal: np.ndarray, fs: int) -> tuple:
    """
    Calculate RR intervals from ECG signal.
    
    Args:
        signal: ECG signal (can be multi-channel, will use first channel if needed)
        fs: Sampling frequency in Hz
        
    Returns:
        Tuple of (mean_rr_ms, std_rr_ms, rr_intervals_ms)
    """
    if signal is None or len(signal) == 0:
        return (800, 100, [])
    
    # Use first channel if multi-channel
    if signal.ndim > 1:
        signal_1d = signal[:, 0]
    else:
        signal_1d = signal
    
    try:
        r_indices = detect_r_peaks_pantomkins(signal_1d, fs)
        
        if len(r_indices) < 2:
            return (800, 100, [])
        
        # Calculate RR intervals
        rr_intervals_samples = np.diff(r_indices)
        rr_intervals_ms = rr_intervals_samples / fs * 1000
        
        # Remove outliers using IQR method
        q1, q3 = np.percentile(rr_intervals_ms, [25, 75])
        iqr = q3 - q1
        lower_bound = max(200, q1 - 1.5 * iqr)
        upper_bound = min(2000, q3 + 1.5 * iqr)
        valid_rr = rr_intervals_ms[
            (rr_intervals_ms >= lower_bound) & (rr_intervals_ms <= upper_bound)
        ]
        
        if len(valid_rr) == 0:
            return (800, 100, [])
        
        mean_rr = np.mean(valid_rr)
        std_rr = np.std(valid_rr)
        
        return (mean_rr, std_rr, valid_rr)
        
    except Exception:
        return (800, 100, [])
