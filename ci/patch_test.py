#!/usr/bin/env python3
import hashlib
import json
import pathlib
import re
import shutil
import subprocess
import sys
import tempfile
import unittest
import unittest.mock
import zlib

sys.path.insert(0, str(pathlib.Path(__file__).parent))
import patch  # noqa: E402

ROOT = pathlib.Path(__file__).resolve().parent.parent

# Telegram's production and test server keys, as tgnet carries them, with
# the fingerprints tgnet pairs them with.
TELEGRAM_PROD = """-----BEGIN RSA PUBLIC KEY-----
MIIBCgKCAQEA6LszBcC1LGzyr992NzE0ieY+BSaOW622Aa9Bd4ZHLl+TuFQ4lo4g
5nKaMBwK/BIb9xUfg0Q29/2mgIR6Zr9krM7HjuIcCzFvDtr+L0GQjae9H0pRB2OO
62cECs5HKhT5DZ98K33vmWiLowc621dQuwKWSQKjWf50XYFw42h21P2KXUGyp2y/
+aEyZ+uVgLLQbRA1dEjSDZ2iGRy12Mk5gpYc397aYp438fsJoHIgJ2lgMv5h7WY9
t6N/byY9Nw9p21Og3AoXSL2q/2IJ1WRUhebgAdGVMlV1fkuOQoEzR7EdpqtQD9Cs
5+bfo3Nhmcyvk5ftB0WkJ9z6bNZ7yxrP8wIDAQAB
-----END RSA PUBLIC KEY-----"""

TELEGRAM_TEST = """-----BEGIN RSA PUBLIC KEY-----
MIIBCgKCAQEAyMEdY1aR+sCR3ZSJrtztKTKqigvO/vBfqACJLZtS7QMgCGXJ6XIR
yy7mx66W0/sOFa7/1mAZtEoIokDP3ShoqF4fVNb6XeqgQfaUHd8wJpDWHcR2OFwv
plUUI1PLTktZ9uW2WE23b+ixNwJjJGwBDJPQEQFBE+vfmH0JP503wr5INS1poWg/
j25sIWeYPHYeOrFp/eXaqhISP6G+q2IeTaWTXpwZj4LzXq5YOpk4bYEQ6mvRq7D1
aHWfYmlEGepfaYR8Q0YqvvhYtMte3ITnuSJs171+GDqpdKcSwHnd6FudwGO4pcCO
j4WcDuXc2CTHgH8gFTNhp/Y8/SpDOhvn9QIDAQAB
-----END RSA PUBLIC KEY-----"""

# A 1024-bit key.
SHORT_KEY = """-----BEGIN RSA PUBLIC KEY-----
MIGJAoGBAMBvrxwgy0g1WuxFbnjB79af4juEIO3ZXfx30SS/tndZtRAb4XJuUkTj
uONmIsoK45uRKr4M3ALh8hMjCUXWfEOJAcd/CQjW5Iki3JK6DDkh9vZnPdM0vYv9
mYMNNrfzbwRjZeV714GXl0lT5km9M59gELCLwoFVOeKaLC400rX9AgMBAAE=
-----END RSA PUBLIC KEY-----"""


# The mark writing itself on page 1 of the intro, as brand/mark_write.py writes it.
MARK_WRITE_SHA256 = "f5d89139ddab9cc3d1ffb2ec42c574307c37e92eb92f5d2413e8fc0855221c41"


def intro_text():
    """What the intro edits write into IntroActivity."""
    return "".join(new for rel, _, new in patch.INTRO_EDITS if rel == patch.INTRO)


def intro_method(name):
    """The method of IntroActivity of this name, as the edits write it."""
    found = re.findall(rf"\n    private \w+ {name}\([^)]*\) {{\n.*?\n    }}\n", intro_text(), re.S)
    if len(found) != 1:
        raise AssertionError(f"{name}: {len(found)} methods in the intro edits")
    return found[0]


def intro_constants(*names):
    """The values of IntroActivity's constants of these names, as the edits write them."""
    text = intro_text()
    out = []
    for name in names:
        found = re.findall(rf"\b{name} = ([\d.]+)f?[,;]", text)
        if len(found) != 1:
            raise AssertionError(f"{name}: {len(found)} definitions in the intro edits")
        out.append(float(found[0]))
    return out


def fingerprint(pem):
    return patch.key_fingerprint(*patch.parse_pkcs1_public_key(pem))


class NoOtherDatacenterTest(unittest.TestCase):
    """Half a minute without a network: a request looks for another datacenter, and there is none."""

    def test_applies(self):
        with tempfile.TemporaryDirectory() as d:
            rel = "TMessagesProj/jni/tgnet/ConnectionsManager.cpp"
            (pathlib.Path(d) / rel).parent.mkdir(parents=True)
            tree = patch.Tree(pathlib.Path(d))
            tree.write(rel, patch.NO_OTHER_DATACENTER[0] + "                datacenterId = allDc[index % allDc.size()];\n")
            with self.assertRaises(patch.PatchError):
                patch.verify_no_other_datacenter(tree)
            patch.no_other_datacenter(tree)
            patch.verify_no_other_datacenter(tree)
            text = tree.read(rel)
            self.assertLess(text.index("if (allDc.empty())"), text.index("% allDc.size()"))
            # Upstream takes a second place to choose from: this one is looked at again.
            tree.write(rel, text + "allDc[0 % allDc.size()]")
            with self.assertRaises(patch.PatchError):
                patch.verify_no_other_datacenter(tree)


class KeyTest(unittest.TestCase):
    def test_telegram_fingerprints(self):
        self.assertEqual(fingerprint(TELEGRAM_PROD), 0xD09D1D85DE64FD85)
        self.assertEqual(fingerprint(TELEGRAM_TEST), 0xB25898DF208D2603)

    def test_dev_key_fingerprint(self):
        # The fingerprint the server prints for the development key
        # (tools/genserverkey in the server repository).
        pem = (ROOT / "config/dev/server_public.pem").read_text()
        self.assertEqual(fingerprint(pem), 14037083214707814241)

    def test_canonical_pem_round_trip(self):
        n, e = patch.parse_pkcs1_public_key(TELEGRAM_PROD)
        self.assertEqual("\n".join(patch.canonical_pem(n, e)), TELEGRAM_PROD)

    def test_rejects_other_formats(self):
        spki = TELEGRAM_PROD.replace("RSA PUBLIC KEY", "PUBLIC KEY")
        with self.assertRaises(patch.PatchError):
            patch.parse_pkcs1_public_key(spki)


def config(**over):
    upstream = {"UPSTREAM_LAYER": "237", "UPSTREAM_VERSION": "13.4.6", "NDK_VERSION": "27.2.12479018", "CMAKE_VERSION": "3.22.1"}
    app = patch.load_env(ROOT / "config/app.env")
    args = dict(server_ipv4="203.0.113.7", server_port="443", server_ipv6="", rsa_pem=TELEGRAM_TEST,
                abis="arm64-v8a", ccache=False, google_services="")
    args.update(over)
    return patch.Config(upstream, app, **args)


class ConfigTest(unittest.TestCase):
    def test_valid(self):
        c = config(server_ipv6="2001:db8::1", abis="arm64-v8a, x86_64")
        self.assertEqual(c.ipv6, "2001:0db8:0000:0000:0000:0000:0000:0001")
        self.assertEqual(c.abis, ["arm64-v8a", "x86_64"])
        self.assertEqual(c.package, "chat.pluma.app")
        self.assertEqual(c.version_name, "13.4.6.00000")
        self.assertEqual(config(build=57).version_name, "13.4.6.00057")

    def test_rejects(self):
        for over in (
            {"server_ipv4": "pluma.chat"},
            {"server_ipv4": "2001:db8::1"},
            {"server_port": "0"},
            {"server_port": "https"},
            {"server_ipv6": "203.0.113.7"},
            {"rsa_pem": SHORT_KEY},
            {"abis": "mips"},
            {"abis": "arm64-v8a arm64-v8a"},
            {"abis": ""},
            {"build": -1},
            {"build": 100000},
        ):
            with self.subTest(over=over), self.assertRaises(patch.PatchError):
                config(**over)


class TreeTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        root = pathlib.Path(self.dir.name)
        (root / "TMessagesProj").mkdir()
        (root / "a.txt").write_text("one two two\nvoid f() {\n    body;\n}\n")
        self.tree = patch.Tree(root)

    def tearDown(self):
        self.dir.cleanup()

    def test_replace_counts(self):
        with self.assertRaises(patch.PatchError):
            self.tree.replace("a.txt", "two", "2")
        with self.assertRaises(patch.PatchError):
            self.tree.replace("a.txt", "three", "3")
        self.tree.replace("a.txt", "two", "2", count=2)
        self.assertTrue(self.tree.read("a.txt").startswith("one 2 2\n"))

    def test_replace_body(self):
        with self.assertRaises(patch.PatchError):
            self.tree.replace_body("a.txt", "void f() {\n", "\n}\n", "    other;", must_contain=("missing",))
        self.tree.replace_body("a.txt", "void f() {\n", "\n}\n", "    other;", must_contain=("body;",))
        self.assertTrue(self.tree.read("a.txt").endswith("void f() {\n    other;\n}\n"))

    def test_not_a_checkout(self):
        with tempfile.TemporaryDirectory() as d, self.assertRaises(patch.PatchError):
            patch.Tree(d)


class BirthdaysTest(unittest.TestCase):
    # DialogsActivity as upstream writes it, from the texts the edits expect:
    # the imports (StarGiftSheet is another class and stays), then the
    # birthday notice between the branches before and after it.
    UPSTREAM = (patch.BIRTHDAY_EDITS[0][0] + "import org.telegram.ui.Stars.StarGiftSheet;\n" + "            });\n"
                + "".join(old for old, _ in patch.BIRTHDAY_EDITS[1:]) + "        } else if (\n")
    STRINGS = "".join(f"    {s}\n" for s in patch.BIRTHDAY_STRINGS)

    def tree(self, root, dialogs, strings=None):
        for rel, text in ((patch.DIALOGS, dialogs), ("TMessagesProj/src/main/res/values/strings.xml", strings or self.STRINGS)):
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        return patch.Tree(root)

    def test_notice_leads_to_the_chat(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d), self.UPSTREAM)
            # Upstream's notice: only while Premium can be bought, to the gift sheet.
            with self.assertRaisesRegex(patch.PatchError, "still has premiumPurchaseBlocked"):
                patch.verify_birthdays(tree)
            patch.birthdays(tree)
            patch.verify_birthdays(tree)
            notice = patch.birthday_notice(tree.read(patch.DIALOGS))
            self.assertIn("ItemOptions.makeOptions(this, dialogsHintCell)", notice)
            self.assertIn("options.setDrawScrim(false).show();", notice)
            self.assertIn("LocaleController.getString(R.string.SendMessage)", notice)
            # The gift sheet's import goes with its only use.
            text = tree.read(patch.DIALOGS)
            self.assertNotRegex(text, r"\bGiftSheet\b")
            self.assertIn("import org.telegram.ui.Stars.StarGiftSheet;\n", text)
            # A second run finds none of the upstream texts.
            with self.assertRaises(patch.PatchError):
                patch.birthdays(tree)
        for s in patch.BIRTHDAY_STRINGS:
            self.assertNotRegex(s, r"(?i)gift")

    def test_upstream_changed(self):
        for i, (old, _) in enumerate(patch.BIRTHDAY_EDITS):
            with self.subTest(edit=i), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), self.UPSTREAM.replace(old, old.replace(".", ". ", 1)))
                with self.assertRaises(patch.PatchError):
                    patch.birthdays(tree)
        # The gift sheet, used elsewhere in the file too: its import must stay.
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d), self.UPSTREAM + "        new GiftSheet(getContext(), currentAccount, 0, null, null);\n")
            with self.assertRaisesRegex(patch.PatchError, "GiftSheet is still used"):
                patch.birthdays(tree)
        # The text of the notice, changed to offer a gift.
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d), self.UPSTREAM, self.STRINGS.replace(">Send Message<", ">Send a Gift<"))
            with self.assertRaisesRegex(patch.PatchError, "SendMessage"):
                patch.birthdays(tree)

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d), self.UPSTREAM)
            patch.birthdays(tree)
            patched = tree.read(patch.DIALOGS)
            for text, error in (
                (patched.replace("options.setDrawScrim(false).show();\n",
                                 "options.setDrawScrim(false).show();\n                GiftRecipientSheet.open(state);\n"),
                 "still has GiftRecipientSheet"),
                (patched.replace("options.setDrawScrim(false).show();\n",
                                 "options.setDrawScrim(false).show();\n"
                                 "                presentFragment(new PremiumPreviewFragment(\"birthday\"));\n"),
                 "leads to Premium"),
                (patched.replace("presentFragment(ChatActivity.of(state.today.get(0).id));", "return;"), "does not lead"),
                (patched.replace("presentFragment(ChatActivity.of(user.id))", "options.dismiss()"), "does not lead"),
                (patched + patched, "2 birthday notices"),
            ):
                with self.subTest(error=error):
                    self.assertNotEqual(text, patched)
                    tree.write(patch.DIALOGS, text)
                    with self.assertRaisesRegex(patch.PatchError, error):
                        patch.verify_birthdays(tree)


class VideoQualityTest(unittest.TestCase):
    # The upstream files, made of the texts the edits expect.
    def tree(self, root, edits=patch.VIDEO_QUALITY_EDITS):
        files = {}
        for rel, old, _ in edits:
            files[rel] = files.get(rel, "class X {\n") + old + "        x();\n"
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text + "}\n", encoding="utf-8")
        return patch.Tree(root)

    def test_bitrates(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaisesRegex(patch.PatchError, "is not there"):
                patch.verify_video_quality(tree)
            patch.video_quality(tree)
            patch.verify_video_quality(tree)
            caps = re.findall(r"maxBitrate = (\d+)_000;", tree.read(patch.MEDIA_CONTROLLER))
            self.assertEqual([int(c) * 1000 for c in caps], [12_000_000, 5_000_000, 2_500_000, 1_500_000])
            self.assertNotRegex(tree.read(patch.MEDIA_CONTROLLER), r"ompressFactor = 0\.\d+f;")
            viewer = tree.read(patch.PHOTO_VIEWER)
            self.assertIn("int maxCompression = Math.max(0, Math.min(this.compressionsCount - 1, Math.round(", viewer)
            self.assertIn("(100f / this.compressionsCount)) - 1));", viewer)
            self.assertIn("return maxCompression;", viewer)
            self.assertNotIn("(100f / compressionsCount)", viewer)
            self.assertNotIn("int maxCompression = 2;", viewer)
            downloads = tree.read(patch.DOWNLOAD_CONTROLLER)
            self.assertIn('"13_13_13_13_1048576_10485760_1048576_524288_1_1_1_0_85_1"', downloads)
            self.assertIn("preset.equals(oldMedium) || preset.equals(upstreamMedium)", downloads)
            self.assertNotIn("preset.equals(mediumPreset)", downloads)
            # The old presets are kept before the server's answer changes them.
            self.assertLess(downloads.index("final Preset oldMedium"), downloads.index("lowPreset.set(res.low);"))
            helper = tree.read(patch.SEND_MESSAGES_HELPER)
            self.assertEqual(re.findall(r"maxSize = (\d+)\.0f;", helper), ["480", "854", "1280", "1920"])
            self.assertIn("videoEditedInfo.originalHeight) > 1920) {", helper)
            self.assertNotIn("> 1280", helper)
            for rel in (patch.PHOTO_VIEWER, patch.VIDEO_CONVERTOR):
                self.assertNotIn("921600", tree.read(rel))
                self.assertIn("bitrate = 1843200;", tree.read(rel))
            # A second run finds none of the upstream texts.
            with self.assertRaises(patch.PatchError):
                patch.video_quality(tree)

    def test_upstream_changed(self):
        for i, (rel, old, _) in enumerate(patch.VIDEO_QUALITY_EDITS):
            changed = old.replace(" = ", " =  ", 1) if " = " in old else old.replace("(", "( ", 1)
            self.assertNotEqual(changed, old)
            edits = [(r, changed if j == i else o, n) for j, (r, o, n) in enumerate(patch.VIDEO_QUALITY_EDITS)]
            with self.subTest(edit=i), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), edits)
                with self.assertRaisesRegex(patch.PatchError, "0 occurrences"):
                    patch.video_quality(tree)
        # An anchor upstream uses twice.
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d), patch.VIDEO_QUALITY_EDITS + patch.VIDEO_QUALITY_EDITS[1:2])
            with self.assertRaisesRegex(patch.PatchError, "2 occurrences"):
                patch.video_quality(tree)

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.video_quality(tree)
            for rel, old, new in patch.VIDEO_QUALITY_EDITS:
                patched = tree.read(rel)
                for text in (patched.replace(new, old), patched.replace(new, ""), patched + new):
                    with self.subTest(file=rel, edit=new.splitlines()[0]):
                        self.assertNotEqual(text, patched)
                        tree.write(rel, text)
                        with self.assertRaisesRegex(patch.PatchError, "is not there"):
                            patch.verify_video_quality(tree)
                tree.write(rel, patched)
            patch.verify_video_quality(tree)

class CallParametersTest(unittest.TestCase):
    # The upstream files, made of the texts the edits expect.
    def tree(self, root, edits=patch.CALL_PARAMETERS_EDITS):
        files = {}
        for rel, old, _ in edits:
            files[rel] = files.get(rel, "class X {\n") + old + "        x();\n"
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text + "}\n", encoding="utf-8")
        (root / "TMessagesProj").mkdir(exist_ok=True)
        return patch.Tree(root)

    @staticmethod
    def upstream(rel):
        return "".join(old for r, old, _ in patch.CALL_PARAMETERS_EDITS if r == rel)

    def test_defaults_are_upstreams(self):
        # Each key's default is the value upstream sets at the place the key replaces.
        engine = self.upstream(patch.TGCALLS_V2)
        found = {
            "audio_ptime_ms": re.findall(r"kCodecParamPTime, (\d+)\);", engine),
            "audio_max_bitrate_kbps": re.findall(r"_outgoingAudioChannel->setMaxBitrate\((\d+ \* 1024)\);", engine),
            "audio_jitter_min_ms": re.findall(r"audio_jitter_buffer_min_delay_ms = (\d+);", engine),
            "video_max_bitrate_kbps": re.findall(r"_outgoingVideoChannel->setMaxBitrate\((\d+ \* 1024)\);", engine),
        }
        for key, member, default, low, high in patch.CALL_PARAMETERS:
            with self.subTest(key=key):
                self.assertLessEqual(low, high)
                self.assertGreater(low, 0)
                if key in found:
                    self.assertEqual(found[key], [default])
                    # Upstream's number lies in the range the server may send (a kbit of 1024 bit counted here).
                    self.assertTrue(low <= int(default.split(" * ")[0]) <= high)
                else:
                    # Upstream sets no value: "0" means "leave it", below the range a server may send.
                    self.assertEqual(default, "0")
        # Upstream never sets a screen cap, a start bitrate or an audio range.
        self.assertNotIn("_outgoingScreencastChannel->setMaxBitrate", engine)
        self.assertNotIn("bitrate_config", engine)
        self.assertNotIn("WebRTC-Audio-Allocation", engine)
        # The members start at the same values before the constructor reads the keys.
        members = next(new for rel, old, new in patch.CALL_PARAMETERS_EDITS if "_customParameters;\n" in old)
        for key, member, default, *_ in patch.CALL_PARAMETERS:
            if member.startswith("_"):
                with self.subTest(member=member):
                    self.assertEqual(re.findall(rf"    int {member} = (.+);\n", members), [default])
        self.assertIn("    bool _audioNoiseSuppression = false;\n", members)
        # The screen capture keeps upstream's numbers when the call sets no limit.
        capture = patch.CALL_PARAMETERS_EDITS
        old, new = next((o, n) for r, o, n in capture if r == patch.VIDEO_CAPTURER_DEVICE and "while (" in o)
        self.assertEqual(re.findall(r"size\.x > (\d+)", old), ["1000"])
        self.assertEqual(re.findall(r"size\.x < (\d+)", old), ["800"])
        self.assertEqual(re.findall(r"size\.x / (\d+)\.0f", old), ["970"])
        self.assertIn("final int limit = maxSide > 0 ? maxSide : 1000;\n", new)
        self.assertIn("final int floor = maxSide > 0 ? maxSide * 4 / 5 : 800;\n", new)
        self.assertIn("final float fallback = maxSide > 0 ? maxSide * 0.97f : 970.0f;\n", new)

    def test_edits(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaisesRegex(patch.PatchError, "is not there"):
                patch.verify_call_parameters(tree)
            patch.call_parameters(tree)
            patch.verify_call_parameters(tree)
            engine = tree.read(patch.TGCALLS_V2)
            for key, member, default, low, high in patch.CALL_PARAMETERS:
                read = "getCustomParameterKbpsAsBps" if key.endswith("_kbps") else "getCustomParameterIntOr"
                self.assertIn(f'{read}(_customParameters, "{key}", {default}, {low}, {high});', engine)
            # The rates of the server count 1000 bit/s; upstream's own stay as upstream writes them.
            self.assertIn('_audioMaxBitrateBps = getCustomParameterKbpsAsBps(_customParameters, "audio_max_bitrate_kbps", 32 * 1024, 6, 128);', engine)
            self.assertIn('_audioPtimeMs = getCustomParameterIntOr(_customParameters, "audio_ptime_ms", 60, 10, 120);', engine)
            self.assertIn('getCustomParameterBool(_customParameters, "audio_rnnoise");', engine)
            # The values reach the places upstream fixed.
            self.assertIn("codec.SetParam(webrtc::kCodecParamPTime, ptimeMs);", engine)
            self.assertIn("audioOptions.audio_jitter_buffer_min_delay_ms = jitterBufferMinDelayMs;", engine)
            self.assertIn("_outgoingAudioChannel->setMaxBitrate(_audioMaxBitrateBps);", engine)
            self.assertIn("_outgoingVideoChannel->setMaxBitrate(_videoMaxBitrateBps);", engine)
            self.assertIn("_outgoingScreencastChannel->setMaxBitrate(_screencastMaxBitrateBps);", engine)
            self.assertIn("callConfig.bitrate_config.start_bitrate_bps = _startBitrateBps;", engine)
            self.assertIn('"WebRTC-Audio-Allocation/min:" + std::to_string(audioMinBitrateBps) + "bps,max:" + '
                          'std::to_string(_audioMaxBitrateBps) + "bps/";', engine)
            self.assertIn("                            _threads,\n                            _audioPtimeMs\n", engine)
            self.assertIn("                            _threads,\n                            _audioJitterBufferMinDelayMs\n", engine)
            self.assertIn("builder.SetCapturePostProcessing(std::make_unique<AudioCapturePostProcessor>(", engine)
            # Upstream's field trials stay, set once, after the keys are read, from storage that outlives the call.
            self.assertEqual(engine.count("DeprecatedGlobalFieldTrials::Set("), 1)
            self.assertIn(f"std::string fieldTrials =\n{patch.UPSTREAM_FIELD_TRIALS};\n", engine)
            self.assertLess(engine.index("_customParameters = customParametersJson.object_items();"),
                            engine.index("DeprecatedGlobalFieldTrials::Set(persistentFieldTrials(fieldTrials));"))
            self.assertLess(engine.index('"audio_min_bitrate_kbps"'), engine.index("fieldTrials +="))
            self.assertIn("audio_rnnoise", engine)
            helper = tree.read(patch.TGCALLS_CUSTOM_PARAMETERS)
            self.assertIn("inline int getCustomParameterIntOr(", helper)
            self.assertIn("return defaultValue;", helper)
            self.assertIn("inline int getCustomParameterKbpsAsBps(", helper)
            self.assertIn("return kbps > 0 ? kbps * 1000 : defaultBps;", helper)
            native = tree.read(patch.NATIVE_INSTANCE)
            self.assertIn('new JSONObject(customParameters).opt("screen_max_size_px")', native)
            self.assertLess(native.index("VideoCapturerDevice.screenCaptureMaxSide = screenCaptureMaxSide("),
                            native.index("instance.nativePtr = makeNativeInstance("))
            self.assertIn("    public Instance.FinalState stop() {\n        VideoCapturerDevice.screenCaptureMaxSide = 0;", native)

    def test_second_run(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.call_parameters(tree)
            patched = {rel: tree.read(rel) for rel, _, _ in patch.CALL_PARAMETERS_EDITS}
            with self.assertRaises(patch.PatchError):
                patch.call_parameters(tree)
            # Several edits keep their anchor; a second run writes nothing.
            for rel, text in patched.items():
                self.assertEqual(tree.read(rel), text)

    def test_upstream_changed(self):
        for i, (rel, old, _) in enumerate(patch.CALL_PARAMETERS_EDITS):
            self.assertTrue(old.endswith("\n"))
            changed = old[:-1] + " \n"
            edits = [(r, changed if j == i else o, n) for j, (r, o, n) in enumerate(patch.CALL_PARAMETERS_EDITS)]
            with self.subTest(edit=i), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), edits)
                before = {r: tree.read(r) for r, _, _ in edits}
                with self.assertRaisesRegex(patch.PatchError, "0 occurrences"):
                    patch.call_parameters(tree)
                for r, text in before.items():
                    self.assertEqual(tree.read(r), text)
        # An anchor upstream uses twice.
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d), patch.CALL_PARAMETERS_EDITS + patch.CALL_PARAMETERS_EDITS[4:5])
            with self.assertRaisesRegex(patch.PatchError, "2 occurrences"):
                patch.call_parameters(tree)

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.call_parameters(tree)
            for rel, old, new in patch.CALL_PARAMETERS_EDITS:
                patched = tree.read(rel)
                for text in (patched.replace(new, old), patched.replace(new, ""), patched + new):
                    with self.subTest(file=rel, edit=new.splitlines()[0]):
                        self.assertNotEqual(text, patched)
                        tree.write(rel, text)
                        with self.assertRaisesRegex(patch.PatchError, "is not there"):
                            patch.verify_call_parameters(tree)
                tree.write(rel, patched)
            patch.verify_call_parameters(tree)
            # Upstream's fixed values coming back elsewhere, a second field trial string, a key read twice.
            engine = tree.read(patch.TGCALLS_V2)
            for extra, error in (
                ("    x->setMaxBitrate(32 * 1024);\n", "still there"),
                ("    codec.SetParam(webrtc::kCodecParamPTime, 60);\n", "still there"),
                ("    webrtc::DeprecatedGlobalFieldTrials::Set(\"\");\n", "set 2 times"),
                ('    int y = getCustomParameterInt(_customParameters, "audio_ptime_ms");\n', "read 2 times"),
            ):
                with self.subTest(extra=extra):
                    tree.write(patch.TGCALLS_V2, engine + extra)
                    with self.assertRaisesRegex(patch.PatchError, error):
                        patch.verify_call_parameters(tree)
            tree.write(patch.TGCALLS_V2, engine)
            patch.verify_call_parameters(tree)


class SavedTagsTest(unittest.TestCase):
    # Premium checks of upstream that are not about tags; they must stay.
    OTHER_PREMIUM = {
        patch.MESSAGES_CONTROLLER: "    public int getMaxUserReactionsCount() {\n"
                                   "        return getUserConfig().isPremium() ? reactionsUserMaxPremium : reactionsUserMaxDefault;\n"
                                   "    }\n",
        patch.CHAT_ACTIVITY: "        if (SharedConfig.multipleReactionsPromoShowed || cell == null || visibleReaction == null || "
                             "getUserConfig().isPremium()) {\n",
        patch.REACTIONS_CONTAINER: "        if (type == TYPE_TAGS && !UserConfig.getInstance(currentAccount).isPremium()) {\n"
                                   "            showExpandableReactions = false;\n",
    }

    # The upstream files, made of the texts the edits expect.
    def tree(self, root, edits=patch.SAVED_TAGS_EDITS):
        files = {}
        for rel, old, _ in edits:
            files[rel] = files.get(rel, "class X {\n" + self.OTHER_PREMIUM.get(rel, "")) + old + "        x();\n"
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text + "}\n", encoding="utf-8")
        return patch.Tree(root)

    def test_tags_without_premium(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaisesRegex(patch.PatchError, "is not there"):
                patch.verify_saved_tags(tree)
            patch.saved_tags(tree)
            patch.verify_saved_tags(tree)
            self.assertIn("    public boolean savedTagsAvailable() {\n        return true;\n    }\n",
                          tree.read(patch.MESSAGES_CONTROLLER))
            # Every tag place asks savedTagsAvailable() instead of Premium.
            for rel, _, new in patch.SAVED_TAGS_EDITS:
                self.assertNotIn("isPremium()", new)
                self.assertNotIn("userIsPremium", new)
                self.assertNotIn("premiumFeaturesBlocked", new)
            self.assertIn("if (isReactionsAvailable && (!tags || getMessagesController().savedTagsAvailable())) {",
                          tree.read(patch.CHAT_ACTIVITY))
            # A message takes as many tags as with Premium; reactions keep the
            # server's limit for a user without Premium.
            self.assertIn("int maxReactionsCount = areTags() ? MessagesController.getInstance(currentAccount)"
                          ".config.reactionsUserMaxPremium.get() : MessagesController.getInstance(currentAccount)"
                          ".getMaxUserReactionsCount();", tree.read(patch.MESSAGE_OBJECT))
            # The other Premium checks stay as upstream has them.
            for rel, text in self.OTHER_PREMIUM.items():
                self.assertEqual(tree.read(rel).count(text), 1)
            # A second run finds none of the upstream texts.
            with self.assertRaises(patch.PatchError):
                patch.saved_tags(tree)

    def test_upstream_changed(self):
        for i, (rel, old, _) in enumerate(patch.SAVED_TAGS_EDITS):
            changed = old.replace("(", "( ", 1) if "(" in old else old.replace(" == ", " ==  ", 1)
            self.assertNotEqual(changed, old)
            edits = [(r, changed if j == i else o, n) for j, (r, o, n) in enumerate(patch.SAVED_TAGS_EDITS)]
            with self.subTest(edit=i), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), edits)
                with self.assertRaisesRegex(patch.PatchError, "0 occurrences"):
                    patch.saved_tags(tree)
        # An anchor upstream uses twice.
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d), patch.SAVED_TAGS_EDITS + patch.SAVED_TAGS_EDITS[2:3])
            with self.assertRaisesRegex(patch.PatchError, "2 occurrences"):
                patch.saved_tags(tree)

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.saved_tags(tree)
            for rel, old, new in patch.SAVED_TAGS_EDITS:
                patched = tree.read(rel)
                for text in (patched.replace(new, old), patched.replace(new, ""), patched + new):
                    with self.subTest(file=rel, edit=new.splitlines()[1]):
                        self.assertNotEqual(text, patched)
                        tree.write(rel, text)
                        with self.assertRaisesRegex(patch.PatchError, "is not there"):
                            patch.verify_saved_tags(tree)
                tree.write(rel, patched)
            patch.verify_saved_tags(tree)
            # One more place that asks it: some other feature would open.
            for rel in patch.SAVED_TAGS_USES:
                patched = tree.read(rel)
                with self.subTest(file=rel):
                    tree.write(rel, patched + "        if (getMessagesController().savedTagsAvailable()) {\n")
                    with self.assertRaisesRegex(patch.PatchError, "uses of savedTagsAvailable"):
                        patch.verify_saved_tags(tree)
                tree.write(rel, patched)
            # The tags available only with Premium again.
            patched = tree.read(patch.MESSAGES_CONTROLLER)
            tree.write(patch.MESSAGES_CONTROLLER,
                       patched.replace("        return true;\n", "        return getUserConfig().isPremium();\n", 1))
            with self.assertRaises(patch.PatchError):
                patch.verify_saved_tags(tree)


class PremiumStickersTest(unittest.TestCase):
    # Premium checks of upstream that are not about premium stickers; they stay.
    OTHER_PREMIUM = {
        patch.EMOJI_VIEW: "            if (UserConfig.getInstance(currentAccount).isPremium()) {\n"
                          "                premiumStickers = MediaDataController.getInstance(currentAccount).getRecentStickers(MediaDataController.TYPE_PREMIUM_STICKERS);\n",
    }

    # The upstream files, made of the texts the edits expect.
    def tree(self, root, edits=patch.PREMIUM_STICKERS_EDITS):
        files = {}
        for rel, old, _ in edits:
            files[rel] = files.get(rel, "class X {\n" + self.OTHER_PREMIUM.get(rel, "")) + old + "        x();\n"
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text + "}\n", encoding="utf-8")
        return patch.Tree(root)

    def test_stickers_without_premium(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaisesRegex(patch.PatchError, "is not there"):
                patch.verify_premium_stickers(tree)
            patch.premium_stickers(tree)
            patch.verify_premium_stickers(tree)
            self.assertIn("    public boolean premiumStickersAvailable() {\n        return true;\n    }\n",
                          tree.read(patch.MESSAGES_CONTROLLER))
            self.assertIn("if (premiumStickersAvailable() || !premiumFeaturesBlocked() || stickerSet == null) {",
                          tree.read(patch.MESSAGES_CONTROLLER))
            # The sender's effect stays for what else Premium plays there.
            for rel, _, new in patch.PREMIUM_STICKERS_EDITS:
                if rel != patch.CHAT_ACTIVITY:
                    self.assertNotIn("isPremium()", new)
            self.assertIn("getUserConfig().isPremium() || (getMessagesController().premiumStickersAvailable() && messageObject.isPremiumSticker())",
                          tree.read(patch.CHAT_ACTIVITY))
            for rel, text in self.OTHER_PREMIUM.items():
                self.assertEqual(tree.read(rel).count(text), 1)
            # Both cells import the class they now ask.
            for rel in (patch.STICKER_CELL, patch.STICKER_EMOJI_CELL):
                self.assertEqual(tree.read(rel).count("import org.telegram.messenger.MessagesController;\n"), 1)
            with self.assertRaises(patch.PatchError):
                patch.premium_stickers(tree)

    def test_upstream_changed(self):
        for i, (rel, old, _) in enumerate(patch.PREMIUM_STICKERS_EDITS):
            changed = old.replace("(", "( ", 1) if "(" in old else old.replace("import", "import  ", 1)
            self.assertNotEqual(changed, old)
            edits = [(r, changed if j == i else o, n) for j, (r, o, n) in enumerate(patch.PREMIUM_STICKERS_EDITS)]
            with self.subTest(edit=i), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), edits)
                with self.assertRaisesRegex(patch.PatchError, "0 occurrences"):
                    patch.premium_stickers(tree)

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.premium_stickers(tree)
            for rel, old, new in patch.PREMIUM_STICKERS_EDITS:
                patched = tree.read(rel)
                for text in (patched.replace(new, old), patched.replace(new, "")):
                    with self.subTest(file=rel, edit=new.splitlines()[0]):
                        self.assertNotEqual(text, patched)
                        tree.write(rel, text)
                        with self.assertRaisesRegex(patch.PatchError, "is not there"):
                            patch.verify_premium_stickers(tree)
                tree.write(rel, patched)
            patch.verify_premium_stickers(tree)
            for rel in patch.PREMIUM_STICKERS_USES:
                patched = tree.read(rel)
                with self.subTest(file=rel):
                    tree.write(rel, patched + "        if (getMessagesController().premiumStickersAvailable()) {\n")
                    with self.assertRaisesRegex(patch.PatchError, "uses of premiumStickersAvailable"):
                        patch.verify_premium_stickers(tree)
                tree.write(rel, patched)
            patched = tree.read(patch.MESSAGES_CONTROLLER)
            tree.write(patch.MESSAGES_CONTROLLER,
                       patched.replace("        return true;\n", "        return getUserConfig().isPremium();\n", 1))
            with self.assertRaises(patch.PatchError):
                patch.verify_premium_stickers(tree)


class SelfUpdateTest(unittest.TestCase):
    COMPONENTS = {"UpdateAppAlertDialog.java": b"class UpdateAppAlertDialog {}\n", "UpdateLayout.java": b"class UpdateLayout {}\n"}

    # The upstream files, made of the texts the edits expect, and the
    # standalone module's sheet and panel.
    def tree(self, root):
        files = {}
        for rel, old, _ in patch.SELF_UPDATE_EDITS:
            files[rel] = files.get(rel, "class X {\n") + old + "        x();\n"
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text + "}\n", encoding="utf-8")
        (root / patch.APP_LOADER_IMPL).parent.mkdir(parents=True, exist_ok=True)
        (root / patch.APP_LOADER_IMPL).write_text(patch.APP_LOADER_IMPL_UPSTREAM, encoding="utf-8")
        (root / "gradle.properties").write_text("APP_VERSION_CODE=7403\nAPP_VERSION_NAME=13.4.3\n", encoding="utf-8")
        (root / patch.APP_BUILD_GRADLE).write_text("android {\n" + patch.VERSION_CODE + "    defaultConfig {\n" + patch.VERSION_NAME
                                                   + "    }\n}\ndependencies {\n" + patch.APP_DEPENDENCY + "}\n",
                                                   encoding="utf-8")
        (root / "TMessagesProj/build.gradle").write_text("dependencies {\n" + patch.ANDROIDX_CORE + "}\n", encoding="utf-8")
        (root / patch.STANDALONE_COMPONENTS).mkdir(parents=True)
        for name, data in self.COMPONENTS.items():
            (root / patch.STANDALONE_COMPONENTS / name).write_bytes(data)
        return patch.Tree(root)

    def setUp(self):
        shas = {name: hashlib.sha256(data).hexdigest() for name, data in self.COMPONENTS.items()}
        p = unittest.mock.patch.object(patch, "SELF_UPDATE_FILES", shas)
        p.start()
        self.addCleanup(p.stop)

    def test_self_update(self):
        c = config(build=57)
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaisesRegex(patch.PatchError, "is not there"):
                patch.verify_self_update(tree, c)
            patch.self_update(tree, c)
            patch.verify_self_update(tree, c)
            # Only the update places ask the new method; isStandaloneBuild()
            # keeps every other place of the standalone build off.
            for rel, _, new in patch.SELF_UPDATE_EDITS[1:]:
                self.assertNotIn("isStandaloneBuild()", new)
            self.assertIn("public static boolean isSelfUpdatingBuild() {\n        return true;\n    }\n",
                          tree.read(patch.APPLICATION_LOADER))
            self.assertNotIn("isStandalone()", tree.read(patch.APP_LOADER_IMPL))
            for name, data in self.COMPONENTS.items():
                self.assertEqual((tree.root / patch.APP_COMPONENTS / name).read_bytes(), data)
            # The library keeps upstream's version; the app module gets the build.
            self.assertIn("APP_VERSION_NAME=13.4.3\n", tree.read("gradle.properties"))
            self.assertIn('        versionName APP_VERSION_NAME + ".00057" // pluma: 13.4.6.00057, the build number\n',
                          tree.read(patch.APP_BUILD_GRADLE))
            self.assertIn("Integer.parseInt(APP_VERSION_CODE) * 1000 + 57 ", tree.read(patch.APP_BUILD_GRADLE))
            # A second run finds none of the upstream texts.
            with self.assertRaises(patch.PatchError):
                patch.self_update(tree, c)

    def test_upstream_changed(self):
        c = config()
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            (tree.root / patch.STANDALONE_COMPONENTS / "UpdateLayout.java").write_bytes(b"class UpdateLayout { int x; }\n")
            with self.assertRaisesRegex(patch.PatchError, "changed upstream"):
                patch.self_update(tree, c)
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            tree.write(patch.APP_LOADER_IMPL, patch.APP_LOADER_IMPL_UPSTREAM.replace("}\n}\n", "}\n    void y() {}\n}\n"))
            with self.assertRaisesRegex(patch.PatchError, "0 occurrences"):
                patch.self_update(tree, c)

    def test_check(self):
        c = config(build=3)
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.self_update(tree, c)
            for rel, old, new in patch.SELF_UPDATE_EDITS:
                patched = tree.read(rel)
                with self.subTest(file=rel, edit=new.strip().splitlines()[-1]):
                    tree.write(rel, patched.replace(new, old))
                    with self.assertRaisesRegex(patch.PatchError, "is not there"):
                        patch.verify_self_update(tree, c)
                tree.write(rel, patched)
            # One more place that asks it.
            for rel in patch.SELF_UPDATE_USES:
                patched = tree.read(rel)
                with self.subTest(file=rel):
                    tree.write(rel, patched + "        if (ApplicationLoader.isSelfUpdatingBuild()) {\n")
                    with self.assertRaisesRegex(patch.PatchError, "uses of"):
                        patch.verify_self_update(tree, c)
                tree.write(rel, patched)
            # Another build number than the configuration's.
            with self.assertRaisesRegex(patch.PatchError, "versionName"):
                patch.verify_self_update(tree, config(build=4))
            patch.verify_self_update(tree, c)


class LinksTest(unittest.TestCase):
    STRINGS = {
        "values": '<string name="GroupDescription3">Public links such as t.me/title</string>\n'
                  '<string name="TelegramFeaturesUrl">https://t.me/TelegramTips</string>\n',
        "values-de": '<string name="TelegramFeaturesUrl">https://t.me/TelegramTipsDE</string>\n',
    }

    # The upstream files, made of the texts the edits expect, with the t.me
    # literals and host checks upstream keeps.
    def tree(self, root, edits=patch.LINKS_EDITS, strings=STRINGS):
        files, kept = {}, {}
        for rel, old, new, count in edits:
            files[rel] = files.get(rel, "") + (old + "\n") * count
            kept[rel] = kept.get(rel, "") + (new + "\n") * count
        for rel, (full, bare) in patch.LINKS_OUT.items():
            rel = f"{patch.JAVA}/{rel}"
            files[rel] = files.get(rel, "") + 'share("https://t.me/" + name);\n' * full + 'show("t.me/" + name);\n' * bare
        for rel, n in patch.LINKS_KEEP.items():
            rel = f"{patch.JAVA}/{rel}"
            n -= len(patch.LINK_LITERAL.findall(kept.get(rel, "")))
            # The kept literals are not of the forms the table replaces.
            files[rel] = files.get(rel, "") + 'open("http://t.me/BotFather");\n' * n
        for rel, n in patch.HOSTS_KEEP.items():
            rel = f"{patch.JAVA}/{rel}"
            files[rel] = files.get(rel, "") + 'if ("t.me".equals(uri.getHost())) {}\n' * n
        for lang, text in strings.items():
            files[f"{patch.RES}/{lang}/strings.xml"] = text
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        return patch.Tree(root)

    def test_links(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaisesRegex(patch.PatchError, "is not there"):
                patch.verify_links(tree)
            patch.links(tree)
            patch.verify_links(tree)
            for rel in patch.LINKS_OUT:
                self.assertNotRegex(tree.read(f"{patch.JAVA}/{rel}"), r'"(?:https://)?t\.me/" \+ name')
            self.assertIn('"https://pluma.chat/" + name', tree.read(f"{patch.JAVA}/ui/ChatActivity.java"))
            self.assertIn('show("pluma.chat/" + name)', tree.read(f"{patch.JAVA}/ui/Cells/StickerSetCell.java"))
            manifest = tree.read(f"{patch.MAIN}/AndroidManifest.xml")
            self.assertEqual(manifest.count('<data android:host="pluma.chat" android:scheme="https" />'), 1)
            self.assertEqual(manifest.count('<intent-filter android:autoVerify="true">'), 1)
            # pluma.chat is only in the filter with the paths of links.
            for block in re.findall(r"<intent-filter.*?</intent-filter>", manifest, re.S):
                if "pluma.chat" in block:
                    self.assertIn('android:autoVerify="true"', block)
                    self.assertIn('<data android:pathPrefix="/joinchat/" />', block)
                    self.assertIn('<data android:pathPrefix="/webproxy" />', block)
                    self.assertIn('<data android:pathAdvancedPattern="/[A-Za-z][A-Za-z0-9_]{4,31}" />', block)
                    self.assertNotIn("android:pathPattern", block)
            self.assertIn('<data android:scheme="https"/>', manifest)
            browser = tree.read(f"{patch.JAVA}/messenger/browser/Browser.java")
            for name in patch.LINK_SITE_PATHS:
                self.assertIn(f'"{name}"', browser)
            self.assertIn("return plumaUsername(link.substring(19));", browser)
            self.assertIn("pluma.chat/title", tree.read(f"{patch.RES}/values/strings.xml"))
            self.assertIn("https://t.me/TelegramTipsDE", tree.read(f"{patch.RES}/values-de/strings.xml"))
            # A second run finds none of the upstream texts.
            with self.assertRaises(patch.PatchError):
                patch.links(tree)

    def test_upstream_changed(self):
        for i, (_, old, _, _) in enumerate(patch.LINKS_EDITS):
            changed = old[0] + "x" + old[1:]
            edits = [(r, changed if j == i else o, n, c) for j, (r, o, n, c) in enumerate(patch.LINKS_EDITS)]
            with self.subTest(edit=old.strip()[:60]), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), edits)
                with self.assertRaisesRegex(patch.PatchError, "0 occurrences"):
                    patch.links(tree)
        # One more outgoing t.me link in a file of the table.
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            rel = f"{patch.JAVA}/ui/PhotoViewer.java"
            tree.write(rel, tree.read(rel) + 'share("https://t.me/" + name);\n')
            with self.assertRaisesRegex(patch.PatchError, "3 occurrences"):
                patch.links(tree)
        # The text about public links in a bundled translation too.
        strings = dict(self.STRINGS, **{"values-de": self.STRINGS["values"]})
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d), strings=strings)
            with self.assertRaisesRegex(patch.PatchError, "GroupDescription3 in values, values-de"):
                patch.links(tree)

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.links(tree)
            for rel, old, new, _ in patch.LINKS_EDITS:
                patched = tree.read(rel)
                with self.subTest(edit=old.strip()[:60]):
                    tree.write(rel, patched.replace(new, old))
                    with self.assertRaisesRegex(patch.PatchError, "is not there"):
                        patch.verify_links(tree)
                tree.write(rel, patched)
            patch.verify_links(tree)
            # A new t.me link anywhere, a new t.me host check without
            # pluma.chat, a new built-in text with t.me.
            for rel, extra, error in (
                    (f"{patch.JAVA}/ui/ProfileActivity.java", 'share("https://t.me/" + name);\n', "t.me links left"),
                    (f"{patch.JAVA}/ui/PhotoViewer.java", 'show("t.me/" + name);\n', "t.me links left"),
                    (f"{patch.JAVA}/ui/LaunchActivity.java", 'if (host.equals("telegram.me")) {}\n', "host checks"),
                    (f"{patch.JAVA}/ui/LinkManager.java", 'if ("t.me".equalsIgnoreCase(host)) {}\n', "host checks"),
                    (f"{patch.RES}/values-de/strings.xml", '<string name="X">Links wie t.me/name</string>\n',
                     "X still shows t.me")):
                path = tree.root / rel
                patched = path.read_text(encoding="utf-8") if path.exists() else None
                with self.subTest(file=rel, extra=extra):
                    path.parent.mkdir(parents=True, exist_ok=True)
                    path.write_text((patched or "") + extra, encoding="utf-8")
                    with self.assertRaisesRegex(patch.PatchError, error):
                        patch.verify_links(tree)
                if patched is None:
                    path.unlink()
                else:
                    path.write_text(patched, encoding="utf-8")
            patch.verify_links(tree)

    def test_tables(self):
        for rel, old, new, count in patch.LINKS_EDITS:
            self.assertTrue(patch.LINK_HOST in new or r"pluma\\.chat" in new, new)
            self.assertNotIn(patch.LINK_HOST, old)
            self.assertGreater(count, 0)
        for rel, counts in patch.LINKS_OUT.items():
            self.assertGreater(sum(counts), 0, rel)
        for table in (patch.LINKS_KEEP, patch.HOSTS_KEEP):
            self.assertTrue(all(n > 0 for n in table.values()))
        self.assertFalse({key for key, _, _, _ in patch.LINK_STRINGS} & patch.LINK_STRINGS_KEEP)

    def test_site_paths(self):
        # The site's paths, the same list in every client.
        self.assertEqual(patch.LINK_SITE_PATHS, (
            "iphone", "ipad", "android", "mac", "windows", "linux", "web", "pero", "app", "en", "dl", "ios",
            "collect", "assets", "_l", ".well-known",
            "favicon.svg", "og.png", "apple-touch-icon.png", "404.html", "progress.json"))
        self.assertEqual(len(set(patch.LINK_SITE_PATHS)), len(patch.LINK_SITE_PATHS))
        self.assertTrue(all(p == p.lower() for p in patch.LINK_SITE_PATHS))
        # No link prefix the manifest takes is a page of the site.
        for prefix in patch.LINK_PATH_PREFIXES:
            self.assertTrue(prefix.startswith("/"), prefix)
            self.assertNotIn(prefix.strip("/").lower(), patch.LINK_SITE_PATHS)

    def test_username_patterns(self):
        # The manifest's patterns read as Android's advanced glob does: the
        # whole path, a set or a dot with an optional count, no alternatives.
        def matches(path):
            return any(re.fullmatch(p, path) for p in patch.LINK_USERNAME_PATTERNS)
        for path in ("/durov", "/Durov_1", "/durov/123", "/durov/s/5", "/durov/", "/a" + "b" * 31):
            self.assertTrue(matches(path), path)
        for path in ("/", "/abcd", "/1abcd", "/_abcd", "/a" + "b" * 32, "/en/iphone", "/ipad", "/dl/x",
                     "/.well-known/assetlinks.json", "/favicon.svg", "/_l/x", "/pero", "/web"):
            self.assertFalse(matches(path), path)
        # The site's words of 5 letters and more still match: the app opens
        # those in the browser (Browser.isPlumaSite in LaunchActivity).
        self.assertEqual(sorted(p for p in patch.LINK_SITE_PATHS if matches("/" + p)),
                         ["android", "assets", "collect", "iphone", "linux", "windows"])


class SchemeTest(unittest.TestCase):
    # The files the scheme edits read, with the literals they expect.
    def tree(self, root):
        files = {f"{patch.JAVA}/{rel}": '"tg://x";\n' * colon + '"tg";\n' * bare
                 for rel, (colon, bare) in patch.SCHEME_JAVA.items()}
        link_manager = f"{patch.JAVA}/{patch.SCHEME_REGEX[0]}"
        files[link_manager] = files.get(link_manager, "") + patch.SCHEME_REGEX[1] + "\n"
        files[f"{patch.JAVA}/messenger/AndroidUtilities.java"] += "|ton|tg|tonsite):\n"
        files[f"{patch.JAVA}/messenger/LinkifyPort.java"] = "|ton|tg|tonsite)://\n"
        files[f"{patch.MAIN}/AndroidManifest.xml"] = '<data android:scheme="tg" />\n'
        files[f"{patch.RES}/xml/shortcuts.xml"] = 'android:value="tg://x"\n' * 6
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        return patch.Tree(root)

    def test_scheme_of_the_new_places(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.brand_scheme(tree)
            for rel in ("utils/proxy/ProxySettings.java", "ui/Cells/ChatMessageBotButtons.java",
                        "ui/QrShare/QrScanOverlay.java", "messenger/NotificationsController.java"):
                text = tree.read(f"{patch.JAVA}/{rel}")
                self.assertIn('"plm:', text, rel)
                self.assertNotRegex(text, patch.SCHEME_LITERAL)
            link_manager = tree.read(f"{patch.JAVA}/{patch.SCHEME_REGEX[0]}")
            self.assertNotIn(patch.SCHEME_REGEX[1], link_manager)
            self.assertIn(patch.SCHEME_REGEX[2], link_manager)


class StickerSetsTest(unittest.TestCase):
    def tree(self, root, text):
        (root / patch.MESSAGES_CONTROLLER).parent.mkdir(parents=True, exist_ok=True)
        (root / patch.MESSAGES_CONTROLLER).write_text(text, encoding="utf-8")
        return patch.Tree(root)

    def test_kind_of_sets(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d), "x\n" + patch.STICKER_SETS_OLD + "y\n")
            with self.assertRaises(patch.PatchError):
                patch.verify_sticker_sets(tree)
            patch.sticker_sets(tree)
            patch.verify_sticker_sets(tree)
            text = tree.read(patch.MESSAGES_CONTROLLER)
            self.assertIn("type = MediaDataController.TYPE_EMOJIPACKS;", text)
            self.assertNotIn("loadStickers(MediaDataController.TYPE_IMAGE, false, true)", text)

    def test_upstream_changed(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d), patch.STICKER_SETS_OLD.replace("TYPE_IMAGE", "TYPE_IMAGE "))
            with self.assertRaises(patch.PatchError):
                patch.sticker_sets(tree)


class BrandTest(unittest.TestCase):
    def test_rename_strings(self):
        xml = ('<string name="TelegramFAQ">Telegram FAQ</string>\n'
               '<string name="Tips">https://t.me/TelegramTips</string>\n'
               '<string name="Faq">https://telegram.org/faq and Telegram.org</string>\n'
               '<string name="A">__Telegram Premium.__ Use Telegram. INVITE TO TELEGRAM</string>\n'
               '<string name="B">Telegramm, @Telegram, Telegram\'s</string>\n'
               '<string name="C">텔레그램이 텔레그램</string>\n'
               '<string name="D">no linked\\nTelegram account, Telegram</string>\n')
        out, counts = patch.rename_strings(xml, (("텔레그램이", "Pluma가", 1), ("텔레그램", "Pluma", 1)))
        self.assertEqual(out, '<string name="TelegramFAQ">Pluma FAQ</string>\n'
                              '<string name="Tips">https://t.me/TelegramTips</string>\n'
                              '<string name="Faq">https://telegram.org/faq and Telegram.org</string>\n'
                              '<string name="A">__Pluma Premium.__ Use Pluma. INVITE TO PLUMA</string>\n'
                              '<string name="B">Telegramm, @Telegram, Pluma\'s</string>\n'
                              '<string name="C">Pluma가 Pluma</string>\n'
                              '<string name="D">no linked\\nPluma account, Pluma</string>\n')
        self.assertEqual((counts["Telegram"], counts["TELEGRAM"], counts["텔레그램이"], counts["텔레그램"]), (6, 1, 1, 1))
        self.assertTrue(patch.JAVA_NAME_LITERAL.search(r'text = "no linked\nTelegram account";'))
        self.assertFalse(patch.JAVA_NAME_LITERAL.search(r'text = "no linked\nTelegramm";'))

    def test_invite_link(self):
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            for rel in patch.INVITE_LINK_FILES:
                (root / patch.JAVA / rel).parent.mkdir(parents=True, exist_ok=True)
                (root / patch.JAVA / rel).write_text('link = "https://telegram.org/dl";\n', encoding="utf-8")
            tree = patch.Tree(root)
            patch.brand_invite_link(tree)
            for rel in patch.INVITE_LINK_FILES:
                self.assertEqual(tree.read(f"{patch.JAVA}/{rel}"), 'link = "https://pluma.chat/";\n')
            with self.assertRaises(patch.PatchError):
                patch.brand_invite_link(tree)
        self.assertFalse(set(patch.INVITE_LINK_FILES) & set(patch.TELEGRAM_SITE_KEEP))

    def test_assets_are_rendered(self):
        res = patch.BRAND / "res"
        files = {p.relative_to(res).as_posix() for p in res.rglob("*") if p.is_file()}
        self.assertEqual(files, set(patch.BRAND_ASSETS) | set(patch.BRAND_ADDED),
                         "run brand/render.py and update BRAND_ASSETS or BRAND_ADDED")
        self.assertFalse(set(patch.BRAND_ASSETS) & set(patch.BRAND_ADDED))
        for rel, sha in patch.BRAND_ADDED.items():
            self.assertEqual(hashlib.sha256((res / rel).read_bytes()).hexdigest(), sha, rel)
        for rel in files:
            if rel.endswith((".png", ".webp")):
                data = (res / rel).read_bytes()
                self.assertEqual(data[:4] == b"RIFF", rel.endswith(".webp"), rel)
                self.assertGreater(min(patch.image_size(data)), 0, rel)
        for _, _, _, _, src in patch.BRAND_LAYERS:
            groups = json.loads((patch.BRAND / src).read_text())
            self.assertEqual([g["ty"] for g in groups], ["gr"] * 4, src)

    def test_devices_animation(self):
        # The copy brand/render.py makes of the source: a Lottie animation of
        # the size of a sticker.
        data = (patch.BRAND / "res/raw/pluma_devices.json").read_bytes()
        self.assertEqual(data, (patch.BRAND.parent / "lottie/pluma-devices.json").read_bytes(), "run brand/render.py")
        anim = json.loads(data)
        self.assertEqual((anim["w"], anim["h"]), (512, 512))
        self.assertGreater(anim["op"], anim["ip"])
        self.assertTrue(anim["layers"])

    def test_mark_write_animation(self):
        # brand/mark_write.py writes the same bytes from the kit's mark again,
        # the file BRAND_ADDED names, and prints the resting ink box the intro
        # lays the mark out by.
        rel = "raw/pluma_mark_write.json"
        data = (patch.BRAND / "res" / rel).read_bytes()
        self.assertEqual(hashlib.sha256(data).hexdigest(), MARK_WRITE_SHA256)
        self.assertEqual(patch.BRAND_ADDED[rel], MARK_WRITE_SHA256)
        with tempfile.TemporaryDirectory() as d:
            out = pathlib.Path(d) / "mark_write.json"
            run = subprocess.run([sys.executable, "-I", str(patch.BRAND.parent / "mark_write.py"),
                                  str(patch.BRAND.parent / "svg/pluma-mark.svg"), str(out)],
                                 check=True, capture_output=True, text=True)
            self.assertEqual(out.read_bytes(), data, "run brand/render.py")
        box = re.search(r"resting ink box x ([\d.]+)\.\.([\d.]+) y ([\d.]+)\.\.([\d.]+)", run.stdout)
        self.assertIsNotNone(box, run.stdout)
        self.assertEqual(intro_constants("MARK_INK_LEFT", "MARK_INK_RIGHT", "MARK_INK_TOP", "MARK_INK_BOTTOM"),
                         [float(v) for v in box.groups()])
        # What IntroActivity relies on: the kit's grid and frame rate, the
        # layer names it recolours, the kit's light ink drawn first.
        anim = json.loads(data)
        self.assertEqual((anim["w"], anim["h"], anim["fr"], anim["ip"], anim["op"]), (512, 512, 60, 0, 132))
        self.assertEqual(intro_constants("MARK_GRID"), [512])
        self.assertEqual([layer["nm"] for layer in anim["layers"]], ["Quill", "Feather1", "Feather2", "Feather3", "Ring"])
        self.assertEqual(re.findall(r'"(\w+)\.\*\*"', intro_text()), ["Ring", "Feather1", "Feather2", "Feather3"])
        inks = []
        for name in ("Ring", "Feather1", "Feather2", "Feather3"):
            layer = patch.brand_layer(anim, rel, name, None)
            stroke = [it for it in layer["shapes"][0]["it"] if it["ty"] == "st"]
            inks.append("#%02X%02X%02X" % tuple(int(c * 255) for c in stroke[0]["c"]["k"][:3]))
        self.assertEqual(inks, ["#111111", "#4A4A4A", "#8A8A8A", "#BDBDBD"])

    def test_add_asset(self):
        rel = "raw/pluma_devices.json"
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            raw = root / patch.RES / "raw"
            raw.mkdir(parents=True)
            tree = patch.Tree(root)
            with self.assertRaisesRegex(patch.PatchError, "SHA-256"):
                patch.add_asset(tree, rel, "0" * 64)
            # A resource of the same name, whatever its extension.
            (raw / "pluma_devices.tgs").write_bytes(b"")
            with self.assertRaisesRegex(patch.PatchError, "pluma_devices.tgs"):
                patch.add_asset(tree, rel, patch.BRAND_ADDED[rel])
            (raw / "pluma_devices.tgs").unlink()
            patch.add_asset(tree, rel, patch.BRAND_ADDED[rel])
            self.assertEqual((raw / "pluma_devices.json").read_bytes(), (patch.BRAND / "res" / rel).read_bytes())

    def test_edit_string(self):
        xml = ('<string name="Url">https://desktop.telegram.org/</string>\n'
               '<string name="Info">Get it from *desktop.telegram.org*.</string>\n')
        out = patch.edit_string(xml, "x", "Url", "https://desktop.telegram.org/", "https://pluma.chat/")
        out = patch.edit_string(out, "x", "Info", "*desktop.telegram.org*", "*pluma.chat*")
        self.assertEqual(out, '<string name="Url">https://pluma.chat/</string>\n'
                              '<string name="Info">Get it from *pluma.chat*.</string>\n')
        for key, old in (("Url", "https://desktop.telegram.org"),     # a URL is the whole text
                         ("Info", "*getdesktop.telegram.org*"),       # the link the text marks
                         ("Other", "https://desktop.telegram.org/")):  # no such string
            with self.subTest(key=key), self.assertRaises(patch.PatchError):
                patch.edit_string(xml, "x", key, old, "https://pluma.chat/")
        with self.assertRaises(patch.PatchError):
            patch.edit_string(xml + xml, "x", "Url", "https://desktop.telegram.org/", "https://pluma.chat/")

    def test_client_links(self):
        for key, old, new, langs in patch.CLIENT_LINKS:
            with self.subTest(key=key, old=old):
                self.assertLessEqual(set(langs), set(patch.STRING_RENAMES))
                self.assertRegex(old, patch.CLIENT_SITES)
                self.assertNotIn("telegram.org", new)
                if key.endswith("Url"):
                    self.assertRegex(new, r"\Ahttps://(web\.)?pluma\.chat/\Z")

    def test_image_size(self):
        png = b"\x89PNG\r\n\x1a\n" + b"\0\0\0\rIHDR" + (82).to_bytes(4, "big") + (74).to_bytes(4, "big")
        self.assertEqual(patch.image_size(png), (82, 74))
        vp8l = b"RIFF\0\0\0\0WEBPVP8L\0\0\0\0\x2f" + ((81 | (73 << 14)).to_bytes(4, "little"))
        self.assertEqual(patch.image_size(vp8l), (82, 74))

    def test_edit_accents(self):
        rows = "".join(f"                new int[]    {{ {r}0,  0x{r}1 }},\n" for r in range(10))
        text = ('        themeInfo.name = "Blue";\n'
                "        themeInfo.setAccentColorOptions(\n" + rows +
                '                new String[] {         "",  "slug" }\n'
                "                );\n")
        out = patch.edit_accents(text, "Blue", ((1, 1, "0x11", "0xFF5B7A5E"),))
        self.assertIn("new int[]    { 10,  0xFF5B7A5E },\n", out)
        self.assertEqual(out.replace("0xFF5B7A5E", "0x11"), text)
        with self.assertRaises(patch.PatchError):
            patch.edit_accents(text, "Blue", ((1, 1, "0x12", "0x0"),))
        with self.assertRaises(patch.PatchError):
            patch.edit_accents(text, "Dark Blue", ())
        # "Day" passes null for two of its arrays.
        nulls = text.replace("new int[]    { 50,  0x51 },", "null,")
        self.assertEqual(patch.accent_table(nulls, "Blue")[5], [])
        self.assertIn("0xFF5B7A5E", patch.edit_accents(nulls, "Blue", ((1, 1, "0x11", "0xFF5B7A5E"),)))
        with self.assertRaises(patch.PatchError):
            patch.edit_accents(nulls, "Blue", ((5, 0, "50", "0"),))

    def test_edit_attheme(self):
        text = "a=-1\nb=5\n"
        self.assertEqual(patch.edit_attheme(text, "t", (("a", -1, "#5B7A5E"), ("c", None, "#80000000")), {"a", "c"}),
                         "a=-10782114\nb=5\nc=-2147483648\n")
        for table in ((("a", -2, "#000000"),), (("a", None, "#000000"),), (("x", None, "#000000"),)):
            with self.subTest(table=table), self.assertRaises(patch.PatchError):
                patch.edit_attheme(text, "t", table, {"a", "c"})
        # An unterminated last line, which the app never reads, stays last and
        # does not set its key.
        self.assertEqual(patch.edit_attheme("a=-1\nb=5", "t", (("a", -1, "#5B7A5E"), ("b", None, "#80000000")),
                                            {"a", "b"}),
                         "a=-10782114\nb=-2147483648\nb=5")
        with self.assertRaises(patch.PatchError):
            patch.edit_attheme("a=-1\nb=5", "t", (("b", 5, "#000000"),), {"a", "b"})

    def test_tables(self):
        for name, table in patch.THEME_FILES.items():
            keys = [k for k, _, _ in table]
            self.assertEqual(len(keys), len(set(keys)), name)
            for _, _, colour in table:
                self.assertRegex(colour, r"\A#(?:[0-9A-F]{6}|[0-9A-F]{8})\Z")
        # Every bundled theme has its table and is checked.
        self.assertEqual(set(patch.THEME_FILES), {asset for asset, _, _ in patch.DEFAULT_THEMES.values()})
        self.assertLessEqual(set(patch.ACCENTS), set(patch.DEFAULT_THEMES))
        for theme, base in patch.ACCENT_BASES.items():
            # The base is the colour the accent of id 0 had.
            self.assertTrue(any(row == 0 and old == base for row, _, old, _ in patch.ACCENTS[theme]), theme)
        self.assertFalse(set(patch.SCHEME_JAVA) & set(patch.SCHEME_KEEP))
        self.assertEqual(set(patch.STRING_LOCAL_NAMES) - set(patch.STRING_RENAMES), set())

    def test_outgoing_contrast(self):
        # What a table writes on the outgoing bubble reads at least as well on
        # Pluma's bubble as Telegram's colour on Telegram's, at each end of the
        # bubble's gradient (WCAG 2 contrast ratio).
        def colour(value):
            return (value if isinstance(value, int) else patch.argb(value)) & 0xFFFFFFFF

        def luminance(c):
            def channel(x):
                x /= 255
                return x / 12.92 if x <= 0.04045 else ((x + 0.055) / 1.055) ** 2.4
            r, g, b = (channel((c >> s) & 0xFF) for s in (16, 8, 0))
            return 0.2126 * r + 0.7152 * g + 0.0722 * b

        def contrast(fg, bg):
            a = (fg >> 24) / 255
            fg = sum(round(a * ((fg >> s) & 0xFF) + (1 - a) * ((bg >> s) & 0xFF)) << s for s in (16, 8, 0))
            hi, lo = sorted((luminance(fg), luminance(bg)), reverse=True)
            return (hi + 0.05) / (lo + 0.05)

        on_bubble = ("chat_messageTextOut", "chat_messageLinkOut")
        for name, table in patch.THEME_FILES.items():
            rows = {key: (old, new) for key, old, new in table}
            old_bubble, new_bubble = rows["chat_outBubble"]
            old_end, new_end = rows.get("chat_outBubbleGradient", (None, None))
            ends = [(colour(old_bubble), colour(new_bubble)),
                    (colour(old_end if old_end is not None else old_bubble),
                     colour(new_end if new_end is not None else new_bubble))]
            for key, (old, new) in rows.items():
                if old is None or key.startswith("chat_outBubble"):
                    continue
                if not (key.startswith("chat_out") or key in on_bubble):
                    continue
                for telegram, pluma in ends:
                    self.assertGreaterEqual(contrast(colour(new), pluma), contrast(colour(old), telegram),
                                            f"{name} {key}")


class IntroTest(unittest.TestCase):
    # IntroActivity and IntroRenderer.c as upstream writes them, from the texts
    # the edits expect.
    UPSTREAM = {rel: "".join(old + "\n" for r, old, _ in patch.INTRO_EDITS if r == rel)
                for rel in (patch.INTRO, patch.INTRO_RENDERER)}
    UPSTREAM[patch.INTRO_RENDERER] += patch.INTRO_PACE[1]

    def tree(self, root, texts=None):
        for rel, text in (texts or self.UPSTREAM).items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        return patch.Tree(root)

    def test_page_one_shows_the_mark(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            # Upstream's page 1: the disc and the plane, the old layout.
            with self.assertRaisesRegex(patch.PatchError, "is still there"):
                patch.verify_intro(tree)
            patch.brand_intro(tree)
            patch.verify_intro(tree)
            renderer = tree.read(patch.INTRO_RENDERER)
            self.assertNotIn("telegram_sphere", renderer)
            self.assertNotIn("telegram_plane", renderer)
            # The speedometer of page 2 fades out on page 1 and in on page 2,
            # with no disc over it, at the pace the mark crosses with.
            self.assertIn("fast_body.params.alpha = t(1, 0, 0, duration_const, Linear);", renderer)
            self.assertIn("fast_body.params.alpha = t(0, 1, 0, duration_const, Linear);", renderer)
            self.assertNotIn("fast_body.params.alpha = 1;", renderer)
            self.assertEqual(patch.INTRO_PACE, (patch.INTRO_RENDERER, "static float duration_const = 0.3f;\n"))
            self.assertEqual(intro_constants("MARK_FADE_MS"), [300])
            # A second run finds none of the upstream texts.
            with self.assertRaises(patch.PatchError):
                patch.brand_intro(tree)

    def test_layout(self):
        # Layout B, its three numbers on one line: the mark's ink 128 dp high,
        # 32 dp over the wordmark, the group from the mark to the dots at 44 %
        # of the free space; the start button 24 dp over the navigation bar.
        self.assertEqual(intro_constants("MARK_DP", "MARK_GAP_DP", "MARK_BIAS", "BUTTON_BOTTOM_DP"), [128, 32, 0.44, 24])
        self.assertEqual(len(re.findall(r"\bfloat MARK_DP = [\d.]+, MARK_GAP_DP = [\d.]+, MARK_BIAS = [\d.]+f;\n",
                                        intro_text())), 1)
        # The kit's ink, light and dark.
        text = intro_text()
        self.assertIn("MARK_INK_LIGHT = {0xFF111111, 0xFF4A4A4A, 0xFF8A8A8A, 0xFFBDBDBD};", text)
        self.assertIn("MARK_INK_DARK = {0xFFE8ECE8, 0xFFBDBDBD, 0xFF8A8A8A, 0xFF6B6F6B};", text)

    def test_upstream_changed(self):
        for i, (rel, old, _) in enumerate(patch.INTRO_EDITS):
            with self.subTest(edit=i), tempfile.TemporaryDirectory() as d:
                texts = dict(self.UPSTREAM)
                texts[rel] = texts[rel].replace(old, re.sub(r"(\S)", r"\1 ", old, count=1))
                with self.assertRaises(patch.PatchError):
                    patch.brand_intro(self.tree(pathlib.Path(d), texts))
        # The pace of IntroRenderer's pictures, which the mark crosses with.
        with tempfile.TemporaryDirectory() as d:
            texts = dict(self.UPSTREAM)
            texts[patch.INTRO_RENDERER] = texts[patch.INTRO_RENDERER].replace("0.3f", "0.25f")
            with self.assertRaisesRegex(patch.PatchError, "duration_const"):
                patch.brand_intro(self.tree(pathlib.Path(d), texts))
        # The old layout or a sprite of page 1 somewhere the edits do not reach.
        for rel, s in patch.INTRO_GONE:
            with self.subTest(gone=s), tempfile.TemporaryDirectory() as d:
                texts = dict(self.UPSTREAM)
                texts[rel] += s + "\n"
                with self.assertRaisesRegex(patch.PatchError, "is still there"):
                    patch.brand_intro(self.tree(pathlib.Path(d), texts))

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.brand_intro(tree)
            patched = {rel: tree.read(rel) for rel in self.UPSTREAM}
            for rel, old, new, error in (
                (patch.INTRO_RENDERER, "        rglNormalDraw();\n    } else if (current_page == 2) {\n",
                 "        rglNormalDraw();\n        draw_textured_shape(&telegram_sphere, main_matrix, NORMAL);\n"
                 "    } else if (current_page == 2) {\n", "telegram_"),
                (patch.INTRO, "showMark(i == 0, true);", "", "incomplete"),
                (patch.INTRO, "showMark(viewPager.getCurrentItem() == 0, false);", "", "incomplete"),
                (patch.INTRO, "R.raw.pluma_mark_write, markSize", "R.raw.sun, markSize", "incomplete"),
            ):
                with self.subTest(error=error, new=new):
                    self.assertIn(old, patched[rel])
                    tree.write(rel, patched[rel].replace(old, new))
                    with self.assertRaisesRegex(patch.PatchError, error):
                        patch.verify_intro(tree)
                    tree.write(rel, patched[rel])

    def test_every_edit_is_checked(self):
        # verify_intro, which verify_brand runs on the patched tree, fails when
        # any one of the edits is missing.
        for i in range(len(patch.INTRO_EDITS)):
            with self.subTest(edit=i), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d))
                for rel, old, new in patch.INTRO_EDITS[:i] + patch.INTRO_EDITS[i + 1:]:
                    tree.replace(rel, old, new)
                with self.assertRaises(patch.PatchError):
                    patch.verify_intro(tree)

    def test_mark_frames(self):
        # With the system's animations off the written mark is chosen before
        # the view starts decoding (setAnimation). RLottieDrawable's worker
        # reads the frame again after a decode: a frame set meanwhile would be
        # taken for the end, and the intro would keep the decoded first frame.
        # showMark then leaves that frame as it is.
        text = intro_text()
        still = "markDrawable.setCurrentFrame(markDrawable.getFramesCount() - 1, true);\n"
        self.assertEqual(text.count(still), 1)
        self.assertLess(text.index('new RLottieDrawable(R.raw.pluma_mark_write, markSize'), text.index(still))
        self.assertLess(text.index(still), text.index("markView.setAnimation(markDrawable);\n"))
        show = intro_method("showMark")
        self.assertIn("            } else if (!markDrawable.isLastFrame()) {\n", show)
        # A replay draws nothing until its first frame is decoded rather than
        # the written mark of the time before; only that reset blanks it.
        self.assertIn("                markDrawable.setInvalidateOnProgressSet(true);\n"
                      "                markDrawable.setCurrentFrame(0, true, true);\n"
                      "                markDrawable.setInvalidateOnProgressSet(false);\n"
                      "                markView.playAnimation();\n", show)
        self.assertEqual(text.count("setInvalidateOnProgressSet("), 2)
        # The ink: the four layers in one decode, and only when the theme's
        # ink changes, not at every step of an animated theme change.
        self.assertRegex(intro_method("updateMarkInk"),
                         r"\n        if \(ink == markInk\) \{\n            return;\n        \}\n"
                         r"        markInk = ink;\n"
                         r"        markDrawable\.beginApplyLayerColors\(\);\n"
                         r"        for \([^\n]*\n            markView\.setLayerColor\([^\n]*\n        \}\n"
                         r"        markDrawable\.commitApplyLayerColors\(\);\n    \}\n$")
        self.assertIn("        markInk = null;\n", intro_method("releaseMark"))


# The accents of the default themes as the patch leaves them: (id, accent, my
# messages) by theme. The day themes shift from 0xFF328ACF, the night ones from
# 0xff3685fa.
FIXTURE_ACCENTS = {
    "Blue": (("99", "0xFF5B7A5E", "0x00000000"), ("0", "0xFF328ACF", "0x00000000")),
    "Day": (("9", "0xFF5B7A5E", "0x00000000"), ("0", "0xFF5B7A5E", "0x00000000")),
    "Arctic Blue": (("0", "0xFF5B7A5E", "0x00000000"),),
    "Night": (("0", "0xff9DBB9F", "0x00000000"),),
    "Dark Blue": (("0", "0xff9DBB9F", "0x00000000"),),
}
FIXTURE_BASES = {"Day": "0xFF328ACF", "Arctic Blue": "0xFF328ACF", "Night": "0xff3685fa", "Dark Blue": "0xff3685fa"}


def theme_java(changes=None, extra=""):
    """A Theme.java with the five default themes, as the patch leaves them.
    changes: {(theme, id): (accent, my messages)}. "Day" passes null for two
    of its arrays, as upstream does."""
    changes = changes or {}

    def theme(name):
        ids = [i for i, _, _ in FIXTURE_ACCENTS[name]]
        accents = [changes.get((name, i), (a, m)) for i, a, m in FIXTURE_ACCENTS[name]]
        n = len(ids)
        zeros = ", ".join(["0x00000000"] * n)
        slugs = ", ".join(['""'] * n)
        wallpaper = [f"new int[]    {{ {zeros} }},"] * 4
        if name == "Day":
            wallpaper[2:] = ["null,"] * 2
        rows = ([f"new int[]    {{ {', '.join(a for a, _ in accents)} }},",
                 f"new int[]    {{ {', '.join(m for _, m in accents)} }},", f"new int[]    {{ {zeros} }},"]
                + wallpaper
                + [f"new int[]    {{ {', '.join(ids)} }},", f"new String[] {{ {slugs} }},"]
                + [f"new int[]    {{ {', '.join(['0'] * n)} }},"] * 2)
        rows[-1] = rows[-1].rstrip(",")
        base = FIXTURE_BASES.get(name)
        return (f'        themeInfo.name = "{name}";\n'
                "        themeInfo.setAccentColorOptions(\n"
                + "".join(f"                {r}\n" for r in rows) +
                "                );\n" + (f"        themeInfo.accentBaseColor = {base};\n" if base else "") +
                "        sortAccents(themeInfo);\n"
                "        themes.add(themeInfo);\n")
    return ("        fallbackKeys.put(key_e, Theme.key_f);\n"
            "        themeAccentExclusionKeys.add(key_d);\n"
            "        for (int i = 0; i < keys_avatar.length; i++) {\n"
            "            themeAccentExclusionKeys.add(keys_avatar[i]);\n"
            "        }\n"
            "    public static int[] keys_avatar = {key_h};\n"
            + "".join(theme(name) for name in FIXTURE_ACCENTS)
            + extra)


COLORS_JAVA = """
    public static final int TELEGRAM_COLOR = 0xFF229AF0;        // -14509328
        defaultColors[key_a] = TELEGRAM_COLOR;
        defaultColors[key_b] = 0xffff0000;
        defaultColors[key_c] = 0xFF3030D0;
        defaultColors[key_d] = TELEGRAM_COLOR;
        defaultColors[key_e] = TELEGRAM_COLOR;
        defaultColors[key_f] = TELEGRAM_COLOR;
        defaultColors[key_g] = ColorUtils.setAlphaComponent(Color.WHITE, 90);
        defaultColors[key_h] = 0xFF5CAFFA;
        defaultColors[key_i] = 0xFF30C8D0;
""" + "".join(f'        colorKeysMap.put(key_{k}, "{k}");\n' for k in "abcdefghi")


class ThemeTest(unittest.TestCase):
    FILES = {asset: f"f={patch.argb('#9DBB9F' if dark else '#5B7A5E')}\n"
             for asset, _, dark in patch.DEFAULT_THEMES.values()}

    def test_accent_shift(self):
        # The base becomes the accent; what lies 30 degrees away stays.
        self.assertEqual(patch.accent_shift(0xFF328ACF, 0xFF5B7A5E, 0xFF328ACF, False), 0xFF5B7A5E)
        self.assertEqual(patch.accent_shift(0xFF328ACF, 0xFF5B7A5E, 0xFFFF0000, False), 0xFFFF0000)
        self.assertEqual(patch.accent_shift(0xFF328ACF, 0xFF5B7A5E, 0xFF3030D0, False), 0xFF3030D0)
        for dark in (False, True):
            shifted = patch.accent_shift(0xff3685fa, 0xff9DBB9F, 0x80229AF0, dark)
            self.assertEqual(shifted >> 24, 0x80)
            self.assertFalse(patch.telegram_blue(shifted))
        self.assertTrue(patch.telegram_blue(0xFF229AF0))
        self.assertFalse(patch.telegram_blue(0xFF5B7A5E))

    def test_theme_defaults(self):
        names, defaults = patch.theme_defaults(COLORS_JAVA)
        self.assertEqual(names["key_a"], "a")
        self.assertEqual(defaults["key_a"], 0xFF229AF0)
        self.assertEqual(defaults["key_g"], 0x5AFFFFFF)
        with self.assertRaises(patch.PatchError):
            patch.theme_defaults(COLORS_JAVA + "        defaultColors[key_x] = OTHER_COLOR;\n")

    def test_theme_file_values(self):
        # As Theme.getThemeFileValues reads a theme file: not the wallpaper
        # link, nothing from the embedded wallpaper on, and not a last line a
        # newline does not end.
        text = "a=-1\nb=#80FF0000\nWLS=link\nc=5\nWPS\nd=1\nWPE\n"
        self.assertEqual(patch.theme_file_values(text), {"a": 0xFFFFFFFF, "b": 0x80FF0000, "c": 5})
        self.assertEqual(patch.theme_file_values("a=1\nb=2"), {"a": 1})

    def test_blue_left(self):
        # A Telegram blue the engine moves (a), one that falls back to a key of
        # the file (e), excluded keys (d, h), and blues the engine does not
        # reach, beyond 30 degrees from the base (c in the day themes, i in the
        # night ones), which the check names.
        self.assertEqual(patch.default_theme_blues(theme_java(), COLORS_JAVA, self.FILES),
                         {asset: ["i"] if dark else ["c"] for asset, _, dark in patch.DEFAULT_THEMES.values()})
        files = {k: v + f"c=#5B7A5E\ni={patch.argb('#5B7A5E')}\n" for k, v in self.FILES.items()}
        self.assertEqual(patch.default_theme_blues(theme_java(), COLORS_JAVA, files), dict.fromkeys(files, []))
        # A blue the theme file sets beyond the reach of the engine, in any of
        # the themes.
        for asset, _, dark in patch.DEFAULT_THEMES.values():
            with self.subTest(asset=asset):
                blue = dict(files, **{asset: files[asset] + ("b=#30C8D0\n" if dark else "b=#3030D0\n")})
                self.assertEqual(patch.default_theme_blues(theme_java(), COLORS_JAVA, blue)[asset], ["b"])
        # Not on a last line without a newline, which the app never reads.
        tail = dict(files, **{"day.attheme": files["day.attheme"] + "b=#3030D0"})
        self.assertEqual(patch.default_theme_blues(theme_java(), COLORS_JAVA, tail)["day.attheme"], [])
        # An accent shown before the user picks a colour that does not tint
        # leaves Telegram's blue: both of "Day" count.
        for theme, accents in FIXTURE_ACCENTS.items():
            for accent_id in [i for i, _, _ in accents if (theme, i) != ("Blue", "0")]:
                with self.subTest(theme=theme, accent=accent_id):
                    base = FIXTURE_BASES.get(theme, "0xFF328ACF")
                    out = patch.default_theme_blues(theme_java({(theme, accent_id): (base, "0x00000000")}),
                                                    COLORS_JAVA, files)
                    self.assertEqual(out[patch.DEFAULT_THEMES[theme][0]], ["a"])
        # Colours for my messages, which the check does not model, stop it.
        with self.assertRaisesRegex(patch.PatchError, "my messages"):
            patch.default_theme_blues(theme_java({("Day", "9"): ("0xFF5B7A5E", "0xFF6580DC")}), COLORS_JAVA, files)
        # A key the engine skips (h) is checked when the tables recolour it.
        with unittest.mock.patch.object(patch, "ALSO_CHECKED", ("h",)):
            self.assertEqual(patch.default_theme_blues(theme_java(), COLORS_JAVA, files), dict.fromkeys(files, ["h"]))
            sage = {k: v + f"h={patch.argb('#7FA082')}\n" for k, v in files.items()}
            self.assertEqual(patch.default_theme_blues(theme_java(), COLORS_JAVA, sage), dict.fromkeys(files, []))

    def test_verified_badge(self):
        # The fixture's badge: the rosette a, the accent f; the check g, the
        # text on the accent i. The accent engine moves the blue rosette near
        # the accent but not onto it, and the check stays as it is.
        badge = (("a", "f"), ("g", "i"))
        with unittest.mock.patch.object(patch, "VERIFIED_BADGE", badge):
            self.assertEqual(patch.default_theme_badges(theme_java(), COLORS_JAVA, self.FILES),
                             dict.fromkeys(self.FILES, ["a", "g"]))
            # The theme files give both parts the accent and the text on it.
            files = {asset: text + f"a={patch.argb('#9DBB9F' if dark else '#5B7A5E')}\n"
                     f"g={patch.argb('#131513' if dark else '#FFFFFF')}\n"
                     f"i={patch.argb('#131513' if dark else '#FFFFFF')}\n"
                     for (asset, _, dark), text in zip(patch.DEFAULT_THEMES.values(), self.FILES.values())}
            self.assertEqual(patch.default_theme_badges(theme_java(), COLORS_JAVA, files), dict.fromkeys(files, []))
            # A check left white on the light sage of a dark theme.
            night = dict(files, **{"night.attheme": files["night.attheme"] + "g=-1\n"})
            self.assertEqual(patch.default_theme_badges(theme_java(), COLORS_JAVA, night)["night.attheme"], ["g"])
        # A key upstream renamed stops the check instead of passing it.
        with unittest.mock.patch.object(patch, "VERIFIED_BADGE", (("x", "f"),)):
            with self.assertRaisesRegex(patch.PatchError, "no colour key x"):
                patch.default_theme_badges(theme_java(), COLORS_JAVA, self.FILES)

    def test_verified_badge_tables(self):
        # Each theme table gives the badge the accent and the text on it of
        # the same table, and every part of the badge is in every table.
        for name, table in patch.THEME_FILES.items():
            colours = {k: c for k, _, c in table}
            for key, like in patch.VERIFIED_BADGE:
                with self.subTest(theme=name, key=key):
                    self.assertEqual(colours[key], colours[like])

    def test_default_accent_shortcuts(self):
        # Upstream's Theme.getColor answers Telegram's colours for the home
        # accent of the day theme, whatever the theme file says.
        upstream = ("            } else {\n"
                    "                useDefault = currentTheme.isDefaultMainAccent();\n"
                    "            }\n")
        for extra in (upstream, *patch.DEFAULT_ACCENT_SHORTCUTS):
            with self.subTest(extra=extra), self.assertRaises(patch.PatchError):
                patch.default_theme_blues(theme_java(extra=extra), COLORS_JAVA, self.FILES)

    def test_forced_bubbles(self):
        # Upstream forces blue to purple bubbles on every accent of "Night";
        # the patch leaves them to the accents other than its home one.
        def forced(condition):
            return ("                //override default themes\n"
                    f"                if ({condition}) {{\n"
                    "                    themeAccent.myMessagesAccentColor = 0xff258DE5;\n"
                    '                    if (name.equals("Night")) {\n'
                    "                        themeAccent.patternIntensity = -0.57f;\n"
                    "                    }\n"
                    "                }\n")
        patched = theme_java(extra=forced('name.equals("Night") && !isHome(themeAccent)'))
        self.assertEqual(patch.default_theme_blues(patched, COLORS_JAVA, self.FILES)["night.attheme"], ["i"])
        for condition in ('isHome(themeAccent) && name.equals("Dark Blue") || name.equals("Night")',
                          'name.equals("Night")'):
            with self.subTest(condition=condition), self.assertRaises(patch.PatchError):
                patch.default_theme_blues(theme_java(extra=forced(condition)), COLORS_JAVA, self.FILES)

    def test_colour_literals_left(self):
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            (root / "TMessagesProj").mkdir()
            for rel, old, new, _ in patch.BRAND_COLOURS:
                (root / rel).parent.mkdir(parents=True, exist_ok=True)
                (root / rel).write_text(new)
            rel, old, _, _ = patch.BRAND_COLOURS[-1]
            (root / rel).write_text(old)
            with self.assertRaisesRegex(patch.PatchError, "is still there"):
                patch.verify_theme(patch.Tree(root))

    def test_story_ring_tables(self):
        # Every default theme gives the ring of unseen stories the sage of its
        # kind, and the check reads the ring although the accent engine skips it.
        ring = ("stories_circle1", "stories_circle2", "stories_circle_dialog1", "stories_circle_dialog2")
        self.assertLessEqual(set(ring), set(patch.ALSO_CHECKED))
        for asset, _, dark in patch.DEFAULT_THEMES.values():
            rows = {key: new for key, _, new in patch.THEME_FILES[asset]}
            with self.subTest(theme=asset):
                self.assertEqual([rows.get(k) for k in ring],
                                 ["#9DBB9F", "#B2CEB4"] * 2 if dark else ["#5B7A5E", "#7FA082"] * 2)

    @staticmethod
    def brand_theme_tree(root):
        rels = ({f"{patch.JAVA}/ui/ActionBar/Theme.java", patch.THEME_COLORS}
                | {f"{patch.MAIN}/assets/{asset}" for asset, _, _ in patch.DEFAULT_THEMES.values()}
                | {rel for rel, _, _, _ in patch.BRAND_COLOURS})
        for rel in rels:
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(UPSTREAM / rel, root / rel)
        return patch.Tree(root)

    @unittest.skipUnless((ROOT / "upstream" / "TMessagesProj").is_dir(), "no ./upstream (ci/fetch-upstream.sh)")
    def test_real_upstream(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.brand_theme_tree(pathlib.Path(d))
            patch.brand_theme(tree)
            patch.verify_theme(tree)
            # DAMAGE: each colour literal taken back.
            for rel, old, new, _ in patch.BRAND_COLOURS:
                with self.subTest(file=rel, literal=old[:40]):
                    text = tree.read(rel)
                    tree.write(rel, text.replace(new, old, 1))
                    with self.assertRaisesRegex(patch.PatchError, "is still there"):
                        patch.verify_theme(tree)
                    tree.write(rel, text)
        # Without the ring in the tables, Telegram's blue is left in it in every theme.
        tables = {asset: tuple(row for row in table if not row[0].startswith("stories_circle"))
                  for asset, table in patch.THEME_FILES.items()}
        with tempfile.TemporaryDirectory() as d, unittest.mock.patch.object(patch, "THEME_FILES", tables):
            tree = self.brand_theme_tree(pathlib.Path(d))
            patch.brand_theme(tree)
            with self.assertRaisesRegex(patch.PatchError, "stories_circle"):
                patch.verify_theme(tree)


class GoogleServicesTest(unittest.TestCase):
    def test_placeholder_is_well_formed(self):
        cfg = patch.placeholder_google_services(["chat.pluma.app", "chat.pluma.app.beta"])
        for client in cfg["client"]:
            # The formats the Firebase SDK checks before it starts.
            self.assertRegex(client["api_key"][0]["current_key"], r"\AA[\w-]{38}\Z")
            self.assertRegex(client["client_info"]["mobilesdk_app_id"], r"\A1:\d+:android:[0-9a-f]+\Z")
        self.assertEqual([c["client_info"]["android_client_info"]["package_name"] for c in cfg["client"]],
                         ["chat.pluma.app", "chat.pluma.app.beta"])


class RoundVideoTest(unittest.TestCase):
    """The chat on top takes a round video's texture only for its own message."""

    def tree(self, root, old=None):
        files = {}
        for i, (rel, upstream, _) in enumerate(patch.ROUND_VIDEO_EDITS):
            files.setdefault(rel, []).append(old if old and i == 0 else upstream)
        for rel, parts in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text("class X {\n" + "        x();\n".join(parts) + "        x();\n}\n", encoding="utf-8")
        return patch.Tree(root)

    def test_patch_and_check(self):
        rel = patch.ROUND_VIDEO_EDITS[0][0]
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaisesRegex(patch.PatchError, "is not there"):
                patch.verify_round_video(tree)
            patch.round_video(tree)
            patch.verify_round_video(tree)
            text = tree.read(rel)
            self.assertIn("&& (messageObject.getDialogId() == dialog_id || mergeDialogId != 0 "
                          "&& messageObject.getDialogId() == mergeDialogId)) {\n", text)
            # No limit of a minute, in the recorder nor in the chat's timer; the
            # contour shows the voice, not the time.
            self.assertIn("DEFAULT_MAXIMUM_DURATION_MS = 6_000_000L;", tree.read(patch.ROUND_VIDEO_SESSION))
            self.assertNotIn("59_000)", tree.read(patch.CHAT_ENTER_VIEW))
            self.assertNotIn(">= 59500", tree.read(patch.CHAT_ENTER_VIEW))
            view = tree.read(patch.INSTANT_CAMERA_VIEW)
            self.assertEqual((view.count("setRecording("), view.count("setProgress(")), (4, 0))
            self.assertNotIn("ringInset", tree.read(patch.ROUND_VIDEO_PROGRESS))
            # A second run finds no upstream text.
            with self.assertRaises(patch.PatchError):
                patch.round_video(tree)

    def test_upstream_changed(self):
        _, upstream, _ = patch.ROUND_VIDEO_EDITS[0]
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d), upstream.replace("fragmentView != null", "fragmentView  != null"))
            with self.assertRaisesRegex(patch.PatchError, "0 occurrences"):
                patch.round_video(tree)


class UploadStallTest(unittest.TestCase):
    """The parts of a connection that stalled go on another one."""

    def test_patch_and_check(self):
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            (root / patch.FILE_UPLOAD).parent.mkdir(parents=True)
            (root / patch.FILE_UPLOAD).write_text(
                "class X {\n" + "        x();\n".join(old for _, old, _ in patch.UPLOAD_STALL_EDITS) + "}\n", encoding="utf-8")
            (root / "TMessagesProj").mkdir(exist_ok=True)
            tree = patch.Tree(root)
            with self.assertRaisesRegex(patch.PatchError, "still waits"):
                patch.verify_upload_stall(tree)
            patch.upload_stall(tree)
            patch.verify_upload_stall(tree)
            text = tree.read(patch.FILE_UPLOAD)
            # A late answer of a part that moved is dropped before it is counted.
            self.assertLess(text.index("if (sentParts.get(requestNumFinal) != sent) {"),
                            text.index("answersCount++;"))
            self.assertIn("!isEncrypted && !slowNetwork", text)


class PremiumForEveryoneTest(unittest.TestCase):
    # The upstream files, made of the texts the edits expect.
    def tree(self, root, edits=patch.PREMIUM_FOR_EVERYONE_EDITS):
        (root / "TMessagesProj").mkdir(exist_ok=True)
        files = {}
        for edit in edits:
            rel, old = edit[0], edit[1]
            count = edit[3] if len(edit) > 3 else 1
            files[rel] = files.get(rel, "") + (old + "x\n") * count
        files[patch.TRANSCRIBE_CELL] = files.get(patch.TRANSCRIBE_CELL, "") + TranscribeButtonTest.UPSTREAM
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        return patch.Tree(root)

    def test_applies(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaisesRegex(patch.PatchError, "the edit of task 071 is not there"):
                patch.verify_premium_for_everyone(tree)
            patch.premium_for_everyone(tree)
            patch.verify_premium_for_everyone(tree)
            # The transcribe button keeps upstream's condition.
            self.assertIn(TranscribeButtonTest.UPSTREAM, tree.read(patch.TRANSCRIBE_CELL))
            # A second run is refused: nothing is left to edit.
            with self.assertRaises(patch.PatchError):
                patch.premium_for_everyone(tree)

    def test_upstream_changed(self):
        for i, edit in enumerate(patch.PREMIUM_FOR_EVERYONE_EDITS):
            changed = edit[1][:-2] + "~" + edit[1][-1]
            edits = [e if j != i else (edit[0], changed) + tuple(edit[2:]) for j, e in enumerate(patch.PREMIUM_FOR_EVERYONE_EDITS)]
            with self.subTest(edit=i), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), edits)
                with self.assertRaisesRegex(patch.PatchError, "occurrences"):
                    patch.premium_for_everyone(tree)

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.premium_for_everyone(tree)
            for edit in patch.PREMIUM_FOR_EVERYONE_EDITS:
                rel, old, new = edit[0], edit[1], edit[2]
                patched = tree.read(rel)
                tree.write(rel, patched.replace(new, old))
                with self.subTest(file=rel), self.assertRaisesRegex(patch.PatchError, "the edit of task 071 is not there"):
                    patch.verify_premium_for_everyone(tree)
                tree.write(rel, patched)
            patch.verify_premium_for_everyone(tree)


class TranscribeButtonTest(unittest.TestCase):
    # ChatMessageCell.updateWaveform as upstream writes it, shortened between
    # the parts the check reads.
    UPSTREAM = (patch.TRANSCRIBE_START
                + "            !currentMessageObject.isQuickReply() &&\n            (\n"
                + patch.TRANSCRIBE_PREMIUM
                + "                TranscribeButton.isFreeTranscribeInChat(currentMessageObject)\n            ) && (\n"
                + "                currentMessageObject.isVoice() && useSeekBarWaveform ||\n"
                + "                currentMessageObject.isRoundVideo()\n            ) &&\n"
                + patch.TRANSCRIBE_VIEW_ONCE)

    def tree(self, root, text):
        (root / patch.TRANSCRIBE_CELL).parent.mkdir(parents=True)
        (root / patch.TRANSCRIBE_CELL).write_text("class X {\n" + text + "}\n", encoding="utf-8")
        return patch.Tree(root)

    def test_no_edit_hides_it(self):
        # Task 071 hid the button; the server now transcribes for everyone.
        for edits in (patch.PREMIUM_FOR_EVERYONE_EDITS, patch.NOT_SERVED_EDITS):
            for rel, old, new, *_ in edits:
                self.assertNotIn("useTranscribeButton", old + new)

    def test_upstream(self):
        with tempfile.TemporaryDirectory() as d:
            patch.verify_transcribe_button(self.tree(pathlib.Path(d), self.UPSTREAM))

    def test_hidden(self):
        hidden = self.UPSTREAM.replace("            currentMessageObject != null &&\n",
                                       "            false && currentMessageObject != null &&\n", 1)
        with tempfile.TemporaryDirectory() as d:
            with self.assertRaisesRegex(patch.PatchError, "condition is not upstream's"):
                patch.verify_transcribe_button(self.tree(pathlib.Path(d), hidden))

    def test_premium_gone(self):
        with tempfile.TemporaryDirectory() as d:
            text = self.UPSTREAM.replace(patch.TRANSCRIBE_PREMIUM, "")
            with self.assertRaisesRegex(patch.PatchError, "not upstream's for Premium"):
                patch.verify_transcribe_button(self.tree(pathlib.Path(d), text))

    def test_view_once_gone(self):
        # Without the check the button would show on a view-once message,
        # which the server refuses to transcribe.
        with tempfile.TemporaryDirectory() as d:
            text = self.UPSTREAM.replace(patch.TRANSCRIBE_VIEW_ONCE,
                                         "            currentMessageObject.messageOwner.media != null\n        );\n")
            with self.assertRaisesRegex(patch.PatchError, "condition is not upstream's"):
                patch.verify_transcribe_button(self.tree(pathlib.Path(d), text))
        # Nor does the same text closing a later statement stand for it.
        with tempfile.TemporaryDirectory() as d:
            text = self.UPSTREAM.replace(patch.TRANSCRIBE_VIEW_ONCE,
                                         "            currentMessageObject.messageOwner.media != null\n        );\n"
                                         "        boolean once = (\n" + patch.TRANSCRIBE_VIEW_ONCE)
            with self.assertRaisesRegex(patch.PatchError, "condition is not upstream's"):
                patch.verify_transcribe_button(self.tree(pathlib.Path(d), text))


class NotServedTest(unittest.TestCase):
    # The upstream files, made of the texts the edits expect.
    def tree(self, root, edits=patch.NOT_SERVED_EDITS):
        files = {}
        for rel, old, _ in edits:
            files[rel] = files.get(rel, "") + old + "x\n"
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        return patch.Tree(root)

    def test_applies(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaisesRegex(patch.PatchError, "is open again"):
                patch.verify_not_served(tree)
            patch.not_served(tree)
            patch.verify_not_served(tree)
            with self.assertRaises(patch.PatchError):
                patch.not_served(tree)

    def test_upstream_changed(self):
        # A row added inside a block stops the patch: the block is exact.
        for i, (rel, old, new) in enumerate(patch.NOT_SERVED_EDITS):
            changed = old[:len(old) // 2] + "        added();\n" + old[len(old) // 2:]
            edits = [e if j != i else (rel, changed, new) for j, e in enumerate(patch.NOT_SERVED_EDITS)]
            with self.subTest(edit=i), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), edits)
                with self.assertRaisesRegex(patch.PatchError, "occurrences"):
                    patch.not_served(tree)

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.not_served(tree)
            for rel, old, new in patch.NOT_SERVED_EDITS:
                patched = tree.read(rel)
                tree.write(rel, patched.replace(new, old))
                with self.subTest(file=rel), self.assertRaisesRegex(patch.PatchError, "is open again"):
                    patch.verify_not_served(tree)
                tree.write(rel, patched)
            patch.verify_not_served(tree)


class LoginScreensTest(unittest.TestCase):
    # LoginActivity made of the texts the edits expect, the end of the view
    # class, the manifest and every strings.xml.
    def tree(self, root, missing=patch.LOGIN_MISSING_HEAD + "        mail(\"sms@telegram.org\");\n"):
        java = "".join(old for old, _ in patch.LOGIN_EDITS)
        java += patch.LOGIN_VIEW + "{\n" + "".join(old for old, _ in patch.LOGIN_VIEW_EDITS)
        java += missing + patch.LOGIN_MISSING_TAIL + "\n    public class LoginActivityRecoverView {\n"
        files = {patch.LOGIN: java, f"{patch.MAIN}/AndroidManifest.xml": "    <queries>\n    </queries>\n"}
        for folder in patch.STRING_RENAMES:
            files[f"{patch.RES}/{folder}/strings.xml"] = "<resources>\n</resources>\n"
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        return patch.Tree(root)

    def test_applies(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaises(patch.PatchError):
                patch.verify_login_screens(tree)
            patch.login_screens(tree)
            patch.verify_login_screens(tree)
            text = tree.read(patch.LOGIN)
            self.assertNotIn("sms@telegram.org", text)
            self.assertIn('"tg://settings/phone_privacy"', text)
            ru = tree.read(f"{patch.RES}/values-ru/strings.xml")
            self.assertIn("Кто может найти меня по номеру? → Все", ru)
            with self.assertRaises(patch.PatchError):
                patch.login_screens(tree)

    def test_every_language_has_every_text(self):
        for key, texts in patch.LOGIN_STRINGS.items():
            with self.subTest(key=key):
                self.assertEqual(set(texts), set(patch.STRING_RENAMES))
        for folder in patch.STRING_RENAMES:
            with self.subTest(folder=folder):
                self.assertIn("%1$s", patch.LOGIN_STRINGS["PlumaLoginFallbackText"][folder])
                self.assertIn("%1$d:%2$02d", patch.LOGIN_STRINGS["PlumaLoginSendAgainIn"][folder])

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.login_screens(tree)
            text = tree.read(patch.LOGIN)
            for old, new in patch.LOGIN_EDITS + patch.LOGIN_VIEW_EDITS:
                tree.write(patch.LOGIN, text.replace(new, old))
                with self.subTest(edit=new[:60]), self.assertRaises(patch.PatchError):
                    patch.verify_login_screens(tree)
            tree.write(patch.LOGIN, text.replace(patch.LOGIN_MISSING_BODY, "mail(\"sms@telegram.org\");\n"))
            with self.assertRaisesRegex(patch.PatchError, "Telegram's support"):
                patch.verify_login_screens(tree)
            tree.write(patch.LOGIN, text)
            ru = f"{patch.RES}/values-ru/strings.xml"
            xml = tree.read(ru)
            tree.write(ru, xml.replace("→ Все", "→ Мои контакты"))
            with self.assertRaisesRegex(patch.PatchError, "not the text of task 076"):
                patch.verify_login_screens(tree)
            tree.write(ru, xml)
            patch.verify_login_screens(tree)

    def test_upstream_string_stops(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            rel = f"{patch.RES}/values/strings.xml"
            tree.write(rel, '<resources>\n    <string name="PlumaLoginSendAgain">x</string>\n</resources>\n')
            with self.assertRaisesRegex(patch.PatchError, "upstream has a string"):
                patch.login_screens(tree)

    def test_support_branch_changed(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d), missing=patch.LOGIN_MISSING_HEAD + "        report();\n")
            with self.assertRaisesRegex(patch.PatchError, "no longer writes"):
                patch.login_screens(tree)


class NoAiEditorTest(unittest.TestCase):
    # The edited places, the ways into the editor and the lines that show the
    # caption buttons, as upstream has them.
    EXTRA = {
        patch.AI_ENTER_VIEW: "new AIEditorAlert(\nnew AIEditorAlert(\naiButton.setVisibility(View.VISIBLE);\n",
        patch.AI_ATTACH_ALERT: ("new AIEditorAlert(\nnew AIEditorAlert(\naiButton.setVisibility(View.VISIBLE);\n"
                                "topAiButton.setVisibility(View.VISIBLE);\n"),
        patch.AI_CAPTION_VIEWER: "new AIEditorAlert(\naiButton.setVisibility(View.VISIBLE);\n",
        patch.AI_RICH_EDITOR: "new AIEditorAlert(\nnew RichAIComposeSheet(\n",
        patch.AI_RICH_LAYOUT: "new AIEditorAlert(\nnew RichAIComposeSheet(\n",
    }

    def tree(self, root, edits=patch.AI_EDITOR_EDITS, extra=None):
        files = dict(extra if extra is not None else self.EXTRA)
        for rel, old, _ in edits:
            files[rel] = files.get(rel, "") + old + "x\n"
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        return patch.Tree(root)

    def test_applies(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaisesRegex(patch.PatchError, "offered again"):
                patch.verify_no_ai_editor(tree)
            patch.no_ai_editor(tree)
            patch.verify_no_ai_editor(tree)
            with self.assertRaises(patch.PatchError):
                patch.no_ai_editor(tree)

    def test_buttons_never_show(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.no_ai_editor(tree)
            for rel in (patch.AI_ENTER_VIEW, patch.AI_ATTACH_ALERT, patch.AI_CAPTION_VIEWER):
                self.assertIn("        final boolean show = false;", tree.read(rel))
            for rel in (patch.AI_RICH_EDITOR, patch.AI_RICH_TOOLBAR):
                text = tree.read(rel)
                self.assertIn(patch.AI_BOTTOM_BUTTON + "        aiButton.setVisibility(View.GONE);", text)
                self.assertIn(patch.AI_STYLE_GROUP + "        formattingLayout1.setVisibility(View.GONE);", text)
                self.assertIn("formattingLayout1 != null && formattingLayout1.getVisibility() != View.GONE", text)

    def test_upstream_changed(self):
        # A line added inside an anchor stops the patch: the anchor is exact.
        for i, (rel, old, new) in enumerate(patch.AI_EDITOR_EDITS):
            changed = old.replace("\n", "\n        added();\n", 1) if old.count("\n") > 1 else old.replace("(", "(added, ", 1)
            edits = [e if j != i else (rel, changed, new) for j, e in enumerate(patch.AI_EDITOR_EDITS)]
            with self.subTest(edit=i), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), edits)
                with self.assertRaisesRegex(patch.PatchError, "occurrences"):
                    patch.no_ai_editor(tree)

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.no_ai_editor(tree)
            for i, (rel, old, new) in enumerate(patch.AI_EDITOR_EDITS):
                patched = tree.read(rel)
                tree.write(rel, patched.replace(new, old))
                with self.subTest(edit=i), self.assertRaisesRegex(patch.PatchError, "offered again"):
                    patch.verify_no_ai_editor(tree)
                tree.write(rel, patched)
            patch.verify_no_ai_editor(tree)

    def test_new_way_in(self):
        # Another call of the editor or another place that shows a button is
        # read before the build goes on.
        cases = (
            (patch.AI_ENTER_VIEW, "new AIEditorAlert(\n", "ways into the AI editor"),
            (patch.AI_RICH_EDITOR, "new AIEditorAlert(\n", "ways into the AI editor"),
            (patch.AI_RICH_LAYOUT, "new AIEditorAlert(\n", "ways into the AI editor"),
            (patch.AI_RICH_LAYOUT, "new RichAIComposeSheet(\n", "ways into the AI editor"),
            (patch.AI_CAPTION_VIEWER, "aiButton.setVisibility(View.VISIBLE);\n", "outside showAiButton"),
            (patch.AI_ATTACH_ALERT, "topAiButton.setVisibility(View.VISIBLE);\n", "outside showAiButton"),
            (patch.AI_RICH_TOOLBAR, "aiButton.setVisibility(View.VISIBLE);\n", "shown again"),
            (patch.AI_RICH_TOOLBAR, "formattingLayout1.setVisibility(View.VISIBLE);\n", "shown again"),
            (patch.AI_RICH_EDITOR, "formattingLayout1.setVisibility(View.VISIBLE);\n", "shown again"),
            (patch.AI_RICH_EDITOR, "addView(aiStyleButton\n", "shown again"),
        )
        for rel, added, message in cases:
            with self.subTest(file=rel, added=added), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d))
                patch.no_ai_editor(tree)
                tree.write(rel, tree.read(rel) + added)
                with self.assertRaisesRegex(patch.PatchError, message):
                    patch.verify_no_ai_editor(tree)


class ServiceAccountTest(unittest.TestCase):
    # The four places that write the key, formatUserStatus and every
    # strings.xml, as upstream has them: the key in English only.
    def tree(self, root):
        files = {f"{patch.JAVA}/{rel}": "getString(R.string.SupportStatus);\n" for rel in patch.SERVICE_ACCOUNT_USES}
        files[patch.SERVICE_ACCOUNT_LOCALE] = patch.SERVICE_ACCOUNT_FORMAT[0] + "    }\n"
        for folder in patch.STRING_RENAMES:
            line = patch.SERVICE_ACCOUNT_UPSTREAM if folder == "values" else ""
            files[f"{patch.RES}/{folder}/strings.xml"] = f"<resources>\n{line}</resources>\n"
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        return patch.Tree(root)

    def test_applies(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaisesRegex(patch.PatchError, "not the service account's text"):
                patch.verify_service_account(tree)
            patch.service_account(tree)
            patch.verify_service_account(tree)
            self.assertEqual(tree.read(f"{patch.RES}/values/strings.xml"),
                             '<resources>\n    <string name="SupportStatus">service account</string>\n</resources>\n')
            self.assertEqual(tree.read(f"{patch.RES}/values-ru/strings.xml"),
                             '<resources>\n    <string name="SupportStatus">сервисный аккаунт</string>\n</resources>\n')
            self.assertIn("        if (user != null && user.support) {", tree.read(patch.SERVICE_ACCOUNT_LOCALE))
            with self.assertRaises(patch.PatchError):
                patch.service_account(tree)

    def test_every_bundled_language(self):
        self.assertEqual(set(patch.SERVICE_ACCOUNT_STATUS), set(patch.STRING_RENAMES))
        for folder, text in patch.SERVICE_ACCOUNT_STATUS.items():
            with self.subTest(folder=folder):
                # Plain text: nothing strings.xml would need escaped.
                self.assertRegex(text, r"^[^\s<>&'\"\\@?%]+( [^\s<>&'\"\\@?%]+)*$")
                # A status is lower case, as "online" is; a German noun keeps its capital.
                self.assertEqual(text, text.lower() if folder != "values-de" else "Dienstkonto")
                self.assertNotIn(text, ("support", "Service notifications"))

    def test_new_place_stops(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            added = f"{patch.JAVA}/ui/Cells/UserCell.java"
            tree.write(added, "getString(R.string.SupportStatus);\n")
            with self.assertRaisesRegex(patch.PatchError, "upstream changed it"):
                patch.service_account(tree)
            (tree.root / added).unlink()
            patch.service_account(tree)
            tree.write(added, "getString(R.string.SupportStatus);\n")
            with self.assertRaisesRegex(patch.PatchError, "is not read"):
                patch.verify_service_account(tree)

    def test_upstream_changed(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            rel = f"{patch.RES}/values/strings.xml"
            tree.write(rel, '<resources>\n    <string name="SupportStatus">volunteer</string>\n</resources>\n')
            with self.assertRaisesRegex(patch.PatchError, "occurrences"):
                patch.service_account(tree)
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            rel = f"{patch.RES}/values-ru/strings.xml"
            tree.write(rel, '<resources>\n    <string name="SupportStatus">поддержка</string>\n</resources>\n')
            with self.assertRaisesRegex(patch.PatchError, "upstream has a string"):
                patch.service_account(tree)
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            (tree.root / patch.RES / "values-fr").mkdir()
            tree.write(f"{patch.RES}/values-fr/strings.xml", "<resources>\n</resources>\n")
            with self.assertRaisesRegex(patch.PatchError, "values-fr"):
                patch.service_account(tree)

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.service_account(tree)
            for folder, text in patch.SERVICE_ACCOUNT_STATUS.items():
                rel = f"{patch.RES}/{folder}/strings.xml"
                xml = tree.read(rel)
                for damaged in (xml.replace(text, "support"), xml.replace("    <string", "    <string name=\"SupportStatus\">support</string>\n    <string", 1)):
                    tree.write(rel, damaged)
                    with self.subTest(folder=folder), self.assertRaisesRegex(patch.PatchError, "not the service account's text"):
                        patch.verify_service_account(tree)
                tree.write(rel, xml)
            java = tree.read(patch.SERVICE_ACCOUNT_LOCALE)
            tree.write(patch.SERVICE_ACCOUNT_LOCALE, java.replace(patch.SERVICE_ACCOUNT_FORMAT[1], patch.SERVICE_ACCOUNT_FORMAT[0]))
            with self.assertRaisesRegex(patch.PatchError, "does not name the service account"):
                patch.verify_service_account(tree)
            tree.write(patch.SERVICE_ACCOUNT_LOCALE, java)
            patch.verify_service_account(tree)


# The checkout ci/fetch-upstream.sh makes, with its submodules; the CI's check
# job has none and skips the tests that need it.
UPSTREAM = ROOT / "upstream"


def upstream_env():
    return patch.load_env(ROOT / "upstream.env")


class GroupCallsE2ETest(unittest.TestCase):
    # The upstream files, made of the texts the edits expect, with the places
    # that name the RTMP sheet after the patch, the conference's join with its
    # key, the camera tabs upstream keeps, and every strings.xml.
    EXTRA = {
        patch.VOIP_SERVICE: "final TL_phone.joinGroupCall req = new TL_phone.joinGroupCall();\n"
                            "req.public_key = conference.getMyPublicKey();\n",
        patch.CREATE_RTMP_SHEET: "public class CreateRtmpStreamBottomSheet {\n}\n",
        patch.STORY_PRIVACY_SHEET: "final CreateRtmpStreamBottomSheet[] sheet = new CreateRtmpStreamBottomSheet[1];\n",
        patch.STORY_MODE_TABS: "photoLayout.setOnClickListener(v -> switchModeInternal(0));\n"
                               "videoLayout.setOnClickListener(v -> switchModeInternal(1));\n",
        patch.STORY_RECORDER: "public static final int MODE_LIVE = -1;\n"
                              "livePeerView.setShowing(mode == MODE_LIVE, true);\n"
                              "setActionBarButtonVisible(flashButton, mode != MODE_LIVE, animated);\n",
    }

    def tree(self, root, edits=patch.GROUP_CALLS_E2E_EDITS):
        files = dict(self.EXTRA)
        for rel, old, _ in edits:
            files[rel] = files.get(rel, "") + old + "\nx();\n"
        for folder in patch.E2E_FAILED_TEXT:
            files[f"{patch.RES}/{folder}/strings.xml"] = "<resources>\n</resources>\n"
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        (root / "TMessagesProj").mkdir(exist_ok=True)
        return patch.Tree(root)

    def test_applies(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaisesRegex(patch.PatchError, "is not there"):
                patch.verify_group_calls_e2e(tree)
            patch.group_calls_e2e(tree)
            patch.verify_group_calls_e2e(tree)
            voip = tree.read(patch.VOIP_SERVICE)
            # A chat call joins with the user's key on the chain's last block, and the interface's
            # conference is one without a chat.
            self.assertIn("return joinConference != null || conference != null && chat == null;", voip)
            self.assertIn("\t\t\treq.flags |= 8; // pluma: the key and the join block (ADR 0060)\n", voip)
            self.assertIn("\t\t\t\tconference = plumaChatConference();", voip)
            self.assertIn("}, conference != null, isConference() /* pluma */, groupCall != null", voip)
            # VoIPService indents with tabs, and so do the edits.
            for rel, _, new in patch.GROUP_CALLS_E2E_EDITS:
                if rel == patch.VOIP_SERVICE:
                    self.assertNotRegex(new, r"(?m)^ ")
            native = tree.read(patch.NATIVE_INSTANCE)
            self.assertIn("noiseSupression, e2e, isConference, audioDeviceMode, referenceEngine, dred.weightsPath, ", native)
            jni = tree.read(patch.NATIVE_GROUP_JNI)
            self.assertIn("    if (e2e) { // pluma", jni)
            for folder, text in patch.E2E_FAILED_TEXT.items():
                self.assertIn(f'<string name="{patch.E2E_FAILED_KEY}">{text}</string>',
                              tree.read(f"{patch.RES}/{folder}/strings.xml"))

    def test_second_run(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.group_calls_e2e(tree)
            rels = {rel for rel, _, _ in patch.GROUP_CALLS_E2E_EDITS}
            patched = {rel: tree.read(rel) for rel in rels}
            with self.assertRaises(patch.PatchError):
                patch.group_calls_e2e(tree)
            # Several edits keep their anchor; a second run writes nothing.
            for rel, text in patched.items():
                self.assertEqual(tree.read(rel), text)

    def test_upstream_changed(self):
        for i, (rel, old, _) in enumerate(patch.GROUP_CALLS_E2E_EDITS):
            changed = old[:len(old) // 2] + "added();" + old[len(old) // 2:]
            edits = [(r, changed if j == i else o, n) for j, (r, o, n) in enumerate(patch.GROUP_CALLS_E2E_EDITS)]
            with self.subTest(edit=i, file=rel), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), edits)
                before = {r: tree.read(r) for r, _, _ in edits}
                with self.assertRaisesRegex(patch.PatchError, "0 occurrences"):
                    patch.group_calls_e2e(tree)
                for r, text in before.items():
                    self.assertEqual(tree.read(r), text)
        # An anchor upstream uses twice.
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d), patch.GROUP_CALLS_E2E_EDITS + patch.GROUP_CALLS_E2E_EDITS[2:3])
            with self.assertRaisesRegex(patch.PatchError, "2 occurrences"):
                patch.group_calls_e2e(tree)
        # A string of the key upstream already has.
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            rel = f"{patch.RES}/values-de/strings.xml"
            tree.write(rel, f'<resources>\n    <string name="{patch.E2E_FAILED_KEY}">x</string>\n</resources>\n')
            with self.assertRaisesRegex(patch.PatchError, "upstream has a string"):
                patch.group_calls_e2e(tree)

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.group_calls_e2e(tree)
            for rel, old, new in patch.GROUP_CALLS_E2E_EDITS:
                patched = tree.read(rel)
                for text in (patched.replace(new, old), patched.replace(new, ""), patched + new):
                    with self.subTest(file=rel, edit=new.strip().splitlines()[0][:80]):
                        self.assertNotEqual(text, patched)
                        tree.write(rel, text)
                        with self.assertRaisesRegex(patch.PatchError, "is not there"):
                            patch.verify_group_calls_e2e(tree)
                tree.write(rel, patched)
            patch.verify_group_calls_e2e(tree)
            # What upstream could bring back next to the edits.
            for rel, extra, error in (
                (patch.VOIP_SERVICE, 'newModeStreaming = object.optBoolean("stream");\n', "still there"),
                (patch.VOIP_SERVICE, 'isRtmpStream = intent.getBooleanExtra("isRtmpStream", false);\n', "still there"),
                (patch.VOIP_SERVICE, "startGroupCall(ssrc, json, true);\n", "still there"),
                (patch.VOIP_SERVICE, "final TL_phone.joinGroupCall req = new TL_phone.joinGroupCall();\n", "without the user's key"),
                (patch.VOIP_SERVICE, "x(R.string.PlumaCallEncryptionFailed);\n", "self-recovery"),
                (patch.JOIN_CALL_ALERT, "TL_phone.getGroupCallJoinAs req;\n", "join-as list"),
                (patch.GROUP_CALL_ACTIVITY, "recordItem.setVisibility(View.VISIBLE);\n", "record item is shown again"),
                (patch.GROUP_CALL_ACTIVITY, "recordItem.setVisibility(visible ? View.VISIBLE : View.GONE);\n", "record item is shown again"),
                (patch.JOIN_CALL_ALERT, "call.toggleRecord(null, 0);\n", "a way into recording is open"),
                (patch.GROUP_CALL_ACTIVITY, "CreateRtmpStreamBottomSheet.show(null, null, 0, false, null);\n", "a way into it is open"),
                (patch.STORY_PRIVACY_SHEET, 'items.add(ItemInner.asButton(5, "", ""));\n', "leads to RTMP"),
                (patch.STORY_MODE_TABS, "liveLayout.setOnClickListener(v -> switchModeInternal(-1));\n", "Live tab is back"),
                (patch.LINK_MANAGER, "mode = StoryRecorder.MODE_LIVE;\n", "a way into it is open"),
                (patch.STORY_RECORDER, "mode = MODE_LIVE;\n", "set to the live story mode"),
                (patch.STORY_RECORDER, "setMode(MODE_LIVE);\n", "set to the live story mode"),
            ):
                text = tree.read(rel)
                with self.subTest(extra=extra):
                    tree.write(rel, text + extra)
                    with self.assertRaisesRegex(patch.PatchError, error):
                        patch.verify_group_calls_e2e(tree)
                tree.write(rel, text)
            # A language without the text, or with another one.
            rel = f"{patch.RES}/values-uk/strings.xml"
            xml = tree.read(rel)
            for damaged in (xml.replace(patch._e2e_failed_line("values-uk"), ""),
                            xml.replace(patch.E2E_FAILED_TEXT["values-uk"], "x")):
                tree.write(rel, damaged)
                with self.assertRaisesRegex(patch.PatchError, "not the text of task 094"):
                    patch.verify_group_calls_e2e(tree)
            tree.write(rel, xml)
            patch.verify_group_calls_e2e(tree)

    # PlumaE2EStatus v1 as ADR 0060 §5 of the server repository writes it: every field
    # required, no other allowed.
    V1_FIELDS = {"colibriClass", "v", "seq", "height", "lastBlock", "offset0", "offset1", "error",
                 "sendEpochs", "decryptEpochs", "unknownEpochs", "encrypted", "encryptFailed", "senders"}
    V1_SENDER_FIELDS = {"user", "ok", "unknownEpoch", "tooOld", "duplicate", "failed", "lastOkMs"}

    @staticmethod
    def written(*rels):
        # VoIPService's edits are indented with tabs, the others with spaces.
        return "".join(new for rel, _, new in patch.GROUP_CALLS_E2E_EDITS if rel in rels).replace("\t", "    ")

    def test_report_fields(self):
        self.assertEqual(len(patch.E2E_STATUS_FIELDS), len(self.V1_FIELDS))
        self.assertEqual(set(patch.E2E_STATUS_FIELDS), self.V1_FIELDS)
        self.assertEqual(set(patch.E2E_STATUS_SENDER_FIELDS), self.V1_SENDER_FIELDS)
        # The fields the code writes are the ones of v1, none of them carries a key, a nonce, an
        # emoji or a frame, and nothing else is written into the report.
        native = self.written(patch.NATIVE_GROUP_JNI)
        written = set(re.findall(r'\\"(\w+)\\":', native))
        self.assertEqual(written, set(patch.E2E_STATUS_NATIVE_FIELDS) | self.V1_SENDER_FIELDS)
        java = self.written(patch.CONFERENCE_CALL, patch.VOIP_SERVICE)
        self.assertEqual(set(re.findall(r'status\.put\("(\w+)", ', java)),
                         set(patch.E2E_STATUS_JAVA_FIELDS) | {"encrypted", "encryptFailed", "senders"})
        self.assertNotIn("broadcasts", java)
        self.assertIn(f'\\"colibriClass\\":\\"{patch.E2E_STATUS_CLASS}\\",\\"v\\":1', native)
        for field in patch.E2E_STATUS_FIELDS + patch.E2E_STATUS_SENDER_FIELDS:
            with self.subTest(field=field):
                self.assertNotRegex(field.lower(), r"key|nonce|emoji|secret|frame|payload")

    def test_report_semantics(self):
        native = self.written(patch.NATIVE_GROUP_JNI)
        java = self.written(patch.CONFERENCE_CALL, patch.VOIP_SERVICE)
        # List limits and the 8-byte hash prefixes.
        for limit in ("kHashPrefix = 8;", "kMaxSendEpochs = 15;", "kMaxDecryptEpochs = 15;", "kMaxUnknownEpochs = 8;"):
            self.assertIn(limit, native)
        self.assertIn("PLUMA_E2E_STATUS_MAX_SENDERS = 100;", java)
        self.assertIn("PLUMA_E2E_STATUS_MAX_BYTES = 16 * 1024;", java)
        self.assertIn("PLUMA_E2E_STATUS_INTERVAL_MS = 5000;", java)
        # Deltas: every frame counter and the epochs of the interval start again at each take;
        # sendEpochs and the time of the last decrypted frame are kept.
        take = native[native.index("    std::string take() {"):]
        for reset in ("decryptEpochs.clear();", "unknownEpochs.clear();", "encrypted = 0;", "encryptFailed = 0;",
                      "sender.ok = sender.unknownEpoch = sender.tooOld = sender.duplicate = sender.failed = 0;"):
            self.assertIn(reset, take)
        self.assertNotIn("sendEpochs.clear()", take)
        self.assertNotIn("lastOkAt = ", take)
        # Senders without frames in the interval are left out; lastOkMs is -1 for never.
        self.assertIn("sender.ok + sender.unknownEpoch + sender.tooOld + sender.duplicate + sender.failed == 0", take)
        self.assertIn("sender.lastOkAt < 0 ? -1 : now - sender.lastOkAt", take)
        # seq from 1 at every join, the counters before it dropped; only over an open data
        # channel of the main connection, and a report not sent leaves its counters.
        start = java[java.index("    private void plumaStartE2EStatus() {"):java.index("    private void plumaSendE2EStatus() {")]
        self.assertIn("plumaE2EStatusSeq = 0;", start)
        self.assertIn("tgVoip[a].takeE2EStats();", start)
        send = java[java.index("    private void plumaSendE2EStatus() {"):java.index("    private void plumaCheckDecryption(")]
        self.assertLess(send.index("if (instance.isDataChannelOpen()) {"), send.index("instance.takeE2EStats()"))
        self.assertIn('status.put("seq", ++plumaE2EStatusSeq);', send)
        self.assertIn("final NativeInstance instance = tgVoip[CAPTURE_DEVICE_CAMERA];", send)
        # height from tde2e, -1 without a state; lastBlock "" then.
        put = java[java.index("    public void putE2EStatus("):]
        self.assertIn("height = call_get_height(call_id);", put)
        self.assertIn('height >= 0 && lastAppliedBlock != null ? blockHashPrefix(lastAppliedBlock) : ""', put)
        self.assertIn('status.put("offset0", last_offset[0]);', put)
        self.assertIn('status.put("offset1", last_offset[1]);', put)

    def test_self_recovery(self):
        java = self.written(patch.CONFERENCE_CALL, patch.VOIP_SERVICE)
        # At most 3 rejoins in a rolling 5 minutes, after 0, 2 and 5 s plus 0-1 s at random.
        for rule in ("PLUMA_E2E_REJOINS = 3;", "PLUMA_E2E_REJOIN_WINDOW_MS = 5 * 60 * 1000;",
                     "PLUMA_E2E_REJOIN_DELAYS_MS = {0, 2000, 5000};", "PLUMA_E2E_REJOIN_JITTER_MS = 1000;",
                     "PLUMA_E2E_REJOIN_DELAYS_MS[plumaE2ERejoins.size()] + Utilities.random.nextInt(PLUMA_E2E_REJOIN_JITTER_MS + 1)",
                     # rule 2: behind the server's chain for more than 12 s
                     "BEHIND_LIMIT_MS = 12_000;",
                     # rule 4: 15 s without a decrypted frame while the own chain is current
                     "PLUMA_E2E_UNDECRYPTED_LIMIT_MS = 15_000;", "conference.chainBehind()",
                     # rule 1: the sticky error, at every tick too
                     "conference.checkError();"):
            with self.subTest(rule=rule):
                self.assertIn(rule, java)
        # Rule 3: GROUPCALL_FORBIDDEN on any answer of the chain, reads and writes alike.
        conference = self.written(patch.CONFERENCE_CALL)
        process = conference[conference.index("    private boolean processUpdates("):]
        self.assertIn('"GROUPCALL_FORBIDDEN".equals(err.text)', process.split("\n        boolean hadBlocks = false;\n", 1)[1][:300])
        # A rejoin waits for its delay and no condition is checked meanwhile.
        failed = java[java.index("    public void plumaE2EFailed() {"):]
        self.assertIn("|| plumaRejoinPending", failed.split("{", 1)[1][:400])
        self.assertIn("AndroidUtilities.runOnUIThread(plumaRejoinRunnable, delay);", failed)
        self.assertIn("AndroidUtilities.cancelRunOnUIThread(plumaE2EStatusRunnable);", failed)
        self.assertNotIn("createGroupInstance", failed[:failed.index("    // pluma: the E2E status report")])
        # One failing sender alone does not rejoin: every sender of the interval must have none.
        check = java[java.index("    private void plumaCheckDecryption("):]
        self.assertIn('undecrypted &= sender.getLong("ok") == 0 && sender.getLong("unknownEpoch") + sender.getLong("failed") > 0;', check)
        self.assertIn("if (!undecrypted || conference.chainBehind()) {", check)

    def test_chain_retries(self):
        java = self.written(patch.VOIP_SERVICE)
        # ADR 0060 §5: 10 refusals in a row after which the last block did not change, at most
        # 100 attempts per join while it changes.
        self.assertIn("PLUMA_CHAIN_STALLED_RETRIES = 10;", java)
        self.assertIn("PLUMA_CHAIN_JOIN_ATTEMPTS = 100;", java)
        retry = java[java.index("    private boolean plumaChainRetry() {"):java.index("    private boolean plumaChainJoinBase() {")]
        self.assertIn("if (plumaChainRetries + 1 >= PLUMA_CHAIN_JOIN_ATTEMPTS) {", retry)
        self.assertLess(retry.index("return false;"), retry.index("plumaChainRetries++;"))
        # Moved: the block read is neither the one the refused join was made on nor the refused
        # join block itself (a read that brought nothing leaves that one); only a stall counts.
        base = java[java.index("    private boolean plumaChainJoinBase() {"):java.index("    private void plumaChainJoinReset() {")]
        self.assertIn("if (plumaChainRetries > 0) {", base)
        self.assertIn("!Arrays.equals(base, plumaChainJoinBase) && !Arrays.equals(base, plumaChainJoinBlock)", base)
        self.assertIn("plumaChainStalledRetries = moved ? 0 : plumaChainStalledRetries + 1;", base)
        self.assertIn("if (plumaChainStalledRetries >= PLUMA_CHAIN_STALLED_RETRIES) {", base)
        self.assertNotIn("PLUMA_CHAIN_JOIN_ATTEMPTS", base)
        reset = java[java.index("    private void plumaChainJoinReset() {"):]
        reset = reset[:reset.index("\n    }\n")]
        for field in ("plumaChainRetries = 0;", "plumaChainStalledRetries = 0;",
                      "plumaChainJoinBase = null;", "plumaChainJoinBlock = null;"):
            self.assertIn(field, reset)
        # Both joins check the chain on the block just read, before the join block is made on
        # it, and remember the block they send.
        for join in (java[java.index("    private void plumaJoinOnLastBlock("):java.index("    private static final int PLUMA_CHAIN_STALLED_RETRIES")],
                     java[java.index("            conference.requestLastBlock(() -> {\n                if (conference == null) {"):]):
            with self.subTest(join=join[:60]):
                self.assertLess(join.index("if (!plumaChainJoinBase()) {"), join.index("plumaChainJoinBlock = conference.generateAddSelfBlock();"))
        # Both refusals go through the cap; a join that went through or starts over counts anew.
        self.assertEqual(java.count("plumaChainRetry()) {"), 2)
        self.assertEqual(java.count('error.text.startsWith("CONF_WRITE_CHAIN_INVALID") && conference != null && plumaChainRetry()'), 1)
        self.assertEqual(java.count("plumaChainJoinReset();"), 4)
        self.assertNotIn("plumaChainRetries < ", java)

    def test_texts(self):
        self.assertEqual(set(patch.E2E_FAILED_TEXT), set(patch.STRING_RENAMES))
        for folder, text in patch.E2E_FAILED_TEXT.items():
            with self.subTest(folder=folder):
                self.assertNotIn("Telegram", text)
                self.assertNotRegex(text, r"(?<!\\)'")
                self.assertNotRegex(text, r"[<>&\"]")

    @unittest.skipUnless((UPSTREAM / "TMessagesProj").is_dir(), "no ./upstream (ci/fetch-upstream.sh)")
    def test_real_upstream(self):
        env = upstream_env()
        if (UPSTREAM / ".git").exists():
            head = subprocess.run(["git", "-C", str(UPSTREAM), "rev-parse", "HEAD"], capture_output=True, text=True, check=True)
            self.assertEqual(head.stdout.strip(), env["UPSTREAM_REF"], "./upstream is not the pinned commit")
            # tgcalls, which the patch edits, at the commit the release records.
            pinned = subprocess.run(["git", "-C", str(UPSTREAM), "ls-tree", "HEAD", "TMessagesProj/jni/tgcalls"],
                                    capture_output=True, text=True, check=True).stdout.split()[2]
            tgcalls = subprocess.run(["git", "-C", str(UPSTREAM / "TMessagesProj/jni/tgcalls"), "rev-parse", "HEAD"],
                                     capture_output=True, text=True, check=True)
            self.assertEqual(tgcalls.stdout.strip(), pinned, "TMessagesProj/jni/tgcalls is not the pinned commit")
        rels = sorted({rel for rel, _, _ in patch.GROUP_CALLS_E2E_EDITS}
                      | {str(p.relative_to(UPSTREAM)) for p in (UPSTREAM / patch.RES).glob("values*/strings.xml")})
        java = pathlib.Path(patch.JAVA)
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            # The whole Java tree: the patch checks every file of it for a way into RTMP.
            shutil.copytree(UPSTREAM / java, root / java)
            for rel in rels:
                (root / rel).parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(UPSTREAM / rel, root / rel)
            tree = patch.Tree(root)
            original = {rel: tree.read(rel) for rel in rels}
            others = {p: p.read_bytes() for p in sorted((root / java).rglob("*")) if p.is_file()
                      and str(p.relative_to(root)) not in original}
            with self.assertRaisesRegex(patch.PatchError, "is not there"):
                patch.verify_group_calls_e2e(tree)
            patch.group_calls_e2e(tree)
            patch.verify_group_calls_e2e(tree)
            patched = {rel: tree.read(rel) for rel in rels}
            # Nothing else changed: each file is upstream's once its edits are taken back, and no
            # other file of the Java tree was touched.
            for rel in rels:
                text = patched[rel]
                for r, old, new in patch.GROUP_CALLS_E2E_EDITS:
                    if r == rel:
                        self.assertEqual(text.count(new), 1, f"{rel}: {new[:60]!r}")
                        text = text.replace(new, old)
                if rel.endswith("strings.xml"):
                    folder = pathlib.Path(rel).parent.name
                    self.assertEqual(text.count(patch._e2e_failed_line(folder)), 1)
                    text = text.replace(patch._e2e_failed_line(folder), "")
                with self.subTest(file=rel):
                    self.assertEqual(text, original[rel])
            for p, data in others.items():
                self.assertEqual(p.read_bytes(), data, p)
            # DAMAGE: each edit taken back on the real tree fails the check.
            for rel, old, new in patch.GROUP_CALLS_E2E_EDITS:
                with self.subTest(damage=new.strip().splitlines()[0][:80]):
                    tree.write(rel, patched[rel].replace(new, old))
                    with self.assertRaises(patch.PatchError):
                        patch.verify_group_calls_e2e(tree)
                    tree.write(rel, patched[rel])
            patch.verify_group_calls_e2e(tree)
            # The real upstream keeps what the verification relies on: the conference's join, the
            # tabs of the camera, the handler of the RTMP row that no list adds, the live mode that
            # the camera only compares with.
            self.assertEqual(patched[patch.VOIP_SERVICE].count("new TL_phone.joinGroupCall()"), 2)
            # Both joins (a chat call's and a conference's) check whether the chain moved before
            # the join block is made, and nowhere else is one made.
            self.assertEqual(original[patch.VOIP_SERVICE].count("conference.generateAddSelfBlock();"), 1)
            self.assertEqual(patched[patch.VOIP_SERVICE].count("plumaChainJoinBlock = conference.generateAddSelfBlock();"), 2)
            self.assertEqual(patched[patch.VOIP_SERVICE].count("generateAddSelfBlock()"), 2)
            self.assertEqual(patched[patch.VOIP_SERVICE].count("if (!plumaChainJoinBase()) {"), 2)
            self.assertIn("mode == MODE_LIVE", (root / patch.STORY_RECORDER).read_text(encoding="utf-8"))
            self.assertIn("ItemInner.asButton(OPTION_EDIT_COVER,", patched[patch.STORY_PRIVACY_SHEET])
            # Upstream shows the record item to whoever manages the call; the patch never does, and
            # the item's handler is the only place that starts a recording.
            self.assertEqual(original[patch.GROUP_CALL_ACTIVITY].count("recordItem.setVisibility(View.VISIBLE);"), 2)
            self.assertNotIn("recordItem.setVisibility(View.VISIBLE);", patched[patch.GROUP_CALL_ACTIVITY])
            self.assertEqual(patched[patch.GROUP_CALL_ACTIVITY].count("call.toggleRecord("), 2)


class CdnHttpsTest(unittest.TestCase):
    """Large files from the server's HTTPS CDN (task 107 of the server repository)."""

    # The upstream files, made of the texts the edits expect and the places the new file uses.
    def tree(self, root, edits=patch.CDN_HTTPS_EDITS, uses=patch.CDN_HTTPS_USES):
        files = {}
        for rel, old, _ in edits:
            files[rel] = files.get(rel, "") + old + "x();\n"
        for rel, text in uses:
            files[rel] = files.get(rel, "") + text + "x();\n"
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        (root / "TMessagesProj").mkdir(exist_ok=True)
        return patch.Tree(root)

    def java(self, tree):
        return tree.read(patch.CDN_HTTPS_FILE)

    @staticmethod
    def damaged(text):
        """The text with a comment after its first letter: upstream changed that line."""
        i = len(text) - len(text.lstrip()) + 1
        return text[:i] + "/**/" + text[i:]

    def test_applies(self):
        for target in ("server", "dev"):
            c = config(target=target)
            with self.subTest(target=target), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d))
                with self.assertRaisesRegex(patch.PatchError, "is not there"):
                    patch.verify_cdn_https(tree, c)
                patch.cdn_https(tree, c)
                patch.verify_cdn_https(tree, c)
                text = tree.read(patch.FILE_LOAD)
                self.assertIn("req.cdn_supported = !cdnHttpsDisabled && PlumaCdnHttps.isAllowed();", text)
                self.assertNotIn("req.cdn_supported = true;", text)
                self.assertIn('objectValue->key = "pluma_cdn";\n', tree.read(patch.CONNECTIONS_CPP))
                self.assertIn("jsonNumber->value = 1;\n", tree.read(patch.CONNECTIONS_CPP))
                # A second run stops before it writes anything twice.
                with self.assertRaisesRegex(patch.PatchError, "already there"):
                    patch.cdn_https(tree, c)

    def test_dev_hosts(self):
        self.assertEqual(config().target, "server")
        self.assertEqual(config().dev_http_hosts, [])
        self.assertEqual(config(target="dev").dev_http_hosts, ["10.0.2.2", "203.0.113.7"])
        self.assertEqual(config(target="dev", server_ipv4="10.0.2.2").dev_http_hosts, ["10.0.2.2"])
        with self.assertRaises(patch.PatchError):
            config(target="staging")
        server = patch.cdn_https_java(config())
        dev = patch.cdn_https_java(config(target="dev"))
        self.assertIn(patch.CDN_HTTPS_DEV_HOSTS_LINE, server)
        self.assertNotIn(patch.CDN_HTTPS_DEV_HOSTS_LINE, dev)
        # The two builds differ in that line only.
        self.assertEqual([l for l in dev.splitlines() if l not in server.splitlines()],
                         ['    private static final String[] DEV_HTTP_HOSTS = {"10.0.2.2", "203.0.113.7"};'])

    def test_server_build_takes_no_http(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.cdn_https(tree, config(target="dev"))
            patch.verify_cdn_https(tree, config(target="dev"))
            # A development build's file in a server build fails the check.
            with self.assertRaisesRegex(patch.PatchError, "not the HTTPS CDN of a server build"):
                patch.verify_cdn_https(tree, config())
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            c = config()
            patch.cdn_https(tree, c)
            java = self.java(tree)
            for damaged in (java.replace(patch.CDN_HTTPS_DEV_HOSTS_LINE,
                                         '    private static final String[] DEV_HTTP_HOSTS = {"203.0.113.7"};\n'),
                            java.replace('address.startsWith("https://")', 'address.startsWith("http")'),
                            java + "\n"):
                self.assertNotEqual(damaged, java)
                tree.write(patch.CDN_HTTPS_FILE, damaged)
                with self.assertRaisesRegex(patch.PatchError, "not the HTTPS CDN of a server build"):
                    patch.verify_cdn_https(tree, c)
            (tree.root / patch.CDN_HTTPS_FILE).unlink()
            with self.assertRaisesRegex(patch.PatchError, "not the HTTPS CDN"):
                patch.verify_cdn_https(tree, c)

    def test_upstream_changed(self):
        # DAMAGE: each anchor of the edits (the flag, the redirect, the request of a part, the
        # fallback, the cancels, the params of initConnection) and each place the new file uses
        # (the proxy among them), changed in upstream, stops the patch with the file's name.
        for i, (rel, old, new) in enumerate(patch.CDN_HTTPS_EDITS):
            changed = self.damaged(old)
            edits = [e if j != i else (rel, changed, new) for j, e in enumerate(patch.CDN_HTTPS_EDITS)]
            with self.subTest(edit=new.strip().splitlines()[0][:60]), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), edits)
                with self.assertRaisesRegex(patch.PatchError, re.escape(rel) + ": 0 occurrences"):
                    patch.cdn_https(tree, config())
                self.assertFalse((tree.root / patch.CDN_HTTPS_FILE).exists())
        for i, (rel, text) in enumerate(patch.CDN_HTTPS_USES):
            uses = [u if j != i else (rel, self.damaged(text)) for j, u in enumerate(patch.CDN_HTTPS_USES)]
            with self.subTest(uses=text.strip()), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), uses=uses)
                with self.assertRaisesRegex(patch.PatchError, re.escape(rel) + ": 0 occurrences"):
                    patch.cdn_https(tree, config())
        # An anchor upstream has twice.
        rel, old, _ = patch.CDN_HTTPS_EDITS[3]
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            tree.write(rel, tree.read(rel) + old)
            with self.assertRaisesRegex(patch.PatchError, "2 occurrences"):
                patch.cdn_https(tree, config())

    def test_check(self):
        c = config()
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.cdn_https(tree, c)
            # DAMAGE: each edit taken back, or written twice, fails the check.
            for rel, old, new in patch.CDN_HTTPS_EDITS:
                patched = tree.read(rel)
                for damaged in (patched.replace(new, old), patched + new):
                    tree.write(rel, damaged)
                    with self.subTest(edit=new.strip().splitlines()[0][:60]), self.assertRaises(patch.PatchError):
                        patch.verify_cdn_https(tree, c)
                tree.write(rel, patched)
            patch.verify_cdn_https(tree, c)
            # Upstream's flag or its cancel of a part in tgnet, back anywhere in the file.
            patched = tree.read(patch.FILE_LOAD)
            for gone in patch.CDN_HTTPS_GONE:
                tree.write(patch.FILE_LOAD, patched + gone + "\n")
                with self.subTest(gone=gone), self.assertRaisesRegex(patch.PatchError, "still there"):
                    patch.verify_cdn_https(tree, c)
            tree.write(patch.FILE_LOAD, patched)
            cpp = tree.read(patch.CONNECTIONS_CPP)
            tree.write(patch.CONNECTIONS_CPP, cpp + 'objectValue->key = "pluma_cdn";\n')
            with self.assertRaisesRegex(patch.PatchError, "pluma_cdn"):
                patch.verify_cdn_https(tree, c)
            tree.write(patch.CONNECTIONS_CPP, cpp)
            patch.verify_cdn_https(tree, c)

    def test_contract(self):
        # The numbers and rules of the client contract (brief 107, "Контракт клиентов").
        java = patch.CDN_HTTPS_JAVA
        for line in (
            "private static final byte[] TOKEN_TAG = {'P', 'L', 'H', '1'};",
            "private static final int TOKEN_HEADER = 4 + 32 + 4;",
            "private static final int BLOCK = 128 * 1024;",
            "private static final int CACHED_BLOCKS = 8;",
            "private static final int CONNECT_TIMEOUT = 5000;",
            "private static final int READ_TIMEOUT = 10000;",
            "private static final int REQUEST_TIMEOUT = 30000;",
            "private static final int RETRY_DELAY_MIN = 300;",
            "private static final int RETRY_DELAY_SPREAD = 500;",
            "public static final int MAX_REFRESHES = 3;",
            "private static final int FAILURES_TO_PAUSE = 3;",
            "private static final long PAUSE = 10 * 60 * 1000L;",
            'connection.setRequestProperty("Range", "bytes=" + first + "-" + last);',
            'connection.setRequestProperty("Accept-Encoding", "identity");',
            'connection.setRequestProperty("User-Agent", "Pluma");',
            "connection.setUseCaches(false);",
            "connection.setInstanceFollowRedirects(false);",
            "if (code == 403 || code == 410) {",
            "if (code != 206) {",
            'range.trim().equals("bytes " + first + "-" + last + "/" + size)',
            "return !SharedConfig.isProxyEnabled();",
            'Cipher.getInstance("AES/CTR/NoPadding")',
            "MessageDigest.isEqual(sha256.digest(plain), hash.hash)",
            # A fault in a pool thread fails the parts instead of leaving them waiting.
            "} catch (RuntimeException e) {",
        ):
            with self.subTest(line=line):
                self.assertEqual(java.count(line), 1)
        # The counter of a block is upstream's: bytes 12-15 of the IV are offset / 16 (FileLoadOperation 1900-1906).
        self.assertIn("long n = offset / 16;\n                    counter[12] = (byte) (n >> 24);\n"
                      "                    counter[13] = (byte) (n >> 16);\n                    counter[14] = (byte) (n >> 8);\n"
                      "                    counter[15] = (byte) n;\n", java)
        # Logs carry the host, the status and the offset, never the URL, the token or a key.
        logs = re.findall(r"FileLog\.\w\((.*)\);", java)
        self.assertTrue(logs)
        for log in logs:
            with self.subTest(log=log):
                self.assertNotRegex(log, r"\b(url|address|fileToken|token|key|iv|hash|hashes)\b")
        # No HTTP cache and no other address than the URL's.
        self.assertEqual(java.count("openConnection("), 1)
        self.assertNotIn("setUseCaches(true)", java)
        self.assertNotIn("HttpResponseCache", java)

    @unittest.skipUnless((UPSTREAM / "TMessagesProj").is_dir(), "no ./upstream (ci/fetch-upstream.sh)")
    def test_real_upstream(self):
        rels = sorted({rel for rel, _, _ in patch.CDN_HTTPS_EDITS} | {rel for rel, _ in patch.CDN_HTTPS_USES})
        self.assertFalse((UPSTREAM / patch.CDN_HTTPS_FILE).exists())
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            (root / "TMessagesProj").mkdir()
            for rel in rels:
                (root / rel).parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(UPSTREAM / rel, root / rel)
            tree = patch.Tree(root)
            original = {rel: tree.read(rel) for rel in rels}
            for c in (config(), config(target="dev")):
                if (root / patch.CDN_HTTPS_FILE).exists():
                    (root / patch.CDN_HTTPS_FILE).unlink()
                for rel in rels:
                    tree.write(rel, original[rel])
                with self.assertRaisesRegex(patch.PatchError, "is not there"):
                    patch.verify_cdn_https(tree, c)
                patch.cdn_https(tree, c)
                patch.verify_cdn_https(tree, c)
            patched = {rel: tree.read(rel) for rel in rels}
            # Nothing else changed: each file is upstream's once its edits are taken back.
            for rel in rels:
                text = patched[rel]
                for r, old, new in patch.CDN_HTTPS_EDITS:
                    if r == rel:
                        self.assertEqual(text.count(new), 1, f"{rel}: {new[:60]!r}")
                        text = text.replace(new, old)
                with self.subTest(file=rel):
                    self.assertEqual(text, original[rel])
            # Upstream sets cdn_supported in one place and sends a part in one place.
            self.assertEqual(original[patch.FILE_LOAD].count("cdn_supported"), 1)
            self.assertEqual(original[patch.FILE_LOAD].count(".sendRequestSync("), 1)
            self.assertEqual(original[patch.CONNECTIONS_CPP].count("auto jsonNumber = new TL_jsonNumber();\n"
                                                                    "    jsonNumber->value = currentDeviceTimezone;\n"), 1)
            # DAMAGE on the real tree: each edit taken back fails the check.
            c = config(target="dev")
            for rel, old, new in patch.CDN_HTTPS_EDITS:
                with self.subTest(damage=new.strip().splitlines()[0][:60]):
                    tree.write(rel, patched[rel].replace(new, old))
                    with self.assertRaises(patch.PatchError):
                        patch.verify_cdn_https(tree, c)
                    tree.write(rel, patched[rel])
            patch.verify_cdn_https(tree, c)


class EdgesTest(unittest.TestCase):
    """The server's edges (task 109 of the server repository, A-128)."""

    URLS = "wss://e2x.gcorecdn.com/apiws,wss://ru.pluma.chat/apiws"

    # The upstream files, made of the texts the edits expect and the places the bridge uses.
    def tree(self, root, edits=patch.EDGE_EDITS, uses=patch.EDGE_USES):
        files = {}
        for rel, old, _ in edits:
            files[rel] = files.get(rel, "") + old + "x();\n"
        for rel, text in uses:
            files[rel] = files.get(rel, "") + text + "x();\n"
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        (root / "TMessagesProj").mkdir(exist_ok=True)
        return patch.Tree(root)

    def java(self, tree):
        return tree.read(patch.EDGE_FILE)

    @staticmethod
    def damaged(text):
        """The text with a comment after its first letter: upstream changed that line."""
        i = len(text) - len(text.lstrip()) + 1
        return text[:i] + "/**/" + text[i:]

    def test_config(self):
        self.assertEqual(config().edge_urls, [])
        self.assertEqual(config(edge_ws_urls=" ").edge_urls, [])
        self.assertEqual(config(edge_ws_urls=self.URLS).edge_urls,
                         ["wss://e2x.gcorecdn.com/apiws", "wss://ru.pluma.chat/apiws"])
        self.assertEqual(config(edge_ws_urls="wss://a.example.net:8443/apiws").edge_urls,
                         ["wss://a.example.net:8443/apiws"])
        four = ",".join(f"wss://e{i}.example.net/apiws" for i in range(4))
        self.assertEqual(len(config(edge_ws_urls=four).edge_urls), 4)
        for urls in (
            "https://e2x.gcorecdn.com/apiws",       # not wss://
            "ws://e2x.gcorecdn.com/apiws",
            "wss://203.0.113.7/apiws",               # an address, not a name
            "wss://[2001:db8::1]/apiws",
            "wss://localhost/apiws",
            "wss://E2X.gcorecdn.com/apiws",          # not lowercase
            "wss://e2x.gcorecdn.com",                # no path
            "wss://e2x.gcorecdn.com/apiws?x=1",
            "wss://user@e2x.gcorecdn.com/apiws",
            "wss://e2x.gcorecdn.com:0/apiws",
            "wss://e2x.gcorecdn.com:70000/apiws",
            "wss://-e.gcorecdn.com/apiws",
            "wss://web.telegram.org/apiws",          # Telegram's hosts
            "wss://t.me/apiws",
            "wss://pluma.telegram.org/apiws",
            "wss://a.example.net/apiws,,wss://b.example.net/apiws",
            "wss://a.example.net/apiws,wss://a.example.net/apiws",
            four + ",wss://e4.example.net/apiws",
        ):
            with self.subTest(urls=urls), self.assertRaisesRegex(patch.PatchError, "PLUMA_EDGE_WS_URLS"):
                config(edge_ws_urls=urls)

    def test_applies(self):
        c = config(edge_ws_urls=self.URLS)
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaisesRegex(patch.PatchError, "is not there"):
                patch.verify_edges(tree, c)
            patch.edges(tree, c)
            patch.verify_edges(tree, c)
            self.assertIn('    private static final String[] BUILT_IN = {"wss://e2x.gcorecdn.com/apiws", '
                          '"wss://ru.pluma.chat/apiws"};\n', self.java(tree))
            self.assertIn('static const char *const PLUMA_EDGE_LABEL = "pluma-edge-";\n', tree.read(patch.EDGE_MANAGER_CPP))
            self.assertIn('{"native_setPlumaEdges", "(I[I[IIZ)V", (void *) setPlumaEdges},\n', tree.read(patch.EDGE_WRAPPER))
            self.assertEqual(tree.read(patch.PATH_POLICY_FILE), patch.PATH_POLICY_JAVA)
            self.assertIn('    private static final String DIRECT_IPV4 = "203.0.113.7";\n'
                          '    private static final String DIRECT_IPV6 = "";\n'
                          '    private static final int DIRECT_PORT = 443;\n', tree.read(patch.PATH_PROBER_FILE))
            # A second run stops before it writes anything twice, whichever file is there.
            with self.assertRaisesRegex(patch.PatchError, "already there"):
                patch.edges(tree, c)
            for rel in patch.EDGE_FILES:
                with tempfile.TemporaryDirectory() as e:
                    fresh = self.tree(pathlib.Path(e))
                    fresh.write(rel, "")
                    with self.assertRaisesRegex(patch.PatchError, re.escape(rel) + ": the file is already there"):
                        patch.edges(fresh, c)

    def test_no_edges(self):
        # An empty PLUMA_EDGE_WS_URLS makes no edit at all, and the check holds it to that.
        c = config()
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            before = {rel: tree.read(rel) for rel, _, _ in patch.EDGE_EDITS}
            patch.edges(tree, c)
            patch.verify_edges(tree, c)
            self.assertEqual({rel: tree.read(rel) for rel in before}, before)
            for rel in patch.EDGE_FILES:
                self.assertFalse((tree.root / rel).exists())
            for rel, old, new in patch.EDGE_EDITS:
                with self.subTest(edit=new.strip().splitlines()[-1][:60]):
                    tree.write(rel, before[rel].replace(old, new))
                    with self.assertRaisesRegex(patch.PatchError, "build without edges"):
                        patch.verify_edges(tree, c)
                    tree.write(rel, before[rel])
            for rel, text in patch.edge_files(config(edge_ws_urls=self.URLS)).items():
                with self.subTest(file=rel):
                    tree.write(rel, text)
                    with self.assertRaisesRegex(patch.PatchError, "build without edges has the bridge or the prober"):
                        patch.verify_edges(tree, c)
                    (tree.root / rel).unlink()
            patch.verify_edges(tree, c)

    def test_every_edit_names_the_edges(self):
        # So that a build without edges can be told apart from one with an edit left behind: each
        # edit names the edges (A-128) or the path (A-129), and no upstream anchor does.
        for rel, old, new in patch.EDGE_EDITS:
            with self.subTest(edit=new.strip().splitlines()[-1][:60]):
                self.assertTrue(patch.edge_marked(new))
                self.assertFalse(patch.edge_marked(old))

    def test_upstream_changed(self):
        # DAMAGE: each anchor of the edits (DC 1, the labels, the frozen connection, the socket,
        # JNI, the app config) and each place the bridge uses, changed in upstream, stops the
        # patch with the file's name before anything is written.
        c = config(edge_ws_urls=self.URLS)
        for i, (rel, old, new) in enumerate(patch.EDGE_EDITS):
            edits = [e if j != i else (rel, self.damaged(old), new) for j, e in enumerate(patch.EDGE_EDITS)]
            with self.subTest(edit=new.strip().splitlines()[-1][:60]), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), edits)
                before = {r: tree.read(r) for r, _, _ in edits}
                with self.assertRaisesRegex(patch.PatchError, re.escape(rel) + ": 0 occurrences"):
                    patch.edges(tree, c)
                self.assertFalse((tree.root / patch.EDGE_FILE).exists())
                self.assertEqual({r: tree.read(r) for r in before}, before)
        for i, (rel, text) in enumerate(patch.EDGE_USES):
            uses = [u if j != i else (rel, self.damaged(text)) for j, u in enumerate(patch.EDGE_USES)]
            with self.subTest(uses=text.strip()[:60]), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), uses=uses)
                with self.assertRaisesRegex(patch.PatchError, re.escape(rel) + ": 0 occurrences"):
                    patch.edges(tree, c)
        # An anchor upstream has twice.
        rel, old, _ = patch.EDGE_EDITS[6]
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            tree.write(rel, tree.read(rel) + old)
            with self.assertRaisesRegex(patch.PatchError, "2 occurrences"):
                patch.edges(tree, c)

    def test_check(self):
        c = config(edge_ws_urls=self.URLS)
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.edges(tree, c)
            # DAMAGE: each edit taken back, or written twice, fails the check (a lost label among them).
            for rel, old, new in patch.EDGE_EDITS:
                patched = tree.read(rel)
                for damaged in (patched.replace(new, old), patched + new):
                    tree.write(rel, damaged)
                    with self.subTest(edit=new.strip().splitlines()[-1][:60]), self.assertRaises(patch.PatchError):
                        patch.verify_edges(tree, c)
                tree.write(rel, patched)
            patch.verify_edges(tree, c)
            # DAMAGE in the bridge: an edge that is not wss://, the edges above the direct address by
            # default, another build's edges, a stray line, no file.
            java = self.java(tree)
            for damaged in (java.replace('"wss://ru.pluma.chat/apiws"', '"https://ru.pluma.chat/apiws"'),
                            java.replace("return new Settings(Arrays.asList(BUILT_IN), false, BUILT_IN_STICKY_S);",
                                         "return new Settings(Arrays.asList(BUILT_IN), true, BUILT_IN_STICKY_S);"),
                            patch.edge_java(config(edge_ws_urls="wss://e2x.gcorecdn.com/apiws")),
                            java + "\n"):
                self.assertNotEqual(damaged, java)
                tree.write(patch.EDGE_FILE, damaged)
                with self.assertRaisesRegex(patch.PatchError, "not the bridge of this build's edges"):
                    patch.verify_edges(tree, c)
            (tree.root / patch.EDGE_FILE).unlink()
            with self.assertRaisesRegex(patch.PatchError, "not the bridge"):
                patch.verify_edges(tree, c)
            tree.write(patch.EDGE_FILE, java)
            patch.verify_edges(tree, c)
            # DAMAGE in the path files (A-129): another build's direct address, a stray line, a
            # file missing.
            for rel in (patch.PATH_POLICY_FILE, patch.PATH_PROBER_FILE):
                text = tree.read(rel)
                for damaged in (text + "\n", text.replace("SWITCH_RATIO_NOW = 10", "SWITCH_RATIO_NOW = 9"),
                                patch.path_prober_java(config(edge_ws_urls=self.URLS, server_ipv4="198.51.100.1"))):
                    if damaged == text or rel == patch.PATH_POLICY_FILE and "DIRECT_IPV4" in damaged:
                        continue
                    tree.write(rel, damaged)
                    with self.subTest(file=rel, damage=damaged[-40:]), self.assertRaisesRegex(patch.PatchError, "not the path prober"):
                        patch.verify_edges(tree, c)
                (tree.root / rel).unlink()
                with self.assertRaisesRegex(patch.PatchError, "not the path prober"):
                    patch.verify_edges(tree, c)
                tree.write(rel, text)
            patch.verify_edges(tree, c)
            # The contract checks of the prober, on a file that matches its template: the direct
            # address is DC 1's, and a proxy of the user stops the probes.
            prober = tree.read(patch.PATH_PROBER_FILE)
            for old, new in (('DIRECT_IPV4 = "203.0.113.7";', 'DIRECT_IPV4 = "198.51.100.1";'),
                             ("DIRECT_PORT = 443;", "DIRECT_PORT = 8443;"),
                             ("return started && !unsupported() && !proxied();",
                              "return started && !unsupported();")):
                damaged = prober.replace(old, new)
                self.assertNotEqual(damaged, prober)
                tree.write(patch.PATH_PROBER_FILE, damaged)
                with self.subTest(contract=new), unittest.mock.patch.object(patch, "path_prober_java", lambda _c, text=damaged: text):
                    with self.assertRaises(patch.PatchError):
                        patch.verify_edges(tree, c)
            tree.write(patch.PATH_PROBER_FILE, prober)
            patch.verify_edges(tree, c)
            # The contract checks themselves, on a file that matches its template.
            for old, new in (("return new Settings(Arrays.asList(BUILT_IN), false, BUILT_IN_STICKY_S);",
                              "return new Settings(Arrays.asList(BUILT_IN), true, BUILT_IN_STICKY_S);"),
                             ('"wss://ru.pluma.chat/apiws"};', '"ws://ru.pluma.chat/apiws"};')):
                damaged = java.replace(old, new)
                self.assertNotEqual(damaged, java)
                tree.write(patch.EDGE_FILE, damaged)
                with self.subTest(contract=new), unittest.mock.patch.object(patch, "edge_java", lambda _c, text=damaged: text):
                    with self.assertRaises(patch.PatchError):
                        patch.verify_edges(tree, c)
            tree.write(patch.EDGE_FILE, java)
            patch.verify_edges(tree, c)

    def test_contract(self):
        # The numbers and rules of the client contract (brief 109, "Контракт клиентов").
        java = patch.EDGE_JAVA
        for line in (
            "private static final int BUILT_IN_STICKY_S = 1800;",
            'private static final String APP_CONFIG_KEY = "pluma_edge";',
            "private static final int MAX_EDGES = 4;",
            "private static final int MIN_STICKY_S = 60;",
            "private static final int MAX_STICKY_S = 86400;",
            "private static final int MAX_MESSAGE = 64 * 1024;",
            "private static final long SILENCE = 45_000;",
            'ws.addProtocol("binary");',
            'ws.addHeader("User-Agent", "Pluma");',
            "ws.sendBinary(Arrays.copyOf(buffer, count));",
            'server = new ServerSocket(0, MAX_CONNECTIONS, InetAddress.getByName("127.0.0.1"));',
            '"wss".equals(uri.getScheme())',
            "if (version != 1 || urls == null || order == null) {",
            'new HashSet<>(Arrays.asList("direct", "edge"))',
            'return new Settings(urls, order.get(0).equals("edge"), (int) sticky);',
            "return new Settings(Arrays.asList(BUILT_IN), false, BUILT_IN_STICKY_S);",
        ):
            with self.subTest(line=line):
                self.assertEqual(java.count(line), 1)
        self.assertEqual(java.count(patch.EDGE_BUILT_IN_LINE), 1)
        # No text message, no cookie, no other host than the edge's; logs carry exceptions only.
        self.assertNotIn("sendText(", java)
        self.assertNotIn("Cookie", java)
        self.assertEqual(java.count(".createSocket("), 1)
        for log in re.findall(r"FileLog\.\w\((.*)\);", java):
            with self.subTest(log=log):
                self.assertEqual(log, "e")
        # The label of tgnet and its limit are the bridge's: 4 edges, one digit each.
        cpp = "".join(new for _, _, new in patch.EDGE_EDITS)
        self.assertEqual(patch.EDGE_URLS_LIMIT, 4)
        self.assertIn(f"static const size_t PLUMA_MAX_EDGES = {patch.EDGE_URLS_LIMIT};", cpp)
        # A frozen direct connection: a timeout of an established one, twice within 60 s.
        self.assertIn("plumaDirectFroze(hostAddress, reason == 2 && wasConnected)", cpp)
        self.assertIn("if (++plumaFrozenCount < 2) {", cpp)
        self.assertIn("now - plumaLastFrozenTime > 60 * 1000", cpp)
        # A label is never opened through a proxy.
        self.assertIn("if (proxied || !proxyAddress.empty() ||", cpp)
        self.assertIn("plumaEdgePort(plumaEdge, !overrideProxyAddress.empty())", cpp)

    @unittest.skipUnless((UPSTREAM / "TMessagesProj").is_dir(), "no ./upstream (ci/fetch-upstream.sh)")
    def test_real_upstream(self):
        rels = sorted({rel for rel, _, _ in patch.EDGE_EDITS} | {rel for rel, _ in patch.EDGE_USES})
        self.assertFalse((UPSTREAM / patch.EDGE_FILE).exists())
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            (root / "TMessagesProj").mkdir()
            for rel in rels:
                (root / rel).parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(UPSTREAM / rel, root / rel)
            tree = patch.Tree(root)
            # Upstream's labels-to-be: no address named like one, no edge anywhere.
            for rel in rels:
                self.assertNotIn(patch.EDGE_LABEL, tree.read(rel))
                self.assertNotIn("plumaedge", tree.read(rel).lower())
            # DC 1 as the tgnet edit of patch() (A-002) leaves it: the anchor of the first edit.
            tree.replace_body(patch.EDGE_MANAGER_CPP, "void ConnectionsManager::initDatacenters() {\n", "\n}\n",
                              "    if (datacenters.find(1) == datacenters.end()) {\n"
                              "        Datacenter *datacenter = new Datacenter(instanceNum, 1);\n"
                              '        datacenter->addAddressAndPort("203.0.113.7", 443, 0, "");\n'
                              "        datacenters[1] = datacenter;\n    }")
            original = {rel: tree.read(rel) for rel in rels}
            c = config(edge_ws_urls=self.URLS)
            with self.assertRaisesRegex(patch.PatchError, "is not there"):
                patch.verify_edges(tree, c)
            patch.edges(tree, c)
            patch.verify_edges(tree, c)
            patched = {rel: tree.read(rel) for rel in rels}
            # Nothing else changed: each file is upstream's once its edits are taken back.
            for rel in rels:
                text = patched[rel]
                for r, old, new in patch.EDGE_EDITS:
                    if r == rel:
                        self.assertEqual(text.count(new), 1, f"{rel}: {new[:60]!r}")
                        text = text.replace(new, old)
                with self.subTest(file=rel):
                    self.assertEqual(text, original[rel])
            # What the edits rely on in upstream: the four port slots, the reset of the failures on
            # data, the address change after failures, the stored index, the server's replacement.
            datacenter_h = original[patch.EDGE_DATACENTER_H]
            self.assertEqual(datacenter_h.count("const int32_t *defaultPorts = new int32_t[4] {-1, 443, 5222, -1};"), 1)
            connection = original[patch.EDGE_CONNECTION_CPP]
            self.assertRegex(connection, r"void Connection::onReceivedData\(NativeByteBuffer \*buffer\) \{\n[^}]*?\n    failedConnectionCount = 0;\n")
            self.assertEqual(connection.count("currentDatacenter->nextAddressOrPort(currentAddressFlags);"), 1)
            self.assertEqual(connection.count("currentDatacenter->storeCurrentAddressAndPortNum();"), 1)
            manager = original[patch.EDGE_MANAGER_CPP]
            self.assertEqual(manager.count("->replaceAddresses("), 6)
            self.assertEqual(original[patch.EDGE_DATACENTER_CPP].count("void Datacenter::resetAddressAndPortNum() {\n"), 1)
            # DAMAGE on the real tree: each edit taken back fails the check.
            for rel, old, new in patch.EDGE_EDITS:
                with self.subTest(damage=new.strip().splitlines()[-1][:60]):
                    tree.write(rel, patched[rel].replace(new, old))
                    with self.assertRaises(patch.PatchError):
                        patch.verify_edges(tree, c)
                    tree.write(rel, patched[rel])
            patch.verify_edges(tree, c)


class PathSelectionTest(unittest.TestCase):
    """The choice of the path by the gateway's probe (task 113 of the server repository, A-129)."""

    # pluma_probe of the brief's section 7: the defaults the client carries, with the ranges bff
    # accepts (app/bff/configuration/internal/appconfig/probe.go of the server repository).
    PLUMA_PROBE = {
        "gate_down": (65536, 16384, 524288), "rank_down": (196608, 16384, 524288), "up": (20480, 0, 65536),
        "stall_ms": (1500, 300, 10000), "deadline_ms": (6000, 1000, 30000), "suspect_ms": (4000, 1000, 30000),
        "reprobe_s": (21600, 600, 604800), "rank_min_interval_s": (1800, 60, 86400), "min_dwell_s": (600, 0, 86400),
        "switch_ratio": (0.7, 0.05, 0.95), "switch_ratio_now": (0.25, 0.05, 0.95),
        "edge_probe_if_direct_ms": (1500, 100, 60000), "bad_ttl_s": (86400, 60, 604800),
        "failed_ttl_s": (300, 10, 86400), "race_stagger_ms": (800, 0, 10000), "confirm_s": (60, 10, 3600),
    }
    JVM_TEST = ROOT / "ci" / "PlumaPathPolicyTest.java"

    @staticmethod
    def array(text, name, kind):
        found = re.findall(rf"static final {kind}\[\] {name} = \{{(.*?)\}};", text, re.S)
        if len(found) != 1:
            raise AssertionError(f"{name}: {len(found)} definitions")
        return [x.strip().strip('"') for x in found[0].split(",")]

    def test_constructors(self):
        # The constructors are the CRC32 of the TL lines, as the gateway counts them.
        java = patch.PATH_POLICY_JAVA
        for name, line in (
            ("REQ_PQ_MULTI", "req_pq_multi nonce:int128 = ResPQ"),
            ("RES_PQ", "resPQ nonce:int128 server_nonce:int128 pq:string server_public_key_fingerprints:Vector long = ResPQ"),
            ("PROBE", "pluma.probe nonce:int128 down:int pad:bytes = pluma.Probe"),
            ("PROBE_DATA", "pluma.probeData nonce:int128 seq:int total:int server_ms:long pad:bytes = pluma.ProbeData"),
        ):
            with self.subTest(name=name):
                self.assertEqual(java.count(f"static final int {name} = 0x{zlib.crc32(line.encode()):08x};"), 1)

    def test_policy_contract(self):
        java = patch.PATH_POLICY_JAVA
        names = self.array(java, "NAMES", "String")
        self.assertEqual(names, list(self.PLUMA_PROBE))
        for i, column in enumerate(("DEFAULTS", "MIN", "MAX")):
            values = [float(x) for x in self.array(java, column, "double")]
            self.assertEqual(values, [float(v[i]) for v in self.PLUMA_PROBE.values()], column)
        for line in (
            "static final int CHUNK = 16384;", "static final int MIN_DOWN = 16384;", "static final int MAX_DOWN = 524288;",
            "static final int MAX_UP = 65536;", "static final byte TAG = (byte) 0xee;",
            "static final int SCORE_BYTES = 256 * 1024;", "static final double TIE = 1.3;",
            "static final int LOSS_WINDOW = 4;", "static final int LOSS_LIMIT = 2;", "static final int MAX_NETWORKS = 16;",
            "static final long FRESH_MS = 7L * 24 * 60 * 60 * 1000;",
            'Cipher.getInstance("AES/CTR/NoPadding")',
            'MessageDigest.getInstance("SHA-256")',
        ):
            with self.subTest(line=line):
                self.assertEqual(java.count(line), 1)
        # No Android in the policy: it runs on a JVM.
        self.assertNotRegex(java, r"import (android|org\.telegram|com\.neovisionaries)")

    def test_prober_contract(self):
        prober = patch.PATH_PROBER_JAVA
        for line in (
            'private static final String APP_CONFIG_KEY = "pluma_probe";',
            'private static final String PREFERENCES = "pluma_paths";',
            "private static final long LAUNCH_RANK_DELAY = 5_000;",
            "private static final long BACKGROUND_RANK = 30 * 60_000L;",
            "private static final long NETWORK_RANK_INTERVAL = 120_000;",
            "private static final long SUSPECT_INTERVAL = 60_000;",
            "private static final long TRANSFER_DEFER = 120_000;",
            'ws.addProtocol("binary");',
            'ws.addHeader("User-Agent", "Pluma");',
            "return started && !unsupported() && !proxied();",
            'return main.getBoolean("proxy_enabled", false) && ProxySettings.fromSharedPreferences(main).isValid();',
            "manager.registerDefaultNetworkCallback(callback);",
            "connectivity().getRestrictBackgroundStatus() == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED",
            "power.isPowerSaveMode()",
        ):
            with self.subTest(line=line):
                self.assertEqual(prober.count(line), 1)
        self.assertEqual(prober.count(patch.PATH_DIRECT_LINES), 1)
        # Logs carry exceptions only; no SSID, no location, no text message to an edge.
        for log in re.findall(r"FileLog\.\w\((.*)\);", prober):
            with self.subTest(log=log):
                self.assertEqual(log, "e")
        for word in ("getSSID", "WifiManager", "LocationManager", "sendText("):
            self.assertNotIn(word, prober)
        # The bridge leaves sticky_s to the prober while it chooses, and gives tgnet its order.
        bridge = patch.EDGE_JAVA
        self.assertIn("if (settings.edgesFirst || stickyReturn != null || PlumaPathProber.selecting()) {", bridge)
        self.assertIn("            if (PlumaPathProber.selecting()) {\n                return;\n            }\n", bridge)
        self.assertEqual(bridge.count("PlumaPathProber.order(settings.urls, settings.edgesFirst)"), 2)
        self.assertEqual(bridge.count("PlumaPathProber.start();"), 1)
        # tgnet: a new order reconnects DC 1 as a new proxy does; a request that waits with no byte
        # is reported once per wait.
        cpp = "".join(new for _, _, new in patch.EDGE_EDITS)
        self.assertIn("            if (reconnect && changed) {\n                datacenter->suspendConnections(true);\n", cpp)
        self.assertIn("now - plumaPathWaitSince >= plumaManager.plumaPathSuspectMs", cpp)
        self.assertIn('{"native_setPlumaEdges", "(I[I[IIZ)V", (void *) setPlumaEdges},', cpp)
        self.assertIn('{"native_getPlumaPathTransferAge", "(I)J", (void *) getPlumaPathTransferAge},', cpp)
        self.assertIn('GetStaticMethodID(jclass_ConnectionsManager, "onPlumaPathSuspect", "(I)V")', cpp)
        self.assertIn("public static void onPlumaPathSuspect(int currentAccount) {", cpp)

    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "no JDK")
    def test_policy_on_jvm(self):
        # The rules, the probe's bytes and the memory, run as the device runs them.
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            (root / "PlumaPathPolicy.java").write_text(patch.PATH_POLICY_JAVA, encoding="utf-8")
            shutil.copyfile(self.JVM_TEST, root / "PlumaPathPolicyTest.java")
            build = subprocess.run(["javac", "-Xlint:all", "-Werror", "-d", str(root / "out"),
                                    str(root / "PlumaPathPolicy.java"), str(root / "PlumaPathPolicyTest.java")],
                                   capture_output=True, text=True)
            self.assertEqual(build.returncode, 0, build.stderr)
            run = subprocess.run(["java", "-cp", str(root / "out"), "org.telegram.utils.proxy.PlumaPathPolicyTest"],
                                 capture_output=True, text=True, timeout=120)
            self.assertEqual(run.returncode, 0, run.stdout + run.stderr)
            self.assertRegex(run.stdout, r"PlumaPathPolicyTest: \d+ checks passed")


class CallColoursTest(unittest.TestCase):
    # The colour keys of the group call as ThemeColors of 13.2.1 (7be672ea) defines them;
    # test_real_upstream checks the table against the checkout.
    VOIPGROUP_UPSTREAM = (
    ("voipgroup_checkMenu", "0xff6BB6F9"),
    ("voipgroup_muteButton", "0xff77E55C"),
    ("voipgroup_muteButton2", "0xff7DDCAA"),
    ("voipgroup_muteButton3", "0xff56C7FE"),
    ("voipgroup_searchText", "0xffffffff"),
    ("voipgroup_searchPlaceholder", "0xff858D94"),
    ("voipgroup_searchBackground", "0xff303B47"),
    ("voipgroup_leaveCallMenu", "0xffFF7575"),
    ("voipgroup_scrollUp", "0xff394654"),
    ("voipgroup_soundButton", "0x7d2C414D"),
    ("voipgroup_soundButtonActive", "0x7d22A4EB"),
    ("voipgroup_soundButtonActiveScrolled", "0x8233B4FF"),
    ("voipgroup_soundButton2", "0x7d28593A"),
    ("voipgroup_soundButtonActive2", "0x7d18B751"),
    ("voipgroup_soundButtonActive2Scrolled", "0x8224BF46"),
    ("voipgroup_leaveButton", "0x7dF75C5C"),
    ("voipgroup_leaveButtonScrolled", "0x82D14D54"),
    ("voipgroup_connectingProgress", "0xff28BAFF"),
    ("voipgroup_disabledButton", "0xff1C2229"),
    ("voipgroup_rtmpButton", "0xff2a3853"),
    ("voipgroup_disabledButtonActive", "0xff2C3A45"),
    ("voipgroup_disabledButtonActiveScrolled", "0x8277A1FC"),
    ("voipgroup_unmuteButton", "0xff539EF8"),
    ("voipgroup_unmuteButton2", "0xff66D4FB"),
    ("voipgroup_actionBarUnscrolled", "0xff191F26"),
    ("voipgroup_listViewBackgroundUnscrolled", "0xff222A33"),
    ("voipgroup_lastSeenTextUnscrolled", "0xff858D94"),
    ("voipgroup_mutedIconUnscrolled", "0xff7E868C"),
    ("voipgroup_actionBar", "0xff0F1317"),
    ("voipgroup_actionBarItems", "0xffffffff"),
    ("voipgroup_actionBarItemsSelector", "0x1eBADBFF"),
    ("voipgroup_mutedByAdminIcon", "0xffFF7070"),
    ("voipgroup_mutedIcon", "0xff6F7980"),
    ("voipgroup_lastSeenText", "0xff79838A"),
    ("voipgroup_nameText", "0xffffffff"),
    ("voipgroup_listViewBackground", "0xff1C2229"),
    ("voipgroup_dialogBackground", "0xff1C2229"),
    ("voipgroup_listeningText", "0xff4DB8FF"),
    ("voipgroup_speakingText", "0xff77EE7D"),
    ("voipgroup_listSelector", "0x0effffff"),
    ("voipgroup_inviteMembersBackground", "0xff222A33"),
    ("voipgroup_overlayBlue1", "0xff2BCEFF"),
    ("voipgroup_overlayBlue2", "0xff0976E3"),
    ("voipgroup_overlayGreen1", "0xff12B522"),
    ("voipgroup_overlayGreen2", "0xff00D6C1"),
    ("voipgroup_topPanelBlue1", "0xff60C7FB"),
    ("voipgroup_topPanelBlue2", "0xff519FF9"),
    ("voipgroup_topPanelGreen1", "0xff52CE5D"),
    ("voipgroup_topPanelGreen2", "0xff00B1C0"),
    ("voipgroup_topPanelGray", "0xff8599aa"),
    ("voipgroup_overlayAlertGradientMuted", "0xff236D92"),
    ("voipgroup_overlayAlertGradientMuted2", "0xff2C4D6B"),
    ("voipgroup_overlayAlertGradientUnmuted", "0xff0C8A8C"),
    ("voipgroup_overlayAlertGradientUnmuted2", "0xff284C75"),
    ("voipgroup_mutedByAdminGradient", "0xff57A4FE"),
    ("voipgroup_mutedByAdminGradient2", "0xffF05459"),
    ("voipgroup_mutedByAdminGradient3", "0xff766EE9"),
    ("voipgroup_overlayAlertMutedByAdmin", "0xff67709E"),
    ("voipgroup_overlayAlertMutedByAdmin2", "0xff2F5078"),
    ("voipgroup_mutedByAdminMuteButton", "0x7F78A3FF"),
    ("voipgroup_mutedByAdminMuteButtonDisabled", "0x3378A3FF"),
    ("voipgroup_windowBackgroundWhiteInputField", "0xffdbdbdb"),
    ("voipgroup_windowBackgroundWhiteInputFieldActivated", "TELEGRAM_COLOR"),
    )
    # Telegram's colours of a call: iOS (CallBackgroundLayer.swift:108-124 at the pinned
    # release) and Android (VoIpGradientLayout, the voipgroup keys).
    TELEGRAM_IOS = (0xFF568FD6, 0xFF626ED5, 0xFFA667D5, 0xFF7664DA, 0xFFACBD65, 0xFF459F8D, 0xFF53A4D1,
                    0xFF3E917A, 0xFFC0508D, 0xFFF09536, 0xFFCE5081, 0xFFFC7C4C)

    def theme_colors(self, table=None):
        lines = ["public class ThemeColors {\n", "    public static final int TELEGRAM_COLOR = 0xFF229AF0;\n"]
        for key, value in table or self.VOIPGROUP_UPSTREAM:
            lines.append(f"        defaultColors[key_{key}] = {value};\n")
        return "".join(lines) + "}\n"

    def tree(self, root, edits=patch.CALL_COLOUR_EDITS, theme_colors=None):
        files = {rel: "" for rel in patch.CALL_UI_FILES}
        for rel, old, _, count in edits:
            files[rel] = files.get(rel, "") + (old + "\nx();\n") * count
        for (rel, literal), count in patch.CALL_COLOURS_KEPT.items():
            files[rel] = files.get(rel, "") + f"x({literal});\n" * count
        files[patch.THEME_COLORS] = theme_colors or self.theme_colors()
        for asset, _, _ in patch.DEFAULT_THEMES.values():
            files[f"{patch.MAIN}/assets/{asset}"] = "actionBarDefault=-1\n"
        asset, key, old, _ = patch.VOIPGROUP_THEME_FILE
        files[f"{patch.MAIN}/assets/{asset}"] += f"{key}={old}\nchats_name=-1\n"
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        return patch.Tree(root)

    def test_palette(self):
        # The owner's variant A, in the order of the points of Telegram iOS.
        self.assertEqual(patch.CALL_CONNECTING, (0xFF3A4A3C, 0xFF4F6E52, 0xFF2C3A2D, 0xFF5B7A5E))
        self.assertEqual(patch.CALL_CONNECTED, (0xFF5B7A5E, 0xFF6F8F72, 0xFF4F6E52, 0xFF7FA082))
        self.assertEqual(patch.CALL_WEAK, (0xFF8A5A44, 0xFFA86B4C, 0xFF7A4E3B, 0xFFB97A55))
        # The dark accent and link of docs/tasks/017-rebranding.md.
        self.assertEqual((patch.CALL_ACCENT, patch.CALL_LINK), (0xFF9DBB9F, 0xFFB2CEB4))

    def test_classifier(self):
        # Telegram's colours of a call are caught, Pluma's are not.
        names, defaults = patch.theme_defaults(self.theme_colors())
        telegram = [c for k, c in defaults.items() if k[4:] in patch.VOIPGROUP_COLOURS and patch.telegram_call_colour(c)]
        self.assertGreaterEqual(len(telegram), 45)
        for c in self.TELEGRAM_IOS:
            self.assertTrue(patch.telegram_call_colour(c), f"{c:08X}")
        # The bluish greys of the muted icon and the texts, and the coral reds of the group call.
        for c in (0xFF6F7980, 0xFF79838A, 0xFF7E868C, 0xFF858D94, 0xFF7B8389, 0xFF848D94, 0xFFEC7777, 0xFFEE7D79):
            self.assertTrue(patch.telegram_call_colour(c), f"{c:08X}")
        # Neutral greys are not.
        for c in (0xFF8A8A8A, 0xFF1A1A1A, 0xFFDBDBDB):
            self.assertFalse(patch.telegram_call_colour(c), f"{c:08X}")
        for _, _, old, _ in filter(None, patch._GRADIENTS):
            for literal in old:
                self.assertTrue(patch.telegram_call_colour(int(literal, 16)), literal)
        derived = [f(c) for c in patch.CALL_CONNECTING + patch.CALL_CONNECTED + patch.CALL_WEAK
                   for f in (lambda c: c, patch.call_darker, patch.call_lighter)]
        for c in derived + list(patch.VOIPGROUP_COLOURS.values()) + [patch.CALL_ACCENT, patch.CALL_LINK]:
            self.assertFalse(patch.telegram_call_colour(c), f"{c:08X}")

    def test_mapping(self):
        # Every new colour is one of the sets, the accent or the link of the dark palette, a
        # shade the gradients derive from the sets, or a sage grey; alpha as upstream's.
        sets = set(patch.CALL_CONNECTING + patch.CALL_CONNECTED + patch.CALL_WEAK + (patch.CALL_ACCENT, patch.CALL_LINK))
        shades = {f(c) for c in sets for f in (patch.call_darker, patch.call_lighter)}

        def allowed(c):
            rgb = 0xFF000000 | c & 0xFFFFFF
            h, s, v = patch._hsv(rgb)
            return rgb in sets | shades or abs(h - patch.CALL_SAGE_HUE) < 10 and s <= 0.25

        upstream = dict(self.VOIPGROUP_UPSTREAM)
        for key, colour in patch.VOIPGROUP_COLOURS.items():
            with self.subTest(key=key):
                self.assertTrue(allowed(colour), f"{colour:08X}")
                old = upstream[key]
                if old.startswith("0x"):
                    self.assertEqual(colour >> 24, int(old, 16) >> 24)
        for rel, old, new, _ in patch.CALL_COLOUR_EDITS:
            for literal in set(re.findall(r"0x[0-9A-F]{8}\b", new)) - set(re.findall(r"0x[0-9A-Fa-f]{8}\b", old)):
                with self.subTest(file=rel, literal=literal):
                    self.assertTrue(allowed(int(literal, 16)), literal)
        # By meaning: the states of the group call's button.
        self.assertIn(patch.VOIPGROUP_COLOURS["voipgroup_muteButton"], patch.CALL_CONNECTED)
        self.assertIn(patch.VOIPGROUP_COLOURS["voipgroup_unmuteButton"], patch.CALL_CONNECTING)
        self.assertIn(patch.VOIPGROUP_COLOURS["voipgroup_mutedByAdminGradient2"], patch.CALL_WEAK)
        self.assertIn(patch.VOIPGROUP_COLOURS["voipgroup_mutedByAdminIcon"], patch.CALL_WEAK)
        # The private call: calling, connected, weak signal, in the order of the points.
        layout = patch._GRADIENT_EDIT[2]
        sets = {"bgBlueViolet": patch.CALL_CONNECTING, "bgBlueGreen": patch.CALL_CONNECTING,
                "bgGreen": patch.CALL_CONNECTED, "bgOrangeRed": patch.CALL_WEAK}
        for name, colours in sets.items():
            points = ", ".join(map(patch.jhex, colours))
            self.assertIn(f"        {name} = " + ("black ? new PureColorDrawable(0xFF1C231D) : " if "Blue" in name else "")
                          + f"new MotionBackgroundDrawable({points}, 0, false, true);\n", layout)

    def test_applies(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaisesRegex(patch.PatchError, "is not there"):
                patch.verify_call_colours(tree)
            patch.call_colours(tree)
            patch.verify_call_colours(tree)
            colours = tree.read(patch.THEME_COLORS)
            self.assertIn("        defaultColors[key_voipgroup_muteButton] = 0xFF7FA082;\n", colours)
            self.assertIn("        defaultColors[key_voipgroup_windowBackgroundWhiteInputFieldActivated] = 0xFF9DBB9F;\n", colours)
            # The muted icon is no longer Telegram's bluish grey.
            self.assertNotIn("        defaultColors[key_voipgroup_mutedIcon] = 0xff6F7980;\n", colours)
            # The leave button stays Telegram's red.
            self.assertIn("        defaultColors[key_voipgroup_leaveButton] = 0x7dF75C5C;\n", colours)
            asset, key, _, new = patch.VOIPGROUP_THEME_FILE
            self.assertIn(f"\n{key}={new - (1 << 32)}\n", tree.read(f"{patch.MAIN}/assets/{asset}"))
            # A second run finds no upstream text and writes nothing.
            before = {rel: tree.read(rel) for rel, _, _, _ in patch.CALL_COLOUR_EDITS}
            with self.assertRaises(patch.PatchError):
                patch.call_colours(tree)
            for rel, text in before.items():
                self.assertEqual(tree.read(rel), text)

    def test_upstream_changed(self):
        for i, (rel, old, _, _) in enumerate(patch.CALL_COLOUR_EDITS):
            changed = old[:len(old) // 2] + "added();" + old[len(old) // 2:]
            edits = [(r, changed if j == i else o, n, c) for j, (r, o, n, c) in enumerate(patch.CALL_COLOUR_EDITS)]
            with self.subTest(edit=i, file=rel), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), edits)
                before = {r: tree.read(r) for r, _, _, _ in edits}
                with self.assertRaisesRegex(patch.PatchError, "occurrences"):
                    patch.call_colours(tree)
                for r, text in before.items():
                    self.assertEqual(tree.read(r), text)
        # A colour key upstream dropped, and a Telegram colour in a key the patch does not map.
        for table, error in (
            (self.VOIPGROUP_UPSTREAM[1:], "no colour key voipgroup_checkMenu"),
            (self.VOIPGROUP_UPSTREAM + (("voipgroup_newButton", "0xff3D8EFF"),), "does not map"),
        ):
            with self.subTest(error=error), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), theme_colors=self.theme_colors(table))
                with self.assertRaisesRegex(patch.PatchError, error):
                    patch.call_colours(tree)
        # The theme file's value changed.
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            asset, key, old, _ = patch.VOIPGROUP_THEME_FILE
            rel = f"{patch.MAIN}/assets/{asset}"
            tree.write(rel, tree.read(rel).replace(f"{key}={old}", f"{key}=-1"))
            with self.assertRaisesRegex(patch.PatchError, "occurrences"):
                patch.call_colours(tree)

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.call_colours(tree)
            # DAMAGE: each edit taken back, or written twice.
            for rel, old, new, _ in patch.CALL_COLOUR_EDITS:
                patched = tree.read(rel)
                for text in (patched.replace(new, old, 1), patched + new):
                    with self.subTest(file=rel, edit=new.strip()[:60]):
                        tree.write(rel, text)
                        with self.assertRaises(patch.PatchError):
                            patch.verify_call_colours(tree)
                tree.write(rel, patched)
            patch.verify_call_colours(tree)
            # A key back at Telegram's colour, in ThemeColors or in a theme file.
            colours = tree.read(patch.THEME_COLORS)
            for key, old in self.VOIPGROUP_UPSTREAM:
                if key not in patch.VOIPGROUP_COLOURS:
                    continue
                with self.subTest(key=key):
                    tree.write(patch.THEME_COLORS, re.sub(rf"(defaultColors\[key_{key}\] = )[^;]+;", rf"\g<1>{old};", colours))
                    with self.assertRaisesRegex(patch.PatchError, key):
                        patch.verify_call_colours(tree)
            tree.write(patch.THEME_COLORS, colours)
            rel = f"{patch.MAIN}/assets/night.attheme"
            night = tree.read(rel)
            tree.write(rel, night + "voipgroup_overlayBlue1=-13906177\n")
            with self.assertRaisesRegex(patch.PatchError, "night.attheme: Telegram's call colours are left in voipgroup_overlayBlue1"):
                patch.verify_call_colours(tree)
            tree.write(rel, night)
            # A Telegram colour anywhere in the call screens, a new file of them included; a kept
            # colour used once more; a commented-out one is not code.
            for rel, extra, error in (
                (f"{patch.VOIP_UI}/VoIpCoverView.java", "paint.setColor(0xFF3F8BEA);\n", "0xff3f8bea is still there"),
                (f"{patch.VOIP_UI}/VoIpNewView.java", "int c = 0xff07BA63;\n", "0xff07ba63 is still there"),
                (f"{patch.UI}/Cells/GroupCallNewCell.java", 'Color.parseColor("#E86958");\n', "0xffe86958 is still there"),
                (f"{patch.UI}/GroupCallActivity.java", "x(0x7D22A4EB);\n", "0x7d22a4eb is still there"),
                (f"{patch.UI}/Cells/GroupCallNewCell.java", "textView.setTextColor(0xff79838A);\n", "0xff79838a is still there"),
                (patch.VOIP_SERVICE, "builder.setColor(0xff2ca5e0);\n", "0xff2ca5e0 is still there"),
                (f"{patch.RES}/drawable/call_notification_bg.xml", '<solid android:color="#2ca5e0"/>\n', "0xff2ca5e0"),
                (f"{patch.VOIP_UI}/AcceptDeclineView.java", "declineDrawable.setColor(0xFFF01D2C);\n", "expected 2|is still there"),
            ):
                with self.subTest(extra=extra):
                    existed = (tree.root / rel).exists()
                    text = tree.read(rel) if existed else ""
                    (tree.root / rel).parent.mkdir(parents=True, exist_ok=True)
                    tree.write(rel, text + extra)
                    with self.assertRaisesRegex(patch.PatchError, error):
                        patch.verify_call_colours(tree)
                    if existed:
                        tree.write(rel, text)
                    else:
                        (tree.root / rel).unlink()
            patch.verify_call_colours(tree)
            rel = f"{patch.UI}/VoIPFragment.java"
            text = tree.read(rel)
            tree.write(rel, text + "//        backgroundView.setBackgroundColor(0xff1b1f23);\n")
            patch.verify_call_colours(tree)
            tree.write(rel, text)
            # A call screen upstream dropped.
            (tree.root / f"{patch.UI}/GroupCallTabletGridAdapter.java").unlink()
            with self.assertRaisesRegex(patch.PatchError, "the call screen is gone"):
                patch.verify_call_colours(tree)

    def test_dark_sheets(self):
        # By meaning: a fill under white, text and controls, links, the bluish greys.
        table = {(rel, key): new for rel, key, _, new in patch._DARK_SHEET_COLOURS}
        self.assertEqual(table[(patch.DARK_THEME_PROVIDER, "featuredStickers_addButton")], patch.CALL_CONNECTED[0])
        self.assertEqual(table[(patch.DARK_BLUE_PROVIDER, "checkbox")], patch.CALL_CONNECTED[0])
        self.assertEqual(table[(patch.DARK_THEME_PROVIDER, "radioBackgroundChecked")], patch.CALL_ACCENT)
        self.assertEqual(table[(patch.DARK_BLUE_PROVIDER, "windowBackgroundWhiteBlueIcon")], patch.CALL_ACCENT)
        self.assertEqual(table[(patch.DARK_THEME_PROVIDER, "dialogTextLink")], patch.CALL_LINK)
        self.assertEqual(table[(patch.DARK_BLUE_PROVIDER, "actionBarDefaultSubmenuBackground")], 0xFF364137)
        for (rel, key), colour in table.items():
            with self.subTest(file=rel, key=key):
                self.assertFalse(patch.telegram_call_colour(colour), f"{colour:08X}")
                self.assertNotIn(key, patch.DARK_SHEET_KEPT)
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.call_colours(tree)
            patch.verify_call_colours(tree)
            text = tree.read(patch.DARK_BLUE_PROVIDER)
            # A Telegram colour in decimal or in hex (the literals of the call screens), in a
            # key the table maps or a new one.
            for line, error in (
                ("        sparseIntArray.put(Theme.key_dialogButton, -10177041);\n", "-10177041 is still there in dialogButton"),
                ("        sparseIntArray.put(Theme.key_newKey, 0xFF1A9CFF);\n", "0xff1a9cff is still there"),
            ):
                with self.subTest(line=line):
                    tree.write(patch.DARK_BLUE_PROVIDER, text + line)
                    with self.assertRaisesRegex(patch.PatchError, error):
                        patch.verify_call_colours(tree)
            # The kept reds and the green of a secret chat pass; a provider the check cannot read fails.
            tree.write(patch.DARK_BLUE_PROVIDER, text + "        sparseIntArray.put(Theme.key_color_red, -832444);\n"
                       "        sparseIntArray.put(Theme.key_chats_secretName, -9316522);\n")
            patch.verify_call_colours(tree)
            # A way of setting the colours the check cannot read stops it.
            with unittest.mock.patch.object(patch, "DARK_SHEET_PUT", re.compile(r"sparseIntArray\.set\((\w+), (\w+)\)")):
                with self.assertRaisesRegex(patch.PatchError, "reads no colours"):
                    patch.verify_call_colours(tree)

    @unittest.skipUnless((UPSTREAM / "TMessagesProj").is_dir(), "no ./upstream (ci/fetch-upstream.sh)")
    def test_real_upstream(self):
        java = pathlib.Path(patch.JAVA)
        rels = sorted({rel for rel, _, _, _ in patch.CALL_COLOUR_EDITS} | set(patch.CALL_UI_FILES) | {patch.THEME_COLORS}
                      | {f"{patch.MAIN}/assets/{asset}" for asset, _, _ in patch.DEFAULT_THEMES.values()})
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            shutil.copytree(UPSTREAM / java, root / java)
            for rel in rels:
                (root / rel).parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(UPSTREAM / rel, root / rel)
            tree = patch.Tree(root)
            # The table of this test is upstream's.
            self.assertEqual(re.findall(r"defaultColors\[key_(voipgroup_\w+)\] = ([^;]+);", tree.read(patch.THEME_COLORS)),
                             list(self.VOIPGROUP_UPSTREAM))
            # Every key the accent engine of a theme could shift is left alone by it.
            _, excluded = patch.theme_engine(tree.read(f"{patch.JAVA}/ui/ActionBar/Theme.java"))
            self.assertEqual({k for k in excluded if k.startswith("key_voipgroup_")},
                             {"key_" + k for k, _ in self.VOIPGROUP_UPSTREAM})
            files = patch._call_ui_files(tree)
            original = {rel: tree.read(rel) for rel in set(rels) | set(files)}
            others = {p: p.read_bytes() for p in sorted((root / java).rglob("*")) if p.is_file()
                      and str(p.relative_to(root)) not in original}
            with self.assertRaisesRegex(patch.PatchError, "is not there"):
                patch.verify_call_colours(tree)
            patch.call_colours(tree)
            # The verified badge of the participant list is brand's (BRAND_COLOURS), which runs later.
            for rel, old, new, count in patch.BRAND_COLOURS:
                if rel in files:
                    tree.replace(rel, old, new, count)
            patch.verify_call_colours(tree)
            patched = {rel: tree.read(rel) for rel in original}
            # Nothing else changed: each file is upstream's once its edits are taken back.
            for rel in original:
                text = patched[rel]
                for r, old, new, _ in patch.CALL_COLOUR_EDITS + tuple((r, o, n, c) for r, o, n, c in patch.BRAND_COLOURS):
                    if r == rel:
                        text = text.replace(new, old)
                if rel == patch.THEME_COLORS:
                    for key, old in self.VOIPGROUP_UPSTREAM:
                        text = re.sub(rf"(defaultColors\[key_{key}\] = )[^;]+;", lambda m: f"{m.group(1)}{old};", text)
                asset, key, old, new = patch.VOIPGROUP_THEME_FILE
                text = text.replace(f"\n{key}={patch._signed(new)}\n", f"\n{key}={old}\n")
                with self.subTest(file=rel):
                    self.assertEqual(text, original[rel])
            for p, data in others.items():
                self.assertEqual(p.read_bytes(), data, p)
            # Upstream has Telegram's call colours in the files the check reads, and the patch
            # leaves only those kept on purpose.
            before = sum(patch.telegram_call_colour(int(l, 16)) for rel in files for l in patch._colour_literals(original[rel]))
            self.assertGreater(before, 120)
            # DAMAGE on the real tree: each edit taken back fails the check.
            for rel, old, new, _ in patch.CALL_COLOUR_EDITS:
                with self.subTest(damage=new.strip()[:60]):
                    tree.write(rel, patched[rel].replace(new, old))
                    with self.assertRaises(patch.PatchError):
                        patch.verify_call_colours(tree)
                    tree.write(rel, patched[rel])
            patch.verify_call_colours(tree)
            # The theme check of the brand still reads enough of Telegram's blue.
            names, defaults = patch.theme_defaults(patched[patch.THEME_COLORS])
            self.assertGreaterEqual(sum(map(patch.telegram_blue, defaults.values())), 100)


class SaveFoldersTest(unittest.TestCase):
    """The folders the app keeps and saves files in have Pluma's name."""

    # The line of ImageLoader the move follows, as upstream writes it.
    PRIVATE_ROOT = ("                    newPath = ApplicationLoader.applicationContext.getExternalFilesDir(null);\n"
                    '                    telegramPath = new File(newPath, "Telegram");\n'
                    "                } else {\n")

    def tree(self, root, names=patch.SAVE_FOLDER_NAMES):
        files = {}
        for rel, old, _, count in names:
            lines = [f"        x({old})\n"] * count
            if rel == "messenger/ImageLoader.java" and old == ', "Telegram");':
                lines[0] = self.PRIVATE_ROOT
            files[f"{patch.JAVA}/{rel}"] = files.get(f"{patch.JAVA}/{rel}", "") + "".join(lines)
        files[patch.IMAGE_LOADER] += "\n    @RequiresApi(api = Build.VERSION_CODES.LOLLIPOP)\n    private File getPublicStorageDir() {\n"
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        return patch.Tree(root)

    def test_names(self):
        # Each old name becomes the same name with Pluma's; the picker's recent list also
        # keeps looking into the old Download/Telegram.
        for rel, old, new, _ in patch.SAVE_FOLDER_NAMES:
            with self.subTest(old=old):
                self.assertIn('"Telegram', old)
                if "getName()" in old:
                    self.assertIn('file.getName().equals("Pluma") || file.getName().equals("Telegram")', new)
                else:
                    self.assertEqual(new, old.replace('"Telegram', '"Pluma'))
        # The cache folders that move are the four found by folder and file name only.
        self.assertEqual(patch.SAVE_FOLDER_CACHES, ("Images", "Video", "Audio", "Documents"))
        method = patch.SAVE_FOLDER_METHOD
        self.assertIn('String[] names = {"Images", "Video", "Audio", "Documents"};', method)
        self.assertIn("!to.exists() && !from.renameTo(to)", method)
        self.assertNotIn("delete", method)

    def test_applies(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaises(patch.PatchError):
                patch.verify_save_folders(tree)
            patch.save_folders(tree)
            patch.verify_save_folders(tree)
            loader = tree.read(patch.IMAGE_LOADER)
            self.assertIn('                    telegramPath = new File(newPath, "Pluma");\n'
                          '                    moveOldCacheFolders(new File(newPath, "Telegram"), telegramPath);\n', loader)
            self.assertIn('x("Pluma Stories")', loader)
            self.assertNotIn('"Telegram"', tree.read(f"{patch.JAVA}/messenger/MediaController.java"))
            # A second run finds no upstream name and writes nothing.
            before = {p: p.read_bytes() for p in pathlib.Path(d).rglob("*") if p.is_file()}
            with self.assertRaises(patch.PatchError):
                patch.save_folders(tree)
            self.assertEqual({p: p.read_bytes() for p in pathlib.Path(d).rglob("*") if p.is_file()}, before)

    def test_upstream_changed(self):
        # One more or one fewer place with a name stops the patch before anything is written.
        for i, (rel, old, new, count) in enumerate(patch.SAVE_FOLDER_NAMES):
            for n in (count - 1, count + 1):
                if n == 0 and rel == "messenger/ImageLoader.java" and old == ', "Telegram");':
                    continue
                names = tuple((r, o, w, n if j == i else c) for j, (r, o, w, c) in enumerate(patch.SAVE_FOLDER_NAMES))
                with self.subTest(old=old, count=n), tempfile.TemporaryDirectory() as d:
                    tree = self.tree(pathlib.Path(d), names)
                    before = {p: p.read_bytes() for p in pathlib.Path(d).rglob("*") if p.is_file()}
                    with self.assertRaisesRegex(patch.PatchError, "occurrences"):
                        patch.save_folders(tree)
                    self.assertEqual({p: p.read_bytes() for p in pathlib.Path(d).rglob("*") if p.is_file()}, before)
        # The anchor of the move changed.
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            tree.write(patch.IMAGE_LOADER, tree.read(patch.IMAGE_LOADER).replace("getExternalFilesDir(null);", "getFilesDir();"))
            with self.assertRaisesRegex(patch.PatchError, "occurrences"):
                patch.save_folders(tree)

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.save_folders(tree)
            # DAMAGE: a name taken back, a new place with Telegram's name, the move gone or doubled.
            for rel, old, new, _ in patch.SAVE_FOLDER_NAMES:
                rel = f"{patch.JAVA}/{rel}"
                text = tree.read(rel)
                for damaged in (text.replace(new, old, 1), text + 'x(new File(dir, "Telegram Backup"));\n'):
                    with self.subTest(file=rel, new=new):
                        tree.write(rel, damaged)
                        with self.assertRaises(patch.PatchError):
                            patch.verify_save_folders(tree)
                tree.write(rel, text)
            text = tree.read(patch.IMAGE_LOADER)
            for rel, old, new in patch.SAVE_FOLDER_EDITS:
                for damaged in (text.replace(new, old), text + new):
                    with self.subTest(edit=new[:60]):
                        tree.write(rel, damaged)
                        with self.assertRaises(patch.PatchError):
                            patch.verify_save_folders(tree)
            tree.write(patch.IMAGE_LOADER, text)
            patch.verify_save_folders(tree)

    @unittest.skipUnless((UPSTREAM / "TMessagesProj").is_dir(), "no ./upstream (ci/fetch-upstream.sh)")
    def test_real_upstream(self):
        rels = sorted({f"{patch.JAVA}/{rel}" for rel, _, _, _ in patch.SAVE_FOLDER_NAMES})
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            for rel in rels:
                (root / rel).parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(UPSTREAM / rel, root / rel)
            (root / "TMessagesProj").mkdir(exist_ok=True)
            tree = patch.Tree(root)
            original = {rel: tree.read(rel) for rel in rels}
            # Upstream names its folders Telegram in exactly these files and lines (the user
            # agent and the mini app API are other files); the third line of the picker is
            # the title of its folder, which brand renames (JAVA_NAMES).
            lines = {rel: sum(1 for l in original[rel].splitlines() if patch.JAVA_NAME_LITERAL.search(l)) for rel in rels}
            self.assertEqual({rel[len(patch.JAVA) + 1:]: n for rel, n in lines.items()},
                             {"messenger/AndroidUtilities.java": 1, "messenger/FilesMigrationService.java": 3,
                              "messenger/ImageLoader.java": 12, "messenger/MediaController.java": 11,
                              "messenger/SharedConfig.java": 3, "ui/Components/ChatAttachAlertDocumentLayout.java": 3})
            patch.save_folders(tree)
            for rel, old, new, count in patch.JAVA_NAMES:
                if f"{patch.JAVA}/{rel}" in original:
                    tree.replace(f"{patch.JAVA}/{rel}", old, new, count)
            patch.verify_save_folders(tree)
            # Nothing else changed: each file is upstream's once its edits are taken back.
            for rel in rels:
                text = tree.read(rel)
                for r, old, new in reversed(patch.SAVE_FOLDER_EDITS):
                    if r == rel:
                        text = text.replace(new, old)
                for r, old, new, _ in patch.SAVE_FOLDER_NAMES + tuple(patch.JAVA_NAMES):
                    if f"{patch.JAVA}/{r}" == rel:
                        text = text.replace(new, old)
                with self.subTest(file=rel):
                    self.assertEqual(text, original[rel])
            # The move comes before the root is made, on the branch of the app's own folder.
            loader = tree.read(patch.IMAGE_LOADER)
            self.assertLess(loader.index("moveOldCacheFolders(new File(newPath"), loader.index("telegramPath.mkdirs();"))
            self.assertLess(loader.index("if (Build.VERSION.SDK_INT >= 30) {"), loader.index("moveOldCacheFolders(new File(newPath"))


class PremiumColoursTest(unittest.TestCase):
    """Premium's gradient in the palette's sage."""

    # The premium keys as ThemeColors of 13.2.1 (7be672ea) defines them; test_real_upstream
    # checks the table against the checkout.
    PREMIUM_UPSTREAM = (
        ("premiumGradient0", "0xff4ACD43"),
        ("premiumGradient1", "0xff55A5FF"),
        ("premiumGradient2", "0xffA767FF"),
        ("premiumGradient3", "0xffDB5C9D"),
        ("premiumGradient4", "0xffF38926"),
        ("premiumGradientBackground1", "0xff55A5FF"),
        ("premiumGradientBackground2", "0xffA767FF"),
        ("premiumGradientBackground3", "0xffDB5C9D"),
        ("premiumGradientBackground4", "0xffF38926"),
        ("premiumGradientBackgroundOverlay", "Color.WHITE"),
        ("premiumStarGradient1", "0xffFFFFFF"),
        ("premiumStarGradient2", "0xffE3ECFA"),
        ("premiumCoinGradient1", "-15436801"),
        ("premiumCoinGradient2", "-4167942"),
        ("premiumStartSmallStarsColor", "ColorUtils.setAlphaComponent(Color.WHITE, 90)"),
        ("premiumStartSmallStarsColor2", "ColorUtils.setAlphaComponent(Color.WHITE, 90)"),
        ("premiumGradientBottomSheet1", "0xff5B9DE7"),
        ("premiumGradientBottomSheet2", "0xffAB87DD"),
        ("premiumGradientBottomSheet3", "0xffE794BE"),
    )
    # The shades of the palette (docs/tasks/017-rebranding.md of the server repository).
    PALETTE = {0xFF4F6E52, 0xFF5B7A5E, 0xFF6F8F72, 0xFF7FA082, 0xFF9DBB9F, 0xFFB2CEB4, 0xFFE3EAE2}

    def tree(self, root, table=None, theme_lines=None):
        """ThemeColors with the premium keys, a Theme.java that shifts nothing
        (Blue's accent arrays only) and the five theme files."""
        table = table or self.PREMIUM_UPSTREAM
        colors = ["public class ThemeColors {\n"]
        for key, value in table:
            colors.append(f"        defaultColors[key_{key}] = {value};\n")
        for key, _ in table:
            colors.append(f'        colorKeysMap.put(key_{key}, "{key}");\n')
        files = {patch.THEME_COLORS: "".join(colors) + "}\n", f"{patch.JAVA}/ui/ActionBar/Theme.java": "class Theme {}\n"}
        for asset, _, _ in patch.DEFAULT_THEMES.values():
            files[f"{patch.MAIN}/assets/{asset}"] = "actionBarDefault=-1\n"
        for asset, key, old, _ in theme_lines if theme_lines is not None else patch.PREMIUM_THEME_FILES:
            files[f"{patch.MAIN}/assets/{asset}"] += f"{key}={old}\nchats_name=-1\n"
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        return patch.Tree(root)

    def check(self, tree):
        # The theme model of the real Theme.java is test_real_upstream's; here the accent is the base.
        with unittest.mock.patch.object(patch, "theme_accent", return_value=(0xFF5890C5, 0xFF5890C5)):
            patch.verify_premium_colours(tree)

    def test_palette(self):
        # The main gradient runs along the palette's sage by hue, as on the other clients:
        # green and blue soft, pink and orange deep; blue, purple and pink are Desktop's and
        # Web K's buttons. Every colour the patch writes is one of the palette's shades, or
        # the sage grey of the lightness of Telegram's dark grey.
        self.assertEqual(patch.PREMIUM_RAMP, (0xFF9DBB9F, 0xFF7FA082, 0xFF6F8F72, 0xFF5B7A5E, 0xFF4F6E52))
        self.assertEqual(patch.PREMIUM_COLOURS["premiumGradient1"], 0xFF7FA082)
        self.assertEqual(patch.PREMIUM_COLOURS["premiumGradient3"], 0xFF5B7A5E)
        self.assertEqual(set(patch.PREMIUM_COLOURS.values()) - self.PALETTE, set())
        for asset, key, old, new in patch.PREMIUM_THEME_FILES:
            with self.subTest(asset=asset, key=key):
                if key.startswith("premiumGradientBackground"):
                    self.assertEqual(new, patch.call_neutral(old & 0xFFFFFFFF))
                else:
                    self.assertIn(new | 0xFF000000, self.PALETTE)
                    self.assertEqual(new >> 24, (old & 0xFFFFFFFF) >> 24)
        # Telegram's colours are all found by the check, Pluma's none.
        upstream = dict(self.PREMIUM_UPSTREAM)
        for key in patch.PREMIUM_COLOURS:
            with self.subTest(key=key):
                self.assertTrue(patch.telegram_call_colour(int(upstream[key], 0) & 0xFFFFFFFF))
                self.assertFalse(patch.telegram_call_colour(patch.PREMIUM_COLOURS[key]))
        for asset, key, old, new in patch.PREMIUM_THEME_FILES:
            self.assertFalse(patch.telegram_call_colour(new))
        # The keys kept are Telegram's white.
        self.assertEqual({upstream[k] for k in patch.PREMIUM_KEPT},
                         {"Color.WHITE", "0xffFFFFFF", "ColorUtils.setAlphaComponent(Color.WHITE, 90)"})

    def test_applies(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaises(patch.PatchError):
                self.check(tree)
            patch.premium_colours(tree)
            self.check(tree)
            colors = tree.read(patch.THEME_COLORS)
            self.assertIn("        defaultColors[key_premiumGradient1] = 0xFF7FA082;\n", colors)
            self.assertIn("        defaultColors[key_premiumStarGradient1] = 0xffFFFFFF;\n", colors)
            self.assertIn("\npremiumStarGradient1=-5058892\n", tree.read(f"{patch.MAIN}/assets/night.attheme"))
            # A second run finds no upstream colour and writes nothing.
            before = {p: p.read_bytes() for p in pathlib.Path(d).rglob("*") if p.is_file()}
            with self.assertRaises(patch.PatchError):
                patch.premium_colours(tree)
            self.assertEqual({p: p.read_bytes() for p in pathlib.Path(d).rglob("*") if p.is_file()}, before)

    def test_upstream_changed(self):
        # A new premium key, a key gone, a dark theme's value changed: nothing is written.
        cases = (
            ("new key", self.PREMIUM_UPSTREAM + (("premiumGradient5", "0xff55A5FF"),), None),
            ("key gone", self.PREMIUM_UPSTREAM[1:], None),
            ("theme value", None, patch.PREMIUM_THEME_FILES[:-1] + (patch.PREMIUM_THEME_FILES[-1][:2] + (-1,) + (0,),)),
        )
        for name, table, lines in cases:
            with self.subTest(name), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), table, lines)
                before = {p: p.read_bytes() for p in pathlib.Path(d).rglob("*") if p.is_file()}
                with self.assertRaises(patch.PatchError):
                    patch.premium_colours(tree)
                self.assertEqual({p: p.read_bytes() for p in pathlib.Path(d).rglob("*") if p.is_file()}, before)

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.premium_colours(tree)
            # DAMAGE: a default taken back, a dark theme's value taken back, a light theme
            # that sets Telegram's colour itself.
            colors = tree.read(patch.THEME_COLORS)
            for key, old in self.PREMIUM_UPSTREAM:
                if key in patch.PREMIUM_COLOURS:
                    with self.subTest(key=key):
                        tree.write(patch.THEME_COLORS, re.sub(rf"(defaultColors\[key_{key}\] = )[^;]+;",
                                                              lambda m: f"{m.group(1)}{old};", colors))
                        with self.assertRaises(patch.PatchError):
                            self.check(tree)
            tree.write(patch.THEME_COLORS, colors)
            for asset, key, old, new in patch.PREMIUM_THEME_FILES:
                rel = f"{patch.MAIN}/assets/{asset}"
                text = tree.read(rel)
                with self.subTest(asset=asset, key=key):
                    tree.write(rel, text.replace(f"\n{key}={patch._signed(new)}\n", f"\n{key}={old}\n"))
                    with self.assertRaises(patch.PatchError):
                        self.check(tree)
                tree.write(rel, text)
            rel = f"{patch.MAIN}/assets/day.attheme"
            text = tree.read(rel)
            tree.write(rel, text + "premiumGradientBottomSheet2=-5535779\n")
            with self.assertRaisesRegex(patch.PatchError, "day.attheme"):
                self.check(tree)
            tree.write(rel, text)
            self.check(tree)

    @unittest.skipUnless((UPSTREAM / "TMessagesProj").is_dir(), "no ./upstream (ci/fetch-upstream.sh)")
    def test_real_upstream(self):
        rels = [patch.THEME_COLORS, f"{patch.JAVA}/ui/ActionBar/Theme.java"] + [
            f"{patch.MAIN}/assets/{asset}" for asset, _, _ in patch.DEFAULT_THEMES.values()]
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            for rel in set(rels) | {rel for rel, _, _, _ in patch.BRAND_COLOURS}:
                (root / rel).parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(UPSTREAM / rel, root / rel)
            tree = patch.Tree(root)
            original = {rel: tree.read(rel) for rel in rels}
            # The table of this test is upstream's.
            self.assertEqual(re.findall(r"defaultColors\[key_(premium\w+)\] = ([^;]+);", original[patch.THEME_COLORS]),
                             list(self.PREMIUM_UPSTREAM))
            # No Java file but ThemeColors writes Telegram's premium colours itself.
            literals = re.compile("|".join(v[4:] for _, v in self.PREMIUM_UPSTREAM if v.startswith("0xff")
                                           and v != "0xffFFFFFF"), re.I)
            found = [p for p in sorted((UPSTREAM / patch.JAVA).rglob("*.java"))
                     if p.name != "ThemeColors.java" and literals.search(p.read_text(encoding="utf-8"))]
            self.assertEqual(found, [])
            # The model of the themes is the one of the patched Theme.java (brand).
            patch.brand_theme(tree)
            original = {rel: tree.read(rel) for rel in rels}
            with self.assertRaisesRegex(patch.PatchError, "is not the Premium colour"):
                patch.verify_premium_colours(tree)
            patch.premium_colours(tree)
            patch.verify_premium_colours(tree)
            # Nothing else changed.
            for rel in rels:
                text = tree.read(rel)
                if rel == patch.THEME_COLORS:
                    for key, old in self.PREMIUM_UPSTREAM:
                        text = re.sub(rf"(defaultColors\[key_{key}\] = )[^;]+;", lambda m: f"{m.group(1)}{old};", text)
                for asset, key, old, new in patch.PREMIUM_THEME_FILES:
                    if rel.endswith("/" + asset):
                        text = text.replace(f"\n{key}={patch._signed(new)}\n", f"\n{key}={old}\n")
                with self.subTest(file=rel):
                    self.assertEqual(text, original[rel])
            # DAMAGE on the real tree: upstream's defaults, or a dark theme file of upstream.
            patched = {rel: tree.read(rel) for rel in rels}
            for rel in rels[:1] + rels[-2:]:
                with self.subTest(damage=rel):
                    tree.write(rel, original[rel])
                    with self.assertRaises(patch.PatchError):
                        patch.verify_premium_colours(tree)
                    tree.write(rel, patched[rel])
            patch.verify_premium_colours(tree)


class BusinessTest(unittest.TestCase):
    """The Business rows are upstream's again; the ads switch of the screen is hidden."""

    # The places as upstream writes them, shortened around the anchors.
    PLACES = {
        patch.PREMIUM_PREVIEW: (patch.BUSINESS_EDITS[0][1]
                                + "            showAdsRow = rowCount++;\n            showAdsInfoRow = rowCount++;\n        }\n"),
        f"{patch.JAVA}/ui/LinkManager.java": ('        if ("business".equalsIgnoreCase(first)) {\n'
                                              + patch.BUSINESS_EDITS[1][1]
                                              + "            return true;\n        }\n"),
        f"{patch.JAVA}/ui/SettingsActivity.java": patch.BUSINESS_ROWS[0][1] + "        }\n",
        f"{patch.JAVA}/ui/ProfileActivity.java": patch.BUSINESS_ROWS[1][1] + "                }\n",
    }

    def tree(self, root, files=None):
        for rel, text in (files or self.PLACES).items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text("class X {\n" + text + "}\n", encoding="utf-8")
        return patch.Tree(root)

    def test_patch_and_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaisesRegex(patch.PatchError, "the Business edit of task 105 is not there"):
                patch.verify_business(tree)
            patch.business(tree)
            patch.verify_business(tree)
            self.assertIn("if (false && type == FEATURES_BUSINESS && getUserConfig().isPremium()) {",
                          tree.read(patch.PREMIUM_PREVIEW))
            self.assertNotIn("do-not-hide-ads", tree.read(f"{patch.JAVA}/ui/LinkManager.java"))
            # A second run finds no upstream text.
            with self.assertRaises(patch.PatchError):
                patch.business(tree)

    def test_upstream_changed(self):
        for i, (rel, old, _) in enumerate(patch.BUSINESS_EDITS):
            files = dict(self.PLACES)
            files[rel] = files[rel].replace(old, old.replace("(", "( ", 1))
            with self.subTest(edit=i), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), files)
                with self.assertRaisesRegex(patch.PatchError, "0 occurrences"):
                    patch.business(tree)

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.business(tree)
            # Each edit taken back.
            for rel, old, new in patch.BUSINESS_EDITS:
                patched = tree.read(rel)
                tree.write(rel, patched.replace(new, old))
                with self.subTest(edit=rel), self.assertRaisesRegex(patch.PatchError, "is not there"):
                    patch.verify_business(tree)
                tree.write(rel, patched)
            # A Business row hidden again, as task 071 did.
            for rel, row in patch.BUSINESS_ROWS:
                patched = tree.read(rel)
                tree.write(rel, patched.replace(row, row.replace("premiumFeaturesBlocked", "premiumPurchaseBlocked")
                                                .replace("first)) {", "first) && false) {")))
                with self.subTest(row=rel), self.assertRaisesRegex(patch.PatchError, "the Business row is not upstream's"):
                    patch.verify_business(tree)
                tree.write(rel, patched)
            # The switch set again somewhere else.
            patched = tree.read(patch.PREMIUM_PREVIEW)
            tree.write(patch.PREMIUM_PREVIEW, patched + "showAdsRow = rowCount++;\n")
            with self.assertRaisesRegex(patch.PatchError, "the ads switch is set elsewhere"):
                patch.verify_business(tree)
            tree.write(patch.PREMIUM_PREVIEW, patched)
            patch.verify_business(tree)

    @unittest.skipUnless((UPSTREAM / "TMessagesProj").is_dir(), "no ./upstream (ci/fetch-upstream.sh)")
    def test_real_upstream(self):
        rels = sorted({rel for rel, _, _ in patch.BUSINESS_EDITS} | {rel for rel, _ in patch.BUSINESS_ROWS}
                      | {rel for rel, _, _ in patch.PREMIUM_FOR_EVERYONE_EDITS} | {patch.TRANSCRIBE_CELL})
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            for rel in rels:
                (root / rel).parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(UPSTREAM / rel, root / rel)
            tree = patch.Tree(root)
            original = {rel: tree.read(rel) for rel in rels}
            # Upstream's rows are what the check expects, before and after task 071's edits.
            for rel, row in patch.BUSINESS_ROWS:
                self.assertEqual(original[rel].count(row), 1, rel)
            with self.assertRaisesRegex(patch.PatchError, "is not there"):
                patch.verify_business(tree)
            patch.premium_for_everyone(tree)
            patch.business(tree)
            patch.verify_premium_for_everyone(tree)
            patch.verify_business(tree)
            patched = {rel: tree.read(rel) for rel in rels}
            # The Business edits change nothing else.
            for rel in {rel for rel, _, _ in patch.BUSINESS_EDITS}:
                text = patched[rel]
                for r, old, new in patch.BUSINESS_EDITS + patch.PREMIUM_FOR_EVERYONE_EDITS:
                    if r == rel:
                        text = text.replace(new, old)
                with self.subTest(file=rel):
                    self.assertEqual(text, original[rel])
            # DAMAGE on the real tree: each edit taken back fails the check.
            for rel, old, new in patch.BUSINESS_EDITS:
                with self.subTest(damage=new.strip()[:60]):
                    tree.write(rel, patched[rel].replace(new, old))
                    with self.assertRaises(patch.PatchError):
                        patch.verify_business(tree)
                    tree.write(rel, patched[rel])
            patch.verify_business(tree)


class MapsTest(unittest.TestCase):
    """Maps on MapLibre with the server's tiles (task 112 of the server repository)."""

    KEY = '        <meta-data android:name="com.google.android.maps.v2.API_KEY" android:value="AIzaPlaceholder" />\n\n'

    # The upstream files, made of the texts the edits expect, the places the new file uses, the
    # manifests with the key and Google's provider.
    def tree(self, root, edits=patch.MAPS_EDITS, uses=patch.MAPS_USES, key=KEY):
        files = {}
        for rel, old, _ in edits:
            files[rel] = files.get(rel, "") + old + "x();\n"
        for rel, text in uses:
            files[rel] = files.get(rel, "") + text + "x();\n"
        for rel in patch.MAPS_KEY_MANIFESTS:
            files[rel] = "<application>\n" + key + "        <service />\n"
        files[patch.GOOGLE_MAPS_PROVIDER] = ("package org.telegram.messenger;\n"
                                             "import com.google.android.gms.maps.MapView;\n"
                                             "public class GoogleMapsProvider {}\n")
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        return patch.Tree(root)

    @staticmethod
    def damaged(text):
        """The text with a comment after its first letter: upstream changed that line."""
        i = len(text) - len(text.lstrip()) + 1
        return text[:i] + "/**/" + text[i:]

    def test_applies(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaisesRegex(patch.PatchError, "is not there"):
                patch.verify_maps(tree)
            patch.maps(tree)
            patch.verify_maps(tree)
            self.assertFalse((tree.root / patch.GOOGLE_MAPS_PROVIDER).exists())
            self.assertEqual(tree.read(patch.MAPS_PROVIDER_FILE), patch.MAPS_JAVA)
            self.assertIn("return new PlumaMapsProvider();", tree.read(patch.APPLICATION_LOADER))
            self.assertIn(patch.MAPLIBRE_DEPENDENCY, tree.read(patch.LIBRARY_GRADLE))
            self.assertNotIn("play-services-maps", tree.read(patch.LIBRARY_GRADLE))
            for rel in patch.MAPS_KEY_MANIFESTS:
                self.assertEqual(tree.read(rel), "<application>\n        <service />\n", rel)
            # A second run stops before it writes anything twice.
            with self.assertRaisesRegex(patch.PatchError, "already there"):
                patch.maps(tree)

    def test_upstream_changed(self):
        # DAMAGE: each anchor of the edits (the provider's factory, the app config, the map type
        # buttons, the dependency, the R8 rules) and each place the new file uses, changed in
        # upstream, stops the patch with the file's name before anything is written.
        for i, (rel, old, new) in enumerate(patch.MAPS_EDITS):
            edits = [e if j != i else (rel, self.damaged(old), new) for j, e in enumerate(patch.MAPS_EDITS)]
            with self.subTest(edit=new.strip().splitlines()[-1][:60]), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), edits)
                with self.assertRaisesRegex(patch.PatchError, re.escape(rel) + ": 0 occurrences"):
                    patch.maps(tree)
                self.assertFalse((tree.root / patch.MAPS_PROVIDER_FILE).exists())
                self.assertTrue((tree.root / patch.GOOGLE_MAPS_PROVIDER).exists())
        for i, (rel, text) in enumerate(patch.MAPS_USES):
            uses = [u if j != i else (rel, self.damaged(text)) for j, u in enumerate(patch.MAPS_USES)]
            with self.subTest(uses=text.strip()[:60]), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), uses=uses)
                with self.assertRaisesRegex(patch.PatchError, re.escape(rel) + ": 0 occurrences"):
                    patch.maps(tree)
        # A manifest without the key, or with it twice; Google's provider gone; an anchor upstream has twice.
        for key, found in (("", 0), (self.KEY * 2, 2)):
            with self.subTest(keys=found), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), key=key)
                with self.assertRaisesRegex(patch.PatchError, f"{found} keys for Google's maps"):
                    patch.maps(tree)
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            (tree.root / patch.GOOGLE_MAPS_PROVIDER).unlink()
            with self.assertRaisesRegex(patch.PatchError, "upstream changed its maps"):
                patch.maps(tree)
        rel, old, _ = patch.MAPS_EDITS[2]
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            tree.write(rel, tree.read(rel) + old)
            with self.assertRaisesRegex(patch.PatchError, "2 occurrences"):
                patch.maps(tree)
        # Upstream ships verification metadata of its own: it would be overwritten.
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            (tree.root / "gradle").mkdir()
            tree.write(patch.VERIFICATION_METADATA, "<verification-metadata/>\n")
            with self.assertRaisesRegex(patch.PatchError, "already there"):
                patch.maps(tree)

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.maps(tree)
            # DAMAGE: each edit taken back, or written twice, fails the check.
            for rel, old, new in patch.MAPS_EDITS:
                patched = tree.read(rel)
                for damaged in (patched.replace(new, old), patched + new):
                    tree.write(rel, damaged)
                    with self.subTest(edit=new.strip().splitlines()[-1][:60]), self.assertRaises(patch.PatchError):
                        patch.verify_maps(tree)
                tree.write(rel, patched)
            patch.verify_maps(tree)
            # The provider or the checksums changed, or gone.
            for rel, ok in ((patch.MAPS_PROVIDER_FILE, patch.MAPS_JAVA),
                            (patch.VERIFICATION_METADATA, patch.maps_verification_metadata())):
                for damaged in (ok.replace("13.7.1", "13.7.2") if "13.7.1" in ok else ok.replace("MAX_ZOOM = 20", "MAX_ZOOM = 21"),
                                ok + "\n"):
                    self.assertNotEqual(damaged, ok)
                    tree.write(rel, damaged)
                    with self.subTest(file=rel), self.assertRaisesRegex(patch.PatchError, "not the"):
                        patch.verify_maps(tree)
                (tree.root / rel).unlink()
                with self.subTest(gone=rel), self.assertRaisesRegex(patch.PatchError, "not the"):
                    patch.verify_maps(tree)
                tree.write(rel, ok)
            patch.verify_maps(tree)
            # Google's provider back, the key back in any manifest, a source on Google's maps.
            tree.write(patch.GOOGLE_MAPS_PROVIDER, "class GoogleMapsProvider {}\n")
            with self.assertRaisesRegex(patch.PatchError, "Google's provider is still there"):
                patch.verify_maps(tree)
            (tree.root / patch.GOOGLE_MAPS_PROVIDER).unlink()
            manifest = "TMessagesProj/src/main/AndroidManifest.xml"
            tree.write(manifest, self.KEY)
            with self.assertRaisesRegex(patch.PatchError, "the key for Google's maps is still there"):
                patch.verify_maps(tree)
            (tree.root / manifest).unlink()
            source = "TMessagesProj_App/src/main/java/org/telegram/messenger/Other.java"
            (tree.root / source).parent.mkdir(parents=True)
            for text in ("import com.google.android.gms.maps.MapView;\n", "new GoogleMapsProvider();\n"):
                tree.write(source, text)
                with self.subTest(source=text), self.assertRaisesRegex(patch.PatchError, "Google's maps are still used"):
                    patch.verify_maps(tree)
            (tree.root / source).unlink()
            gradle = tree.read(patch.LIBRARY_GRADLE)
            tree.write(patch.LIBRARY_GRADLE, gradle + "    implementation 'com.google.android.gms:play-services-maps:19.2.0'\n")
            with self.assertRaisesRegex(patch.PatchError, "the maps are not MapLibre's"):
                patch.verify_maps(tree)
            tree.write(patch.LIBRARY_GRADLE, gradle)
            patch.verify_maps(tree)

    def test_contract(self):
        # The provider follows the brief of task 112 ("Android: PlumaMapsProvider").
        java = patch.MAPS_JAVA
        for line in (
            "public class PlumaMapsProvider implements IMapsProvider {",
            'return new PlumaMapView(context, base + "/styles/" + language);',
            'return styleBase + (dark ? "-dark" : "") + "/style.json";',
            "return new PlumaMapStyle(resId == R.raw.mapstyle_night);",
            "config.plumaMapsUrl.get();",
            "config.plumaMapsStyles.get();",
            '|| !url.startsWith("https://") || url.endsWith("/")',
            "|| url.indexOf('?') >= 0 || url.indexOf('#') >= 0) {",
            'private static final Set<String> RUSSIAN_LABELS = new HashSet<>(Arrays.asList("be", "kk", "ky", "tg", "uz", "hy", "az"));',
            "styleLanguage(LocaleController.getLocaleStringIso639(), mapsStyles())",
            "return ApplicationLoader.applicationContext.getPackageName();",
            ".textureMode(true)",
            ".compassEnabled(false)",
            ".logoEnabled(false)",
            ".attributionEnabled(true);",
            "private static final double MAX_ZOOM = 20;",
            "Logger.setVerbosity(Logger.NONE);",
            "MapLibre.getInstance(context.getApplicationContext());",
            "case MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE:",
            "outReason = OnCameraMoveStartedListener.REASON_GESTURE;",
            "LocationEngineDefault.INSTANCE.getDefaultLocationEngine(context);",
            # Bounds before the first layout wait for it instead of being fitted to a map of no size.
            "if (camera.bounds && (view.getWidth() == 0 || view.getHeight() == 0)) {",
            "map.onLayout();",
        ):
            with self.subTest(line=line):
                self.assertEqual(java.count(line), 1)
        # MapLibre's views are made on the main thread only, once; the screens' warm-up call off it does nothing.
        self.assertIn("created || destroyed || Looper.myLooper() != Looper.getMainLooper()", java)
        # No map without the server's address: the callback of getMapAsync never comes.
        self.assertIn("if (mapView == null || destroyed) {\n                return;\n            }\n            mapView.getMapAsync(", java)
        # Satellite and hybrid do nothing; the deprecated annotations of MapLibre are not used.
        self.assertIn("public void setMapType(int mapType) {\n        }\n", java)
        for gone in (".addMarker(", ".addPolygon(", ".addPolyline(", "Telegram", "GoogleMapsProvider", "gms.maps"):
            with self.subTest(gone=gone):
                self.assertNotIn(gone, java)
        # Logs carry no address, key or place.
        logs = re.findall(r"FileLog\.\w\((.*)\);", java)
        self.assertTrue(logs)
        for log in logs:
            with self.subTest(log=log):
                self.assertRegex(log, r"^(e|exception)$")
        # The checksums: every MapLibre artifact of the library and its MapLibre dependencies, SHA-256 each,
        # and every other group trusted as upstream resolves it.
        meta = patch.maps_verification_metadata()
        names = [name for name, _, _ in patch.MAPS_ARTIFACTS]
        self.assertEqual(names, ["android-sdk-opengl", "android-sdk-geojson", "android-sdk-turf", "maplibre-android-gestures"])
        for name, version, files in patch.MAPS_ARTIFACTS:
            kinds = {f.rsplit(".", 1)[1] for f, _ in files}
            self.assertTrue({"pom", "module"} <= kinds and kinds & {"aar", "jar"}, name)
            for file, sha in files:
                self.assertTrue(file.startswith(f"{name}-{version}"), file)
                self.assertRegex(sha, r"^[0-9a-f]{64}$")
                self.assertEqual(meta.count(f'<sha256 value="{sha}"'), 1)
        trust = re.search(r'<trust group="([^"]+)" regex="true"/>', meta).group(1)
        for group, trusted in (("org.maplibre.gl", False), ("com.google.android.gms", True), ("org.jetbrains.kotlin", True),
                               ("com.squareup.okhttp3", True), ("androidx.fragment", True)):
            with self.subTest(group=group):
                self.assertEqual(re.fullmatch(trust, group) is not None, trusted)
        self.assertEqual(meta.count("<trust "), 1)
        import xml.dom.minidom
        xml.dom.minidom.parseString(meta)
        # The dependency is the OpenGL ES build pinned in the checksums.
        self.assertEqual(patch.MAPLIBRE_DEPENDENCY, f"    implementation '{patch.MAPS_GROUP}:android-sdk-opengl:13.7.1'\n")

    @unittest.skipUnless((UPSTREAM / "TMessagesProj").is_dir(), "no ./upstream (ci/fetch-upstream.sh)")
    def test_real_upstream(self):
        rels = sorted({rel for rel, _, _ in patch.MAPS_EDITS} | {rel for rel, _ in patch.MAPS_USES}
                      | set(patch.MAPS_KEY_MANIFESTS) | {patch.GOOGLE_MAPS_PROVIDER})
        self.assertFalse((UPSTREAM / patch.MAPS_PROVIDER_FILE).exists())
        self.assertFalse((UPSTREAM / patch.VERIFICATION_METADATA).exists())
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            for rel in rels:
                (root / rel).parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(UPSTREAM / rel, root / rel)
            tree = patch.Tree(root)
            original = {rel: tree.read(rel) for rel in rels}
            with self.assertRaisesRegex(patch.PatchError, "is not there"):
                patch.verify_maps(tree)
            patch.maps(tree)
            patch.verify_maps(tree)
            # Nothing else changed: each file is upstream's once its edits are taken back; a manifest
            # lost only the key's line and the empty line after it.
            for rel in rels:
                if rel == patch.GOOGLE_MAPS_PROVIDER:
                    continue
                text = tree.read(rel)
                for r, old, new in patch.MAPS_EDITS:
                    if r == rel:
                        self.assertEqual(text.count(new), 1, f"{rel}: {new[:60]!r}")
                        text = text.replace(new, old)
                if rel in patch.MAPS_KEY_MANIFESTS:
                    self.assertEqual(text, patch.MAPS_KEY_LINE.sub("", original[rel]), rel)
                    self.assertEqual(len(original[rel]) - len(text), len(patch.MAPS_KEY_LINE.search(original[rel]).group(0)))
                    continue
                with self.subTest(file=rel):
                    self.assertEqual(text, original[rel])
            # Upstream's maps are Google's in GoogleMapsProvider only, and the interface is the one the provider implements.
            upstream_java = original[patch.GOOGLE_MAPS_PROVIDER]
            self.assertIn("public class GoogleMapsProvider implements IMapsProvider {", upstream_java)
            self.assertEqual(original[patch.LIBRARY_GRADLE].count("play-services-maps"), 1)
            # DAMAGE on the real tree: each edit taken back fails the check.
            patched = {rel: tree.read(rel) for rel in rels if rel != patch.GOOGLE_MAPS_PROVIDER}
            for rel, old, new in patch.MAPS_EDITS:
                with self.subTest(damage=new.strip().splitlines()[-1][:60]):
                    tree.write(rel, patched[rel].replace(new, old))
                    with self.assertRaises(patch.PatchError):
                        patch.verify_maps(tree)
                    tree.write(rel, patched[rel])
            for rel in patch.MAPS_KEY_MANIFESTS:
                with self.subTest(damage=rel):
                    tree.write(rel, original[rel])
                    with self.assertRaisesRegex(patch.PatchError, "the key for Google's maps is still there"):
                        patch.verify_maps(tree)
                    tree.write(rel, patched[rel])
            patch.verify_maps(tree)

    @unittest.skipUnless((UPSTREAM / "TMessagesProj").is_dir(), "no ./upstream (ci/fetch-upstream.sh)")
    def test_no_other_google_maps(self):
        # Upstream names Google's maps nowhere else in the modules Pluma builds.
        for module in ("TMessagesProj/src", "TMessagesProj_App/src"):
            for p in sorted((UPSTREAM / module).rglob("*.java")):
                if p.name == "GoogleMapsProvider.java":
                    continue
                text = p.read_text(encoding="utf-8", errors="replace")
                rel = p.relative_to(UPSTREAM).as_posix()
                if patch.GOOGLE_MAPS_PACKAGE in text or "GoogleMapsProvider" in text:
                    self.assertEqual(rel, patch.APPLICATION_LOADER)
                    self.assertEqual(text.count("GoogleMapsProvider"), 1)


class UiTextsTest(unittest.TestCase):
    """The texts the code writes are keys of the language pack."""

    FOLDERS = ("values", "values-ar", "values-de", "values-es", "values-it", "values-ko", "values-nl",
               "values-pt-rBR", "values-ru", "values-uk")
    CONTACTS = "messenger/ContactsController.java"

    def tree(self, root, edits=patch.UI_TEXT_EDITS):
        files = {f"{patch.JAVA}/{self.CONTACTS}": "".join(
            f"x({new});\n" for rel, old, new, _ in patch.JAVA_NAMES if rel == self.CONTACTS)}
        for rel, old, _ in edits:
            files[rel] = files.get(rel, "") + old + "\nx();\n"
        for folder in self.FOLDERS:
            files[f"{patch.RES}/{folder}/strings.xml"] = '<resources>\n    <string name="A">a</string>\n</resources>\n'
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        return patch.Tree(root)

    def test_texts(self):
        # Every key in every bundled language, as resource text, naming Pluma and not Telegram;
        # the English of the audio error is Telegram's own.
        for key, texts in patch.UI_TEXTS.items():
            self.assertEqual(set(texts), set(self.FOLDERS), key)
            self.assertTrue(key.startswith("Pluma"), key)
            for folder, text in texts.items():
                with self.subTest(key=key, folder=folder):
                    self.assertTrue(patch.valid_resource_text(text), text)
                    self.assertNotRegex(text, r"(?i)telegram|телеграм")
                    if key.startswith("PlumaContact"):
                        self.assertIn("Pluma", text)
        self.assertEqual(patch.UI_TEXTS["PlumaCallAudioError"]["values"], "Error initializing audio hardware")
        # The actions of a contact are the keys, not literals.
        names = {old: new for rel, old, new, _ in patch.JAVA_NAMES if rel == self.CONTACTS}
        self.assertEqual(set(names.values()), {f"LocaleController.getString(R.string.{k})" for k in
                                               ("PlumaContactProfile", "PlumaContactVoiceCall", "PlumaContactVideoCall")})
        self.assertEqual({key for _, key in patch.UI_TEXT_USES} - {"FolderLinkShareButton"}, set(patch.UI_TEXTS))

    def test_applies(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaises(patch.PatchError):
                patch.verify_ui_texts(tree)
            patch.ui_texts(tree)
            patch.verify_ui_texts(tree)
            self.assertIn("showErrorDialog(LocaleController.getString(R.string.PlumaCallAudioError));",
                          tree.read(f"{patch.JAVA}/ui/VoIPFragment.java"))
            self.assertIn('    <string name="PlumaContactVoiceCall">Голосовой звонок Pluma</string>\n',
                          tree.read(f"{patch.RES}/values-ru/strings.xml"))
            # A second run finds no upstream text and writes nothing.
            before = {p: p.read_bytes() for p in pathlib.Path(d).rglob("*") if p.is_file()}
            with self.assertRaises(patch.PatchError):
                patch.ui_texts(tree)
            self.assertEqual({p: p.read_bytes() for p in pathlib.Path(d).rglob("*") if p.is_file()}, before)

    def test_upstream_changed(self):
        for i, (rel, old, _) in enumerate(patch.UI_TEXT_EDITS):
            changed = old.replace("(", "( ", 1)
            edits = [(r, changed if j == i else o, n) for j, (r, o, n) in enumerate(patch.UI_TEXT_EDITS)]
            with self.subTest(edit=i), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), edits)
                before = tree.read(rel)
                with self.assertRaisesRegex(patch.PatchError, "occurrences"):
                    patch.ui_texts(tree)
                self.assertEqual(tree.read(rel), before)
        # A key upstream already has, and a bundled language without the texts.
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            rel = f"{patch.RES}/values-de/strings.xml"
            tree.write(rel, tree.read(rel).replace("</resources>", '<string name="PlumaContactProfile">x</string>\n</resources>'))
            with self.assertRaisesRegex(patch.PatchError, "upstream has a string PlumaContactProfile"):
                patch.ui_texts(tree)
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            (pathlib.Path(d) / patch.RES / "values-fr").mkdir()
            (pathlib.Path(d) / patch.RES / "values-fr/strings.xml").write_text("<resources>\n</resources>\n")
            with self.assertRaisesRegex(patch.PatchError, "values-fr"):
                patch.ui_texts(tree)

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.ui_texts(tree)
            # DAMAGE: an edit taken back, a key used twice, a text missing or changed in a language.
            for rel, old, new in patch.UI_TEXT_EDITS:
                text = tree.read(rel)
                for damaged in (text.replace(new, old), text + new):
                    with self.subTest(file=rel):
                        tree.write(rel, damaged)
                        with self.assertRaises(patch.PatchError):
                            patch.verify_ui_texts(tree)
                tree.write(rel, text)
            contacts = f"{patch.JAVA}/{self.CONTACTS}"
            text = tree.read(contacts)
            tree.write(contacts, text.replace("R.string.PlumaContactVideoCall", "R.string.PlumaContactVoiceCall"))
            with self.assertRaisesRegex(patch.PatchError, "PlumaContact"):
                patch.verify_ui_texts(tree)
            tree.write(contacts, text)
            rel = f"{patch.RES}/values-ko/strings.xml"
            xml = tree.read(rel)
            for damaged in (xml.replace(patch._ui_text_line("PlumaCallAudioError", "values-ko"), ""),
                            xml.replace("Pluma 프로필", "Pluma")):
                tree.write(rel, damaged)
                with self.assertRaisesRegex(patch.PatchError, "values-ko"):
                    patch.verify_ui_texts(tree)
            tree.write(rel, xml)
            patch.verify_ui_texts(tree)

    @unittest.skipUnless((UPSTREAM / "TMessagesProj").is_dir(), "no ./upstream (ci/fetch-upstream.sh)")
    def test_real_upstream(self):
        rels = [f"{patch.JAVA}/{self.CONTACTS}"] + [rel for rel, _, _ in patch.UI_TEXT_EDITS]
        rels += [str(p.relative_to(UPSTREAM)) for p in sorted((UPSTREAM / patch.RES).glob("values*/strings.xml"))]
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            for rel in rels:
                (root / rel).parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(UPSTREAM / rel, root / rel)
            tree = patch.Tree(root)
            for rel, old, new, count in patch.JAVA_NAMES:
                if rel == self.CONTACTS:
                    tree.replace(f"{patch.JAVA}/{rel}", old, new, count)
            patch.ui_texts(tree)
            patch.verify_ui_texts(tree)
            # The button's key is upstream's, with its English text.
            self.assertIn('<string name="FolderLinkShareButton">Create Invite Link</string>',
                          tree.read(f"{patch.RES}/values/strings.xml"))
            # No English literal is left at these places.
            for rel, old, _ in patch.UI_TEXT_EDITS:
                self.assertNotIn(old, tree.read(rel))
            self.assertNotRegex(tree.read(f"{patch.JAVA}/{self.CONTACTS}"), r'DATA2, "')


class BundledStringsTest(unittest.TestCase):
    # The login screen uses a string, a plural and a button; the intro and the
    # country list use nothing; English has every string, Russian none.
    LOGIN = ('getString(R.string.SentSmsCode, phone);\n'
             'LocaleController.formatPluralString("Hours", 2);\n'
             'getString("DebugSendLogs");\n'
             'preferences.getString("phone", null);\n')
    ENGLISH = {"SentSmsCode": "We sent a code to **%1$s**.", "Hours_one": "%1$d hour", "Hours_other": "%1$d hours",
               "DebugSendLogs": "Send Logs", "AllowReadCall": "Please allow Pluma to receive calls.",
               "PermissionOpenSettings": "Settings", **{key: key for key in patch.BUNDLED_BUTTONS}}
    RUSSIAN = {"SentSmsCode": "Мы отправили код на **%1$s**.", "Hours_one": "%1$d час", "Hours_few": "%1$d часа",
               "Hours_many": "%1$d часов", "Hours_other": "%1$d часа", "AllowReadCall": "Разрешите Pluma принимать звонки.",
               "PermissionOpenSettings": "Настройки", **{key: key.upper() for key in patch.BUNDLED_BUTTONS}}

    def tree(self, root, data=None):
        files = {f"{patch.JAVA}/{patch.BUNDLED_CLASSES[0]}": self.LOGIN}
        files.update((f"{patch.JAVA}/{rel}", "") for rel in patch.BUNDLED_CLASSES[1:])
        for folder in patch.STRING_RENAMES:
            strings = self.ENGLISH if folder == "values" else {}
            files[f"{patch.RES}/{folder}/strings.xml"] = (
                "<resources>\n" + "".join(f'    <string name="{k}">{v}</string>\n' for k, v in strings.items())
                + "</resources>\n")
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        strings = root / "ci-strings"
        strings.mkdir()
        for folder in patch.STRING_RENAMES:
            if folder != "values":
                texts = self.RUSSIAN if data is None else data
                (strings / f"{folder}.json").write_text(json.dumps(dict(sorted(texts.items())), ensure_ascii=False))
        return patch.Tree(root), strings

    def run_step(self, root, data=None, before=None):
        tree, strings = self.tree(root, data)
        if before:
            before(tree)
        with unittest.mock.patch.object(patch, "BUNDLED_STRINGS", strings):
            patch.bundled_strings(tree)
            patch.verify_bundled_strings(tree)
        return tree, strings

    def test_adds_missing_strings(self):
        with tempfile.TemporaryDirectory() as d:
            tree, strings = self.run_step(pathlib.Path(d))
            ru = tree.read(f"{patch.RES}/values-ru/strings.xml")
            self.assertIn('    <string name="Hours_many">%1$d часов</string>\n', ru)
            self.assertIn('    <string name="OK">OK</string>\n', ru)
            self.assertNotIn("DebugSendLogs", ru)
            self.assertEqual(tree.read(f"{patch.RES}/values/strings.xml").count("<string "), len(self.ENGLISH))
            # A second run adds nothing twice: the strings are there now.
            with unittest.mock.patch.object(patch, "BUNDLED_STRINGS", strings):
                with self.assertRaisesRegex(patch.PatchError, "the file has or the screens do not use"):
                    patch.bundled_strings(tree)
                patch.verify_bundled_strings(tree)
            self.assertEqual(tree.read(f"{patch.RES}/values-ru/strings.xml"), ru)

    def test_data_must_match_the_screens(self):
        with tempfile.TemporaryDirectory() as d:
            data = {k: v for k, v in self.RUSSIAN.items() if k != "AllowReadCall"}
            with self.assertRaisesRegex(patch.PatchError, r"lacks \['AllowReadCall'\]"):
                self.run_step(pathlib.Path(d), data)
        with tempfile.TemporaryDirectory() as d:
            with self.assertRaisesRegex(patch.PatchError, r"has \['DebugSendLogs'\]"):
                self.run_step(pathlib.Path(d), {**self.RUSSIAN, "DebugSendLogs": "Отправить логи"})

    def test_upstream_bundles_a_string(self):
        def bundle(tree):
            rel = f"{patch.RES}/values-uk/strings.xml"
            tree.replace(rel, "</resources>", '    <string name="Hours_one">%1$d година</string>\n</resources>')
        with tempfile.TemporaryDirectory() as d:
            with self.assertRaisesRegex(patch.PatchError, r"values-uk/strings.xml: .*has \['Hours'\]"):
                self.run_step(pathlib.Path(d), before=bundle)

    def test_arguments_and_text_are_checked(self):
        for name, text, error in (("SentSmsCode", "Код на **%1$s**, %2$s", "arguments"),
                                  ("SentSmsCode", "Код на **%1$d**", "arguments"),
                                  ("Hours_few", "%1$s часа", "arguments"),
                                  ("OK", "Л'", "not resource text"),
                                  ("OK", "ОК ", "not resource text"),
                                  ("OK", "a\\b", "not resource text")):
            with self.subTest(name=name, text=text), tempfile.TemporaryDirectory() as d:
                with self.assertRaisesRegex(patch.PatchError, error):
                    self.run_step(pathlib.Path(d), {**self.RUSSIAN, name: text})
        # A translation may leave out an argument, as Telegram's SMSFee1TextCountry does.
        with tempfile.TemporaryDirectory() as d:
            self.run_step(pathlib.Path(d), {**self.RUSSIAN, "SentSmsCode": "Мы отправили код."})
        with tempfile.TemporaryDirectory() as d:
            with self.assertRaisesRegex(patch.PatchError, "no _other form"):
                self.run_step(pathlib.Path(d), {k: v for k, v in self.RUSSIAN.items() if k != "Hours_other"})

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree, strings = self.run_step(pathlib.Path(d))
            rel = f"{patch.RES}/values-nl/strings.xml"
            xml = tree.read(rel)
            with unittest.mock.patch.object(patch, "BUNDLED_STRINGS", strings):
                for damaged in (xml.replace(">%1$d часов<", ">%1$d uur<"),
                                xml.replace("</resources>", '    <string name="OK">OK</string>\n</resources>')):
                    tree.write(rel, damaged)
                    with self.assertRaisesRegex(patch.PatchError, "OK|Hours_many"):
                        patch.verify_bundled_strings(tree)
                tree.write(rel, xml)
                patch.verify_bundled_strings(tree)

    def test_resource_text(self):
        # What the build makes of the text (TelegramStringsTask.normalizeXmlString
        # after the XML parser) is the string of the pack, without the spaces at its ends.
        def built(text):
            text = text.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
            return text.replace("\\n", "\n").replace("\\", "")
        for value in ("Tap Settings > Battery & \"Allow\"", "It's <b>\n\nnext", "@name", "?", " Подтвердить ",
                      "Volver a poner el código  >"):
            with self.subTest(value=value):
                text = patch.resource_text(value)
                self.assertTrue(patch.valid_resource_text(text), text)
                self.assertEqual(built(text), value.strip())
        with self.assertRaisesRegex(patch.PatchError, "backslash"):
            patch.resource_text("C:\\")

    def test_data(self):
        data = patch.bundled_data()
        self.assertEqual(set(data), set(patch.STRING_RENAMES) - {"values"})
        for folder, texts in data.items():
            for name, text in texts.items():
                with self.subTest(folder=folder, name=name):
                    self.assertTrue(patch.valid_resource_text(text), text)
                    self.assertIsNone(patch.TELEGRAM_WORD.search(text))
                    self.assertIsNone(re.search("|".join(patch.LOCAL_NAMES), text))
                    self.assertIsNone(re.search(r"(?i)telegram|телеграм|t\.me/", text))
                    self.assertNotIn(name, patch.BUNDLED_EXCLUDED)
        for name in ("OK", "Cancel", "Continue", "Done", "AllowReadCall", "AllowFillNumber",
                     "PermissionOpenSettings", "Hours_few", "Hours_many"):
            self.assertIn(name, data["values-ru"])

    @unittest.skipUnless((UPSTREAM / "TMessagesProj").is_dir(), "no ./upstream (ci/fetch-upstream.sh)")
    def test_upstream(self):
        # Every bundled language of the upstream gets every string of the
        # screens it lacks, with the arguments of English.
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            for rel in patch.BUNDLED_CLASSES:
                (root / patch.JAVA / rel).parent.mkdir(parents=True, exist_ok=True)
                shutil.copy(UPSTREAM / patch.JAVA / rel, root / patch.JAVA / rel)
            for p in sorted((UPSTREAM / patch.RES).glob("values*/strings.xml")):
                (root / patch.RES / p.parent.name).mkdir(parents=True)
                shutil.copy(p, root / patch.RES / p.parent.name / "strings.xml")
            shutil.copytree(UPSTREAM / patch.RES / "xml", root / patch.RES / "xml")
            tree = patch.Tree(root)
            patch.bundled_strings(tree)
            patch.verify_bundled_strings(tree)
            english = dict(patch.STRING_ELEMENT.findall(tree.read(f"{patch.RES}/values/strings.xml")))
            scope = patch.bundled_scope(tree, english)
            # The texts the system reads from the resources alone: the account's
            # settings item and the descriptions of the widgets.
            for key in ("AccountSettings", "EditWidgetChatsInfo", "EditWidgetContactsInfo"):
                self.assertIn(key, scope)
            for folder in patch.bundled_data():
                with self.subTest(folder=folder):
                    names = {k for k, _ in patch.STRING_ELEMENT.findall(tree.read(f"{patch.RES}/{folder}/strings.xml"))}
                    for key, plural in scope.items():
                        self.assertIn(f"{key}_other" if plural else key, names)


class VoiceColoursTest(unittest.TestCase):
    """The light around the voice field in the palette's sage (task 121)."""

    def tree(self, root):
        files = {}
        for rel, old, _ in patch.VOICE_COLOUR_EDITS:
            files[rel] = files.get(rel, "") + old + "x();\n"
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        (root / "TMessagesProj").mkdir(exist_ok=True)
        return patch.Tree(root)

    def test_edits(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaisesRegex(patch.PatchError, "is not there"):
                patch.verify_voice_colours(tree)
            patch.voice_colours(tree)
            patch.verify_voice_colours(tree)
            for rel, old, new in patch.VOICE_COLOUR_EDITS:
                patched = tree.read(rel)
                tree.write(rel, patched.replace(new, old))
                with self.subTest(file=rel), self.assertRaisesRegex(patch.PatchError, "is not there"):
                    patch.verify_voice_colours(tree)
                tree.write(rel, patched)
            self.assertNotIn("0xFF2F6BFF", tree.read(f"{patch.UI}/Components/voice/VoiceRimWaves.java"))

    def test_the_accents_are_pale(self):
        # The send colour of the light and of the dark themes, which the rule of the edits must take.
        for colour in (0xFF5B7A5E, 0xFF9DBB9F):
            self.assertLess(patch._hsv(colour)[1], 0.3)


class FeatureDefaultsTest(unittest.TestCase):
    """News only by the server's config; voice messages recognized on the device by default (task 121)."""

    def tree(self, root, edits=patch.FEATURE_DEFAULT_EDITS):
        files = {patch.MESSAGES_CONTROLLER: "final String v = config.newsFeed.get();\n"}
        for rel, old, _ in edits:
            files[rel] = files.get(rel, "") + old + "x();\n"
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        return patch.Tree(root)

    def test_edits(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaisesRegex(patch.PatchError, "is not there"):
                patch.verify_feature_defaults(tree)
            patch.feature_defaults(tree)
            patch.verify_feature_defaults(tree)
            self.assertIn('.name("news_feed").defaultValue("disabled")', tree.read(patch.APP_GLOBAL_CONFIG))
            with self.assertRaises(patch.PatchError):
                patch.feature_defaults(tree)
            for rel, old, new in patch.FEATURE_DEFAULT_EDITS:
                patched = tree.read(rel)
                tree.write(rel, patched.replace(new, old))
                with self.subTest(file=rel), self.assertRaisesRegex(patch.PatchError, "is not there"):
                    patch.verify_feature_defaults(tree)
                tree.write(rel, patched)

    def test_one_switch(self):
        # A second place that reads the key could show News past the server's switch.
        for rel in (f"{patch.JAVA}/ui/MainTabsActivity.java", patch.MESSAGES_CONTROLLER):
            with self.subTest(file=rel), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d))
                patch.feature_defaults(tree)
                path = tree.root / rel
                text = path.read_text(encoding="utf-8") if path.exists() else ""
                path.write_text(text + "if (!config.newsFeed.get().isEmpty()) {}\n", encoding="utf-8")
                with self.assertRaisesRegex(patch.PatchError, "the News switch"):
                    patch.verify_feature_defaults(tree)


class SpeechLanguageTest(unittest.TestCase):
    """The language of a recorded message: the person's own first, another only on a sure verdict (task 127)."""

    def tree(self, root):
        files = {}
        for rel, old, _ in patch.SPEECH_LANGUAGE_EDITS:
            files[rel] = files.get(rel, "") + old + "x();\n"
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        return patch.Tree(root)

    def test_edits(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaisesRegex(patch.PatchError, "is not there"):
                patch.verify_speech_language(tree)
            patch.speech_language(tree)
            patch.verify_speech_language(tree)
            with self.assertRaises(patch.PatchError):
                patch.speech_language(tree)
            for rel, old, new in patch.SPEECH_LANGUAGE_EDITS:
                patched = tree.read(rel)
                tree.write(rel, patched.replace(new, old))
                with self.subTest(file=rel), self.assertRaisesRegex(patch.PatchError, "is not there"):
                    patch.verify_speech_language(tree)
                tree.write(rel, patched)

    def test_rule(self):
        edits = "".join(new for _, _, new in patch.SPEECH_LANGUAGE_EDITS)
        # Russian first, whatever the phone's languages are.
        self.assertLess(edits.index("DictationAsr.HOME_LANGUAGE));"), edits.index("addAppLocale(own);"))
        self.assertIn('HOME_LANGUAGE = "ru";', edits)
        # Another language is never taken under 60 %, nor under a second of speech (minConfidence is 2 there).
        self.assertIn("v.p >= Math.max(.6f, DictationLid.minConfidence(speechMs))", edits)


class MentionAllTest(unittest.TestCase):
    """"@all" in groups: the flag and its marker, the row of the hints, the error, the permission."""

    FOLDERS = UiTextsTest.FOLDERS

    def tree(self, root, edits=patch.MENTION_ALL_EDITS):
        files = {}
        for rel, old, _ in edits:
            files[rel] = files.get(rel, "") + old + "\nx();\n"
        for rel in patch.MENTION_ALL_USES:
            files.setdefault(rel, "x();\n")
        for folder in self.FOLDERS:
            files[f"{patch.RES}/{folder}/strings.xml"] = '<resources>\n    <string name="A">a</string>\n</resources>\n'
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        return patch.Tree(root)

    def test_contract(self):
        # The server's contract (task 119, ADR 0076): flags.31 forbids, flags.30 goes on every
        # rights sent, the error and the app config key, the keys and their English and Russian.
        edits = "".join(new for _, _, new in patch.MENTION_ALL_EDITS)
        self.assertIn("mention_all = hasFlag(flags, FLAG_31);\n", edits)
        self.assertIn("flags &= ~FLAG_30;", edits)
        self.assertIn("flags = setFlag(flags, FLAG_31, mention_all);\n", edits)
        self.assertIn("stream.writeInt32(flags | FLAG_30);\n", edits)
        self.assertEqual(patch.MENTION_ALL_ERROR, "CHAT_SEND_MENTION_ALL_FORBIDDEN")
        self.assertEqual((patch.MENTION_ALL_CONFIG, patch.MENTION_ALL_MAX_MEMBERS), ("pluma_mention_all_max_members", 10000))
        self.assertEqual({k: v["values"] for k, v in patch.MENTION_ALL_TEXTS.items()},
                         {"PlumaMentionAll": "Mention everyone", "PlumaMentionAllRight": "Mention Everyone (@all)",
                      "PlumaMentionAllException": "no @all",
                          "PlumaMentionAllForbidden": "Only admins can mention everyone in this group."})
        self.assertEqual({k: v["values-ru"] for k, v in patch.MENTION_ALL_TEXTS.items()},
                         {"PlumaMentionAll": "Упомянуть всех", "PlumaMentionAllRight": "Упоминание всех (@all)",
                      "PlumaMentionAllException": "без @all",
                          "PlumaMentionAllForbidden": "Упоминать всех в этой группе могут только админы."})
        for key, texts in patch.MENTION_ALL_TEXTS.items():
            self.assertEqual(set(texts), set(self.FOLDERS), key)
            for folder, text in texts.items():
                with self.subTest(key=key, folder=folder):
                    self.assertTrue(patch.valid_resource_text(text), text)
                    if key == "PlumaMentionAllRight":
                        self.assertTrue(text.endswith(" (@all)"), text)
        # The choice inserts the text "@all " and no user; a tap on "@all" opens nothing.
        self.assertIn('replaceWithText(start, len, "@all ", false);', edits)
        self.assertIn('} else if (str.startsWith("@") && "all".equals(username)) {\n', edits)
        # Who may: the creator and the admins always, a member unless restricted.
        helper = patch.MENTION_ALL_HELPER
        self.assertIn("if (chat.creator || chat.admin_rights != null) {\n            return true;", helper)
        self.assertIn("chat.banned_rights != null && chat.banned_rights.mention_all", helper)
        self.assertIn("return chat.default_banned_rights == null || !chat.default_banned_rights.mention_all;", helper)
        # Where the row is offered.
        row = patch.MENTION_ALL_ROW
        for cond in ("parentFragment == null", "usernameOnly", "forSearch", "searchInDialogs", '!"all".startsWith(query)',
                     "ChatObject.isChannel(chat) && !chat.megagroup", "ChatObject.isMonoForum(chat)",
                     "!ChatObject.plumaCanMentionAll(chat)", "parentFragment.isComments",
                     "ChatObject.isDiscussionGroup(currentAccount, chat.id) && parentFragment.plumaRepliesToPost()",
                     "config.plumaMentionAllMaxMembers.get()"):
            self.assertIn(cond, row)

    def test_applies(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaises(patch.PatchError):
                patch.verify_mention_all(tree)
            patch.mention_all(tree)
            patch.verify_mention_all(tree)
            self.assertIn('    <string name="PlumaMentionAllForbidden">Упоминать всех в этой группе могут только админы.</string>\n',
                          tree.read(f"{patch.RES}/values-ru/strings.xml"))
            self.assertIn("            stream.writeInt32(flags | FLAG_30);\n", tree.read(patch.TLRPC_JAVA))
            # A second run finds no upstream text and writes nothing.
            before = {p: p.read_bytes() for p in pathlib.Path(d).rglob("*") if p.is_file()}
            with self.assertRaises(patch.PatchError):
                patch.mention_all(tree)
            self.assertEqual({p: p.read_bytes() for p in pathlib.Path(d).rglob("*") if p.is_file()}, before)

    def test_upstream_changed(self):
        # Each anchor changed: the patch stops before anything is written.
        for i, (rel, old, _) in enumerate(patch.MENTION_ALL_EDITS):
            n = len(old) - len(old.lstrip())
            changed = old[:n + 1] + "#" + old[n + 1:]
            edits = [(r, changed if j == i else o, n) for j, (r, o, n) in enumerate(patch.MENTION_ALL_EDITS)]
            with self.subTest(edit=i), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d), edits)
                before = {p: p.read_bytes() for p in pathlib.Path(d).rglob("*") if p.is_file()}
                with self.assertRaisesRegex(patch.PatchError, "occurrences"):
                    patch.mention_all(tree)
                self.assertEqual({p: p.read_bytes() for p in pathlib.Path(d).rglob("*") if p.is_file()}, before)
        # Upstream knows the flag, has a key, or bundles another language.
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            tree.write(patch.TLRPC_JAVA, tree.read(patch.TLRPC_JAVA) + "        public boolean mention_all;\n")
            with self.assertRaisesRegex(patch.PatchError, "upstream has mention_all"):
                patch.mention_all(tree)
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            rel = f"{patch.RES}/values-it/strings.xml"
            tree.write(rel, tree.read(rel).replace("</resources>", '<string name="PlumaMentionAll">x</string>\n</resources>'))
            with self.assertRaisesRegex(patch.PatchError, "upstream has a string PlumaMentionAll"):
                patch.mention_all(tree)
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            (pathlib.Path(d) / patch.RES / "values-fr").mkdir()
            (pathlib.Path(d) / patch.RES / "values-fr/strings.xml").write_text("<resources>\n</resources>\n")
            with self.assertRaisesRegex(patch.PatchError, "values-fr"):
                patch.mention_all(tree)

    def test_check(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.mention_all(tree)
            # DAMAGE: an edit taken back or doubled, a use more, a text gone or changed.
            for rel, old, new in patch.MENTION_ALL_EDITS:
                text = tree.read(rel)
                for damaged in (text.replace(new, old), text + new):
                    with self.subTest(file=rel, edit=new.strip()[:40]):
                        tree.write(rel, damaged)
                        with self.assertRaises(patch.PatchError):
                            patch.verify_mention_all(tree)
                tree.write(rel, text)
            for rel, (word, _) in patch.MENTION_ALL_USES.items():
                text = tree.read(rel)
                with self.subTest(file=rel, word=word):
                    tree.write(rel, text + word + "\n")
                    with self.assertRaisesRegex(patch.PatchError, word):
                        patch.verify_mention_all(tree)
                tree.write(rel, text)
            rel = f"{patch.RES}/values-uk/strings.xml"
            xml = tree.read(rel)
            for damaged in (xml.replace(patch._mention_all_line("PlumaMentionAllRight", "values-uk"), ""),
                            xml.replace("Згадати всіх", "Згадати")):
                tree.write(rel, damaged)
                with self.assertRaisesRegex(patch.PatchError, "values-uk"):
                    patch.verify_mention_all(tree)
            tree.write(rel, xml)
            patch.verify_mention_all(tree)

    @unittest.skipUnless((UPSTREAM / "TMessagesProj").is_dir(), "no ./upstream (ci/fetch-upstream.sh)")
    def test_real_upstream(self):
        rels = sorted({rel for rel, _, _ in patch.MENTION_ALL_EDITS} | set(patch.MENTION_ALL_USES))
        strings = [str(p.relative_to(UPSTREAM)) for p in sorted((UPSTREAM / patch.RES).glob("values*/strings.xml"))]
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            for rel in rels + strings:
                (root / rel).parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(UPSTREAM / rel, root / rel)
            tree = patch.Tree(root)
            original = {rel: tree.read(rel) for rel in rels}
            # Upstream's chatBannedRights knows flags 0-28 and nothing above: the server's bits are free.
            tlrpc = original[patch.TLRPC_JAVA]
            start = tlrpc.index("    public static class TL_chatBannedRights extends TLObject {\n")
            rights = tlrpc[start:tlrpc.index("\n    }\n", start)]
            self.assertIn("hasFlag(flags, FLAG_28)", rights)
            self.assertNotRegex(rights, r"FLAG_(29|30|31)")
            patch.mention_all(tree)
            patch.verify_mention_all(tree)
            # Nothing else changed: each file is upstream's once its edits are taken back.
            for rel in rels:
                text = tree.read(rel)
                for r, old, new in reversed(patch.MENTION_ALL_EDITS):
                    if r == rel:
                        text = text.replace(new, old)
                with self.subTest(file=rel):
                    self.assertEqual(text, original[rel])
            # The marker goes out with the flags, after every flag is set from its field.
            tlrpc = tree.read(patch.TLRPC_JAVA)
            self.assertLess(tlrpc.index("flags = setFlag(flags, FLAG_31, mention_all);"),
                            tlrpc.index("stream.writeInt32(flags | FLAG_30);"))
            # The row comes after "Pin messages" in both screens, and the hint is first.
            users = tree.read(patch.CHAT_USERS_ACTIVITY)
            self.assertIn("pinMessagesRow = rowCount++;\n                plumaMentionAllRow = rowCount++;\n", users)
            rights_edit = tree.read(patch.CHAT_RIGHTS_EDIT_ACTIVITY)
            self.assertIn("pinMessagesRow = rowCount++;\n            plumaMentionAllRow = rowCount++;\n", rights_edit)
            adapter = tree.read(patch.MENTIONS_ADAPTER)
            self.assertIn("newResult.add(0, new PlumaMentionAll(chat));", adapter)
            # The texts in every bundled language.
            for rel in strings:
                folder = pathlib.Path(rel).parent.name
                for key in patch.MENTION_ALL_TEXTS:
                    self.assertEqual(tree.read(rel).count(patch._mention_all_line(key, folder)), 1, (rel, key))


class NoOtherDatacenterTest(unittest.TestCase):
    """Half a minute without a network: a request looks for another datacenter, and there is none."""

    def test_applies(self):
        with tempfile.TemporaryDirectory() as d:
            rel = "TMessagesProj/jni/tgnet/ConnectionsManager.cpp"
            (pathlib.Path(d) / rel).parent.mkdir(parents=True)
            tree = patch.Tree(pathlib.Path(d))
            tree.write(rel, patch.NO_OTHER_DATACENTER[0] + "                datacenterId = allDc[index % allDc.size()];\n")
            with self.assertRaises(patch.PatchError):
                patch.verify_no_other_datacenter(tree)
            patch.no_other_datacenter(tree)
            patch.verify_no_other_datacenter(tree)
            text = tree.read(rel)
            self.assertLess(text.index("if (allDc.empty())"), text.index("% allDc.size()"))
            # Upstream takes a second place to choose from: this one is looked at again.
            tree.write(rel, text + "allDc[0 % allDc.size()]")
            with self.assertRaises(patch.PatchError):
                patch.verify_no_other_datacenter(tree)


class MusicTest(unittest.TestCase):
    """The catalog of the Music section (music/): its sources copied into the app, its table of
    texts, no address but Pluma's and no name of the engine (task 141 of the server repository)."""

    FOLDERS = UiTextsTest.FOLDERS
    # A name standing for the engine's in these tests: the check knows the real one by its hash.
    STAND_IN = "zephyr"

    def tree(self, root):
        for folder in self.FOLDERS:
            rel = root / patch.RES / folder / "strings.xml"
            rel.parent.mkdir(parents=True, exist_ok=True)
            rel.write_text('<resources>\n    <string name="A">a</string>\n</resources>\n', encoding="utf-8")
        (root / patch.JAVA / "ui").mkdir(parents=True)
        return patch.Tree(root)

    def catalog(self, root, files=None, strings=None):
        """A copy of music/ in root with files ({path under java: text}) added and the table
        replaced by strings; patch reads it while the context lasts."""
        shutil.copytree(patch.MUSIC, root / "music")
        for rel, text in (files or {}).items():
            (root / "music" / "java" / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / "music" / "java" / rel).write_text(text, encoding="utf-8")
        if strings is not None:
            (root / "music" / "strings.json").write_text(json.dumps(strings, ensure_ascii=False), encoding="utf-8")
        return unittest.mock.patch.multiple(patch, MUSIC=root / "music", MUSIC_JAVA=root / "music" / "java")

    @staticmethod
    def table():
        return json.loads((patch.MUSIC / "strings.json").read_text(encoding="utf-8"))

    @staticmethod
    def java(name, body):
        return (f"package org.telegram.pluma.music;\n\nimport org.telegram.messenger.R;\n\n"
                f"final class {name} {{\n{body}\n}}\n")

    def test_catalog(self):
        files = patch.music_sources()
        self.assertEqual({rel.rpartition("/")[0] for rel in files}, {f"{patch.MUSIC_TREE}/org/telegram/pluma/music"})
        self.assertLessEqual({"PlumaMusic.java", "PlumaMusicActivity.java", "PlumaMusicPlayer.java", "PlumaMusicSchema.java",
                              "TL_plumaMusic.java"}, {rel.rpartition("/")[2] for rel in files})
        # Gradle compiles the library module's main source set: the catalog lands in it.
        self.assertEqual(patch.MUSIC_TREE, "TMessagesProj/src/main/java")
        strings = patch.music_strings()
        self.assertEqual(strings["PlumaMusic"]["values"], "Music")
        self.assertEqual(strings["PlumaMusic"]["values-ru"], "Музыка")
        self.assertEqual(set(patch.MUSIC_FOLDERS.values()), set(self.FOLDERS))
        patch.check_music_sources(files, strings)
        self.assertEqual(patch.MUSIC_HOSTS_ALLOWED, frozenset({"oauth.sckra.dev"}))

    def test_applies(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaises(patch.PatchError):
                patch.verify_music(tree)
            patch.music(tree)
            patch.verify_music(tree)
            for rel, text in patch.music_sources().items():
                self.assertEqual(tree.read(rel), text)
            self.assertRegex(tree.read(f"{patch.RES}/values-ru/strings.xml"),
                             r'(?s)\n    <string name="PlumaMusic">Музыка</string>\n.*</string>\n</resources>\n$')
            self.assertRegex(tree.read(f"{patch.RES}/values/strings.xml"),
                             r'(?s)\n    <string name="PlumaMusic">Music</string>\n.*</string>\n</resources>\n$')
            # A second run finds the package there and writes nothing.
            before = {p: p.read_bytes() for p in pathlib.Path(d).rglob("*") if p.is_file()}
            with self.assertRaisesRegex(patch.PatchError, "upstream has the package"):
                patch.music(tree)
            self.assertEqual({p: p.read_bytes() for p in pathlib.Path(d).rglob("*") if p.is_file()}, before)
            # A file of the package that is not the catalog's, or a changed one, fails.
            extra = pathlib.Path(d) / patch.MUSIC_TREE / patch.MUSIC_PACKAGE / "Extra.java"
            extra.write_text("package org.telegram.pluma.music;\n", encoding="utf-8")
            with self.assertRaisesRegex(patch.PatchError, "differ from the catalog"):
                patch.verify_music(tree)
            extra.unlink()
            rel = f"{patch.MUSIC_TREE}/{patch.MUSIC_PACKAGE}/PlumaMusic.java"
            tree.write(rel, tree.read(rel) + "\n")
            with self.assertRaisesRegex(patch.PatchError, "not the catalog"):
                patch.verify_music(tree)

    def test_upstream_has_it(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            rel = f"{patch.RES}/values-de/strings.xml"
            tree.write(rel, tree.read(rel).replace("</resources>", '    <string name="PlumaMusic">x</string>\n</resources>'))
            with self.assertRaisesRegex(patch.PatchError, "upstream has a string PlumaMusic"):
                patch.music(tree)
            (pathlib.Path(d) / patch.RES / "values-fr").mkdir()
            (pathlib.Path(d) / patch.RES / "values-fr" / "strings.xml").write_text("<resources>\n</resources>\n")
            with self.assertRaisesRegex(patch.PatchError, "strings.xml in"):
                patch.music(tree)

    def test_foreign_address(self):
        # Any host, IP address or URL in a literal of the catalog fails, wherever it goes.
        for literal in ("https://www.youtube.com/watch?v=x", "//i.ytimg.com/vi/x", "i.ytimg.com", "music.yandex.ru",
                        "rr1---sn.googlevideo.com", "10.0.0.1", "192.168.0.139:8443", "2001:db8::1", "[::1]",
                        "localhost", "content://media/external", "https", "wss", "mailto:a@b.c",
                        "user@example.com", "WWW.YOUTUBE.COM"):
            with self.subTest(literal=literal), tempfile.TemporaryDirectory() as d:
                bad = self.java("Source", f'    static final String SOURCE = "{literal}";')
                with self.catalog(pathlib.Path(d), {f"{patch.MUSIC_PACKAGE}/Source.java": bad}):
                    with self.assertRaisesRegex(patch.PatchError, "talks to Pluma only"):
                        patch.check_music_sources(patch.music_sources(), patch.music_strings())
                    with self.assertRaisesRegex(patch.PatchError, "talks to Pluma only"):
                        patch.music(self.tree(pathlib.Path(d) / "tree"))
        # In a text block, behind a unicode escape, and in a text of the table too.
        for body in ('    static final String S = """\n        api.example.com\n        """;',
                     '    static final String S = "https\\u003a//x.example.org";'):
            with self.subTest(body=body), tempfile.TemporaryDirectory() as d:
                with self.catalog(pathlib.Path(d), {f"{patch.MUSIC_PACKAGE}/Source.java": self.java("Source", body)}):
                    with self.assertRaisesRegex(patch.PatchError, "talks to Pluma only"):
                        patch.check_music_sources(patch.music_sources(), patch.music_strings())
        with tempfile.TemporaryDirectory() as d:
            table = self.table()
            table["strings"][0]["text"]["de"] = "Musik auf youtube.com"
            with self.catalog(pathlib.Path(d), strings=table):
                with self.assertRaisesRegex(patch.PatchError, "'youtube.com' is not an address of Pluma"):
                    patch.music_strings()
        # What the code writes and is no address passes: dotted names of the code, files,
        # formats, a comment's link.
        for literal in ("org.telegram.messenger", "android.intent.action.VIEW", "tracks.db", "cover.jpg", "%d:%02d",
                        "pluma_music", "1.2.3", "Ui::Text", "a.b", "R.string.PlumaMusic"):
            with self.subTest(literal=literal):
                self.assertEqual(patch.addresses(literal), [])
        self.assertEqual(patch.java_literals('// https://example.com\n/* http://example.org */\nx("a");'), ["a"])
        # The allow list lets Pluma's own hosts through, and nothing else.
        with unittest.mock.patch.object(patch, "MUSIC_HOSTS_ALLOWED", frozenset({"pluma.chat"})):
            self.assertEqual(patch.addresses("https://pluma.chat/dl"), [])
            self.assertEqual(patch.addresses("pluma.chat"), [])
            self.assertEqual(patch.addresses("https://web.pluma.chat"), ["https://web.pluma.chat"])

    def test_user_texts(self):
        # A text the user sees is a key of the table.
        for body in ('    void f(android.widget.TextView v) { v.setText("Play"); }',
                     '    void f(android.widget.TextView v) { v.setText(x(), "Play" + 1); }',
                     '    void f(org.telegram.ui.ActionBar.ActionBar a) { a.setTitle("Музыка"); }',
                     '    String f() { return org.telegram.messenger.LocaleController.getString("PlumaMusic"); }'):
            with self.subTest(body=body), tempfile.TemporaryDirectory() as d:
                with self.catalog(pathlib.Path(d), {f"{patch.MUSIC_PACKAGE}/Text.java": self.java("Text", body)}):
                    with self.assertRaisesRegex(patch.PatchError, "not a key of music/strings.json"):
                        patch.check_music_sources(patch.music_sources(), patch.music_strings())
        for body in ('    void f(android.widget.TextView v) { v.setText(org.telegram.messenger.LocaleController'
                     '.getString(R.string.PlumaMusic)); }',
                     '    String f(android.content.SharedPreferences p) { return p.getString("pluma_music", ""); }',
                     '    void f(android.widget.TextView v) { v.setText(" · "); }',
                     '    // v.setText("Play");\n    void f() { }'):
            with self.subTest(body=body):
                self.assertEqual(patch.java_user_texts(self.java("Text", body)), [])
        # A key of the section the table lacks fails; a key of the table the app does not use is
        # another client's string.
        with tempfile.TemporaryDirectory() as d:
            missing = self.java("Keys", "    static final int KEY = R.string.PlumaMusicPlay;")
            with self.catalog(pathlib.Path(d), {f"{patch.MUSIC_PACKAGE}/Keys.java": missing}):
                with self.assertRaisesRegex(patch.PatchError, "PlumaMusicPlay is not in music/strings.json"):
                    patch.check_music_sources(patch.music_sources(), patch.music_strings())
        with tempfile.TemporaryDirectory() as d:
            table = self.table()
            table["strings"].append({"keys": {"android": "PlumaMusicMenu", "ios": "Pluma.Music.Menu",
                                              "macos": "Pluma.Music.Menu", "tdesktop": "lng_pluma_music_menu",
                                              "webk": "Pluma.Music.Menu"}, "text": table["strings"][0]["text"]})
            with self.catalog(pathlib.Path(d), strings=table):
                tree = self.tree(pathlib.Path(d) / "tree")
                patch.music(tree)
                patch.verify_music(tree)
                self.assertIn('    <string name="PlumaMusicMenu">Музыка</string>\n', tree.read(f"{patch.RES}/values-ru/strings.xml"))

    def test_table(self):
        table = self.table()
        broken = (
            ("a language missing", lambda s: s["text"].pop("uk"), "no text in uk"),
            ("a key outside the section", lambda s: s["keys"].update(android="Music"), "not of the form"),
            ("a client without a key", lambda s: s["keys"].pop("webk"), "expected one of each"),
            ("a parameter", lambda s: s["text"].update(ru="Музыка %d"), "parameter"),
            ("an empty text", lambda s: s["text"].update(ko=" "), "empty text"),
            ("Telegram", lambda s: s["text"].update(it="Musica di Telegram"), "names Telegram"),
            ("a backslash", lambda s: s["text"].update(nl="Muziek\\n"), "backslash"),
        )
        for what, damage, error in broken:
            with self.subTest(what=what), tempfile.TemporaryDirectory() as d:
                damaged = json.loads(json.dumps(table))
                damage(damaged["strings"][0])
                with self.catalog(pathlib.Path(d), strings=damaged):
                    with self.assertRaisesRegex(patch.PatchError, error):
                        patch.music_strings()
        # A language only another client bundles is no string of this app.
        with tempfile.TemporaryDirectory() as d:
            wider = json.loads(json.dumps(table))
            wider["strings"][0]["text"]["fr"] = "Musique"
            with self.catalog(pathlib.Path(d), strings=wider):
                self.assertEqual(set(patch.music_strings()["PlumaMusic"]), set(self.FOLDERS))
        # An apostrophe of the pack becomes resource text.
        with tempfile.TemporaryDirectory() as d:
            damaged = json.loads(json.dumps(table))
            damaged["strings"][0]["text"]["it"] = "Musica dell'utente"
            with self.catalog(pathlib.Path(d), strings=damaged):
                self.assertEqual(patch.music_strings()["PlumaMusic"]["values-it"], "Musica dell\\'utente")

    def test_sources(self):
        for rel, text, error in (
                (f"{patch.MUSIC_PACKAGE}/Wrong.java", "package org.telegram.ui;\n", "not in the package"),
                (f"{patch.MUSIC_PACKAGE}/notes.txt", "x\n", "Java sources"),
                ("org/telegram/ui/Other.java", "package org.telegram.ui;\n", "Java sources")):
            with self.subTest(rel=rel), tempfile.TemporaryDirectory() as d:
                with self.catalog(pathlib.Path(d), {rel: text}):
                    with self.assertRaisesRegex(patch.PatchError, error):
                        patch.music_sources()

    def test_engine_name(self):
        stand_in = hashlib.sha256(self.STAND_IN.encode()).hexdigest()
        with unittest.mock.patch.object(patch, "ENGINE_NAME_SHA256", stand_in):
            for text in ("Zephyr", "zephyr", "ZEPHYR", "ZephyrClient", "zephyr_url", "the zephyr-engine", "musicZephyr2"):
                with self.subTest(text=text):
                    self.assertTrue(patch.engine_name_found(text))
            for text in ("Zephyrs", "zephyrine", "Music", ""):
                with self.subTest(text=text):
                    self.assertFalse(patch.engine_name_found(text))
            with tempfile.TemporaryDirectory() as d:
                named = self.java("ZephyrSource", "    static final int X = 1;")
                with self.catalog(pathlib.Path(d), {f"{patch.MUSIC_PACKAGE}/ZephyrSource.java": named}):
                    with self.assertRaisesRegex(patch.PatchError, "names the engine"):
                        patch.check_music_sources(patch.music_sources(), patch.music_strings())

    def test_repository_never_names_the_engine(self):
        # Every file of the repository, by name and by text, the checkout of upstream aside.
        skipped = {".git", "upstream", "out", "__pycache__"}
        checked = 0
        for p in sorted(ROOT.rglob("*")):
            parts = p.relative_to(ROOT).parts
            if parts[0] in skipped or "__pycache__" in parts or p.is_symlink() or not p.is_file():
                continue
            with self.subTest(file=p.relative_to(ROOT).as_posix()):
                self.assertFalse(patch.engine_name_found(p.relative_to(ROOT).as_posix()))
                try:
                    text = p.read_bytes().decode("utf-8")
                except UnicodeDecodeError:
                    continue
                self.assertFalse(patch.engine_name_found(text))
                checked += 1
        self.assertGreater(checked, 20)


def own_schema():
    """The lines of music/pluma_own.tl: [(kind, name, id, [(field, type)], result, capability)]."""
    kind, capability, out = "constructor", None, []
    for line in patch.MUSIC_SCHEMA.read_text(encoding="utf-8").splitlines():
        head = re.fullmatch(r"// capability: (\w+ \d+)", line)
        if head:
            capability = head.group(1)
        elif line in ("---functions---", "---types---"):
            kind = "method" if line == "---functions---" else "constructor"
        elif line and not line.startswith("//"):
            m = re.fullmatch(r"([\w.]+)#([0-9a-f]{8}) (?:(.*) )?= ([\w.<>]+);", line)
            if not m:
                raise AssertionError(f"pluma_own.tl: {line!r}")
            fields = [tuple(f.split(":", 1)) for f in (m.group(3) or "").split()]
            out.append((kind, m.group(1), int(m.group(2), 16), fields, m.group(4), capability))
    return out


def tl_id(name, fields, result):
    """The id of a TL line: the CRC32 of the line without its flags that take no bytes."""
    fields = "".join(f" {n}:{t}" for n, t in fields if not re.fullmatch(r"flags\.\d+\?true", t))
    line = f"{name}{fields} = {result}".replace("<", " ").replace(">", " ").replace("  ", " ").strip()
    return zlib.crc32(line.encode())


class MusicAppTest(unittest.TestCase):
    """The Music section in the app: its place among the tabs, its tracks in the app's player and
    its rules (tasks 144 to 148 of the server repository), its things in the chats, the player, the
    downloads and what others listen to (149 to 155)."""

    def tree(self, root):
        for rel in {rel for rel, _, _ in patch.MUSIC_EDITS}:
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text("\n".join(old for r, old, _ in patch.MUSIC_EDITS if r == rel), encoding="utf-8")
        for rel, text in patch.music_sources().items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        return patch.Tree(root)

    def test_applies(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            with self.assertRaises(patch.PatchError):
                patch.verify_music_app(tree)
            patch.music_app(tree)
            patch.verify_music_app(tree)
            # Once: a second run finds its own text, not upstream's.
            with self.assertRaises(patch.PatchError):
                patch.music_app(tree)

    def test_upstream_changed(self):
        for n, (rel, old, _) in enumerate(patch.MUSIC_EDITS):
            with self.subTest(n), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d))
                text = tree.read(rel)
                tree.write(rel, text.replace(old, old[:-2] + "~" + old[-2:], 1))
                with self.assertRaises(patch.PatchError):
                    patch.music_app(tree)

    def test_damage(self):
        for n, (rel, _, new) in enumerate(patch.MUSIC_EDITS):
            with self.subTest(n), tempfile.TemporaryDirectory() as d:
                tree = self.tree(pathlib.Path(d))
                patch.music_app(tree)
                tree.write(rel, tree.read(rel).replace(new, new[:-2], 1))
                with self.assertRaises(patch.PatchError):
                    patch.verify_music_app(tree)

    def test_one_switch(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.tree(pathlib.Path(d))
            patch.music_app(tree)
            tree.write(patch.CALL_LOG, tree.read(patch.CALL_LOG) + "\nif (getMessagesController().config.plumaMusic.get()) {\n")
            with self.assertRaisesRegex(patch.PatchError, "PlumaMusic.isAvailable alone reads it"):
                patch.verify_music_app(tree)

    def test_gate(self):
        # Without the capability there is no section, whatever the server says; and what the app asks
        # of the catalog is there.
        sources = {pathlib.PurePosixPath(rel).name: text for rel, text in patch.music_sources().items()}
        self.assertIn("return PlumaMusicSchema.CAPABILITY > 0 && MessagesController.getInstance(account).config.plumaMusic.get();",
                      sources["PlumaMusic.java"])
        used = {m for _, _, new in patch.MUSIC_EDITS for m in re.findall(r"(?<!new )org\.telegram\.pluma\.music\.(PlumaMusic\w+)\.(\w+)\(", new)}
        self.assertLessEqual({"prepare", "prefetch", "isTrack", "requestReference", "coverName", "coverFile", "cover",
                              "localFile", "startFromTimecode"}, {m for c, m in used if c == "PlumaMusicPlayer"})
        for name, method in sorted(used):
            with self.subTest(f"{name}.{method}"):
                self.assertRegex(sources[f"{name}.java"], rf"public static [\w.<>]+ {method}\(")

    def test_nobody_moves_the_line_of_a_message(self):
        # The owner's rule: neither a finger nor a screen reader moves the line of a track in a chat.
        cell = [new for rel, _, new in patch.MUSIC_EDITS if rel == patch.CHAT_MESSAGE_CELL]
        self.assertTrue(any("if (!plumaTrack && (MediaController.getInstance().isPlayingMessage(currentMessageObject)" in new for new in cell))
        reader = [new for rel, _, new in patch.MUSIC_EDITS if rel == patch.CHAT_ACCESSIBILITY]
        self.assertTrue(any("&& !org.telegram.pluma.music.PlumaMusicMedia.isTrack(cell.currentMessageObject)" in new for new in reader))

    def test_kinds_of_home(self):
        # Every section the server may send has a title (home.Kinds of the server's
        # app/service/music/internal/home), and a kind it does not know has none.
        home = patch.music_sources()[f"{patch.MUSIC_TREE}/{patch.MUSIC_PACKAGE}/PlumaMusicHome.java"]
        titles = dict(re.findall(r'case "([a-z_]+)":\n\s+return R\.string\.(PlumaMusicHome\w+);', home))
        genres = ("pop", "rock", "alternative", "hiphop", "electronic", "soul", "metal", "folk", "jazz", "classical", "blues",
                  "reggae", "country", "latin")
        self.assertEqual(set(titles), {"mix_deeper", "mix_recall", "mix_new", "recent", "stations", "new_albums", "artists",
                                       "chart_cis", "chart_world", "chart_pluma"} | {f"mix_genre_{g}" for g in genres})
        self.assertEqual(len(set(titles.values())), len(titles))
        self.assertRegex(home, r"default:\n\s+return 0;")

    @unittest.skipUnless(shutil.which("javac"), "no JDK")
    def test_rules_on_jvm(self):
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            sources = patch.music_sources()
            for name in ("PlumaMusicRules.java", "PlumaMusicPalette.java"):
                (root / name).write_text(sources[f"{patch.MUSIC_TREE}/{patch.MUSIC_PACKAGE}/{name}"], encoding="utf-8")
            shutil.copyfile(ROOT / "ci" / "PlumaMusicRulesTest.java", root / "PlumaMusicRulesTest.java")
            build = subprocess.run(["javac", "-encoding", "UTF-8", "-Xlint:all", "-Werror", "-d", str(root / "out"),
                                    *(str(p) for p in sorted(root.glob("*.java")))], capture_output=True, text=True)
            self.assertEqual(build.returncode, 0, build.stderr)
            run = subprocess.run(["java", "-Djava.awt.headless=true", "-cp", str(root / "out"), "org.telegram.pluma.music.PlumaMusicRulesTest"],
                                 capture_output=True, text=True, timeout=120)
            self.assertEqual(run.returncode, 0, run.stdout + run.stderr)
            self.assertRegex(run.stdout, r"PlumaMusicRulesTest: \d+ checks passed")

    @unittest.skipUnless(UPSTREAM.is_dir(), "needs ./upstream (ci/fetch-upstream.sh)")
    def test_real_upstream(self):
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            for rel in {rel for rel, _, _ in patch.MUSIC_EDITS}:
                (root / rel).parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(UPSTREAM / rel, root / rel)
            for rel, text in patch.music_sources().items():
                (root / rel).parent.mkdir(parents=True, exist_ok=True)
                (root / rel).write_text(text, encoding="utf-8")
            tree = patch.Tree(root)
            patch.music_app(tree)
            patch.verify_music_app(tree)


class MusicSchemaTest(unittest.TestCase):
    """The Music section's schema (task 143 of the server repository): the classes of the catalog
    against music/pluma_own.tl, the places of upstream that read them, the capability of
    initConnection and the messages kept as unsupported."""

    # The types of the schema that TLRPC reads: the catalog's constructors join them.
    HOOKS = {"MessageMedia": "messageMedia", "InputMedia": "inputMedia", "PrivacyKey": "privacyKey",
             "InputPrivacyKey": "inputPrivacyKey", "Update": "update"}
    # Telegram's types the schema's fields and answers have, one constructor of each, with a long.
    TELEGRAM = {"Photo": 0x50110001, "Document": 0x50110002, "User": 0x50110003, "InputUser": 0x50110004,
                "InputFile": 0x50110005}
    BOOL_TRUE = 0x997275B5
    FILES = (patch.TLRPC_JAVA, patch.MESSAGES_STORAGE, patch.MESSAGES_CONTROLLER, patch.MESSAGE_OBJECT,
             patch.CONNECTIONS_JAVA, patch.CONNECTIONS_CPP, f"{patch.TGNET}/ConnectionsManagerEngine.cpp")

    @classmethod
    def setUpClass(cls):
        cls.schema = own_schema()
        cls.java = patch.music_sources()[f"{patch.MUSIC_TREE}/{patch.MUSIC_PACKAGE}/TL_plumaMusic.java"]

    @classmethod
    def constructors(cls, result):
        return [x for x in cls.schema if x[0] == "constructor" and x[4] == result]

    @classmethod
    def java_type(cls, name):
        """The class of the catalog, or of TLRPC, that reads a type."""
        found = cls.constructors(name)
        if not found:
            return f"TLRPC.{name}"
        short = found[0][1].rpartition(".")[2] if len(found) == 1 else None
        return f"TL_{short}" if short else name.rpartition(".")[2]

    def value(self, kind, present, depth=0):
        """The bytes of a value of a TL type; present: every optional field, or none."""
        if kind == "int":
            return (0x01020304 + depth).to_bytes(4, "little")
        if kind == "long":
            return (0xF102030405060708 + depth).to_bytes(8, "little")
        if kind == "string":
            data = ("Мэйби Baby " + "ы" * (depth * 60)).encode()
            head = bytes([len(data)]) if len(data) < 254 else b"\xfe" + len(data).to_bytes(3, "little")
            return head + data + b"\0" * (-len(head + data) % 4)
        if kind.startswith("Vector<"):
            items = [self.value(kind[7:-1], p, depth + 1) for p in ((present, False) if present else ())]
            return 0x1CB5C415.to_bytes(4, "little") + len(items).to_bytes(4, "little") + b"".join(items)
        if kind == "Bool":
            return self.BOOL_TRUE.to_bytes(4, "little")
        if kind in self.TELEGRAM:
            return self.TELEGRAM[kind].to_bytes(4, "little") + self.value("long", present, depth)
        return self.object(self.constructors(kind)[0], present, depth)

    def object(self, line, present, depth=0, spare=0):
        _, _, number, fields, _, _ = line
        flags = spare
        for _, kind in fields:
            m = re.fullmatch(r"flags\.(\d+)\?.+", kind)
            if m and present:
                flags |= 1 << int(m.group(1))
        out = number.to_bytes(4, "little")
        for _, kind in fields:
            m = re.fullmatch(r"flags\.\d+\?(.+)", kind)
            if kind == "#":
                out += flags.to_bytes(4, "little")
            elif not m:
                out += self.value(kind, present, depth + 1)
            elif present and m.group(1) != "true":
                out += self.value(m.group(1), present, depth + 1)
        return out

    def test_ids(self):
        # The kept copy is the server's: each id is the CRC32 of its line, all under the capability.
        self.assertEqual(len([x for x in self.schema if x[0] == "constructor"]), 52)
        self.assertEqual(len([x for x in self.schema if x[0] == "method"]), 34)
        for _, name, number, fields, result, capability in self.schema:
            with self.subTest(name=name):
                self.assertEqual(f"{number:08x}", f"{tl_id(name, fields, result):08x}")
                self.assertIn(capability, ("music 1", "music 2", "music 3", "music 4"))
        # The catalog has a class with the id of every line, and no other id.
        classes = re.findall(r"    public static class TL_(\w+) extends [\w.<>]+(?: implements MessageMediaPlumaMusic)? \{\n"
                             r"        public static final int constructor = 0x([0-9a-f]{8});\n", self.java)
        self.assertEqual(sorted(classes), sorted((x[1].rpartition(".")[2], f"{x[2]:08x}") for x in self.schema))
        self.assertEqual(len(re.findall(r"= 0x[0-9a-f]+;", self.java)), len(self.schema))

    # What the classes stand on, as upstream has it, reduced to the bytes.
    STUBS = {
        "InputSerializedData": """public interface InputSerializedData {
    int readInt32(boolean exception);
    long readInt64(boolean exception);
    String readString(boolean exception);
    int remaining();
}
""",
        "OutputSerializedData": """public interface OutputSerializedData {
    void writeInt32(int value);
    void writeInt64(long value);
    void writeString(String s);
}
""",
        "SerializedData": """public class SerializedData implements InputSerializedData, OutputSerializedData {
    private final java.nio.ByteBuffer in;
    private final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    public SerializedData() { this(new byte[0]); }
    public SerializedData(byte[] data) { in = java.nio.ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN); }
    public int readInt32(boolean exception) { return in.getInt(); }
    public long readInt64(boolean exception) { return in.getLong(); }
    public String readString(boolean exception) {
        int length = in.get() & 0xff, head = 1;
        if (length == 254) {
            length = (in.get() & 0xff) | (in.get() & 0xff) << 8 | (in.get() & 0xff) << 16;
            head = 4;
        }
        final byte[] data = new byte[length];
        in.get(data);
        in.position(in.position() + (4 - (head + length) % 4) % 4);
        return new String(data, java.nio.charset.StandardCharsets.UTF_8);
    }
    public int remaining() { return in.remaining(); }
    public void writeInt32(int value) { for (int i = 0; i < 4; i++) out.write(value >> 8 * i); }
    public void writeInt64(long value) { for (int i = 0; i < 8; i++) out.write((int) (value >> 8 * i)); }
    public void writeString(String s) {
        final byte[] data = s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (data.length < 254) {
            out.write(data.length);
        } else {
            writeInt32(254 | data.length << 8);
        }
        out.write(data, 0, data.length);
        while (out.size() % 4 != 0) out.write(0);
    }
    public byte[] toByteArray() { return out.toByteArray(); }
}
""",
        "TLObject": """public class TLObject {
    // The flags the schema has: 0 to 6.
    public static final int FLAG_0 = 1, FLAG_1 = 2, FLAG_2 = 4, FLAG_3 = 8, FLAG_4 = 16, FLAG_5 = 32, FLAG_6 = 64;
    public static int setFlag(int flags, int flag, boolean value) { return value ? flags | flag : flags & ~flag; }
    public static boolean hasFlag(int flags, int flag) { return (flags & flag) != 0; }
    public void readParams(InputSerializedData stream, boolean exception) { }
    public void serializeToStream(OutputSerializedData stream) { }
    public TLObject deserializeResponse(InputSerializedData stream, int constructor, boolean exception) { return null; }
    protected static <T extends TLObject> T TLdeserialize(Class<T> type, T object, InputSerializedData stream,
                                                          int constructor, boolean exception) {
        if (object == null) {
            throw new RuntimeException(String.format("can't parse magic %x in %s", constructor, type.getName()));
        }
        object.readParams(stream, exception);
        return object;
    }
}
""",
        "TLMethod": """public abstract class TLMethod<T extends TLObject> extends TLObject {
    @Override
    public final TLObject deserializeResponse(InputSerializedData stream, int constructor, boolean exception) {
        return deserializeResponseT(stream, constructor, exception);
    }
    public abstract T deserializeResponseT(InputSerializedData stream, int constructor, boolean exception);
}
""",
        "Vector": """import java.util.ArrayList;
public class Vector<T extends TLObject> extends TLObject {
    public static final int constructor = 0x1cb5c415;
    public interface TLDeserializer<T extends TLObject> { T deserialize(InputSerializedData stream, int constructor, boolean exception); }
    public interface Reader<T> { T read(); }
    public ArrayList<T> objects;
    public static class Strings extends TLObject {
        public ArrayList<String> values;
        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt32(values.size());
            for (String value : values) stream.writeString(value);
        }
    }
    @Override
    public void serializeToStream(OutputSerializedData stream) { serialize(stream, objects); }
    private static <T> ArrayList<T> list(InputSerializedData stream, int magic, Reader<T> reader) {
        if (magic != constructor) throw new RuntimeException("not a vector");
        final ArrayList<T> out = new ArrayList<>();
        for (int i = stream.readInt32(true); i > 0; i--) out.add(reader.read());
        return out;
    }
    public static <T extends TLObject> Vector<T> TLDeserialize(InputSerializedData stream, int constructor, boolean exception, TLDeserializer<T> d) {
        final Vector<T> out = new Vector<>();
        out.objects = list(stream, constructor, () -> d.deserialize(stream, stream.readInt32(exception), exception));
        return out;
    }
    public static Strings TLDeserializeString(InputSerializedData stream, int constructor, boolean exception) {
        final Strings out = new Strings();
        out.values = list(stream, constructor, () -> stream.readString(exception));
        return out;
    }
    public static ArrayList<Long> deserializeLong(InputSerializedData stream, boolean exception) {
        return list(stream, stream.readInt32(exception), () -> stream.readInt64(exception));
    }
    public static <T extends TLObject> ArrayList<T> deserialize(InputSerializedData stream, TLDeserializer<T> d, boolean exception) {
        return list(stream, stream.readInt32(exception), () -> d.deserialize(stream, stream.readInt32(exception), exception));
    }
    public static <T extends TLObject> void serialize(OutputSerializedData stream, ArrayList<T> objects) {
        stream.writeInt32(constructor);
        stream.writeInt32(objects.size());
        for (T object : objects) object.serializeToStream(stream);
    }
    public static void serializeLong(OutputSerializedData stream, ArrayList<Long> objects) {
        stream.writeInt32(constructor);
        stream.writeInt32(objects.size());
        for (long value : objects) stream.writeInt64(value);
    }
}
""",
    }

    @classmethod
    def stub_tlrpc(cls):
        """TLRPC with the types the schema joins and a constructor of each it has in its fields."""
        out = ["public class TLRPC {\n    public static final int LAYER = 237;\n"]
        for name in cls.HOOKS:
            fields = "public int flags; public String title; " if name.endswith("Media") else ""
            if name == "MessageMedia":
                fields += "public Document document; public WebPage webpage; "
            out.append(f"    public abstract static class {name} extends TLObject {{ {fields}}}\n")
        out.append("    public static class TL_messageMediaUnsupported extends MessageMedia { }\n"
                   "    public static class TL_messageMediaEmpty extends MessageMedia { }\n"
                   # What the section's media also are to the app: a music file, the card of a link.
                   "    public static class TL_messageMediaDocument extends MessageMedia { }\n"
                   "    public static class TL_messageMediaWebPage extends MessageMedia { }\n"
                   "    public static class WebPage { public long id; public String url, display_url, type, title; public Photo photo; }\n"
                   "    public static class TL_webPage extends WebPage { }\n"
                   "    public static class DocumentAttribute { public String title, performer; public double duration; }\n"
                   "    public static class TL_documentAttributeAudio extends DocumentAttribute { }\n"
                   "    public static class TL_document extends Document {\n"
                   "        public long id; public byte[] file_reference; public String mime_type;\n"
                   "        public java.util.ArrayList<DocumentAttribute> attributes = new java.util.ArrayList<>();\n"
                   "    }\n")
        for name, number in {**cls.TELEGRAM, "Bool": cls.BOOL_TRUE}.items():
            value = name != "Bool"
            out.append(f"    public static class {name} extends TLObject {{\n        public long value;\n"
                       f"        public static {name} TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {{\n"
                       f"            return TLdeserialize({name}.class, constructor == 0x{number:08x} ? new {name}() : null, stream, constructor, exception);\n"
                       "        }\n"
                       f"        @Override public void readParams(InputSerializedData stream, boolean exception) {{ {'value = stream.readInt64(exception); ' if value else ''}}}\n"
                       f"        @Override public void serializeToStream(OutputSerializedData stream) {{ stream.writeInt32(0x{number:08x}); {'stream.writeInt64(value); ' if value else ''}}}\n"
                       "    }\n")
        return "".join(out) + "}\n"

    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "no JDK")
    def test_bytes_on_jvm(self):
        # Every line of the schema, with all its optional fields and with none, read and written by
        # the catalog's classes gives the bytes back.
        lines, expected = [], []

        def add(line, data):
            lines.append(line)
            expected.append(data.hex())

        for line in self.schema:
            kind, name, number, fields, result, _ = line
            java = "TL_" + name.rpartition(".")[2]
            for present in (True, False):
                data = self.object(line, present)
                if kind == "constructor":
                    reader = f"hook {self.HOOKS[result]}" if result in self.HOOKS else f"type {self.java_type(result)}"
                    add(f"{reader} {data.hex()}", data)
                    if fields and fields[0] == ("flags", "#"):
                        # A flag of a later server, which takes no bytes, is kept as it came.
                        later = self.object(line, present, spare=1 << 20)
                        add(f"{reader} {later.hex()}", later)
                    continue
                values = []
                for field, wide in fields:
                    m = re.fullmatch(r"flags\.\d+\?(.+)", wide)
                    if wide == "#" or m and not present:
                        continue
                    wide = m.group(1) if m else wide
                    vector = wide.startswith("Vector<")
                    item = wide[7:-1] if vector else wide
                    item = item if item in ("int", "long", "string", "true") else self.java_type(item)
                    encoded = b"" if wide == "true" else self.value(wide, present, 1)
                    values.append(f"{field}|{'[' if vector else ''}{item}|{encoded.hex()}")
                add(" ".join(["method", java, *values]), data)
                answer = self.value(result, present)
                add(f"response {java} {answer.hex()}", answer)
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            files = {f"{name}.java": f"package org.telegram.tgnet;\n\n{text}" for name, text in self.STUBS.items()}
            files["TLRPC.java"] = f"package org.telegram.tgnet;\n\n{self.stub_tlrpc()}"
            files["TL_plumaMusic.java"] = self.java
            files["PlumaMusicSchema.java"] = patch.music_sources()[patch.MUSIC_SCHEMA_JAVA]
            files["PlumaMusicSchemaTest.java"] = (ROOT / "ci" / "PlumaMusicSchemaTest.java").read_text(encoding="utf-8")
            for name, text in files.items():
                (root / name).write_text(text, encoding="utf-8")
            build = subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(root / "out"), *(str(root / name) for name in files)],
                                   capture_output=True, text=True)
            self.assertEqual(build.returncode, 0, build.stderr)
            run = subprocess.run(["java", "-cp", str(root / "out"), "org.telegram.pluma.music.PlumaMusicSchemaTest"],
                                 input="\n".join(lines) + "\n", capture_output=True, text=True, timeout=120)
            self.assertEqual(run.returncode, 0, run.stderr)
        got = run.stdout.split()
        self.assertEqual(len(got), len(lines))
        for line, want, have in zip(lines, expected, got):
            with self.subTest(line=" ".join(line.split(" ")[:2])):
                self.assertEqual(have, want)

    def upstream(self, root):
        """Files made of what the edits expect of upstream's."""
        files = dict.fromkeys(self.FILES, "")
        for rel, old, _ in patch.MUSIC_SCHEMA_EDITS:
            files[rel] += old
        for old, _, count in patch.MUSIC_UNSUPPORTED:
            files[patch.MESSAGE_OBJECT] += (old + "\n") * count
        for rel, text in patch.MUSIC_INIT_USES:
            files[rel] += text
        files[patch.CONNECTIONS_CPP] += "            auto request = new initConnection();\n" + patch.MUSIC_PARAMS_BEFORE
        files.update(patch.music_sources())
        for rel, text in files.items():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text(text, encoding="utf-8")
        return patch.Tree(root)

    def test_capability_is_gated(self):
        # The build declares the section; 0 is a build that declares nothing.
        source = patch.music_sources()[patch.MUSIC_SCHEMA_JAVA]
        self.assertEqual(patch.music_capability(source), 4)
        for version in (0, 4):
            with self.subTest(version=version), tempfile.TemporaryDirectory() as d:
                tree = self.upstream(pathlib.Path(d))
                tree.write(patch.MUSIC_SCHEMA_JAVA, source.replace("CAPABILITY = 4;", f"CAPABILITY = {version};"))
                patch.music_schema(tree)
                patch.verify_music_schema(tree)
                cpp = tree.read(patch.CONNECTIONS_CPP)
                self.assertIn(f"    constexpr int32_t plumaMusicCapability = {version};\n    if (plumaMusicCapability > 0) {{\n", cpp)
                self.assertEqual(cpp.count('objectValue->key = "pluma_music";'), 1)
                # tgnet and the catalog say the same version.
                tree.write(patch.MUSIC_SCHEMA_JAVA, source.replace("CAPABILITY = 4;", f"CAPABILITY = {4 - version};"))
                with self.assertRaisesRegex(patch.PatchError, "does not say pluma_music once"):
                    patch.verify_music_schema(tree)
        with self.assertRaisesRegex(patch.PatchError, "CAPABILITY 5, music/pluma_own.tl has"):
            patch.music_capability(source.replace("CAPABILITY = 4;", "CAPABILITY = 5;"))
        with self.assertRaisesRegex(patch.PatchError, "0 definitions"):
            patch.music_capability("")

    def test_damage(self):
        with tempfile.TemporaryDirectory() as d:
            tree = self.upstream(pathlib.Path(d))
            with self.assertRaises(patch.PatchError):
                patch.verify_music_schema(tree)
            patch.music_schema(tree)
            patch.verify_music_schema(tree)
            damage = [(rel, new, old) for rel, old, new in patch.MUSIC_SCHEMA_EDITS]
            damage += [(patch.MESSAGE_OBJECT, new, old) for old, new, _ in patch.MUSIC_UNSUPPORTED]
            damage += [(patch.CONNECTIONS_CPP, '"pluma_music"', '"pluma_cdn"'),
                       (patch.CONNECTIONS_JAVA, "native_init(currentAccount, ", "native_start(currentAccount, "),
                       # Another initConnection, whose params the patch would not know.
                       (patch.CONNECTIONS_CPP, "new initConnection();\n", "new initConnection();\n new initConnection();\n"),
                       (patch.CONNECTIONS_CPP, "(createInitParams());\n", "(createParams());\n")]
            for rel, new, old in damage:
                with self.subTest(rel=rel, damage=new.strip().splitlines()[-1][:60]):
                    text = tree.read(rel)
                    self.assertIn(new, text)
                    tree.write(rel, text.replace(new, old, 1))
                    with self.assertRaises(patch.PatchError):
                        patch.verify_music_schema(tree)
                    tree.write(rel, text)
            patch.verify_music_schema(tree)

    @unittest.skipUnless((UPSTREAM / "TMessagesProj").is_dir(), "no ./upstream (ci/fetch-upstream.sh)")
    def test_real_upstream(self):
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            for rel in self.FILES:
                (root / rel).parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(UPSTREAM / rel, root / rel)
            for p in (UPSTREAM / patch.TGNET).glob("*.cpp"):
                shutil.copyfile(p, root / patch.TGNET / p.name)
            for rel, text in patch.music_sources().items():
                (root / rel).parent.mkdir(parents=True, exist_ok=True)
                (root / rel).write_text(text, encoding="utf-8")
            tree = patch.Tree(root)
            # No layer has an id of the section (the switches of TLRPC and its classes).
            tlrpc = tree.read(patch.TLRPC_JAVA).lower()
            for _, name, number, *_ in self.schema:
                self.assertNotIn(f"0x{number:x};", tlrpc, name)
                self.assertNotIn(f"0x{number:x}:", tlrpc, name)
            # The param goes beside the server's other one (cdn_https), as patch() has them.
            for rel, old, new in patch.CDN_HTTPS_EDITS:
                if rel == patch.CONNECTIONS_CPP:
                    tree.replace(rel, old, new)
            before = {rel: tree.read(rel) for rel in self.FILES}
            patch.music_schema(tree)
            patch.verify_music_schema(tree)
            params = tree.read(patch.CONNECTIONS_CPP)
            start = params.index("JSONValue *ConnectionsManager::createInitParams() {\n")
            body = params[start:params.index("\n}\n", start)]
            self.assertEqual(re.findall(r'objectValue->key = "(\w+)";', body),
                             ["device_token", "data", "installer", "package_id", "tz_offset", "pluma_cdn", "pluma_music", "perf_cat"])
            # What takes the params: tgnet's initConnection and the engine's, which is off.
            self.assertEqual(sum(p.read_text(encoding="utf-8", errors="replace").count("(createInitParams())")
                                 for p in (root / patch.TGNET).glob("*.cpp")), 2)
            # Upstream measures an unsupported message by the layer in these places alone.
            self.assertEqual(before[patch.MESSAGES_STORAGE].count("TLRPC.LAYER"), 2)
            self.assertNotIn("TLRPC.LAYER", tree.read(patch.MESSAGES_STORAGE))
            self.assertEqual(tree.read(patch.MESSAGES_CONTROLLER).count(patch.MUSIC_STAMP), 1)
            # Taken back, the edits leave upstream's files.
            for rel in self.FILES:
                text = tree.read(rel)
                for r, old, new in patch.MUSIC_SCHEMA_EDITS:
                    if r == rel:
                        text = text.replace(new, old)
                if rel == patch.MESSAGE_OBJECT:
                    for old, new, _ in patch.MUSIC_UNSUPPORTED:
                        text = text.replace(new, old)
                if rel == patch.CONNECTIONS_CPP:
                    text = text.replace(patch._music_params(0), "")
                with self.subTest(file=rel):
                    self.assertEqual(text, before[rel])


if __name__ == "__main__":
    unittest.main()
