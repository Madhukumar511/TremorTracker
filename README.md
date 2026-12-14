# TremorTracker

**TremorTracker** is a native Android application for real-time motor-tremor monitoring using smartphone inertial sensors, digital signal processing (DSP), on-device machine learning via ONNX Runtime, **Supabase** cloud sync & authentication, and **Tracker AI** (a consent-gated tremor assistant powered by Gemini via a secure Supabase Edge Function).

> **Disclaimer:** TremorTracker is an investigational motor-monitoring tool for personal tracking, educational, and research purposes. It is **not** a clinical diagnostic device and must not be used to diagnose Parkinson's disease or any other medical condition. Always consult a qualified neurologist for medical evaluation.

---

## Key Features

- **Authentication & Smart Onboarding (`AuthScreen`):**
  - Email/Password Sign In & Sign Up backed by **Supabase Auth**.
  - Automatic account lookup: entering an unregistered email on Sign In smoothly transitions to Sign Up with pre-filled details, while wrong passwords surface a clear inline error.
  - Celebratory welcome transition upon signing in, with a one-time **Tracker AI** data-sharing consent prompt.
- **Real-Time Sensor Capture (`SensorDataManager`):**
  - Records tri-axial accelerometer (and paired gyroscope when available) streams via Android `SensorManager` across **Resting (15s)**, **Postural (15s)**, and **Daily Monitor (60s)** protocols.
- **Signal Quality Validation & Pure-Kotlin DSP Pipeline:**
  - Validates sample count, monotonic nanosecond timestamps, finite values, sampling rate stability, and gap thresholds.
  - Uniform 50 Hz timestamp resampling, Butterworth band-pass filtering (3–12 Hz), 5-second sliding windows with 50% overlap, and Welch Power Spectral Density (PSD) estimation with Hann windowing and FFT.
- **On-Device ML Inference:**
  - Runs `tremor_classifier.onnx` offline using **ONNX Runtime Mobile** alongside an explainable DSP baseline rule and artifact/spike detection (`TremorSpikeDetector`).
- **Local Persistence + Cloud Sync (`Room` & `Supabase`):**
  - Stores full raw IMU frames and summaries locally in Room/SQLite with interactive **Movement Trend** charts, **History** filtering, PSD replay, and CSV export (`SessionCsvExporter`).
  - Automatically syncs assessment summaries and downsampled sensor traces to `public.tremor_records` on Supabase (with bidirectional restore on fresh installs).
- **Tracker AI Assistant (Consent-Gated RAG):**
  - Accessible from the green-circled center tab in the bottom navigation bar.
  - Calls a server-side Supabase Edge Function (`gemini-chat`) so the Gemini API key **never** ships inside the Android APK.
  - Respects user privacy: only reads `tremor_records` when history sharing is enabled (prompted once after first login and toggleable anytime in **Diagnostics**).

---

## Architecture Overview

```text
Android Accelerometer / Gyroscope
              │
              ▼
       SensorDataManager
              │
              ▼
  Validation & 50 Hz Resampling
              │
              ▼
  Butterworth Band-Pass Filter (3–12 Hz)
              │
              ▼
   5-Second Overlapping Windows
              │
              ▼
  Welch PSD & 6 DSP Features
       │                │
       ▼                ▼
 Explainable DSP     ONNX Model
   Baseline       (tremor_classifier.onnx)
       │                │
       └───────┬────────┘
               ▼
   Jetpack Compose UI (Overview, Assess, Tracker AI, History, Diagnostics)
       │                                      │
       ▼                                      ▼
 Room / SQLite                       Supabase Cloud Backend
 (Raw IMU + CSV)       ┌──────────────────────┴──────────────────────┐
                       ▼                                             ▼
            Supabase Auth & Postgres                   Edge Function (gemini-chat)
            (profiles, tremor_records + RLS)           (Server-side Gemini API + RAG)
```

---

## Technology Stack

### Android Application (`app/`)
- **Language & UI:** Kotlin `2.0.21`, Jetpack Compose (BOM `2024.11.00`), Material 3, Navigation Compose `2.8.4`
- **Build & SDK:** Android Gradle Plugin `8.7.3`, `compileSdk 35`, `targetSdk 35`, `minSdk 26`, Java 21
- **Concurrency & Local Persistence:** Kotlin Coroutines `1.9.0`, Room `2.6.1` (KSP)
- **Backend & Networking:** `supabase-kt` BOM `3.1.3` (`auth-kt`, `postgrest-kt`), Ktor Android Client `3.0.3`, `kotlinx-serialization-json` `1.7.3`
- **Edge ML:** ONNX Runtime Android (`com.microsoft.onnxruntime:onnxruntime-android:1.20.0`)

### Supabase Backend & Security
- **Database Tables:**
  - `public.profiles` — auto-created on sign-up via `on_auth_user_created` trigger (`id`, `email`, `full_name`, `role`, `created_at`).
  - `public.tremor_records` — stores `patient_id`, `doctor_id`, `recorded_at`, `tremor_frequency_hz`, `tremor_amplitude`, `tremor_type`, `raw_sensor_data` (`jsonb`), `notes`, and `sent_to_doctor`.
  - `public.check_email_exists(p_email)` — RPC helper used to guide new users from Sign In to Sign Up.
- **Row-Level Security (RLS):**
  - Enabled on all tables. Patients can only read/write their own rows (`auth.uid() = patient_id`), and assigned doctors can only read rows explicitly shared (`auth.uid() = doctor_id AND sent_to_doctor = true`).
- **Edge Function (`gemini-chat`):**
  - Authenticated with `verify_jwt = true`. Uses server-side `GEMINI_API_KEY` secret so no AI API key is ever bundled in the APK or committed to GitHub.

### Offline ML & DSP Tooling (`ml_tooling/`)
- **Python Stack:** NumPy, SciPy, Pandas, scikit-learn, `onnx`, `onnxruntime`, `skl2onnx`, `pytest`
- **Model:** `RandomForest (Depth-3 Subject-Balanced)` exported to ONNX (`app/src/main/assets/tremor_classifier.onnx` and `models/tremor_classifier.onnx`)
- **Validation:** Subject-disjoint Stratified 5-Fold Cross-Validation (`16,860` windows across `104` subjects combining MONIPAR and PhysioNet PADS Healthy Controls), with metrics recorded in `models/evaluation_report.json`.

---

## Extracted DSP Features

Each 5-second resampled window produces 6 `Float32` features shared between the Kotlin DSP pipeline and the Python training pipeline:

1. `dominant_frequency_hz` — Peak Welch PSD frequency in 3.0–12.0 Hz (Hz)
2. `tremor_band_power` — Integrated Welch PSD power in 3.0–8.0 Hz ((m/s²)²)
3. `tremor_band_power_ratio` — Ratio of 3.0–8.0 Hz power to 0.5–12.0 Hz power
4. `rms_acceleration` — RMS of 3–12 Hz filtered acceleration magnitude (m/s²)
5. `jerk` — RMS finite-difference derivative of filtered acceleration at 50 Hz (m/s³)
6. `spectral_entropy` — Normalized Shannon spectral entropy in 0.5–12.0 Hz

---

## Repository Structure

```text
TremorTracker/
├── app/
│   ├── build.gradle.kts                   # Reads Supabase config from local.properties into BuildConfig
│   └── src/
│       ├── main/
│       │   ├── assets/                    # Bundled tremor_classifier.onnx model
│       │   └── java/com/vvce/tremortracker/
│       │       ├── data/
│       │       │   ├── auth/              # SupabaseClientProvider, AuthRepository
│       │       │   ├── export/            # SessionCsvExporter
│       │       │   ├── local/             # Room AppDatabase, DAOs, entities, AiPrivacyPreferences
│       │       │   ├── model/             # ImuModels (TestType, SynchronizedImuSample, enums)
│       │       │   ├── remote/            # TremorCloudRepository, TremorChatRepository
│       │       │   └── repository/        # TremorRepository
│       │       ├── dsp/                   # Butterworth, FFT, Welch PSD, Resampler, FeatureExtractor, SpikeDetector
│       │       ├── ml/                    # OnnxModelRunner & contract validator
│       │       ├── sensor/                # SensorDataManager & stream quality validator
│       │       └── ui/                    # Screens (Auth, Dashboard, GuidedTest, Tracker AI, History, Diagnostics)
│       └── test/                          # Unit tests for DSP, ML contract/runner, Sensor quality, UI
├── ml_tooling/                            # Offline Python dataset ingestion, training, evaluation, and ONNX export
├── models/                                # Exported ONNX model and evaluation_report.json
├── build.gradle.kts                       # Root Gradle build configuration
└── settings.gradle.kts                    # Gradle module configuration
```

---

## Getting Started

### 1. Configure Local Credentials (Never Committed to Git)
`local.properties` and `.env` are gitignored so credentials are never pushed to GitHub.

Create `local.properties` in the project root:
```properties
sdk.dir=C\:\\Path\\To\\Your\\Android\\Sdk
SUPABASE_URL=https://your-project-id.supabase.co
SUPABASE_ANON_KEY=your-supabase-publishable-or-anon-key
```

*(Never place a Supabase `service_role` key or `GEMINI_API_KEY` inside `local.properties` or Android source files.)*

### 2. Supabase Backend Setup
1. Create a Supabase project and enable the **Email** auth provider under **Authentication → Sign In / Providers**.
2. Create `public.profiles` (with `on_auth_user_created` trigger), `public.tremor_records`, `public.check_email_exists`, and RLS policies for `authenticated` users.
3. Deploy the `gemini-chat` Edge Function (`verify_jwt = true`) and add your Gemini key as a server-side secret under **Edge Functions → Secrets**:
   - **Name:** `GEMINI_API_KEY`
   - **Value:** `your-gemini-api-key`

### 3. Build & Run Unit Tests

Open in **Android Studio** (JDK 21, Android SDK 35) or run from terminal:

```bash
# Run unit tests
./gradlew testDebugUnitTest

# Build debug APK
./gradlew assembleDebug
```

Install the generated APK on an Android device (API 26+) with an accelerometer to capture live sensor recordings.

### 4. Offline ML & DSP Pipeline
See [ml_tooling/README.md](ml_tooling/README.md) for virtual environment setup, dataset ingestion, subject-wise cross-validation, ONNX export, and `pytest` verification.
