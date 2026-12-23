# Daten für diese Gegend, Bild-Anleitungen, Anzeigegröße, Punkte (Entwurf)

Stand 22.12.2026, Entwurf für das zweite Paket. Noch nichts davon ist gebaut. Es gelten `ux-spec.md` (Farben, Schrift, Bausteine) und `map-screen.md` (Karte, Leiste, Menü, Meldungen); wo dieser Entwurf eine ihrer Regeln ändert, steht es dabei.

Leser der App ist jemand über 70 ohne Vorwissen. Darum gilt überall: ein Gedanke je Satz, Knöpfe heißen in der Anleitung genau wie auf dem Bildschirm, nichts lädt ohne Tipp.

Die Dateinamen der Skizzen sind Arbeitsmaterial und liegen nicht im Repo. Wer nur dieses Dokument liest, verpasst nichts: Aufbau, Texte und Maße stehen vollständig hier.

## A Blatt „Daten für diese Gegend“

Skizzen: `blatt-hoch.png`, `blatt-200.png`, `blatt-laden.png` (während des Ladens), `hinweis-hoch.png`, `hinweis-200.png`.

### A.1 Einstiege

| Einstieg | Wo | Was passiert |
|---|---|---|
| Menü | Gruppe „Karte“, zweiter Eintrag nach „Karte wählen“: „Daten für diese Gegend“ | Das Blatt geht auf. Die Gruppe hat dann fünf Einträge, das ist die Grenze aus `map-screen.md` §4 |
| Einstellungen | „Karten und Daten“, ganz oben | Dieselben drei Zeilen für den zuletzt gezeigten Ausschnitt. Darunter bleiben die Listen zum Verwalten und Löschen |
| Von selbst | Hinweis auf der Karte, Knopf „Ansehen“ | Das Blatt geht auf. Regeln in A.6 |

Alle drei zeigen denselben Baustein mit demselben Zustand. Ein zweiter Weg mit eigenen Texten entsteht nicht.

### A.2 Welche Gegend gemeint ist

- Gegend = sichtbarer Kartenausschnitt in dem Moment, in dem das Blatt aufgeht. Danach steht sie fest, auch wenn die Karte weiterläuft. Grund: Sonst wechseln Größen und Knöpfe unter dem Finger.
- Bei gedrehter Karte gilt das umschließende Rechteck. `MapEngine` bekommt dafür `visibleBox(): GeoBox?`; heute gibt es nur `position()`.
- **Zu weit herausgezoomt:** Ist eine Kante länger als 1,0 Grad, zeigt das Blatt keine Lade-Knöpfe, sondern: „Du siehst gerade ein sehr großes Gebiet.“ und den Knopf „Näher heran“. Er holt die Kartenmitte auf 1,0 Grad heran und füllt das Blatt neu. Grund: So sind es höchstens vier Höhen-Gebiete (1° × 1°) und vier Routen-Gebiete (5° × 5°), und niemand lädt Gigabytes für die falsche Gegend.
- **Keine Karte da:** Die Gegend ist ein Feld von 0,5 Grad um den Standort. Ist auch kein Standort bekannt, zeigt das Blatt Deutschland in drei Teilen zum Antippen (Bild aus B.3); die Mitte des angetippten Teils ist dann die Kartenmitte im Sinn von A.5.

### A.3 Die drei Zeilen

| Zeile | Wozu, ein Satz | Größe vor dem Laden | Knopf |
|---|---|---|---|
| Karte | „Zeigt Wege, Orte und Berge.“ | „1,6 GB laden · braucht 4,0 GB Platz“, darunter „Am besten im WLAN.“ (Zahlen je Teil: A.5) | „Laden“; bis MAP-DOWNLOAD „Karte holen“ |
| Offline-Routen | „Damit plant die App Wege ohne Internet.“ | „etwa 183 MB“, unbekannt: „100 bis 450 MB“ | „Laden“ |
| Höhendaten | „Zeigt, wo es bergauf geht.“ | „etwa 5 bis 10 MB“ je Gebiet | „Laden“ |

Stand je Zeile, immer Zeichen **und** Wort, nie nur Farbe:

| Stand | Zeichen, Farbe | Text |
|---|---|---|
| Da | Haken, `ts_success` | „Ist da“ |
| Fehlt | Pfeil nach unten, `ts_onSurface` | „Fehlt“ |
| Teilweise | halber Kreis, `ts_warning` | „Ein Teil fehlt noch · etwa 10 MB“ |
| Lädt | Balken, `ts_primary` | „45 von 183 MB“ |
| Wartet | Uhr, `ts_onSurfaceVariant` | „Kommt gleich dran“ |
| Wartet auf WLAN | Uhr, `ts_onSurfaceVariant` | „Wartet auf WLAN“, Knopf „Trotzdem laden“ (A.4) |
| Kaputt | Warndreieck, `ts_error` | „Datei ist kaputt“, Knopf „Neu laden“ |
| Alt | Haken, `ts_success` | „Ist da · Stand: März 2025“, Knopf „Neu laden“; bei der Karte nur nach der Regel in A.5 |
| Gibt es nicht | Strich, `ts_onSurfaceVariant` | „Gibt es für diese Gegend nicht“ |

- Die Größen kommen aus einer eingebauten Tabelle. Beim Öffnen des Blatts geht **nichts** ins Netz. Sobald ein Download läuft, zeigt die Zeile die echte Größe des Servers.
- Zeilen stehen untereinander, jede mindestens 76 dp hoch. Ab 150 % Schrift rutscht der Knopf unter den Text und wird so breit wie die Zeile.

**Woran die App „kaputt“ erkennt.** Je Datenart eine Regel, geprüft beim Öffnen des Blatts, ohne die ganze Datei zu lesen:

| Daten | Kaputt, wenn | Heute |
|---|---|---|
| `.map` (OpenAndroMaps und andere) | der Datei-Kopf unlesbar ist oder die Dateigröße nicht der Größe im Kopf entspricht (Byte 28 bis 35; bei der Karte Rheinland-Pfalz nachgemessen: gleich) | wird nur beim Import geprüft |
| PMTiles | der Kopf unlesbar ist oder die Datei kürzer ist als `PmtilesHeader.declaredBytes` | wird nur beim Import geprüft |
| Höhendaten | die Datei da ist, aber nicht genau `DemTile.HGT_BYTES` groß | `DemTile.loaded` lässt sie still weg, die Zeile hieße „Fehlt“. AREA-LOGIC meldet sie getrennt |
| Offline-Routen | der Planer sie als kaputt gemeldet hat (`RouteResult.BrokenTiles`) und sich die Datei seitdem nicht geändert hat | die Liste kennt nur Name und Größe, das Format hat keine Größe im Kopf, die wir nutzen |

Nennt die Engine das kaputte Gebiet, merkt sich die App nur dieses. Das tut sie nur bei falscher Fassung oder unlesbarem Dateianfang, nicht bei einer zu kurzen Datei oder falscher Prüfsumme. Ohne Namen öffnet die App die Gebiete auf dem Handy der Reihe nach und merkt sich die, bei denen das scheitert: zuerst die der Route und 0,07° darum herum, dann die übrigen, denn die Engine sucht auch weit neben der Luftlinie. Das liest je Datei rund 100 KB, läuft im Hintergrund und nur nach so einer Meldung. Lassen sich alle öffnen, liegt der Schaden weiter hinten; dann liest sie in derselben Reihenfolge den ganzen Inhalt (bis 263 MB je Datei) und merkt sich die Gebiete, in denen eine Prüfsumme nicht stimmt. Ist eins in der Nähe dabei, liest sie die übrigen nicht mehr. Das dauert Sekunden und endet mit „Abbrechen“. Ist auch der Inhalt überall heil, merkt sie sich alle Gebiete der Route samt Umkreis, bei der Rundtour in jede mögliche Richtung. Hat sich eine Datei seit dem Beginn der Berechnung geändert oder fehlt sie, zählt ihr Gebiet nie als kaputt; bleibt keins übrig, heißt es nur „ließ sich nicht berechnen“, ohne Knopf zum Laden. Jedes Gebiet steht mit Dateigröße und Änderungszeit im Vermerk. Planer und Rundtour bieten immer genau die vermerkten Gebiete zum Neuladen an. Der Vermerk gilt nicht mehr, sobald sich Größe oder Zeit ändert oder eine Route durch dieses Gebiet gelingt. Er liegt nur auf dem Handy und kommt nicht in die Sicherung.

### A.4 „Alles laden“

- Knopf unter den Zeilen, volle Breite: „Alles laden · etwa 200 MB“. Er zählt nur, was fehlt oder kaputt ist; die Karte nur in den Fällen, in denen die Tabelle in A.5 es sagt. Bleibt nichts zu zählen, steht dort statt des Knopfs ein Satz. „Für diese Gegend ist alles da.“ heißt er nur, wenn alle drei Zeilen mit „Ist da“ beginnen, sonst gilt die Tabelle „Der Satz, wenn nichts mehr zu laden ist“ in A.5.
- Reihenfolge: Höhendaten, Offline-Routen, Karte. Grund: Das Kleinste ist zuerst fertig, ein Abbruch verliert am wenigsten.
- **Speicherprüfung vor dem ersten Byte:** Summe der fehlenden Teile plus 200 MB Reserve. Bei der Karte zählen ZIP und entpackte Karte zusammen, die Zahlen stehen in A.5. Reicht es nicht: „Zu wenig Platz: 4,0 GB nötig, 2,1 GB frei. Lösche eine alte Karte oder Fotos.“ mit dem Knopf „Karten ansehen“; er öffnet „Karten und Daten“, wo man Karten löscht. Der Knopf „Ohne die Karte laden“ erscheint dazu, wenn der Rest passt.
- **Mobiles Netz und mehr als 50 MB:** Rückfrage „Du bist nicht im WLAN. Das Laden kann Geld kosten.“ mit „Jetzt nicht“ (vorgewählt) und „Trotzdem laden“.
- **Der Karten-Job trägt die ganze Schlange** (ab MAP-DOWNLOAD). Jeder Tipp im Blatt, der etwas lädt, plant ihn sofort, noch vor dem ersten Byte: „Alles laden“, „Laden“, „Neu laden“, „Weiter laden“, „Noch einmal“, „Trotzdem laden“. In diesem Moment ist die App sichtbar, nur dann erlaubt Android das Planen. Der Job lädt danach Teil für Teil in der Reihenfolge oben, die Karte also im selben Job. Es muss nichts mehr geplant werden, wenn der Bildschirm aus oder eine andere App offen ist. Läuft der Job schon, hängt ein weiterer Tipp seinen Teil nur hinten an.
- **Nie zwei Downloads zugleich:** Es gibt genau einen Job mit fester Nummer, und nur die Schlange startet Teile, immer einen. Solange sie läuft, auch während der Karte, sehen Planer, Rundtour und Einstellungen „Lädt schon“ und starten nichts.
- **Plan:** Was noch zu laden ist (Gebiete, Kartenteil, Netz-Regel), liegt als kleine Datei auf dem Handy, nicht in der Sicherung. Startet Android den Job neu, liest er sie und überspringt, was schon da ist. Nach einem Fehler endet der Job; „Noch einmal“ plant ihn neu für alles, was noch fehlt.
- **Das WLAN bricht beim Laden weg** (jemand verlässt das Haus): Was im WLAN gestartet ist, lädt nie von selbst mobil weiter. Es hält an, auch bei kleinen Teilen, und die Zeile zeigt „Wartet auf WLAN“ mit dem Knopf „Trotzdem laden“. Ist das WLAN wieder da, geht es ohne neuen Tipp weiter; der Tipp dafür war schon da.
  - Im WLAN gestartet, verlangt der Job ein Netz ohne Kosten (`NET_CAPABILITY_NOT_METERED`). Android hält ihn an und startet ihn wieder. „Trotzdem laden“ plant ihn neu, ohne diese Bedingung.
  - Von der Karte bleibt der geladene Teil. Offline-Routen und Höhendaten können nicht fortsetzen, darum beginnt der halbe Teil von vorn.
  - Bis MAP-DOWNLOAD läuft die Schlange ohne Job in der App, nur mit Offline-Routen und Höhendaten, und beobachtet das WLAN selbst.
  - Wer mit „Trotzdem laden“ gestartet hat, lädt in jedem Netz weiter.
- **Abbrechen** steht statt „Alles laden“, solange die eigene Schlange läuft. Es beendet sie; fertige Teile bleiben, der halbe Teil wird gelöscht (bei der Karte bleibt er für das Fortsetzen, siehe A.5).
- Blatt schließen, Drehen und Bildschirmwechsel brechen nichts ab. Wer das Blatt wieder öffnet, sieht den Fortschritt.
- Solange es MAP-DOWNLOAD nicht gibt, lädt „Alles laden“ nur Höhendaten und Offline-Routen und heißt „Routen und Höhen laden“, wenn die Karte fehlt. Der Knopf verspricht nie mehr, als er tut.

**Wenn es nicht klappt.** Jeder Fehler hat einen Satz und einen nächsten Schritt. Der Satz steht in der Zeile, nicht als flüchtige Meldung. Die Schlange hält danach an; was fertig ist, bleibt.

| Fehler | Text | Knopf |
|---|---|---|
| Server antwortet nicht | „Der Server antwortet gerade nicht. Versuche es später noch einmal.“ | „Noch einmal“ |
| Serverfehler (5xx), Umleitung oder eine andere unerwartete Antwort | „Der Server hat gerade ein Problem. Versuche es später noch einmal.“ Einer Umleitung folgt die App nie | „Noch einmal“ |
| Datei ist weg (404), Karte | „Diese Karte liegt nicht mehr an ihrem Platz. Hole sie im Browser.“ | „Karte im Browser holen“ |
| Datei ist weg (404), Offline-Routen oder Höhendaten | „Gibt es für diese Gegend nicht“ | – |
| Verbindung reißt ab, WLAN ist noch da | „Die Verbindung ist abgerissen.“ | „Noch einmal“, bei der Karte „Weiter laden“ |
| Speichern schlägt fehl | „Das Speichern hat nicht geklappt. Prüfe, ob auf dem Handy noch Platz ist.“ | „Noch einmal“ |
| Geladene Datei ist kaputt | „Die Datei kam kaputt an.“ Die halbe Datei ist schon gelöscht, eine alte bleibt | „Noch einmal“ |

`RoutingData.text` unterscheidet das meiste davon heute schon (`routing_server_unreachable`, `routing_server_error`, `routing_interrupted`, `routing_write_failed`). AREA-LOGIC gibt je Fehler nur die Art zurück, die Texte gehören dem Blatt.

**Besitzer-Regel.** `DownloadOwner` bekommt den Wert `AREA`. Eine Schlange je App-Prozess (`AreaDownloads`) startet den nächsten Teil erst, wenn `RoutingData` und `ElevationData` frei sind. Grund: `RoutingData.download` ignoriert heute einen zweiten Aufruf still, der Teil ginge verloren. Läuft schon ein fremder Download (Planer, Rundtour, Einstellungen), zeigt die Zeile dessen Fortschritt ohne „Abbrechen“ und den Satz „Lädt schon für die Route.“ „Abbrechen“ ruft nur `cancelOwn(AREA)`. `ElevationData` hat noch keinen Besitzer und bekommt dieselbe Regel.

### A.5 Karte: Browser oder direkt?

**Ergebnis der Recherche:** Ein direkter Download aus einer kostenlosen App ist erlaubt. Die tragenden Belege mit Adresse, Wortlaut und Abrufzeit:

- <https://www.openandromaps.org/lizenzen>, gelesen am 22.12.2026, 18:23 UTC: „Der Sinn dieser Lizenzänderung besteht darin, Entwicklern die Freiheit zu geben, die OAM-Karten direkt zu importieren“. Die Lizenz ist CC BY-NC-ND 4.0.
- Das frühere Verbot („eine direkte Verlinkung der Downloadlinks ist nicht gestattet“) stand noch im Archivstand vom 01.10.2026 und fehlt seit der neuen Lizenz vom 10.12.2026.
- Der Kartenstil Elevate steht laut der Datei `licenses.txt` seines Autors auf derselben Website unter CC BY-NC-SA 4.0, gelesen am 22.12.2026, 18:23 UTC.

Bedingungen für die App: Sie bleibt kostenlos und verändert die Dateien nicht. „Über TrailScout“ nennt mit Link zur Lizenz: OpenAndroMaps, Elevate, die Kartendaten von OpenStreetMap (ODbL) und die Quellen der Höhenlinien, Viewfinderpanoramas und Sonny. Dazu der Satz „Karten und Kartenstil sind unverändert.“ Nicht belegt ist eine eigene Regel des Servers `ftp.gwdg.de` für Apps. Darum lädt die App nur nach Tipp, nur eine Datei zur Zeit und wiederholt nach einem Fehler nichts von selbst. Einzige Ausnahme: Android setzt den Job, den der Nutzer gestartet hat, nach einer Pause fort, zum Beispiel nach „Wartet auf WLAN“ (A.4).

**Was die App selbst lädt, muss niemand erklärt bekommen.** Darum lädt am Ende die App die Karte und den Kartenstil, und die Anleitung dafür ist die Seite „Daten für diese Gegend“ mit einem Tipp auf „Alles laden“. Zwei Stufen:

1. **MAP-BROWSER, noch ohne eigenen Lader.** „Karte holen“ öffnet den Browser gleich mit der Adresse der richtigen Datei, nicht mit einer Seite zum Suchen; erlaubt ist das seit der neuen Lizenz. Der Browser lädt sofort. In der Zeile steht danach der Rückweg (Tabelle unten) mit dem Knopf „Karte hinzufügen“. Der Satz und der Knopf bleiben, bis eine Karte da ist, auch nach einem Neustart. Für den Kartenstil gibt es unter „Karten und Daten“ den Knopf „Kartenstil holen“, der genauso direkt `Elevate.zip` öffnet. Er steht nur da, solange der Stil fehlt.
2. **MAP-DOWNLOAD.** Aus „Karte holen“ wird „Laden“, aus dem Weg über den Browser wird ein Balken. Der Kartenstil kommt von selbst mit. „Kartenstil holen“ lädt ebenfalls direkt.

**Der Rückweg aus dem Browser.** Jeder Knopf, der den Browser öffnet, zeigt beim Tipp einen Satz mit dem Weg zurück und dem nächsten Knopf. Er steht nach der Rückkehr noch da.

| Knopf | Satz |
|---|---|
| „Karte holen“ (Blatt) | „Der Browser lädt „Germany-Mid.zip“. Ist er fertig, öffne TrailScout wieder: „Menü“ → „Karte“ → „Daten für diese Gegend“. Tippe dann auf „Karte hinzufügen“.“ |
| „Kartenstil holen“ (Einstellungen) | „Der Browser lädt „Elevate.zip“. Ist er fertig, öffne TrailScout wieder: „Menü“ → „Hilfe“ → „Einstellungen“ → „Karten und Daten“. Tippe dann auf „Karte hinzufügen“, auch für den Kartenstil.“ |
| „Karte im Browser holen“ (Einstellungen; im Blatt bei M3, M8 und nach einem Fehler 404) | „Dein Browser zeigt die Seite mit den Karten. Ist deine Karte geladen, öffne TrailScout wieder: „Menü“ → „Hilfe“ → „Einstellungen“ → „Karten und Daten“. Tippe dann auf „Karte hinzufügen“.“ Der Satz steht schon in der Frage „Wo willst du wandern?“ |

**Wofür der Weg über die Seite im Browser bleibt:** für andere Länder und für einzelne Bundesländer, die kleiner sind als ein Teil von Deutschland, und als Ausweg, wenn OpenAndroMaps die Dateien umzieht und die eingebauten Adressen nicht mehr stimmen. Nur dafür gibt es die Seite „Karte für ein anderes Land“ (B.4, MAPS). Ist nur der Server weg, hilft auch der Browser nicht, denn die Seite verweist auf denselben Server.

„Karte im Browser holen“ (Einstellungen, „Karten und Daten“, bisher „Karten holen (openandromaps.org)“) fragt zuerst „Wo willst du wandern?“ mit „Deutschland“ und „Anderes Land“ und öffnet dann `downloads/deutschland` oder `downloads/europa`. Heute geht immer nur die deutsche Seite auf.

**Platz.** Eine Rechnung für das ganze Dokument: ZIP plus entpackte Karte plus 0,2 GB Reserve, aufgerundet. Im Browser ist es dieselbe Summe, weil die ZIP so lange in den Downloads liegt.

| Teil | Laden (ZIP) | Karte danach | Platz zum Laden |
|---|---|---|---|
| Nord, `Germany-North` | 1,9 GB | 2,5 GB | 4,7 GB |
| Mitte, `Germany-Mid` | 1,6 GB | 2,2 GB | 4,0 GB |
| Süd, `Germany-South` | 1,5 GB | 2,0 GB | 3,8 GB |

In der Anleitung für Deutschland (AREA) steht dafür nur eine Zahl, „5 Gigabyte“; sie reicht für jeden Teil. Die Seite für andere Länder (MAPS) sagt „bis zu 7 Gigabyte“: Die größte Karte beider Listen ist `Alps` mit 2819 MB laut Seite, nach derselben Rechnung braucht sie 6,95 GB.

**Die liegen gebliebene ZIP.** Was die App selbst lädt, löscht sie nach der Übernahme selbst. Kommt die ZIP aus dem Browser, fragt die App nach der Übernahme: „Die Karte ist da. Die geladene Datei brauchst du nicht mehr. Löschen? Das schafft 1,6 GB Platz.“ mit „Behalten“ und „Löschen“. Gelöscht wird über den Dateidienst von Android (`DocumentsContract.deleteDocument`). Ob der Ordner „Downloads“ das erlaubt, prüft MAP-BROWSER zuerst am Gerät; verweigert er es, kommt statt der Frage der Satz „Die Datei „Germany-Mid.zip“ liegt noch in den Downloads. Du kannst sie dort löschen.“

**Welcher Teil von Deutschland?** Die App bietet nur die drei großen Teile an, weil sie zusammen das ganze Land zeigen und drei Namen genügen. Es entscheidet die Kartenmitte: ab 51,2 Grad Nord „Nord“, ab 49,6 Grad „Mitte“, sonst „Süd“. Die Teile überlappen so weit, dass jeder Ausschnitt bis 1,0 Grad damit ganz in **einem** Teil liegt (Nord ab 50,11, Mitte 49,00 bis 51,77, Süd bis 50,50 Grad). Zwei Teile sind nie nötig.

**Wann ist die Karte da?** Der Stand hängt am Gebiet der geladenen Karten, nie an ihrem Namen. Vier Regeln:

1. **Die Kartenmitte zählt.** Eine Karte *passt*, wenn sie an der Kartenmitte Daten hat. Der Rand zählt nicht: Wer dort wandern will, schiebt die Karte hin, und dann ist dort die Mitte.
2. **„Hat Daten“ heißt bei OpenAndroMaps und jeder anderen `.map`-Datei:** Die Stelle liegt im Rechteck des Datei-Kopfs, **und** die Kachel der feinsten Unterdatei an dieser Stelle oder eine ihrer acht Nachbarn ist mindestens 1000 Byte groß. Die Größe steht im Kachel-Index am Anfang der Unterdatei, gelesen werden nur wenige Byte je Kachel. Damit stört es nicht, dass das Rechteck größer ist als die Karte. Gemessen an der Karte Rheinland-Pfalz: 4086 von 20 320 Kacheln sind kleiner, die Karte hört genau dort auf; bei Metz, das im Rechteck liegt, sind es 79 Byte, in Trier 315 432. AREA-LOGIC prüft die Schwelle an einer zweiten Karte.
3. **Bei PMTiles** gilt das Rechteck im Kopf, aber nur ab Zoomstufe 12 im Kopf (Byte 101). Sonst gälte eine Weltübersicht als Wanderkarte. Eigene PMTiles-Ausschnitte sind rechteckig, ein Index ist dort nicht nötig.
4. **Alle `.map`-Dateien zusammen sind eine Karte**, jede PMTiles-Datei ist eine eigene. Zuerst zählt die gewählte Karte, dann die anderen.

Ausgewertet wird von oben nach unten, die erste passende Zeile gilt. „Randpunkte“ sind 5 × 5 gleichmäßig verteilte Punkte im Ausschnitt.

| Nr. | Lage | Stand und Text | Knopf | Hinweis A.6 wegen der Karte | „Alles laden“ enthält die Karte |
|---|---|---|---|---|---|
| M1 | gewählte Karte passt | „Ist da“, wenn alt mit Stand | –, wenn alt: siehe „Wann ist eine Karte alt?“ | nein | nein |
| M2 | nur eine andere geladene Karte passt | „Ist da, aber nicht ausgewählt“ | „Diese Karte zeigen“ | nein | nein |
| M3 | eine geladene Karte, deren Rechteck die Mitte enthält oder unlesbar ist, ist kaputt (A.3) | „Datei ist kaputt“ | „Neu laden“; bei Karten, die die App nicht anbietet, „Karte im Browser holen“ | nein | ja, wenn es einer der drei Teile ist |
| M4 | keine passt, aber an mindestens einem Randpunkt sind Daten; Mitte in Deutschland, Teil noch nicht geladen | „Zeigt nur einen Teil dieser Gegend“ | „Laden“ (Teil nach der Mitte) | nein | nein |
| M5 | wie M4, aber Mitte im Ausland oder Teil schon geladen | „Zeigt nur einen Teil dieser Gegend“ | – | nein | nein |
| M6 | nirgends Daten, Mitte in Deutschland, Teil noch nicht geladen | „Fehlt“, dazu „Du brauchst den Teil Mitte (Germany-Mid).“ | „Laden“ | **ja** | **ja** |
| M7 | nirgends Daten, Mitte im Ausland, aber ein Randpunkt in Deutschland | „Fehlt“, dazu „Zum Laden gibt es hier nur den deutschen Teil.“ | „Laden“ (Teil nach diesem Randpunkt) | nein | nein |
| M8 | nirgends Daten, alles im Ausland | „Diese Gegend liegt nicht in Deutschland.“ | „Karte im Browser holen“ | nein | nein |
| M9 | nirgends Daten, aber der Teil ist schon geladen (offenes Meer) | „Gibt es für diese Gegend nicht“ | – | nein | nein |

**Kaputte Dateien (Nachtrag AREADATA-KAPUTT, 23.12.2026, geht M3 vor):** Einer der drei Teile zählt nur in seinem eingebauten Gebiet (`MapPart`) als kaputt; jede andere kaputte Datei steht nur in der Kartenliste, für die Zeile „Karte“, „Alles laden“ und den Schlusssatz ist sie so gut wie nicht da.

„In Deutschland“ entscheidet ein grober, selbst gezeichneter Umriss. Er dient nur dem Vorschlag für eine **noch nicht geladene** Karte, nie dem Stand einer vorhandenen.

**Wann ist eine Karte alt?** Nach 18 Monaten. Das Alter kommt aus dem Kopf der `.map`-Datei: Byte 36 bis 43, Tag der Herstellung in Millisekunden seit 1970 (bei der Karte Rheinland-Pfalz nachgemessen: 01.12.2026). Der Tag des Ladens zählt nicht. Bei PMTiles, bei 0 und bei einem Tag in der Zukunft ist das Alter unbekannt, dann gibt es kein „Alt“.

| Fall | Alt? | „Neu laden“ holt |
|---|---|---|
| M1, einer der drei Teile | ja, Text „Ist da · Stand: März 2025“ | genau denselben Teil noch einmal; die alte Karte bleibt, bis die neue geprüft ist |
| M1, Landeskarte oder Karte aus dem Ausland | ja, derselbe Text | nichts, der Knopf fehlt. Die App hat dafür keine Adresse und bietet nie ersatzweise den großen Teil an. Wer sie erneuern will, nimmt „Karte im Browser holen“ unter „Karten und Daten“ |
| M1, mehrere `.map`-Dateien haben hier Daten | die jüngste zählt | ist einer der drei Teile darunter, diesen, sonst nichts |
| M2 | nein. Die Zeile zeigt „Diese Karte zeigen“; danach gilt M1 | – |
| M3 | nein, kaputt geht vor | wie in der Tabelle oben |
| M4 bis M9 | nein, an der Kartenmitte ist keine Karte, die alt sein kann | – |

Einen der drei Teile erkennt die App am Dateinamen aus der eingebauten Tabelle (`MapPart`). Das entscheidet nur, was „Neu laden“ holt, nie den Stand. „Neu laden“ bei „Alt“ ist ein Angebot in der Zeile: kein Hinweis auf der Karte, kein Teil von „Alles laden“, kein Satz, der dazu rät.

**Was das für echte Fälle heißt**, zugleich die Testfälle von `AreaMapRuleTest`:

| Fall | Nr. |
|---|---|
| Karte Rheinland-Pfalz geladen und gewählt, Mitte bei Trier | M1, kein Rat zum Laden |
| Karte Rheinland-Pfalz, Mitte bei Metz: im Rechteck, aber ohne Daten; Trier am Rand | M5 |
| Karte Rheinland-Pfalz, Mitte in Hessen hinter dem Kartenende, Rand noch auf der Karte | M4: Knopf ja, Hinweis nein |
| Karte Rheinland-Pfalz, zwei Jahre alt, Mitte bei Trier | M1 mit Stand, ohne Knopf |
| Germany-Mid, zwei Jahre alt, Mitte in Hessen | M1 mit Stand, „Neu laden“ holt Germany-Mid |
| Karte Österreich geladen, Mitte in Tirol, halber Ausschnitt in Bayern | M1 |
| Nur Germany-South, Mitte knapp hinter der Grenze in Tirol: Die Datei reicht ein Stück über die Grenze | M1, solange dort Daten sind, danach M5 |
| Keine Karte, Ausschnitt halb in Frankreich, Mitte in Frankreich | M7; Mitte in Deutschland: M6 |
| Eigene PMTiles-Karte der Eifel gewählt, Mitte darin | M1 |
| PMTiles-Karte gewählt, die hier nicht reicht; Germany-Mid ist geladen und reicht | M2 |
| Germany-North, Mitte auf der Nordsee | M9; auf einer Insel M1 |

**Folge:** Wer für den Ausschnitt schon eine passende Karte hat (M1, M2), bekommt nirgends den Rat, eine Karte zu laden. Nur wer einen der drei Teile schon hat und dieser alt ist, sieht den Knopf „Neu laden“ für genau diese Datei. Der Hinweis und „Alles laden“ bieten die 1,5 bis 1,9 GB nur an, wenn im ganzen Ausschnitt nichts zu sehen ist (M6) oder die Datei kaputt ist (M3, nur „Alles laden“).

**Der Satz, wenn nichts mehr zu laden ist.** Er steht unter den drei Zeilen. In M3 bis M8 kommt zuerst, was da ist: „Routen und Höhen sind da.“ (fehlt eines davon, weil es das hier nicht gibt, nur das andere), dann der Satz zur Karte:

| Fall | Satz |
|---|---|
| M1, M2, Routen und Höhen da | „Für diese Gegend ist alles da.“ |
| M1, M2, Routen oder Höhen gibt es hier nicht | „Mehr gibt es für diese Gegend nicht.“ |
| M3 bei einer Karte, die die App nicht anbietet | „Die Karte ist kaputt. Tippe bei „Karte“ auf „Karte im Browser holen“.“ |
| M4 | „Die Karte zeigt nur einen Teil dieser Gegend. Fehlt dir etwas, tippe bei „Karte“ auf „Laden“.“ |
| M5 | „Die Karte zeigt nur einen Teil dieser Gegend.“ |
| M6, nur bis MAP-DOWNLOAD | „Die Karte fehlt noch. Tippe bei „Karte“ auf „Karte holen“.“ |
| M7 | „Die Karte fehlt noch. Für den deutschen Teil tippe bei „Karte“ auf „Laden“.“ |
| M8 | „Die Karte fehlt noch. Tippe bei „Karte“ auf „Karte im Browser holen“.“ |
| M9 | „Mehr gibt es für diese Gegend nicht.“ |

Bis MAP-DOWNLOAD heißt der Knopf auch in M4 und M7 „Karte holen“, der Satz nennt ihn dann so.

**Technik für MAP-DOWNLOAD:** Android-Job „vom Nutzer gestartet“ (Regeln: <https://developer.android.com/develop/background-work/background-tasks/uidt>), weil 1,6 GB länger dauern, als die App offen bleibt. Er wird beim Tipp geplant und trägt die ganze Schlange (A.4). Er braucht `RUN_USER_INITIATED_JOBS` und eine Benachrichtigung mit „Abbrechen“. Fortsetzen über `Range` und `If-Range` mit dem `ETag`; der Server meldet beides. Direkt aus dem Netz entpacken ist verworfen, weil es dann kein Fortsetzen gibt. Nach dem Laden übernimmt der vorhandene `OamImporter` die ZIP, danach löscht die App sie. Fehlt der Kartenstil Elevate (0,5 MB), lädt sie ihn gleich mit.

### A.6 Von selbst anbieten

Text: „Für diese Gegend fehlen Daten.“, Knopf „Ansehen“, dazu „Schließen“. Neuer Wert `AREA_DATA` am **Ende** von `MapNotice`: Jede andere Meldung geht vor.

Der Hinweis kommt nur, wenn alles zutrifft:

1. Die Karte fehlt nach Fall M6 (A.5), oder Offline-Routen fehlen. Eine vorhandene Karte, auch eine andere oder nicht gewählte, löst nie aus. Fehlende Höhendaten allein lösen nichts aus, sonst kommt der Hinweis fast überall.
2. Die Karte steht seit 10 Sekunden still und ist mindestens auf Zoom 11.
3. Das Handy meldet Internet. Das ist eine Abfrage im Gerät (`NetworkState.isOnline`), kein Netzzugriff.
4. Weder Navigation noch Ansage, Planen, Aufzeichnung, Punkt setzen, Kartenimport oder ein Download läuft, und kein Blatt ist offen.
5. Der Schalter „Fehlende Daten anbieten“ (Einstellungen, „Karten und Daten“, ab Werk an) ist an.
6. Für dieses Feld (1° × 1°) kam er noch nie, und seit dem Start der App noch gar nicht.

„Gezeigt“ zählt, sobald der Hinweis zu sehen war, nicht erst nach einem Tipp. Er verschwindet bei „Schließen“, bei „Ansehen“, bei der nächsten Meldung und sobald eine Bedingung aus Punkt 4 eintritt. Die Liste der Felder liegt nur auf dem Handy, enthält ganze Gradzahlen und kommt nicht in die Sicherung.

### A.7 Neue Netzzugriffe und Bedrohungsmodell

| Zugriff | Auslöser | Was der Server erfährt |
|---|---|---|
| `ftp.gwdg.de`, Karten-ZIP (neu) | Tipp auf „Laden“ oder „Alles laden“ | IP-Adresse, Uhrzeit, Name des Landesteils |
| `www.openandromaps.org`, `Elevate.zip` (neu) | derselbe Tipp, nur wenn der Stil fehlt | IP-Adresse, Uhrzeit |
| `brouter.de`, Offline-Routen (vorhanden) | Tipp | wie bisher: Name des Gebiets (5° × 5°) |
| Höhendaten bei Amazon (vorhanden) | Tipp | wie bisher: Name des Gebiets (1° × 1°) |

Mit MAP-BROWSER öffnet der Tipp dieselben zwei Adressen im Browser des Handys. Die App selbst geht dabei nicht ins Netz.

Vorschlag für `docs/threat-model.md`, neuer Abschnitt „D1–D6: Karten laden“ (die Datei ändert erst das Bau-Issue):

| Nr. | Gefahr | Abwehr | Test |
|---|---|---|---|
| D1 | Download ohne Wissen des Nutzers | Start nur aus dem Tipp; der Hinweis öffnet nur das Blatt | `AreaOfferTest.offerNeverLoads` |
| D2 | Falscher Server, Umleitung | HTTPS, zwei feste Hosts, Weiterleitungen aus, Dateiname nur aus der eingebauten Tabelle | `MapDownloaderTest.refusesOtherHosts` |
| D3 | Standort wird verraten | Der Lader nimmt nur einen Wert aus `MapPart`, keine Koordinate | `NetworkBoundaryTest.mapDownloaderTakesOnlyTheMapPart` |
| D4 | Kaputte oder riesige Datei | Obergrenze je Teil, Länge und ZIP prüfen, danach die Prüfungen des Imports (K1–K6). Eine Prüfsumme haben wir auf der Seite nicht gefunden | `MapDownloaderTest.stopsAtTheLimit` |
| D5 | Speicher läuft voll | Prüfung vor dem Start und vor dem Entpacken; halbe Dateien werden aufgeräumt | `AreaDownloadsTest.noSpaceStartsNothing` |
| D6 | Vermischte Stände beim Fortsetzen | `If-Range` mit `ETag`; hat sich die Datei geändert, beginnt das Laden neu | `MapDownloaderTest.changedFileStartsOver` |

Dazu mit BACKUP-SEND eine Zeile im Abschnitt „Sicherung“:

| Nr. | Gefahr | Abwehr | Test |
|---|---|---|---|
| S11 | Die Sicherung mit allen Touren, Punkten und Fotos geht an die falsche App oder Person | nur auf Tipp, davor der Satz zum Inhalt; Android fragt nach dem Ziel; nur lesende Freigabe für diese eine Datei; TrailScout selbst schickt nichts | `BackupSendTest` |

`NetworkBoundaryTest.onlyKnownFilesUseTheNetwork` bekommt genau eine Datei mehr: `map/MapDownloader.kt`. Blatt, Schlange und Hinweis enthalten keine Netz-Klassen.

### A.8 Wirkungsnachweis

| Test | Was er für den Nutzer prüft | Läuft |
|---|---|---|
| `AreaDataTest` (ohne Android) | richtige Gebiete, Teile und Summen: Ausschnitt in einem Gebiet, über vier Gebiete, 1,0 Grad, Ausland; „kaputt“ je Datenart nach A.3, auch das Verschwinden des Vermerks | lokal mit `kt_test.py` |
| `AreaMapRuleTest` (ohne Android) | jede Zeile M1 bis M9 und jeder echte Fall aus A.5; „Alt“ je Fall und was „Neu laden“ holt; „alles da“ nur, wenn alle drei Zeilen da sind, sonst der Satz des Falls; dazu: Bei M1 und M2 kommt weder Hinweis noch Karte in „Alles laden“ | lokal, mit kleinen Testdateien und der Karte Rheinland-Pfalz |
| `AreaDownloadsTest` (ohne Android) | Reihenfolge, nie zwei Teile zugleich, auch nicht mit dem Planer; Plan neu gelesen: nur Fehlendes wird geladen; Abbruch behält Fertiges, fremder Download läuft weiter, zu wenig Platz; WLAN weg: hält an, lädt nicht mobil, geht im WLAN allein weiter; je Fehler aus A.4 die richtige Art | lokal |
| `AreaOfferTest` (ohne Android) | jede der sechs Bedingungen einzeln; zweites Mal im selben Feld kommt nichts | lokal |
| `AreaSheetUiTest` | Tipp auf „Laden“ startet genau diesen Teil; alle Stände lesbar bei 200 % und quer | Textumbruch nur in der CI |
| `MapDownloaderTest` | Abbruch, Fortsetzen, Grenze, falscher Host, 404, 503 und Umleitung gegen einen Server im Test | lokal |
| `MapDownloadJobTest` (MAP-DOWNLOAD) | „Alles laden“ plant den Job vor dem ersten Byte; geht der Bildschirm aus, während die Offline-Routen laden, kommt die Karte trotzdem an, ohne dass etwas neu geplant wird; ein zweiter Tipp macht keinen zweiten Job | lokal (Robolectric), am Gerät im Handtest |

## B Anleitungen mit Bild

Skizzen: `anleitung-hoch.png`, `anleitung-200.png`. Musterzeichnung: `ill_guide_germany_parts.xml`, als Bild `muster-deutschland.png`.

### B.1 Grundform

- Eine Seite, Schritte untereinander. Je Schritt eine Karte: oben das Bild (4 : 3, höchstens 240 dp hoch; Bilder fremder Seiten hochkant und bis 440 dp, sonst sind ihre vielen Zeilen nicht zu erkennen), darunter Nummer und ein kurzer Satz. Quer steht das Bild links, der Satz rechts.
- Kein Blättern. Grund: „Vorlesen“ liest weiter die ganze Seite, TalkBack geht einfach von oben nach unten, und niemand übersieht Schritt 4.
- Unter den Schritten „Klappt nicht?“ mit höchstens drei Sätzen, ohne Bild.
- Bei 200 % Schrift bleibt das Bild so breit wie die Karte; der Satz bricht um, nichts wird gekürzt.
- Gibt es zum Schritt einen Ort in der App, trägt die Karte einen Knopf („Einstellungen öffnen“). Höchstens einer je Seite, beim ersten passenden Schritt.

### B.2 Feste Grenzen

| Grenze | Wert |
|---|---|
| Schritte je Seite | höchstens 6 |
| Wörter je Schritt, Knopfnamen eingesetzt | höchstens 16 |
| Wörter aller Schritte einer Seite | höchstens 80 |
| „Klappt nicht?“ | höchstens 3 Sätze zu je 16 Wörtern |
| Bilder | jeder Schritt genau eines, jedes mit eigenem Bildtext, höchstens 20 Wörter |

Ein Wort ist, was zwischen Leerzeichen steht und mindestens einen Buchstaben oder eine Ziffer hat. Der Wächter `GuideLimitsTest` steht neben `HelpTopicTest`, liest dieselben Texte und nennt bei Rot Seite, Schritt und Wortzahl. Die alte Grenze von 160 Zeichen entfällt damit.

**Übergang.** Heute sind viele Sätze länger. Damit der Wächter nicht bis GUIDE-TEXT rot ist, enthält er eine Liste der noch nicht umgestellten Seiten; für sie gilt solange die alte Grenze. Die Liste darf nur kürzer werden: Hält eine Seite darauf die neuen Grenzen schon ein, wird der Test rot, bis sie gestrichen ist. GUIDE-TEXT leert die Liste und entfernt sie.

### B.3 Drei Arten von Bildern

| Art | Wofür | Warum |
|---|---|---|
| **Baustein** (B) | „Tippe auf …“ | Der echte Knopf der App, verkleinert, mit Finger-Marke. Er sieht immer aus wie das Original, auch nach einer Änderung |
| **Zeichnung** (Z) | Browser, Ordner, Handy in der Tasche, Deutschland | Dafür gibt es keinen Baustein in der App |
| **Bewegung** (W) | Schieben, zwei Finger, langes Tippen | Eine Geste versteht man nur in Bewegung |

**Verkleinerte Bausteine taugen, aber nur einzeln.** Geprüft am Code: `MapBar`, `BarRow`, `FollowButton`, `ZoomButtons` und `ToolboxContent` nehmen ihren Zustand als Parameter und brauchen keine Activity. Ganze Bildschirme taugen nicht: Verkleinert ist ihre Schrift nicht mehr zu lesen, und sie hängen an Controllern. Regeln:

- `GuideSample` zeichnet den Baustein mit fester Schriftgröße (100 %) und 0,8-facher Dichte, Tippen ist abgeschaltet.
- Seine eigene Beschreibung für Vorleser ist weg (`clearAndSetSemantics`), stattdessen gilt der Bildtext. Sonst hört man Knöpfe, die nicht gehen.
- Marke: Ring in `ts_warning`, 3 dp, mit gezeichnetem Finger. Der Satz nennt den Knopf immer mit Namen, die Marke ist nie die einzige Angabe.
- Beim Menü gilt `ToolboxContent`; `ToolboxSheet` öffnet ein eigenes Fenster und geht nicht als Bild.

**Zeichnungen** sind Vektor-Dateien `ill_guide_*.xml`, 320 × 240, nur `@color/ts_*`, ohne Text im Bild. Text legt die App darüber, damit er mitwächst und übersetzbar bleibt. Flache Formen, Ecken 8 bis 22, Linien 2 bis 3, eine Akzentfläche je Bild. Muster ist `ill_guide_germany_parts.xml`: eigener grober Umriss, drei getrennte Streifen, dazu die Beschriftungen „Nord“, „Mitte“, „Süd“. Die Grenzen im Bild sind die aus A.5 (51,2 und 49,6 Grad Nord): Wer nach dem Bild wählt, bekommt denselben Teil, den die App vorschlägt.

**Bewegung** läuft zweimal, je höchstens 2 Sekunden, und bleibt dann als Standbild mit Pfeil stehen; „Noch einmal“ startet sie wieder. Hat das System Animationen abgeschaltet (`ANIMATOR_DURATION_SCALE` = 0), steht nur das Standbild da, ohne den Knopf. Das Standbild mit Pfeil erklärt die Geste schon allein.

**Fremde Seiten** werden gezeichnet, wie sie am Handy wirklich aussehen, nicht vereinfacht: so viele Zeilen und Knöpfe wie dort, der falsche Knopf daneben, der Hinweis zu Cookies unten. Namen anderer Apps stehen nicht im Bild, ihre Knöpfe sind blaue Balken. Vorlage sind Fotos in 412 dp Breite vom 22.12.2026. Skizzen: `seite-liste-hoch.png`, `seite-liste-200.png`, `seite-knopf-hoch.png`. Was darauf zu sehen ist:

| Seite | Am Handy | Richtig | Falsch daneben |
|---|---|---|---|
| `downloads/deutschland` | über der Liste ein breiter Knopf „Rendertheme installieren“; darunter 19 Zeilen nach dem Alphabet, davor je ein graues Plus | das Plus vor dem Gebiet; Germany-Mid ist die fünfte Zeile | „Rendertheme installieren“ |
| dieselbe, Zeile offen | elf gleich blaue Knöpfe untereinander, Beschriftung teils englisch | „Karte/Map“, der zweite von oben | „Coverage“ darüber, „Pois_Normal“ darunter, weiter unten die Knöpfe für andere Apps |
| `downloads/europa` | gleich gebaut, 63 Zeilen | wie oben, das Land heißt dort englisch („Austria“) | wie oben |
| `kartenlegende/elevation-hike-theme` | sechs blaue Knöpfe für andere Apps, der Download steckt in der zugeklappten Zeile „Manueller Download (fortgeschritten)“ | „Download Elevate.zip“ | die sechs Knöpfe und „Download Elevate_Locus.zip“ |

Die letzte Seite ist für Leser ohne Vorwissen nicht zumutbar. Darum kommt sie in keiner Anleitung vor: „Kartenstil holen“ lädt die Datei direkt (A.5).

**Ortswechsel.** Jeder Schritt sagt, wo er spielt. Regeln für alle Seiten: Der erste Schritt an einem neuen Ort nennt den ganzen Weg ab „Menü“. Führt ein Schritt aus der App hinaus, sagt der nächste, wie man zurückkommt. „Dort“ ohne Ort gibt es nicht. „Klappt nicht?“ nennt den Weg oder die Hilfe-Seite, auf der er steht. `GuideLimitsTest` prüft davon, was sich prüfen lässt: Nennt ein Schritt einen Knopf einer Seite der Einstellungen, steht im selben oder einem früheren Schritt der Weg dorthin.

### B.4 Texte aller Seiten

Knopfnamen kommen wie heute aus den Texten der Knöpfe. Neu benannt wird dafür nur einer: „Karten holen (openandromaps.org)“ heißt „Karte im Browser holen“, die Adresse steht klein darunter. „→“ steht für den Weg durchs Menü und wird als „dann“ vorgelesen. Spalte „Bild“: Art und Inhalt; daraus entsteht der Bildtext. `[Name]` ist der Vorname, der heute schon in den Hilfetexten steht. „NEU“ sind Seiten, die es noch nicht gibt. Die Dateinamen bekommen in der App einen geschützten Bindestrich (U+2011), sonst brechen sie am Zeilenende auseinander; Zahl und Einheit stehen wie überall mit geschütztem Leerzeichen.

Die Übersicht bekommt vier Zwischenüberschriften: „Anfangen“, „Unterwegs“, „Finden und Sammeln“, „Wenn etwas fehlt“. Grund: 19 Seiten in einer Liste sind zu viele.

<!-- guides:start -->
#### Erste Schritte (FIRST_STEPS)
| Nr. | Satz | Bild |
|---|---|---|
| 1 | Erlaube den Standort, wenn die App fragt. | Z: Handy mit Frage und Knopf |
| 2 | Hole dir eine Karte: „Menü“ → „Karte“ → „Daten für diese Gegend“ → „Alles laden“. | B: Menüzeile „Daten für diese Gegend“ |
| 3 | Tippe auf die Pfeilspitze unten rechts. Die Karte springt zu dir. | B: Folgen-Knopf |
| 4 | Alles Weitere findest du im „Menü“. | B: Leiste, Marke auf „Menü“ |
| 5 | Du gehst los? Tippe auf „Aufzeichnen“. | B: Leiste, Marke auf „Aufzeichnen“ |
| 6 | Du kommst nicht weiter? Tippe oben auf das Fragezeichen. Auf der Karte: „Menü“ → „Hilfe“. | B: Kopfzeile, Marke auf „?“ |

Klappt nicht? Kein Standort: Geh ins Freie und warte eine Minute. · Keine Karte zu sehen: Tippe auf die Pfeilspitze unten rechts.

#### Die Karte bedienen (MAP)
| Nr. | Satz | Bild |
|---|---|---|
| 1 | Verschieben: Zieh mit einem Finger. | W: Finger schiebt die Karte |
| 2 | Größer: Zieh zwei Finger auseinander. Kleiner: Zieh sie zusammen. Plus und Minus gehen auch. | W: zwei Finger gehen auseinander, dann zusammen |
| 3 | Zurück zu dir: Tippe auf die Pfeilspitze unten rechts. | B: Folgen-Knopf |
| 4 | Drehen: Tippe oben links auf die Kompassnadel und wähle, was oben sein soll. | B: Kompassnadel |
| 5 | Der Balken zeigt, wie lang eine Strecke ist. | B: Maßstab |

Klappt nicht? Die Karte dreht sich: Wähle unter „Kartendrehung“ den Punkt „Norden oben“. · Sie geht nicht mit: Tippe auf die hohle Pfeilspitze unten rechts.

#### Zeichen auf der Karte (MAP_SIGNS, NEU, bisher Absatz in „Die Karte bedienen“)
| Nr. | Satz | Bild |
|---|---|---|
| 1 | Großes N: „Norden oben“. Die Karte liegt wie eine Karte aus Papier. | B: Nadel „Norden oben“ |
| 2 | Spitze mit zwei Punkten: „Gehrichtung oben“. Die Karte dreht sich, wie du gehst. | B: Nadel „Gehrichtung oben“ |
| 3 | Punkt mit Fächer: „Blickrichtung oben“. Die Karte dreht sich, wie du das Handy hältst. | B: Nadel „Blickrichtung oben“ |
| 4 | Nadel in Rot und Grau: Von Hand gedreht. | B: Nadel „von Hand“ |
| 5 | Pfeilspitze unten rechts. Hohl: Karte steht. Gefüllt: Karte folgt dir. | B: beide Pfeilspitzen |
| 6 | Gestrichelt: Das Handy sucht dich noch. | B: gestrichelte Pfeilspitze |

Klappt nicht? Nadel nur als Umriss: Die Karte folgt dir gerade nicht. Tippe auf die Pfeilspitze unten rechts.

#### Was bedeutet das auf der Karte? (LEGEND)
| Nr. | Satz | Bild |
|---|---|---|
| 1 | Bunte Streifen an Wegen sind markierte Wanderwege. | Z: Weg mit gelbem und rotem Streifen |
| 2 | Braune Linien zeigen die Höhe. Liegen sie eng, ist es steil. | Z: enge und weite Höhenlinien |
| 3 | Breite Linien sind Straßen, schmale und gestrichelte sind Wege. | Z: Straße und Pfad |
| 4 | Blau ist Wasser, grün ist Wald. | Z: Bach, See und Wald |
| 5 | Helle und dunkle Hänge: „Menü“ → „Karte“ → „Berge schattieren“. | B: Menüzeile „Berge schattieren“ |
| 6 | Radwege: „Menü“ → „Karte“ → „Wandern oder Rad“. | B: Menüzeile „Wandern oder Rad“ |

Klappt nicht? Keine Wanderwege: Geh mit Plus näher heran. · Keine hellen Hänge: Lade die Höhendaten unter „Menü“ → „Karte“ → „Daten für diese Gegend“. · Andere Farben: Jede Karte sieht etwas anders aus. Das ist kein Fehler.

#### Karte für ein anderes Land (MAPS, bisher „Karten holen und löschen“)
| Nr. | Satz | Bild |
|---|---|---|
| 1 | Geh ins WLAN. Öffne „Menü“ → „Hilfe“ → „Einstellungen“ → „Karten und Daten“. | B: Zeile „Karten und Daten“ |
| 2 | Tippe auf „Karte im Browser holen“ und wähle das Land. Dein Browser geht auf. | B: Knopf und Frage „Wo willst du wandern?“ |
| 3 | Suche dein Gebiet. Länder stehen dort auf Englisch, Österreich heißt „Austria“. Tippe auf das Plus davor. | Z: ganze Liste, Marke auf einem Plus in der Mitte |
| 4 | Tippe auf „Karte/Map“, sonst auf keinen Knopf. Warte, bis alles geladen ist. | Z: offene Zeile mit allen Knöpfen, Marke auf dem zweiten |
| 5 | Öffne TrailScout vom Startbildschirm. Geh wie in Schritt 1 zu „Karten und Daten“. | Z: Startbildschirm, Marke auf dem Zeichen der App |
| 6 | Tippe auf „Karte hinzufügen“. Die neue Datei liegt unter „Downloads“. | B: Knopf „Karte hinzufügen“ |

Klappt nicht? Unten steht etwas über Cookies: Tippe auf „OK“. · Zu wenig Platz: Du brauchst bis zu 7 Gigabyte. Lösche die geladene Datei, wenn TrailScout fragt. · Wanderwege fehlen: Tippe unter „Karten und Daten“ auf „Kartenstil holen“.

#### Karte wechseln und löschen (MAPS_MANAGE, NEU, bisher Teil von „Karten holen und löschen“)
| Nr. | Satz | Bild |
|---|---|---|
| 1 | Andere Karte: „Menü“ → „Karte“ → „Karte wählen“. Tippe auf die Karte. | B: Menüzeile „Karte wählen“ |
| 2 | Karte löschen: Öffne „Menü“ → „Hilfe“ → „Einstellungen“ → „Karten und Daten“. | B: Zeile „Karten und Daten“ |
| 3 | Auf dieser Seite stehen deine Karten. Tippe neben der Karte auf „Löschen“. | B: Kartenzeile, Marke auf „Löschen“ |
| 4 | Die App fragt noch einmal nach. Bestätige mit „Löschen“. | B: Rückfrage, Marke auf „Löschen“ |

Klappt nicht? Aus Versehen gelöscht: Lade die Karte neu unter „Menü“ → „Karte“ → „Daten für diese Gegend“.

#### Daten für diese Gegend (AREA, NEU, ersetzt „Karten holen“ für Deutschland)
| Nr. | Satz | Bild |
|---|---|---|
| 1 | Geh ins WLAN. Eine Karte braucht beim Laden bis zu 5 Gigabyte Platz. | Z: Handy mit WLAN-Zeichen |
| 2 | Schieb die Karte dorthin, wo du wandern willst. Noch keine Karte da? Weiter mit 3. | W: Finger schiebt die Karte |
| 3 | Tippe auf „Menü“ → „Karte“ → „Daten für diese Gegend“. | B: Menüzeile |
| 4 | Tippe auf „Alles laden“. Lass das Handy liegen, bis alles da ist. | B: Blatt mit drei Zeilen, Marke auf dem Knopf |
| 5 | Drei Haken: Alles geht ohne Internet. Weniger Haken? Lies den Satz unter den drei Zeilen. | B: drei Zeilen mit Haken |

Klappt nicht? Kein Knopf zu sehen: Tippe auf „Näher heran“. · Zu wenig Platz: Lösche eine alte Karte. Das zeigt „Karte wechseln und löschen“. · Abgebrochen: Tippe noch einmal auf „Alles laden“. Was fertig ist, bleibt.

#### Eine Tour aufzeichnen (RECORDING)
| Nr. | Satz | Bild |
|---|---|---|
| 1 | Tippe auf „Aufzeichnen“, dann auf „Wandern“ oder „Rad“. | B: Leiste, Marke auf „Aufzeichnen“ |
| 2 | Steck das Handy ein. Es zeichnet weiter auf. | Z: Handy in der Jackentasche |
| 3 | Rast? Tippe auf „Pause“, danach auf „Fortsetzen“. | B: Knopf „Pause“ |
| 4 | Fertig? Tippe auf „Stopp“ und bestätige. Die Tour ist sofort gespeichert. | B: Knopf „Stopp“ |
| 5 | Du findest sie unter „Menü“ → „Touren“ → „Bibliothek“. | B: Menüzeile „Bibliothek“ |
| 6 | Große Zahlen für Tempo und Strecke: „Menü“ → „Unterwegs“ → „Große Anzeige“. | B: Menüzeile „Große Anzeige“ |

Klappt nicht? Kein Weg zu sehen: Warte im Freien, bis dein Standort da ist. · Die Aufzeichnung steht: Öffne TrailScout und tippe unten auf „Fortsetzen“. · Speicher voll: Lösche eine alte Karte. Das zeigt „Karte wechseln und löschen“.

#### Eine Route planen (PLANNING)
| Nr. | Satz | Bild |
|---|---|---|
| 1 | Tippe auf „Menü“ → „Planen“ → „Route planen“. | B: Menüzeile „Route planen“ |
| 2 | Tippe auf den Start. Du startest hier? Tippe auf „Ab hier“. | W: Finger tippt, Startpunkt erscheint |
| 3 | Tippe auf das Ziel. Die App zeichnet den Weg. | W: Finger tippt, Linie wächst |
| 4 | Lieber woanders entlang? Tippe dort auf die Karte. | W: Linie biegt sich zum Finger |
| 5 | Vertippt? Tippe auf „Rückgängig“. | B: Knopf „Rückgängig“ |
| 6 | Behalten? Tippe auf „Speichern“. | B: Knopf „Speichern“ |

Klappt nicht? Es fehlen Daten: Tippe auf „Laden“, am besten im WLAN. · Keine Route: Setze Start und Ziel näher an einen Weg. · Gestrichelte Linie: Dort kennt die App keinen Weg.

#### Sich führen lassen (GUIDANCE)
| Nr. | Satz | Bild |
|---|---|---|
| 1 | Route geplant? Tippe unter der Karte auf „Starten“. | B: Leiste des Planers, Marke auf „Starten“ |
| 2 | Die App sagt dir, wo du abbiegen musst. | Z: Handy mit Sprechblase und Pfeil |
| 3 | Gespeicherte Tour: „Menü“ → „Touren“ → „Bibliothek“. Tippe auf die Tour, dann auf „Vom Anfang“. | B: Seite der Tour, Marke auf „Vom Anfang“ |
| 4 | Falsch abgebogen? Die App warnt dich und zeigt den Weg zurück. | Z: Weg, Abzweig, Pfeil zurück |
| 5 | Umkehren: „Menü“ → „Unterwegs“ → „Zurück zum Start“. | B: Menüzeile „Zurück zum Start“ |
| 6 | Schluss? Tippe auf „Navigation beenden“. | B: Knopf „Navigation beenden“ |

Klappt nicht? Du hörst nichts: Schalte die Ansagen ein unter „Menü“ → „Hilfe“ → „Einstellungen“ → „Navigation“. · „Ohne Abbiege-Ansagen“: Folge der Linie auf der Karte. · Kein Standort: Geh ins Freie.

#### Orte finden (FIND)
| Nr. | Satz | Bild |
|---|---|---|
| 1 | Tippe auf „Menü“ → „Finden“ → „Ort suchen“. | B: Menüzeile „Ort suchen“ |
| 2 | Schreibe den Namen und tippe auf „Suchen“. | B: Suchfeld mit „Suchen“ |
| 3 | Tippe auf einen Treffer, dann auf „Auf der Karte zeigen“. | B: Trefferzeile mit Knopf |
| 4 | Hinwandern? Tippe auf „Route hierher“. | B: Knopf „Route hierher“ |
| 5 | Einkehr, Wasser, Schutzhütten: „Menü“ → „Finden“ → „In der Nähe“. | B: Menüzeile „In der Nähe“ |

Klappt nicht? Nichts gefunden: Prüfe, wie du es geschrieben hast. · Nicht in deiner Karte: Tippe auf „Im Internet suchen“. · „In der Nähe“ ist leer: Dort fehlt die Karte.

#### Punkt setzen und wiederfinden (POINTS, bisher „Punkte und Parkplatz“)
| Nr. | Satz | Bild |
|---|---|---|
| 1 | Halte den Finger auf die Stelle, bis eine Nadel erscheint. | W: Finger bleibt liegen, Nadel erscheint |
| 2 | Nicht genau? Schieb die Karte unter der Nadel zurecht. | W: Karte gleitet unter der Nadel |
| 3 | Tippe auf „Liegt richtig“. | B: Leiste, Marke auf „Liegt richtig“ |
| 4 | Gib einen Namen ein und tippe auf „Speichern“. | B: Namensfeld und Knopf |
| 5 | Wiederfinden: „Menü“ → „Unterwegs“ → „Meine Punkte“. | B: Menüzeile „Meine Punkte“ |
| 6 | Tippe auf den Punkt. Die Karte springt hin. | B: Punktzeile |

Klappt nicht? Du stehst dort: Tippe auf „Punkt hier“. Bei grobem Standort fragt die App nach. · Der Punkt fehlt: Tippe ihn unter „Meine Punkte“ an, dann auf „Einblenden“. · Falsche Stelle: Tippe auf den Punkt, dann auf „Verschieben“.

#### Das Auto wiederfinden (PARKING, NEU, bisher in „Punkte und Parkplatz“)
| Nr. | Satz | Bild |
|---|---|---|
| 1 | Am Auto: Tippe auf „Menü“ → „Unterwegs“ → „Parkplatz“. | B: Menüzeile „Parkplatz“ |
| 2 | Tippe auf „Hier parke ich“. | B: Knopf „Hier parke ich“ |
| 3 | Zurück: Öffne wieder „Parkplatz“ und tippe auf „Zum Auto“. | B: Knopf „Zum Auto“ |

Klappt nicht? Tiefgarage: Speichere draußen an der Einfahrt. · Kein Standort: Warte kurz im Freien.

#### Meine Touren und Dateien (TOURS)
| Nr. | Satz | Bild |
|---|---|---|
| 1 | Tippe auf „Menü“ → „Touren“ → „Bibliothek“. | B: Menüzeile „Bibliothek“ |
| 2 | Tippe auf eine Tour, dann auf „Auf der Karte zeigen“. | B: Tourzeile |
| 3 | Verschicken: Öffne die Tour in der „Bibliothek“. Tippe oben auf die drei Punkte, dann auf „Teilen“. | B: Kopfzeile, Marke auf den drei Punkten |
| 4 | Datei bekommen? Tippe in der Nachricht darauf und wähle TrailScout. | Z: Nachricht mit Datei |
| 5 | Löschen: Öffne die Tour in der „Bibliothek“. Tippe oben auf die drei Punkte, dann auf „Löschen“. | B: Menü mit „Löschen“ |

Klappt nicht? Eine Tour fehlt in der Liste: Tippe auf „Alle zeigen“. · Sie fehlt auf der Karte: Schalte in der „Bibliothek“ bei ihrem Ordner „Auf der Karte“ ein. · Aus Versehen gelöscht: Tippe gleich auf „Rückgängig“.

#### Eine Sicherung anlegen (BACKUP, bisher „Sicherung und neues Handy“)
| Nr. | Satz | Bild |
|---|---|---|
| 1 | Tippe auf „Menü“ → „Hilfe“ → „Einstellungen“ → „Sicherung“. | B: Zeile „Sicherung“ |
| 2 | Tippe auf „Sicherung anlegen“ und wähle einen Ordner. | B: Knopf „Sicherung anlegen“ |
| 3 | Tippe darunter auf „Sicherung verschicken“ und schicke sie an [Name]. | B: Knopf „Sicherung verschicken“ |
| 4 | So bleibt sie erhalten, auch wenn dein Handy verloren geht. | Z: Datei wandert vom Handy zu einem zweiten Gerät |

Klappt nicht? Der Ordner geht nicht: Wähle einen anderen. · Die Datei ist zu groß zum Verschicken: Frag [Name].

#### Umziehen auf ein neues Handy (NEW_PHONE, NEU, bisher Teil von „Sicherung und neues Handy“)
| Nr. | Satz | Bild |
|---|---|---|
| 1 | Lass dir deine Sicherung von [Name] auf das neue Handy schicken. | Z: Nachricht kommt auf dem neuen Handy an |
| 2 | Öffne die Nachricht und lade die Datei herunter. | Z: Nachricht mit Datei, Marke auf dem Pfeil nach unten |
| 3 | Öffne TrailScout auf dem neuen Handy: „Menü“ → „Hilfe“ → „Einstellungen“ → „Sicherung“. | B: Zeile „Sicherung“ |
| 4 | Tippe auf „Sicherung auswählen“. Die Datei liegt unter „Downloads“. | B: Knopf „Sicherung auswählen“ |
| 5 | Tippe auf „Einspielen“. Was schon da ist, bleibt. | B: Knopf „Einspielen“ |
| 6 | Hole die Karte neu: „Menü“ → „Karte“ → „Daten für diese Gegend“. | B: Menüzeile „Daten für diese Gegend“ |

Klappt nicht? Datei abgelehnt: Ihr Name muss mit „TrailScout-Sicherung“ beginnen. Lass sie dir noch einmal schicken.

#### Wetter und Internet (INTERNET)
| Nr. | Satz | Bild |
|---|---|---|
| 1 | Karte, Standort, Planen und Navigation gehen ohne Internet. | Z: Handy im Wald, Funkzeichen durchgestrichen |
| 2 | Wetter: „Menü“ → „Planen“ → „Wetter“, dann „Wetter holen“. | B: Knopf „Wetter holen“ |
| 3 | Der Wetterdienst (api.brightsky.dev) erfährt nur die grobe Gegend, 11 mal 7 Kilometer. | Z: großes Feld statt Punkt |
| 4 | Suchst du im Internet, erfährt der Suchdienst (photon.komoot.io) nur dein Suchwort. | Z: Wort auf dem Weg zur Wolke |
| 5 | Deinen Standort verschickst nur du: „Menü“ → „Hilfe“ → „Standort teilen“. | B: Menüzeile „Standort teilen“ |

Klappt nicht? Kein Wetter: Prüfe, ob das Internet an ist. · Altes Wetter: Schau auf die Uhrzeit bei „Stand“. · Keine Warnung bekommen: Die App meldet sich nicht von allein.

#### Beim Laden: Wer erfährt was? (PRIVACY, NEU, bisher Absatz in „Wetter und Internet“)
| Nr. | Satz | Bild |
|---|---|---|
| 1 | Karten: ftp.gwdg.de und openandromaps.org erfahren, welchen Teil du lädst. | Z: Karte wandert aus der Wolke ins Handy |
| 2 | Offline-Routen: brouter.de erfährt, welches große Gebiet du lädst. | Z: großes Feld auf dem Weg zur Wolke |
| 3 | Höhendaten: Amazon erfährt das Gebiet, rund 110 mal 70 Kilometer. | Z: kleineres Feld auf dem Weg zur Wolke |
| 4 | Jeder Server sieht deine IP-Adresse, die Nummer deines Internet-Anschlusses. | Z: Brief mit Absender |

Klappt nicht? Unterwegs kein Internet: Lade alles vorher zu Hause im WLAN.

#### Wenn etwas nicht klappt (TROUBLE)
| Nr. | Satz | Bild |
|---|---|---|
| 1 | Kein Standort: Geh ins Freie und warte zwei Minuten. | Z: Handy unter freiem Himmel |
| 2 | Keine Stimme: „Menü“ → „Hilfe“ → „Einstellungen“ → „Navigation“. Tippe auf „Test-Ansage abspielen“. | B: Knopf „Test-Ansage abspielen“ |
| 3 | Kompass ungenau: Bewege das Handy in Form einer 8. | W: Handy fährt eine Acht |
| 4 | Akku schnell leer: Mach den Bildschirm aus. | Z: Akku und dunkler Bildschirm |
| 5 | Karte leer: Tippe auf die Pfeilspitze unten rechts. | B: Folgen-Knopf |
| 6 | Standort verboten: Tippe auf der Karte auf „Einstellungen öffnen“, dann auf „Berechtigungen“ → „Standort“. Erlaube ihn. | Z: Android-Seite der App, Marke auf „Berechtigungen“ |

Klappt nicht? Die App reagiert nicht: Schließe sie und öffne sie neu. · Es geht immer noch nicht: Ruf [Name] an. · Aus Versehen gelöscht: Tippe gleich auf „Rückgängig“.
<!-- guides:end -->

**Ein Knopf, der Schritte spart.** „Sicherung verschicken“ (freigegeben, BACKUP-SEND) steht nach dem Anlegen unter der Sicherung und öffnet auf Tipp das Teilen-Menü von Android mit genau dieser Datei. Über dem Knopf steht: „In der Datei stecken deine Touren, Punkte und Fotos.“ Die App selbst geht dabei nicht ins Netz. Heute heißt es nur „Kopiere die Datei auf einen Computer oder schicke sie“, ohne einen Weg; über die Dateien-App wären es vier Schritte an einem fremden Ort. Bis GUIDE-TEXT behält der alte Hilfesatz `help_backup_3` seinen Wortlaut und bekommt nur den Hinweis auf diesen Knopf.

**In die Einstellungen von Android** führt der vorhandene Knopf „Einstellungen öffnen“ (`NoticeAction.APP_SETTINGS`). Er steht auf der Karte an der Meldung, dass der Standort nicht erlaubt ist. Die Hilfe-Seite hat diesen Knopf nicht und bekommt auch keinen; der Schritt nennt darum die Karte.

**Solange MAP-DOWNLOAD fehlt**, gilt „Alles laden“ auf der Seite AREA nur für Offline-Routen und Höhendaten. GUIDE-TEXT kommt darum erst nach MAP-DOWNLOAD. MAP-DOWNLOAD ist entschieden (Frage 1). Kommt es trotzdem nicht rechtzeitig, gelten diese Ersatzsätze:

- AREA 4: „Tippe auf „Karte holen“. Dein Browser geht auf. Warte, bis alles geladen ist.“
- AREA 5: „Öffne TrailScout wieder: „Menü“ → „Karte“ → „Daten für diese Gegend“. Tippe auf „Karte hinzufügen“.“
- AREA 6: „Tippe auf „Routen und Höhen laden“. Drei Haken: Alles ist da.“
- MAPS, letzter Satz: „Wanderwege fehlen: Tippe auf „Kartenstil holen“. Nach dem Laden: TrailScout öffnen, „Karte hinzufügen“ antippen.“ Den ganzen Weg nennt der Satz am Knopf (A.5).

**Was dabei wegfällt oder umzieht.** GUIDE-TEXT prüft jede Zeile gegen die alten Texte und führt die Liste in seinem Bericht. Schon bekannt:

- „Im Kreis laufen“ (Planen) bekommt keinen Schritt mehr; das „?“ der Rundtour öffnet weiter „Eine Route planen“. Der Rundtour-Bildschirm erklärt Strecke und Richtung selbst.
- „Beim Laden: Wer erfährt was?“ wird eine eigene Seite mit denselben vier Angaben. GUIDE-TEXT kommt nach MAP-DOWNLOAD und schreibt Satz 1 gleich endgültig. Er stimmt auch ohne MAP-DOWNLOAD, denn der Browser holt die Datei von denselben Servern.
- Koordinaten: Das „?“ dort öffnet „Orte finden“. Die Erklärung, was Koordinaten sind, zieht als Hinweis unter das Eingabefeld.
- Nach der Aufzeichnung (Name ändern, weiter aufzeichnen, verwerfen): steht auf den Knöpfen des Abschlusses selbst.
- `HelpTopicTest.decidedStepsAreExplained` verlangt heute einzelne Wörter („Fadenkreuz“, „Hier setzen“, „Name ändern“, „nur grob“, „Fragezeichen“, „Große Anzeige“ und andere). Die Liste wird mitgezogen: Jedes Wort steht danach auf der neuen Seite, oder der Bericht nennt den Grund.

### B.5 Stufe 2 (nur Liste)

Kürzen und bebildern, nach der Abnahme von Stufe 1: leere Bibliothek · leere Suche · „In der Nähe“ ohne Karte · Karte ohne Daten · Erststart · Rückfragen beim Löschen · Einspielen einer Sicherung · Datei hinzufügen · Meldungen der Offline-Routen · Meldungen beim Kartenimport · Standort-Erklärung · Kompass ungenau.

### B.6 Wirkungsnachweis

| Test | Was er für den Nutzer prüft | Läuft |
|---|---|---|
| `GuideLimitsTest` | Wort- und Schrittgrenzen, je Schritt ein Bild mit Bildtext, Weg vor dem Knopf; die Liste der alten Seiten wird nur kürzer | lokal |
| `HelpTopicTest` (angepasst) | kein „bitte“, Fachwörter erklärt, keine verwaisten Texte | lokal |
| `GuidePageUiTest` | Bild steht über dem Satz, quer daneben; 200 % ohne Abschneiden; Vorlesen enthält alle Schritte; TalkBack nennt Bildtext und Satz, keinen toten Knopf | Textumbruch nur in der CI |
| `GuideMotionTest` | bei abgeschalteten Animationen nur Standbild, sonst höchstens zwei Durchläufe | lokal (Robolectric) |
| `BackupSendTest` | „Sicherung verschicken“ gibt erst nach dem Tipp genau die eben angelegte Datei weiter und erscheint nicht ohne Sicherung; der Satz zum Inhalt steht darüber | lokal (Robolectric) |
| `GuideDrawableTest` | Zeichnungen nutzen nur `@color/ts_*` und enthalten keinen Text | lokal |

## C Einstellung „Anzeigegröße“

Skizzen: `anzeige-hoch.png`, `anzeige-200.png`, `anzeige-stufen.png`.

### C.1 Stufen

| Stufe | Größe | Schrift | Schrift 16 sp wird | Knopf 56 dp wird |
|---|---|---|---|---|
| Sehr groß | 1,10 | 1,05 | 18,5 | 61,6 |
| **Groß (Standard, wie bisher)** | 1,00 | 1,00 | 16,0 | 56,0 |
| Mittel | 0,93 | 0,95 | 14,1 | 52,1 |
| Klein | 0,86 | 0,90 | 12,4 | 48,2 |

„Größe“ gilt für alles, „Schrift“ zusätzlich für Text. Die Wirkung auf Text ist das Produkt, bei normaler Systemschrift genau. Ist die Schrift im System größer gestellt, vergrößert Android ab Version 14 große Texte weniger als kleine; dann ist das Produkt nur ein Richtwert. Vier feste Stufen statt eines Reglers, weil sich jede davon testen lässt und man leicht zurückfindet.

### C.2 Bildschirm

- Ort: Einstellungen, „Anzeige“, erster Abschnitt „Anzeigegröße“ mit der Zeile „Schrift und Knöpfe größer oder kleiner“. Die Übersicht zeigt die gewählte Stufe.
- Vier Zeilen zum Auswählen, darüber eine Vorschau: ein Stück Karte mit Leiste, eine Listenzeile, ein Knopf. Sie wechselt sofort mit der Auswahl, der Rest des Bildschirms noch nicht.
- Erst „So anzeigen“ übernimmt die Stufe. Danach steht auf derselben Seite „Größe geändert.“ mit „Rückgängig“. Grund: Wer sich vertut, findet den Weg zurück am selben Ort.
- Der Name „Anzeigegröße“ bleibt klar getrennt von „Große Anzeige“ (Menü, Unterwegs). Die Seite nennt sie nicht.

### C.3 Umsetzung

- Dichte und Schriftfaktor werden im Kontext der Activity gesetzt (`attachBaseContext` mit `createConfigurationContext`), in `MainActivity` **und** `ImportActivity`; danach `recreate()`. `LocalDensity` allein ist verworfen: Dialoge und Blätter öffnen eigene Fenster, und wir nehmen an, dass sie die Dichte dort neu lesen. SIZE prüft diese Annahme mit einem Test am Menüblatt.
- **Tippflächen:** `TsDimens.minTouch` wird 48 dp geteilt durch die Größe. So bleiben es immer echte 48 dp, auch in „Klein“. In „Klein“ sind das 55,8 dp. Drei Stellen gehören dazu:
  - **Eigene feste Höhen:** `LibraryFilterBar.kt:72` und `:118` (48 dp), `PointPhoto.kt:62` (48 dp) und die antippbare Zeile in `PanelParts.kt:94` (55 dp, in „Klein“ nur 47,3) nehmen mindestens `minTouch`. Ein Wächter verbietet an Tippflächen jede feste Höhe unter 56 dp. 56 dp selbst bleiben mit 48,2 gerade darüber.
  - **Knöpfe von Material** (`TextButton`, `IconButton`, `RadioButton`, `Switch`) richten sich nicht nach `minTouch`, sondern nach der Bibliothek. Das Theme setzt darum `LocalMinimumInteractiveComponentSize` auf `minTouch`.
  - Beides prüft `TouchSizeTest` an den fertigen Bildschirmen, nicht am Quelltext.
- **Karte unverändert:** Alles, was auf der Karte in Pixel umrechnet, nimmt künftig **eine** Dichte aus `applicationContext` (`MapDensity`), statt `activity.resources` zu fragen. Kartenbild, Wege und Punkte bleiben damit in jeder Stufe gleich groß. Die Stellen in 6a28cd4:
  - `MapLibreEngine.kt:56`: `MapView(activity)` nimmt ohne Angabe die Dichte der Activity. SIZE übergibt sie als `pixelRatio` in `MapLibreMapOptions`; sonst wechselt der Maßstab der Karte mit.
  - `MapLibreEngine.kt:122`, `MapsforgeEngine.kt:83` und `:133`, `MapsforgeLayers.kt:32`
  - `MapCamera.kt:78` und `:110` (Ausschnitt und Rand beim Heranfahren)
  - `POINT_ICON_DP` und `PLANNER_HIT_DP` in `MainActivity.kt:199` bis `:205`
- **Systemschrift:** Unser Faktor wird mit dem des Systems multipliziert, nie an seiner Stelle gesetzt. Nach oben ist bei 2,0 Schluss, außer das System verlangt selbst mehr. Grund: Alle Bildschirme sind bis 200 % geprüft. Beispiele: System 200 % und „Klein“ ergibt 1,8; System 200 % und „Sehr groß“ bleibt 2,0 und wächst nur über die Größe.
- Schwellen wie `LARGE_FONT_SCALE` rechnen mit dem fertigen Wert und brauchen keine Änderung.
- Texte mit fester Größe (`fontSize = …`) stehen in `sp` und gehen mit. SIZE sieht sie trotzdem durch, weil `TypographyTest` 16 sp als kleinste Schrift verlangt; diese Regel gilt weiter für die Stufe „Groß“.
- Nicht betroffen: Benachrichtigungen, geteilte Bilder, Sicherung.

### C.4 Wirkungsnachweis

| Test | Was er für den Nutzer prüft | Läuft |
|---|---|---|
| `DisplaySizeTest` | Rechnung je Stufe und Systemschrift 100, 130, 200 %; Grenze 2,0; unbekannter gespeicherter Wert ergibt „Groß“; Textgrößen über `TypedValue.applyDimension`, also mit der Kurve des Systems | lokal (Robolectric) |
| `MapDensityTest` | in „Klein“ und „Sehr groß“ gehen dieselbe Dichte, Symbolgröße und derselbe Rand an beide Kartenarten wie in „Groß“ | lokal |
| `TouchSizeTest` | jede Tippfläche, auch jeder Knopf von Material, auf Karte, Menü, Einstellungen und Punkt-Formular ist in „Klein“ mindestens 48 echte dp | lokal |
| `DisplaySizeUiTest` | „Klein“ bei 100 % und „Sehr groß“ bei 200 %, je hoch und quer: Karte, Menü, Planer, Bibliothek, Hilfe, Dialog; nichts abgeschnitten | nur CI |
| `DisplaySizeKeepsWorkTest` | Wechsel während Aufzeichnung und Navigation: beide laufen weiter, Plan und Ziel sind noch da | lokal |
| Bildvergleich im Container | Die Karte ist in „Klein“ und „Groß“ gleich gezeichnet | bei der Abnahme |

## E Punkte setzen und finden

Skizzen: `punkt-setzen-hoch.png`, `punkt-setzen-200.png`, `punkte-finden-hoch.png`.

**Was die Untersuchung „Punkte fehlen auf der Karte“ ergeben hat (22.12.2026).** Eine Ursache ist nicht belegt: In der lokalen Probe mit dem echten Mapsforge-Motor erschien der neue Punkt im nächsten Bild. Möglich bleiben drei Gründe. Die ersten beiden schließt schon vor diesem Paket die Fehlerbehebung TF-POINTSHOW; der Entwurf baut darauf auf und macht den dritten prüfbar:

| Möglicher Grund | Schon durch TF-POINTSHOW | Dazu im Entwurf |
|---|---|---|
| Der Ordner ist ausgeblendet, und das Formular schlägt ihn trotzdem vor | Vorgeschlagen wird nie ein ausgeblendeter Ordner. Wählt man selbst einen, trägt die Meldung nach dem Speichern den Knopf „Einblenden“ | **Vorhanden durch TF-POINTVIS:** der Satz am Feld „Ordner“ vor dem Speichern und die Meldung, die stehen bleibt. Neu hier: Nach dem Speichern ist der neue Punkt gewählt und darum in jedem Fall zu sehen (E.2) |
| Ein älterer Punkt in derselben Rasterzelle (10 dp) verschluckt den neuen, nur auf OpenAndroMaps | Der neueste Punkt gewinnt sein Feld | Die Zellen entfallen, an ihre Stelle tritt das Sammelzeichen mit Zahl (E.3). Kein Punkt verschwindet mehr ohne Zeichen |
| Etwas, das nur auf dem Handy auftritt | Test am laufenden Datenstrom | `PointsVisibleTest` geht den ganzen Weg vom langen Tippen bis zum Bild, dazu Fotos vor und nach dem Speichern bei der Abnahme |

Belegt war die Lücke beim Finden: Aus der Liste führte kein Weg zum Punkt auf der Karte. **Vorhanden durch TF-POINTVIS:** der Knopf „Auf der Karte zeigen“ im Punkt-Bildschirm, samt der Frage „Einblenden?“. E.2 baut darauf auf und kürzt den Weg auf einen Tipp.

### E.1 Setzen in zwei Schritten

**Ein Verfahren für beide Wege.** Langes Tippen und „Menü → Unterwegs → Punkt auf der Karte“ führen in denselben Zustand (`MapPointController`).

1. **Nadel steht.** Nach langem Tippen gleitet die Karte so, dass die Stelle genau unter der Nadel in der Kartenmitte liegt, dazu ein kurzes Vibrieren. Aus dem Menü steht die Nadel sofort in der Mitte. Folgen geht aus.
2. **Zurechtrücken.** Der Nutzer schiebt die Karte, nicht die Nadel. Grund: Beim Ziehen eines Punkts verdeckt der Finger genau die Stelle, um die es geht; und so bleibt es bei einer Geste, die er schon kennt.
3. **Bestätigen.** Leiste: „Abbrechen“ · „Liegt richtig“ (Hauptknopf). Darüber der Satz „Schieb die Karte, bis die Nadel richtig steht.“
4. **Benennen.** Erst jetzt kommt das vorhandene Formular mit Name (vorbelegt mit Datum und Uhrzeit), Symbol, Ordner, Notiz und Foto. „Speichern“ legt den Punkt an. „Abbrechen“ führt zurück zur Nadel an derselben Stelle.
5. **Gespeichert.** Die Karte zeigt den Punkt in der Mitte, ein Ring hebt ihn 3 Sekunden hervor, die Meldung bietet „Rückgängig“. Ist der Ordner ausgeblendet, heißt der Knopf „Einblenden“ (aus TF-POINTSHOW), und die Meldung bleibt stehen (vorhanden durch TF-POINTVIS). Der Punkt bleibt zu sehen, solange er gewählt ist; das gilt auch für „Punkt hier“.

- Die Nadel ersetzt das Fadenkreuz aus `map-screen.md` §2.8. Ihre Spitze ist die Stelle, dort sitzt ein kleiner Punkt mit hellem Rand. Sie ist in Compose gezeichnet und sieht darum auf beiden Kartenarten gleich aus.
- Steht die Karte unter Zoom 14, kommt dazu: „Geh mit Plus näher heran.“ Gesperrt wird nichts.
- „Hier setzen“ heißt künftig „Liegt richtig“, „Beenden“ heißt „Abbrechen“. Beim Planen bleibt langes Tippen wie heute ohne neuen Punkt.
- TalkBack: Beim Eintritt wird der Satz aus Schritt 3 vorgelesen. Für das Zurechtrücken gibt es vier Aktionen „Nach Norden, Süden, Osten, Westen rücken“, je ein Zehntel der Bildbreite.

**„Punkt hier“ speichert weiter sofort, mit „Rückgängig“.** Kennt das Handy den Standort nur grob, fragt die App wie bisher erst nach. Grund: Der Ort ist bekannt und muss nicht gesucht werden, und unterwegs zählt der eine Tipp. Ein Bestätigen würde den schnellen Weg zum langsamen machen. Für die Korrektur bekommt jeder Punkt auf seiner Karte den Knopf „Verschieben“; er öffnet denselben Zustand mit der Nadel an der alten Stelle, und „Liegt richtig“ speichert nur die neue Stelle. Das hebt den Satz „Verschieben entfällt“ in `map-screen.md` §2.6 auf, die Meldung selbst behält ihre eine Aktion.

### E.2 Finden

| Weg | Tipps |
|---|---|
| Karte → Liste | „Menü“, „Meine Punkte“ (das Menü öffnet immer mit „Unterwegs“): 2 |
| Liste → Karte | Zeile antippen: 1 |
| Punkt auf der Karte → Name, Foto, Führen | Punkt antippen: 1 |
| Punkt auf der Karte → Bearbeiten | Punkt antippen, „Bearbeiten“: 2 |

- **Platz im Menü:** „Meine Punkte“ kommt in „Unterwegs“ direkt nach „Punkt auf der Karte“. Die Gruppe hat schon fünf Einträge, darum zieht „GPS & Kompass“ nach „Finden“ (dann vier). Grund: In „Finden“ wären es für die Punkte drei Tipps, und der Kompass hilft beim Finden einer Richtung. Reihenfolge danach: Parkplatz · Punkt auf der Karte · Meine Punkte · Zurück zum Start · Große Anzeige.
- **Liste „Meine Punkte“:** die Bibliothek, nur Punkte, aus allen Ordnern, neueste zuerst, mit Suchfeld ab zehn Punkten. Zeile: Symbol, Name, darunter Ordner und Entfernung („1,2 km entfernt“, nur mit frischem Standort). Das durchgestrichene Auge und das Wort „Ausgeblendet“ in der Zeile sind durch TF-POINTVIS vorhanden. Umschalten auf „Nächste zuerst“.
- **Zeile antippen** zeigt den Punkt auf der Karte, über den Weg, den „Auf der Karte zeigen“ aus TF-POINTVIS schon hat (Mitte, Zoom mindestens 15, Ring, Punktkarte unten). Heute öffnet die Zeile das Formular; Bearbeiten liegt danach auf der Punktkarte. Ein ausgeblendeter Ordner wird dabei nicht still eingeblendet: Der Punkt ist trotzdem zu sehen, solange er gewählt ist, und die Punktkarte bietet „Einblenden“. Dafür bekommt die Punkt-Ebene beider Kartenarten den gewählten Punkt zusätzlich zur Abfrage `observeMapPoints`, die ausgeblendete Ordner weglässt. Das baut POINT-SEEN.
- **Punktkarte** unten in der Leiste: Name, Entfernung, kleines Foto; „Route hierher“, „Verschieben“, „Bearbeiten“, „Schließen“. Löschen bleibt im Formular.

### E.3 Punkte auf der Karte erkennen

| Merkmal | Heute | Künftig |
|---|---|---|
| Form | runder Kreis, 40 dp, Mitte auf der Stelle | Nadel, 44 breit und 52 hoch, Spitze auf der Stelle |
| Farbe | Dunkelgrün mit weißem Rand | Violett `#7B1FA2` mit weißem Rand 3 dp und dünner dunkler Außenlinie |
| Gewählt | – | 64 hoch, Ring, Name immer sichtbar |
| Name | auf jeder Zoomstufe, 15 dp | ab Zoom 13, 16 dp, weißer Rand; überschneidende Namen entfallen wie heute |
| Dichte Punkte | übereinander, fast deckungsgleiche nur einmal | Sammelzeichen mit Zahl |

- Grund für die Nadel: Kreise gibt es auf der Karte schon viele, die Form unterscheidet sich auch ohne Farbe. Violett ist gewählt, weil Wald grün, Wasser blau und Straßen gelb bis rot sind. POINT-LOOK prüft es an echten Ausschnitten mit Elevate in beiden Ansichten; stört es, gilt `#AD1457`.
- **Sammelzeichen:** Punkte, deren Spitzen auf dem Bildschirm näher als 44 dp liegen, werden zu einem violetten Kreis mit Zahl. Ein Tipp holt die Karte so nah heran, dass sie auseinanderfallen. Liegen sie auch auf der höchsten Stufe beieinander, öffnet der Tipp eine Liste dieser Punkte. Der gewählte Punkt wird nie eingesammelt.
- Die Gruppen rechnet eine Klasse ohne Android (`PointGroups`, je Zoomstufe einmal, wie heute `IconCells`). Beide Kartenarten zeichnen nur ihr Ergebnis; die eingebaute Gruppierung von MapLibre bleibt aus, sonst sähen die Karten verschieden aus.
- Die Trefferfläche folgt der Nadel: 48 × 56 dp, nach oben versetzt (`MapHitTest.iconBox`).

### E.4 Wirkungsnachweis

| Test | Was er für den Nutzer prüft | Läuft |
|---|---|---|
| `PlacePointTest` (POINT-PLACE) | langes Tippen speichert nichts; erst „Liegt richtig“ und „Speichern“ legen genau einen Punkt an der Kartenmitte an; „Abbrechen“ führt zurück; Drehen behält Stelle und Schritt | lokal |
| `PointMoveTest` (POINT-PLACE) | „Verschieben“ ändert nur die Stelle, „Rückgängig“ stellt sie wieder her | lokal |
| `PointGroupsTest` (POINT-LOOK) | 4000 Punkte: Summe der Zahlen stimmt, kein Punkt fehlt, Zeit je Zoomstufe wird gemessen | lokal |
| `PointsVisibleTest` für beide Kartenarten (POINT-SEEN) | neuer Punkt steht nach dem Speichern im nächsten Bild, auch neben einem älteren und bei ausgeblendetem Ordner; Tipp auf die Nadel trifft ihn | Zeichenbefehle lokal, Datenstrom mit Room in der CI, Bild bei der Abnahme |
| `MyPointsUiTest` (POINT-FIND) | zwei Tipps zur Liste, einer zur Karte; 200 % und quer | Textumbruch nur in der CI |

## Fälle

| Fall | Daten für diese Gegend | Anleitungen, Anzeigegröße, Punkte |
|---|---|---|
| **Kein Netz** | Blatt geht auf und zeigt, was da ist. Knöpfe aus, darüber „Kein Internet. Geh ins WLAN, dann kannst du laden.“ Der Hinweis kommt nicht | Alles geht ohne Netz; nur „Karte im Browser holen“ führt aus der App |
| **Abbruch mitten im Laden** | Fertiges bleibt, Halbes wird gelöscht, Zeile zeigt „Fehlt“ und „Laden“. Karte: „Bei 600 MB angehalten“, Knopf „Weiter laden“ | – |
| **Verbindung reißt ab** (WLAN noch da) | wie Abbruch, dazu der Satz „Die Verbindung ist abgerissen.“ Die Schlange hält an und versucht nichts von selbst | – |
| **WLAN bricht weg** | „Wartet auf WLAN“, Knopf „Trotzdem laden“. Nie von selbst mobil weiter, im WLAN geht es allein weiter (A.4) | – |
| **Serverfehler, Datei ist weg** | Satz und nächster Schritt je Fehler aus der Tabelle in A.4; Fertiges bleibt | – |
| **Zu wenig Speicher** | vor dem ersten Byte, mit beiden Zahlen und „Karten ansehen“; „Ohne die Karte laden“, wenn das passt | Punkt speichern: Meldung wie bisher, das Formular bleibt offen |
| **Keine Karte** | Gegend um den Standort, sonst Deutschland-Bild. Offline-Routen und Höhendaten gehen trotzdem | „Punkt auf der Karte“ gesperrt mit „Erst eine Karte hinzufügen.“, „Punkt hier“ geht |
| **Ausschnitt über mehrere Gebiete** | Offline-Routen und Höhendaten: „Laden“ holt nur die fehlenden. Karte: Die Mitte entscheidet, ein Teil genügt immer (A.5) | – |
| **Andere Karte vorhanden** (Bundesland, Ausland, PMTiles, nicht gewählt) | Tabelle M1 bis M9 in A.5; mit passender Karte nie ein Rat zum Laden | – |
| **Halb jenseits der Grenze** | M1, M4 bis M7 in A.5 | – |
| **Zu großer Ausschnitt** | „Näher heran“ statt Lade-Knöpfen | – |
| **Daten kaputt** | erkannt nach der Tabelle in A.3: „Datei ist kaputt“, „Neu laden“. Die alte Datei wird erst ersetzt, wenn die neue geprüft ist | – |
| **Daten veraltet** | Offline-Routen nach 12 Monaten ab dem Laden (Änderungszeit der Datei): Stand und „Neu laden“. Karte nach 18 Monaten ab der Herstellung: Stand, „Neu laden“ nur bei einem der drei Teile (A.5). Nie von selbst, nie als Hinweis auf der Karte. Höhendaten altern nicht | – |
| **Ein Download läuft schon** | fremden Fortschritt zeigen, eigene Teile warten; „Abbrechen“ trifft nur eigene | Der Planer sieht umgekehrt „Lädt schon“ und startet nichts doppelt |
| **Drehen** | Gegend, Fortschritt und offene Rückfrage bleiben | Anleitung behält die Rollstelle; Nadel, Schritt und eingetippter Name bleiben |
| **App wird beendet** | Der Karten-Job lädt alles weiter, auch bei ausgeschaltetem Bildschirm. Beendet Android ihn, startet es ihn neu; halbe Offline-Routen und Höhendaten beginnen von vorn. Hält der Nutzer die App in Android an, lädt nichts weiter: Das Blatt zeigt, was fehlt, bei der Karte „Weiter laden“. Ob Wegwischen den Job beendet, prüft MAP-DOWNLOAD am Gerät | Ein nicht gespeicherter Punkt ist weg |
| **200 % Schrift** | Knöpfe unter dem Text, Blatt rollt, „Alles laden“ bleibt unten stehen | Bild über dem Satz; Leiste beim Punkt setzen zweizeilig |
| **Querformat** | Blatt höchstens 560 dp breit, rollt; „Alles laden“ rechts neben den Zeilen | Bild links, Satz rechts; Leiste an der Seite wie heute |
| **TalkBack** | je Zeile ein Satz: „Offline-Routen, fehlt, etwa 183 Megabyte“; Fortschritt nur alle 25 %; Knopf „Offline-Routen laden“ | Bildtext, dann Satz; Nadel über vier Aktionen zu rücken |

## D Bau-Issues

Jedes Issue hat höchstens fünf Abnahmepunkte. „CI“ heißt: Vor dem Zusammenführen braucht es einen Lauf, weil Textumbruch nur dort echt gemessen wird.

Vor allen Punkte-Issues müssen TF-POINTSHOW und TF-POINTVIS zusammengeführt sein, sie ändern dieselben Dateien. Durch TF-POINTVIS vorhanden und hier nicht noch einmal zu bauen: Satz am Feld „Ordner“, „Ausgeblendet“ in der Liste, „Auf der Karte zeigen“ am Punkt, stehende Meldung.

| Issue | Inhalt und Abnahmepunkte | Eigene Dateien | Nach | CI |
|---|---|---|---|---|
| **SIZE** | 1 vier Stufen mit Vorschau · 2 Systemschrift multipliziert, Grenze 2,0 · 3 Tippflächen ≥ 48 dp in „Klein“, auch bei Knöpfen von Material · 4 Karte bleibt gleich, alle Stellen aus C.3 · 5 Aufzeichnung und Navigation laufen beim Wechsel weiter | `ui/theme/`, `ui/settings/DisplaySizeSection.kt`, `settings/DisplaySize.kt`, `map/MapDensity.kt`, `map/MapCamera.kt`, `map/mapsforge/MapsforgeLayers.kt`, `ui/PanelParts.kt`, `ui/LibraryFilterBar.kt`, `ui/PointPhoto.kt`; `POINT_ICON_DP` und `PLANNER_HIT_DP` in `MainActivity.kt`; Einbau in `ImportActivity` und beide Motoren | – | ja |
| **AREA-LOGIC** | 1 Gebiete, Teil und Größen je Ausschnitt · 2 Stand je Zeile, Karte nach M1 bis M9, „kaputt“ nach A.3, „alt“ und Schlusssatz nach A.5 · 3 Schlange mit Besitzer `AREA`: ein Teil zur Zeit, Plan gespeichert, von außen gestartet (erst die App, später der Karten-Job) · 4 Speicherprüfung · 5 „Wartet auf WLAN“ und die Fehlerarten aus A.4 | Paket `area/` (ohne Android), `DownloadOwner`, `RoutingData`, `elevation/DemTile.kt`, `elevation/files/ElevationData.kt`, Vermerk in `PlannerController.kt` | – | nein |
| **GUIDE-CORE** | 1 Seite mit Bild und Satz, hoch und quer · 2 `GuideSample` mit Marke · 3 Bewegung und Standbild · 4 `GuideLimitsTest` mit Übergangsliste · 5 Vorlesen und TalkBack | `ui/guide/`, `help/HelpContent.kt`, `ui/HelpScreen.kt` | – | ja |
| **POINT-PLACE** | 1 ein Zustand für beide Wege · 2 „Liegt richtig“ vor dem Formular · 3 „Verschieben“ mit `PointMoveTest` · 4 Drehen behält alles · 5 TalkBack-Aktionen | `ui/MapPointWork.kt`, `ui/PointEditScreen.kt`, `ui/MapPin.kt`, `ui/LibraryController.kt` (Speichern, Verschieben) | – | ja |
| **POINT-LOOK** | 1 Nadel und Farbe auf beiden Karten · 2 Namen ab Zoom 13 · 3 Sammelzeichen · 4 Trefferfläche · 5 Mengentest 4000 Punkte | `map/PointGroups.kt`, `map/LabelGrid.kt` (`IconCells` entfällt), `map/MapHitTest.kt`, `map/mapsforge/PointOverlay.kt`, `map/maplibre/PointLayer.kt`, `points/PointSymbolBitmap.kt`, Wert von `POINT_ICON_DP` | SIZE (Symbolgröße) | ja |
| **POINT-SEEN** | 1 gewählter Punkt kommt auf beiden Karten zur Abfrage dazu · 2 Ring für 3 Sekunden · 3 Satz am Feld „Ordner“ und stehende Meldung: vorhanden (TF-POINTVIS), nur weiter grün · 4 der neue Punkt ist nach dem Speichern in jedem Fall zu sehen: ausgeblendeter Ordner, dichter Nachbar, „Punkt hier“ · 5 `PointsVisibleTest` für beide Kartenarten | `points/SelectedPoint.kt`, `map/MapOverlays.kt`, `ui/PointEditScreen.kt`, `ui/QuickPointController.kt`, `map/mapsforge/PointOverlay.kt`, `map/maplibre/PointLayer.kt` | POINT-PLACE, POINT-LOOK | ja |
| **GUIDE-ART** | 1 Zeichnungen aus B.4 · 2 nur `ts_`-Farben, kein Text · 3 Standbild je Bewegung · 4 Bildtexte | `res/drawable/ill_guide_*.xml`, Bildtexte im eigenen Abschnitt von `strings.xml` | GUIDE-CORE | nein |
| **BACKUP-SEND** | 1 „Sicherung verschicken“ nach dem Anlegen, nur auf Tipp, genau diese Datei · 2 davor der Satz, was in der Datei steckt · 3 ohne Sicherung kein Knopf · 4 kein eigener Netzzugriff, Bedrohungsmodell S11 (A.7) · 5 200 % und quer | `ui/BackupSection.kt`, Hinweis in `help_backup_3`, `help/HelpContent.kt`, `docs/threat-model.md` | GUIDE-CORE | ja |
| **AREA-SHEET** | 1 Blatt mit allen Ständen und Fehlern · 2 Menü und Einstellungen · 3 „Alles laden“, Rückfrage, Abbrechen · 4 „Näher heran“ und ohne Karte · 5 200 %, quer, TalkBack | `ui/area/AreaSheet.kt`, `ui/MenuEntries.kt`, `ui/settings/MapsSection.kt`, `NetworkState.kt` (Netz ohne Kosten beobachten), `visibleBox` in `MapEngine.kt` und beiden Motoren | AREA-LOGIC, SIZE (gleiche Motoren) | ja |
| **MAP-BROWSER** | 1 „Karte holen“ öffnet die richtige Datei · 2 Satz mit „Karte hinzufügen“ bleibt bis zur Karte, auch nach Neustart · 3 „Kartenstil holen“ · 4 „Wo willst du wandern?“ · 5 Frage zur liegen gebliebenen ZIP | `map/MapSource.kt`, `map/MapPart.kt`, `ui/settings/MapsSection.kt`, `ui/area/AreaMapRow.kt` | AREA-SHEET | ja |
| **AREA-OFFER** | 1 sechs Bedingungen · 2 niedrigster Vorrang · 3 einmal je Feld · 4 Schalter · 5 kein Netz ohne Tipp | `area/AreaOffer.kt`, `ui/MapMessages.kt`, `ui/settings/AreaOfferSwitch.kt` | AREA-SHEET | ja |
| **POINT-FIND** | 1 „Meine Punkte“ im Menü · 2 Zeile zeigt auf der Karte, über den vorhandenen Weg; „Ausgeblendet“ in der Zeile ist vorhanden (beides TF-POINTVIS) · 3 Punktkarte · 4 „Nächste zuerst“, Suche · 5 „Einblenden“ auf der Punktkarte | `ui/points/`, `ui/library/LibraryRows.kt`, `ui/MenuEntries.kt` | AREA-SHEET (gleiches Menü), POINT-SEEN | ja |
| **MAP-DOWNLOAD** | 1 Karten-Job beim Tipp geplant, trägt die ganze Schlange, auch bei ausgeschaltetem Bildschirm; Fortsetzen, Abbrechen, „Wartet auf WLAN“ · 2 Übernahme und Aufräumen · 3 D1–D6 mit Tests · 4 `NetworkBoundaryTest` und Bedrohungsmodell · 5 Quellen und Lizenzen in „Über TrailScout“ | `map/MapDownloader.kt`, `map/MapDownloadJob.kt`, Start der Schlange in `area/`, `ui/area/AreaMapRow.kt`, `ui/area/AreaSheet.kt`, `AndroidManifest.xml`, `NetworkBoundaryTest`, `docs/threat-model.md`, `docs/maps.md` | MAP-BROWSER | ja |
| **GUIDE-TEXT** | 1 alle 19 Seiten nach B.4 · 2 Grenzen grün, Übergangsliste entfernt · 3 Liste „umgezogen oder entfallen“ · 4 jedes „?“ führt zur richtigen Seite · 5 200 % und quer | Hilfe-Abschnitt in `strings.xml`, `help/HelpTopic.kt`, `help/HelpContent.kt` | GUIDE-ART, BACKUP-SEND, POINT-FIND, MAP-DOWNLOAD (Knopfnamen und Server) | ja |
| **ACCEPT** | 1 Handtests unten auf der fertigen App · 2 Bilder hoch, quer, 200 %, „Klein“ · 3 beide Kartenarten · 4 TalkBack-Durchgang · 5 `map-screen.md` und `ux-spec.md` nachgezogen | nur Dokumente und Bilder | alle | ja |

**Reihenfolge und was parallel geht**

1. Zugleich: SIZE · AREA-LOGIC · GUIDE-CORE · POINT-PLACE. POINT-PLACE braucht für „Verschieben“ noch keine Punktkarte, der Knopf sitzt bis POINT-FIND im Formular.
2. Danach zugleich: POINT-LOOK · AREA-SHEET · GUIDE-ART · BACKUP-SEND. Berührung: AREA-SHEET ergänzt in beiden Motoren nur `visibleBox`, POINT-LOOK ändert nur die Punkt-Ebene.
3. Danach zugleich: POINT-SEEN · MAP-BROWSER · AREA-OFFER.
4. Danach zugleich: POINT-FIND · MAP-DOWNLOAD.
5. Dann GUIDE-TEXT, zum Schluss ACCEPT.

MAP-DOWNLOAD ist entschieden (Frage 1). Verzögert es sich, kann GUIDE-TEXT gleich nach POINT-FIND kommen, dann mit den Ersatzsätzen aus B.4.

`strings.xml` ändert jedes Issue nur in einem eigenen Abschnitt. `MainActivity.kt` und `MainScreen.kt` bekommen je Issue nur den Einbau; wer später zusammenführt, zieht nach.

**Handtest je Issue (Bedienweg für die Abnahme)**

| Issue | Bedienweg |
|---|---|
| SIZE | Menü → Hilfe → Einstellungen → Anzeige → „Klein“ → „So anzeigen“; dann Menü, Planer und Bibliothek öffnen; „Rückgängig“ |
| AREA-LOGIC | kein eigener, über AREA-SHEET |
| AREA-SHEET | Karte auf eine Gegend ohne Daten schieben → Menü → Karte → „Daten für diese Gegend“ → „Laden“ bei Höhendaten → drehen → „Abbrechen“ → noch einmal laden |
| MAP-BROWSER | Ohne Karte: Menü → Karte → „Daten für diese Gegend“ → „Karte holen“ → Browser lädt → zurück in TrailScout → „Karte hinzufügen“ → Karte erscheint → Frage zur geladenen Datei mit „Löschen“ beantworten; dann Einstellungen → Karten und Daten → „Kartenstil holen“ |
| AREA-OFFER | Gegend ohne Offline-Routen, 10 Sekunden warten → Hinweis → „Ansehen“; zurück und warten: kein zweiter Hinweis |
| MAP-DOWNLOAD | „Alles laden“, bei den Offline-Routen den Bildschirm ausschalten und liegen lassen: am Ende sind alle drei Zeilen da. Dann „Laden“ bei Karte → App verlassen → WLAN aus, mobiles Netz an: „Wartet auf WLAN“ → WLAN an: lädt allein weiter → „Abbrechen“ → „Weiter laden“ → Karte erscheint |
| GUIDE-CORE, GUIDE-ART, GUIDE-TEXT | Menü → Hilfe → jede Seite öffnen, „Vorlesen“ antippen; Animationen im System abschalten und „Die Karte bedienen“ ansehen |
| POINT-PLACE | lange auf die Karte tippen → Karte schieben → „Liegt richtig“ → Name → „Speichern“; danach Punkt antippen → „Verschieben“ |
| BACKUP-SEND | Menü → Hilfe → Einstellungen → Sicherung → „Sicherung anlegen“ → Satz zum Inhalt lesen → „Sicherung verschicken“ → Datei kommt an |
| POINT-LOOK | Bestand mit vielen Punkten: herauszoomen, Zahl antippen, bis einzelne Nadeln stehen; beide Kartenarten |
| POINT-SEEN | lange tippen, einen ausgeblendeten Ordner wählen, „Speichern“: Punkt mit Ring ist zu sehen; dasselbe dicht neben einem alten Punkt und mit „Punkt hier“; beide Kartenarten |
| POINT-FIND | Menü → „Meine Punkte“ → Zeile antippen → Karte steht am Punkt |

## Offene Fragen: alle entschieden

Alle drei sind am 22.12.2026 mit Ja entschieden. Offene Fragen gibt es nicht mehr.

1. **Direkter Kartendownload schon in diesem Paket: ja** (MAP-DOWNLOAD). Auflagen, je mit der Stelle, die sie erfüllt:
   - nur auf Tipp (A.4, D1)
   - Namensnennung wie in der Lizenz (A.5, „Über TrailScout“)
   - die Adressen so, wie die Seite sie selbst anbietet: `MapPart` enthält die Adressen der Knöpfe „Karte/Map“ und „Download Elevate.zip“ unverändert (A.5, D2)
   - fortsetzbar nach einem Abbruch (A.5, D6)
   - Warnung vor der Größe und Hinweis auf WLAN: Größe und Platz stehen vor dem Laden in der Zeile, darunter „Am besten im WLAN.“; ohne WLAN fragt die App nach (A.3, A.4)
   - nie mehrere große Downloads zugleich (A.4)
   - Bedrohungsmodell und der Beleg „Netz nur in bekannten Dateien“ nachgeführt (A.7)
   - der Browser bleibt als Ausweg, samt Anleitung (A.5, Seite MAPS)
2. **„GPS & Kompass“ von „Unterwegs“ nach „Finden“: ja**, damit „Meine Punkte“ mit zwei Tipps zu erreichen ist.
3. **Die Anzeige endet bei „Klein“: ja.** Kleiner als 12,4 sp ist unterwegs kaum lesbar, und der Hauptknopf fiele unter 48 dp.
