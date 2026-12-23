# TrailScout — Design-Spezifikation (Stand 2026-12-01)

Einheitlich mit den anderen Apps des Besitzers: TrailScout übernimmt die **Regeln und die Token-Struktur** der
WhisperLoom-Android-UX-Spezifikation (`docs/design/ux-spec-v3.md` im Repo whisperloom-android, §1.3, §3, §4), aber
eigene Farben (außer dem Akzent, siehe §2) und eigene Motive. Die Bedienung ist fest dunkel, **die Karte bleibt hell** (Kartenstil
`assets/style/light.json` unverändert). Abläufe ändern sich durch das Design nicht.

## 1. Name

- Sichtbarer Name überall: **TrailScout** (Launcher, Titel, „Teilen“/„Öffnen mit“: „Zu TrailScout hinzufügen“,
  GPX-Kennung `creator`, Version in den Einstellungen unter „Über TrailScout“).
- Bleibt: `applicationId` und Pakete `de.ctreitges.locuscraft`, Repo und Ordner `locus-craft` (Daten auf dem Handy,
  Update ohne Neuinstallation). Hinweise auf die fremde App Locus als Austauschpartner bleiben („GPX – für Locus …“).

## 2. Farben (fest dunkel, `res/values/colors.xml` mit Präfix `ts_` = einzige Farbquelle)

Compose liest die Werte per `colorResource()` in `darkColorScheme` und `LocalTsColors` (`ui/theme/Theme.kt`);
`TsPalette` (`ui/theme/Color.kt`) ist die Kotlin-Fassung für Tests, `TrailScoutThemeTest` prüft Gleichheit.
Kein Dynamic Color, kein `isSystemInDarkTheme()`.

**Akzent Türkis** (dieselbe Familie wie WhisperLoom `loom_primary`, seit 02.12.; vorher Moos-Grün
`#A8DB6E`/`#1C3700`/`#2E5011`/`#C9F59A`), Sekundär **Sandstein**
(Wege, Fels), Tertiär **Bergsee-Blau**. Flächen grünlich-grau statt blaugrau.

| Rolle | Hex | Verwendung |
|---|---|---|
| `background` / `surface` | `#0F1311` | Fenster, Scaffold, Statusleisten-Grund |
| `surfaceContainerLowest` | `#0A0D0B` | — |
| `surfaceContainerLow` | `#161B18` | — |
| `surfaceContainer` | `#1B211D` | Karten (Ordner, Karten-Liste, Offline-Routen), untere Leisten (Status, Planer, Aufzeichnung, Koordinaten), Quellenangabe |
| `surfaceContainerHigh` | `#252C27` | gewählte Karte, Dialoge, Standort-Hinweis über der Karte |
| `surfaceContainerHighest` | `#2F3731` | Schalter-Spur, Fortschritts-Spur |
| `surfaceBright` | `#353E38` | Menüs |
| `onSurface` | `#E3E9E3` | Haupttext |
| `onSurfaceVariant` | `#BAC5BC` | Sekundärtext, Beschriftung der Live-Werte |
| `outline` | `#8A968D` | Feld-, Kachel- und Schalter-Ränder, Platzhalter |
| `outlineVariant` | `#3B463E` | nur dekorativ (Trennlinien), nie Text, nie Knopfrand (1,6:1) |
| `primary` / `onPrimary` | `#6FD9C7` / `#00382F` | Hauptknöpfe unter der Karte und in Bildschirmen, Auswahl-Rahmen |
| `primaryContainer` / `onPrimaryContainer` | `#0F5B50` / `#B4F2E6` | „Route planen“ und „Folgen“ über der Karte, gewählte Symbol-Kachel |
| `secondary` / `onSecondary` | `#D3C6A4` / `#37301A` | — |
| `secondaryContainer` / `onSecondaryContainer` | `#4D462F` / `#EFE3C2` | Tonal-Knöpfe („Koordinaten“, „Standort teilen“, „Pause“, „Folgt“) |
| `tertiary` / `onTertiary` | `#9DCBF5` / `#00324F` | — |
| `tertiaryContainer` / `onTertiaryContainer` | `#1E4A6B` / `#CFE5FF` | — |
| `error` / `onError` | `#FFB4AB` / `#690005` | Löschen-Knöpfe, Fehlertexte am Feld |
| `errorContainer` / `onErrorContainer` | `#93000A` / `#FFDAD6` | — |

Zusatz-Tokens (`MaterialTheme.ts.*`):

| Token | Hex | Verwendung |
|---|---|---|
| `recording` / `onRecording` | `#FF4D4D` / `#1A0508` | „Stopp“ in der Aufzeichnungs-Leiste |
| `recordingContainer` / `recordingText` | `#4A0F12` / `#FF8A80` | „Aufzeichnen“ über der Karte |
| `success`, `successContainer` / `onSuccessContainer` | `#7FDCA0`, `#123D25` / `#B5F3CA` | Erfolg (bisher ungenutzt; `success` ist so hell wie `primary` und im Farbton nah — vor dem ersten Einsatz von Türkis absetzen) |
| `warning`, `warningContainer` / `onWarningContainer` | `#FFC85C`, `#4A3600` / `#FFE3A8` | Warnung (bisher ungenutzt) |
| `disabledContainer` / `disabledContent` | `#252C27` / `#8A968D` | ausgegraute Knöpfe (M3-Standard wäre ≈ 2,9:1) |

Aufnahme-Rot, Fehler, Erfolg und Warnung sind bewusst dieselben Signalfarben wie in WhisperLoom (gleiche Bedeutung in
allen Apps).

**Kontrast** (WCAG 2.2 AA): jede genutzte Text-Paarung ≥ 4,5:1, Ränder und Grafik ≥ 3:1. `PaletteContrastTest`
rechnet alle Paarungen mit den Werten aus `colors.xml` nach, auch die Knöpfe über der hellen Karte gegen die
Kartenflächen aus `light.json` und die Zeilen ausgeblendeter Ordner (Deckkraft `TsPalette.HIDDEN_ALPHA` = 0,7).

**Über der Karte:** Bedienelemente dunkel (`primaryContainer`, `secondaryContainer`, `recordingContainer`,
`surfaceContainer`) — sie heben sich auf jeder hellen Kartenfläche ≥ 4,5:1 ab (Test-Grenze 3:1; knappste Paarung
`primaryContainer` auf der Grünfläche `#99D2BB` ≈ 4,67:1). Karten-Layer (Tracks, Planer-Linie,
Punkte, Ziel-Markierung) behalten ihre eigenen Farben für die helle Karte.

## 3. Typografie

M3-Type-Scale mit Systemschrift Roboto, kein eingebetteter Font, mit eigenen Größen in `ui/theme/Typography.kt`
(`TsTypography`). **Keine Stufe unter 16 sp** (`TypographyTest`), damit auch Texte lesbar bleiben, die Material selbst
setzt (Dialogknöpfe, Feldbeschriftung). Bildschirme nennen die Stufe (`MaterialTheme.typography.…`), keine eigene
`fontSize`; `Text` in einem Knopf bekommt `labelLarge` von selbst.

| Stufe | Größe / Zeile | Verwendung |
|---|---|---|
| `headlineSmall` | 24 / 32 sp (M3) | Überschrift im Bildschirm-Kopf, Titel von Rückfragen |
| `titleLarge` | 22 / 28 sp | Hauptknopf, große Eingabefelder, Abschnitte |
| `titleMedium` | 18 / 26 sp | Überschrift einer Karte oder Zeile |
| `bodyLarge` | 18 / 26 sp | Fließtext, Meldungen, Fehler am Feld, Menüeinträge |
| `labelLarge` | 18 / 24 sp | alle übrigen Knöpfe |
| `bodyMedium` | 16 / 24 sp | Nebentext |
| `titleSmall`, `bodySmall`, `labelMedium`, `labelSmall` | 16 / 22 sp | kleinste Beschriftung |

Noch größere Zahlen (Live-Werte) nehmen `headlineLarge` oder `displaySmall`. Ausnahme ist die Quellenangabe auf der
Karte (feste Größe, kein Bedientext). `fontScale` wird respektiert: Mindesthöhen statt fester Höhen, Text bricht um.

## 4. Layout-Tokens (`ui/theme/Dimens.kt`, nach WhisperLoom §1.3)

| Token | Wert | Verwendung |
|---|---|---|
| `screenPadding` | 20 dp | Seitenrand aller Bildschirme und Leisten |
| `itemSpacing` | 16 dp | Abstand zwischen Karten |
| `cardPadding` | 20 dp | Innenabstand von Karten |
| `sectionSpacing` | 24 dp | Abstand zwischen Abschnitten |
| `cardRadius` | 20 dp | Karten-Ecken (`MaterialTheme.shapes.large`) |
| `buttonHeight` | 56 dp | Primär- und Sekundärknöpfe (voll rund, M3-Standard) |
| `heroButtonHeight` | 64 dp | große Knöpfe über der Karte und Hauptaktion eines Bildschirms |
| `minTouch` | 48 dp | kleinste Trefferfläche |

Primär = gefüllter Knopf, Sekundär = Tonal bzw. umrandet, Tertiär = Text-Knopf. Umrandete Knöpfe nur über
`TsOutlinedButton` (Rand `outline`, über 3:1 — M3 nähme `outlineVariant`).
Kartenbildschirm: Karte bis zum oberen Rand mit dunklem Verlauf hinter der Statusleiste, darauf nur Nadel, Plus/Minus und
Folgen; unten die Leiste Aufzeichnen · Menü · Punkt hier (`MapBar`), alles Weitere im Menü (`ToolboxSheet`, je Funktion
eine Zeile in `MenuEntries.kt`). Maße und Zustände: `docs/design/map-screen.md`. Meldungen liegen in jedem
Zustand als `TsMessageBar` auf der Karte über der Leiste (`MapMessages`, map-screen.md §2.6), höchstens eine zugleich. Nach
„Stopp“ ist jeder Knopf ganz zu sehen oder durch Rollen ganz erreichbar. Normal stehen alle, nur der Text darüber rollt, und
240 dp Karte bleiben frei; brauchen die Knöpfe den Platz, bis hinunter zu 96 dp. Reicht das nicht, rollen die übrigen Knöpfe
mit dem Text, „Verwerfen“ und „Schließen“ stehen. Weniger als 96 dp Karte gibt es nur, wenn ein Knopf sonst nicht ganz in den
rollenden Teil passte: Knöpfe gehen der Karte vor. Reicht es auch ganz ohne Karte nicht (hohe Abbiege-Karte, Meldung und
Planer zugleich), rollt das ganze Feld samt diesen beiden, auf niedrigem Bildschirm die ganze Leiste. Auch hochkant rollt die ganze Leiste,
sobald für das Feld weniger als sein höchster Knopf übrig bliebe. Wird es neben einem aufgeklappten Bereich eng, weicht zuerst
die Karte, dann die Meldung bis auf eine Zeile und ihre Knöpfe, dann der rollende Teil des Bereichs; seine Hauptknöpfe stehen.
Bliebe vom rollenden Teil weniger als ein ganzer Knopf, rollt die ganze Leiste, und die Zeile mit der Reststrecke steht oben, bis
jemand rollt. Zugeklappt gehen diese Zeile und die untere Leiste vor: Die Meldung liegt notfalls auf der Abbiege-Karte, erst danach rollt
die Leiste.
Den Hinweis auf das lange Tippen zeigt das Menü. Quellenangabe klein unten links über
MapLibre-Logo und (i), Tippen öffnet den
vollen Wortlaut; darüber der Maßstab. Knopfreihen und Vorschlags-Chips brechen
um, statt abgeschnitten zu werden oder seitlich zu scrollen. System-Leisten randlos mit hellen
Symbolen (`enableDarkEdgeToEdge()`), Fenster-Hintergrund `ts_background` schon vor dem ersten Compose-Frame.

## 5. Symbole und Icons

### 5.1 Bediensymbole (nach WhisperLoom §3.3)

Material Symbols Rounded, Weight 400, Fill 0, 24 dp, aus `github.com/google/material-design-icons`
(`symbols/android/<name>/materialsymbolsrounded/<name>_24px.xml`, Apache 2.0, Lizenz in
`assets/licenses/material-symbols-Apache-2.0.txt`). Je Symbol `res/drawable/ic_<name>.xml` mit Quellkommentar, ohne
`android:tint` (Farbe per Compose `tint` bzw. `LocalContentColor` des Knopfs). Keine Emojis in Code und Texten
(`IconResourcesTest`). In Knöpfen steht das Symbol dekorativ vor dem Text (`IconLabel`, 24 dp, 8 dp Abstand).

| Wo | Symbole |
|---|---|
| Punkt-Symbole (gespeicherter Schlüssel → Symbol) | PIN `location_on` · STAR `star` · FLAG `flag` · HOUSE `home` · PARKING `local_parking` · FOOD `restaurant` · WATER `water_drop` · VIEW `landscape` · CHURCH `church` · TREE `park` · CAMERA `photo_camera` · DANGER `warning` |
| Aktivität (Bibliothek, Speichern, Profil, Planer) | Wandern `hiking` · Rad `directions_bike` |
| Karte, Leiste und Menü | eigene Zeichen `ic_ts_*` mit festen Farben (map-screen.md §5.1), nie eingefärbt · Plus `add` · Minus `remove` · Pausiert `pause` |
| Aufzeichnung | Pause `pause` · Weiter `play_arrow` · Stopp `stop` |
| Planer | Punkt löschen `delete` · Fertig `check` · Mein Standort als Start `my_location` · Speichern `save` · Teilen `share` · Beenden `close` · Offline-Routen laden `download` |
| Bibliothek | Ordner `folder` · Teilen `share` · Löschen `delete` |
| In der Nähe (Kacheln, 32 dp über dem Text) | Einkehr `restaurant` · Trinkwasser `water_drop` · Schutzhütte `home` · WC `wc` · Bus & Bahn `directions_bus` · Parkplatz `local_parking` · Aussicht `landscape` · Arzt & Apotheke `medical_services` |

Die gespeicherten Schlüssel der Punkte bleiben unverändert (`IconResourcesTest.pointSymbolKeysStayTheSame`); nur die
Darstellung wechselt. **Auf der Karte** (`PointLayer.symbolBitmap`): Kreis 40 dp in `ts_primaryContainer` mit weißem
Rand (7 %), darin das Symbol in `ts_onPrimaryContainer` (Innenabstand 22 %); Kontraste Symbol/Kreis und Kreis/hellste
und dunkelste Kartenfläche ≥ 3:1 in `PaletteContrastTest`.

### 5.2 Launcher-Icon (adaptiv, nach WhisperLoom §4, eigenes Motiv)

Ebenen 108 × 108 dp, Safe-Zone Kreis Radius 33 um (54,54), flach, keine Schatten. `LauncherIconSafeZoneTest` prüft
jeden Pfadpunkt samt halber Strichstärke.

- **Hintergrund** `ic_launcher_background.xml`: flache Vollfläche `@color/ts_primaryContainer` (`#0F5B50`) — dunkles
  Türkis; Kontraste der Icon-Ebenen in `PaletteContrastTest`. Alle Icon-Farben per `@color/ts_*` (einzige Farbquelle, Test).
- **Vordergrund** `ic_launcher_foreground.xml` — „Berg mit Pfad und Gipfelfahne“:
  1. Berg `M28,74 L48,42 L58,57 L65,47 L80,74 Z`, Fill `ts_primary`; weitester Punkt (28,74)/(80,74)
     32,8 dp von der Mitte.
  2. Pfad in Kehren `M44,74 C52,70 56,68 50,64 C45,60 46,57 52,55 C55,54 50,50 48,46`, Strich 3 rund, `ts_onPrimary`.
  3. Fahnenstange `M48,42 L48,29`, Strich 2,5 rund, Fahne `M48,29 L59,32.5 L48,36 Z`, beide `ts_secondary`.
- **Monochrom** `ic_launcher_monochrome.xml`: Berg, Stange (Strich 3) und Fahne in `#FFFFFF`, ohne Pfad.
- `mipmap-anydpi-v26/ic_launcher.xml` und `ic_launcher_round.xml` (gleiche Ebenen), Manifest `android:icon`/`roundIcon`.

### 5.3 Teilen-Ziel-Icon („Zu TrailScout hinzufügen“)

`mipmap-anydpi-v26/ic_share_target.xml` an `ImportActivity`: gleicher Hintergrund; Vordergrund
`ic_share_foreground.xml` = kleinerer Berg links `M28,72 L44,46 L52,58 L57,51 L68,72 Z` (`ts_primary`) und rechts ein Pfeil
nach unten in eine Ablage `M78,36 L78,54 M72,48 L78,54 L84,48 M72,62 L84,62` (Strich 3,5 rund, `ts_secondary`) — Lesart
„Datei kommt in die App“. Weitester Punkt (84,62) + Strich = 32,8 dp. Monochrom `ic_share_monochrome.xml` analog in Weiß.

### 5.4 Benachrichtigungs-Symbol

`drawable/ic_stat_trailscout.xml`, 24 × 24, reine Silhouette Weiß auf transparent: Berg
`M3,20 L9.5,9 L13,14.5 L15.5,11 L21,20 Z`, Stange `M9.5,9 L9.5,3.5` (Strich 1,5 rund), Fahne
`M9.5,3.5 L14,5.25 L9.5,7 Z`; 2 dp Rand frei (Test). `setColor(ts_primary)`, während der Aufnahme `ts_recording`
(`NotificationLookTest`).

## 6. Bausteine (`ui/components/`)

Jeder neue oder umgestellte Bildschirm nimmt diese Bausteine statt eigener. Muster: `CoordinateEntryScreen`
(`ui/CoordinateScreens.kt`). Tests je Baustein in `app/src/test/…/ui/components/`; `show(fontScale)`, `isHeading` und
`assertFullyReadable()` aus `ComponentTestSupport.kt` passen auch für Bildschirm-Tests.

| Baustein | Wofür |
|---|---|
| `TsTopBar` | Kopf jedes Vollbilds: Pfeil „Zurück“ links, Überschrift, höchstens eine Aktion rechts |
| `TsFormScaffold` | Formular: Kopf, scrollende Felder, „Abbrechen“ links und „Speichern“ rechts fest unten |
| `tsImePadding()` | Abstand zur Tastatur; `ScreenOverlay`, `ImportActivity` und `TsFormScaffold` haben ihn schon |
| `TsPrimaryButton` / `TsSecondaryButton` | Hauptknopf (64 dp, höchstens einer je Bildschirm) / Nebenknopf (56 dp, umrandet) |
| `TsMessageBar` mit `TsMessage` | Erfolg, Hinweis oder Fehler direkt am Auslöser, mit Knopf, wird vorgelesen |
| `TsConfirmDialog` | Rückfrage mit Titel und Knopf, der die Tat nennt |
| `TsMoreMenu` mit `TsMenuItem` | „Mehr“ (drei Punkte) für seltene Aufgaben |

**Ansicht** (Bibliothek, Suche, Kompass …): Kopf fest oben, kein „Schließen“ oder „Zur Karte“ mehr am Ende.

```kotlin
Column(modifier.fillMaxSize()) {
    TsTopBar(stringResource(R.string.x_title), onBack = onClose, action = {
        TsMoreMenu(listOf(
            TsMenuItem(stringResource(R.string.share), R.drawable.ic_share, onClick = onShare),
            TsMenuItem(stringResource(R.string.library_delete), R.drawable.ic_delete, destructive = true, onClick = onDelete),
        ))
    })
    LazyColumn(Modifier.weight(1f)) { … }
}
```

`onBack` tut dasselbe wie der `BackHandler` des Bildschirms. Löschen steht im Menü zuletzt.

**Formular:** Felder in den Inhalt, ohne eigenen Seitenrand und ohne eigenes `verticalScroll`.

```kotlin
TsFormScaffold(
    title = stringResource(R.string.save_title),
    onCancel = onCancel,           // auch der Pfeil oben
    onSave = onSave,
    modifier = modifier,           // Modifier.padding(padding) des äußeren Scaffold
    saveEnabled = name.isNotBlank(),
) { OutlinedTextField(…) }
```

`saveLabel` und `cancelLabel` ersetzen die Texte. Passen die Knöpfe nicht nebeneinander, stehen sie untereinander, die
Hauptaktion oben. Bei wenig Höhe (Querformat mit Tastatur) scrollen sie mit den Feldern. Keine `LazyColumn` im Inhalt.

**Meldung:** Zustand `TsMessage?` im Bildschirm oder Controller, die Leiste steht beim Auslöser.

```kotlin
TsMessageBar(
    message = message,             // null = keine Leiste
    onDismiss = { message = null },
    onAction = ::retry,            // nur mit actionLabel
)
message = TsMessage(TsMessageKind.ERROR, text, actionLabel = stringResource(R.string.x_retry))
```

Nur ein Erfolg ohne Knopf verschwindet von selbst (10 s, mit Vorleser länger). Hinweise, Fehler und alles mit Knopf
bleiben, bis der Nutzer schließt oder ein neuer Versuch beginnt (dann `message = null` setzen). Fehler nie als Erfolg
oder Hinweis melden: Die Art bestimmt Farbe, Symbol und das vorgelesene Wort davor.

**Rückfrage:** nur vor Endgültigem oder Teurem.

```kotlin
TsConfirmDialog(
    title = "Aufzeichnung verwerfen?", text = "Alle Punkte werden gelöscht.", confirmLabel = "Verwerfen",
    onConfirm = onDiscard, onDismiss = { asking = false }, destructive = true,
)
```

(Texte in `strings.xml`; hier zur Lesbarkeit ausgeschrieben.) Der Knopf nennt die Tat, nie „OK“ oder „Ja“.

Neue Symbole nach §5.1: Zurück `arrow_back` · Mehr `more_vert` · Erfolg `check_circle` · Hinweis `info` · Fehler `error`.
