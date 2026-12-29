<p align="center"><img src="docs/icon.png" width="120" alt=""></p>
<h1 align="center">Contraluz</h1>
<p align="center">A photo editor for Android and iPhone. Free, with no ads, no account and no subscription.</p>
<p align="center"><b>English</b> · <a href="README.es.md">Español</a></p>

*Contraluz* is Spanish for backlight: the light that comes from behind and draws the outline of whatever stands in front of it.

## Install it

### On Android

1. On your phone, [download the latest version](../../releases/latest/download/contraluz.apk) and open the file.
2. The first time, Android asks for permission to install apps from your browser. Allow it.
3. Open Contraluz. A short guide shows what you can do.

You need Android 10 or later and a 64-bit ARM processor. It works on any brand; a mid-range or high-end phone with 6 GB of memory or more is recommended. The app is in English and Spanish: it follows your phone's language, and you can change it in Settings.

### On an iPhone

Contraluz is not on the App Store. You install it with your own Apple account, for free:

1. Install [AltStore Classic](https://altstore.io) by following its guide. You need a computer the first time.
2. On your iPhone, [download contraluz.ipa](../../releases/latest/download/contraluz.ipa) and open it with AltStore.

With a free account, Apple requires renewing the app every 7 days. AltStore does it on its own while your iPhone and your computer are on the same network, and your edits are kept. You need iOS 16 or later. So far we have only tested it on the simulator, not on a real iPhone: if something fails, let us know.

When there is a new version, the app tells you in the gallery and shows what changed.

## What you can do

**Without a key or an account, offline:**

- **Light and color**: exposure, highlights, shadows, curves, an 8-color mixer, grading, and black and white.
- **Presets**: 30 included, with adjustable strength, plus the ones you save.
- **Effects and detail**: texture, clarity, dehaze, glow, vignette, grain, sharpening and noise reduction.
- **Masks**: adjust only the subject, the background, the sky, a light or color range, or what you paint.
  - Combine them, for example the sky minus the subject.
  - Blue sky is separated even between leaves and branches. You can expand, contract or smooth the edge of what was detected.
  - The brush has size, feather and opacity. With a pressure-sensitive pen, pressing harder makes the stroke thicker.
- **Blur**: your phone measures how far away everything is and blurs gradually, like a real lens. Choose what stays in focus and one of five lens shapes for the lights in the background.
- **Light by depth**: brighten or darken the foreground and the background separately.
- **Crop and fixes**: aspect ratios, straightening, perspective, and removing spots or wires.
- **History**: every change stays in a list. Save named points and go back to them whenever you like.

**With your own OpenRouter key:**

- **Ask for changes in your own words**, such as “remove the people in the background”. The app finds the area, or you paint it yourself.
- **Add reference images**, or draw arrows and sketches on the photo to show what you mean.
- **Describe a style** and the controls move for you.
- **Select with words**: type “the shirt” and its mask is created.
- **Compare up to four models** at once and keep the best result.

Each AI change is a layer that you can hide, fade, refine or delete. Your original photo is never touched.

## Why you bring your own key

Color, light, crop, masks and everything in the first list run on your phone and cost nothing. Generating images with online AI is different: every request has a price. Contraluz is a free project, so instead of charging a subscription or limiting the app, it lets you connect your own key. That means:

- **You choose the model.** One key gives you models from Google, OpenAI, Microsoft, Black Forest Labs and others, and you can switch on every edit.
- **You pay only for what you use**, directly to OpenRouter. Contraluz doesn't add anything on top.
- **The key is yours.** It is stored encrypted on your phone and used only to talk to OpenRouter. If you already have an OpenRouter key, you can use it.

Contraluz currently works with [OpenRouter](https://openrouter.ai) keys only. Without a key, the online AI features stay locked and the rest of the app works normally.

## Create your key

1. Create an account at [openrouter.ai](https://openrouter.ai).
2. Add credit on the [Credits page](https://openrouter.ai/settings/credits). $5 is plenty to start.
3. Go to [Keys](https://openrouter.ai/settings/keys) and create one. You can set a spending limit on it, which is a good idea.
4. Copy it right away, because OpenRouter shows it only once.
5. In Contraluz, open **Settings**, paste it under **API key** and tap **Save**.

Treat the key like a password: anyone who has it can spend your credit. You can delete it from OpenRouter at any time.

### How much does it cost?

These estimates come from our own tests with real photos in December 2026, using the model that is selected by default (Nano Banana 3):

| What you do | Approximate cost |
| --- | --- |
| One AI edit | $0.08 to $0.10 |
| 5 photos, right on the first try | $0.50 |
| 5 photos, three tries each | $1.50 |
| One edit comparing the four suggested models | $0.25 |

So $5 covers around 50 edits. OpenRouter adds [its own fee](https://openrouter.ai/docs/faq) when you buy credit: a $5 card purchase came to $5.80 when we checked. Prices change from time to time. The app shows an estimate when you choose a model and the real cost when it finishes; both cover only the image, and reading the photo and your request adds about $0.02.

## Your photos and your privacy

- Your photos stay on your phone. Detecting the subject, the sky and the depth also happens there.
- Only when you use online AI, a reduced copy of the photo, or of the part you are editing, is sent to OpenRouter along with the images you attach.
- Apart from that, the app only asks GitHub whether there is a new version.

## Ideas or problems?

[Open an issue](../../issues) and tell us what happened, your phone model and your app version. If the app closed or runs slowly, you can attach the report from **Settings > Diagnostics**; it never includes your photos or your key. Issues on GitHub are public, so don't attach photos you wouldn't want others to see.

---

## Technical details

Contraluz is open source under the [MIT license](LICENSE), and you are welcome to fork it. Pull requests from other people are not being accepted for now; ideas and bug reports are, as issues. Third-party components are listed in [NOTICE.md](NOTICE.md).

### Build

You need JDK 17 or later, Android SDK 36 and Python 3.

```sh
pip install onnx numpy
python3 tools/prepare_models.py   # downloads the on-device AI models (only once)
./gradlew assembleDebug
```

To sign a release build, set `CONTRALUZ_KEYSTORE` and `CONTRALUZ_KEYSTORE_PASSWORD` and run `./gradlew assembleRelease`. The icon is generated with `python3 tools/make_icon.py`.

### iPhone

The iPhone app is built from the same code, with Kotlin Multiplatform. To see it on the simulator you need a Mac with Xcode 16 or later: `bash tools/ios_simulator.sh`. The details are in [ios/README.md](ios/README.md) (in Spanish).

### Releases

Every merge to `main` that changes the app publishes a new version within minutes: `.github/workflows/release.yml` runs the tests, signs the APK and creates the release, with the titles of the included PRs as release notes.

- The number goes up by itself (0.5.0, 0.5.1, 0.5.2…). For a big change, raise `contraluz.version` in `gradle.properties` within the PR.
- Changes that only touch documentation publish nothing. To skip any other merge, include `[skip ci]` in its message.
- It needs the secrets `CONTRALUZ_KEYSTORE_BASE64` and `CONTRALUZ_KEYSTORE_PASSWORD`. Pull requests from forks have no access to them.

### How it is made

| Folder | Contents |
| --- | --- |
| `model/` | Adjustments, presets and curves. `Edit` is immutable and describes everything done to a photo. |
| `render/` | OpenGL ES 3 engine (Metal on iOS). A single shader develops the photo on screen and on export. |
| `ai/` | Scene analysis with ONNX Runtime, the OpenRouter client, and fitting what is generated to the photo. The list of suggested models is in `assets/models.json`. |
| `ui/` | Compose interface. |
| `res/values`, `res/values-es` | The app's texts, in English and Spanish. |
