package btools.router;

import java.util.Collections;
import java.util.List;

/**
 * Liest die Abbiege-Hinweise eines BRouter-Ergebnisses. Die Felder von {@link VoiceHint} sind in BRouter 1.7.10
 * paketintern; diese Klasse liegt deshalb im selben Paket und gibt sie nur lesend weiter. Bei einer neuen
 * BRouter-Version prüft {@code BRouterEngineTest} (echte Route mit Hinweisen), dass die Felder noch passen.
 *
 * Quelle: BRouter 1.7.10, brouter-core/src/main/java/btools/router/VoiceHint.java, VoiceHintList.java, OsmTrack.java
 */
public final class LcHintAccess {
    private LcHintAccess() {
    }

    public static List<VoiceHint> hints(OsmTrack track) {
        return track.voiceHints == null ? Collections.emptyList() : track.voiceHints.list;
    }

    public static int command(VoiceHint hint) {
        return hint.cmd;
    }

    public static int indexInTrack(VoiceHint hint) {
        return hint.indexInTrack;
    }

    public static float angle(VoiceHint hint) {
        return hint.angle;
    }

    public static double distanceToNext(VoiceHint hint) {
        return hint.distanceToNext;
    }

    /**
     * Ausfahrt im Kreisverkehr: 1, 2, … bzw. -1, -2, … je nach Drehsinn (Befehl RNDB/RNLB), sonst 0.
     * Quelle: {@code VoiceHint.getExitNumber()}.
     */
    public static int roundaboutExit(VoiceHint hint) {
        return hint.getExitNumber();
    }
}
