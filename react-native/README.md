# Council — React Native

The React Native (Expo) rebuild of Council, for Android first and iPhone later, from one codebase. The Java app on `main` stays as it is until this one replaces it.

It does everything the Java app does: agents answer, review each other for up to two rounds, and one writes the best answer; agents, models and roles can be edited; API keys stay in the phone's secure storage; history keeps the last 40 questions on the phone; answers can be copied, shared and reported; the mic fills in the question; and it speaks the same 22 languages, with right-to-left layouts for Arabic and Urdu.

## Layout

| Path | What it is |
|---|---|
| `App.tsx` | Top bar, tabs, back button, which screen is shown |
| `src/screens/` | Ask, Agents, Edit agent, History |
| `src/RunView.tsx` | A question and its answers (live and saved) |
| `src/council.ts` | The discussion: rounds, reviews, final answer (same prompts as the Java app) |
| `src/providers.ts` | Anthropic, OpenAI and Google calls over HTTPS |
| `src/store.ts` | Agents, settings and history files; API keys in secure storage |
| `src/i18n/` | The 22 languages, converted from `../res/values*/strings.xml` by `scripts/strings-to-json.py` |
| `design-system/` | My design system (private git submodule): every colour, type style, icon and component comes from it |

## Run

```bash
git submodule update --init
npm install
npx expo run:android
```

## Same app on Google Play

Package name `com.local.council` and version code 4, so it updates the existing listing when signed with the same key. Keys saved in the Java app don't carry over: people add them again once.
