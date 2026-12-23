package de.ctreitges.locuscraft.routing.files

/**
 * Wer einen Download gestartet hat, bei Offline-Routen und Höhendaten: Verlässt der Nutzer Planer oder Rundtour, endet
 * nur ihr eigener ([RoutingData.cancelOwn]). [AREA] ist die Schlange hinter „Daten für diese Gegend“.
 */
enum class DownloadOwner { SETTINGS, PLANNER, ROUND, AREA }
