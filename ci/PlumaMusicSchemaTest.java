package org.telegram.pluma.music;

import org.telegram.tgnet.InputSerializedData;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLMethod;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

// Reads and writes the Music section's objects (TL_plumaMusic) on a JVM. ci/patch_test.py
// (MusicSchemaTest) makes the bytes from music/pluma_own.tl by itself, gives them here line by line
// and compares what comes back:
//   type <class> <bytes>            the class reads the object, and writes it
//   hook <kind> <bytes>             the same through <kind>FromConstructor, as TLRPC asks for it
//   method <class> <field>|<kind>|<bytes>...   the request with these fields is written
//   response <class> <bytes>        the method reads its answer, and the answer is written
public final class PlumaMusicSchemaTest {
    public static void main(String[] args) throws Exception {
        stamps();
        final BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.US_ASCII));
        for (String line = in.readLine(); line != null; line = in.readLine()) {
            final String[] words = line.split(" ");
            final TLObject object;
            if ("method".equals(words[0])) {
                object = type(words[1]).getDeclaredConstructor().newInstance();
                for (int i = 2; i < words.length; i++) {
                    final String[] field = words[i].split("\\|", -1);
                    object.getClass().getField(field[0]).set(object, value(field[1], new SerializedData(bytes(field[2]))));
                }
            } else {
                final SerializedData stream = new SerializedData(bytes(words[2]));
                if ("type".equals(words[0])) {
                    object = read(type(words[1]), stream);
                } else if ("hook".equals(words[0])) {
                    final Method hook = TL_plumaMusic.class.getMethod(words[1] + "FromConstructor", int.class);
                    if (hook.invoke(null, 0x1cb5c415) != null) {
                        throw new AssertionError(words[1] + ": an object of an unknown constructor");
                    }
                    object = (TLObject) hook.invoke(null, stream.readInt32(true));
                    object.readParams(stream, true);
                } else if ("response".equals(words[0])) {
                    final TLMethod<?> method = (TLMethod<?>) type(words[1]).getDeclaredConstructor().newInstance();
                    object = method.deserializeResponse(stream, stream.readInt32(true), true);
                } else {
                    throw new AssertionError(line);
                }
                if (stream.remaining() != 0) {
                    throw new AssertionError(line + ": " + stream.remaining() + " bytes left");
                }
                // Only a build that does not declare the capability draws the section's media as unsupported.
                if (object instanceof TLRPC.MessageMedia && PlumaMusicSchema.isUnsupported((TLRPC.MessageMedia) object) != (PlumaMusicSchema.CAPABILITY == 0)) {
                    throw new AssertionError(line + ": drawn as " + (PlumaMusicSchema.CAPABILITY == 0 ? "supported" : "unsupported"));
                }
                standIn(line, object);
            }
            final SerializedData out = new SerializedData();
            object.serializeToStream(out);
            System.out.println(hex(out.toByteArray()));
        }
    }

    // What the media of a message is to the rest of the app: a music file with the names of the track,
    // under an id no document of the server has, or the card of a link.
    private static void standIn(String line, TLObject object) {
        if (object instanceof TL_plumaMusic.TL_messageMediaPlumaTrack) {
            final TL_plumaMusic.TL_messageMediaPlumaTrack media = (TL_plumaMusic.TL_messageMediaPlumaTrack) object;
            final TLRPC.TL_document file = (TLRPC.TL_document) media.document;
            final TLRPC.DocumentAttribute audio = file.attributes.get(0);
            check(file.id == -media.track.id && audio.title.equals(media.track.title) && audio.performer.equals(media.track.performer)
                    && audio.duration == media.track.duration, line + ": the file is not the track's");
        } else if (object instanceof TL_plumaMusic.TL_messageMediaPlumaAlbum || object instanceof TL_plumaMusic.TL_messageMediaPlumaPlaylist) {
            final TLRPC.WebPage card = ((TLRPC.MessageMedia) object).webpage;
            final String title = object instanceof TL_plumaMusic.TL_messageMediaPlumaAlbum ? ((TL_plumaMusic.TL_messageMediaPlumaAlbum) object).album.title
                    : ((TL_plumaMusic.TL_messageMediaPlumaPlaylist) object).playlist.title;
            check(TL_plumaMusic.CARD.equals(card.type) && title.equals(card.title), line + ": the card is not the album's or the playlist's");
        }
    }

    // Every build that knows more, by the capability or by the layer, asks again for what an older
    // one kept; the same build does not.
    private static void stamps() {
        check(PlumaMusicSchema.stamp(237, 0) == 237, "without the capability: upstream's value");
        check(PlumaMusicSchema.stamp(237, 1) > PlumaMusicSchema.stamp(237, 0), "the capability grows");
        check(PlumaMusicSchema.stamp(237, 1) > PlumaMusicSchema.stamp(400, 0), "the capability grows, from a later layer");
        check(PlumaMusicSchema.stamp(238, 1) > PlumaMusicSchema.stamp(237, 1), "the layer grows");
        check(PlumaMusicSchema.stamp(237, 2) > PlumaMusicSchema.stamp(238, 1), "the next capability");
        check(PlumaMusicSchema.unsupportedStamp() == PlumaMusicSchema.stamp(TLRPC.LAYER, PlumaMusicSchema.CAPABILITY), "the build's");
        check(PlumaMusicSchema.isUnsupported(new TLRPC.TL_messageMediaUnsupported()), "Telegram's unsupported");
        check(!PlumaMusicSchema.isUnsupported(new TLRPC.TL_messageMediaEmpty()), "Telegram's media");
        check(!PlumaMusicSchema.isUnsupported(null), "no media");
    }

    private static void check(boolean condition, String what) {
        if (!condition) {
            throw new AssertionError(what);
        }
    }

    private static Class<? extends TLObject> type(String name) throws Exception {
        final String outer = name.startsWith("TLRPC.") ? "org.telegram.tgnet.TLRPC$" : "org.telegram.pluma.music.TL_plumaMusic$";
        return Class.forName(outer + name.substring(name.indexOf('.') + 1)).asSubclass(TLObject.class);
    }

    private static TLObject read(Class<? extends TLObject> type, SerializedData stream) throws Exception {
        final Method read = type.getMethod("TLdeserialize", InputSerializedData.class, int.class, boolean.class);
        return (TLObject) read.invoke(null, stream, stream.readInt32(true), true);
    }

    private static Object value(String kind, SerializedData stream) throws Exception {
        switch (kind) {
            case "true":
                return true;
            case "int":
                return stream.readInt32(true);
            case "long":
                return stream.readInt64(true);
            case "string":
                return stream.readString(true);
            default:
                if (!kind.startsWith("[")) {
                    return read(type(kind), stream);
                }
                // A list: its constructor, its size and its elements.
                stream.readInt32(true);
                final int size = stream.readInt32(true);
                final ArrayList<Object> list = new ArrayList<>();
                for (int i = 0; i < size; i++) {
                    list.add(value(kind.substring(1), stream));
                }
                return list;
        }
    }

    private static byte[] bytes(String hex) {
        final byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }

    private static String hex(byte[] bytes) {
        final StringBuilder out = new StringBuilder();
        for (byte b : bytes) {
            out.append(String.format("%02x", b));
        }
        return out.toString();
    }
}
