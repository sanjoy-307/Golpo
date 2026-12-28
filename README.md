# গল্পকার (Golpokar) — Android Cartoon Studio

গল্পকার একটি Kotlin + Jetpack Compose ভিত্তিক Android কার্টুন স্টুডিও অ্যাপ, যেখানে স্বাভাবিক বাংলা/ইংরেজি প্রম্পট বা ভয়েস কমান্ড থেকে গল্প, চরিত্র, সংলাপ, আলাদা কণ্ঠস্বর, দৃশ্য, অ্যানিমেশন ও MP4 ভিডিও তৈরি করা যায়।

> **Preview Notice (`dda.omnidevicelab.google`):**
> Google AI Studio-এর স্ট্রিমিং ইমুলেটরে `"dda.omnidevicelab.google's server IP address could not be found"` দেখালে এটি **বাহ্যিক DNS/নেটওয়ার্ক সমস্যা** (অ্যাপ কোডে কোনো `omnidevicelab` বা `WebView` নির্ভরতা নেই)। অ্যাপের নিজস্ব **PreviewScreen** সম্পূর্ণ নেটিভ Compose Canvas-এ অফলাইনে কাজ করে — বিস্তারিত দেখুন [`KNOWN_LIMITATIONS.md`](KNOWN_LIMITATIONS.md)।

## মোবাইল থেকে Debug APK ডাউনলোড
এটি একটি **Debug APK** (Play Store Release APK নয় — প্রাইভেট upload keystore ছাড়া সাইন্ড)।

1. **Actions Artifacts (সবচেয়ে নিরাপদ):**
   উপরের **Actions** ট্যাব → **`Build Debug APK`** → সর্বশেষ রান → নিচে **Artifacts** থেকে **`golpokar-v1.0-debug-apk`** ডাউনলোড করুন।
2. **Releases:**
   ট্যাগ `v*` পুশ বা `Release Golpokar APK` workflow চালালে **Releases** সেকশন থেকে **`golpokar-v1.0-debug.apk`** ও **`SHA256SUMS.txt`** পাওয়া যাবে।
3. **ফোনে ইনস্টল:**
   `golpokar-v1.0-debug.apk`-এ ট্যাপ করুন → প্রয়োজন হলে **"Install unknown apps"** অন করুন → **Install**।

## সর্বশেষ Verified Debug APK তথ্য
- **File:** `golpokar-v1.0-debug.apk`
- **Type:** Debug APK (Not Release-signed)
- **Package (`applicationId`):** `com.aistudio.cartoonstudio.kzmpxr` (`versionCode=1`, `versionName=1.0`, `minSdk=24`, `targetSdk=37`)
- **Size:** `26,705,959 bytes` (`25.47 MiB`)
- **SHA-256:** `4efa613f981d2e55a9461210d71756736f4602f5f8dfaebae77b9dccc5076102`
- **Verified UTC:** `2026-12-28T15:51:55Z`
- **Signature:** Verified (`APK Signature Scheme v2 = true`, 1 signer, Android Debug keystore)
- **Real Device Verified:** `NO` (ফিজিক্যাল Android ডিভাইসে এখনও যাচাই বাকি)

## ডকুমেন্টেশন ও রিপোজিটরি সূচি
- [`ARCHITECTURE.md`](ARCHITECTURE.md) — আর্কিটেকচার, AI পাইপলাইন, রেন্ডারিং ও নেটিভ প্রিভিউ ডিজাইন
- [`BUILD.md`](BUILD.md) — JDK 21, SDK 37, Debug বনাম Release বিল্ড, Firebase ও Secrets নীতি
- [`TESTING.md`](TESTING.md) — ইউনিট/রিগ্রেশন টেস্ট, ৭২০-ভিডিও ক্যাম্পেইন ও Real Device চেকলিস্ট
- [`RELEASE_NOTES.md`](RELEASE_NOTES.md) — v1.0 পরিবর্তন, ফিক্স ও রিলিজ মেটাডেটা
- [`KNOWN_LIMITATIONS.md`](KNOWN_LIMITATIONS.md) — OmniDeviceLab প্রিভিউ ব্লকার, Release signing ও সীমাবদ্ধতা
- [`docs/DEMO_VIDEO_INDEX.md`](docs/DEMO_VIDEO_INDEX.md) — ৭২০টি ক্যাম্পেইন ভিডিওর সূচি ও Git স্টোরেজ স্ট্র্যাটেজি (`docs/demo_720_manifest.json`)

## CI/CD Workflows (`.github/workflows/`)
- `build-apk.yml` — প্রতিটি push-এ নতুন Debug APK বিল্ড, সিগনেচার/SHA-256 যাচাই ও Artifact আপলোড
- `test-and-lint.yml` — push ও PR-এ কোর রিগ্রেশন টেস্ট রান ও রিপোর্ট আপলোড
- `release.yml` — `v*` ট্যাগ বা manual dispatch-এ Debug APK রিলিজ (এবং GitHub Secrets সেট থাকলে Release APK)

## ভিডিও স্টোরেজ স্ট্র্যাটেজি
লোকাল ক্যাম্পেইনে তৈরি ভারী `.mp4` ফাইল (~480 MiB; `campaign_720/` ~45 MiB) `.gitignore`-এ বাদ দেওয়া হয়েছে। জেনারেটর কোড এবং ৭২০টি ভিডিওর পূর্ণ মেটাডেটা ইনডেক্স (`docs/demo_720_manifest.json`) রিপোজিটরিতে ট্র্যাক করা আছে।
