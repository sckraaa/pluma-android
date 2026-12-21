# The Music section

Task 141 and ADR 0077 of the server repository. The section is code of its
own, too large to live as strings of `ci/patch.py`: these are real sources,
which the patch copies into the app (`music()`), and Gradle compiles them with
the app in the build job (`ci/build.sh`). A file here that does not compile
fails the build like any file of the app.

- `java/` goes to `TMessagesProj/src/main/java` as it is. Everything is in the
  package `org.telegram.pluma.music`, which upstream does not have; the patch
  replaces no file of upstream, and the package holds these files alone.
  - `PlumaMusic.java`: the entry of the section, what the app opens to show it.
  - `PlumaMusicActivity.java`: its screen, empty for now. Nothing opens it yet;
    task 145 puts the section in place of News, behind the server's
    `pluma_music`.
  - `TL_plumaMusic.java`: a class for every constructor and method of
    `pluma_own.tl`.
  - `PlumaMusicSchema.java`: the version of the schema this build declares
    (`CAPABILITY`, 0 until task 156), and what follows from it.
- `pluma_own.tl`: the section's schema, a copy of the server's
  `tools/tllayergen/schema/pluma_own.tl`. A change there is copied here, with
  the classes; the ids of released constructors never change.
- `strings.json`: the section's texts, `{key: {language: text}}`, the shape of
  a pack of the server's `pkg/langpack/own.json` (which has them in every
  language of the server's packs). Here every key has every language the app
  bundles (`MUSIC_FOLDERS`) and no other; the patch adds them to the
  `strings.xml` of each.

What the patch checks (`ci/patch.py`, tests in `MusicTest` of
`ci/patch_test.py`):

- **Only Pluma** (ADR 0077, section 12). No string literal of the sources and
  no text of the table names a host, an IP address or a URL: a scheme
  (`https://`, `content://`, `https` alone), an IPv4 or IPv6 address,
  `localhost`, or a dotted name ending in a top-level domain the check knows
  (every country's and the common generic ones). `MUSIC_HOSTS_ALLOWED` lets
  hosts of Pluma through; it is empty: the addresses come from the server.
  Comments are not literals and may cite links.
- **Texts are keys.** A literal with a letter given to a method that shows text
  (`setText`, `setTitle`, `makeText` and the others of `MUSIC_TEXT_SINKS`), or a
  key of the language pack by its name (`LocaleController.getString("…")`),
  fails. So does `R.string.PlumaMusic…` that the table lacks, and a key of the
  table nothing uses.
- **Every language.** Each key has a text in every bundled language, with the
  format of the English (`%1$s` and the like), as resource text, naming no
  address and not Telegram; upstream has none of the keys.
- **The schema** (`music_schema()`, `MusicSchemaTest`). Every line of
  `pluma_own.tl` has the CRC32 of its text as its id and a class with that id;
  the classes read and write the bytes a test makes from the file
  (`ci/PlumaMusicSchemaTest.java`, on a JVM). `initConnection` is built in one
  place and says the version `PlumaMusicSchema.CAPABILITY` has.
- **No engine.** Neither the sources nor anything else in this repository
  names the engine behind the section (`ENGINE_NAME_SHA256`;
  `test_repository_never_names_the_engine`).
