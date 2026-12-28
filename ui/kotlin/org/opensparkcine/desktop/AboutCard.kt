package org.opensparkcine.desktop

// Credits and licences. The same facts are in NOTICE at the project root.

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.opencapture.monitorui.MonitorPalette
import com.opencapture.monitorui.MonitorTypography
import com.opencapture.monitorui.MonitorSettingsCard
import com.opencapture.monitorui.settings.MonitorSettingsInlineRow

/** GitHub logins from the contributor lists of both repositories, read on 2026-12-22. */
private val OPENCINE = listOf("erik-sutton95", "p-janik", "0047ol")
private val POCKET_CINE = listOf(
    "erik-sutton95", "p-janik", "muhammedaksam", "Mattufia", "KonradIT", "0047ol", "pingyen-captain",
)
private const val BOTS = "dependabot[bot], github-actions[bot]"

@Composable
internal fun AboutCard() {
    MonitorSettingsCard("About") {
        Entry("OpenSparkCine", "Created by cineMAGOWSKI.")
        Entry("Framework", "OpenCine by Erik Sutton. github.com/erik-sutton95/OpenCine")
        Entry("OpenCine contributors", OPENCINE.joinToString(", "))
        Entry("OpenPocketCine contributors", POCKET_CINE.joinToString(", "))
        Entry("Automated contributors", BOTS)
        Entry(
            "Licence",
            "OpenCine and OpenPocketCine: Apache License 2.0, Copyright 2026 Erik Sutton and their contributors.",
        )
        Entry(
            "Third-party",
            "Sora font, The Sora Project Authors (SIL OFL 1.1). Lucide icons, Lucide contributors (ISC; " +
                "Feather-derived glyphs MIT, Cole Bemis). Tabler-derived glyphs, Paweł Kuna (MIT).",
        )
        Entry("Trademarks", "Not affiliated with or endorsed by Pixboom. Names are used for identification only.")
    }
}

@Composable
private fun Entry(title: String, text: String) {
    MonitorSettingsInlineRow(title, stacked = true) {
        Text(text, color = MonitorPalette.muted, style = MonitorTypography.text(12f))
    }
}
