# The Music section

Task 141 and ADR 0077 of the server repository. The section is code of its
own, too large to live as strings of `ci/patch.py`: these are real sources,
which the patch copies into the app (`music()`), and Gradle compiles them with
the app in the build job (`ci/build.sh`). A file here that does not compile
fails the build like any file of the app.

- `java/` goes to `TMessagesProj/src/main/java` as it is. Everything is in the
  package `org.telegram.pluma.music`, which upstream does not have; the patch
  replaces no file of upstream, and the package holds these files alone.
  - `PlumaMusic.java`: the entry of the section: whether there is one
    (`pluma_music` of the app config and the capability of the build), its
    screen for the app's tabs, and the updates that are its own.
  - Playing: `PlumaMusicPlayer.java` (what the app's player asks of the
    section, the request for a track's file, the reports to the server),
    `PlumaMusicFile.java` (the file of a track in a message, of the queue or of a
    chat), `PlumaMusicMessage.java` (a message that is in no chat),
    `PlumaMusicQueue.java` (what plays after what), `PlumaMusicPlace.java`
    (where the listening stopped, kept on the device and on the server), `PlumaMusicRules.java`
    (what an error means, where a track starts; no Android in it).
  - The server's answers: `PlumaMusicApi.java`, `PlumaMusicPages.java` (lists
    given in pages), `PlumaMusicLibrary.java` (the hearts),
    `PlumaMusicHome.java`, `PlumaMusicSearch.java`, `PlumaMusicCovers.java`
    (pictures the server finds after its answer).
  - In a message: `PlumaMusicMedia.java` (what a track, an album and a playlist
    are to the app and to the server, and how they are told in a line),
    `PlumaMusicBubble.java` (the line of a track), `PlumaMusicChat.java` (the
    menu, the card, forwarding), `PlumaMusicShare.java` (the window of sharing
    and sending), `PlumaMusicTimecode.java` with `PlumaMusicLine.java` and
    `PlumaMusicPreview.java` (the timecode, its line and what is heard while it
    moves), `PlumaMusicAttach.java` with `PlumaMusicAttachCell.java` (the
    paperclip).
  - The player: `PlumaMusicPlayerSheet.java`, `PlumaMusicLyrics.java`,
    `PlumaMusicNext.java` (the queue), `PlumaMusicGlyph.java`,
    `PlumaMusicStage.java` (the picture: the cover or the clip in its place),
    `PlumaMusicSkip.java` (a double tap at its side), `PlumaMusicClip.java`,
    `PlumaMusicClipSwitch.java`, `PlumaMusicClipControls.java` (over the whole
    screen), `PlumaMusicDownloadSign.java`.
  - Others: `PlumaMusicListening.java`. The device:
    `PlumaMusicDownloads.java`, `PlumaMusicDownloadsActivity.java`.
  - The screens: `PlumaMusicScreen.java` (what they share),
    `PlumaMusicActivity.java` (the tab: home, library, search) with
    `PlumaMusicHeader.java` and `PlumaMusicBar.java` (the way around it, at the
    side of the screen), `PlumaMusicCollectionActivity.java` (an album, a
    playlist, a mix, a chart), `PlumaMusicArtistActivity.java`,
    `PlumaMusicListActivity.java` (a part of the library, the history), and
    `PlumaMusicActions.java` (the menus, the dialogs, what a tap does).
  - The views: `PlumaMusicUi.java`, `PlumaMusicItem.java`,
    `PlumaMusicCells.java`, `PlumaMusicTrackCell.java`,
    `PlumaMusicShelfCell.java`, `PlumaMusicSquareCard.java`,
    `PlumaMusicCoverView.java`, `PlumaMusicSkeleton.java` (what is coming), `PlumaMusicPalette.java` (the colours of drawn
    cards by their place: neighbours never share one; no Android in it).
  - `TL_plumaMusic.java`: a class for every constructor and method of
    `pluma_own.tl`.
  - `PlumaMusicSchema.java`: the version of the schema this build declares
    (`CAPABILITY`; 0 declares nothing), and what follows from it.
- `pluma_own.tl`: the section's schema, a copy of the server's
  `tools/tllayergen/schema/pluma_own.tl`. A change there is copied here, with
  the classes; the ids of released constructors never change.
- `strings.json`: the section's texts, one table for the five clients: each
  string has the key of every client and its text in each language some client
  bundles. The file is the same in pluma-android, pluma-desktop, pluma-ios,
  pluma-macos and pluma-web, and so are `ci/music.py`, which checks it, and
  `ci/music_test.py`: a new string goes into all five, also when one client
  alone shows it (`PLUMA_CLIENT_REPOS=<checkouts> python3 ci/music_test.py`
  compares them). The app takes its keys (`PlumaMusic…`) in the languages it
  bundles (`MUSIC_FOLDERS`), and the patch adds them to the `strings.xml` of
  each; the server's `pkg/langpack/own.json` has them in every language of its
  packs.

The edits of the app's own code that call the section are `MUSIC_EDITS` of
`ci/patch.py` (`MusicAppTest`); `ci/PlumaMusicRulesTest.java` runs the rules and
the palette on a JVM.

To see the section before the capability is declared, build with
`CAPABILITY = 1` in the patched tree (never in the repository) against a stand
whose app config has `"pluma_music": true`.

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
  fails. So does `R.string.PlumaMusic…` that the table lacks. A key the app does
  not use passes: the string may be another client's.
- **Every language.** Each string has a key of each of the five clients and a
  text in every language the app bundles, on one line, without a parameter (the
  table has no form for them yet), as resource text, naming no address and not
  Telegram; upstream has none of the keys.
- **The schema** (`music_schema()`, `MusicSchemaTest`). Every line of
  `pluma_own.tl` has the CRC32 of its text as its id and a class with that id;
  the classes read and write the bytes a test makes from the file
  (`ci/PlumaMusicSchemaTest.java`, on a JVM). `initConnection` is built in one
  place and says the version `PlumaMusicSchema.CAPABILITY` has.
- **No engine.** Neither the sources nor anything else in this repository
  names the engine behind the section (`ENGINE_NAME_SHA256`;
  `test_repository_never_names_the_engine`).
