# Dragoman

*A dragoman was the interpreter between two peoples; the word shares its root with the Persian ترجمان
(tarjomān).*

An Android app for two people who don't speak each other's language. Put the phone between them, tap the
microphone, and talk. The app notices who is speaking by the language, writes down what is said, and shows
it translated in the box of the *other* person.

With German and Farsi (the languages it starts with):

- The German speaks → the upper box shows it in Farsi, with the German small beneath.
- The Iranian speaks → the lower box shows it in German, with the Farsi small beneath.

Everything runs on the phone. Internet is only used to download languages; neither sound nor text is stored
or sent anywhere.

## Installing

Download the APK from the [latest release](https://github.com/shahshahani-ee/dragoman/releases/latest) on the
phone and open it; Android asks once whether the browser may install apps. It needs Android 8 or later on a
64-bit phone, and room for the languages (German and Farsi together: 129 MB).

## Using it

- **Languages:** tap the language in a box to choose another. There are 76, in any combination of two that
  don't sound the same. They are downloaded when needed and can be removed in the same list.
- **Face to face:** the button left of the microphone turns the upper box around for somebody sitting
  opposite. With the phone on its side the boxes stand next to each other.
- **Wrong language?** Tap the text and choose "This was …": it is written down again in the other language.
  Where the app isn't sure, it asks by itself.
- **Only the translation?** Each box has a switch, "Original", for the text in the language it was spoken in.
- It stops listening when it is left, and after ten minutes in which nobody speaks.

## How it works

| Part | Where |
|---|---|
| Speech to text, speech detection, telling languages apart | [tinyasr](https://github.com/dkaraush/tinyasr), in `vendor/tinyasr` |
| Translation | [tinytranslate](https://github.com/dkaraush/tinytranslate), in `vendor/tinytranslate` |
| Who speaks when, and in which language | `native/src/conversation.rs` |
| Connection to Kotlin | `native/src/jni_api.rs`, `app/.../engine/Native.kt` |
| Languages and their downloads | `app/.../language/` |
| The conversation as the app sees it | `app/.../talk/` |
| Screens | `app/.../ui/` |

`app/src/main/assets/languages.json` lists the languages and the size and hash of each download. It is made
by `tools/make_catalog.py` and points to one fixed version of the two repositories.

## Building

Needs Android Studio's JDK, NDK 25.2.9519653, and Rust with the targets `aarch64-linux-android` and
`x86_64-linux-android`.

```bash
./gradlew :app:assembleDebug          # app/build/outputs/apk/debug
./gradlew :app:testDebugUnitTest
cd native && cargo test --profile quick --lib
```

For a release, put the key in `keystore.properties` (never in git): `storeFile`, `storePassword`,
`keyAlias`, `keyPassword`. Without it the release is signed with the debug key, which is fine for trying it
but not for giving it to others.

`tools/talk_on_device.py` puts a recorded conversation on a device or emulator for `ConversationTest`, which
downloads the languages, plays it and checks who said what.

## License

Dragoman is licensed under the Apache License 2.0, see [LICENSE](LICENSE).

It contains work of others under their own licenses:

- tinyasr and tinytranslate: Apache-2.0, see `vendor/*/LICENSE`.
- Silero VAD, which detects speech: MIT, see [silero_vad.LICENSE](native/assets/silero_vad.LICENSE).
