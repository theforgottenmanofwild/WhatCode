package com.whatcode.settings.explorer

import com.whatcode.R
import com.whatcode.explorer.ExplorerOptions
import com.whatcode.explorer.logic.ExplorerFormat
import com.whatcode.explorer.logic.ExplorerSort
import com.whatcode.settings.TweakSettings
import com.whatcode.settings.Tweaks
import com.whatcode.ui.SettingsPage

/** Settings > Tools > File explorer > View: the layout of the list and what each row shows. */
class ExplorerViewActivity : SettingsPage("View") {

    private val options by lazy { ExplorerOptions(this) }

    override fun render() {
        content.removeAllViews()

        content.addView(sectionTitle(getString(R.string.set_b_ex_view_section_layout)))
        choices(ExplorerSort.Mode.values().toList(), options.mode, ::modeLabel) { options.setMode(it) }
        content.addView(muted(getString(R.string.set_b_ex_view_layout_note)))

        content.addView(sectionTitle(getString(R.string.set_b_ex_view_section_style)))
        choices(
            ExplorerOptions.RowStyle.values().toList(), options.rowStyle,
            { getString(if (it == ExplorerOptions.RowStyle.TREE) R.string.set_b_ex_view_style_tree else R.string.set_b_ex_view_style_classic) },
        ) { options.rowStyle = it }
        content.addView(muted(getString(R.string.set_b_ex_view_style_note)))

        content.addView(sectionTitle(getString(R.string.set_b_ex_view_section_height)))
        choices(ExplorerOptions.Density.values().toList(), options.density, { it.label }) { options.density = it }
        content.addView(muted(getString(R.string.set_b_ex_view_height_note)))

        content.addView(sectionTitle(getString(R.string.set_b_ex_view_section_tile)))
        choices(ExplorerOptions.TileSize.values().toList(), options.tileSize, { it.label }) { options.tileSize = it }
        content.addView(muted(getString(R.string.set_b_ex_view_tile_note)))

        content.addView(sectionTitle(getString(R.string.set_b_ex_view_section_under)))
        switchRow(getString(R.string.set_b_ex_view_show_size), options.showSize) { options.showSize = it }
        switchRow(getString(R.string.set_b_ex_view_show_date), options.showDate) {
            options.showDate = it
            render()
        }
        switchRow(
            getString(R.string.set_b_ex_view_folder_counts), options.folderCounts,
            note = getString(R.string.set_b_ex_view_folder_counts_note),
        ) { options.folderCounts = it }
        content.addView(muted(getString(R.string.set_b_ex_view_compact_note)))

        content.addView(sectionTitle(getString(R.string.set_b_ex_view_section_names)))
        switchRow(getString(R.string.set_b_ex_view_extensions), options.showExtensions, note = getString(R.string.set_b_ex_view_extensions_note)) { options.showExtensions = it }
        switchRow(getString(R.string.set_b_ex_view_file_icons), options.fileIcons, note = getString(R.string.set_b_ex_view_file_icons_note)) { options.fileIcons = it }

        val dates = options.showDate
        content.addView(sectionTitle(getString(R.string.set_b_ex_view_section_dates)))
        choices(ExplorerFormat.DateStyle.values().toList(), options.dateStyle, ::dateLabel, enabled = dates, why = getString(R.string.set_b_ex_view_why_date)) { options.dateStyle = it }
        content.addView(sectionTitle(getString(R.string.set_b_ex_view_section_time)))
        choices(ExplorerOptions.Clock.values().toList(), options.clock, { it.label }, enabled = dates, why = getString(R.string.set_b_ex_view_why_date)) { options.clock = it }

        content.addView(sectionTitle(getString(R.string.set_b_ex_view_section_sizes)))
        choices(listOf(false, true), options.decimalSizes, { if (it) getString(R.string.set_b_ex_view_size_1000) else getString(R.string.set_b_ex_view_size_1024) }) {
            options.decimalSizes = it
        }
        content.addView(muted(getString(R.string.set_b_ex_view_size_note)))

        content.addView(sectionTitle(getString(R.string.set_b_ex_view_section_advanced)))
        content.addView(muted(getString(R.string.set_b_ex_view_advanced_note)))
        tweakRows(Tweaks.Group.EXPLORER)

        defaultsSection(
            question = getString(R.string.set_b_ex_view_reset_question),
            done = getString(R.string.set_b_ex_view_reset_done),
        ) {
            options.resetView()
            TweakSettings(this).reset(Tweaks.Group.EXPLORER)
        }
    }

    private fun modeLabel(mode: ExplorerSort.Mode): String = when (mode) {
        ExplorerSort.Mode.DETAILED -> getString(R.string.set_b_ex_view_mode_detailed)
        ExplorerSort.Mode.COMPACT -> getString(R.string.set_b_ex_view_mode_compact)
        ExplorerSort.Mode.GRID -> getString(R.string.set_b_ex_view_mode_grid)
    }

    private fun dateLabel(style: ExplorerFormat.DateStyle): String = when (style) {
        ExplorerFormat.DateStyle.RELATIVE -> getString(R.string.set_b_ex_view_date_relative)
        ExplorerFormat.DateStyle.ABSOLUTE -> getString(R.string.set_b_ex_view_date_absolute)
    }
}
