package app.medifiche.labs

import java.text.Normalizer

/**
 * Une analyse connue de Médifiche.
 * [units] : unités comprises et facteur pour revenir à [unit] (deux laboratoires n'écrivent pas toujours dans la même).
 * [usual] : écart courant entre deux prises de sang chez une même personne, en % (ordre de grandeur : variations du corps et du dosage).
 * [plausible] : valeurs possibles, dans [unit] ; en dehors, la lecture est sûrement à vérifier.
 */
class Analyte(
    val code: String, val label: String, val family: Family, val unit: String, val decimals: Int,
    /** En majuscules : une abréviation, reconnue aussi avec des points (« V.G.M. »). */
    val aliases: List<String>,
    val units: Map<String, Double>, val usual: Int, val plausible: ClosedFloatingPointRange<Double>,
    val about: String, val high: String = "", val low: String = "",
    val unitless: Boolean = false, val urine: Boolean = false,
) {
    /** Unité reconnue pour cette analyse. « G/L » et « g/L » ne diffèrent que par la casse : l'analyse tranche. */
    fun accept(u: String): String? = when {
        u in units -> u
        u == "G/L" && "g/L" in units -> "g/L"
        u == "g/L" && "G/L" in units -> "G/L"
        else -> null
    }

    fun toCanonical(v: Double, u: String): Double? = when {
        code == "hba1c" && u == "mmol/mol" -> v * 0.0915 + 2.15
        unitless && u.isEmpty() -> v
        else -> accept(u)?.let { v * units.getValue(it) }
    }
}

enum class Family(val label: String) {
    BLOOD("Globules et plaquettes"), IRON("Fer et vitamines"), SUGAR("Sucre"), LIPIDS("Graisses du sang"), KIDNEY("Reins"),
    LIVER("Foie"), SALTS("Sels minéraux"), THYROID("Thyroïde et hormones"), INFLAMMATION("Inflammation"), CLOTTING("Coagulation"),
    OTHER("Autres analyses");
}

object Catalog {
    private val cells = mapOf("G/L" to 1.0, "/mm3" to 0.001)
    private val enzyme = mapOf("UI/L" to 1.0)
    private fun one(u: String) = mapOf(u to 1.0)

    val all: List<Analyte> = listOf(
        // ------------------------------------------------------------ Globules et plaquettes
        Analyte("rbc", "Globules rouges", Family.BLOOD, "T/L", 2, listOf("hematies", "globules rouges", "erythrocytes", "GR"),
            mapOf("T/L" to 1.0, "/mm3" to 1e-6), 9, 1.0..9.0,
            "Ils transportent l'oxygène des poumons vers tout le corps.",
            "Manque d'eau, tabac, séjour en altitude, maladies pulmonaires, plus rarement une maladie du sang.",
            "Anémie : manque de fer ou de vitamines, saignements, maladie chronique, grossesse."),
        Analyte("hb", "Hémoglobine", Family.BLOOD, "g/dL", 1, listOf("hemoglobine", "HB", "HGB"),
            mapOf("g/dL" to 1.0, "g/L" to 0.1, "mmol/L" to 1.611), 8, 3.0..25.0,
            "La protéine des globules rouges qui fixe l'oxygène. C'est elle qui sert à parler d'anémie.",
            "Manque d'eau, tabac, altitude, maladies pulmonaires.",
            "Anémie : manque de fer, de vitamine B9 ou B12, saignements (règles abondantes, digestif), maladie chronique, grossesse."),
        Analyte("ht", "Hématocrite", Family.BLOOD, "%", 1, listOf("hematocrite", "HT", "HCT"),
            mapOf("%" to 1.0), 8, 10.0..75.0,
            "La part du sang occupée par les globules rouges.", "Mêmes causes que l'hémoglobine élevée.", "Mêmes causes que l'hémoglobine basse."),
        Analyte("mcv", "Volume des globules rouges (VGM)", Family.BLOOD, "fL", 1,
            listOf("VGM", "volume globulaire moyen", "volume globulaire", "MCV"), one("fL"), 4, 40.0..150.0,
            "La taille moyenne des globules rouges. Elle aide à trouver la cause d'une anémie.",
            "Manque de vitamine B12 ou B9, alcool, thyroïde lente, certains médicaments.", "Manque de fer, maladie héréditaire de l'hémoglobine (thalassémie)."),
        Analyte("mch", "TCMH", Family.BLOOD, "pg", 1,
            listOf("TCMH", "TGMH", "teneur corpusculaire moyenne en hemoglobine", "teneur corpusculaire moyenne", "MCH"), one("pg"), 5, 10.0..60.0,
            "La quantité moyenne d'hémoglobine dans un globule rouge. Se lit avec le VGM."),
        Analyte("mchc", "CCMH", Family.BLOOD, "g/dL", 1,
            listOf("CCMH", "CGMH", "concentration corpusculaire moyenne en hemoglobine", "concentration corpusculaire moyenne", "MCHC"),
            mapOf("g/dL" to 1.0, "%" to 1.0, "g/L" to 0.1), 5, 15.0..50.0,
            "La concentration d'hémoglobine dans les globules rouges. Se lit avec le VGM."),
        Analyte("rdw", "Variation de taille des globules rouges (IDR)", Family.BLOOD, "%", 1,
            listOf("IDR", "RDW", "indice de distribution des globules rouges", "indice de distribution", "indice d anisocytose", "anisocytose"), one("%"), 10, 5.0..40.0,
            "Dit si les globules rouges ont tous à peu près la même taille.", "Manque de fer ou de vitamines, anémie en cours de traitement."),
        Analyte("retic", "Réticulocytes", Family.BLOOD, "G/L", 0, listOf("reticulocytes"), cells, 35, 0.0..1000.0,
            "Les jeunes globules rouges : ils montrent si la moelle osseuse en fabrique assez."),
        Analyte("wbc", "Globules blancs", Family.BLOOD, "G/L", 2, listOf("leucocytes", "globules blancs", "GB", "WBC"), cells, 30, 0.1..300.0,
            "Les cellules de défense contre les infections.",
            "Infection, inflammation, tabac, stress, effort, corticoïdes, grossesse ; plus rarement une maladie du sang.",
            "Infection virale, certains médicaments, origine africaine ou antillaise (souvent sans conséquence)."),
        Analyte("neut", "Polynucléaires neutrophiles", Family.BLOOD, "G/L", 2,
            listOf("polynucleaires neutrophiles", "poly neutrophiles", "neutrophiles", "granulocytes neutrophiles", "PNN"), cells, 40, 0.0..200.0,
            "Les globules blancs qui combattent surtout les bactéries.", "Infection bactérienne, inflammation, tabac, corticoïdes, stress.",
            "Infection virale, certains médicaments, particularité familiale ou liée à l'origine."),
        Analyte("eos", "Polynucléaires éosinophiles", Family.BLOOD, "G/L", 2,
            listOf("polynucleaires eosinophiles", "poly eosinophiles", "eosinophiles", "granulocytes eosinophiles", "PNE"), cells, 60, 0.0..100.0,
            "Des globules blancs liés aux allergies et aux parasites.", "Allergie, asthme, eczéma, parasite, réaction à un médicament."),
        Analyte("baso", "Polynucléaires basophiles", Family.BLOOD, "G/L", 2,
            listOf("polynucleaires basophiles", "poly basophiles", "basophiles", "granulocytes basophiles", "PNB"), cells, 80, 0.0..50.0,
            "Les globules blancs les plus rares. Une petite variation n'a en général pas de sens à elle seule."),
        Analyte("lymph", "Lymphocytes", Family.BLOOD, "G/L", 2, listOf("lymphocytes"), cells, 30, 0.0..250.0,
            "Les globules blancs qui combattent surtout les virus et gardent la mémoire des infections.",
            "Infection virale (mononucléose…), tabac ; plus rarement une maladie du sang.", "Infection, corticoïdes, certains traitements, stress."),
        Analyte("mono", "Monocytes", Family.BLOOD, "G/L", 2, listOf("monocytes"), cells, 50, 0.0..50.0,
            "Des globules blancs qui nettoient les tissus.", "Infection en cours ou en voie de guérison, inflammation."),
        Analyte("plt", "Plaquettes", Family.BLOOD, "G/L", 0, listOf("plaquettes", "thrombocytes", "numeration des plaquettes", "numeration plaquettaire", "PLT"), cells, 22, 1.0..2500.0,
            "Elles forment le premier bouchon quand un vaisseau saigne.", "Inflammation, infection, manque de fer, après une opération.",
            "Infection virale, alcool, certains médicaments, grossesse ; parfois un simple amas dans le tube, à recontrôler."),
        Analyte("mpv", "Volume plaquettaire moyen", Family.BLOOD, "fL", 1, listOf("volume plaquettaire moyen", "volume plaquettaire", "VPM", "VMP", "MPV"), one("fL"), 12, 3.0..25.0,
            "La taille moyenne des plaquettes. Se lit avec leur nombre."),

        // ------------------------------------------------------------ Fer et vitamines
        Analyte("ferritin", "Ferritine", Family.IRON, "µg/L", 0, listOf("ferritine", "ferritinemie"), one("µg/L"), 40, 0.0..50000.0,
            "Les réserves de fer du corps. Elle baisse avant l'hémoglobine quand le fer commence à manquer.",
            "Inflammation, infection, surpoids, alcool, foie gras, plus rarement un excès de fer héréditaire (hémochromatose).",
            "Manque de fer : règles abondantes, grossesse, alimentation pauvre en fer, saignement, mauvaise absorption."),
        Analyte("iron", "Fer", Family.IRON, "µmol/L", 1, listOf("fer serique", "fer", "sideremie"),
            mapOf("µmol/L" to 1.0, "µg/dL" to 0.1791, "mg/L" to 17.91, "µg/L" to 0.01791), 75, 0.0..150.0,
            "Le fer qui circule. Il varie beaucoup dans la même journée : seul, il dit peu de choses.", "Prise de fer, excès de fer, atteinte du foie.", "Manque de fer, inflammation."),
        Analyte("transferrin", "Transferrine", Family.IRON, "g/L", 2, listOf("transferrine", "siderophiline"), mapOf("g/L" to 1.0, "mg/dL" to 0.01), 12, 0.2..8.0,
            "La protéine qui transporte le fer.", "Manque de fer, grossesse, pilule.", "Inflammation, atteinte du foie, dénutrition."),
        Analyte("tsat", "Saturation de la transferrine", Family.IRON, "%", 0,
            listOf("coefficient de saturation de la transferrine", "coefficient de saturation", "saturation de la transferrine", "saturation de la siderophiline", "taux de saturation de la transferrine", "CST", "CSS"),
            one("%"), 75, 0.0..120.0,
            "La part de la transferrine qui porte du fer.", "Excès de fer, prise de fer récente.", "Manque de fer, inflammation."),
        Analyte("b12", "Vitamine B12", Family.IRON, "ng/L", 0, listOf("vitamine b12", "cobalamine", "B12"), mapOf("ng/L" to 1.0, "pmol/L" to 1.355), 30, 10.0..20000.0,
            "Utile aux globules rouges et aux nerfs. Elle vient des aliments d'origine animale.",
            "Souvent une prise de vitamine B12 ; sinon à voir avec le médecin.", "Régime végétalien sans complément, mauvaise absorption, metformine ou traitement de l'acidité pris longtemps."),
        Analyte("folate", "Vitamine B9 (folates)", Family.IRON, "µg/L", 1,
            listOf("folates seriques", "folates", "acide folique", "vitamine b9", "B9"), mapOf("µg/L" to 1.0, "nmol/L" to 0.4413), 45, 0.1..200.0,
            "Utile aux globules rouges, et très importante avant et au début d'une grossesse.", "Prise de vitamine B9.", "Alimentation pauvre en légumes verts, alcool, certains médicaments, grossesse."),
        Analyte("vitd", "Vitamine D", Family.IRON, "µg/L", 0,
            listOf("vitamine d 25 oh d2 d3", "25 hydroxy vitamine d", "25 hydroxyvitamine d", "25 oh vitamine d", "vitamine d 25 oh", "vitamine d totale", "vitamine d2 d3", "vitamine d d2 d3", "vitamine d", "25 OH D"),
            mapOf("µg/L" to 1.0, "nmol/L" to 0.4006), 30, 1.0..300.0,
            "Aide à fixer le calcium sur les os. Fabriquée surtout par la peau au soleil : elle baisse en hiver.",
            "Trop de compléments.", "Peu de soleil, hiver, peau foncée, âge, surpoids."),

        // ------------------------------------------------------------ Sucre
        Analyte("glucose", "Glycémie", Family.SUGAR, "g/L", 2,
            listOf("glycemie a jeun", "glucose a jeun", "glycemie veineuse a jeun", "glycemie veineuse", "glycemie", "glucose"),
            mapOf("g/L" to 1.0, "mmol/L" to 0.18016, "mg/dL" to 0.01), 15, 0.1..15.0,
            "Le sucre dans le sang au moment de la prise. Le résultat dépend beaucoup du fait d'être à jeun.",
            "Prise de sang non à jeun, diabète ou prédiabète, corticoïdes, stress, infection.", "Jeûne prolongé, traitement du diabète."),
        Analyte("hba1c", "Hémoglobine glyquée (HbA1c)", Family.SUGAR, "%", 1,
            listOf("hemoglobine glyquee a1c", "hemoglobine glyquee hba1c", "hemoglobine glyquee", "hemoglobine a1c", "hba1c", "HBA1C", "a1c"),
            mapOf("%" to 1.0, "mmol/mol" to 1.0), 6, 3.0..20.0,
            "Le reflet du sucre dans le sang sur les 2 à 3 derniers mois, repas compris. C'est l'analyse de suivi du diabète ; l'objectif est fixé avec le médecin.",
            "Sucre trop élevé depuis plusieurs semaines.", "Anémie, saignement ou transfusion récents peuvent la fausser."),
        Analyte("insulin", "Insuline", Family.SUGAR, "mUI/L", 1, listOf("insulinemie", "insuline"), mapOf("mUI/L" to 1.0, "pmol/L" to 0.144), 60, 0.0..1000.0,
            "L'hormone qui fait entrer le sucre dans les cellules. Se lit avec la glycémie."),

        // ------------------------------------------------------------ Graisses
        Analyte("chol", "Cholestérol total", Family.LIPIDS, "g/L", 2, listOf("cholesterol total", "cholesterolemie totale", "cholesterolemie", "cholesterol"),
            mapOf("g/L" to 1.0, "mmol/L" to 0.38665, "mg/dL" to 0.01), 16, 0.3..15.0,
            "La somme du « bon » et du « mauvais » cholestérol : seul, il dit peu de choses, le LDL compte davantage.",
            "Hérédité, alimentation riche en graisses saturées, thyroïde lente, grossesse.", "Traitement contre le cholestérol, thyroïde rapide, dénutrition."),
        Analyte("hdl", "Cholestérol HDL (« bon »)", Family.LIPIDS, "g/L", 2,
            listOf("cholesterol hdl", "hdl cholesterol", "HDL"), mapOf("g/L" to 1.0, "mmol/L" to 0.38665, "mg/dL" to 0.01), 18, 0.05..4.0,
            "Celui qui ramène le cholestérol des artères vers le foie. L'activité physique l'augmente.",
            "En général sans souci.", "Tabac, manque d'activité, surpoids, triglycérides élevés, hérédité."),
        Analyte("ldl", "Cholestérol LDL (« mauvais »)", Family.LIPIDS, "g/L", 2,
            listOf("cholesterol ldl calcule", "cholesterol ldl", "ldl cholesterol calcule", "ldl cholesterol", "LDL"),
            mapOf("g/L" to 1.0, "mmol/L" to 0.38665, "mg/dL" to 0.01), 24, 0.05..12.0,
            "Celui qui peut se déposer dans les artères. Il n'y a pas une seule valeur « normale » : l'objectif dépend de votre risque cardiovasculaire et se fixe avec le médecin.",
            "Hérédité, graisses saturées (charcuterie, fromage, viennoiseries), thyroïde lente.", "Traitement contre le cholestérol ; en général sans souci."),
        Analyte("nonhdl", "Cholestérol non-HDL", Family.LIPIDS, "g/L", 2, listOf("cholesterol non hdl", "non hdl cholesterol", "non hdl"),
            mapOf("g/L" to 1.0, "mmol/L" to 0.38665, "mg/dL" to 0.01), 20, 0.05..14.0,
            "Le cholestérol total moins le HDL : tout ce qui peut se déposer dans les artères. L'objectif se fixe avec le médecin."),
        Analyte("tg", "Triglycérides", Family.LIPIDS, "g/L", 2, listOf("triglycerides", "triglyceridemie", "TG"),
            mapOf("g/L" to 1.0, "mmol/L" to 0.8857, "mg/dL" to 0.01), 55, 0.05..80.0,
            "Des graisses venant surtout des sucres et de l'alcool. Elles montent après un repas : à mesurer à jeun.",
            "Pas à jeun, alcool, sucreries et boissons sucrées, surpoids, diabète, certains médicaments."),
        Analyte("apob", "Apolipoprotéine B", Family.LIPIDS, "g/L", 2, listOf("apolipoproteine b", "apo b", "apob"), mapOf("g/L" to 1.0, "mg/dL" to 0.01), 20, 0.05..6.0,
            "Compte les particules de cholestérol qui peuvent se déposer dans les artères. Se lit avec le LDL."),
        Analyte("lpa", "Lipoprotéine (a)", Family.LIPIDS, "mg/L", 0, listOf("lipoproteine a", "lp a", "LPA"), mapOf("mg/L" to 1.0, "g/L" to 1000.0, "mg/dL" to 10.0), 25, 0.0..6000.0,
            "Un facteur de risque cardiovasculaire hérité, stable toute la vie : une seule mesure suffit souvent."),

        // ------------------------------------------------------------ Reins
        Analyte("creat", "Créatinine", Family.KIDNEY, "µmol/L", 0, listOf("creatininemie", "creatinine serique", "creatinine"),
            mapOf("µmol/L" to 1.0, "mg/L" to 8.84, "mg/dL" to 88.4), 15, 10.0..2500.0,
            "Un déchet des muscles éliminé par les reins. Elle dépend de la masse musculaire : le débit de filtration est plus parlant.",
            "Reins qui filtrent moins, manque d'eau, gros muscles, repas riche en viande, effort, créatine, certains médicaments.", "Peu de muscles, grossesse."),
        Analyte("egfr", "Débit de filtration des reins (DFG)", Family.KIDNEY, "mL/min", 0,
            listOf("debit de filtration glomerulaire estime", "debit de filtration glomerulaire", "debit filtration glomerulaire", "estimation du dfg", "estimation du debit de filtration glomerulaire", "dfg estime", "dfg selon ckd epi", "dfg ckd epi", "DFGE", "DFG", "CKD EPI", "MDRD", "clairance de la creatinine", "clairance creatinine"),
            one("mL/min"), 15, 1.0..250.0,
            "La quantité de sang que les reins nettoient chaque minute, calculée d'après la créatinine, l'âge et le sexe. Il baisse doucement avec l'âge.",
            "En général sans souci.", "Reins qui filtrent moins : tension élevée, diabète, manque d'eau, certains médicaments. À confirmer par une deuxième prise."),
        Analyte("urea", "Urée", Family.KIDNEY, "mmol/L", 1, listOf("uree sanguine", "uree", "uremie", "azotemie"), mapOf("mmol/L" to 1.0, "g/L" to 16.65, "mg/dL" to 0.1665), 40, 0.3..100.0,
            "Un déchet des protéines éliminé par les reins.", "Manque d'eau, repas riches en protéines, reins qui filtrent moins.", "Peu de protéines dans l'alimentation, grossesse, atteinte du foie."),
        Analyte("uric", "Acide urique", Family.KIDNEY, "µmol/L", 0, listOf("acide urique", "uricemie", "urates"), mapOf("µmol/L" to 1.0, "mg/L" to 5.948, "mg/dL" to 59.48), 25, 20.0..1500.0,
            "Un déchet venant des cellules et de certains aliments. En excès, il peut former des cristaux : c'est la goutte.",
            "Viande, abats, fruits de mer, bière et alcools, sodas sucrés, surpoids, diurétiques, reins qui filtrent moins."),

        // ------------------------------------------------------------ Foie
        Analyte("alt", "ALAT (TGP)", Family.LIVER, "UI/L", 0,
            listOf("alat tgp", "tgp alat", "transaminases tgp alat", "transaminases sgpt", "transaminases tgp", "transaminases alat", "alanine aminotransferase", "alanine amino transferase", "ALAT", "TGP", "SGPT", "ALT"),
            enzyme, 45, 0.0..20000.0,
            "Une enzyme du foie, libérée dans le sang quand ses cellules souffrent.",
            "Foie gras, alcool, médicaments, hépatite virale, effort musculaire intense récent."),
        Analyte("ast", "ASAT (TGO)", Family.LIVER, "UI/L", 0,
            listOf("asat tgo", "tgo asat", "transaminases tgo asat", "transaminases sgot", "transaminases tgo", "transaminases asat", "aspartate aminotransferase", "aspartate amino transferase", "ASAT", "TGO", "SGOT", "AST"),
            enzyme, 35, 0.0..20000.0,
            "Une enzyme présente dans le foie et les muscles. Se lit avec l'ALAT.", "Mêmes causes que l'ALAT, et le sport intense."),
        Analyte("ggt", "Gamma-GT", Family.LIVER, "UI/L", 0,
            listOf("gamma glutamyl transferase", "gamma glutamyl transpeptidase", "gamma glutamyltransferase", "gamma glutamyltranspeptidase", "gamma g t", "gamma gt", "GGT", "g g t"), enzyme, 30, 0.0..10000.0,
            "Une enzyme du foie, sensible à beaucoup de choses.", "Alcool, foie gras, surpoids, certains médicaments, voies biliaires gênées."),
        Analyte("alp", "Phosphatases alcalines", Family.LIVER, "UI/L", 0, listOf("phosphatases alcalines", "phosphatase alcaline", "PAL"), enzyme, 18, 1.0..5000.0,
            "Des enzymes du foie et des os.", "Croissance (enfant, adolescent), grossesse, voies biliaires gênées, os en réparation."),
        Analyte("bili", "Bilirubine totale", Family.LIVER, "µmol/L", 0, listOf("bilirubine totale", "bilirubine", "bilirubinemie totale"), mapOf("µmol/L" to 1.0, "mg/L" to 1.71, "mg/dL" to 17.1), 60, 0.0..900.0,
            "Le pigment jaune issu des vieux globules rouges, éliminé par le foie.", "Maladie de Gilbert (fréquente et sans gravité, augmente à jeun), voies biliaires gênées, atteinte du foie."),
        Analyte("bilic", "Bilirubine conjuguée", Family.LIVER, "µmol/L", 0, listOf("bilirubine conjuguee", "bilirubine directe"), mapOf("µmol/L" to 1.0, "mg/L" to 1.71, "mg/dL" to 17.1), 80, 0.0..700.0,
            "La part de la bilirubine déjà traitée par le foie."),
        Analyte("bilil", "Bilirubine libre", Family.LIVER, "µmol/L", 0, listOf("bilirubine libre", "bilirubine non conjuguee", "bilirubine indirecte"), mapOf("µmol/L" to 1.0, "mg/L" to 1.71, "mg/dL" to 17.1), 70, 0.0..700.0,
            "La part de la bilirubine pas encore traitée par le foie."),
        Analyte("lipase", "Lipase", Family.LIVER, "UI/L", 0, listOf("lipasemie", "lipase"), enzyme, 35, 0.0..30000.0,
            "Une enzyme du pancréas.", "Pancréas irrité, certains médicaments, reins qui filtrent moins."),
        Analyte("ldh", "LDH", Family.LIVER, "UI/L", 0, listOf("lactate deshydrogenase", "lacticodeshydrogenase", "LDH"), enzyme, 20, 10.0..20000.0,
            "Une enzyme présente dans presque toutes les cellules.", "Effort, prélèvement difficile (globules abîmés), atteinte d'un organe."),
        Analyte("albumin", "Albumine", Family.LIVER, "g/L", 1, listOf("albumine", "albuminemie"), mapOf("g/L" to 1.0, "g/dL" to 10.0), 9, 5.0..80.0,
            "La principale protéine du sang, fabriquée par le foie. Reflet de l'état de nutrition.", "Manque d'eau.", "Dénutrition, inflammation, atteinte du foie ou des reins."),
        Analyte("protein", "Protéines totales", Family.LIVER, "g/L", 0, listOf("proteines totales", "protides totaux", "protidemie", "proteinemie", "protides", "proteines"), mapOf("g/L" to 1.0, "g/dL" to 10.0), 8, 20.0..150.0,
            "L'ensemble des protéines du sang.", "Manque d'eau, inflammation ancienne.", "Dénutrition, grossesse, atteinte du foie ou des reins."),

        // ------------------------------------------------------------ Sels minéraux
        Analyte("na", "Sodium", Family.SALTS, "mmol/L", 0, listOf("sodium", "natremie", "NA"), one("mmol/L"), 3, 90.0..200.0,
            "Le sel du sang : il reflète surtout l'équilibre en eau du corps.", "Manque d'eau.", "Trop d'eau par rapport au sel, diurétiques, certains antidépresseurs, vomissements."),
        Analyte("k", "Potassium", Family.SALTS, "mmol/L", 1, listOf("potassium", "kaliemie", "K"), one("mmol/L"), 13, 1.0..12.0,
            "Indispensable aux muscles et au cœur. Une valeur nettement anormale se contrôle vite.",
            "Souvent un prélèvement difficile (globules abîmés) ; sinon reins qui filtrent moins, certains médicaments pour la tension.", "Diurétiques, vomissements, diarrhée, laxatifs."),
        Analyte("cl", "Chlore", Family.SALTS, "mmol/L", 0, listOf("chlorures", "chlorure", "chlore", "chloremie", "CL"), one("mmol/L"), 4, 50.0..160.0,
            "Suit en général le sodium."),
        Analyte("hco3", "Bicarbonates", Family.SALTS, "mmol/L", 0, listOf("bicarbonates", "bicarbonate", "reserve alcaline", "co2 total", "HCO3"), one("mmol/L"), 14, 3.0..60.0,
            "Reflète l'équilibre acide du sang."),
        Analyte("ca", "Calcium", Family.SALTS, "mmol/L", 2, listOf("calcium total", "calcium", "calcemie totale", "calcemie", "CA"), mapOf("mmol/L" to 1.0, "mg/L" to 0.02495, "mg/dL" to 0.2495), 6, 1.0..5.0,
            "Utile aux os, aux muscles et aux nerfs. Se lit avec l'albumine.", "Glandes parathyroïdes trop actives, excès de vitamine D, manque d'eau.", "Albumine basse, manque de vitamine D."),
        Analyte("cac", "Calcium corrigé", Family.SALTS, "mmol/L", 2, listOf("calcium corrige", "calcemie corrigee"), mapOf("mmol/L" to 1.0, "mg/L" to 0.02495), 6, 1.0..5.0,
            "Le calcium, corrigé selon l'albumine."),
        Analyte("p", "Phosphore", Family.SALTS, "mmol/L", 2, listOf("phosphore", "phosphoremie", "phosphates", "phosphatemie"), mapOf("mmol/L" to 1.0, "mg/L" to 0.0323), 25, 0.1..6.0,
            "Travaille avec le calcium pour les os."),
        Analyte("mg", "Magnésium", Family.SALTS, "mmol/L", 2, listOf("magnesium serique", "magnesium", "magnesemie"), mapOf("mmol/L" to 1.0, "mg/L" to 0.0411), 12, 0.1..5.0,
            "Utile aux muscles et aux nerfs. Le sang n'en contient qu'une toute petite part.", "", "Diurétiques, diarrhée, alcool, traitement de l'acidité pris longtemps."),

        // ------------------------------------------------------------ Thyroïde et hormones
        Analyte("tsh", "TSH (thyroïde)", Family.THYROID, "mUI/L", 2,
            listOf("tsh ultrasensible", "tsh us", "tsh 3eme generation", "thyreostimuline", "thyreo stimuline", "hormone thyreotrope", "TSH"), mapOf("mUI/L" to 1.0, "UI/L" to 1000.0), 50, 0.0..500.0,
            "L'ordre que le cerveau envoie à la thyroïde. Elle évolue à l'envers : haute quand la thyroïde est lente, basse quand elle est rapide.",
            "Thyroïde trop lente, traitement thyroïdien insuffisant ou oublié.", "Thyroïde trop rapide, traitement thyroïdien trop fort, début de grossesse."),
        Analyte("ft4", "T4 libre", Family.THYROID, "pmol/L", 1, listOf("thyroxine libre", "t4 libre", "t4l", "FT4", "T4L"), mapOf("pmol/L" to 1.0, "ng/L" to 1.287, "ng/dL" to 12.87), 15, 0.5..150.0,
            "Une hormone de la thyroïde. Se lit avec la TSH.", "Thyroïde rapide, traitement trop fort.", "Thyroïde lente."),
        Analyte("ft3", "T3 libre", Family.THYROID, "pmol/L", 1, listOf("triiodothyronine libre", "t3 libre", "t3l", "FT3", "T3L"), mapOf("pmol/L" to 1.0, "ng/L" to 1.536), 18, 0.5..60.0,
            "L'hormone active de la thyroïde. Se lit avec la TSH.", "Thyroïde rapide.", "Thyroïde lente, maladie en cours."),
        Analyte("psa", "PSA total", Family.THYROID, "µg/L", 2, listOf("psa total", "antigene prostatique specifique total", "antigene prostatique specifique", "antigene specifique de la prostate", "PSA"), one("µg/L"), 35, 0.0..10000.0,
            "Une protéine de la prostate. Il augmente avec l'âge et la taille de la prostate.",
            "Grosse prostate, infection urinaire, vélo ou rapport récents, sondage ; parfois un cancer. À recontrôler avant de conclure."),
        Analyte("cortisol", "Cortisol", Family.THYROID, "nmol/L", 0, listOf("cortisol 8h", "cortisol 8 h", "cortisolemie", "cortisol"), mapOf("nmol/L" to 1.0, "µg/L" to 2.759, "µg/dL" to 27.59), 50, 1.0..3000.0,
            "L'hormone du réveil et du stress. Elle dépend beaucoup de l'heure de la prise de sang."),
        Analyte("testo", "Testostérone", Family.THYROID, "nmol/L", 1, listOf("testosterone totale", "testosterone"), mapOf("nmol/L" to 1.0, "µg/L" to 3.467, "ng/dL" to 0.03467), 30, 0.0..150.0,
            "Une hormone sexuelle, plus haute le matin."),
        Analyte("pth", "Parathormone (PTH)", Family.THYROID, "ng/L", 0, listOf("parathormone intacte", "parathormone", "pth intacte", "PTH"), mapOf("ng/L" to 1.0, "pmol/L" to 9.43), 50, 0.0..5000.0,
            "L'hormone qui règle le calcium. Se lit avec le calcium et la vitamine D."),

        // ------------------------------------------------------------ Inflammation
        Analyte("crp", "CRP", Family.INFLAMMATION, "mg/L", 1, listOf("crp ultrasensible", "crp us", "proteine c reactive ultrasensible", "proteine c reactive", "proteine c reactive crp", "CRP"), mapOf("mg/L" to 1.0, "mg/dL" to 10.0), 100, 0.0..700.0,
            "Monte en quelques heures en cas d'infection ou d'inflammation, et redescend aussi vite.", "Infection, inflammation, opération récente, tabac, surpoids (légèrement)."),
        Analyte("esr", "Vitesse de sédimentation", Family.INFLAMMATION, "mm", 0,
            listOf("vitesse de sedimentation 1ere heure", "vitesse de sedimentation 1 ere heure", "vitesse de sedimentation 1h", "vitesse de sedimentation", "vs 1ere heure", "vs 1 ere heure", "vs 1h", "VS"), one("mm"), 60, 0.0..200.0,
            "Un signe d'inflammation plus lent que la CRP. Elle augmente naturellement avec l'âge.", "Inflammation, infection, anémie, grossesse, âge."),
        Analyte("fib", "Fibrinogène", Family.INFLAMMATION, "g/L", 1, listOf("fibrinogene", "fibrinemie"), mapOf("g/L" to 1.0, "mg/dL" to 0.01), 30, 0.2..20.0,
            "Une protéine de la coagulation, qui monte aussi avec l'inflammation.", "Inflammation, infection, grossesse, tabac.", "Atteinte du foie."),

        // ------------------------------------------------------------ Coagulation
        Analyte("inr", "INR", Family.CLOTTING, "", 1, listOf("INR", "international normalized ratio"), emptyMap(), 20, 0.5..15.0,
            "Sert à régler les anticoagulants de type anti-vitamine K. L'objectif est donné par le médecin ; ne changez jamais la dose seul.",
            "Sang trop fluide par rapport à l'objectif : risque de saignement.", "Traitement insuffisant par rapport à l'objectif.", unitless = true),
        Analyte("tp", "Taux de prothrombine (TP)", Family.CLOTTING, "%", 0, listOf("taux de prothrombine", "temps de quick", "TP"), one("%"), 15, 1.0..160.0,
            "Mesure la coagulation. Baisse sous anti-vitamine K ou quand le foie fabrique moins.", "", "Anti-vitamine K, manque de vitamine K, atteinte du foie."),
        Analyte("ddimer", "D-dimères", Family.CLOTTING, "µg/L", 0, listOf("d dimeres", "ddimeres", "d dimere"), mapOf("µg/L" to 1.0, "mg/L" to 1000.0), 60, 0.0..100000.0,
            "Des restes de caillots. Un résultat bas aide à écarter une phlébite ; un résultat haut ne suffit pas à l'affirmer.", "Âge, grossesse, opération, inflammation, caillot."),

        // ------------------------------------------------------------ Autres
        Analyte("ck", "CPK (muscles)", Family.OTHER, "UI/L", 0, listOf("creatine phosphokinase", "creatine kinase", "creatine phospho kinase", "CPK", "CK"), enzyme, 65, 1.0..200000.0,
            "Une enzyme des muscles.", "Sport intense dans les jours d'avant, piqûre dans un muscle, traitement contre le cholestérol."),
        Analyte("ualb", "Albumine dans les urines", Family.KIDNEY, "mg/L", 0, listOf("microalbuminurie", "micro albuminurie", "albuminurie", "albumine urinaire"), mapOf("mg/L" to 1.0, "g/L" to 1000.0), 100, 0.0..20000.0,
            "Un signe précoce de fatigue des reins, surveillé en cas de diabète ou de tension élevée.", "Reins abîmés, mais aussi effort, fièvre, infection urinaire.", urine = true),
        Analyte("uacr", "Rapport albumine/créatinine urinaire", Family.KIDNEY, "mg/g", 0,
            listOf("rapport albumine creatinine", "rapport albuminurie creatininurie", "rapport microalbuminurie creatininurie", "rapport microalbumine creatinine", "ratio albumine creatinine", "ratio albuminurie creatininurie", "RAC"),
            mapOf("mg/g" to 1.0, "mg/mmol" to 8.84), 100, 0.0..20000.0,
            "L'albumine perdue dans les urines, corrigée selon leur concentration. Surveillé en cas de diabète ou de tension élevée.", "Reins abîmés, mais aussi effort, fièvre, infection urinaire.", urine = true),
    )

    private val byCode = all.associateBy { it.code }
    operator fun get(code: String): Analyte? = byCode[code]

    /** Texte sans accents ni ponctuation, en minuscules, de la même longueur que l'original (les positions restent valables). */
    fun flat(s: String): String = buildString(s.length) {
        for (ch in s) {
            val b = if (ch.code < 128) ch else Normalizer.normalize(ch.toString(), Normalizer.Form.NFD)[0]
            append(if (b.isLetterOrDigit()) b.lowercaseChar() else ' ')
        }
    }

    private class Alias(val analyte: Analyte, val re: Regex)

    /** Abréviation : « VGM » se lit aussi « V.G.M. » ; ailleurs, un espace en vaut plusieurs. */
    private val aliases: List<Alias> = all.flatMap { a ->
        a.aliases.map { n ->
            val abbr = n.any { it.isUpperCase() }
            val p = if (abbr) n.lowercase().filter { it != ' ' }.toCharArray().joinToString(" ?") else flat(n).trim().split(Regex(" +")).joinToString(" +")
            Alias(a, Regex("$p(?![a-z0-9])"))
        }
    }

    private val lead = Regex("""^(?: |(?:dosage|taux|titre|mesure|calcul|concentration|serum|plasma|sang|de|du|des|d|la|le|l)(?![a-z0-9]))*""")

    /** L'analyse nommée au début de [flat] (texte de [flat]) et la fin de son nom ; le nom le plus long l'emporte. */
    fun find(flat: String): Pair<Analyte, Int>? {
        var best: Pair<Analyte, Int>? = null
        fun tryAt(start: Int) {
            for (al in aliases) {
                val m = al.re.matchAt(flat, start) ?: continue
                if (best == null || m.range.last + 1 > best!!.second) best = al.analyte to m.range.last + 1
            }
        }
        // « Taux de prothrombine » est un nom complet : essayé avant d'ôter « taux de »
        tryAt(flat.indexOfFirst { it != ' ' }.coerceAtLeast(0))
        if (best == null) lead.find(flat)?.let { if (it.range.last + 1 in 1 until flat.length) tryAt(it.range.last + 1) }
        return best
    }

    private val words: List<Pair<Analyte, List<String>>> by lazy {
        all.flatMap { a -> a.aliases.filter { n -> n.none { it.isUpperCase() } }.map { a to flat(it).trim().split(Regex(" +")) } }.filter { (_, w) -> w.any { it.length >= 6 } }
    }

    /**
     * Pour une image seulement : « Hémogiobine », « Trigtycérides ». Une ou deux lettres fausses dans un mot long, aucune dans un mot court
     * (« HDL » et « LDL », « B9 » et « B12 » ne doivent jamais être confondus) ; rien si deux analyses conviennent autant.
     */
    fun findBlurred(flat: String): Pair<Analyte, Int>? {
        val tokens = Regex("[a-z0-9]+").findAll(flat).take(6).toList()
        var best: Pair<Analyte, Int>? = null
        var bestCost = Int.MAX_VALUE; var bestLen = 0; var tie = false
        for ((a, w) in words) {
            if (w.size > tokens.size) continue
            var cost = 0
            for ((i, x) in w.withIndex()) {
                val t = tokens[i].value
                val d = if (t == x) 0 else if (x.length < 6) 9 else distance(t, x)
                if (d > (if (x.length >= 10) 2 else 1)) { cost = -1; break }
                cost += d
            }
            if (cost < 0) continue
            val len = w.sumOf { it.length }
            // Le nom le plus complet d'abord (« cholestérol total » avant « cholestérol »)
            if (len > bestLen || len == bestLen && cost < bestCost) { best = a to tokens[w.size - 1].range.last + 1; bestCost = cost; bestLen = len; tie = false }
            else if (len == bestLen && cost == bestCost && best?.first != a) tie = true
        }
        return best.takeIf { !tie }
    }

    /** Nombre de lettres à changer, ajouter ou ôter ; au-delà de 3, peu importe combien. */
    internal fun distance(a: String, b: String): Int {
        if (kotlin.math.abs(a.length - b.length) > 3) return 9
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1); cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[b.length]
    }
}
