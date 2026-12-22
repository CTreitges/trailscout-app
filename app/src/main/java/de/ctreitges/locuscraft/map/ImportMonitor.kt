package de.ctreitges.locuscraft.map

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/**
 * Wie weit ein Kartenimport ist: gelesene Bytes der gewählten Datei (bei einer ZIP die gepackten) und ihre Größe laut
 * Dateianbieter. Die Größe ist eine fremde Angabe: null, wenn sie fehlt oder schon mehr gelesen ist.
 */
data class ImportProgress(val readBytes: Long = 0, val totalBytes: Long? = null, val cancelling: Boolean = false) {
    /** 0 bis 100, null ohne bekannte Größe. */
    val percent: Int? get() = totalBytes?.takeIf { it > 0 && readBytes <= it }?.let { (readBytes.toDouble() / it * 100).toInt() }
}

/** „Abbrechen“ beim Import; die Importer räumen ihre Zwischendateien weg und melden [MapImportError.CANCELLED]. */
class ImportCancelled : IOException("Import abgebrochen")

/** Zählt die gelesenen Bytes eines Imports für [onRead] und bricht ihn beim nächsten Lesen nach [cancel] ab. */
class ImportMonitor(private val onRead: (readBytes: Long, totalBytes: Long?) -> Unit = { _, _ -> }) {
    @Volatile private var cancelled = false

    fun cancel() {
        cancelled = true
    }

    /** [totalBytes] = Dateigröße laut Anbieter; 0 und kleiner gilt als unbekannt. */
    fun watch(input: InputStream, totalBytes: Long?): InputStream = object : FilterInputStream(input) {
        private val total = totalBytes?.takeIf { it > 0 }
        private var count = 0L
        private var reported = 0L

        init {
            onRead(0, total)
        }

        override fun read(): Int {
            checkCancelled()
            return super.read().also { if (it >= 0) add(1) }
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            checkCancelled()
            return super.read(b, off, len).also { if (it > 0) add(it) }
        }

        private fun checkCancelled() {
            if (cancelled) throw ImportCancelled()
        }

        private fun add(bytes: Int) {
            count += bytes
            if (count - reported >= REPORT_BYTES || count == total) {
                reported = count
                onRead(count, total)
            }
        }
    }

    companion object {
        /** So oft meldet der Import höchstens: bei 2 GB rund 500-mal. */
        const val REPORT_BYTES = 4L * 1_000_000
    }
}
