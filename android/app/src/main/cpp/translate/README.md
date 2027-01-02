# The translator for second captions

`libtranslate.so`: Mozilla's translator, the part of [mozilla/translations](https://github.com/mozilla/translations)
under `inference/`, at commit `69c16b73f5e907466799d79e14b8df2241479c41`, with our JNI face.

- The sources and their parts are fetched by `CMakeLists.txt` at pinned commits with checksums. Without a network,
  set `OBSD_TRANSLATE_SOURCE` and `OBSD_PCRE2_SOURCE`.
- Our changes are in `patches/`.
- Licences: `docs/licenses/Translator-MPL-2.0.txt` and `Translator-third-party.txt`. No GPL or LGPL file is compiled
  in. The splitter's `nonbreaking_prefixes` files are LGPL: the list of abbreviations is our own.
- The models are downloaded by the app (`src/main/resources/translate/downloads.tsv`, from Mozilla's model registry).
- The tests that run it for real are `TranslatePathTest`; build it for a computer as the top of `CMakeLists.txt` says.
