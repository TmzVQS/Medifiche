package app.medifiche.labs

import java.util.BitSet

/**
 * Prépare une image de compte rendu pour la reconnaissance de caractères : éclairage égalisé (ombre d'une photo) et
 * pointillés effacés (« Ferritine ........ 9 »), qui font perdre le nom de l'analyse. Pur Kotlin, sur des niveaux de gris.
 */
object ImageClean {
    /** [g] : niveaux de gris (0 à 255), un octet par point, modifiés sur place : une page entière ne prend qu'une dizaine de Mo. */
    fun clean(g: ByteArray, w: Int, h: Int) {
        val ink = BitSet(w * h)
        level(g, ink, w, h)
        eraseLeaders(g, ink, w, h)
    }

    /** Éclairage égalisé seulement : sur une boîte, effacer les suites de points abîmerait les lettres imprimées en pointillés. */
    fun level(g: ByteArray, w: Int, h: Int) = level(g, BitSet(w * h), w, h)

    /** Divise par la clarté moyenne autour de chaque point ; [ink] : points nettement plus sombres que leur voisinage. */
    private fun level(g: ByteArray, ink: BitSet, w: Int, h: Int) {
        val r = (maxOf(w, h) / 60).coerceAtLeast(8)
        val col = IntArray(w)
        // Lignes d'origine déjà réécrites, encore utiles à la moyenne : seulement les r + 2 dernières
        val ring = ByteArray((r + 2) * w)
        for (y in 0 until minOf(r, h)) for (x in 0 until w) col[x] += g[y * w + x].toInt() and 255
        for (y in 0 until h) {
            if (y + r < h) for (x in 0 until w) col[x] += g[(y + r) * w + x].toInt() and 255
            if (y - r - 1 >= 0) { val at = (y - r - 1) % (r + 2) * w; for (x in 0 until w) col[x] -= ring[at + x].toInt() and 255 }
            System.arraycopy(g, y * w, ring, y % (r + 2) * w, w)
            val rows = minOf(h - 1, y + r) - maxOf(0, y - r) + 1
            var sum = 0L
            for (x in 0 until minOf(r, w)) sum += col[x]
            for (x in 0 until w) {
                if (x + r < w) sum += col[x + r]
                if (x - r - 1 >= 0) sum -= col[x - r - 1]
                val n = rows * (minOf(w - 1, x + r) - maxOf(0, x - r) + 1)
                val mean = (sum / n).toInt().coerceAtLeast(1)
                val i = y * w + x
                val v = g[i].toInt() and 255
                if (v * 100 < mean * 82) ink.set(i)
                // Le papier devient blanc, l'encre garde son dégradé
                g[i] = (v * 250 / mean).coerceAtMost(255).toByte()
            }
        }
    }

    /** Efface les suites d'au moins 4 petits points alignés et régulièrement espacés. */
    private fun eraseLeaders(g: ByteArray, ink: BitSet, w: Int, h: Int) {
        val max = (maxOf(w, h) / 320).coerceIn(4, 14)
        val dots = ArrayList<IntArray>()
        val stack = IntArray(max * max + 8)
        val todo = ink.clone() as BitSet
        var start = -1
        while (true) {
            start = todo.nextSetBit(start + 1)
            if (start < 0) break
            // Remplissage : au-delà d'un petit point, la tache est abandonnée (ses voisins aussi, elle est déjà effacée de « todo »)
            var x0 = w; var x1 = 0; var y0 = h; var y1 = 0
            var top = 0; var small = true
            stack[top++] = start; todo[start] = false
            while (top > 0) {
                val i = stack[--top]; val x = i % w; val y = i / w
                if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
                if (x1 - x0 >= max || y1 - y0 >= max) { small = false; break }
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = x + dx; val ny = y + dy
                    if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
                    val j = ny * w + nx
                    if (todo[j]) { if (top == stack.size) { small = false } else { todo[j] = false; stack[top++] = j } }
                }
                if (!small) break
            }
            if (small && isolated(ink, w, h, x0, y0, x1, y1)) dots += intArrayOf(x0, y0, x1, y1)
        }
        dots.sortWith(compareBy({ it[0] }, { it[1] }))
        val used = BooleanArray(dots.size)
        val gap = max * 5
        for (s in dots.indices) {
            if (used[s]) continue
            val chain = arrayListOf(s)
            var k = s + 1
            while (k < dots.size) {
                val a = dots[chain.last()]; val b = dots[k]
                if (b[0] - a[2] > gap) break
                if (!used[k] && b[0] > a[2] && kotlin.math.abs(b[3] - a[3]) <= maxOf(2, max / 3)) chain += k
                k++
            }
            if (chain.size < 4) continue
            for (c in chain) {
                used[c] = true
                val d = dots[c]
                for (y in maxOf(0, d[1] - 2)..minOf(h - 1, d[3] + 2)) for (x in maxOf(0, d[0] - 2)..minOf(w - 1, d[2] + 2)) g[y * w + x] = -1
            }
        }
    }

    /** Aucune encre juste autour : un point tout seul, pas un morceau de lettre abandonnée. */
    private fun isolated(ink: BitSet, w: Int, h: Int, x0: Int, y0: Int, x1: Int, y1: Int): Boolean {
        for (x in maxOf(0, x0 - 1)..minOf(w - 1, x1 + 1)) { if (y0 > 0 && ink[(y0 - 1) * w + x]) return false; if (y1 < h - 1 && ink[(y1 + 1) * w + x]) return false }
        for (y in maxOf(0, y0 - 1)..minOf(h - 1, y1 + 1)) { if (x0 > 0 && ink[y * w + x0 - 1]) return false; if (x1 < w - 1 && ink[y * w + x1 + 1]) return false }
        return true
    }
}
