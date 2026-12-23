package de.ctreitges.locuscraft.ui

import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import de.ctreitges.locuscraft.guide.Announcer
import de.ctreitges.locuscraft.help.HelpController
import de.ctreitges.locuscraft.help.HelpReader
import de.ctreitges.locuscraft.navigation.Announcement

/** Hilfe ohne Stimme: Nur mit ihr steht der Knopf „Hilfe dazu“ in den aufgeklappten Bereichen. */
internal fun silentHelp(): HelpController {
    val owner = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }
    val silent = object : Announcer {
        override fun say(announcements: List<Announcement>) = Unit
        override fun shutdown() = Unit
    }
    return HelpController(HelpReader(owner.lifecycle) { _, _ -> silent })
}
