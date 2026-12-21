package org.telegram.pluma.music;

import org.telegram.tgnet.TLRPC;

// What this build says of the Music section's schema (TL_plumaMusic; ADR 0077 of the server
// repository, sections 6 and 8).
public final class PlumaMusicSchema {
    // The version of the capability "music" (music/pluma_own.tl) the build declares to the server, as
    // pluma_music in the params of initConnection (ci/patch.py writes it into tgnet from here). The
    // server sends the section's constructors only to those who declare it, so it stays 0, which
    // declares nothing, until the app shows a track, an album and a playlist in a message; task 156
    // of the server repository makes it 1.
    public static final int CAPABILITY = 0;

    private PlumaMusicSchema() {
    }

    // The schema a message was unsupported by, kept with it in the database (MessagesStorage,
    // fixUnsupportedMedia): one kept under a lower stamp is asked for again when it is shown
    // (MessagesController, processLoadedMessages). Upstream keeps the layer alone, which a build
    // that learns the section's constructors does not raise.
    public static int unsupportedStamp() {
        return stamp(TLRPC.LAYER, CAPABILITY);
    }

    // Grows with the capability and, for the same capability, with the layer; without one it is
    // upstream's value.
    static int stamp(int layer, int capability) {
        return (capability << 16) + layer;
    }

    // A message drawn as one this version does not support: the section's media are, until their
    // bubbles come (task 150 of the server repository); the message itself keeps them.
    public static boolean isUnsupported(TLRPC.MessageMedia media) {
        return media instanceof TLRPC.TL_messageMediaUnsupported || media instanceof TL_plumaMusic.MessageMediaPlumaMusic;
    }
}
