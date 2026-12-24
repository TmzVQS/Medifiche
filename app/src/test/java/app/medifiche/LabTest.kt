package app.medifiche

import app.medifiche.labs.Catalog
import app.medifiche.labs.ImageClean
import app.medifiche.labs.Lab
import app.medifiche.labs.LabCompare
import app.medifiche.labs.LabCompare.Verdict
import app.medifiche.labs.LabParser
import app.medifiche.labs.LabValue
import app.medifiche.labs.State
import app.medifiche.labs.Units
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LabTest {
    private val today = LocalDate.of(2026, 12, 24)
    private fun parse(s: String) = LabParser.parse(s.trimIndent().replace("|", "\t"), today)
    private fun LabParser.Result.v(code: String) = values.firstOrNull { it.code == code } ?: error("$code absent de ${values.map { it.code }}")
    private fun check(r: LabParser.Result, code: String, value: Double, unit: String, low: Double?, high: Double?, op: String = "") {
        val v = r.v(code)
        assertEquals(code, value, v.value, 1e-9); assertEquals(code, unit, v.unit); assertEquals(code, op, v.op)
        assertEquals(code, low, v.low); assertEquals(code, high, v.high)
    }

    @Test fun units() {
        for ((raw, want) in listOf("10^9/L" to "G/L", "10⁹/L" to "G/L", "Giga/L" to "G/L", "10³/mm³" to "G/L", "10*12/L" to "T/L", "10^6/mm3" to "T/L", "M/mm3" to "T/L",
            "Téra/L" to "T/L", "g/100 mL" to "g/dL", "g/100ml" to "g/dL", "ng/mL" to "µg/L", "pg/mL" to "ng/L", "μmol/L" to "µmol/L", "umol/L" to "µmol/L", "µUI/mL" to "mUI/L",
            "mUI/L" to "mUI/L", "U/L" to "UI/L", "UI/L" to "UI/L", "mL/min/1,73m²" to "mL/min", "mL/min/1.73 m2" to "mL/min", "µ3" to "fL", "fl" to "fL", "g/L" to "g/L", "G/L" to "G/L",
            "/mm3" to "/mm3", "mEq/L" to "mmol/L", "mmol/mol" to "mmol/mol", "%" to "%", "mm" to "mm")) {
            assertEquals(raw, raw, Regex(Units.PATTERN).matchAt(raw, 0)?.value)
            assertEquals(raw, want, Units.norm(raw))
        }
        // Un mot n'est pas une unité
        for (w in listOf("selon", "sang", "mmHg", "pgx")) assertNull(w, Regex(Units.PATTERN).matchAt(w, 0))
    }

    /** Présentation la plus courante : nom, résultat, unité, valeurs de référence, résultat précédent. */
    @Test fun classicTable() {
        val r = parse("""
            BIOGROUP - Laboratoire de biologie médicale des Alpes
            Mme DUPONT Camille        Née le 14/05/1988 (37 ans)
            Prélevé le 12/03/2026 à 08h15     Edité le 13/03/2026
            Prescrit par Dr MARTIN
            HEMATOLOGIE
            |Résultats|Valeurs de référence|Antériorités
            ||||10/03/2025
            Hématies|4,85 T/L|4,28 à 5,79|4,90
            Hémoglobine|14,6 g/dL|13,4 à 16,7|14,9
            Hématocrite|43,2 %|39,2 à 48,6|44,0
            V.G.M.|89,1 fL|78,0 à 98,0|89,8
            T.C.M.H.|30,1 pg|26,0 à 34,0
            C.C.M.H.|33,8 g/dL|31,0 à 36,5
            Leucocytes|6,45 G/L|4,05 à 11,00|7,12
            Polynucléaires neutrophiles|56,3 %|3,63 G/L|1,80 à 7,50|4,01
            Polynucléaires éosinophiles|2,1 %|0,14 G/L|< 0,60
            Basophiles|0,6 %|0,04 G/L|< 0,20
            Lymphocytes|33,0 %|2,13 G/L|1,00 à 4,00
            Monocytes|8,0 %|0,52 G/L|0,20 à 1,00
            Plaquettes|245 000 /mm3|150 000 à 400 000|251 000
            BIOCHIMIE
            Glycémie à jeun|0,92 g/L|0,74 à 1,06|0,95
            |5,11 mmol/L|4,11 à 5,89|5,27
            Cholestérol total|2,12 g/L|< 2,00|1,98
            Cholestérol HDL|0,55 g/L|> 0,40
            Cholestérol LDL calculé|1,34 g/L
            LDL < 1,16 g/L si risque cardiovasculaire modéré
            Triglycérides|1,15 g/L|< 1,50
            Protéine C réactive (CRP)|< 4,0 mg/L|< 5,0
            TSH ultrasensible|2,350 mUI/L|0,270 à 4,200
        """)
        assertEquals(LocalDate.of(2026, 3, 12), r.date)
        assertEquals(LocalDate.of(1988, 5, 14), r.birth)
        assertEquals("Biogroup", r.lab)
        check(r, "rbc", 4.85, "T/L", 4.28, 5.79); check(r, "hb", 14.6, "g/dL", 13.4, 16.7); check(r, "ht", 43.2, "%", 39.2, 48.6)
        check(r, "mcv", 89.1, "fL", 78.0, 98.0); check(r, "mch", 30.1, "pg", 26.0, 34.0); check(r, "mchc", 33.8, "g/dL", 31.0, 36.5)
        check(r, "wbc", 6.45, "G/L", 4.05, 11.0); check(r, "neut", 3.63, "G/L", 1.8, 7.5); check(r, "eos", 0.14, "G/L", null, 0.6)
        check(r, "baso", 0.04, "G/L", null, 0.2); check(r, "lymph", 2.13, "G/L", 1.0, 4.0); check(r, "mono", 0.52, "G/L", 0.2, 1.0)
        check(r, "plt", 245000.0, "/mm3", 150000.0, 400000.0)
        check(r, "glucose", 0.92, "g/L", 0.74, 1.06); check(r, "chol", 2.12, "g/L", null, 2.0); check(r, "hdl", 0.55, "g/L", 0.4, null)
        check(r, "ldl", 1.34, "g/L", null, null); check(r, "tg", 1.15, "g/L", null, 1.5)
        check(r, "crp", 4.0, "mg/L", null, 5.0, "<"); check(r, "tsh", 2.35, "mUI/L", 0.27, 4.2)
        assertEquals("aucune ligne en trop : ${r.values.map { it.code }}", 20, r.values.size)
        assertTrue(r.values.none { it.doubtful })
        assertEquals(State.HIGH, r.v("chol").state); assertEquals(State.IN, r.v("crp").state); assertNull(r.v("ldl").state)
    }

    /** Méthode sous le nom, résultat à la ligne ; bornes entre parenthèses ; deux unités sur la même ligne. */
    @Test fun nameThenValueBelow() {
        val r = parse("""
            LABORATOIRE DES TROIS RIVIERES
            Date de naissance : 02/09/1950     Sexe : M
            Dossier n° 2603150042 du 15 mars 2026
            GLYCEMIE A JEUN
            (Hexokinase - Roche Cobas 8000)
            |1,28 g/L|(0,74-1,06)|1,19
            |7,10 mmol/L|(4,11-5,89)
            Créatinine (méthode enzymatique) :|104 µmol/L|(59 - 104)|soit 11,8 mg/L|(6,7 - 11,8)
            D.F.G. estimé (CKD-EPI 2009) :|62 mL/min/1,73m²|(Supérieur à 60)
            Interprétation du DFG : de 60 à 89 mL/min : insuffisance rénale légère
            Hémoglobine glyquée (HbA1c)
            HPLC
            6,9 %|(4,0 - 6,0)
            52 mmol/mol
            ASAT (TGO) :|24 U/L|(Inf. à 40)
            ALAT (TGP) :|31 U/L|(Inf. à 41)
            Gamma GT|58 UI/L|10 - 71
            Vitamine D (25-OH D2 + D3)|22,4 ng/mL|30,0 - 100,0
            Vitamine B12 312 pg/mL 197 - 771
            T4 libre|15,2 pmol/L|12,0 à 22,0
            Potassium|4,1 mmol/L|3,5 - 5,1
            INR|1,02
            CA 19-9|12,3 U/mL|< 37,0
        """)
        assertEquals(LocalDate.of(2026, 3, 15), r.date)
        assertEquals("LABORATOIRE DES TROIS RIVIERES", r.lab)
        check(r, "glucose", 1.28, "g/L", 0.74, 1.06); check(r, "creat", 104.0, "µmol/L", 59.0, 104.0); check(r, "egfr", 62.0, "mL/min", 60.0, null)
        check(r, "hba1c", 6.9, "%", 4.0, 6.0); check(r, "ast", 24.0, "UI/L", null, 40.0); check(r, "alt", 31.0, "UI/L", null, 41.0)
        check(r, "ggt", 58.0, "UI/L", 10.0, 71.0); check(r, "vitd", 22.4, "µg/L", 30.0, 100.0); check(r, "b12", 312.0, "ng/L", 197.0, 771.0)
        check(r, "ft4", 15.2, "pmol/L", 12.0, 22.0); check(r, "k", 4.1, "mmol/L", 3.5, 5.1); check(r, "inr", 1.02, "", null, null)
        val ca = r.values.single { it.code.startsWith("x:") }
        assertEquals("Ca 19-9", ca.name); assertEquals(12.3, ca.value, 1e-9); assertEquals(37.0, ca.high!!, 1e-9)
        assertEquals(13, r.values.size)
    }

    /** Dans les urines, « glucose » et « leucocytes » ne doivent pas remplacer ceux du sang. */
    @Test fun urineIsNotBlood() {
        val r = parse("""
            Prélèvement du 03/02/2026
            EXAMEN CYTOBACTERIOLOGIQUE DES URINES
            Leucocytes|3 000 /mL
            Hématies|< 1 000 /mL
            BIOCHIMIE URINAIRE
            Glucose|0,10 g/L|< 0,15
            Créatinine urinaire|8 200 µmol/L|3 000 - 20 000
            Microalbuminurie|12 mg/L|< 20
            BIOCHIMIE SANGUINE
            Glucose|0,99 g/L|0,74 - 1,06
        """)
        check(r, "glucose", 0.99, "g/L", 0.74, 1.06); check(r, "ualb", 12.0, "mg/L", null, 20.0)
        assertEquals(setOf("glucose", "ualb"), r.values.map { it.code }.toSet())
    }

    @Test fun unitInItsOwnColumn() {
        val r = parse("""
            Ferritine|38|15 - 150|ng/mL
            Leucocytes|6,2|4,0 - 10,0|10^9/L
            Sodium|140|136 - 145|mmol/L
        """)
        check(r, "ferritin", 38.0, "µg/L", 15.0, 150.0); check(r, "wbc", 6.2, "G/L", 4.0, 10.0); check(r, "na", 140.0, "mmol/L", 136.0, 145.0)
        assertNull(r.date)
    }

    @Test fun aliasesDoNotCollide() {
        fun code(s: String) = Catalog.find(Catalog.flat(s))?.first?.code
        assertEquals("ferritin", code("Ferritine")); assertEquals("iron", code("Fer sérique")); assertEquals("crp", code("Protéine C réactive"))
        assertEquals("protein", code("Protéines totales")); assertEquals("nonhdl", code("Cholestérol non-HDL")); assertEquals("hdl", code("HDL-Cholestérol"))
        assertEquals("tp", code("Taux de prothrombine")); assertEquals("tsat", code("Coefficient de saturation de la transferrine")); assertEquals("cac", code("Calcium corrigé"))
        assertEquals("hba1c", code("Hémoglobine glyquée")); assertEquals("hb", code("Hémoglobine")); assertEquals("mpv", code("V.P.M.")); assertEquals("egfr", code("Clairance de la créatinine"))
        assertEquals("uacr", code("Rapport albumine/créatinine")); assertEquals("mcv", code("Volume globulaire moyen")); assertEquals("bilic", code("Bilirubine conjuguée"))
        assertNull(code("Kinésithérapie")); assertNull(code("Commentaire")); assertNull(code("Naissance"))
        // Chaque nom du catalogue retrouve sa propre analyse
        for (a in Catalog.all) for (n in a.aliases) assertEquals(n, a.code, code(n))
        assertEquals(Catalog.all.size, Catalog.all.map { it.code }.distinct().size)
    }

    @Test fun whoseReport() {
        data class P(val name: String, val birth: LocalDate?)
        val camille = P("Camille", LocalDate.of(1988, 5, 14)); val leo = P("Léo", LocalDate.of(2019, 9, 2)); val anne = P("Anne", null)
        fun who(t: String) = LabParser.whose(LabParser.parse(t, today), listOf(camille, leo, anne), { it.name }, { it.birth })
        assertEquals(camille, who("M. X Né le 14/05/1988")); assertEquals(leo, who("Enfant DUPONT LEO")); assertEquals(anne, who("Mme DURAND Anne née le 01/01/1950"))
        assertNull(who("DUPONT Camille née le 01/01/1990")); assertNull(who("rien"))
    }

    private fun lab(id: Long, d: LocalDate, vararg v: LabValue) = Lab(id, 1, d, values = v.toList())
    private fun va(code: String, v: Double, unit: String, lo: Double?, hi: Double?, op: String = "") = LabValue(code = code, name = code, value = v, op = op, unit = unit, low = lo, high = hi)

    @Test fun compareTwoReports() {
        val a = lab(1, LocalDate.of(2025, 3, 10), va("chol", 2.5, "g/L", null, 2.0), va("ferritin", 8.0, "µg/L", 15.0, 150.0), va("glucose", 0.95, "g/L", 0.74, 1.06),
            va("creat", 9.0, "mg/L", 6.7, 11.8), va("alt", 60.0, "UI/L", null, 41.0), va("crp", 4.0, "mg/L", null, 5.0, "<"), va("tsh", 5.0, "mUI/L", 0.27, 4.2), va("ldl", 1.5, "g/L", null, null))
        val b = lab(2, LocalDate.of(2026, 3, 12), va("chol", 5.0, "mmol/L", null, 5.17), va("ferritin", 12.0, "µg/L", 15.0, 150.0), va("glucose", 1.20, "g/L", 0.74, 1.06),
            va("creat", 80.0, "µmol/L", 59.0, 104.0), va("alt", 66.0, "UI/L", null, 41.0), va("crp", 4.0, "mg/L", null, 5.0, "<"), va("tsh", 12.0, "mUI/L", 0.27, 4.2), va("ldl", 1.2, "g/L", null, null),
            va("hb", 14.0, "g/dL", 12.0, 16.0))
        val r = LabCompare.compare(a, b)
        fun v(c: String) = r.rows.first { it.code == c }
        assertEquals(Verdict.BACK_IN, v("chol").verdict)
        assertEquals(1.93, v("chol").b.value, 0.01) // mmol/L ramenés en g/L
        assertEquals(Verdict.CLOSER, v("ferritin").verdict); assertEquals(Verdict.OUT, v("glucose").verdict)
        assertEquals(Verdict.SAME_IN, v("creat").verdict); assertTrue(v("creat").small) // 9,0 mg/L = 79,6 µmol/L
        assertEquals(Verdict.SAME_OUT, v("alt").verdict) // 10 % d'écart : rien de vrai
        assertEquals(Verdict.SAME_IN, v("crp").verdict); assertNull(v("crp").percent)
        assertEquals(Verdict.FARTHER, v("tsh").verdict); assertEquals(Verdict.UNKNOWN, v("ldl").verdict)
        assertEquals(listOf("hb"), r.onlyAfter.map { it.code })
        assertEquals(2, r.better.size); assertEquals(2, r.worse.size); assertEquals(4, r.stable.size)
    }

    @Test fun differentUnitsAreNeverMixed() {
        assertNull(LabCompare.row(va("x:ca 125", 10.0, "kUI/L", null, 35.0), va("x:ca 125", 10.0, "µg/L", null, 35.0)))
        assertNull(LabCompare.row(va("tsh", 1.0, "g/L", null, null), va("tsh", 1.0, "mUI/L", null, null)))
        assertEquals(6.9, Catalog["hba1c"]!!.toCanonical(52.0, "mmol/mol")!!, 0.03)
        assertTrue(va("hb", 142.0, "g/dL", 13.0, 17.0).doubtful) // virgule perdue à la lecture d'une photo
    }

    @Test fun yearBefore() {
        val now = lab(5, LocalDate.of(2026, 3, 12))
        val all = listOf(now, lab(1, LocalDate.of(2025, 4, 1)), lab(2, LocalDate.of(2025, 11, 1)), lab(3, LocalDate.of(2023, 3, 1)))
        assertEquals(1L, LabCompare.yearBefore(all, now)!!.id); assertEquals(2L, LabCompare.previous(all, now)!!.id)
        assertNull(LabCompare.yearBefore(all.filter { it.id != 1L }, now))
        assertNotNull(LabCompare.previous(all, all[1]))
    }

    // ---- Texte abîmé par la lecture d'une image
    private fun image(vararg l: String) = LabParser.parse("HEMATOLOGIE\n" + l.joinToString("\n"), LocalDate.of(2026, 1, 1), image = true).values.associateBy { it.code }

    @Test fun image_unitesEtNoms() {
        val v = image("Hémogiobine\t11,2 gdl\t11,5 à 16,0\t12,9", "Gilycémie à jeun\t0,92 gt\t0,70 à 1,10", "Trigtycérides\t0,84 g1L\t<1.50", "Plaquettes\t254 Giga\t150 à 400", "TSH mms:\t2,10 mUVL\t0,40 à 4,00")
        assertEquals(11.2, v["hb"]!!.value, 0.0); assertEquals("g/dL", v["hb"]!!.unit); assertFalse(v["hb"]!!.doubtful)
        assertEquals(0.92, v["glucose"]!!.value, 0.0); assertEquals(0.84, v["tg"]!!.value, 0.0)
        assertEquals("G/L", v["plt"]!!.unit); assertFalse(v["plt"]!!.doubtful); assertEquals("mUI/L", v["tsh"]!!.unit)
    }

    @Test fun image_virgulePerdue_toujoursSignalee() {
        val v = image("Hémoglobine\t112 g/dL\t11,5 à 16,0", "Hématocrite\t361 %\t34,0 à 47,0", "Cholestérol total\t198 g/L\t< 2,00", "TSH\t210 mUI/L\t0,40 à 4,00", "Potassium\t42 mmol/L\t3,5 à 5,1")
        assertEquals(5, v.size)
        v.values.forEach { assertTrue(it.code, it.doubtful) }
    }

    @Test fun image_nomsProchesJamaisConfondus() {
        assertNull(Catalog.findBlurred("mdl cholesterol total"))
        assertNull(Catalog.findBlurred("vitamine b7"))
        assertEquals("hb", Catalog.findBlurred("hemogiobine")!!.first.code)
        assertNull("un texte propre n'est jamais deviné", LabParser.parse("Hémogiobine\t11,2 gdl\t11,5 à 16,0", LocalDate.of(2026, 1, 1)).values.firstOrNull { it.code == "hb" })
    }

    @Test fun image_pointillesEffaces() {
        val w = 1600; val h = 60; val px = ByteArray(w * h) { -1 }
        fun box(x: Int, y: Int, bw: Int, bh: Int) { for (yy in y until y + bh) for (xx in x until x + bw) px[yy * w + xx] = 0 }
        box(20, 15, 10, 30)                                  // une lettre
        for (k in 0 until 20) box(100 + k * 12, 42, 3, 3)    // des pointillés
        box(700, 42, 4, 4); box(680, 15, 10, 31)             // une virgule isolée près d'un chiffre
        ImageClean.clean(px, w, h)
        fun dark(x: Int, y: Int) = px[y * w + x].toInt() and 255 < 128
        assertTrue(dark(24, 30)); assertTrue("la virgule reste", dark(701, 43))
        for (k in 0 until 20) assertFalse(dark(101 + k * 12, 43))
    }
}
