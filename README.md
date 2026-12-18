# Council

Ask several AI models the same question; they read each other's answers, improve their own, and one writes the final answer. Uses your own API keys (Anthropic, OpenAI, Google), stored encrypted on the phone.

Native Android app written in Java, no third-party UI libraries. Minimum Android 8 (Gallery and Recorder: Android 11); targets Android 16.

## Build
```bash
ANDROID_HOME=~/Library/Android/sdk ./build.sh
```

Or with Gradle (Gradle 8.11, JDK 17): `gradle assembleRelease`.

Without your own signing key the build uses Android's debug key.

## Languages
The app follows the phone's language: English, Hindi, Urdu, Bengali, Marathi, Tamil, Telugu, Gujarati, Punjabi, Arabic, Spanish, Portuguese, French, German, Indonesian, Russian, Turkish, Japanese, Korean, Chinese (Simplified) and Vietnamese, with right-to-left layouts for Arabic and Urdu. Corrections from native speakers are welcome: the text lives in `res/values-<language>/strings.xml`.

## Licence
Apache License 2.0, see [LICENSE](LICENSE).
