package dev.dtbo.core

/** Kernel identity and display capabilities read from one DTBO overlay entry. */
data class EntryProfile(
    val index: Int,
    val projectIds: List<Long>,
    val hwIds: List<Long>,
    val msmIds: List<Long>,
    val boardIds: List<Long>,
    val model: String,
    val panels: List<String>,
    val supportedPanels: List<String>,
    val supportedProfiles: List<String>,
)

data class EntryPick(
    val index: Int,
    val reason: String,
    val projectMatched: Boolean,
    val panelMatched: Boolean,
    val supportedProfiles: List<String>,
)

/**
 * Data-driven target recognition shared by the app. It reads each overlay's own root identity
 * (`oplus,project-id` may be a single cell or a list), its display panel nodes and their timing
 * children. It never assumes that entry #2 of an imported image is the same device as entry #2
 * of the running partition.
 */
object DtboCompatibility {
    private fun cells(p: FdtProperty?): List<Long> =
        p?.value?.takeIf { it.isNotEmpty() && it.size % 4 == 0 }?.u32s() ?: emptyList()

    fun profile(image: DtboImage, index: Int): EntryProfile? = profile(image, index, null)

    private fun profile(image: DtboImage, index: Int, cached: FdtBlob?): EntryProfile? = runCatching {
        val blob = cached ?: FdtBlob.parse(image.entries[index].dtBytes, keepOriginal = false)
        val root = blob.root
        val panels = DisplayInspector.panels(blob).map { it.name }.distinct()
        val supported = DisplayEditor.supportedPanels(blob)
        EntryProfile(
            index = index,
            projectIds = cells(root.prop("oplus,project-id")),
            hwIds = cells(root.prop("oplus,hw-id")),
            msmIds = cells(root.prop("qcom,msm-id")),
            boardIds = cells(root.prop("qcom,board-id")),
            model = root.stringProp("model") ?: "-",
            panels = panels,
            supportedPanels = supported,
            supportedProfiles = supported.mapNotNull { DisplayEditor.profileFor(it) },
        )
    }.getOrNull()

    private fun parseNumber(text: String?): Long? {
        val t = text?.trim()?.takeIf { it.isNotEmpty() && it != "-" } ?: return null
        return if (t.startsWith("0x", true)) t.substring(2).toLongOrNull(16) else t.toLongOrNull()
    }

    private fun parseIndices(text: String?): List<Int> =
        text.orEmpty().split(',', ':', ' ', '\n').mapNotNull { it.trim().toIntOrNull() }

    private fun hex(id: Long): String = "0x%x".format(id)

    /**
     * Pick the overlay this image would use on the running device when identities agree.
     * For an imported image whose projects do not match this phone, prefer the bootloader index
     * only when that entry carries a verified display profile; otherwise choose the first entry
     * with a verified profile and state that this is an offline edit of the imported file.
     * [blobs] may supply already parsed entries in image order. Missing entries are parsed on demand.
     */
    @JvmOverloads
    fun pick(
        image: DtboImage, runtimePrjname: String?, runtimeDtboIdx: String?, runtimePanel: String?,
        isRuntimePartition: Boolean = false, preferredHwIds: List<Long>? = null,
        blobs: List<FdtBlob>? = null,
    ): EntryPick {
        fun entryProfile(index: Int) = profile(image, index, blobs?.getOrNull(index))
        val valid = parseIndices(runtimeDtboIdx).firstOrNull { it in image.entries.indices }
        val runtimeProject = parseNumber(runtimePrjname)
        if (isRuntimePartition && valid != null) {
            val validProfile = entryProfile(valid)
            return EntryPick(
                valid, "本机当前槽 · ro.boot.dtbo_idx=$valid",
                projectMatched = runtimeProject != null && runtimeProject in (validProfile?.projectIds ?: emptyList()),
                panelMatched = runtimePanel != null && runtimePanel in (validProfile?.panels ?: emptyList()),
                supportedProfiles = validProfile?.supportedProfiles ?: emptyList(),
            )
        }

        val profiles = image.entries.indices.mapNotNull { entryProfile(it) }
        val projectMatches = if (runtimeProject == null) emptyList()
        else profiles.filter { runtimeProject in it.projectIds }
        if (projectMatches.isNotEmpty()) {
            val hwMatched: EntryProfile? = if (valid == null || projectMatches.none { it.index == valid }) {
                preferredHwIds?.takeIf { it.isNotEmpty() }?.let { ids -> projectMatches.firstOrNull { p -> p.hwIds.any { it in ids } } }
            } else null
            val chosen = projectMatches.firstOrNull { it.index == valid }
                ?: hwMatched
                ?: projectMatches.firstOrNull { it.panels.contains(runtimePanel) }
                ?: projectMatches.first()
            val reason = if (chosen.index == valid) "project-id ${hex(runtimeProject!!)} 命中 · ro.boot.dtbo_idx=${chosen.index}"
            else if (hwMatched != null) "project-id ${hex(runtimeProject!!)} 命中 · 按本机硬件变体取条目 #${chosen.index}（dtbo_idx=$runtimeDtboIdx 不在该项目候选，请核对真机 dtbo_idx）"
            else "project-id ${hex(runtimeProject!!)} 命中 · 候选中取条目 #${chosen.index}（请核对真机 dtbo_idx）"
            return EntryPick(
                chosen.index, reason, projectMatched = true,
                panelMatched = runtimePanel != null && runtimePanel in chosen.panels,
                supportedProfiles = chosen.supportedProfiles,
            )
        }

        val panelMatches = profiles.filter { runtimePanel != null && runtimePanel in it.panels }
        if (panelMatches.isNotEmpty()) {
            val chosen = panelMatches.firstOrNull { it.index == valid } ?: panelMatches.first()
            return EntryPick(
                chosen.index, "离线镜像 · 按面板 ${DisplayEditor.profileFor(runtimePanel) ?: runtimePanel} 命中条目 #${chosen.index}（镜像项目与本机不同）",
                projectMatched = false, panelMatched = true, supportedProfiles = chosen.supportedProfiles,
            )
        }

        val supported = profiles.filter { it.supportedPanels.isNotEmpty() }
        if (supported.isNotEmpty()) {
            val chosen = supported.firstOrNull { it.index == valid } ?: supported.first()
            val labels = chosen.supportedProfiles.joinToString("/")
            val projectText = runtimeProject?.let { hex(it) } ?: "未知"
            val via = if (chosen.index == valid) "ro.boot.dtbo_idx=${chosen.index}" else "首个可修改条目"
            return EntryPick(
                chosen.index, "离线镜像 · $via · $labels · 本机项目 $projectText 不在此镜像，仅修改该文件",
                projectMatched = false, panelMatched = false, supportedProfiles = chosen.supportedProfiles,
            )
        }

        if (valid != null) return EntryPick(valid, "ro.boot.dtbo_idx=$valid · 未识别到已适配面板", false, false, emptyList())
        return EntryPick(0, "未找到匹配项目或已适配面板，取条目 #0（请核对）", false, false, emptyList())
    }
}
