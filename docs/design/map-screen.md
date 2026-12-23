# Kartenbildschirm und Menü (Spezifikation)

Verbindlich für TF-SHELL, TF-PANELS und TF-WIRE. Gewählt am 22.12.2026: Variante C „Register“ mit Icons „Wegmarke“
(der Besitzer kann noch umentscheiden). Diese Datei geht `ux-spec.md` vor, soweit es
um Kartenbildschirm, Leisten und Menü geht. Bilder aller Varianten: Arbeitsordner TF-DESIGN, `variants/`.

Maße in dp bei 411 × 923 dp, Schrift in sp. Farben sind Tokens aus `res/values/colors.xml` (`ts_`),
Schriftgrößen Stufen aus `TsTypography` (ux-spec §3, keine unter 16 sp), Bausteine aus `ui/components/` (ux-spec §6).
Die Höhen sind an gerenderten Entwürfen gemessen, nicht in der App. „200 %“ meint die größte Android-Schriftstufe.

## 1. Aufbau

| Teil | Maß | Inhalt |
|---|---|---|
| Karte | vom oberen Bildschirmrand bis zur Oberkante der Leiste, in Ruhe 771 dp ohne Statusleiste (mindestens 750) | mit `clipToBounds()`, nichts scheint unter der Leiste durch (K2) |
| Verlauf hinter der Statusleiste | Höhe der Statusleiste (`WindowInsets.statusBars`) plus 24 | `ts_background` mit fester Deckung 80 % bis zur Unterkante der Statusleiste, darunter auf 0 %. Weiße Symbole haben so überall mindestens 10:1 auf heller Karte (nötig 3:1, das wären 45 % Deckung). Beim Navigieren liegt dort die Abbiege-Karte, 8:1 |
| Kompassnadel | 56 × 56, links 12, 8 unter Statusleiste oder Abbiege-Karte | zeigt den geltenden Drehmodus (Abschnitt 1.1); Tippen öffnet das Blatt „Kartendrehung“. Zeichen und „N“ in dp gezeichnet, wachsen nicht mit (M8) |
| Plus/Minus | 56 × 112, rechts 12, 12 über „Folgen“ | zwei Ziele je 56 × 56 |
| Folgen | 56 × 56, rechts 12, 30 über der Leiste | Zustände in Abschnitt 3 |
| Maßstab, Quellenangabe | links 12, Quellenangabe 5 über der Leiste, Maßstab darüber | 12 dp Schrift, wächst nicht mit; Tippen auf die Quellenangabe öffnet den vollen Wortlaut (K20) |
| Untere Leiste | 80 hoch (92 ab Schrift 150 %), `surfaceContainer`, bis zum Bildschirmrand, Inhalt mit `navigationBarsPadding()` | Aufzeichnen · Menü · Punkt hier; Seiten gleich breit, Menü genau in der Mitte. Planen, Ziel und Messen belegen die drei Plätze anders (Abschnitt 2.3) |
| Platz in der Leiste | mindestens 64 hoch, Symbol 28, Text `labelMedium` (16 sp) darunter, einzeilig | Text wächst bis höchstens 24 dp, damit „Aufzeichnen“ ganz lesbar bleibt |
| Menü-Knopf | `primary` / `onPrimary`, Ecken 22, seitlich 22 Innenabstand | einzige gefüllte Fläche der Leiste |

Höchstens vier Bedienelemente liegen auf der Karte: Kompassnadel, Plus, Minus, Folgen. Entworfen ist für das Hochformat; quer bleibt erlaubt und bedienbar (Abschnitt 2.7).

### 1.1 Kompassnadel: Zeichen und Blatt „Kartendrehung“

Das rote „N“ zeigt immer nach Norden, das Zeichen den Modus. Die Formen unterscheiden sich auch ohne Farbe.

| Gilt gerade | Zeichen | dreht mit Norden |
|---|---|---|
| Norden oben | großes „N“ (24 dp), darüber ein Dreieck | ja |
| Gehrichtung oben | Pfeilspitze nach oben, dahinter zwei Punkte als gegangener Weg; „N“ (13 dp) am Rand | nur das „N“ |
| Blickrichtung oben | Punkt, darüber ein offener Fächer als Blickfeld; „N“ am Rand | nur das „N“ |
| von Hand gedreht | schlichte Nadel mit zwei Hälften; „N“ an der roten Spitze | ja |

- Gehrichtung oder Blickrichtung gewählt, aber die Karte folgt nicht: dasselbe Zeichen nur als Umriss. Die Wahl gilt weiter, die Karte dreht erst mit dem Folgen wieder mit.
- Gehrichtung gewählt, aber kein GPS-Kurs möglich (nur ungefährer Standort erlaubt oder kein GPS-Empfänger): Die Karte dreht mit dem Kompass, die Nadel zeigt den Fächer. Im Blatt bleibt „Gehrichtung oben“ markiert, darunter steht, solange das gilt: „Ohne genauen Standort dreht die Karte gerade nach dem Kompass.“
- Vorleser: „Kompassnadel, Kartendrehung ändern“, dazu Modus und Drehung, z. B. „Gehrichtung oben. Karte um 90 Grad gedreht“.
- Nadel und Menü öffnen dasselbe Blatt (`RotationSheet`). Von Hand gedreht ist nichts markiert. „Norden oben“ richtet die Karte auch dann aus, wenn es schon gilt.

## 2. Zustände

### 2.1 Grundzustände

| Zustand | Karte 100 % | Karte 200 % | Was sich ändert |
|---|---|---|---|
| Ruhe | 771 | 759 | Leiste wie oben, Folgen aus |
| Folgen | 771 | 759 | Folgen-Knopf in `primaryContainer` |
| Meldung sichtbar | 771 | 759 | `TsMessageBar` über der Leiste, Lage und Art in Abschnitt 2.6 |
| Aufzeichnen | 771 | 759 | linker Platz zeigt roten Punkt, Dauer (`titleMedium`, 18 sp) und Strecke (`labelMedium`); Tippen klappt Tempo, Pause und Stopp aus |
| Pausiert | 771 | 759 | wie Aufzeichnen, Symbol Pause und Wort „Pausiert“ in `ts_warning` statt des roten Punkts |
| Planen | 715 | 668 | Planzeile mit Strecke, Zeit, Höhenmetern über der Leiste; Leiste zeigt Rückgängig · Starten · Beenden; Hinweis „Tippen: Zwischenpunkt“ oben neben der Nadel |
| Navigieren | 644 | 607 | Abbiege-Karte oben über die ganze Breite (`primaryContainer`, Entfernung `headlineMedium` 28 sp, Anweisung `titleMedium` 18 sp); Restzeile „noch 7,9 km · 2 h 05“ über der Leiste; Tippen klappt Ansagen und „Navigation beenden“ aus |
| Navigieren + Aufzeichnen | 644 | 607 | beide zusammen; die Aufnahme braucht keine eigene Zeile |

### 2.2 Regeln für alle Kombinationen

Zwei Dinge sind getrennt: was **läuft** (Aufzeichnung, Navigation) und woran man gerade **arbeitet** (Karte, Planen, Rundtour, Ziel, Messen). Was läuft, bleibt immer sichtbar und bedienbar. Die Arbeit wechselt nur den unteren Teil der Leiste.

Reihenfolge von oben nach unten:

| Teil | Wann | Höhe 100 % | Inhalt |
|---|---|---|---|
| Abbiege-Karte | immer beim Navigieren, auch beim Planen, Ziel und Messen (K7) | 71 unter der Statusleiste | Abbiegung, Warnung, Ankunft mit „Schließen“ |
| Hinweis „Tippen: …“ | Planen, Rundtour (nicht während der Suche), Messen; nicht, solange etwas aufgeklappt ist | 56, liegt auf der Karte | neben der Nadel, 8 unter Statusleiste oder Abbiege-Karte |
| Laufzeile | beim Planen, Ziel und Messen, sobald etwas läuft | 56, eine Zeile für beides | roter Punkt, Dauer, Strecke · „noch“ Reststrecke, Restzeit. Pausiert: Symbol und Wort „Pausiert“ in `ts_warning` statt des Punkts; läuft dazu die Navigation, entfallen hier Aufnahmestrecke und Restzeit |
| Arbeitszeile | Planen, Rundtour, Ziel, Messen | 56 (Ziel 65, Rundtour zweizeilig) | Planzeile, Wunsch, Zielkopf oder Messzeile |
| Drei Plätze | immer | 80 | Abschnitt 2.3 |

- Karte (Arbeit „Karte“): keine Laufzeile. Dauer und Strecke stehen im linken Platz, der Rest in der Restzeile über der Leiste, wie in 2.1.
- Aufklappen: Laufzeile, Arbeitszeile, Restzeile und der linke Platz „Aufzeichnen“ klappen je einen Bereich direkt unter der angetippten Zeile auf (beim linken Platz direkt über der Leiste). Es ist höchstens einer offen; Öffnen des einen schließt den anderen. Nochmal antippen oder die Zurück-Taste schließt ihn.
- Der aufgeklappte Bereich legt sich über die Karte, die Karte ändert ihre Größe dabei nicht (der Standort springt nicht). Mindestens 240 dp Karte bleiben sichtbar, der Rest rollt mit sichtbarer Rolleiste. Die drei Plätze und die Fußreihe rollen nur mit, wenn im rollenden Teil sonst kein ganzer Knopf Platz hätte (§2.7, ux-spec §4). Plus/Minus, Folgen, Maßstab und Quellenangabe rücken über die Oberkante.
- Laufende Aufzeichnung und Navigation enden nie dadurch, dass Planer, Ziel oder Messen auf- oder zugehen. „Beenden“ im Planer beendet nur das Planen, der Vorleser sagt „Planen beenden“.
- Zurück-Taste, der Reihe nach: Menü, aufgeklappter Bereich, Ziel, gewählter Punkt (wie „Fertig“), laufende Suche einer Rundtour (wie „Abbrechen“), Messen, Rundtour oder Planer (mit der Rückfrage aus 2.3), danach wie bisher. Das Ziel kommt vor dem gewählten Punkt, weil es nach 2.4 vor dem Planer liegt: Sonst hebt der erste Tipp eine Wahl auf, die gerade nicht zu sehen ist.
- Laufende Aufzeichnung ohne GPS: Linker Platz und Laufzeile zeigen statt der Strecke „Warte auf GPS“ in `ts_warning`, aufgeklappt steht „Warte auf GPS-Signal …“ ganz. Das gilt auch, wenn Folgen aus ist. Eine bloße Warnung (wenig Speicher) verdeckt diesen Hinweis nicht.
- Hat die Aufzeichnung ein Problem, steht es zugeklappt als eigene Zeile mit seiner Abhilfe über der Leiste, in jedem Zustand.
- Abbiege-Karte mit Warnung („Route verlassen …“, „Zurück zur Route …“, kein GPS): Fläche `warningContainer`, Text `titleMedium` (18 sp) statt `headlineMedium`. Nur die Entfernung zur nächsten Abbiegung bleibt 28 sp. So bleiben beim Planen und beim Ziel mindestens 560 dp Karte (gerechnet, rund 10 dp mehr als ohne Warnung).
- Die Rundtour ist eine Arbeit in der Leiste wie Planen und Messen, kein eigener Bildschirm: Was läuft, bleibt sichtbar und bedienbar, und der Start lässt sich auf der Karte antippen. Die Suche dauert bis zu einer halben Minute; solange stehen Fortschritt und „Abbrechen“ da.

**Aufgeklappte Laufzeile**, Knöpfe mindestens 56 hoch, ab Schrift 150 % untereinander:
1. bei Aufzeichnung: Tempo (bei Pause die Strecke); „Pause“ bzw. „Weiter“ und „Stopp“ nebeneinander, Stopp mit Bestätigung
2. bei Navigation: Schalter „Ansagen“; „Navigation beenden“ über die ganze Breite, mit Rückfrage

Der linke Platz öffnet nur Teil 1, die Restzeile nur Teil 2. Derselbe Baustein, dieselbe Reihenfolge.

**Fußreihe**, gleich in jeder aufgeklappten Arbeitszeile, direkt über den drei Plätzen: Aufzeichnen (nur wenn nichts aufzeichnet) · Menü · Punkt hier. Je mindestens 64 hoch.
Damit ist das Menü beim Planen, Ziel und Messen mit zwei Tipps erreichbar. K11 wollte den Menü-Knopf in jedem Zustand sichtbar. Das ist hier bewusst anders: Die drei Plätze braucht die Arbeit selbst, ein vierter wird bei großer Schrift unlesbar.

### 2.3 Was die Arbeit in der Leiste zeigt

| Arbeit | Arbeitszeile | Platz links | Mitte (`primary`) | Platz rechts | Aufgeklappt, darunter immer die Fußreihe |
|---|---|---|---|---|---|
| Planen | Strecke · Zeit · Höhenmeter; sonst Meldung („Start auf der Karte antippen“, fehlende Daten, Fehler), bricht um | Rückgängig (ausgegraut, wenn nichts zurückzunehmen ist) | „Ab hier“ (leerer Plan) · „Laden“ (Daten fehlen) · „Abbrechen“ (lädt) · „Starten“ (Route fertig) | Beenden | Wandern/Rad · Speichern, Teilen (erst mit Route) · Umkehren, Höhenprofil · Andere Strecke · Ort suchen, Koordinaten · Zurück zum Start |
| Planen, andere Strecke oder Runde wird gesucht | „Andere Strecke wird gesucht …“ bzw. „Andere Runde wird gesucht …“; die gezeigte Strecke bleibt auf der Karte | wie vorher, „Andere Runde“ ausgegraut | Abbrechen | Beenden | wie Planen |
| Planen, gefundene Rundtour | wie Planen | „Andere Runde“ statt „Rückgängig“, bis der Plan geändert oder ein Punkt gewählt ist | Starten | Beenden | wie Planen |
| Rundtour | „10 km · Wandern · Richtung egal“, darunter „Start: dein Standort“ oder „Start: Stelle auf der Karte“, bei einem Problem der Grund; Hinweis oben „Tippen: Start“ | Ändern (klappt auf, ausgegraut während der Suche) | „Suchen“ · „Abbrechen“ (sucht oder lädt) · „Laden“ (Daten fehlen) | Beenden (Vorleser „Rundtour beenden“) | Wandern/Rad · Länge (Wandern 5, 10, 15, 20 km; Rad 15, 30, 50 km) · Richtung (Egal und acht Himmelsrichtungen) · Mein Standort als Start (nur bei Start auf der Karte) |
| Planen, Punkt gewählt | wie Planen; Hinweis oben „Tippen: Zwischenpunkt 1 verschieben“ | Rückgängig | Fertig | Löschen (Vorleser „Punkt löschen“) | wie Planen |
| Ziel | Name (`titleLarge`), darunter Koordinaten (`bodyLarge`), rechts oben „Schließen“ 48 × 48; ohne Name nur Koordinaten; fehlt ein Start, der Hinweis dazu in `ts_error` | Als Start | „Route hierher“, bei laufender Navigation „Neues Ziel“ | Mehr | Punkt speichern, Richtung zeigen (K14, nur wenn freigegeben) |
| Messen | „2,4 km · Luftlinie“; Hinweis oben „Tippen: nächste Stelle“ | Rückgängig | Fertig | bleibt leer | ein Satz: gemessen wird geradeaus |
| Punkt auf der Karte, auch nach langem Tippen und beim „Verschieben“ | „Zieh den Ort ins Kreuz.“; unter Zoom 14 Hinweis oben „Geh mit Plus näher heran.“; Fadenkreuz in der Kartenmitte | bleibt leer | Liegt richtig | Abbrechen | was danach kommt (Abschnitt 2.8) |

- Die Mitte im Planer heißt kurz „Ab hier“ und „Laden“. „Mein Standort als Start“ und „Offline-Routen laden“ passen bei 200 % nicht zwischen „Rückgängig“ und „Beenden“ (gemessen). Den vollen Wortlaut sagt der Vorleser, der Grund steht in der Planzeile.
- Passt ein Wort der Seiten neben der Mitte nicht in zwei Zeilen (Schrift ab etwa 180 %: „Abbrechen“ neben „Rückgängig“ bei 320 dp, neben „Andere Runde“ auch bei 330 dp), steht die Mitte in einer eigenen Reihe über den Seiten. Die Seiten bleiben unten, wo sie vorher waren, und werden nicht kleiner.
- Fehlt noch das Ziel, wird gerechnet oder ist die Berechnung gescheitert, steht „Starten“ ausgegraut da und die Planzeile nennt den Grund.
- Gewählter Punkt: Löschen und Verschieben lassen sich mit „Rückgängig“ zurücknehmen. Nach „Löschen“ und „Fertig“ gilt wieder „Planen“.
- „Neues Ziel“ öffnet den Planer mit diesem Ziel, die laufende Navigation führt weiter. Erst „Starten“ ersetzt sie und fragt vorher einmal: „Laufende Navigation ersetzen?“
- „Beenden“ im Planer fragt nur, wenn Punkte gesetzt sind (vorhandener Dialog).
- „Andere Strecke“ sucht einen anderen Weg durch dieselben Punkte; „Rückgängig“ bringt den bisherigen zurück. Neue Punkte rechnen wieder den besten Weg. Eine gescheiterte oder abgebrochene Suche nach Strecke oder Runde ändert nichts an der gezeigten, der Grund steht darunter.
- „Andere Runde“ bietet nie die zuletzt gezeigte an; sind alle Richtungen gezeigt, geht es von vorn los.
- Rundtour ohne Ergebnis nennt den Grund: keine Runde in dieser Länge, Start weiter als 500 m vom nächsten Weg, Zeitlimit, fehlende Offline-Routen, Standort unbekannt. Mehr als ein Viertel doppelte Strecke gilt nicht als Runde.

### 2.4 Vorrang und Wechsel

- Vorrang der Arbeit in der Leiste: Punkt auf der Karte vor Ziel vor Planen, Messen oder Rundtour vor Karte. Ein neu gewählter Ort (Suche, In der Nähe, Koordinaten, Stelle im Höhenprofil) beendet „Punkt auf der Karte“, damit seine Leiste zu sehen ist; „Route planen“, „Rundtour“ und „Strecke messen“ ebenso. Ein Suchtreffer während des Planens, Messens oder der Rundtour legt sich davor; „Schließen“ kehrt dorthin zurück, Punkte, Maß und Auswahl bleiben erhalten. Dasselbe gilt für „Punkt auf der Karte“.
- Ist schon ein Ziel markiert oder wartet es im Planer, macht es Platz, sobald „Strecke messen“ oder „Rundtour“ gewählt wird: Der Marker bleibt, die Leiste gehört der neuen Arbeit. Danach ist es wieder markiert, nach einer gefundenen Rundtour, sobald der Planer zugeht. „Route planen“ nimmt es mit, eine Navigation beendet es.
- Die Zurück-Taste trifft immer die Arbeit, die in der Leiste steht. Langes Tippen setzt beim Planen, Messen und bei der Rundtour keinen Punkt.
- „Route hierher“ an einem Treffer in „Ort suchen“ oder „In der Nähe“, „Route hierher“ in der Ziel-Leiste und „Zum Auto“ auf der Parkplatz-Seite folgen einer Regel (`RouteFromHere`): Die Route beginnt am Standort. Ist schon etwas geplant, auch für die Navigation weggelegt, kommt vorher „Neue Route planen?“; „Rückgängig“ holt den alten Plan zurück. Ausnahme: Hat der offene Plan nur seinen Start („Als Start“), wird der Ort am Treffer und in der Ziel-Leiste ohne Frage sein Ziel, mit und ohne Standort; „Zum Auto“ beginnt immer am Standort und fragt auch dann. Beim Messen ab zwei Punkten fragt nur „Messen beenden?“. Fehlen Start und Standort, endet und ändert sich nichts: Der Treffer steht mit dem Hinweis vor der offenen Arbeit.
- Ist der Standort nicht mehr aktuell (dieselbe Altersregel wie bei „In der Nähe“), sagt eine Meldung mit Datum und Uhrzeit, dass die Route dort beginnt: bei „Route hierher“, „Route planen“ mit markiertem Ziel, „Ab hier“ und der Rundtour ab dem Standort. „Zum Auto“ geht auch, wenn der Standort fürs Merken zu ungenau wäre, und nennt die Ungenauigkeit; ohne frische Position bleibt es gesperrt. Es steht immer nur ein Satz da, „nicht aktuell“ geht vor. Nach einer Rückfrage zählt das Alter beim Bestätigen; genannt wird die Uhrzeit der Position, an der die Route beginnt. Der Hinweis geht weg, sobald dort keine Route mehr beginnt (beendet, anderer Start, „Rückgängig“), nicht schon mit einem frischen Standort.
- „Als Start“ in der Ziel-Leiste setzt bei offenem Planer den Start im vorhandenen Plan, sonst öffnet es den Planer. Nach „Route planen“ aus dem Menü wird ein markiertes Ziel übernommen (K8).
- Planen, Rundtour und Messen laufen nie zugleich. Wer aus dem Messen Route planen, Rundtour oder „Route hierher“ wählt, wird ab zwei Messpunkten gefragt: „Messen beenden?“. Wer aus dem Planer „Strecke messen“ wählt, bekommt die Rückfrage von „Beenden“.
- Eine Rundtour endet im normalen Planer; dann gelten die Zeilen „Planen“. Hat der Plan schon Punkte, kommt vor dem Öffnen der Rundtour dieselbe Rückfrage. Beim Navigieren ist „Rundtour“ im Menü gesperrt wie „Route planen“, „Strecke messen“ geht immer.
- Eine fertige Route aus „Rundtour“, „Andere Runde“, „Route hierher“, „Zum Auto“ oder „Andere Strecke“ zeigt die Karte einmal ganz, frei von Leiste, Aufgeklapptem und Knöpfen und höchstens so nah wie einen Suchtreffer; Folgen geht dabei aus. Beim Planen von Hand, nach dem Drehen und während einer Navigation bleibt die Karte stehen. Das gilt auch, wenn beim Fertigwerden das Fadenkreuz steht, das Punkt-Formular offen ist oder ein Planerpunkt zum Verschieben gewählt ist: Die Stelle gehört dann dem Nutzer, und die Karte springt auch danach nicht mehr.
- Endet die Navigation beim Messen oder bei der Rundtour, kommt ein dafür weggelegter Plan erst danach wieder.
- „Fertig“ beim Messen schließt ohne Rückfrage und entfernt die Messlinie.
- Kommt man am Ziel an, während geplant, gesucht oder gemessen wird, meldet das die Abbiege-Karte mit „Schließen“; die Laufzeile zeigt dann nur noch die Aufzeichnung oder entfällt.
- Startet oder endet eine Aufzeichnung während der Arbeit, erscheint oder verschwindet nur die Laufzeile. Das Formular nach „Stopp“ liegt über allem, danach ist die Arbeit unverändert da.

### 2.5 Zustand × Funktion

Karte = sichtbare Kartenhöhe in dp bei Schrift 100 % / 200 %, nichts aufgeklappt. „→ aufgeklappt“ heißt: Zeile antippen, dann der Knopf. „–“ heißt: Die Funktion gibt es gerade nicht.
Die 200-%-Werte bei Planen, Ziel und Messen sind in der App gemessen in CI-Lauf 51060793781, bei „Punkt auf der Karte“ in CI-Lauf 51068617242 (beide 22.12.2026). „(Entwurf)“ heißt: Der 200-%-Wert ist ein Entwurf, noch nicht gemessen. CI-Lauf 51088779576 hat alle gemessenen Werte bestätigt; nur beim Ziel ist die Karte bei 100 % 6 dp höher als hier.

| Arbeit | Läuft | Karte | Pause/Weiter | Stopp | Navigation beenden | Menü |
|---|---|---|---|---|---|---|
| Karte | nichts | 771 / 759 | – | – | – | Leiste Mitte |
| Karte | Aufzeichnen | 771 / 759 | Pause: Platz links → aufgeklappt | Platz links → aufgeklappt | – | Leiste Mitte |
| Karte | Pausiert | 771 / 759 | Weiter: Platz links → aufgeklappt | Platz links → aufgeklappt | – | Leiste Mitte |
| Karte | Navigieren | 644 / 607 | – | – | Restzeile → aufgeklappt | Leiste Mitte |
| Karte | Navigieren + Aufzeichnen | 644 / 607 | Pause: Platz links → aufgeklappt | Platz links → aufgeklappt | Restzeile → aufgeklappt | Leiste Mitte |
| Karte | Navigieren + Pausiert | 644 / 607 | Weiter: Platz links → aufgeklappt | Platz links → aufgeklappt | Restzeile → aufgeklappt | Leiste Mitte |
| Planen | nichts | 715 / 668 | – | – | – | Planzeile → Fußreihe |
| Planen | Aufzeichnen | 659 / 612 | Pause: Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | – | Planzeile → Fußreihe |
| Planen | Pausiert | 659 / 577 | Weiter: Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | – | Planzeile → Fußreihe |
| Planen | Navigieren | 588 / 516 | – | – | Laufzeile → aufgeklappt | Planzeile → Fußreihe |
| Planen | Navigieren + Aufzeichnen | 588 / 481 | Pause: Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | Planzeile → Fußreihe |
| Planen | Navigieren + Pausiert | 588 / 481 | Weiter: Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | Planzeile → Fußreihe |
| Planen, Punkt gewählt | nichts | 715 / 674 (Entwurf) | – | – | – | Planzeile → Fußreihe |
| Planen, Punkt gewählt | Aufzeichnen | 659 / 618 (Entwurf) | Pause: Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | – | Planzeile → Fußreihe |
| Planen, Punkt gewählt | Pausiert | 659 / 618 (Entwurf) | Weiter: Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | – | Planzeile → Fußreihe |
| Planen, Punkt gewählt | Navigieren | 588 / 522 (Entwurf) | – | – | Laufzeile → aufgeklappt | Planzeile → Fußreihe |
| Planen, Punkt gewählt | Navigieren + Aufzeichnen | 588 / 490 (Entwurf) | Pause: Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | Planzeile → Fußreihe |
| Planen, Punkt gewählt | Navigieren + Pausiert | 588 / 490 (Entwurf) | Weiter: Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | Planzeile → Fußreihe |
| Ziel | nichts | 706 / 623 | – | – | – | „Mehr“ → Fußreihe |
| Ziel | Aufzeichnen | 650 / 567 | Pause: Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | – | „Mehr“ → Fußreihe |
| Ziel | Pausiert | 650 / 532 | Weiter: Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | – | „Mehr“ → Fußreihe |
| Ziel | Navigieren | 579 / 471 | – | – | Laufzeile → aufgeklappt | „Mehr“ → Fußreihe |
| Ziel | Navigieren + Aufzeichnen | 579 / 436 | Pause: Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | „Mehr“ → Fußreihe |
| Ziel | Navigieren + Pausiert | 579 / 436 | Weiter: Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | „Mehr“ → Fußreihe |
| Messen | nichts | 715 / 703 | – | – | – | Messzeile → Fußreihe |
| Messen | Aufzeichnen | 659 / 647 | Pause: Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | – | Messzeile → Fußreihe |
| Messen | Pausiert | 659 / 612 | Weiter: Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | – | Messzeile → Fußreihe |
| Messen | Navigieren | 588 / 551 | – | – | Laufzeile → aufgeklappt | Messzeile → Fußreihe |
| Messen | Navigieren + Aufzeichnen | 588 / 516 | Pause: Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | Messzeile → Fußreihe |
| Messen | Navigieren + Pausiert | 588 / 516 | Weiter: Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | Messzeile → Fußreihe |
| Punkt auf der Karte | nichts | 715 / 703 | – | – | – | Arbeitszeile → Fußreihe |
| Punkt auf der Karte | Aufzeichnen | 659 / 647 | Pause: Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | – | Arbeitszeile → Fußreihe |
| Punkt auf der Karte | Pausiert | 659 / 612 | Weiter: Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | – | Arbeitszeile → Fußreihe |
| Punkt auf der Karte | Navigieren | 588 / 551 | – | – | Laufzeile → aufgeklappt | Arbeitszeile → Fußreihe |
| Punkt auf der Karte | Navigieren + Aufzeichnen | 588 / 516 | Pause: Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | Arbeitszeile → Fußreihe |
| Punkt auf der Karte | Navigieren + Pausiert | 588 / 516 | Weiter: Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | Laufzeile → aufgeklappt | Arbeitszeile → Fußreihe |

- Die Dauer der Aufnahme ist in jeder Zeile mit laufender oder pausierter Aufzeichnung ohne Tipp zu sehen: bei Karte im linken Platz, sonst in der Laufzeile. Ebenso die Strecke, außer bei „Pausiert“ im linken Platz und bei „Navigieren + Pausiert“ in der Laufzeile; dann steht sie aufgeklappt an der Stelle des Tempos.
- Navigieren + Aufzeichnen lässt in jeder Arbeit mindestens 579 dp Karte (Soll 560). Bei 200 % sind es mindestens 436 (Ziel).
- Mehrzeilige Meldung in der Planzeile (Daten fehlen) mit Navigieren + Aufzeichnen: 588 / 453. Je weiterer Zeile 22 (100 %) bis 37 dp (200 %) weniger.
- Passt die Laufzeile bei großer Schrift nicht in eine Zeile, stehen Aufnahme und Navigation untereinander, Zahl und Wort nie getrennt.
- „Pausiert“ ohne Navigation lässt bei 200 % 35 dp weniger Karte als „Aufzeichnen“: Neben Symbol und Wort „Pausiert“ bricht „0:12:34 · 1,20 km“ in 2 Zeilen um. Am Ziel stehen dazu die Koordinaten in 2 Zeilen. Pausiert: gemessen in CI-Lauf 51068617242.
- „Punkt auf der Karte“ hat bei 200 % rund 20 dp weniger Karte als in der Tabelle: „Abbrechen“ bricht neben „Liegt richtig“ in 2 Zeilen um. Der Satz in der Zeile muss bei 200 % und 411 dp Breite einzeilig bleiben (höchstens 339 dp); eine zweite Zeile kostet 35 dp und lässt zu wenig Karte. Gerechnet mit den Schriftbreiten von Roboto; die Rechnung trifft CI-Lauf 51260618584 auf 1 dp.
- Aufgeklappte Aufzeichnung: Dauer, Strecke und Tempo stehen nebeneinander, solange jeder Wert samt Einheit in eine Zeile passt, sonst alle drei untereinander. Es entscheidet die gemessene Breite, nicht die Schriftstufe. Hochkant ohne Navigation stehen Pause und Stopp fest darunter; mit Navigation und im Querformat rollen sie mit.

### 2.6 Meldungen

Baustein ist `TsMessageBar` (ux-spec §6) mit seinen Regeln: Symbol, Text, „Schließen“, höchstens eine Aktion. Ein Erfolg ohne Aktion verschwindet nach 10 Sekunden, alles andere bleibt bis „Schließen“, bis zur Aktion oder bis zur nächsten Meldung.
Lage in jedem Zustand gleich: links 12, rechts 80 (neben dem Folgen-Knopf), 56 über der Leiste (mit MapLibre-Karte 80, dort sitzt das Logo); ist etwas aufgeklappt, 8 darüber. Höhe 88 bei 100 %, bis 149 bei 200 %. Längere Meldungen wachsen, bis über ihnen 240 dp Karte frei sind, danach rollen sie; mindestens 160 dp bekommen sie immer, Aufgeklapptes macht dafür Platz. Quer liegen sie höchstens bis unter die Statusleiste. Es steht nur eine Meldung da, die neue ersetzt die alte.
Die Knöpfe einer Meldung nehmen erst einen Tipp an, wenn sie 1 Sekunde lang unverdeckt an derselben Stelle zu sehen war und ihr Fenster den Fokus hatte. Geht ein Bildschirm, Dialog oder Menü darüber auf oder ist eine andere App vorn, ist kein Knopf frei; danach läuft die Sekunde neu. Ebenso, wenn die Meldung ihren Platz wechselt, weil die Leiste auf- oder zuklappt oder wächst. Weniger als 8 dp zählen nicht: So weit darf der Finger auch nach Androids Maß wandern, und er trifft noch denselben Knopf. Auch jeder Tipp auf einen noch ruhenden Knopf startet die Sekunde neu, „Schließen“ eingeschlossen; nach einer Sekunde ohne Tipp ist er frei. So trifft weder ein zweiter Tipp noch längeres Weitertippen auf den Knopf „Rückgängig“ (Tipps knapp daneben zählen nicht als abgewiesen), weder nach „Schließen“ an der vorigen Meldung noch nach dem Knopf, der den Bildschirm darüber schließt oder die Leiste zuklappt. Die 10 Sekunden für Gelöschtes zählen erst ab da und beginnen nach jeder Verdeckung und jedem Platzwechsel von vorn; ein abgewiesener Tipp verkürzt sie nie. Karte und Bibliothek nutzen dieselbe Regel (`MessageTouch`).
Drehen und der Wechsel der Kartenart ändern nichts daran, was gemeldet ist: „Rückgängig“, Fehler und Hinweise stehen danach wieder da, Geschlossenes kommt nicht wieder (`KeptMessages`). Die Fristen beginnen dabei von vorn. Mit dem Ende der App sind Meldungen weg.

| Meldung | Art | Aktion | Endet |
|---|---|---|---|
| „Karte folgt dir“, „Folgen aus“ | `SUCCESS` | – | nach 10 Sekunden oder beim nächsten Tipp auf Folgen |
| „Suche GPS-Signal …“ | `INFO` | – | sobald ein Standort da ist |
| Punkt gespeichert | `SUCCESS` | Rückgängig | „Schließen“, Aktion, nächste Meldung |
| Punkt oder Parkplatz gespeichert, sein Ordner ist ausgeblendet | `SUCCESS` | Einblenden | „Schließen“, Aktion, sobald es nicht mehr stimmt; andere Meldungen verdecken es nur |
| „Punkt hier“ entfernt | `SUCCESS` | – | nach 10 Sekunden |
| „Punkt verschoben: …“, „Punkt gespeichert und verschoben: …“ | `SUCCESS` | Rückgängig | „Schließen“, Aktion, nächste Meldung |
| „Punkt wieder an der alten Stelle: …“ | `SUCCESS` | – | nach 10 Sekunden |
| „Punkt nicht mehr vorhanden. Nichts geändert.“ (beim Verschieben oder bei „Rückgängig“ dazu) | `ERROR` | – | „Schließen“, nächste Meldung |
| Punkt hier: noch kein Standort | `INFO` | – | „Schließen“, nächste Meldung |
| Punkt hier: Standort am Handy ausgeschaltet | `INFO` | Standort einschalten | „Schließen“, Aktion, nächste Meldung, sobald er an ist |
| Punkt hier: nur ungenauer Standort | `INFO` | Einstellungen öffnen | „Schließen“, Aktion, nächste Meldung |
| Punkt hier: Position gröber als 50 m | `INFO` | Trotzdem speichern | „Schließen“, Aktion, nächste Meldung |
| Standort erklären | `INFO` | Weiter | „Schließen“ wirkt wie bisher „Später“ |
| Standort abgelehnt | `INFO` | Einstellungen öffnen | „Schließen“ |
| Standort am Handy ausgeschaltet | `INFO` | Standort einschalten | „Schließen“, sobald er an ist |
| „Karte wird hinzugefügt …“ | `INFO` | – | wenn die Übernahme fertig ist; Fehler und Meldungen mit Aktion gehen vor, danach steht sie wieder da |
| „Für die Aufzeichnung braucht die App den genauen Standort.“ | `INFO` | Einstellungen öffnen | „Schließen“, Aktion, nächster Tipp auf „Aufzeichnen“, sobald er erlaubt ist |
| „Nur ungefährer Standort erlaubt“ | `INFO` | Einstellungen öffnen | „Schließen“, Aktion, sobald der genaue erlaubt ist |
| Aufzeichnung ließ sich nicht starten | `ERROR` | Abhilfe zum Problem, wenn es eine gibt | „Schließen“, Aktion, nächster Tipp auf „Aufzeichnen“ |
| Gespeichert, gelöscht, kopiert, Karte gewechselt | `SUCCESS` | – | nach 10 Sekunden |
| „Aufzeichnung läuft wieder. Lücke von … bis …“ | `INFO` | – | „Schließen“; jede Lücke meldet sich einmal |
| „Ohne Abbiege-Ansagen: …“; „Rückgängig“ lässt einen inzwischen geänderten Punkt stehen | `INFO` | – | „Schließen“, nächste Meldung |
| Teilen, Löschen oder Übernehmen gescheitert | `ERROR` | – | „Schließen“, nächste Meldung |

Stehen mehrere an, gehen während einer Übernahme Fehler und Meldungen mit Aktion vor, dann kommt „Karte wird hinzugefügt“, dann der Rest. Sonst und innerhalb dieser Gruppen gilt diese Reihenfolge: genauer Standort für die Aufzeichnung, das jüngste Ereignis, Aufzeichnung nicht gestartet, Lücke in der Aufzeichnung, Standort-Hinweis, „ist ausgeblendet“, Suche GPS, ungefährer Standort.
„Ist ausgeblendet“ zählt die ersten 10 Sekunden als jüngstes Ereignis. Danach steht es hinter allem, was man wissen oder tun muss, auch hinter „Karte wird hinzugefügt“ und Gelöschtem, und kommt wieder, sobald das weg ist.
Läuft eine Aufzeichnung oder Navigation, steht „Suche GPS“ nur als Meldung da, wenn die Karte folgen soll; sonst sagen es Leiste und Abbiege-Karte schon selbst.
Ohne Karte kommt die Position direkt vom Handy: „Punkt hier“, „Standort teilen“, „GPS & Kompass“ und „Aufzeichnen“ gehen auch dann. „Route planen“ und „Punkt auf der Karte“ sind gesperrt mit „Erst eine Karte hinzufügen.“, und Folgen meldet nichts, weil nichts folgt.
„Punkt setzen: lange auf die Karte tippen.“ ist keine Meldung mehr. Der sichtbare Weg ist „Punkt auf der Karte“ im Menü unter „Unterwegs“; der Tipp zum langen Tippen steht dort in der aufgeklappten Zeile (Abschnitt 2.8).
Fehlt eine deutsche Stimme (`nav_voice_missing`), steht das neben dem Schalter „Ansagen“ im aufgeklappten Teil der Navigation.

Die Meldung nach „Punkt hier“ bietet kein „Verschieben“: Der Baustein trägt eine Aktion, „Rückgängig“ ist die wichtigere. „Verschieben“ steht im Formular des Punkts (Abschnitt 2.8).
Die Entwürfe `c-folgen-*` und `c-ruhe-aus` zeigen die Meldung noch als einzeilige Kapsel, es gilt dieser Abschnitt.

### 2.7 Stand nach TF-SHELL2

Gebaut sind Abbiege-Karte, Restzeile, Laufzeile, die Arbeitszeilen für Planen und Ziel mit ihren drei Plätzen, der aufgeklappte Bereich mit Fußreihe und die Rückfragen vor Stopp, „Navigation beenden“ und „Ersetzen“. Rundtour, „Andere Strecke“ und Messen kamen mit TF-ROUNDUI als weitere Arbeiten (`BarWork`) dazu; die Höhen der Rundtour sind noch nicht gemessen. Meldungen, Reihenfolge der Zurück-Taste (`backTarget`) und die antippbare Quellenangabe sind gebaut. Die Leiste der fertigen Aufzeichnung steht über allen Zeilen, solange nichts aufgeklappt ist.
Ist beim Planen, bei der Rundtour oder beim Messen ohne markiertes Ziel etwas aufgeklappt, klappt Tippen auf die Karte nur das zu und setzt keinen Punkt; der Hinweis „Tippen: …“ ist dann nicht zu sehen. Mit Fadenkreuz klappt es ebenfalls nur zu (2.8). In den übrigen Zuständen lässt Tippen auf die Karte Aufgeklapptes offen. „Umkehren“ und „Zurück zum Start“ klappen ebenfalls zu, damit das Ergebnis auf der Karte zu sehen ist.
„Route planen“ im Menü nimmt ein markiertes Ziel mit in den Plan. Fehlt der Standort, geht der Planer leer auf, der Marker bleibt stehen; mit dem ersten Punkt als Start wird er das Ziel. Beides ist für „Rückgängig“ ein Schritt, danach wartet das Ziel wieder. Endet der Planer ohne Start, ist das Ziel wieder markiert.
„Punkt speichern“ am Ziel lässt es markiert, bis der Punkt gespeichert ist; wer das Formular abbricht, behält es.
Unter 240 dp Karte geht der aufgeklappte Bereich nur bei sehr großer Schrift im Hochformat: Er bekommt mindestens 256 dp bzw. 40 % der Höhe, neben einer Meldung auch weniger. Bliebe neben Zeilen, Leiste und einer Zeile Meldung nicht einmal Platz für seine stehenden Knöpfe und einen ganzen im rollenden Teil, rollt auch hochkant die ganze Leiste. Auf niedrigen Bildschirmen (unter 600 dp, bei Schrift 200 % unter 640 dp, also mit dem Handy quer bei jeder Anzeigegröße) reicht das nicht. Dort rollt die ganze Leiste samt Zeilen und unteren Plätzen, damit Pause, Stopp und „Navigation beenden“ bei jeder Schriftgröße erreichbar sind; die Karte behält dabei mindestens 96 dp, solange die Leiste 144 dp hat. Steht dort eine Meldung, sind mindestens eine Zeile und ihre Knöpfe zu sehen (104 dp, bei Schrift 200 % 128 dp): Die Leiste rollt dann schon ab 96 dp, die Meldung darf Quellenangabe und Maßstab und zuletzt den unteren Teil der Abbiege-Karte verdecken. Ist sie länger, rollt quer nur ihr Text, die Knöpfe bleiben stehen; hochkant rollt alles zusammen, weil die Knöpfe bei großer Schrift dort untereinander stehen können.
Das Menü zeigt nur Einträge, deren Funktion es schon gibt; jedes weitere Issue ergänzt eine Zeile in `ui/MenuEntries.kt`. „Parkplatz“ (TF-SAFE2) steht als erster Eintrag unter „Unterwegs“; die Seite liegt unter dem Kompass, Zurück führt vom Kompass zu ihr und dann zur Karte. Ohne Karte ist dort nur „Zum Auto“ gesperrt. Wird der Punkt des Parkplatzes gelöscht, ist auch der Parkplatz weg; „Rückgängig“ holt beide zurück (TF-SAFE3).

### 2.8 Punkt auf der Karte

Ein Punkt entsteht in drei Schritten: Stelle suchen, bestätigen, benennen. Langes Tippen auf die Karte und Menü → „Unterwegs“ → „Punkt auf der Karte“ führen in denselben Zustand (`MapPointController`), „Verschieben“ ebenso. Gespeichert ist darin noch nichts. „Punkt hier“ speichert weiter sofort, mit „Rückgängig“.

**Stelle suchen**
- In der Mitte der Karte steht ein Fadenkreuz: heller Strich mit dunklem Rand, 72 × 72, die Mitte bleibt bis auf einen kleinen Punkt frei. Es sitzt auf der Kartenfläche und rückt nicht, wenn etwas aufklappt. Der Nutzer schiebt die Karte, nicht das Kreuz: So verdeckt der Finger die Stelle nicht.
- Nach langem Tippen gleitet die Karte, bis die Stelle genau unter dem Kreuz liegt, dazu ein kurzes Vibrieren. Aus dem Menü steht das Kreuz sofort in der Kartenmitte. Folgen geht aus; wer selbst auf Folgen tippt, dem folgt die Karte wieder.
- Solange die Karte gleitet oder nur um wenige Bildpunkte neben der Stelle anhält, gilt die gemeinte Stelle, sonst die Kartenmitte.
- In der Leiste steht „Zieh den Ort ins Kreuz.“ Unter Zoom 14 kommt oben „Geh mit Plus näher heran.“ dazu; gesperrt wird nichts. Der Rat verdeckt nie das Kreuz: Ist darüber kein Platz (schmale Anzeige, große Schrift, Navigation und Aufzeichnung zugleich), fällt er weg. Quer steht er links neben dem Kreuz, solange er dort Platz hat (bei Schrift 200 % nicht mehr).
- Braucht „Abbrechen“ neben „Liegt richtig“ mehr als zwei Zeilen (320 dp, Schrift ab etwa 150 %), bricht „Liegt richtig“ zwischen den Wörtern um und macht Platz.
- Beim Planen, bei der Rundtour und beim Messen setzt langes Tippen keinen neuen Punkt. Liegt ein Ziel auf der Karte, führt es hierher.
- Kurzes Tippen auf die Karte setzt keinen Planerpunkt und öffnet keinen gespeicherten Punkt; ist etwas aufgeklappt, klappt es das zu.

**Bestätigen und benennen**
- „Liegt richtig“ öffnet das vorhandene Punkt-Formular mit dieser Stelle. Erst „Speichern“ legt den Punkt an und beendet den Zustand. Nach „Abbrechen“ im Formular, und wenn das Speichern scheitert, steht das Kreuz noch an derselben Stelle.
- „Abbrechen“ und die Zurück-Taste gehen einen Schritt zurück, ohne Rückfrage. Zurück kommt nach dem aufgeklappten Bereich und vor dem Ziel.
- Ziel, Plan und Maß darunter bleiben erhalten und sind danach wieder da. „Route planen“, „Route hierher“, ein neu gewählter Ort und der Start einer Navigation beenden den Zustand.
- Aufgeklappt steht, dass man die Karte mit dem Finger schiebt, was nach „Liegt richtig“ kommt, und der Tipp „Punkt setzen: lange auf die Karte tippen.“ Beim Planen und beim Verschieben fehlt der Tipp.
- Wer einen Punkt speichert (auch mit „Punkt hier“ und als Parkplatz), verschiebt, antippt oder mit „Auf der Karte zeigen“ holt, hat ihn gewählt: Die Karte zeigt ihn obenauf, auch bei ausgeblendetem Ordner, bis ein anderer Punkt gewählt ist, ein Tipp eine freie Stelle der Karte trifft oder er selbst oder sein Ordner ausgeblendet wird. Das gilt auch, wenn der Ordner ausgeblendet wird, während der Punkt gelöscht ist: Nach „Rückgängig“ steht er wieder in der Bibliothek, aber nicht auf der Karte. Die gespeicherte Sichtbarkeit bleibt dabei, wie sie ist (`SelectedPoint`).

**Verschieben**
- Der Knopf steht im Formular eines gespeicherten Punkts, solange eine Karte da ist. Das Formular macht dem Kreuz an der alten Stelle Platz, die Karte geht dafür mindestens auf Zoom 16.
- „Liegt richtig“ ändert nur die Stelle in der Datenbank; Name, Symbol, Ordner, Notiz und Foto bleiben. Die Meldung „Punkt verschoben“ bietet „Rückgängig“. Ist der Punkt seitdem noch einmal verschoben worden, lässt „Rückgängig“ ihn stehen und sagt das.
- Steht im Formular Ungespeichertes, kommt es nach „Liegt richtig“ mit allem Getippten zurück, sonst bleibt die Karte. Nach „Speichern“ bietet die Meldung dann noch einmal „Rückgängig“ für die Stelle. Ist der Ordner ausgeblendet, steht die Meldung mit „Einblenden“ da, sobald die mit „Rückgängig“ benutzt, geschlossen oder abgelaufen ist.
- „Abbrechen“ und die Zurück-Taste führen in das Formular zurück, die Stelle bleibt die alte. Übernimmt eine andere Arbeit die Karte, kommt das Formular nur zurück, wenn dort sonst etwas verloren ginge. Dasselbe gilt, wenn währenddessen ein anderes Punkt-Formular aufgehen soll, etwa mit „Als Punkt speichern“ an einem Suchtreffer: Steht Ungespeichertes da, geht das alte Formular vor; die Trefferliste liegt danach noch da.

**Drehen, Neuaufbau, Unterbrechungen**
- Drehen und Neuaufbau behalten Schritt, Stelle und Getipptes, auch wenn die Karte gerade gleitet.
- Startet eine Aufzeichnung oder wird der Standort erlaubt, bleibt die Karte beim Kreuz stehen. Eine Meldung beendet nichts.

**Vorleser**
- Beim Erscheinen des Kreuzes wird der Satz vorgelesen (`paneTitle`). An der Zeile in der Leiste hängen vier Aktionen „Nach Norden, Süden, Osten, Westen rücken“, je ein Zehntel der Bildbreite.

Ohne Karte ist der Eintrag im Menü ausgegraut und nennt den Grund.

## 3. Folgen (M7)

Der Knopf hat kein Wort auf der Karte. Deshalb unterscheiden sich die Zustände in Form und Fläche, nicht nur in der Farbe, und jeder Tipp zeigt eine kurze Meldung.

| Zustand | Symbol | Fläche | Tippen bewirkt | Meldung | Vorleser |
|---|---|---|---|---|---|
| Mein Standort (folgt nicht) | hohle Pfeilspitze `ic_ts_follow_off` | `surfaceContainer` | Karte springt zum Standort und folgt | „Karte folgt dir“ | „Mein Standort, Folgen aus“ |
| Folgt | gefüllte Pfeilspitze `ic_ts_follow` | `primaryContainer` | Folgen endet, die Karte bleibt stehen | „Folgen aus“ | „Mein Standort, Karte folgt“ |
| Suche GPS | gestrichelte Pfeilspitze `ic_ts_follow_wait` | `surfaceContainer` | Folgen endet; ohne Tipp folgt die Karte, sobald ein Standort da ist | „Folgen aus“; beim Wechsel in diesen Zustand „Suche GPS-Signal …“ | „Mein Standort, GPS wird gesucht“ |

- Verschieben der Karte beendet das Folgen ohne Meldung. Plus/Minus beendet es nicht.
- Beim Öffnen der App steht die Karte erst da, wo sie zuletzt war. Ist ein frischer Standort da, folgt sie ihm und behält den zuletzt gewählten Zoom; war weiter herausgezoomt als Stufe 13, geht sie auf Stufe 15. Ohne gemerkte Lage (erster Start) gilt Stufe 15. Beide Kartenarten verhalten sich gleich.
- Dauer und Art der Meldungen: Abschnitt 2.6. Der Vorleser bekommt sie als Statusmeldung.
- Fehlt die Standort-Erlaubnis, zeigt der Tipp den vorhandenen Standort-Hinweis statt einer Meldung.
- Hilfeseite 2 „Die Karte bedienen“ erklärt in einem Absatz die Zeichen der Kompassnadel (Abschnitt 1.1) und die drei der Pfeilspitze.

## 4. Menü

Regeln: sechs Gruppen, höchstens fünf Einträge, jeder mit Symbol und Wort. Ein Tipp auf einen Eintrag schließt das Menü und öffnet die Funktion.
Einträge mit einer Auswahl (Karte wählen, Wandern oder Rad, Berge schattieren, Kartendrehung) öffnen ein eigenes kleines Blatt mit den sichtbaren Optionen; die gewählte ist markiert.
Zurück-Taste, Wischen nach unten und „Schließen“ schließen das Menü, bevor etwas anderes zugeht. Was gerade nicht geht, bleibt sichtbar und nennt den Grund.
Der Kopf zeigt „Menü“ und „Schließen“, bei jeder Schriftgröße in einer Zeile.

| Nr. | Gruppe | Einträge in dieser Reihenfolge |
|---|---|---|
| 1 | Finden | Ort suchen · In der Nähe · Koordinaten |
| 2 | Planen | Route planen · Rundtour · Strecke messen · Wetter |
| 3 | Unterwegs (beim Öffnen gewählt) | Parkplatz · Punkt auf der Karte · Zurück zum Start · Große Anzeige · GPS & Kompass |
| 4 | Karte | Karte wählen · Wandern oder Rad · Berge schattieren · Kartendrehung |
| 5 | Touren | Bibliothek · Datei hinzufügen |
| 6 | Hilfe | Standort teilen · Hilfe · Einstellungen |

Aufbau des Blatts: Höhe rund 512, Ecken oben 28. Links Gruppen, 104 breit (146 ab Schrift 150 %), je mindestens 72 hoch, Text `labelMedium` (16 sp). Rechts die Einträge der gewählten Gruppe, je mindestens 76 hoch, Symbol 32 (28 ab Schrift 150 %), Text `bodyLarge` (18 sp). Kopf „Menü“ in `titleLarge` (22 sp), rechts „Schließen“.
Das Menü öffnet immer mit „Unterwegs“, nie mit der zuletzt benutzten Gruppe.
Das Blatt ist in jeder Gruppe gleich hoch, damit nichts springt. Die gewählte Gruppe ist an Fläche (`primaryContainer`) und fetter Schrift zu erkennen, der Vorleser sagt „ausgewählt“.

Große Schrift (ab 150 %):
- Einträge brechen auf mehrere Zeilen um, die Zeile wächst mit. Kein Text wird gekürzt (kein `maxLines`, keine Auslassungspunkte).
- „Kartendrehung“ ist das längste Wort und passt bei 200 % nur knapp. Passt ein Wort nicht, wird es mit Trennstrich umbrochen (`Hyphens.Auto`, `LineBreak.Paragraph`, Sprache Deutsch), nie mitten im Wort ohne Strich.
- Läuft die rechte Liste über, rollt sie für sich allein: mit sichtbarer Rolleiste und angeschnittenem letztem Eintrag. Die Gruppen links und der Kopf bleiben stehen.
- Reicht die Höhe für die sechs Gruppen nicht, rollt auch die linke Spalte sichtbar.
- Im Entwurf passen alle sechs Gruppen bei 200 % ohne Rollen (Blatt 512 dp).

## 5. Icons

Eigene Zeichnung im 24er-Raster, Vorlagen als SVG: Arbeitsordner TF-DESIGN, `icons-svg/`, Dateiname wie das Drawable. Grundton `onSurface`, Zweitton `primary`; auf dem Menü-Knopf `onPrimary` und `primaryContainer`.
Als Vektor-Drawables mit zwei Pfadfarben (nur `@color/ts_*`) anlegen und ohne `tint` zeichnen, sonst geht der Zweitton verloren.
Regel: Funktionen von TrailScout (Menü, Gruppen, Einträge, Folgen, Aufzeichnen, Punkt hier) haben ein eigenes Zeichen, Tabelle 5.1. Allgemeine Bedienzeichen, die jeder kennt, sind Material-Symbole, Tabelle 5.2. Auf den übrigen Bildschirmen bleiben die Material-Symbole.

### 5.1 Eigene Zeichen (`ic_ts_*`)

| Drawable | Bedeutet | Motiv |
|---|---|---|
| `ic_ts_menu` | Menü | zwei Wegweiser-Bretter an einem Weg; dunkel, darum nur auf `primary` |
| `ic_ts_record` | Aufzeichnen | Ring mit Punkt |
| `ic_ts_follow` | Folgt | gefüllte, geteilte Pfeilspitze |
| `ic_ts_follow_off` | Mein Standort, folgt nicht | hohle Pfeilspitze |
| `ic_ts_follow_wait` | GPS wird gesucht | gestrichelte Pfeilspitze |
| `ic_ts_group_find` | Gruppe Finden | Fernglas |
| `ic_ts_group_plan` | Gruppe Planen | Stift |
| `ic_ts_group_go` | Gruppe Unterwegs | Schuhabdrücke |
| `ic_ts_group_map` | Gruppe Karte | Kartenlagen |
| `ic_ts_group_tours` | Gruppe Touren | Rucksack |
| `ic_ts_group_help` | Gruppe Hilfe | Scheibe mit Fragezeichen; Zeichenfarbe des Fragezeichens = Fläche dahinter |
| `ic_ts_search` | Ort suchen | Lupe mit Berg im Glas |
| `ic_ts_nearby` | In der Nähe | Hütte mit Schornstein |
| `ic_ts_coords` | Koordinaten | Gitter mit Punkt |
| `ic_ts_route` | Route planen | Schlangenweg zur Fahne |
| `ic_ts_round` | Rundtour | Kreispfeil um einen Punkt |
| `ic_ts_measure` | Strecke messen | Lineal mit Messlinie |
| `ic_ts_weather` | Wetter | Sonne hinter Wolke |
| `ic_ts_point` | Punkt hier | Nadel mit Plus |
| `ic_ts_parking` | Parkplatz | Auto von vorn |
| `ic_ts_backstart` | Zurück zum Start | Kehrpfeil mit Startpunkt |
| `ic_ts_bigview` | Große Anzeige | Rahmen mit großer Zahl |
| `ic_ts_gps` | GPS & Kompass | Kompassrose |
| `ic_ts_maps` | Karte wählen | Faltkarte |
| `ic_ts_mode` | Wandern oder Rad | Wanderschuh |
| `ic_ts_shade` | Berge schattieren | Berge mit Schattenseite |
| `ic_ts_rotate` | Kartendrehung | Nordpfeil unter einem Bogen mit zwei Spitzen |
| `ic_ts_library` | Bibliothek | Ordner mit Wegspur |
| `ic_ts_import` | Datei hinzufügen | Pfeil in die Ablage |
| `ic_ts_sharepos` | Standort teilen | Nadel mit Funkwellen |
| `ic_ts_help` | Hilfe | Sprechblase mit Fragezeichen |
| `ic_ts_settings` | Einstellungen | drei Schieberegler |
| ohne Datei, `drawNeedleSign` | Kompassnadel | vier Zeichen je Drehmodus, Abschnitt 1.1 |

### 5.2 Material-Symbole auf Karte, Leiste und Menü

Einfarbig mit `tint` in der Textfarbe des Knopfs. „Neu“ heißt: Datei fehlt in `res/drawable`, TF-SHELL holt sie wie die vorhandenen (ux-spec §5.1).

| Sichtbares Zeichen | Eigen oder Material | Drawable | Datei |
|---|---|---|---|
| Plus | Material | `ic_add` | neu |
| Minus | Material | `ic_remove` | neu |
| Rückgängig (Planer, Messen) | Material | `ic_undo` | neu |
| Starten (Navigation) | Material „directions“: Raute mit Abbiegepfeil | `ic_directions` | neu |
| Beenden (Planer), Navigation beenden, Schließen, Abbrechen | Material | `ic_close` | vorhanden |
| Pause, auch vor „Pausiert“ | Material | `ic_pause` | vorhanden |
| Weiter (Aufzeichnung) | Material | `ic_play_arrow` | vorhanden |
| Stopp (Aufzeichnung) | Material | `ic_stop` | vorhanden |
| Abbiegepfeile, Gabelung, Wenden, Kreisverkehr, geradeaus | Material, Zuordnung wie `turnIcon()` | `ic_turn_*`, `ic_fork_*`, `ic_u_turn_left`, `ic_roundabout_right`, `ic_straight` | vorhanden |
| Aufklappen | Material | `ic_keyboard_arrow_up` | neu |
| Zuklappen | Material | `ic_keyboard_arrow_down` | neu |
| Mehr (Ziel) | Material, wie Aufklappen | `ic_keyboard_arrow_up` | neu |
| Umkehren, Höhenprofil (Planer) | Material | legt TF-PANELS fest | offen |
| Punkt speichern (Ziel) | eigen, dieselbe Sache wie „Punkt hier“ | `ic_ts_point` | 5.1 |
| Richtung zeigen (Ziel) | eigen, dieselbe Sache wie „GPS & Kompass“ | `ic_ts_gps` | 5.1 |
| Fertig (Planer, Messen) | Material | `ic_check` | vorhanden |
| Löschen (gewählter Punkt) | Material | `ic_delete` | vorhanden |
| Offline-Routen laden | Material | `ic_download` | vorhanden |
| Speichern, Teilen | Material | `ic_save`, `ic_share` | vorhanden |
| Als Start | Material | `ic_trip_origin` | neu |
| Wandern, Rad (Auswahl im Planer) | Material | `ic_hiking`, `ic_directions_bike` | vorhanden |
| Ansagen an/aus | Material | `ic_volume_up` | neu |
| Warnung, kein GPS beim Navigieren | Material | `ic_warning` | vorhanden |
| Angekommen | Material | `ic_flag` | vorhanden |
| Route hierher | eigen, dieselbe Sache wie „Route planen“ | `ic_ts_route` | 5.1 |
| Mein Standort als Start | eigen, dieselbe Sache wie „Mein Standort“ | `ic_ts_follow_off` | 5.1 |
| Navigation wartet auf GPS | eigen, dieselbe Sache wie „GPS wird gesucht“ | `ic_ts_follow_wait` | 5.1 |

- „Starten“ trägt nie eine Pfeilspitze: Die gehört allein zu „Mein Standort“ und „Folgt“ (K19). `ic_navigation` entfällt deshalb auf Karte, Leiste und Abbiege-Karte. Die Bilder in `variants/` und `states/` tragen teils noch andere Zeichen (Pfeil an „Starten“, Aufnahmezeichen an „Fertig“ und „Stopp“), es gelten die Tabellen.
- „Menü“ in der Fußreihe braucht ebenfalls eine Fläche in `primary`: `ic_ts_menu` ist auf dunkler Leiste nicht zu sehen.
- Eigene Zeichen haben feste Farben. Was gerade nicht geht, wird über die Deckkraft blass, nicht über `tint`.
- „Starten“ trägt auch nicht `ic_play_arrow`: Bei pausierter Aufzeichnung stünde das Zeichen sonst zweimal für Verschiedenes da.

## 6. Platz jeder heutigen Funktion

Nummern und Buchstaben aus `inventory.md`. Jede Funktion hat genau einen Hauptplatz.

| Nr. | Funktion | Platz |
|---|---|---|
| 1 | Folgen/Folgt | Karte, rechts über der Leiste |
| 2 | Aufzeichnen (danach Wandern/Rad) | Leiste links |
| 3 | Pause/Weiter | Leiste links antippen, aufgeklappt; beim Planen, Ziel und Messen Laufzeile antippen (2.5) |
| 4 | Stopp | wie Pause/Weiter, mit Bestätigung |
| 5 | Kompassnadel, zeigt den Drehmodus | Karte, links oben; Tippen öffnet „Kartendrehung“, „Norden oben“ richtet nach Norden aus |
| 6 | Drehmodus | Kompassnadel oder Menü › Karte › Kartendrehung, drei Optionen: Norden oben, Gehrichtung oben, Blickrichtung oben |
| 7 | Route planen | Menü › Planen |
| 8 | Ort suchen | Menü › Finden; im Planer zusätzlich aufgeklappt |
| 9 | Punkt hier | Leiste rechts, ein Tipp speichert sofort; beim Planen, Ziel und Messen in der Fußreihe (2.2) |
| 10 | Rückgängig nach „Punkt hier“ | Meldung über der Leiste (2.6) |
| 11 | Standort teilen | Menü › Hilfe |
| 12 | GPS & Kompass | Menü › Unterwegs |
| 13 | Koordinaten | Menü › Finden; im Planer zusätzlich aufgeklappt |
| 14 | Bibliothek | Menü › Touren |
| 15 | Einstellungen | Menü › Hilfe |
| 16 | Standort-Hinweis (Weiter, Später, Einstellungen öffnen, Schließen) | Meldung über der Leiste, „Schließen“ ersetzt „Später“ (2.6) |
| 17 | Kartengesten, langes Tippen = Punkt, Tippen auf Punkt = bearbeiten | Karte; sichtbare zweite Wege: Plus/Minus, Punkt hier, Kartendrehung |
| 18 | Zurück-Taste | schließt zuerst das Menü, dann der Reihe nach wie in 2.2 |
| B1 | Ziel-Leiste: Als Ziel | Platz in der Mitte „Route hierher“, beim Navigieren „Neues Ziel“ |
| B2 | Ziel-Leiste: Als Start | Platz links |
| B3 | Ziel-Leiste: Schließen | rechts oben im Zielkopf |
| C1 | Planer: Start, Ziel, Zwischenpunkt setzen, Punkt wählen | Tippen auf die Karte |
| C2 | Planer: Mein Standort als Start, Offline-Routen laden/abbrechen, Navigation starten | mittlerer Knopf der Leiste, je nach Lage einer davon (Wortlaut in 2.3) |
| C3 | Planer: Punkt löschen, Fertig | Löschen Platz rechts, Fertig Mitte; nur bei gewähltem Punkt |
| C4 | Planer: Wandern/Rad, Speichern, Teilen (GPX/KML/KMZ) | aufgeklappte Zeile; Speichern und Teilen erst mit fertiger Route |
| C5 | Planer: Beenden mit Rückfrage | Leiste rechts |
| D1 | Navigation beenden | Restzeile antippen, aufgeklappt; beim Planen, Ziel und Messen Laufzeile antippen (2.5) |
| D2 | Navigation: Schließen nach Ankunft | Abbiege-Karte oben |
| D3 | Navigation: Abbiegung, Warnungen, Neue Route | Abbiege-Karte oben |
| D4 | Navigation: Reststrecke und Restzeit | Restzeile über der Leiste; beim Planen, Ziel und Messen in der Laufzeile |
| E1 | Bibliothek: suchen, sortieren, filtern, Ordner, ein-/ausblenden, teilen, löschen | Bibliothek, unverändert |
| E2 | Track: zeigen, folgen, bearbeiten, kopieren, teilen (auch als Bild), löschen, Höhenprofil | Track in der Bibliothek |
| E3 | Punkt: Name, Symbol, Notiz, Ordner, Foto, teilen, Richtung im Kompass, löschen, sichtbar schalten | Punkt-Seite |
| E4 | Datei hinzufügen (GPX, KML, KMZ) | Menü › Touren |
| E5 | Einstellungen: Karte wählen | Menü › Karte › Karte wählen |
| E6 | Einstellungen: Karte hinzufügen, holen, Teilkarte löschen, Offline-Routen laden und löschen | Einstellungen › Karten und Daten |
| E7 | Einstellungen: Sicherung | Einstellungen › Sicherung |
| E8 | Einstellungen: Koordinatenformat | Einstellungen › Anzeige |
| E9 | Einstellungen: Ansagen, Test-Ansage, Bildschirm an | Einstellungen › Navigation bzw. Aufzeichnung |
| E10 | Speichern nach der Aufzeichnung: Speichern, Weiter aufzeichnen, Verwerfen | Formular nach Stopp |
| E11 | Benachrichtigung: Pause, Weiter, Stopp | Benachrichtigung, unverändert |
| E12 | Dateien und Karten von außen (Teilen, Öffnen mit) | Systemmenü, unverändert |

## 7. Platz jeder geplanten A-Funktion

| Nr. | Funktion | Platz |
|---|---|---|
| A1 | Höhendaten laden, Schummerung | Laden: Einstellungen › Karten und Daten; Schalter: Menü › Karte › Berge schattieren |
| A2 | Kartenansicht Wandern oder Rad | Menü › Karte |
| A3 | Maßstab und Plus/Minus | Karte |
| A4 | Ortssuche ohne Internet | in „Ort suchen“, darin „Im Internet suchen“ |
| A5 | In der Nähe | Menü › Finden |
| A6 | Strecke messen | Menü › Planen; Leiste mit Rückgängig und Fertig (2.3) |
| A7 | Planer: Höhenprofil, Rückgängig, Umkehren, Zurück zum Start | Rückgängig in der Leiste, der Rest in der aufgeklappten Zeile |
| A8 | Rundtour vorschlagen | Menü › Planen; Leiste mit Ändern und Suchen, danach „Andere Runde“ im Planer (2.3) |
| A9 | Gespeicherte Route mit Ansagen führen | Track in der Bibliothek |
| A10 | Rückweg und Gegenrichtung | Menü › Unterwegs › Zurück zum Start; Gegenrichtung am Track |
| A11 | Große Anzeige | Menü › Unterwegs |
| A12 | Parkplatz merken | Menü › Unterwegs |
| A13 | entfallen (Wunsch des Besitzers, 22.12.2026) | – |
| A14 | Wetter und Warnungen | Menü › Planen |
| A15 | Sicherung einspielen | Einstellungen › Sicherung |
| A16 | Meereshöhe | GPS & Kompass |
| A17 | Hilfe | Menü › Hilfe |

## 8. Prüfpunkte für die Umsetzung

- Kartenhöhe in Ruhe mindestens 750 dp, höchstens vier Bedienelemente auf der Karte.
- Kein Element überdeckt ein anderes, bei Schrift 100 % und 200 %; jede Trefferfläche mindestens 48 × 48 dp.
- Unter der Leiste und hinter der Navigationsleiste ist keine Karte zu sehen (Drei-Knopf- und Gestensteuerung).
- Jede der 30 Zeilen aus 2.5: Pause/Weiter, Stopp, Navigation beenden und Menü sind dort, wo die Tabelle es sagt, und lösen ihre Wirkung aus; Kartenhöhe bei Navigieren + Aufzeichnen mindestens 560 dp.
- Planer, Ziel und Messen öffnen und schließen, während aufgezeichnet und navigiert wird: Dauer läuft weiter, die Navigation führt weiter.
- Statusleiste: weiße Symbole auf heller Karte mindestens 3:1 bis zur Unterkante, auch bei 48 dp hoher Statusleiste.
- Folgen: je Zustand ein Test auf Symbolbeschreibung, Meldungstext und Wirkung auf die Karte.
- Menü: öffnet nach jeder Benutzung wieder mit „Unterwegs“; Zurück-Taste schließt zuerst das Menü; bei 200 % ist jeder Eintrag jeder Gruppe ganz lesbar oder durch Rollen erreichbar.
- Handtest am echten Handy (Besitzer): Karte ansehen, Menü öffnen, je Gruppe einen Eintrag öffnen, „Punkt hier“ und Rückgängig, Aufzeichnen mit Pause und Stopp, alles auch mit großer Schrift.
