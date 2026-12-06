package com.nuvio.app.core.tracking

/**
 * LePix tidak lagi mendaftarkan provider tracking eksternal (Trakt, Simkl,
 * MDBList sudah dicabut). Fungsi dipertahankan sebagai no-op karena masih
 * dipanggil dari beberapa titik inisialisasi app.
 */
fun ensureTrackingProvidersRegistered() {
    // Sengaja kosong: tidak ada provider eksternal di LePix.
}
