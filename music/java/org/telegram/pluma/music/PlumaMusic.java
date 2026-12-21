package org.telegram.pluma.music;

// The entry of the Music section (ADR 0077 of the Pluma server): what the app opens to show the
// section. Nothing opens it yet; the place of News in the tabs is the section's later (task 145
// of the server repository), behind the server's pluma_music.
public final class PlumaMusic {
    private PlumaMusic() {
    }

    // The section's screen, a fragment for the app's stack of screens.
    public static PlumaMusicActivity createScreen() {
        return new PlumaMusicActivity();
    }
}
