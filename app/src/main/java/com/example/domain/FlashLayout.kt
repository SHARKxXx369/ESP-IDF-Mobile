package com.example.domain

/** Checks a set of flash segments before anything is erased or written. */
object FlashLayout {
    private const val SECTOR = 0x1000L

    data class Region(val label: String, val offset: Long, val size: Long)

    /** Returns a description of the first problem, or null if the layout is safe to write. */
    fun problem(regions: List<Region>, flashSizeBytes: Long?): String? {
        for (r in regions) {
            if (r.offset < 0 || r.offset > 0xFFFFFFFFL) return "${r.label}: offset out of range."
            if (r.offset % SECTOR != 0L) return "${r.label}: offset must be a multiple of 0x1000."
            if (r.size <= 0) return "${r.label}: file is empty."
            if (flashSizeBytes != null && r.offset + r.size > flashSizeBytes) {
                return "${r.label}: does not fit in the ${flashSizeBytes / (1024 * 1024)} MB flash."
            }
        }
        // Erasing works on whole sectors, so compare sector-rounded ends.
        val sorted = regions.sortedBy { it.offset }
        for (i in 1 until sorted.size) {
            val prev = sorted[i - 1]
            val prevEnd = (prev.offset + prev.size + SECTOR - 1) / SECTOR * SECTOR
            if (sorted[i].offset < prevEnd) return "${prev.label} overlaps ${sorted[i].label}."
        }
        return null
    }
}
