# Berhan AI (ብርሃን) — Offline STEM Tutor for Android
> **An offline educational app that runs small language models directly on Android phones, with no internet connection needed.**

![Platform: Android ARM64](https://img.shields.io/badge/Platform-Android%20ARM64-green.svg)
![Data: 0 KB](https://img.shields.io/badge/Data%20Consumed-0%20KB-emerald.svg)
![Network: Air-Gapped](https://img.shields.io/badge/Network-100%25%20Airplane%20Mode-red.svg)
![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)

---

## 1. Problem Statement & Motivation
When I was in grade 12, the government shut off the internet across the Amhara region, and I had no way to get online to prepare for my exams. In August 2026, with tension rising between the federal government and the TPLF, I was worried that internet shutdowns could happen again in those two regions. That worry is where this project started. I spent about a month learning what I was missing, then built the app over roughly three months, building on what I already knew and working entirely inside Android Studio. Most of that time went into debugging it and making it fit on low-memory phones.

Berhan AI is now being used by students at my school, and it is fully functional and works well, with a few remaining issues on some phones that I am still debugging. The risk of war and blackouts feels lower now, but the tool is still useful for students who have no internet access, or who spend a lot of money on mobile data to use AI tutors.

Cloud-based AI tutors are hard to use for these students: mobile data is expensive, and electricity is often unreliable. **Berhan AI** was built with a **$0 budget** to bring university-level STEM and national entrance exam tutoring onto the phone itself, using **0 KB of mobile data** and **zero cloud dependencies**, even on low-memory devices.

---

## 2. Architecture & Optimizations

```text
┌──────────────────────────────────────────────────────────┐
│ Berhan AI Native Core                                    │
│                                                          │
│ [User Query / EUEE Exam Search]                          │
│        │                                                 │
│        ▼                                                 │
│ ┌──────────────┐   POSIX direct mmap   ┌───────────────┐ │
│ │ SQLite Store │ ────────────────────▶ │ /sdcard/      │ │
│ │ (Universal)  │   (Zero Storage       │ Download/     │ │
│ │              │    Duplication)       │ *.gguf        │ │
│ └──────────────┘                       └───────┬───────┘ │
│                                                │         │
│                                                ▼         │
│                                   ┌─────────────────────┐│
│                                   │ C++ llama.cpp JNI   ││
│                                   │ (ARM64 Optimized)   ││
│                                   └──────────┬──────────┘│
│                                              │           │
│                                  Streaming Tokens        │
│                                              ▼           │
│                                   ┌─────────────────────┐│
│                                   │ Offline KaTeX JS    ││
│                                   │ (Rendered Math)     ││
│                                   └─────────────────────┘│
└──────────────────────────────────────────────────────────┘
```

### Key Technical Highlights:
1. **Zero-Copy Flash Ingestion (`mmap`):** Default Android file pickers duplicate incoming 800 MB model weights into hidden `filesDir` storage. Berhan AI directly memory-maps GGUF files from `/sdcard/Download/` via POSIX paths, completely eliminating duplicate flash writes and conserving device storage.
2. **Sub-700 MB Active RAM Budget:** Optimized parameter inference to achieve a **663 MB - 701 MB** resident set size (VmRSS), allowing comfortable execution on entry-level 2 GB RAM Android hardware.
3. **Resilient Offline Retrieval (Samsung OneUI Workaround):** Rather than relying on cloud vector stores or `FTS5` (which Samsung strips from its native SQLite C-build), implemented universal relational search over Ethiopian University Entrance Examination (EUEE) practice sets.
4. **Autonomous KaTeX Typesetting:** Bundled local JavaScript and CSS renderers to format mathematical equations offline without network requests.
5. **JNI Continuation Byte Safety:** Handled multi-byte UTF-8 token boundaries across the native JNI bridge to prevent `SIGABRT` aborts during mathematical derivation streams.

---

## 3. Benchmarks
Tested on a Samsung phone (Exynos 990 / ARM64) in airplane mode:

| Model Architecture | Quantization | Total Weight Size | Peak Resident RAM | Generation Speed | Target Hardware Tier |
|:---|:---|:---|:---|:---|:---|
| **Qwen-2.5-0.5B-Instruct** | INT4 (`Q4_K_M`) | **~390 MB** | **663 MB - 701 MB** | **~6.7 - 9.8 Tok/s** | Low-End (2 GB - 3 GB RAM) |
| **Llama-3.2-1B-Instruct** | INT4 (`Q4_K_M`) | **~740 MB** | **~1,059 MB** | **~6.2 Tok/s** | Mid-Range (4 GB+ RAM) |

---

## 4. Model Weights & App Setup
This engine executes quantized GGUF weights locally on device:
1. Download either model:
   - [Qwen2.5-0.5B-Instruct-Q4_K_M.gguf](https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF) (Recommended for 2GB phones)
   - [Llama-3.2-1B-Instruct-Q4_K_M.gguf](https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF)
2. Transfer the `.gguf` file to your Android device's `/sdcard/Download/` folder.
3. Install `Berhan_AI_v1.0.apk` on your device.
4. Launch Berhan AI in Airplane Mode → select the model → begin studying.

---

## Author & Maintainer
**Gbredngle Kassaw**  
*Software & Edge Systems Developer*  
GitHub: [@GbredngleK](https://github.com/GbredngleK)  
*Addis Ababa, Ethiopia*
