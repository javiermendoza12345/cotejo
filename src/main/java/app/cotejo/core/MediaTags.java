package app.cotejo.core;

import java.io.File;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.tag.FieldKey;
import org.jaudiotagger.tag.Tag;
import org.jaudiotagger.tag.TagField;

/** Reads audio tags (MP3, FLAC, OGG, MP4/AAC, WAV, WMA). */
public final class MediaTags {
    public static final String MASKS = "*.mp3;*.flac;*.ogg;*.m4a;*.mp4;*.aac;*.wma;*.wav;*.aif;*.aiff";
    private static final Logger LOG = Logger.getLogger("org.jaudiotagger");

    private MediaTags() {}

    public static Map<String, String> read(File f) {
        LOG.setLevel(Level.OFF);
        Map<String, String> m = new LinkedHashMap<>();
        try {
            AudioFile a = AudioFileIO.read(f);
            m.put("Formato", a.getAudioHeader().getFormat());
            m.put("Duración (s)", String.valueOf(a.getAudioHeader().getTrackLength()));
            m.put("Tasa de bits", a.getAudioHeader().getBitRate());
            m.put("Frecuencia", a.getAudioHeader().getSampleRate());
            m.put("Canales", a.getAudioHeader().getChannels());
            Tag t = a.getTag();
            if (t != null) {
                FieldKey[] keys = {FieldKey.TITLE, FieldKey.ARTIST, FieldKey.ALBUM, FieldKey.ALBUM_ARTIST, FieldKey.YEAR, FieldKey.TRACK, FieldKey.GENRE, FieldKey.COMPOSER, FieldKey.COMMENT};
                String[] names = {"Título", "Artista", "Álbum", "Artista del álbum", "Año", "Pista", "Género", "Compositor", "Comentario"};
                for (int i = 0; i < keys.length; i++) {
                    try { m.put(names[i], t.getFirst(keys[i])); } catch (RuntimeException ignored) { m.put(names[i], ""); }
                }
                for (Iterator<TagField> it = t.getFields(); it.hasNext();) {
                    TagField x = it.next();
                    String v = x.isBinary() ? "(" + x.getRawContent().length + " bytes)" : x.toString();
                    m.merge("[" + x.getId() + "]", v, (p, q) -> p + "; " + q);
                }
            }
        } catch (Exception e) {
            m.put("Error", String.valueOf(e.getMessage()));
        }
        return m;
    }
}
