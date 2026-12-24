package app.medifiche

import app.medifiche.labs.LabParser
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** Écritures rencontrées dans les comptes rendus français : chaque ligne doit donner la bonne valeur, la bonne unité et les bonnes bornes. */
class LayoutTest {
    private val cases = listOf(
        "Leucocytes ..............\t6,45 Giga/L\t(4,00−11,00)\t6,10" to "wbc 6,45 G/L [4 à 11]",
        "Leucocytes\t6.45\tG/L\t4.00 - 11.00\t6.10" to "wbc 6,45 G/L [4 à 11]",
        "LEUCOCYTES\t6 450 /mm3\t(4 000 - 10 000)" to "wbc 6450 /mm³ [4000 à 10 000]",
        "Hématies\t4,52 10^12/L\t3,80-5,90" to "rbc 4,52 T/L [3,8 à 5,9]",
        "Hématies\t4,52 Tera/L\t(3,80 à 5,90)" to "rbc 4,52 T/L [3,8 à 5,9]",
        "Hémoglobine\t* 11,2 g/dL\t11,5 à 16,0" to "hb 11,2 g/dL [11,5 à 16]",
        "Hémoglobine\t11,2 L g/dL\t11,5 - 16,0" to "hb 11,2 g/dL [11,5 à 16]",
        "Hémoglobine\t11,2 g/100mL\t(11,5 - 16,0)\t12,9" to "hb 11,2 g/dL [11,5 à 16]",
        "Hémoglobine\t112 g/L\t115 à 160" to "hb 112 g/L [115 à 160]",
        "V.G.M.\t79,9 fL\t80,0 à 100,0" to "mcv 79,9 fL [80 à 100]",
        "Volume Globulaire Moyen\t79,9 µ3\t80,0 à 100,0" to "mcv 79,9 fL [80 à 100]",
        "Plaquettes\t254 000 /mm3\t(150 000 à 400 000)" to "plt 254 000 /mm³ [150 000 à 400 000]",
        "Plaquettes\t254 10*3/mm3\t150 - 400" to "plt 254 G/L [150 à 400]",
        "Polynucléaires neutrophiles\t58,3 %\t3,76 Giga/L\t(1,80 à 7,50)" to "neut 3,76 G/L [1,8 à 7,5]",
        "Polynucléaires Neutrophiles 58,3 % soit 3,76 G/L (1,80 - 7,50)" to "neut 3,76 G/L [1,8 à 7,5]",
        "Lymphocytes\t30,1 %\t1,94 G/L\t1,00 - 4,00\t2,01" to "lymph 1,94 G/L [1 à 4]",
        "Glycémie à jeun\t0,92 g/L\t(0,74 - 1,06)\t5,11 mmol/L\t(4,11 - 5,89)" to "glucose 0,92 g/L [0,74 à 1,06]",
        "Glucose (Hexokinase - Roche Cobas 8000)\t5,11 mmol/L\t4,11 - 5,89" to "glucose 5,11 mmol/L [4,11 à 5,89]",
        "GLYCEMIE A JEUN : 0,92 g/l   (N : 0,70 à 1,10)" to "glucose 0,92 g/L [0,7 à 1,1]",
        "Créatinine\t62 µmol/L\t(45 - 84)\tsoit 7,0 mg/L\t(5,1 - 9,5)" to "creat 62 µmol/L [45 à 84]",
        "Créatininémie\t7,0 mg/L\t5,1 à 9,5" to "creat 7 mg/L [5,1 à 9,5]",
        "DFG estimé (CKD-EPI 2009)\t95 mL/min/1,73m²\t> 90" to "egfr 95 mL/min [plus de 90]",
        "Cholestérol total\t2,12 g/L\tInf. à 2,00\t5,47 mmol/L" to "chol 2,12 g/L [moins de 2]",
        "Cholestérol HDL\t0,56 g/L\tSup à 0,40" to "hdl 0,56 g/L [plus de 0,4]",
        "Cholestérol LDL calculé (Friedewald)\t1,32 g/L" to "ldl 1,32 g/L []",
        "LDL-Cholestérol (calculé)\t1,32 g/L\t3,41 mmol/L" to "ldl 1,32 g/L []",
        "Triglycérides\t0,93 g/L\t< 1,50\t1,06 mmol/L\t< 1,70" to "tg 0,93 g/L [moins de 1,5]",
        "ASAT (SGOT - TGO)\t22 UI/L\t(Inf. à 35)" to "ast 22 UI/L [moins de 35]",
        "ALAT (SGPT/TGP) à 37°C\t18 U/L\t< 35" to "alt 18 UI/L [moins de 35]",
        "Gamma GT\t18 U/L\t5 - 36" to "ggt 18 UI/L [5 à 36]",
        "Gamma-Glutamyl Transférase\t18 UI/L\t(<38)" to "ggt 18 UI/L [moins de 38]",
        "Hémoglobine glyquée (HbA1c)\t5,4 %\t(4,0 - 6,0)\t36 mmol/mol\t(20 - 42)" to "hba1c 5,4 % [4 à 6]",
        "HbA1c\t5,4 %\t4,0 à 6,0" to "hba1c 5,4 % [4 à 6]",
        "TSH ultra-sensible\t2,10 mUI/L\t0,27 - 4,20" to "tsh 2,1 mUI/L [0,27 à 4,2]",
        "TSH 3ème génération\t2,10 µUI/mL\t0,27 à 4,20" to "tsh 2,1 mUI/L [0,27 à 4,2]",
        "T4 libre\t12,3 pmol/L\t12,0 à 22,0" to "ft4 12,3 pmol/L [12 à 22]",
        "Ferritine\t9 ng/mL\t15 à 150" to "ferritin 9 µg/L [15 à 150]",
        "FERRITINE\t* 9\tµg/L\t15 - 150\t32" to "ferritin 9 µg/L [15 à 150]",
        "Protéine C réactive (CRP)\t< 0,6 mg/L\tInférieur à 5,0" to "crp < 0,6 mg/L [moins de 5]",
        "CRP ultrasensible\t1,2 mg/L\t<5" to "crp 1,2 mg/L [moins de 5]",
        "25-OH Vitamine D (D2+D3)\t18,4 ng/mL\t30,0 à 100,0" to "vitd 18,4 µg/L [30 à 100]",
        "Vitamine D (25-Hydroxy D2 + D3)\t46 nmol/L\t75 - 250" to "vitd 46 nmol/L [75 à 250]",
        "Vitamine B12\t312 pg/mL\t197 à 771" to "b12 312 ng/L [197 à 771]",
        "Potassium\t4,2 mmol/L\t3,5 - 5,1" to "k 4,2 mmol/L [3,5 à 5,1]",
        "Sodium\t139 mEq/L\t136-145" to "na 139 mmol/L [136 à 145]",
        "Urée\t0,28 g/L\t0,17 - 0,49\t4,7 mmol/L\t2,8 - 8,1" to "urea 0,28 g/L [0,17 à 0,49]",
        "Fer sérique\t6,2 µmol/L\t10,7 à 32,2" to "iron 6,2 µmol/L [10,7 à 32,2]",
        "Coefficient de saturation de la transferrine\t12 %\t15 à 45" to "tsat 12 % [15 à 45]",
        "Transferrine\t2,9 g/L\t2,0 - 3,6" to "transferrin 2,9 g/L [2 à 3,6]",
        "Phosphatases alcalines\t61 UI/L\t35 à 104" to "alp 61 UI/L [35 à 104]",
        "Bilirubine totale\t8 µmol/L\t< 21" to "bili 8 µmol/L [moins de 21]",
        "Calcium\t2,35 mmol/L\t2,15 - 2,50" to "ca 2,35 mmol/L [2,15 à 2,5]",
        "Acide urique\t45 mg/L\t24 - 57\t268 µmol/L\t143 - 339" to "uric 45 mg/L [24 à 57]",
        "PSA total\t1,20 ng/mL\t< 4,00" to "psa 1,2 µg/L [moins de 4]",
        "Vitesse de sédimentation 1ère heure\t8 mm\t< 20" to "esr 8 mm [moins de 20]",
        "INR\t1,02" to "inr 1,02 []",
        "Taux de prothrombine (TP)\t98 %\t70 - 120" to "tp 98 % [70 à 120]",
        "Glucose\t0.92\tg/L\t0.70 - 1.10\t0.85" to "glucose 0,92 g/L [0,7 à 1,1]",
        "Potassium\t4.2 mmol/L\t3.5 – 5.1\t03/11/2025" to "k 4,2 mmol/L [3,5 à 5,1]",
        "Plaquettes\t254 10^3/µL\t150 à 400" to "plt 254 G/L [150 à 400]",
        // Méthode ou résultat sur une autre ligne
        "Ferritine\n(Electrochimiluminescence - Roche)\n9 µg/L\t15 à 150" to "ferritin 9 µg/L [15 à 150]",
        "TSH\n(Chimiluminescence, Abbott Alinity)\t2,10 mUI/L\t0,35 - 4,94" to "tsh 2,1 mUI/L [0,35 à 4,94]",
        // Bornes différentes selon le sexe, ou commentaire : jamais prises pour un résultat
        "Objectif LDL : < 0,70 g/L en cas de risque élevé" to "",
        "Carence : inférieure à 10 ng/mL ; insuffisance : 10 à 30 ng/mL" to "",
        "Dossier 25-118834 édité le 03/11/2025 à 08:12 page 1/3" to "",
    )

    @Test fun ecrituresCourantes() {
        val bad = cases.mapNotNull { (text, want) ->
            val got = LabParser.parse("BIOCHIMIE\n$text", LocalDate.of(2026, 1, 1)).values.joinToString(" | ") { "${it.code} ${it.text()} [${it.rangeText()}]" }.replace('\u202F', ' ')
            if (got == want) null else "${text.replace("\t", " ⇥ ").replace("\n", " ⏎ ")}\n   voulu : $want\n   lu    : $got"
        }
        assertEquals("${bad.size} sur ${cases.size}\n" + bad.joinToString("\n"), 0, bad.size)
    }
}
