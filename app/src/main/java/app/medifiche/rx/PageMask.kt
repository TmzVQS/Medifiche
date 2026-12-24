package app.medifiche.rx

/** Repère la table autour d'une feuille photographiée. Pur Kotlin, sur une petite image en niveaux de gris. */
object PageMask {
    /**
     * Points hors de la feuille, ou null si on ne la distingue pas nettement. La recherche part des bords de la photo et s'arrête au papier :
     * elle ne peut pas effacer un texte entouré de blanc. Dans le doute, rien n'est effacé.
     */
    fun outside(g: ByteArray, w: Int, h: Int): BooleanArray? {
        fun v(i: Int) = g[i].toInt() and 255
        // Le papier : clarté des zones claires au milieu de la photo
        val middle = ArrayList<Int>()
        for (y in h / 4 until h * 3 / 4 step 2) for (x in w / 4 until w * 3 / 4 step 2) middle += v(y * w + x)
        middle.sort()
        val paper = middle[middle.size * 3 / 4]
        val limit = paper * 62 / 100
        val out = BooleanArray(w * h); val stack = IntArray(w * h); var top = 0; var n = 0; var sum = 0L
        fun add(i: Int) { if (!out[i] && v(i) < limit) { out[i] = true; stack[top++] = i; n++; sum += v(i) } }
        for (x in 0 until w) { add(x); add((h - 1) * w + x) }
        for (y in 0 until h) { add(y * w); add(y * w + w - 1) }
        while (top > 0) {
            val i = stack[--top]; val x = i % w; val y = i / w
            if (x > 0) add(i - 1); if (x < w - 1) add(i + 1); if (y > 0) add(i - w); if (y < h - 1) add(i + w)
        }
        // Une vraie table se voit : au moins 1 % de la photo, et la feuille en garde l'essentiel
        if (n < w * h / 100 || n > w * h * 6 / 10) return null
        // Marge : le bord flou de la feuille
        val m = 3; val wide = out.copyOf()
        for (y in 0 until h) for (x in 0 until w) if (out[y * w + x])
            for (dy in -m..m) for (dx in -m..m) { val a = x + dx; val b = y + dy; if (a in 0 until w && b in 0 until h) wide[b * w + a] = true }
        return wide
    }
}
