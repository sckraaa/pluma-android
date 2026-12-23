# Pluma for Android

Builds of the official Telegram Android app ([DrKLO/Telegram](https://github.com/DrKLO/Telegram)) for a [Pluma](https://github.com/sckraaa/pluma) server, a self-hosted Telegram-compatible server. This project is not affiliated with Telegram.

The repository holds no copy of the app's code. CI fetches the upstream release pinned in [`upstream.env`](upstream.env), patches it with [`ci/patch.py`](ci/patch.py) and builds the APK. Every edit must match the upstream source exactly. If an update moves any of the edited places, the build fails; it never quietly produces a client that talks to Telegram.

## What the patch changes

- **Datacenter.** tgnet gets a single datacenter, the Pluma server (IPv4 address, optional IPv6 address, port). It is used for both the production and the test backend, and a fresh install starts on it.
- **Server key.** The server's RSA key and its fingerprint replace Telegram's keys.
- **Backup addresses.** The client does not look up backup addresses in Telegram's DNS and Firebase records.
- **App identity.** The app ID is `chat.pluma.app`, the name is "Pluma", and the app uses Pluma's `api_id`/`api_hash` ([`config/app.env`](config/app.env)).
- **Coexistence with Telegram.** The contacts account type and the MIME types of contact actions are Pluma's own, so the app can sit next to Telegram on one phone.
- **Build scope.**
  - Only the modules Pluma builds are included; the Huawei repository and plugin are removed.
  - The ABIs come from `config/app.env`: `arm64-v8a`, plus `x86_64` for an emulator.
- **Firebase.** The patch uses the given Firebase config, or a placeholder when none is given. With the placeholder there are no push notifications.
- **Brand.** Name, logo, link scheme and colours are Pluma's; see [Branding](#branding).
- **Birthdays.** The notice over the chat list of the contacts whose birthday is today shows although Pluma sells no Premium; upstream shows it only while Premium can be bought. It keeps Telegram's title, avatars and close button, and leads to the chat instead of the Premium gift sheet (task 020 of the server repository):
  - one contact: a tap opens the chat with them;
  - several: a tap lists them with their avatars, and a tap on one opens the chat with them;
  - its second line reads "Send Message" (the string `SendMessage`) instead of "Send them a Gift.";
  - closing it hides it as upstream does, without the toast that Premium can be gifted later in Settings, which has no such row in Pluma;
  - it no longer preloads the star gifts.
  - the chat it opens and the contact's profile offer no gift either: upstream checks there that Premium can be bought (`ChatActivityEnterView`, `ProfileActivity`).
- **Self-update** (task 054 of the server repository). The APK from the site updates itself, as Telegram's APK from its site does: the app asks the server (`help.getAppUpdate`), shows the update sheet and the side menu panel, downloads the APK over MTProto and opens the system installer.
  - Only the update places of upstream's standalone build are turned on (`ApplicationLoader.isSelfUpdatingBuild()`); the rest of the standalone build (its package, SMS jobs, the TON row) stays off. The sheet and the panel are the standalone module's files, copied as they are.
  - The version is `<upstream version>.<build>`, e.g. `12.9.1.57`, the build being the run number: Android compares versions part by part, so each build is newer than the one before. `versionCode` rises with it.
- **No AI message editor** (task 079 of the server repository). Pluma runs no language model, so nothing offers the AI editor (rewrite, proofread, style and translate a typed message: `messages.composeMessageWithAI`, `messages.composeRichMessageWithAI`, `aicompose.*`). The AI buttons of the message field, of the attachment caption and of the media caption never appear (`showAiButton`), and the AI buttons of the rich editor, full-screen and in the attachment menu, are hidden, its formatting panels without the empty group the style button sat in. The check fails when upstream adds another way to open the editor or to show a button. Dictated text (13.3) loses its AI styles ("Enhance") and the send button's menu its "Rewrite with AI", by the checks that already hide them in secret chats.
- **Voice transcription** (task 080 of the server repository). Voice and round messages keep upstream's transcribe button: everybody has Premium (task 071) and the server serves `messages.transcribeAudio`. Upstream already leaves the button off a view-once voice or round message (`ChatMessageCell.updateWaveform` requires `media.ttl_seconds == 0`, and the view-once player `SecretVoicePlayer` draws the same message in a `ChatMessageCell`); the server refuses to transcribe one. The patch changes nothing there and stops the build if the condition is no longer upstream's (`verify_transcribe_button` in `ci/patch.py`).
- **Speech recognition on the device** (task 121 of the server repository). Upstream recognizes speech on the phone since 13.3 (dictation, the text of a voice message being recorded, live captions, voice messages), with models the server gives (`messages.getTranscriptionModels`); without them none of it shows. Voice messages are recognized on the device by default here, for Premium too, where upstream takes the server's; the choice stays in Settings (`FEATURE_DEFAULT_EDITS`).
- **News** (13.4, the feed of channels in place of the Contacts tab; task 121) is in the app and shown only by the server: `news_feed` of the app config, "disabled" until it comes, "enabled" or "premium" to show it. The check fails when a second place reads the key.
- **Call quality** (task 077 of the server repository). The quality values of a private call come from the call's `custom_parameters`, the JSON the server sends with `phoneCall`; the app already passes it to tgcalls. A key that is absent, not a number or out of range keeps Telegram's value, so a call without them is Telegram's call (`CALL_PARAMETERS_EDITS` in `ci/patch.py`). Keys, units and ranges are the server's (`pkg/phonecalls/parameters.go`): its kbit/s count 1000 bit/s, while Telegram's own values below count a kbit as 1024 bit, as tgcalls writes them.

  | Key | Telegram | Range |
  |---|---|---|
  | `audio_ptime_ms`: Opus packet duration | 60 | 10–120 |
  | `audio_max_bitrate_kbps`: audio cap | 32 | 6–128 |
  | `audio_min_bitrate_kbps`: with it, the bandwidth estimate moves Opus between this and the cap | none (fixed at the cap) | 6–128 |
  | `audio_jitter_min_ms`: the receiver's jitter buffer floor | 50 | 1–500 |
  | `audio_rnnoise`: RNNoise on the microphone, as in group calls | off | `true`/`false` |
  | `video_max_bitrate_kbps`: camera cap | 1000 | 100–20000 |
  | `screen_max_bitrate_kbps`: screen cap | none (WebRTC's default by frame size) | 100–20000 |
  | `start_bitrate_kbps`: start of the bandwidth estimate | none (WebRTC's 300 kbit/s) | 30–20000 |
  | `screen_max_size_px`: long side of the screen capture | about 1000 | 320–3840 |

  The server's `video_fps` and `screen_fps` are not read: Android captures the camera and the screen at 30 frames per second, the value the server sends today.

- **Group calls end to end** (task 094 of the server repository, ADR 0060). Every group call is end-to-end, that of a group or a channel too; the server serves no other. Upstream encrypts only a conference. The patch gives a chat or channel call the conference's tde2e call object and keeps the interface of a chat call (`GROUP_CALLS_E2E_EDITS` in `ci/patch.py`):
  - the join asks the chain's last block and sends the user's key with the block that adds the user on it; the join's chain blocks go to the call object, which polls the chain from then on; a join that lost its height to another block (`CONF_WRITE_CHAIN_INVALID`) is made again on the new last block, as tdesktop does (upstream ends a conference there); it gives up after 10 refusals in a row after which the last block did not change, and while the chain moves it keeps trying, at most 100 attempts per join (ADR 0060 §5: everyone rejoining at once after an SFU restart gets one join through per round);
  - tgcalls encrypts the frames of every group call; a chat call keeps three video layers, a conference sends one, as upstream;
  - since 13.3 the app runs group calls on tgcalls' engine over WebRTC's PeerConnection unless `android_group_call_engine` of the app config says "custom"; Pluma's SFU was checked with the custom engine, which also sends the reports below, so it is the default (`GROUP_ENGINE_EDITS`);
  - the emoji of the call's key show in every group call; the participant list of an end-to-end call is loaded at once (up to `conference_call_size_limit`), and those who left are removed from the chain only once the whole list is known;
  - self-recovery (ADR 0060 §5): a sticky tde2e error of the call object, a chain the client stays behind for 12 s, `GROUPCALL_FORBIDDEN` on any request to the chain (a read or a write), or 15 s in which frames come in and none of any sender decrypts while the client's own chain is current, makes the client join again with a new key, as tdesktop does on any tde2e failure; one sender that alone fails does not. At most three times in a rolling five minutes, after 0, 2 and 5 s plus up to 1 s at random, then the call ends with the message `PlumaCallEncryptionFailed`, in every bundled language. Joins again after a lost connection and the retries of a join on a new last block do not count;
  - every 5 s after a join, only while the data channel of the main connection is open, the client reports the state of its encryption to the SFU over that channel as `PlumaE2EStatus` v1 (ADR 0060 §5; `E2E_STATUS_FIELDS`): `seq` from 1 after each join, the applied height of sub-chain 0 and the hash prefix of its block as the server stores it, the offsets each sub-chain is polled from, the sticky tde2e error, the epochs it encrypts with and those of the frames it decrypted or refused, its frames encrypted and failed, and per sender (at most 100, sorted by user) the frames decrypted and refused by reason with the time since the last decrypted one. Counters are deltas since the last report, a report not sent leaves them to the next, and a report stays under 16 KiB. No key, nonce, emoji or frame bytes. tgcalls (`TMessagesProj/jni/tgcalls`, the submodule the build uses) gets a method to send such a message over its data channel and to tell whether the channel is open;
  - no "join as": a group call is started and joined as the user, the join-as list is never asked for and the "display as" row stays hidden;
  - no RTMP and no live stories: the sheet that starts a call loses "stream with another app", a join answer can no longer switch the call to the stream mode (its parts come from the server unencrypted), and the story camera has no Live tab, no link that opens it in the live mode and no RTMP settings;
  - no recording: the server does not record calls (`phone.toggleGroupCallRecord` is not served), so the record item of the call's menu is hidden, as upstream hides it in a conference.

  The check fails when upstream adds another way into the RTMP sheet, joins a group call without the key, brings back the Live tab or another way into the live mode of the story camera, shows the record item or starts a recording from anywhere else.

- **Call colours** (the owner's decision of 2026-11-12, variant A "Sage"; `CALL_COLOUR_EDITS` and `VOIPGROUP_COLOURS` in `ci/patch.py`). The background of a private call takes Pluma's three four-point gradients instead of Telegram's: connecting `#3A4A3C #4F6E52 #2C3A2D #5B7A5E`, connected `#5B7A5E #6F8F72 #4F6E52 #7FA082`, weak signal `#8A5A44 #A86B4C #7A4E3B #B97A55`, with the darker and lighter variants the buttons are tinted from derived from them. The group call's colours (the `voipgroup_*` keys, which upstream's themes leave to the defaults, and the literals of the call screens) are mapped by meaning: Telegram's blue and purple take the connecting set, green the connected one, red and orange the weak one, the accents and links of the dark screens the dark accent and link of the palette, the bluish greys the sage grey of the same lightness. The accept, decline, end and leave buttons keep their green and red. The check reads every colour literal of the call screens (the private call, the group call with its sheets, cells, bubble and alerts, the chat's call panel, the call notification) and every `voipgroup_*` key in each built-in theme, and fails on any colour of Telegram's call screens outside the kept buttons. Group call messages stay as upstream has them: the server does not serve them.
- **Maps** (task 112 of the server repository; `MAPS_EDITS` and `MAPS_JAVA` in `ci/patch.py`). The location screens draw their map with MapLibre Native (`org.maplibre.gl:android-sdk-opengl` 13.7.1, the OpenGL ES build; the plain `android-sdk` is the Vulkan build and requires Vulkan) from the vector tiles, styles, fonts and icons of the Pluma server: `PlumaMapsProvider` replaces `GoogleMapsProvider` behind `IMapsProvider`. The server gives the address in the app config (`pluma_maps_url`, `https://<host>/<key>`) with its label languages (`pluma_maps_styles`); the style follows the interface language as the server's static maps do, and the dark theme takes the `-dark` style. Without the address no map is drawn and the screens work without one. Telegram's key for Google's maps leaves the five manifests, satellite and hybrid are hidden (there is no imagery), the OpenStreetMap attribution stays on the map, Gradle checks the MapLibre artifacts against their SHA-256 (`gradle/verification-metadata.xml`) and R8 keeps MapLibre's classes, which its native library finds by name.
- **Strings before the language pack** (task 114 of the server repository; `bundled_strings` in `ci/patch.py`). Until the server's language pack has loaded, and for any key it lacks, the app shows the strings it bundles for the system's language. Upstream bundles little beyond English, so a phone in Russian saw the login, the permission rationales and the buttons in English. Every bundled language (ar, de, es, it, ko, nl, pt-BR, ru, uk) gets the strings it lacks of the intro, login and country screens, every `Allow*` and `Permission*` string and the common buttons (`BUNDLED_BUTTONS`): Telegram's translations from its `android` language pack, with "Telegram" replaced as the server replaces it in its packs, kept as data in [`ci/strings`](ci/strings). The keys come from the patched screens: a key upstream adds to them, or starts to bundle, stops the build until the data is refreshed. The debug menu and Firebase's number consent screen (`BUNDLED_EXCLUDED`) stay English, as Telegram's packs have no texts for them.
- **Music** (tasks 128 and 141 of the server repository, ADR 0077). The section that takes the place of News is code of its own: the real sources of [`music/`](music) are copied into the app (the package `org.telegram.pluma.music`) and compiled with it, and its texts from the table of the five clients, `music/strings.json`, in every bundled language ([`ci/music.py`](ci/music.py), the same as the table in the other clients' repositories, checks it). The check fails on a host name, an IP address or a URL in a literal of the catalog or a text of the table (the section talks to Pluma only), on a text the user sees that is not a key of the table, on a key without every bundled language, and on the name of the engine behind the section anywhere in the repository ([`music/README.md`](music/README.md)).
- **Music, the schema** (task 143). The section's constructors and methods are the server's file `music/pluma_own.tl`, kept here as it is (a test counts each id as the CRC32 of its line): `TL_plumaMusic.java` of the catalog has a class for each, and `TLRPC` asks it for the constructors that join its own types (a message's media, a request's media, the privacy keys, the updates). tgnet says `pluma_music` in the params of `initConnection`, with the version of `PlumaMusicSchema.CAPABILITY`; 0 says nothing: such a build shows the section's media as any unsupported message, and the server sends none of the constructors to a client that does not say it. A message kept as unsupported is asked for again once after an update that raises the capability, not only the layer.
- **Music, the section** (tasks 144 to 148). Behind `pluma_music` of the app config (a boolean, absent is off) and the capability of the build (`PlumaMusicSchema.CAPABILITY`; a build with 0 never shows the section):
  - the tabs are Music, Chats, Settings and Profile, as upstream has them with News; the app starts at Chats, Contacts are opened from the menu of the list of chats, and the user's picture in the section leads to the Profile tab;
  - a track plays in the app's own player (`MediaController`, its strip, its sheet, the notification and the lock screen) as a message that is in no chat: its file is asked for with `plumaMusic.getTrackFile` when its turn comes, `MUSIC_TRACK_PREPARING` is waited for in sight, the next track is asked for ahead, an expired `file_reference` is renewed by the same method, also when the server has made a new file; a track without a recording gives way to the next, and when the music does not answer the player stops and says so. The app offers neither to forward nor to save the file, and does not look for a picture of the track outside Pluma;
  - in the section what plays is in a bar at the bottom, over the tabs, with the picture, pause and next, as in the iOS app (`PlumaMusicMiniPlayer`); the app's strip at the top is there for calls and voice messages only, and the other screens keep it for music too;
  - `plumaMusic.reportPlayback` on the start, a change of track, a pause, a stop, after a seek and every minute;
  - the home from `getHome` with its cards and charts, the search with completions and tabs, the library with playlists, hearts and the history, the pages of an album, an artist, a playlist, a mix and a chart, the radio of a track and of an artist.
- **No crash after half a minute without a network** (`NO_OTHER_DATACENTER`): upstream sends a request that waits for too long to another datacenter, and with the one Pluma has took it from an empty list.
- **Music in the chats, the player, the device** (tasks 149 to 155):
  - a track, an album and a playlist in a message: a track is a music file to the app and an album or a playlist the card of a link with "OPEN" (`TL_plumaMusic.java`), so the lists, the search, the queue of a chat and the notifications know them. The line of a track in a bubble has no knob and nobody moves it, not a screen reader either; one sent with a timecode shows it at once with the time under it, its button plays from there, and closing the strip of the player puts the line back. The file of a track is not saved or given to other apps from a chat;
  - sending: the app's window of sharing, with the line of the timecode where upstream has "Start at" of a video. Moving it rewinds the track that plays; another track is heard from there, and what played before comes back at its place when the window closes. One track is forwarded from a chat by the same window. No secret chat takes music;
  - the paperclip: Music is second after the gallery, in the place of upstream's tab of the device's audio (which "File" has too): a tap sends at once, a long press selects several with the numbers of their order, the time of a row opens its timecode;
  - the player of the section over the app's engine, for a track of a queue or of a chat: the picture and its colours, the words of the song that follow the music, the queue with moving, removing, shuffling, repeating and similar music at its end, "Forward" in the corner. Any other music has the app's own player;
  - what others listen to: the line under the name in a chat, the mark in the list of chats, the strip in the profile, each until its time, and the setting "What I'm listening to" in Privacy;
  - the music kept on the device: tracks, albums and playlists, in the app's private folder, apart from the cache and its cleaning, by the track and not by the document, so a copy the server has thrown out plays too; its screen is in the library and in Data and Storage, and it goes with a sign-out;
  - the clip of a track, asked for by `plumaMusic.getTrackClip`, plays in the app's viewer of videos.

After the edits, the result is checked again: no Telegram datacenter address or server key may remain, no fixed call quality value of Telegram where a call parameter replaces it, no "Telegram" and no link to Telegram's desktop or web client in the text of the built-in strings, no `tg:` link scheme, no `t.me` link the app makes itself and `pluma.chat` wherever the app takes `t.me`, nothing in the birthday notice that leads to Premium or gifts, and no Telegram blue in the built-in themes. For that last check the patch works out the colour the theme engine gives each key of the five themes, with every accent a theme shows before the user picks a colour, and fails on any blue outside the keys the engine leaves alone (user colours, calls, statistics, Premium, stories).

## Branding

The user sees Pluma, not Telegram (task 017 of the server repository).

- **Name.** Every "Telegram" in the built-in strings of all languages becomes "Pluma", feature names too ("Pluma Premium", "Pluma Stars"); Korean and Arabic, which write the name in their own script, get "Pluma" in Latin letters. The same goes for the names in Java string literals the user sees (contact rows in the system Contacts app, the passcode screen, the placeholders of the service accounts). String keys, code, package names, the mini app API (`window.Telegram`) and URLs (telegram.org, t.me) stay, except the links to the clients and the app's own links (below).
- **Folders** (task 118 of the server repository, owner's decision). The app keeps and saves files in folders with Pluma's name: `Pluma/Pluma Images`, `Pluma Video`, `Pluma Audio`, `Pluma Documents`, `Pluma Files`, `Pluma Stories`, the gallery's `Pluma Images` and `Pluma Video`, `Pictures/Pluma`, `Movies/Pluma`, `Download/Pluma`, `Music/Pluma`. New files go there; old ones stay where they are and open as before: the database keeps the path of the files it finds by path, and the four cache folders of the app's own folder (photos, videos, audio, documents), which the app finds by folder and file name, move once into the new root by a rename on Android 11+. Folders on the shared storage are not touched, since the official app may use them too; the file picker's recent list still shows `Download/Telegram`. The tables are `SAVE_FOLDER_NAMES` and `SAVE_FOLDER_EDITS` in `ci/patch.py`.
- **Links.** The app takes and makes `plm://` links instead of `tg://`, the QR login (`plm://login?token=…`) included. Telegram keeps `tg://` when it is installed next to Pluma. Only the internal `tg://` URIs ExoPlayer streams files through stay.
- **pluma.chat links** (task 026 of the server repository). pluma.chat is to Pluma what t.me is to Telegram. The app opens `https://pluma.chat/…` links in the app, as it does `t.me`, `telegram.me` and `telegram.dog`, which it still takes: tapped links, the system's intents, QR codes, pasted proxy links, links to a message of the open chat, the "add stickers" button. Only the exact host: `x.pluma.chat` is not a username, as `x.t.me` is. The links the app makes itself are pluma.chat: message links with a timestamp, public and invite links, the phone number link, boost, story, call and proxy links, and the address prefixes before sticker set and bot names; the rest come from the server's `me_url_prefix` (`linkPrefix`, which defaults to pluma.chat before the first config). Links to Telegram's own services (Premium, gift codes, Stars, BotFather, @stickers) stay t.me. The site's own pages are not links: the root and every path whose first segment is one of `LINK_SITE_PATHS` (`iphone`, `android`, `dl`, `.well-known`, `favicon.svg` and the rest, the same list in every client) open in the browser, as `t.me/iv` does, and go to a browser by name, never back to the app (`Browser.isPlumaSite`, `plumaSiteBrowser`). The manifest takes `pluma.chat` over http and https only in an `android:autoVerify` filter, which the system verifies against the site's `/.well-known/assetlinks.json`, and only on the paths of links: the prefixes of `LINK_PATH_PREFIXES` and, from Android 12, a username of 5 to 32 characters (`LINK_USERNAME_PATTERNS`, `pathAdvancedPattern`). A site word of 5 letters or more that matches the username pattern and comes from another app is opened in the browser at once. The tables are `LINKS_EDITS`, `LINKS_OUT`, `LINKS_KEEP` and `HOSTS_KEEP` in `ci/patch.py`.
- **Client links.** Where the QR login sends the user to get a client, the links open Pluma's site https://pluma.chat/ and its web client https://web.pluma.chat/, not Telegram's: "Pluma Desktop" and "Pluma Web" in the text under the laptop in Settings → Devices, and the addresses in the steps of "Link Desktop Device" and in the scanner's hint, which read pluma.chat and web.pluma.chat instead of getdesktop.telegram.org, desktop.telegram.org and web.telegram.org. These are the only telegram.org links the patch changes: the strings `AuthAnotherClientDownloadClientUrl`, `AuthAnotherWebClientUrl`, `AuthAnotherClientInfo1` and `AuthAnotherClientInfo5`, by key in every language that has them (`CLIENT_LINKS` in `ci/patch.py`).
- **Devices.** Settings → Devices shows Pluma's laptop animation above "Link Desktop Device", bundled with the app. Upstream shows a sticker there that it asks the server for (the set `tg_placeholders_android`); the Pluma server has no such set, and the place stayed empty. The animation plays as the sticker did: at the same size, once when the screen opens and again on a tap. It is the `Devices.tgs` animation of Telegram-iOS (release 12.9.2, commit `6ad963e5`) in the palette, with the mark, centred on the disc, in place of the plane on the lid and in the QR code.
- **Logo.** The launcher icon (adaptive, with the monochrome layer for themed icons, and the legacy icons), the splash screen, the notification icon, the intro, the chat list title, the icons of the contacts account and calls, the QR code centres, the caller in the login's call-log permission explanation and the round video watermark.
- **Intro.** Its first page shows the mark writing itself, as on Pluma's site, over the word "pluma", with no disc: the ring is drawn in 1.05 s on twos while the quill rides its nib, then the feathers breathe once (task 020 of the server repository).
  - It plays when the page appears and again each time the user comes back to it; with the system's animations off it shows the written mark at once. It fades with the page scroll and crosses with the pictures of the other pages, which the renderer now fades in and out where the disc used to hide them; it no longer draws the disc and the plane, and the plane texture upstream still loads is empty.
  - The ink is the brand kit's, and the moon switch recolours it: by day the ring #111111 and the feathers #4A4A4A, #8A8A8A, #BDBDBD from the nib outwards, by night the ring #E8ECE8 and the feathers #BDBDBD, #8A8A8A, #6B6F6B.
  - The mark's ink is 128 dp high and 32 dp over the word; the group from the mark down to the page dots sits at 44 % of the free space between the status bar and the start button, which sits 24 dp above the navigation bar (upstream centres it in the bottom quarter of the screen). The pictures of the later pages end where the mark does. The three numbers are `MARK_DP`, `MARK_GAP_DP` and `MARK_BIAS` of the intro edits in `ci/patch.py`.
- **Colours.** The palette "graphite and sage" in all five built-in themes: the default day and night themes (Blue, Dark Blue) and Day, Arctic Blue and Night. The accents a theme shows before the user picks a colour are sage: its home accent and the one it starts with, which the intro's moon switch turns on for Night. Text, accent, links and bubbles have the palette's exact colours (the theme files `bluebubbles`, `darkblue`, `day`, `arctic`, `night.attheme`), except the outgoing bubble of Day and Arctic Blue (below), and the accent engine shifts the remaining blue of the themes to sage.
  - Upstream gives the home accent of the day theme Telegram's built-in colours and skips both its theme file and the accent engine. The patch makes it go through both, like every other accent.
  - Upstream forces a blue to purple bubble gradient on the home accent of Dark Blue and on every accent of Night, and on Night also its wallpaper. The home accents of both take their bubbles from the theme file instead, on the accent's own wallpaper colours in sage; the other accents of Night keep the gradient and the wallpaper.
  - Day and Arctic Blue keep their coloured outgoing bubble with white text and checks, as Telegram has them, rather than the palette's light one: the bubble takes the accent. White reads 4.8:1 on it and 3.6:1 at the light end of Day's gradient (Telegram's Day: 4.2:1 and 2.3:1; Arctic Blue: 3.3:1). Day's time, views and file details on it are the palette's pale sage, 3.9:1 and 2.9:1 (Telegram's: 3.2:1 and 1.8:1). Night keeps its own neutral greys of bars, menus and sections.
  - Also Pluma's: the notification and call accents, the platform styles, the splash background and the intro.
  - The other accent colours the user can pick tint as in Telegram, except the keys that have the palette's exact colours.
  - People's identity colours, the seven Telegram picks by the user's id for names, replies, link previews and letter avatars, stay Telegram's, except blue and cyan: blue is the palette's sage (avatars #7FA082 to #5B7A5E, names #4F6E52, in the night themes #9DBB9F), and cyan a teal without Telegram's blue (avatars #5BCBC4 to #2C9C98, names #1F8A80; the night themes keep Telegram's #53CCC6). The places that take the blue slot as a plain blue, such as the session icons of Settings → Devices and folder tags, are sage too.
  - Telegram's plain blue and light blue are sage too: the playback speed slider, a bot's emoji status permission, the fallback of statistics chart lines; so is the internal storage of the file picker.
  - Of Day's accents, the first one (its home accent) is a darker sage, #4F6E52, so that it differs from the one Day starts with, #5B7A5E.
  - The verified badge keeps Telegram's rosette and check in the theme's accent: a #5B7A5E rosette with a white check in the day themes, a #9DBB9F one with a #131513 check in the night themes and in the participant list of a voice chat. Upstream's accent engine alone would leave a different shade of sage in each theme and a white check on the light sage of the night themes; the patch checks every default theme for it.
  - Premium's gradient (task 118 of the server repository, owner's decision): the Premium star and badge, the buttons, the 3D star, the Premium screen and sheets and their animated gradients run along the palette's sage by hue, as on the other clients: Telegram's green, blue, purple, pink and orange stops are #9DBB9F, #7FA082, #6F8F72, #5B7A5E, #4F6E52; the 3D star of the light themes is white to #E3EAE2, of the night themes #B2CEB4 to #5B7A5E. The dark themes' backgrounds of the Premium screen are the sage greys of their lightness. Everybody has Premium, the look stays. `PREMIUM_COLOURS` and `PREMIUM_THEME_FILES` in `ci/patch.py`; the gift box animation of a gifted Premium (`premium_gift.json`) keeps Telegram's colours, Pluma has no gifts.
  - The light around the message field while a voice message is recorded or dictated is the palette's sage at night; upstream keeps Telegram's blue for a theme whose accent is as pale as Pluma's (`VOICE_COLOUR_EDITS`). By day it takes the wallpaper's and the accent's hue.
- **Hidden.** The Help section of the settings (support chat, FAQ, feature tips and privacy policy: Telegram's services only) and the app icon picker (the alternative icons are Telegram's).

The assets come from the brand kit in [`brand/svg`](brand/svg). [`brand/render.py`](brand/render.py) renders them into `brand/android` with `rsvg-convert` and `cwebp`, at the sizes and in the formats of the upstream files they replace. The patch copies each one over its upstream file only when that file is byte for byte the one it expects (`BRAND_ASSETS` in `ci/patch.py`, SHA-256).

Two animations upstream does not have are added (`BRAND_ADDED`):
- the laptop animation [`brand/lottie/pluma-devices.json`](brand/lottie/pluma-devices.json), which `render.py` copies to `brand/android/res/raw/pluma_devices.json`;
- the mark writing itself, `brand/android/res/raw/pluma_mark_write.json`, which `render.py` has [`brand/mark_write.py`](brand/mark_write.py) write from `brand/svg/pluma-mark.svg`: the site's `writeMark()` on the kit's 512 grid, the same bytes on every run. With `--site <pluma-site>/src` the script also checks its constants against the site's sources.

The patch adds each only as the file of its SHA-256 there, and only while no upstream file of `res/raw` has its name, whatever the extension. After a change of either, render again and update its SHA-256 in `BRAND_ADDED` (for the mark also in `ci/patch_test.py`).

After a change of the SVGs:

```sh
python3 brand/render.py   # rewrites brand/android
python3 ci/patch_test.py
```

When an update changes an upstream icon, the patch names the file; check it, render again if its size changed, and update its SHA-256.

## Configuration

Set these in the repository's *Settings → Secrets and variables → Actions → Variables*:

| Variable | |
|---|---|
| `PLUMA_SERVER_IPV4` | The server's IPv4 address. tgnet takes an address, not a host name. |
| `PLUMA_SERVER_PORT` | The port of the server's MTProto gateway (gnetway). |
| `PLUMA_SERVER_IPV6` | Optional. The server's IPv6 address. |
| `PLUMA_RSA_PUBLIC_KEY` | The server key as a PKCS#1 PEM: `openssl rsa -in server_pkcs1.key -RSAPublicKey_out` |
| `PLUMA_GOOGLE_SERVICES_JSON` | Optional. The Firebase config of `chat.pluma.app`, for push notifications. |
| `PLUMA_EDGE_WS_URLS` | Optional. The server's edges, 1 to 4 `wss://<host>/apiws` URLs separated by commas in the order tried: the client goes through them when the direct address does not answer. With edges, the client also measures the direct address and each edge with the gateway's probe and goes by the best path that passes, remembered per network (task 113 of the server repository). Empty: no edges and no probes. Development builds take `DEV_EDGE_WS_URLS` instead. |
| `PLUMA_SIGNING_CERT_SHA256` | Optional. The SHA-256 of the release certificate. Signing with any other key fails. |
| `PLUMA_AGE_RECIPIENT` | The owner's [age](https://age-encryption.org) public key (`age1...`); see [Signing](#signing). |

None of these values is a secret: every APK carries them.

- **No server variables set.** The build targets the development server of [`config/dev`](config/dev): an Android emulator on the machine that runs the server's `docker compose` stack, at `10.0.2.2:10443`. Such builds are never signed.
- **Some but not all set.** The build fails.

### Development builds for a phone

A manual run with `dev_address` set makes a development build (the development key, never signed) for the stand at that IPv4, port 10443, whatever the server variables say:
- the Wi-Fi address of the machine that runs the stand, for a phone on the same network: `test/e2e/run.sh lan` of the server repository forwards that address to the stand;
- `127.0.0.1`, for a phone connected with `adb` (USB or wireless debugging): `adb reverse tcp:10443 tcp:10443` brings the phone's port to the machine.

```sh
gh workflow run android.yml -f abis=arm64-v8a -f dev_address=192.168.0.10
```

The procedure, with the stand, is in `docs/ops/clients.md` of the server repository.

## Signing

The build job never sees the release key. The `sign` job runs in the protected `release` environment and signs only builds for a real server.

Anyone can read the workflow artifacts of a public repository. So an APK built for a real server leaves a job only encrypted with the owner's age key. Development builds stay plain.

1. Create the release key once:
   ```sh
   keytool -genkeypair -keystore pluma-release.p12 -storetype PKCS12 -alias pluma \
     -keyalg RSA -keysize 4096 -validity 36500 -dname "CN=Pluma"
   ```
   Back up the keystore and its password off-line. Android installs an update only if it is signed with the same key.
2. Create the age key once, and back it up the same way:
   ```sh
   age-keygen -o pluma-apk.agekey        # prints the public key, age1...
   gh variable set PLUMA_AGE_RECIPIENT --body age1...
   ```
3. Create the environment in *Settings → Environments → New environment*, named `release`:
   - *Required reviewers*: yourself;
   - *Deployment branches and tags*: `main` only.
4. Add the secrets to the environment:
   ```sh
   base64 -i pluma-release.p12 | gh secret set PLUMA_KEYSTORE_B64 --env release
   gh secret set PLUMA_KEYSTORE_PASSWORD --env release
   gh secret set PLUMA_KEY_ALIAS --env release --body pluma
   gh secret set PLUMA_AGE_IDENTITY --env release < pluma-apk.agekey
   ```
   A JKS keystore with a separate key password also needs `PLUMA_KEY_PASSWORD`.
5. Set `PLUMA_SIGNING_CERT_SHA256` from `keytool -list -keystore pluma-release.p12`.

Each signing waits for your approval in the run. The signed APK is the `pluma-android` artifact of the run, kept for 30 days:

```sh
gh run download <run id> -n pluma-android
for f in pluma-android-*.apk.age; do age -d -i pluma-apk.agekey -o "${f%.age}" "$f"; done
shasum -a 256 -c pluma-android-*.apk.sha256
```

A failed signing (a wrong password, say) costs minutes: fix the secret and use *Re-run failed jobs*. The build's artifact is kept for three days.

## Releases

A signed build of `main` goes to the releases service of the server right after signing (`ci/publish.sh`): the site offers it for download and the installed apps offer it as an update. One approval of the `sign` job publishes it. The notes are [`release/notes.en.txt`](release/notes.en.txt) and [`release/notes.ru.txt`](release/notes.ru.txt); change them with the change they describe.

- `PLUMA_RELEASES_URL`, a repository variable: the site; `https://pluma.chat` when unset.
- `RELEASES_UPLOAD_TOKEN`, a secret of the `release` environment: `teamgramd/deploy/releases/put-token.sh` of the server repository sets it.

Without them the `sign` job of `main` fails. Installs of a build before self-update (version `12.9.1`, three parts) do not see updates: Android compares only the parts both versions have. Install the app from the site once.

A push publishes an optional update: the app offers it in a sheet the person may close. A manual run of `main` with *mandatory* ticked (and no *abis* or *dev_address*) publishes a mandatory one (`can_not_skip`): a full-screen update without Skip. The flag goes with the upload, not after it: the app does not look again at a version it was offered (`LaunchActivity.java:6153-6155` of DrKLO/Telegram `7be672ea`), so `pluma-admin release mandatory android <build>` after the upload misses the apps that checked in between (task 095 of the server repository). *mandatory* on a run that publishes nothing fails the run at once. A build published optional is not made mandatory by running its job again: the server answers 422 and the job fails.

A bad release is withdrawn on the server (`pluma-admin release withdraw android <build>`, `docs/ops/releases.md` of the server repository); the next build replaces it.

## When it builds

| Trigger | Build | Signed |
|---|---|---|
| Push to `main` | yes | yes, if it targets a server and the key is set |
| Manual run (*Actions → android → Run workflow*) | yes, with any ABIs | yes, if it targets a server and the key is set |
| Pull request | yes | no |
| Weekly canary | the pinned upstream on a fresh runner image | no |

Native code is compiled through ccache and Java through the Gradle build cache, both kept in the GitHub Actions cache. A repeat build therefore spends most of its time on R8 and packaging. A pull request saves its own ccache entry (not one of a fork or Dependabot), so its next push finds what the last one compiled; older entries of a branch are deleted after the run, and `cache-cleanup` deletes those of a pull request when it closes. The repository's cache limit is 40 GB (*Settings → Actions → General*; above 10 GB it is paid, ADR 0010 of the server repository).

Since the repository is public, set *Settings → Actions → General → Fork pull request workflows* to require approval for all outside collaborators.

## Local build

You need Linux or macOS with JDK 17, the Android SDK (`ANDROID_HOME`), the NDK and CMake versions from `upstream.env`, and Python 3:

```sh
ci/fetch-upstream.sh
ci/configure.sh          # the development server; DEV_SERVER_IPV4 for one at another address; SERVER_IPV4, SERVER_PORT, RSA_PUBLIC_KEY for a real one
ci/build.sh dev          # out/pluma-android-<version>-dev.apk
```

## Updating the upstream

1. Change `upstream.env` (release commit, version, layer, toolchain). The layer must be one the server speaks.
2. Run `python3 ci/patch_test.py`.
3. Push. Where the upstream moved something, `ci/patch.py` names the file and the text it expected.
   When it names keys of `ci/strings`, fetch them with `langpack.getStrings` (pack `android`) in each language, replace the name with `RebrandValue` of the server's `pkg/langpack`, and write them with `resource_text` of `ci/patch.py`.

## License

GPL-2.0, as the upstream ([LICENSE](LICENSE)).

## Release notes

`release/notes.en.txt` and `release/notes.ru.txt` are what the update screen and the site say about the next release. Every pull request that changes the app writes them anew, in both languages and in the words of the people who use it; while the previous text is not released yet, it is extended instead. `ci/notes.sh` checks it on every pull request. A change nobody can notice ends its last commit with `Release-notes: none`.
