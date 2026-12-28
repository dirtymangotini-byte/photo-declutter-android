package com.mangotini.declutter.update

import android.content.Context

data class ChangelogSection(val title: String, val items: List<String>)

data class ChangelogEntry(
    val version: String,
    val date: String,
    val sections: List<ChangelogSection>,
)

object Changelog {
    const val ASSET_NAME = "CHANGELOG.md"

    fun loadBundled(context: Context): List<ChangelogEntry> {
        val text = runCatching {
            context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
        }.getOrDefault("")
        return parse(text)
    }

    /** Reads the simple format used in this repo: "## version - date", "### heading", "- item". */
    fun parse(markdown: String): List<ChangelogEntry> {
        val entries = ArrayList<ChangelogEntry>()
        var version: String? = null
        var date = ""
        val sections = ArrayList<Pair<String, MutableList<String>>>()
        var currentSection: MutableList<String>? = null

        fun finish() {
            val v = version ?: return
            entries.add(
                ChangelogEntry(
                    version = v,
                    date = date,
                    sections = sections.map { (title, items) -> ChangelogSection(title, items.toList()) },
                ),
            )
            sections.clear()
            currentSection = null
        }

        for (rawLine in markdown.lineSequence()) {
            val line = rawLine.trim()
            val versionMatch = Regex("^##\\s+v?([0-9][^\\s]*)\\s*(?:-\\s*(.*))?$").find(line)
            when {
                versionMatch != null -> {
                    finish()
                    version = versionMatch.groupValues[1]
                    date = versionMatch.groupValues[2].orEmpty()
                }
                line.startsWith("### ") && version != null -> {
                    val list = mutableListOf<String>()
                    sections.add(line.removePrefix("### ").trim() to list)
                    currentSection = list
                }
                line.startsWith("- ") && version != null -> {
                    if (currentSection == null) {
                        val list = mutableListOf<String>()
                        sections.add("Changes" to list)
                        currentSection = list
                    }
                    currentSection?.add(line.removePrefix("- ").trim())
                }
            }
        }
        finish()
        return entries
    }
}
