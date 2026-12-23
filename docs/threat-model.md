# Bedrohungsmodell TrailScout

Stand 2026-12-22. Was die App an fremdem Code und fremden Daten aufnimmt und was das Gerät verlässt, mit der Abwehr
und dem Test, der sie prüft. Grundsatz: Karte, Routing, Navigation und Aufzeichnung laufen offline; ins Netz gehen nur
der Kachel-Download (Paket `routing/files`), die Ortssuche (Paket `search`), der Wetterabruf (Paket `weather`) und
der Download der Höhendaten (Paket `elevation`).

## R1–R10: Routing (M2a)

| ID | Bedrohung | Abwehr | Test |
|---|---|---|---|
| R1 | Manipuliertes BRouter-JAR (Lieferkette) | Nur aus dem offiziellen Release 1.7.10, SHA-256 festgeschrieben (`app/libs/README.md`), CI prüft vor dem Build | `RoutingAssetsTest.jarMatchesPinnedChecksum` |
| R2 | Profile/`lookups.dat` verändert oder fremd | Aus demselben Release, SHA-256 je Datei | `RoutingAssetsTest.profilesMatchPinnedChecksums` |
| R3 | Release-ZIP mit Pfad-Ausbruch | Vor dem Entpacken geprüft, nur im eigenen Temp-Ordner entpackt | einmalig von Hand (M2a) |
| R4 | Kaputte Kachel lässt die App abstürzen | Engine-Fehler werden zum Ergebnis `Failed` | `BRouterEngineTest.corruptTileGivesFailureNotCrash` |
| R5 | Kachelname aus fremder Quelle steuert einen Dateipfad | Nur Namen nach Muster `[EW]\d{1,3}_[NS]\d{1,2}`, Dateiname nie aus der Antwort | `TileNameTest`, `TileDownloaderTest` |
| R6 | Endlose Rechnung | Zeitlimit 30 s, Rechnung im Hintergrund | `BRouterEngineTest.timeoutIsReported` |
| R7 | Download über unsicheren Kanal | Feste HTTPS-Adresse, keine Umleitung | `TileDownloaderTest.officialUrlIsFixedHttpsAddress`, `.redirectIsNotFollowed` |
| R8 | Zu großer oder halber Download | Temp-Datei, `Content-Length` Pflicht, Obergrenze, Platzprüfung | `TileDownloaderTest` (R8-Fälle) |
| R9 | Standort verlässt das Gerät ungewollt | Nur per Knopf: „Teilen …“ auf „Mein Standort“; gesendet wird erst in der anderen App. Suche: siehe unten | `CoordinateFormatTest`, `RoutingPurityTest`, `NavigationPurityTest`, `NetworkBoundaryTest` |
| R10 | Unbenutzter Server-Teil im JAR öffnet einen Port | Nur `RoutingEngine`, nie `RouteServer` | `RoutingPurityTest` |

## R11–R17: Ortssuche über Photon (M2b)

Die Suche fragt zuerst nur die Karte auf dem Handy (R30–R35, TF-FIND); ins Internet geht sie erst mit dem zweiten
Knopf „Im Internet suchen“. „In der Nähe“ liest nur die Karte.

Koordinaten im Suchtext bleiben auf dem Handy. Direkt vor dem Absenden prüft `CoordinateGuard.mayHoldPosition` den Text,
unabhängig von der Anzeige und im Zweifel gegen das Senden: Links (`geo:`, Karten-Links, jede Adresse mit `://`), zwei
Kommazahlen, Gradzeichen mit einer weiteren Zahl, zwei Himmelsrichtungen mit Zahlen, UTM/MGRS, Plus-Codes, Werte
außerhalb des Bereichs und der eigene „Mein Standort“-Text. Restrisiko: Eine Position ohne diese Merkmale (Zahlen als
Wörter, zwei ganze Zahlen zwischen anderem Text, Adresse des eigenen Hauses) erkennt die Sperre nicht. Umgekehrt hält sie
auch einzelne harmlose Texte auf, zum Beispiel „km 12,5 bis 17,3“; die App nennt dann den Grund.

Was das Gerät dabei verlässt: genau eine HTTPS-Anfrage an `https://photon.komoot.io/api` je Suche, mit dem eingetippten
Suchtext (`q`), `lang=de` und `limit=10`. Eigene Köpfe: `User-Agent: TrailScout/<Version>` und `Accept`; dazu setzt
der HTTP-Stack Standardköpfe ohne persönliche Daten (`Host`, `Connection`, auf Android `Accept-Encoding: gzip`, auf der
JVM `Cache-Control`/`Pragma`). Nicht dabei: Standort, Kartenausschnitt (`lat`, `lon`, `bbox`, `zoom`), Konto,
Geräte-Kennung, Cookies, gespeicherte Punkte oder Tracks. Komoot sieht wie jeder Server die IP-Adresse und den
Suchtext; das ist der Preis der Online-Suche und steht so unter dem Knopf („Nur der Suchtext geht an
photon.komoot.io, nicht dein Standort“).

| ID | Bedrohung | Abwehr | Test |
|---|---|---|---|
| R9 (erweitert) | Suche verrät den Standort (Positions-Bias, Kartenausschnitt, Text-Anhang) | Die Anfrage wird nur aus dem Text gebaut; der Client kennt keinen Standort (einzige öffentliche Methode `search(String)`). Die Activity reicht `photon::search` ohne Hülle an den Controller, sodass kein Standort an den Text gehängt werden kann. Netz-Klassen nur in `search`, `routing/files`, `weather` (W1) und `elevation` (E1); die Entfernung zu Treffern rechnet die App lokal; der Standort ordnet nur die Treffer aus der Karte. Eine Position im Text selbst hält `CoordinateGuard` in `submitOnline` zurück, auch nach dem Drehen und nach jeder Änderung | `PhotonClientTest.requestCarriesOnlyTheSearchText`, `NetworkBoundaryTest` (`onlyKnownFilesUseTheNetwork`, `searchNeverSeesTheLocation`, `clientTakesOnlyTheSearchText`, `appHandsTheClientOverWithoutWrapping`), `SearchUiTest.hitsShowNameAreaAndDistance`, `FindScreenTest` (`internetIsTheSecondStepAndGetsOnlyTheText`, `coordinatesInTheFieldAreRecognizedAndNeverSent`, `noTextWithAPositionIsEverSent`, `theLockHoldsForARestoredOldState`, `ordinarySearchesStillReachTheInternet`), `CoordinateGuardTest` |
| R11 | Mitlesen oder Austausch der Antwort | Feste HTTPS-Adresse, keine Umleitung (auch nicht auf `http`), Klartext ab targetSdk 28 gesperrt | `PhotonClientTest.addressIsFixedHttps`, `.redirectIsNotFollowed` |
| R12 | Übergroße oder endlose Antwort (Speicher, Hänger) | Höchstens 256 KB gelesen (mit und ohne `Content-Length`), sonst `BadResponse`; die ganze Suche samt Namensauflösung, Aufbau und Warten dauert höchstens 30 s (TF-OFFLINE), dann wird die Verbindung getrennt; Zeitüberschreitung ergibt `Timeout`. Gemessen: am 09.12.2026 28–39 s (TS-INTERNET), am 22.12.2026 rund 0,1 s. Suche im Hintergrund, nie im UI-Thread | `PhotonClientTest.tooLargeAnswerIsRejected`, `.hangingServerTimesOut`, `.silentServerIsCutOffAtTheTotalLimit`, `.tricklingServerHitsTheTotalTimeLimit`, `.defaultTotalLimitIsThirtySeconds`, `.slowButAnsweringServerIsAHit` |
| R13 | Manipulierte Antwort lässt den Parser abstürzen oder Unsinn anzeigen | Antwort ist untrusted: eigener JSON-Leser mit Tiefengrenze, nur ASCII-Ziffern, `\u` nur mit vier Hex-Ziffern; jede Ausnahme beim Lesen wird `BadResponse`; Koordinaten im gültigen Bereich, sonst Treffer verworfen; Texte ohne Steuer- und unsichtbare Format-Zeichen (Richtungsmarken, Nullbreite) und ohne einzelne Surrogate, gekürzt; höchstens 10 Treffer | `JsonReaderTest` (kaputt, zu tief, Escapes, Ziffern), `PhotonParserTest` (kaputt, falsche Typen, Koordinaten außerhalb, Steuer-/Format-Zeichen, mehr als 10), `PhotonClientTest.brokenAnswerIsBadResponse` |
| R14 | Suchtext als Angriff auf die Anfrage (Parameter anhängen) | Text wird mit `URLEncoder` (UTF-8) kodiert, auf 200 Zeichen gekürzt; `&`, `=`, `#` bleiben Text | `PhotonClientTest.textCannotAddParameters`, `.longTextIsCutTo200Characters` |
| R15 | Persönliche Daten im Kopf der Anfrage | Eigene Köpfe nur `User-Agent` und `Accept`; keine Cookies (die App setzt keinen `CookieHandler`), kein Cache | `PhotonClientTest.requestCarriesOnlyTheSearchText` (Köpfe auf der JVM), `NetworkBoundaryTest.noCookieStoreOrResponseCacheIsInstalled` |
| R16 | Überlastung des öffentlichen Dienstes (Sperre) | Internet-Suche nur auf den Knopf „Im Internet suchen“, der erst nach der Suche auf der Karte erscheint und nur für genau diesen Text gilt (neuer Text beendet die alte Suche und fängt mit der Karte an), ab 3 Zeichen (ohne Leerzeichen), nie mit Enter oder beim Tippen; gleiche Suche nicht doppelt hintereinander | `FindScreenTest` (`searchAsksTheMapFirstAndSendsNothing`, `newTextStartsAgainWithTheMap`), `SearchUiTest` (`enterKeyAsksOnlyTheMap`, `tooShortTextShowsHintAndSendsNothing`, `sameSearchTwiceSendsOnlyOnce`), `PhotonClientTest.tooShortTextSendsNothing` |
| R17 | Kein Netz oder Dienst weg → Absturz, Hänger oder falsche Meldung | Fehler sind Werte (`NoConnection`, `Timeout`, `ServerError`, `BadResponse`) mit klarer Meldung; Karte, Ortssuche auf der Karte, „In der Nähe“, Koordinaten und Routing bleiben offline nutzbar. Meldung und Treffer gehören immer zum Text im Feld. Sieht der Text nach einer Position aus, nennt die App das als Grund statt aufs Internet zu verweisen. „Keine Internetverbindung“ (Suche und Offline-Routen) nur, wenn das Gerät beim Fehler kein geprüftes Netz hat (`NetworkState`: aktives Netz mit `NET_CAPABILITY_INTERNET` und `NET_CAPABILITY_VALIDATED`, bei jedem Fehler frisch gelesen; Berechtigung `ACCESS_NETWORK_STATE`, nur lesend, nichts verlässt dadurch das Gerät; eine Ausnahme beim Abfragen gilt als „kein Netz“). Mit Netz: Zeitüberschreitung → „Der Suchdienst antwortet gerade sehr langsam“, andere Fehler → Dienst bzw. Server „antwortet gerade nicht“ | `FindScreenTest` (`aLateResultDoesNotAppearUnderNewText`, `anUnreadablePositionSaysWhyItIsNotSearchedOnline`), `PhotonClientTest.noServerMeansNoConnection`, `.serverErrorIsReported`, `SearchUiTest` (`withoutNetworkTheMessageIsClear`, `withoutNetworkEveryNetworkErrorSaysNoInternet`, `slowServiceWithWorkingNetworkIsNotNoInternet`, `unreachableServiceWithWorkingNetworkIsNotNoInternet`, `networkStateIsReadAtEachFailure`, `serverErrorsAndBrokenAnswersSayTheServiceIsNotAnswering`), `NetworkStateTest`, `RoutingDataTest` (`unreachableServerWithWorkingNetworkIsNotNoInternet`, `withoutNetworkItSaysNoInternet`, `byDefaultTheDevicesNetworkStateDecides`) |

Grenzen der Tests: Die Kopf-Prüfung läuft auf der JVM; der HTTP-Stack auf Android setzt eigene Standardköpfe (oben
genannt). Die Netz-Grenze prüft den eigenen Quelltext; Bibliotheken mit eigenem Netzzugriff (z. B. MapLibre, das
heute nur lokale Kartendateien lädt) erfasst sie nicht. Der Netzstatus (R17) ist so gut wie Androids Prüfung: Nach
einem Datenabriss (Funkloch) oder bei einem VPN ohne Validierungspflicht kann `VALIDATED` kurz noch stehen; dann heißt
es „antwortet nicht“ statt „kein Internet“ — die harmlose Richtung. Schließen der Suche unterbricht
`search()` und trennt die Verbindung (`PhotonClientTest.closingTheSearchDisconnects`); nur eine hängende Namensauflösung läuft
im Hintergrund aus, sie hat noch nichts geschickt.

Restrisiko: Komoot (Betreiber von photon.komoot.io) sieht Suchtext und IP-Adresse. Ein eigener Photon-Server würde
das beseitigen; das entscheidet der Besitzer.

Restrisiko von R9: `CoordinateGuard` erkennt nicht jede Schreibweise einer Position. Nach „Im Internet suchen“ gingen zum
Beispiel noch hinaus: MGRS mit Bindestrichen („32U-LB-54321-78901“) oder ohne Zone („LB 54321 78901“), drei Wörter von what3words ohne
`///`, ein ausgeschriebenes „Komma“ („50 Komma 3467“), Doppelpunkt als Dezimalzeichen („50:3467 6:9534“), Rechts- und
Hochwert in Dreiergruppen mit Wort dazwischen, „50, 3467 6, 95“ (zweite Zahl grob), „50, 3467 Nürburg 6, 9534“, „Lat. 50 Lon. 7“ und ein Waze-Link ohne `https://`. Keine bekannte App teilt eine Position so;
solche Texte entstehen nur beim Abtippen oder Kürzen.

## S1–S11: Sicherung einspielen (TF-RESTORE) und verschicken (P2-BACKUPSEND)

Wer liefert die Daten: der Nutzer wählt eine ZIP-Datei über die Dateiauswahl des Systems. Sie kann aus einem anderen
Handy, einer Cloud oder einer Nachricht stammen und gilt deshalb als fremd, auch wenn sie wie eine eigene Sicherung
heißt. Die Prüfsummen in `SHA256SUMS` erkennen nur Beschädigung; wer die Datei absichtlich ändert, kann sie neu
berechnen. Was das Gerät verlässt: beim Einspielen nichts, es arbeitet ohne Netz und ohne neue Berechtigung. „Sicherung
verschicken“ (S11) gibt die eben angelegte Datei an die App, die der Nutzer im Teilen-Blatt von Android wählt; TrailScout
selbst geht dabei nicht ins Netz (`NetworkBoundaryTest` unverändert).

| ID | Bedrohung | Abwehr | Test |
|---|---|---|---|
| S1 | Einspielen ersetzt oder löscht vorhandene Touren und Punkte | Nur ergänzen: der Plan kennt nur neue Einträge, `LibraryDao.restoreAll` ruft nur Inserts auf. Vorhandenes (gleicher Schlüssel) wird übersprungen, vorhandene Ordner behalten ihre Einstellungen | `RestorePlanTest.existingLibraryStaysUntouched`, `BackupRestoreTest.existingLibraryStaysUnchanged` |
| S2 | Abbruch oder Fehler mittendrin hinterlässt einen halben Bestand | Alles in einer Transaktion; kopierte Fotos werden bei einem Fehler wieder entfernt | `BackupRestoreTest.failureHalfwayRollsEverythingBack` |
| S3 | Pfad-Ausbruch aus der ZIP (`../`, absolute Pfade, Laufwerk, `\`) | Ein unsicherer Name lehnt die ganze Datei ab. Geschrieben werden nur die Datenbank und Fotos, immer unter selbst vergebenen Namen im Cache-Ordner `restore` | `RestorePlanTest.unsafePathsAreRejectedAndWriteNothingOutside` |
| S4 | ZIP-Bombe, voller Speicher | Grenzen beim Entpacken, nicht nach den Angaben der ZIP: Datenbank 1 GB, Foto 20 MB, alles zusammen 8 GB, 100 000 Einträge; beim Entpacken bleiben 200 MB Speicher frei. Vor der Vorschau gezählt, ohne dem Index zu trauen: höchstens 5 Millionen Trackpunkte und je 200 000 Ordner, Tracks und Punkte (`TOO_LARGE`), dazu höchstens 200 000 Trackpunkte ohne Track (`BROKEN`). Geschrieben wird je Track, deshalb gilt die Grenze von 5 Millionen auch für die Summe über alle Tracks, und jede Track-Id darf nur einmal vorkommen; beides wird vor der Vorschau und vor dem ersten Schreiben geprüft. Trackpunkte werden in Seiten gelesen; die Punkt-Id muss dabei steigen und die Zahl je Track zur Vorschau passen, sonst Abbruch und alles zurück (`BROKEN`) | `RestorePlanTest.sizeLimitsAreEnforced`, `.fullStorageIsReported`, `RestoreRulesTest.pagingStopsWhenIdsDoNotGrow`, `.pagingChecksTheNumberOfPoints`, `.rowLimitsCoverEveryTable`, `.trackPointsAreNotMultiplied`, `.trackPointsAreLimitedOverAllTracks`, `.trackPointsWithoutTrackAreLimited`, `BackupRestoreTest.unsortedIndexIsRejected`, `.restoreAllRejectsDoubledTracks`, `.manyTrackPointsWithoutTrackAreRejected` |
| S5 | Kaputte oder abgeschnittene ZIP | Jede Datei gegen `SHA256SUMS`; fehlende, doppelte oder nicht gelistete Dateien lehnen die Sicherung ab, bevor etwas in die Bibliothek geschrieben wird | `RestorePlanTest.brokenZipIsRejected` |
| S6 | Sicherung einer neueren App-Version wird falsch gelesen | Format, `db_schema` und `PRAGMA user_version` werden geprüft: neuer → abgelehnt; älter → Migration nur auf der Kopie | `RestorePlanTest.newerVersionIsRejected`, `BackupRestoreTest.olderSchemaIsMigratedOnTheCopy` |
| S7 | Präparierte SQLite-Datei (Trigger, Views, virtuelle Tabellen, eigene Tabellen mit anderen Schlüsseln, defekte Seiten) | Vor Room nur lesend geöffnet und in dieser Reihenfolge geprüft: Version, Tabellen und Indizes, `quick_check`, Mengen, Textgröße. Erlaubt sind nur die eigenen Tabellen und Indizes: Die ganze Definition muss Zeichen für Zeichen der eines Schemas 1 bis 5 entsprechen (frisch angelegt oder migriert), passend zur Version der Datei, und keine darf fehlen. Room hilft hier nicht, es vergleicht bei der heutigen Version nur einen Hash aus der Datei. Trigger, Views, virtuelle Tabellen, berechnete Spalten und alles Unbekannte lehnen die Datei ab. `quick_check` findet keine falsch sortierten oder falsch gefüllten Indizes, deshalb wird in der Tabelle gezählt und beim Blättern nach S4 geprüft. Die Datei wird nie zur App-Datenbank, es werden nur Werte übernommen | `RestoreRulesTest.onlyOwnTablesAndIndexesAreAllowed`, `.ownTablesWithOtherKeysOrColumnsAreRejected`, `.definitionsOfOtherVersionsAreRejected`, `.missingTablesAndIndexesAreRejected`, `.ownSchemasAreAllowed`, `.everyExportedSchemaIsAllowed`, `BackupRestoreTest.databaseWithTriggerIsRejected`, `.virtualTableIsRejected`, `.ownTablesWithoutPrimaryKeyAreRejected` |
| S8 | Unsinnige Werte (Lage außerhalb der Erde, Zeit jenseits des Jahres 9999, sehr lange Texte) lassen Karte oder Listen abstürzen | Tracks und Punkte mit solcher Lage oder Zeit werden ausgelassen und gezählt (`unreadable`), einzelne Trackpunkte ohne Zählung. Alle Texte zusammen dürfen höchstens 32 MB haben, gemessen in SQLite, bevor Room sie in den Speicher der App lädt; darüber wird die Datei abgelehnt (`TOO_LARGE`). Einzelne Texte werden danach auf 10 000 Zeichen gekürzt | `RestorePlanTest.nonsenseValuesAreLeftOutAndCounted`, `RestoreRulesTest.textLimitCountsAllTables`, `BackupRestoreTest.hugeTextsAreRejected` |
| S9 | Fotoname aus der Datenbank steuert einen Dateipfad | Nur Namen nach dem Muster `pt-<32 Hex>.jpg` aus der ZIP, Zielname immer neu vergeben, nie überschrieben; nur Dateien mit JPEG-Kopf | `BackupRestoreTest.photosComeBackOnlyForNewPoints` |
| S10 | Laufende Aufzeichnung der Sicherung erscheint als zweite Aufzeichnung | Nur gespeicherte Tracks werden gelesen, ausgelassene gezählt (`unsaved`) | `RestorePlanTest.runningRecordingIsLeftOutAndCounted`, `BackupRestoreTest.roundTripIntoEmptyDatabase` |
| S11 | Die Sicherung mit allen Touren, Punkten und Fotos geht an die falsche App oder Person | Nur auf Tipp, direkt darüber der Satz zum Inhalt. Das Ziel wählt immer der Nutzer: Das Teilen-Blatt erscheint auch, wenn nur eine App ZIP-Dateien annimmt. TrailScout selbst steht nicht zur Wahl. Nur lesende Freigabe für diese eine Datei, nicht für den Ordner; keine Kopie. Vor dem Teilen wird geprüft, ob die Datei noch da und so groß wie beim Anlegen ist, sonst sagt eine Meldung, dass sie fehlt. TrailScout selbst schickt nichts | `BackupSendTest` |

Grenzen: Ein Foto in der Sicherung wird nicht neu kodiert; der Bild-Decoder von Android sieht es wie ein Bild aus der
Galerie. Wer nach der Sicherung einen Track oder Punkt umbenennt oder verschiebt, bekommt den alten Stand beim
Einspielen zusätzlich zurück (ergänzen, nie ersetzen). Die verschickte Datei ist nicht verschlüsselt: Wer sie bekommt, liest
alles darin. Die Ziel-App sieht mit der Adresse der Datei auch den Namen des Ordners, in dem sie liegt.

## K1–K6: Karten übernehmen und löschen, Einspielen bedienen (TF-SETTINGS)

Wer liefert die Daten: der Nutzer wählt eine Karten- oder Sicherungsdatei über die Dateiauswahl des Systems; Inhalt, Name
und Größenangabe kommen vom Dateianbieter und gelten als fremd. Was das Gerät verlässt: nichts, es gibt keine neue
Berechtigung. Für den Inhalt der Sicherung gelten S1–S10.

| ID | Bedrohung | Abwehr | Test |
|---|---|---|---|
| K1 | Falsche Größenangabe des Anbieters (fehlt, 0, zu klein) führt zu unsinnigen Prozenten | Die Größe dient nur der Anzeige. Fehlt sie oder ist schon mehr gelesen, steht dort nur die gelesene Menge | `ImportMonitorTest`, `SettingsPagesTest.importWithoutKnownSizeShowsNoPercent` |
| K2 | „Abbrechen“ lässt eine halbe Karte liegen oder beschädigt eine vorhandene | Geschrieben wird in eine Zwischendatei; der Abbruch läuft über denselben Aufräumweg wie ein Lesefehler. Fertige Teile einer ZIP bleiben und werden gemeldet | `ImportMonitorTest` |
| K3 | Löschen trifft eine Datei außerhalb des Kartenordners | Gelöscht wird nur, was direkt im eigenen Kartenordner liegt, nie während eines Imports und erst nach Rückfrage mit Name und Größe | `MapManagerTest.deletingOnlyTouchesTheOwnMapFolder`, `SettingsPagesTest.pmtilesMapIsDeletedOnlyAfterTheQuestion` |
| K4 | Einspielen ohne Wissen des Nutzers | Erst Vorschau mit „neu“ und „schon vorhanden“, geschrieben wird nur nach „Einspielen“ | `RestoreRunnerTest.nothingIsRestoredBeforeConfirm`, `RestoreUiTest` |
| K5 | Meldung „nichts eingespielt“, obwohl geschrieben wurde | Während des Schreibens gibt es kein Abbrechen; das Ergebnis kommt immer an | `RestoreRunnerTest.cancelWhileRestoringIsIgnored` |
| K6 | Zeitangabe aus der Sicherung täuscht oder stört die Anzeige | Nur eine lesbare ISO-Zeit wird gezeigt, neu formatiert; alles andere entfällt | `RestoreUiTest.unreadableDateIsLeftOut` |

Grenze: Der Abbruch wirkt beim nächsten Lesen. Hängt der Dateianbieter (z. B. eine Cloud), dauert es so lange.

## R30–R35: Ortssuche ohne Internet (TF-OFFLINE)

Wer liefert die Daten: die OpenAndroMaps-Karte (`.map`), die der Nutzer selbst eingelesen hat, also eine fremde Datei.
Was das Gerät verlässt: nichts. Suchtext, Standort und Ortsliste bleiben auf dem Gerät; die Ortsliste liegt im Cache der
App und wird nicht geteilt (OSM-Daten ODbL, Karte CC BY-NC-ND 4.0).

„In der Nähe“ (`NearbyReader`, TF-NEARBY) liest dieselbe Karte ohne Cache; R30, R31, R33 und R35 gelten genauso
(`NearbyReaderTest`). Der Leser prüft jede Kachel im Umkreis (2,4 × 1,6 km) einzeln: Fehlen in einem Teil Daten (Block
zerstört oder zu groß, Stelle außerhalb der Karte, nur leere Grundfläche), meldet `NearbyResult.coverage` `PARTIAL`, ohne
jede Kartendaten und Ziele `NONE`. „Nichts in der Nähe“ gilt nur bei `COMPLETE`. Als Daten zählt eine Kachel ab 20 Objekten,
am Kartenrand anteilig. Gelesen werden höchstens 15 km Umkreis, die nächsten Kacheln zuerst; ab `MAX_PLACES` Zielen je Karte
folgt keine weitere Kachel, das Ergebnis ist dann `PARTIAL`. Arzt, Apotheke und Krankenhaus erscheinen auch
bei gesperrtem Zugang, der Zugang steht in `NearbyPlace.access`.

| ID | Bedrohung | Abwehr | Test |
|---|---|---|---|
| R30 | Kaputte oder manipulierte Karte lässt die App abstürzen | Eine Karte mit Lesefehler steht in `IndexedPlaces.unreadable`. Zerstörte Kartenblöcke meldet Mapsforge nicht: Eine Karte ohne einen einzigen Ort steht darum in `withoutPlaces` und kommt nie in den Cache. Die übrigen Karten bleiben durchsuchbar. Rest bei der Ortssuche: Sind nur einzelne Blöcke zerstört, fehlen deren Orte ohne Meldung; „In der Nähe“ meldet sie als `PARTIAL`, ebenso ein Block mit genulltem Stück, das Punkte ohne Merkmale ergibt. Rest bei beiden: Ein anders verfälschter Block, der sich noch lesen lässt, fällt nicht auf | `PlaceIndexTest.brokenMapIsReportedAndTheOthersStillWork`, `.destroyedBlocksAreNotAFinishedEmptyMap`, `.mapWithoutPlacesIsReportedAndNotKept`, `.anyDamagedByteNeverCrashes`, `NearbyReaderTest.destroyedBlockHereOrAtTheEdgeMakesTheResultPartial`, `.blockTooLargeForMapsforgeMakesTheResultPartial`, `.pointWithoutTagsMeansTheMapIsDamagedThere`, `.destroyedMapNextToAGoodOneMakesTheResultPartial` |
| R31 | Karte mit riesigem Gebiet oder endlos vielen Orten (Speicher, Akku) | Höchstens `MAX_TILES` Kacheln und `MAX_PLACES` Orte je Karte; reicht der Speicher für eine Kachel nicht, gilt die Karte als unlesbar; Aufbau lässt sich abbrechen | `PlaceIndexTest.areaTooLargeIsRefused`, `.mapThatNeedsTooMuchMemoryIsUnreadable`, `.stopsAtTheLimitOfPlaces`, `.cancellingStopsTheBuildAndLeavesNoFile` |
| R32 | Kaputte, halbe oder veraltete Indexdatei | Schreiben über Zwischendatei und Umbenennen; Kennung aus Name, Größe und Stand der Karte; Kopf, Anzahl und Prüfsumme geprüft, sonst neu aufbauen | `PlaceIndexTest.damagedIndexIsBuiltAgain`, `.changedMapIsReadAgain` |
| R33 | Ortsname mit Steuer- oder Richtungszeichen täuscht in der Liste | Steuer- und Format-Zeichen entfernt, auf 80 Zeichen gekürzt, Koordinaten nur im gültigen Bereich | `PlaceIndexTest.namesAreCleanedAndImpossiblePositionsDropped` |
| R34 | Dateiname der Karte steuert den Pfad des Index | Name der Indexdatei ist eine Prüfsumme, nie der Kartenname | `PlaceIndexTest.indexFileNameDoesNotContainTheMapName` |
| R35 | Suchtext oder Standort geht nebenbei ins Netz | Paket `offline` ohne Netz-Klassen, von Mapsforge nur der Datei-Leser | `NetworkBoundaryTest.onlyKnownFilesUseTheNetwork`, `MapEnginePurityTest.offlinePackageUsesOnlyTheMapsforgeFileReader` |

## W1–W9: Wetter und Warnungen über Bright Sky (TF-WEATHER)

Wer die Daten liefert: Bright Sky (`https://api.brightsky.dev`), ein ehrenamtlicher Dienst, der die offenen Daten des
Deutschen Wetterdienstes weiterreicht. Die Antwort ist fremder Text und gilt als untrusted.

Was das Gerät verlässt: je Abruf zwei HTTPS-Anfragen. `/weather` mit `lat`, `lon`, `date`, `last_date` und `tz`,
`/alerts` mit `lat`, `lon` und `tz`. Der Ort ist auf 0,1° gerundet (rund 11 × 7 km); `tz` ist immer `Europe/Berlin`.
Eigene Köpfe: `User-Agent: TrailScout/<Version>` und `Accept`. Nicht dabei: genauer Standort, Höhe, Konto,
Geräte-Kennung, Cookies, Punkte oder Tracks. Der Betreiber sieht die IP-Adresse und die ungefähre Gegend.

| ID | Bedrohung | Abwehr | Test |
|---|---|---|---|
| W1 | Genauer Standort verlässt das Gerät | Der Client nimmt nur `ApproxPlace` an; der Typ speichert ganze Zehntelgrad und kann nichts Genaueres enthalten. Gerundet wird in `MainActivity.weatherSpot`, die Wetterseite sieht den genauen Ort nie | `BrightSkyClientTest.exactPositionNeverLeavesTheClient`, `NetworkBoundaryTest.weatherClientTakesOnlyTheRoundedPlace`, `.weatherPageNeverSeesTheExactLocation` |
| W2 | Mitlesen, Austausch oder Umleitung der Antwort | Feste HTTPS-Adresse, keine Umleitung | `BrightSkyClientTest.addressIsFixedHttps`, `.redirectIsNotFollowed` |
| W3 | Übergroße oder endlose Antwort | Höchstens 1 MB gelesen; Aufbau 10 s, Lesen 15 s je Zugriff, ganze Anfrage 25 s (geprüft erst beim Lesen des Inhalts) | `BrightSkyClientTest.tooLargeAnswerIsRejected`, `.hangingServerTimesOut`, `.tricklingServerHitsTheTotalTimeLimit` |
| W4 | Kaputte oder manipulierte Antwort: Absturz, Unsinn, Täuschung durch Sonderzeichen | `JsonReader` mit Tiefengrenze; Werte nur in plausiblen Grenzen, sonst unbekannt; Texte ohne Steuer- und Richtungszeichen, gekürzt; Anzahl begrenzt | `BrightSkyClientTest.brokenAnswerIsBadResponse`, `WeatherSummaryTest.impossibleNumbersBecomeUnknown`, `.warningTextKeepsLinesButNoControlCharacters` |
| W5 | Falsche Sicherheit: „keine Warnung“, obwohl niemand es weiß | „Keine Warnung“ nur bei vollständig lesbarer Antwort, die höchstens 60 min alt ist. Fehlgeschlagener Abruf, alte Antwort, unlesbarer Eintrag, Antwort ohne Gemeinde und Ort außerhalb des DWD-Gebiets (404) sind eigene Zustände. Ein fehlgeschlagener Abruf löscht eine gespeicherte Warnung nicht. Kommt eine neue Warnantwort an, wird die alte vor dem Schreiben gelöscht oder geleert: Scheitert das Speichern (z. B. Speicher voll), heißt es danach „unbekannt“ (Grenze unter der Tabelle). Die Seite liest Uhrzeit und Gegend alle 5 s und beim Zurückkommen neu, auch während eines Abrufs. „Keine Warnung“ steht nur da, wenn der Standort frisch ist (höchstens 2 min, bei „ungefähr“ 15 min) und in der Gegend der Antwort liegt; bei altem Standort, Kartenmitte oder ohne beides heißt es „nicht bekannt“ mit Grund, vorhandene Warnungen bleiben stehen. Daneben stehen Gemeinde, Stand und ein Fehler des letzten Abrufs | `WeatherSpotTest`, `WeatherSummaryTest.oldAnswerDoesNotSayNoWarning`, `.unreadableWarningIsNeverNoWarning`, `.answerWithoutMunicipalityDoesNotSayNoWarning`, `BrightSkyClientTest.failedWarningsKeepTheStoredOnes`, `.placeOutsideTheWarningAreaIsNotNoWarning`, `.fullDiskNeverTurnsAWarningIntoNoWarning`, `.stuckTempFileNeverTurnsAWarningIntoNoWarning`, `.failedRenameNeverTurnsAWarningIntoNoWarning` (je auch `…Elsewhere…`), `.fullyLockedStoreIsNotTrustedWhileTheAppRuns`, `.storedWarningComesBackAfterAVisitElsewhere`, `WeatherScreenTest.noWarningDisappearsWhenTheAnswerGetsOldWhileThePageIsOpen`, `.noWarningDisappearsAsSoonAsTheAppIsBack`, `.failedFetchForAnotherPlaceNeverShowsTheOldNoWarning`, `.unreadableWarningsAreNamedNextToTheOlderNoWarning`, `.newPositionWhileThePageIsOpenEndsNoWarning`, `.returnWithTheOldPositionIsNotHere`, `.coldStartWithTheMapCenterIsNotHere`, `.coldStartWithAPositionRememberedByAndroidIsNotHere`, `.fetchRightAfterTheReturnDoesNotClaimToBeHere`, `.movingDuringAFetchLeavesTheAnswerWithItsOwnPlace`, `.withoutAnyPlaceNothingIsSaidAboutHere`, `.thePlaceOnThePageIsThePlaceThatIsSent` |
| W6 | Gespeicherte Antwort verrät den Ort oder ist beschädigt | Nur im privaten App-Ordner, nur der gerundete Ort, je Teil nur die letzte Antwort; `allowBackup=false`. Beim Lesen gelten dieselben Grenzen wie im Netz; Beschädigtes gilt als nicht vorhanden. Dazu `attempts.txt`: gerundete Orte und Zeiten gescheiterter Abrufe, auch mehrerer Gegenden, höchstens 60 min gültig | `BrightSkyClientTest.lastAnswerIsReadableOffline`, `.damagedStoreIsIgnored` |
| W7 | Wetter der falschen Gegend | Vorhersage und Warnungen kommen nur zusammen, wenn der gerundete Ort gleich ist; der Gemeindename kommt aus der Antwort | `BrightSkyClientTest.answersOfAnotherPlaceAreNotMixed` |
| W8 | Persönliche Daten im Kopf, Cookies | Eigene Köpfe nur `User-Agent` und `Accept`, kein Cache, kein `CookieHandler` | `BrightSkyClientTest.exactPositionNeverLeavesTheClient`, `NetworkBoundaryTest.noCookieStoreOrResponseCacheIsInstalled` |
| W9 | Dienst weg oder überlastet | Fehler sind Werte; keine Wiederholung von selbst, kein Abruf im Hintergrund. Abgerufen wird nur mit „Wetter holen“, Öffnen liest nur die gespeicherte Antwort | `WeatherScreenTest.beforeTheFirstFetchThePageSaysWhatIsSentAndSendsNothing`, `BrightSkyClientTest.serverErrorIsReported`, `.noServerMeansNoConnection` |

Grenze von W5: Lässt sich die alte Warndatei weder löschen noch leeren (Speicher nur noch lesbar oder defekt), merkt die
App das nur, solange sie läuft. Nach einem Neustart kann sie die alte Antwort wieder für gültig halten, also bis 60 min
nach deren Abruf „keine Warnung“ melden. Dasselbe gilt, wenn die App genau zwischen Empfang und Speichern beendet wird.

Grenze von W5: Wer schnell fährt, kann bis zu 2 min (bei „ungefähr“ bis zu 15 min, so selten liefert Android dort eine
Position) noch „keine Warnung“ der vorigen Gegend lesen. Darum stehen Gemeinde und Stand immer dabei.

Grenze von W6: Abgelaufene Einträge in `attempts.txt` löscht die App erst beim nächsten Lesen. Solange niemand die Wetterseite
öffnet, bleiben sie liegen: grobe Gegend (rund 11 × 7 km) und Uhrzeit, nur im privaten App-Ordner.

Restrisiko von W5: Bright Sky nennt bei Warnungen nicht, von wann seine Daten sind. Hängt dort die Übernahme vom DWD, kommt
eine frische, leere Antwort. Darum heißt es „Bright Sky meldet keine Warnung, Stand …“ und nicht „Es gibt keine Warnung“.
Durch die Rundung kann außerdem die Nachbargemeinde gemeint sein; ihr Name steht direkt darüber.

Restrisiko: Bright Sky veröffentlicht (Stand 22.12.2026, gelesen: Startseite, `openapi.json`, README) keine
Datenschutzerklärung, keine Speicherdauer und keine Abfragegrenze; dort steht nur „free-to-use for all purposes“ und
der Verweis auf die Bedingungen des DWD. Darum die Rundung und der Abruf nur auf Knopfdruck. Wer an mehreren Orten
abfragt, verrät über die IP-Adresse eine grobe Bewegung. Die App warnt nicht von selbst.

## E1–E9: Höhendaten laden und lesen (TF-ELEV)

Wer die Daten liefert: „Terrain Tiles“, ein öffentlicher Datenbestand von Mapzen (Linux Foundation) in einem
Amazon-Speicher in den USA, `https://elevation-tiles-prod.s3.amazonaws.com/skadi/`. Kein Konto, kein Schlüssel. Je Gebiet
von 1° × 1° eine gepackte Datei; der Inhalt gilt als untrusted. Quellen darin: EU-DEM, SRTM u. a. (`docs/maps.md`).

Was das Gerät verlässt: je Gebiet eine HTTPS-Anfrage mit dem Gebietsnamen in der Adresse (z. B. `N50E006`, rund
111 × 71 km) und die üblichen Köpfe der Plattform. Amazon sieht IP-Adresse, Gebiet und Uhrzeit. Nicht dabei: Standort,
Punkte, Tracks, Konto, Cookies. Das Lesen der Höhe (`HgtReader`) geht nie ins Netz.

| ID | Bedrohung | Abwehr | Test |
|---|---|---|---|
| E1 | Genauer Standort verlässt das Gerät | `DemDownloader` nimmt nur einen Gebietsnamen (ganze Grad) an, keine Koordinaten | `NetworkBoundaryTest.elevationDownloadTakesOnlyTheAreaName`, `.onlyKnownFilesUseTheNetwork` |
| E2 | Gebietsname steuert Adresse oder Dateipfad | Nur Namen nach festem Muster und in gültigen Grenzen; Dateiname nie aus der Antwort oder dem gzip-Kopf | `DemTileTest.badNamesAreRejected`, `.badNameNeverReachesTheServer`, `.fileNameNeverComesFromTheAnswer` |
| E3 | Mitlesen, Austausch oder Umleitung | Feste HTTPS-Adresse, keine Umleitung | `DemTileTest.addressIsFixedHttps`, `.redirectIsNotFollowed` |
| E4 | Übergroße Datei oder gzip-Bombe | `Content-Length` Pflicht und höchstens 30 MB, gezählt werden auch die empfangenen Bytes; entpackt wird höchstens bis 25 934 402 Bytes, danach verworfen | `DemTileTest.answerWithoutLengthIsRejected`, `.tooLargeAnswerIsRejected`, `.moreThanAnnouncedIsStopped`, `.manyEmptyArchivesAreDamaged`, `.unpackedTooLargeIsStoppedAndDiscarded` |
| E5 | Halbe oder kaputte Datei ergibt falsche Höhen | Entpacken in `.hgt.part`, Prüfsumme des gzip-Formats und genaue Größe geprüft, erst dann umbenannt; `HgtReader` liest nur Dateien mit genauer Größe | `DemTileTest.brokenConnectionKeepsTheOldFile`, `.unpackedTooSmallIsDiscarded`, `.damagedArchiveIsDiscarded`, `HgtReaderTest.fileOfWrongSizeGivesNoHeight` |
| E6 | Speicher läuft voll | Vor dem Schreiben muss die entpackte Größe plus 100 MB Reserve frei sein; ein Schreibfehler unterwegs ist ein eigenes Ergebnis, der Rest wird gelöscht | `DemTileTest.tooLittleSpaceIsReportedBeforeWriting`, `.fullStorageWhileWritingIsNotANetworkError` |
| E7 | Lücke oder unmögliche Zahl wird als Höhe gezeigt | Lücken (−32768) und Werte außerhalb −500 bis 9000 m zählen nicht; ohne brauchbaren Nachbarwert „keine Höhe“ statt 0 | `HgtReaderTest.gapsAreLeftOut`, `.onlyGapsMeanNoHeight`, `.impossibleValuesCountAsGaps` |
| E8 | Hängender Server | Aufbau 15 s, Lesen 20 s je Zugriff; Abbrechen jederzeit | `DemTileTest.cancelStopsAHangingDownload` |
| E9 | Dienst weg | Fehler sind Werte, keine Wiederholung von selbst; geladene Gebiete bleiben ohne Netz nutzbar | `DemTileTest.noServerMeansNoConnection`, `.missingAreaIsNotAvailable` |

Restrisiko: Eine richtig gepackte Datei mit erfundenen, aber möglichen Höhen fällt nicht auf; der Schutz davor ist allein
die HTTPS-Verbindung. Wer mehrere Gebiete lädt, verrät über die IP-Adresse grob, wohin er möchte. Die Höhe ist ein
gerechneter Wert, schmale Gipfel sind abgeflacht.

## L1–L8: Bauen, Unterschreiben, Ausliefern (TF-RELEASE)

Wer die Daten liefert: GitHub (Läufe, Artefakte), fremde Aktionen und Bibliotheken im Build, Google (Android-Werkzeuge).
Was das Gerät verlässt: durch die Auslieferung nichts. Im `User-Agent` der Ortssuche und des Wetterabrufs steht jetzt
`TrailScout/1.0.0-<Commit-Kürzel>` statt `TrailScout/0.1.0`; das sagt nur, welche Fassung läuft. Was geschützt wird: der
Schlüssel (wer ihn hat, kann ein Update unterschieben) und die Daten auf dem Handy.

| ID | Bedrohung | Abwehr | Test |
|---|---|---|---|
| L1 | Wer das Handy in der Hand hat, liest per USB alle Daten der App (`adb run-as`) | Aufs Handy kommt nur die Endfassung, nicht debuggable; CI und `fetch_apk.py` lehnen alles andere ab | `test_apk_check.py`, `test_fetch_apk.py` (Ablehnung ohne abgelegte Datei) |
| L2 | Probe-Bildschirme der Entwickler-Fassung auf dem Handy | Liegen nur in `app/src/debug`, die Endfassung enthält sie nicht | folgt aus L1; Sicht auf die fertige APK offen bis Build |
| L3 | Eine fremde Aktion wird nachträglich ausgetauscht (beweglicher Tag) | Alle Aktionen auf 40-stelligen Commit-Hash festgelegt | `test_every_action_is_pinned_to_a_commit_and_names_its_version` |
| L4 | Eine Bibliothek oder ein Plugin im Build liest den Schlüssel | Schlüssel nur im Job `sign` (`key` gibt nur ja oder nein weiter), dort laufen weder Gradle noch Bibliotheken; die Schlüsseldatei wird nach dem Schritt gelöscht | `test_only_the_signing_job_sees_the_key_and_it_runs_no_build` |
| L5 | Ungetestete oder rote Fassung wird signiert | `sign` wartet auf alle anderen Jobs, hochgeladen wird erst nach der Prüfung | `test_both_apks_are_uploaded_only_after_tests_and_check` |
| L6 | APK eines fremden Zweigs, vertauscht oder verändert | Lauf-Id des neuesten grünen main-Laufs; Zertifikat, Paket, Laufnummer und Commit müssen passen | `test_fetch_apk.py`, `test_apk_check.py` |
| L7 | Update scheitert, jemand deinstalliert und verliert die Daten | Gleicher Schlüssel und Paketname, `versionCode` aus der steigenden Laufnummer; Hinweis in `docs/setup.md` §5 | `test_the_version_comes_from_the_run_and_the_commit` |
| L8 | Prüfwerkzeug fehlt, und die APK rutscht ungeprüft durch | Ohne `apksigner` oder `apkanalyzer` gilt die APK als abgelehnt | `test_without_the_android_tools_nothing_passes` |

Restrisiko: Wer in das Repo schreiben darf, kann `build.yml` in einem PR ändern und so an den Schlüssel kommen; heute ist das
nur der Besitzer. Eine unterwanderte Bibliothek sieht den Schlüssel nicht mehr, kann aber die App selbst verändern, bevor
`sign` sie unterschreibt. Dagegen hülfe die Gradle-Prüfliste (`gradle/verification-metadata.xml`); sie fehlt, weil sie nur ein
Gradle-Lauf erzeugen kann.
Fehlt der Schlüssel (PR aus einem Fork, Kopie des Repos), wird `sign` übersprungen: der Lauf bleibt grün, baut und testet
alles und legt keine APK ab, auch keine ohne Unterschrift. Einzige Ausnahme ist der Schalter `TS_UNSIGNED_APK` (Standard: aus):
Dann liegt die unsignierte Release-Fassung einen Tag lang als Artefakt bereit, nie die Debug-Fassung
(`test_without_the_key_no_apk_is_stored_unless_the_switch_is_on`).

## A1–A4: Absturzbericht (TF-FIRSTRUN)

Was entsteht: Stürzt die App ab, schreibt sie die Aufrufliste nach `files/diagnostics/crash.txt` (nur der letzte
Absturz). Der Bericht ergänzt Gerätetyp, Android-Version und die letzten zehn Prozessenden, die Android selbst führt.
Es gibt keinen Online-Absturzdienst; die App schickt nichts von selbst.

| ID | Bedrohung | Abwehr | Test |
|---|---|---|---|
| A1 | Standort, Namen oder Dateipfade im Bericht | Nur Klassen, Methoden, Zeilen, Zeiten und Gerätetyp; Meldungstexte der Fehler werden weggelassen | `CrashReportTest.traceNamesClassAndLineButNoMessage` |
| A2 | Bericht geht ungewollt hinaus | Nur über „Teilen“, nachdem der ganze Text zu sehen war; geteilt wird genau dieser Text, keine Datei; `allowBackup=false` | `CrashDialogTest.wholeReportIsShownBeforeSharing`, `.shareCarriesExactlyTheShownText` |
| A3 | Das Aufschreiben verdeckt oder verhindert den Absturz | Fehler beim Schreiben werden geschluckt, der Absturz geht immer an Android weiter | `CrashReportTest.handlerPassesOnEvenIfWritingFails` |
| A4 | Bericht wächst ohne Grenze | Höchstens 20 000 Zeichen, sechs Ursachen, je 60 Zeilen | `CrashReportTest.endlessCauseChainStaysShort` |

Grenze: Bei nativen Abstürzen und „App reagiert nicht“ steht nur die Tatsache mit Zeit im Bericht, keine neue
Aufrufliste. Eine ältere bleibt darunter stehen; ihre erste Zeile nennt Version und Zeit.
