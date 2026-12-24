package app.medifiche.labs

/**
 * Remet en lignes les morceaux de texte d'une page, d'après leur position : un compte rendu de laboratoire est un tableau,
 * et l'ordre du texte dans un PDF n'est pas toujours celui que l'on voit.
 */
object TextLayout {
    /** [x], [y] : coin bas gauche (y vers le bas) ; [h] : hauteur du caractère. */
    class Piece(val text: String, val x: Float, val y: Float, val w: Float, val h: Float)

    fun lines(pieces: List<Piece>): List<String> = rows(pieces).map { it.text }

    /** Une ligne et sa hauteur dans la page. */
    class Row(val text: String, val top: Float, val bottom: Float, val left: Float, val right: Float)

    fun rows(pieces: List<Piece>): List<Row> {
        if (pieces.isEmpty()) return emptyList()
        val rows = ArrayList<MutableList<Piece>>()
        for (p in pieces.filter { it.text.isNotEmpty() }.sortedWith(compareBy({ it.y }, { it.x }))) {
            // Même ligne si le bas du texte tombe à moins d'une demi-hauteur (petits caractères et exposants compris)
            val row = rows.asReversed().take(3).firstOrNull { r -> kotlin.math.abs(r[0].y - p.y) <= maxOf(r[0].h, p.h) * 0.45f }
            if (row != null) row += p else rows += mutableListOf(p)
        }
        return rows.map { r -> Row(join(r), r.minOf { it.y - it.h }, r.maxOf { it.y }, r.minOf { it.x }, r.maxOf { it.x + it.w }) }.filter { it.text.isNotBlank() }
    }

    private fun join(row: MutableList<Piece>): String {
        row.sortBy { it.x }
        val out = StringBuilder()
        var end = 0f
        var last: Piece? = null
        for (p in row) {
            val prev = last
            // Gras simulé : la même lettre dessinée deux fois presque au même endroit
            if (prev != null && prev.text == p.text && p.x - prev.x < minOf(prev.w, p.w) * 0.35f) continue
            if (prev != null) {
                val gap = p.x - end
                val size = maxOf(prev.h, p.h)
                if (gap > size * 1.3f) out.append('\t')
                else if (gap > size * 0.18f && !out.endsWith(" ") && !p.text.startsWith(" ")) out.append(' ')
            }
            out.append(p.text)
            end = maxOf(if (prev == null) p.x else end, p.x + p.w)
            last = p
        }
        return out.toString().replace(Regex("[ \\u00A0]*\\t[ \\u00A0\\t]*"), "\t").trim()
    }
}
