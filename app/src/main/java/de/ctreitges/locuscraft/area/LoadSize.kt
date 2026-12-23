package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.elevation.DemTile

/** Größe vor dem Laden in Byte: bekannt ([minBytes] = [maxBytes]) oder nur ungefähr. */
data class LoadSize(val minBytes: Long, val maxBytes: Long) {
    constructor(bytes: Long) : this(bytes, bytes)

    operator fun plus(other: LoadSize) = LoadSize(minBytes + other.minBytes, maxBytes + other.maxBytes)

    companion object {
        val NONE = LoadSize(0)
    }
}

/** Eingebaute Größen: Beim Öffnen des Blatts geht nichts ins Netz. */
object AreaSizes {
    /** Dateigrößen auf brouter.de am 22.12.2026, Mitteleuropa. */
    private val ROUTING = mapOf(
        "E0_N45" to 128_959_662L, "E0_N50" to 79_485_035L, "E0_N55" to 40_463L,
        "E5_N45" to 254_655_971L, "E5_N50" to 182_938_623L, "E5_N55" to 33_798_440L,
        "E10_N45" to 200_137_953L, "E10_N50" to 125_807_560L, "E10_N55" to 65_445_695L,
        "E15_N45" to 131_155_217L, "E15_N50" to 91_048_685L, "E15_N55" to 28_130_004L,
    )
    private val ROUTING_UNKNOWN = LoadSize(100_000_000, 450_000_000)
    private val ELEVATION = LoadSize(5_000_000, 10_000_000)

    fun routing(tiles: List<String>): LoadSize = tiles.fold(LoadSize.NONE) { sum, tile -> sum + (ROUTING[tile]?.let(::LoadSize) ?: ROUTING_UNKNOWN) }

    /** Höhendaten kommen gepackt an. */
    fun elevation(areas: List<String>): LoadSize = areas.fold(LoadSize.NONE) { sum, _ -> sum + ELEVATION }

    /** Platz für die entpackten Höhendaten. */
    fun elevationOnPhone(areas: List<String>): Long = areas.size * DemTile.HGT_BYTES
}
